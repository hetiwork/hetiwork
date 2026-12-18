package ai.heti.service

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.*
import java.io.ByteArrayInputStream

data class DocSectionDraft(
    val anchor: String,
    val headingPath: String,
    val content: String,
    val summary: String,
    val tokens: Int
)

object DocsService {
    private const val MAX_MARKDOWN = 2_000_000
    private const val MAX_SECTION_CHARS = 3500
    private const val TARGET_CHUNK = 1200

    fun convertToMarkdown(fileName: String, mime: String, bytes: ByteArray): String {
        if (bytes.size > 25 * 1024 * 1024) throw IllegalArgumentException("文件超过 25MB 限制")
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val md = when {
            ext == "md" || ext == "markdown" || mime.contains("markdown") -> String(bytes, Charsets.UTF_8)
            ext == "txt" || mime.startsWith("text/plain") -> String(bytes, Charsets.UTF_8)
            ext == "docx" || mime.contains("wordprocessingml") -> docxToMarkdown(bytes)
            ext == "xlsx" || mime.contains("spreadsheetml") -> xlsxToMarkdown(bytes)
            ext == "pdf" || mime.contains("pdf") -> pdfToMarkdown(bytes)
            else -> throw IllegalArgumentException("暂不支持的文件类型：$ext（支持 docx/pdf/xlsx/md/txt）")
        }
        if (md.length > MAX_MARKDOWN) throw IllegalArgumentException("转换后的正文超过 2MB 限制")
        return md
    }

    private fun headingLevel(style: String?): Int {
        val s = (style ?: "").lowercase().replace(" ", "")
        if (s.isEmpty()) return 0
        if (s.contains("title") || s.contains("标题")) return 1
        val digits = s.filter { it.isDigit() }
        return when {
            s.contains("heading") || s.contains("标题") -> digits.toIntOrNull()?.coerceIn(1, 4) ?: 1
            else -> 0
        }
    }

