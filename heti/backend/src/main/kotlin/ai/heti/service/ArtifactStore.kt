package ai.heti.service

import ai.heti.db.Db
import ai.heti.util.J
import ai.heti.util.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream

/**
 * 运营后台交付物文件仓库：为任务交付物保存可下载的真实文件内容。
 * 设备端可上传真实文件；演示/种子任务在启动时按扩展名生成可打开的 DOCX/XLSX/PPTX 或文本文件。
 */
object ArtifactStore {
    private val log = LoggerFactory.getLogger(ArtifactStore::class.java)

    fun ensureBlobsForTask(taskId: String, artifactsJson: String?) {
        val arr = runCatching { J.parseToJsonElement(artifactsJson ?: "[]") as? JsonArray }.getOrNull() ?: return
        arr.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return@forEach
            if (Db.count("SELECT COUNT(*) FROM artifact_blob WHERE task_id=? AND name=?", taskId, name) > 0L) return@forEach
            val type = o.str("type") ?: "File"
            val summary = o.str("summary") ?: "由核体 - HeTi 智能体生成的交付物"
            val (bytes, mime) = generate(name, type, summary)
            save(taskId, name, mime, bytes)
        }
    }

    fun save(taskId: String, name: String, mime: String, bytes: ByteArray) {
        val existing = Db.one("SELECT id FROM artifact_blob WHERE task_id=? AND name=?", taskId, name) { it.getString(1) }
        if (existing != null) {
            Db.exec("UPDATE artifact_blob SET mime=?, size_bytes=?, content=? WHERE id=?", mime, bytes.size.toLong(), bytes, existing)
        } else {
            Db.exec(
                "INSERT INTO artifact_blob(id,task_id,name,mime,size_bytes,content,created_at) VALUES(?,?,?,?,?,?,?)",
                Db.uuid(), taskId, name, mime, bytes.size.toLong(), bytes, Db.now()
            )
        }
    }

    fun load(taskId: String, name: String): Pair<ByteArray, String>? =
        Db.one("SELECT content, mime FROM artifact_blob WHERE task_id=? AND name=? ORDER BY created_at DESC", taskId, name) {
            (it.getBytes(1) ?: ByteArray(0)) to (it.getString(2) ?: "application/octet-stream")
        }

    fun ensureAllDemoBlobs() {
        val tasks = Db.list("SELECT id, artifacts_json FROM task WHERE artifacts_json IS NOT NULL AND artifacts_json <> '' AND artifacts_json <> '[]'") {
            it.getString(1) to it.getString(2)
        }
        var count = 0
        tasks.forEach { (id, json) ->
            val before = Db.count("SELECT COUNT(*) FROM artifact_blob WHERE task_id=?", id)
            ensureBlobsForTask(id, json)
            count += (Db.count("SELECT COUNT(*) FROM artifact_blob WHERE task_id=?", id) - before).toInt()
        }
        if (count > 0) log.info("已生成 {} 个演示交付物文件", count)
    }

    private fun generate(name: String, type: String, summary: String): Pair<ByteArray, String> {
        val ext = name.substringAfterLast('.', "").lowercase()
        return runCatching {
            when (ext) {
                "docx" -> docx(name, summary) to "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "xlsx" -> xlsx(name, summary) to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                "pptx" -> pptx(name, summary) to "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                "csv" -> csv(summary) to "text/csv; charset=utf-8"
                "json" -> "{\n  \"title\": \"${name.replace("\"", "")}\",\n  \"summary\": \"${summary.replace("\"", "")}\",\n  \"generatedBy\": \"HeTi\"\n}\n".toByteArray(Charsets.UTF_8) to "application/json; charset=utf-8"
                "md" -> "# $name\n\n$summary\n\n> 由核体 - HeTi 智能体生成。\n".toByteArray(Charsets.UTF_8) to "text/markdown; charset=utf-8"
                else -> "$name\n\n$summary\n\n由核体 - HeTi 智能体生成。\n".toByteArray(Charsets.UTF_8) to "text/plain; charset=utf-8"
            }
        }.getOrElse {
            log.warn("生成交付物文件失败，降级为文本: {} ({})", name, it.message)
            "$name\n\n$summary\n".toByteArray(Charsets.UTF_8) to "text/plain; charset=utf-8"
        }
    }

    private fun docx(name: String, summary: String): ByteArray {
        XWPFDocument().use { doc ->
            doc.createParagraph().apply {
                val run = createRun()
                run.setText(name.substringBeforeLast('.'))
                run.isBold = true
                run.fontSize = 18
            }
            doc.createParagraph().createRun().setText(summary)
            doc.createParagraph().createRun().setText("本文件由核体 - HeTi 智能体根据任务结果自动生成，可在运营后台或客户端在线查看与下载。")
            val out = ByteArrayOutputStream()
            doc.write(out)
            return out.toByteArray()
        }
    }

    private fun xlsx(name: String, summary: String): ByteArray {
        XSSFWorkbook().use { wb ->
            val sheet = wb.createSheet(name.substringBeforeLast('.').take(28).ifBlank { "Sheet1" })
            sheet.createRow(0).apply {
                createCell(0).setCellValue("项目")
                createCell(1).setCellValue("内容")
            }
            sheet.createRow(1).apply {
                createCell(0).setCellValue("交付物")
                createCell(1).setCellValue(name)
            }
            sheet.createRow(2).apply {
                createCell(0).setCellValue("摘要")
                createCell(1).setCellValue(summary)
            }
            sheet.createRow(3).apply {
                createCell(0).setCellValue("来源")
                createCell(1).setCellValue("核体 - HeTi 智能体")
            }
            val out = ByteArrayOutputStream()
            wb.write(out)
            return out.toByteArray()
        }
    }

    private fun pptx(name: String, summary: String): ByteArray {
        XMLSlideShow().use { ppt ->
            val layout = ppt.slideMasters.firstOrNull()?.getLayout(org.apache.poi.xslf.usermodel.SlideLayout.TITLE_AND_CONTENT)
            val slide = ppt.createSlide(layout)
            val shapes = slide.shapes.filterIsInstance<org.apache.poi.xslf.usermodel.XSLFTextShape>()
            shapes.getOrNull(0)?.text = name.substringBeforeLast('.')
            shapes.getOrNull(1)?.text = summary
            val out = ByteArrayOutputStream()
            ppt.write(out)
            return out.toByteArray()
        }
    }

    private fun csv(summary: String): ByteArray =
        ("字段,说明\n标题,$summary\n类型,数据集\n来源,核体 - HeTi 智能体\n").toByteArray(Charsets.UTF_8)
}
