package ai.heti.service

import ai.heti.db.Db
import ai.heti.util.J
import kotlinx.serialization.json.JsonArray
import ai.heti.util.int
import ai.heti.util.str
import ai.heti.util.plainTextSummary
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.Frame
import io.ktor.websocket.send
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

private val log = LoggerFactory.getLogger("HeTi.Gateway")

/**
 * 设备长连接中心：智能体客户端注册后通过出站 WebSocket 接入，
 * 网关把小程序指令路由到对应设备；离线时进入命令队列，上线后补发。
 */
object GatewayHub {
    private class Conn(val session: DefaultWebSocketServerSession, val userId: String?)

    private val conns = ConcurrentHashMap<String, Conn>()
    private val online: Set<String> get() = conns.keys

    fun isOnline(deviceId: String) = conns.containsKey(deviceId)
    fun onlineCount() = conns.size
    fun onlineDevices(): Set<String> = online

    suspend fun onConnect(deviceId: String, session: DefaultWebSocketServerSession) {
        val userId = Db.one("SELECT user_id FROM device WHERE device_id = ?", deviceId) { it.getString(1) }
        conns[deviceId] = Conn(session, userId)
        Db.exec("UPDATE device SET status = 'online', last_seen = ? WHERE device_id = ?", Db.now(), deviceId)
        log.info("智能体客户端上线: {}（当前在线 {}）", deviceId, conns.size)
        session.send(Frame.Text(buildJsonObject {
            put("type", "hello")
            put("serverTime", Db.now())
            put("heartbeatSeconds", 30)
        }.toString()))
        flushPending(deviceId, session)
    }

    fun onClose(deviceId: String) {
        if (conns.remove(deviceId) != null) {
            Db.exec("UPDATE device SET status = 'offline', last_seen = ? WHERE device_id = ?", Db.now(), deviceId)
            log.info("智能体客户端离线: {}（当前在线 {}）", deviceId, conns.size)
            runCatching {
                val owner = Db.one("SELECT user_id, name FROM device WHERE device_id = ?", deviceId) {
                    it.getString(1) to (it.getString(2) ?: "智能体客户端")
                }
                if (owner?.first != null) {
                    Notifier.create(
                        owner.first,
                        "智能体客户端离线：${owner.second}",
                        "您的智能体客户端「${owner.second}」已离线，请检查网络或客户端状态。",
                        "offline", "offline"
                    )
                }
            }.onFailure { log.warn("离线通知发送失败: {}", it.message) }
        }
    }

    suspend fun onFrame(deviceId: String, text: String) {
        val payload = try { J.parseToJsonElement(text) as? JsonObject } catch (_: Exception) { null } ?: return
        Db.exec("UPDATE device SET last_seen = ? WHERE device_id = ?", Db.now(), deviceId)
        when (payload.str("type")) {
            "heartbeat", "ping" -> conns[deviceId]?.session?.send(Frame.Text("""{"type":"pong","serverTime":${Db.now()}}"""))
            "task.status" -> handleStatus(deviceId, payload)
            "message" -> handleMessage(payload)
            "artifact", "artifacts" -> handleArtifacts(payload)
            "permission" -> handlePermission(payload)
            "command_ack" -> payload.str("commandId")?.let {
                Db.exec("UPDATE device_command SET status = 'acked' WHERE id = ?", it)
            }
            else -> log.debug("未知设备事件: {}", text.take(200))
        }
    }

