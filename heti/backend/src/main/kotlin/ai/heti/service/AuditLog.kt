package ai.heti.service

import ai.heti.db.Db

/** 用户行为审计事件记录（用于运营后台“用户审计”）。 */
object AuditLog {
    fun record(
        userId: String?,
        deviceId: String?,
        taskId: String?,
        category: String,
        action: String,
        target: String? = null,
        detail: String? = null,
        model: String? = null,
        promptTokens: Long = 0,
        completionTokens: Long = 0,
        totalTokens: Long = 0,
        durationMs: Long = 0,
        status: String = "success",
        createdAt: Long = Db.now(),
    ): String {
        val id = Db.uuid()
        Db.exec(
            "INSERT INTO audit_event(id,user_id,device_id,task_id,category,action,target,detail,model,prompt_tokens,completion_tokens,total_tokens,duration_ms,status,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id, userId, deviceId, taskId, category, action, target?.take(300), detail?.take(4000), model?.take(128),
            promptTokens, completionTokens, totalTokens, durationMs, status, createdAt
        )
        return id
    }
}