    private fun docxToMarkdown(bytes: ByteArray): String {
        val sb = StringBuilder()
        XWPFDocument(ByteArrayInputStream(bytes)).use { doc ->
            for (element in doc.bodyElements) {
                when (element) {
                    is XWPFParagraph -> {
                        val text = element.text.trim()
                        if (text.isNotEmpty()) {
                            val level = headingLevel(element.style)
                            if (level > 0) {
                                sb.append("#".repeat(level)).append(' ').append(text).append("\n\n")
                            } else if ((element.style ?: "").lowercase().contains("list")) {
                                sb.append("- ").append(text).append('\n')
                            } else {
                                sb.append(text).append("\n\n")
                            }
                        }
                    }
                    is XWPFTable -> {
                        val rows = element.rows.map { row ->
                            row.tableCells.map { it.text.replace("|", "\\|").replace("\n", " ").trim() }
                        }.filter { it.isNotEmpty() }
                        if (rows.isNotEmpty()) {
                            val cols = rows.maxOf { it.size }
                            fun line(cells: List<String>): String = "| " + (0 until cols).joinToString(" | ") { i -> cells.getOrElse(i) { "" } } + " |"
                            sb.append(line(rows.first())).append('\n')
                            sb.append("| ").append((0 until cols).joinToString(" | ") { "---" }).append(" |\n")
                            rows.drop(1).forEach { sb.append(line(it)).append('\n') }
                            sb.append('\n')
                        }
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    private fun cellText(cell: org.apache.poi.ss.usermodel.Cell): String {
        return try {
            when (cell.cellType) {
                CellType.STRING -> cell.stringCellValue
                CellType.NUMERIC -> {
                    val v = cell.numericCellValue
                    if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
                }
                CellType.BOOLEAN -> cell.booleanCellValue.toString()
                else -> ""
            }.replace("|", "\\|").replace("\n", " ").trim()
        } catch (_: Exception) { "" }
    }

    private fun xlsxToMarkdown(bytes: ByteArray): String {
        val sb = StringBuilder()
        XSSFWorkbook(ByteArrayInputStream(bytes)).use { wb ->
            for (sheetIndex in 0 until wb.numberOfSheets) {
                val sheet = wb.getSheetAt(sheetIndex)
                sb.append("## ").append(sheet.sheetName).append("\n\n")
                val rows = mutableListOf<List<String>>()
                var lastCol = 0
                val rowLimit = minOf(sheet.lastRowNum, 1999)
                for (r in 0..rowLimit) {
                    val row = sheet.getRow(r) ?: continue
                    lastCol = maxOf(lastCol, row.lastCellNum.toInt())
                    if (lastCol > 200) lastCol = 200
                }
                for (r in 0..rowLimit) {
                    val row = sheet.getRow(r) ?: continue
                    val cells = (0 until lastCol).map { c -> row.getCell(c)?.let { cellText(it) } ?: "" }
                    if (cells.any { it.isNotEmpty() }) rows.add(cells)
                }
                if (rows.isNotEmpty()) {
                    fun line(cells: List<String>): String = "| " + cells.joinToString(" | ") + " |"
                    sb.append(line(rows.first())).append('\n')
                    sb.append("| ").append(rows.first().joinToString(" | ") { "---" }).append(" |\n")
                    rows.drop(1).forEach { sb.append(line(it)).append('\n') }
                    sb.append('\n')
                }
            }
        }
        return sb.toString().trim()
    }

    private fun pdfToMarkdown(bytes: ByteArray): String {
        PDDocument.load(ByteArrayInputStream(bytes)).use { pdf ->
            val stripper = PDFTextStripper()
            val text = stripper.getText(pdf)
            return text.replace("\r\n", "\n")
                .split(Regex("\\n{3,}"))
                .joinToString("\n\n") { it.trim() }
                .trim()
        }
    }

    fun plainText(markdown: String): String {
        return markdown
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("[#>*`_\\[\\]()|~-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun summaryOf(markdown: String, max: Int = 300): String {
        val text = plainText(markdown)
        return if (text.length <= max) text else text.take(max) + "…"
    }

    fun sectionize(markdown: String): List<DocSectionDraft> {
        val lines = markdown.replace("\r\n", "\n").split('\n')
        data class RawSection(val path: String, val content: StringBuilder)
        val sections = mutableListOf<RawSection>()
        val stack = mutableListOf<Pair<Int, String>>()
        var current: RawSection? = null
        val preamble = StringBuilder()

        fun flush() {
            current?.let { c ->
                val content = c.content.toString().trim()
                if (content.isNotEmpty()) sections.add(RawSection(c.path, StringBuilder(content)))
            }
            current = null
        }

        for (line in lines) {
            val m = Regex("^(#{1,4})\\s+(.*)$").matchEntire(line)
            if (m != null) {
                flush()
                val level = m.groupValues[1].length
                while (stack.isNotEmpty() && stack.last().first >= level) stack.removeAt(stack.lastIndex)
                stack.add(level to m.groupValues[2].trim())
                current = RawSection(stack.joinToString(" > ") { it.second }, StringBuilder())
            } else {
                if (current != null) current!!.content.append(line).append('\n')
                else preamble.append(line).append('\n')
            }
        }
        flush()
        val preambleText = preamble.toString().trim()
        if (preambleText.isNotEmpty()) {
            sections.add(0, RawSection("正文", StringBuilder(preambleText)))
        }
        if (sections.isEmpty() && markdown.isNotBlank()) {
            sections.add(RawSection("正文", StringBuilder(markdown.trim())))
        }

        val result = mutableListOf<DocSectionDraft>()
        var index = 0
        for (sec in sections) {
            val chunks = splitLong(sec.content.toString(), MAX_SECTION_CHARS, TARGET_CHUNK)
            chunks.forEachIndexed { i, chunk ->
                index++
                val path = if (chunks.size > 1) "${sec.path}（${i + 1}/${chunks.size}）" else sec.path
                result.add(
                    DocSectionDraft(
                        anchor = "sec-$index",
                        headingPath = path,
                        content = chunk,
                        summary = summaryOf(chunk, 160),
                        tokens = (chunk.length / 2).coerceAtLeast(1)
                    )
                )
            }
        }
        return result
    }

    private fun splitLong(text: String, maxChars: Int, target: Int): List<String> {
        if (text.length <= maxChars) return listOf(text.trim()).filter { it.isNotEmpty() }
        val paras = text.split(Regex("\\n\\s*\\n"))
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        for (p in paras) {
            if (buf.isNotEmpty() && buf.length + p.length + 2 > target) {
                out.add(buf.toString().trim())
                buf.clear()
            }
            if (p.length > maxChars) {
                var start = 0
                while (start < p.length) {
                    val end = minOf(start + maxChars, p.length)
                    out.add(p.substring(start, end))
                    start = end
                }
            } else {
                if (buf.isNotEmpty()) buf.append("\n\n")
                buf.append(p)
            }
        }
        if (buf.isNotEmpty()) out.add(buf.toString().trim())
        return out.filter { it.isNotEmpty() }
    }
}