    private fun handleStatus(deviceId: String, p: JsonObject) {
        val taskId = p.str("taskId") ?: return
        val status = p.str("status") ?: return
        if (status !in setOf("Pending", "Running", "WaitingApproval", "Completed", "Failed", "Cancelled")) return
        val task = Db.one("SELECT user_id, title, device_id, artifacts_json FROM task WHERE id = ?", taskId) {
            listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4))
        } ?: return
        Db.exec("UPDATE task SET status = ?, updated_at = ? WHERE id = ?", status, Db.now(), taskId)
        if (status in setOf("Completed", "Failed", "Cancelled")) {
            AuditLog.record(
                task[0], task[2], taskId, "task",
                if (status == "Completed") "任务完成" else if (status == "Failed") "任务失败" else "任务取消",
                task[1], "状态：$status", createdAt = Db.now()
            )
        }
        when (status) {
            "Completed" -> run {
                val names = deliverableNames(task[3])
                val content = if (names.isEmpty()) "任务已完成，可查看交付物。" else "交付物：" + names.joinToString("、")
                Notifier.create(task[0], "任务完成：${task[1]}", content, "task_done", "task_done", taskId)
            }
            "Failed" -> Notifier.create(
                task[0], "任务失败：${task[1]}", p.str("error") ?: "任务执行异常，请查看详情。", "task_failed", "task_failed", taskId
            )
            "WaitingApproval" -> Notifier.create(
                task[0], "需要审批：${task[1]}", p.str("detail") ?: "智能体请求权限，请确认。", "approval", "approval", taskId
            )
            else -> {}
        }
        log.info("任务 {} 状态 -> {}", taskId, status)
    }

    private fun handleMessage(p: JsonObject) {
        val taskId = p.str("taskId") ?: return
        val content = p.str("content") ?: return
        val role = p.str("role") ?: "assistant"
        Db.exec(
            "INSERT INTO message(id,task_id,role,content,created_at) VALUES(?,?,?,?,?)",
            Db.uuid(), taskId, role, content, Db.now()
        )
        Db.exec("UPDATE task SET updated_at = ? WHERE id = ?", Db.now(), taskId)
        refreshTaskSummary(taskId)
    }

    private fun handleArtifacts(p: JsonObject) {
        val taskId = p.str("taskId") ?: return
        val artifacts = p["artifacts"] ?: return
        Db.exec("UPDATE task SET artifacts_json = ?, updated_at = ? WHERE id = ?", artifacts.toString(), Db.now(), taskId)
        // 为交付物生成/保存可下载文件（如设备未单独上传真实文件则生成对应格式的演示内容）
        runCatching { ArtifactStore.ensureBlobsForTask(taskId, artifacts.toString()) }
            .onFailure { log.warn("生成交付物文件失败: {}", it.message) }
        // 审计：生成交付物事件
        val owner = Db.one("SELECT user_id, device_id FROM task WHERE id = ?", taskId) { it.getString(1) to it.getString(2) }
        (artifacts as? JsonArray)?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val name = o.str("name") ?: return@forEach
            AuditLog.record(
                owner?.first, owner?.second, taskId, "artifact", "生成交付物", name,
                o.str("summary") ?: "交付物已生成", createdAt = Db.now()
            )
        }
    }

    private fun handlePermission(p: JsonObject) {
        val taskId = p.str("taskId") ?: return
        val title = p.str("title") ?: "需要审批"
        val detail = p.str("detail") ?: "智能体请求执行敏感操作"
        Db.exec("UPDATE task SET status = 'WaitingApproval', updated_at = ? WHERE id = ?", Db.now(), taskId)
        val task = Db.one("SELECT user_id, title FROM task WHERE id = ?", taskId) { it.getString(1) to it.getString(2) } ?: return
        Notifier.create(task.first, "需要审批：${task.second}", "$title · $detail", "approval", "approval", taskId)
    }

    /** 下发指令：在线立即发送，离线落库等待。返回是否即时送达。 */
    fun enqueue(deviceId: String, userId: String, taskId: String?, payload: JsonObject): Boolean {
        val id = Db.uuid()
        val now = Db.now()
        Db.exec(
            "INSERT INTO device_command(id,device_id,user_id,task_id,payload,status,created_at,expires_at) VALUES(?,?,?,?,?,?,?,?)",
            id, deviceId, userId, taskId, payload.toString(), "pending", now, now + 24 * 3600_000L
        )
        val conn = conns[deviceId] ?: return false
        return try {
            kotlinx.coroutines.runBlocking {
                conn.session.send(Frame.Text(payload.toString()))
                Db.exec("UPDATE device_command SET status = 'sent' WHERE id = ?", id)
            }
            true
        } catch (e: Exception) {
            log.warn("指令即时下发失败: {}", e.message)
            false
        }
    }

    suspend fun sendToDevice(deviceId: String, payload: JsonObject): Boolean {
        val conn = conns[deviceId] ?: return false
        return try {
            conn.session.send(Frame.Text(payload.toString()))
            true
        } catch (e: Exception) {
            log.warn("下发失败 device={}: {}", deviceId, e.message)
            false
        }
    }

    private suspend fun flushPending(deviceId: String, session: DefaultWebSocketServerSession) {
        val now = Db.now()
        Db.exec("DELETE FROM device_command WHERE expires_at < ? AND status = 'pending'", now)
        val pending = Db.list(
            "SELECT id, payload FROM device_command WHERE device_id = ? AND status = 'pending' ORDER BY created_at ASC LIMIT 50",
            deviceId
        ) { it.getString(1) to it.getString(2) }
        pending.forEach { (id, payload) ->
            try {
                session.send(Frame.Text(payload))
                Db.exec("UPDATE device_command SET status = 'sent' WHERE id = ?", id)
            } catch (e: Exception) {
                log.warn("补发指令失败: {}", e.message)
            }
        }
        if (pending.isNotEmpty()) log.info("已补发 {} 条离线指令到 {}", pending.size, deviceId)
    }

    /** 管理端/移动端可见的在线状态。 */
    fun statusOf(deviceId: String): String = if (isOnline(deviceId)) "online" else "offline"
}
