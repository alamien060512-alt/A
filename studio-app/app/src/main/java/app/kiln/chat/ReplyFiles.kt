package app.kiln.chat

import app.kiln.core.export.Tables
import app.kiln.core.text.CodeFiles
import app.kiln.core.text.FileIntent
import app.kiln.core.text.FileKind
import app.kiln.core.text.Markdown
import app.kiln.core.text.MdBlock
import java.io.File

/**
 * Builds the real files for a reply, so "give me a zip / PDF / Excel" gives a file card and not
 * instructions. What gets made depends on what was asked ([FileIntent]) and what the reply holds:
 * named code blocks (one file, or a .zip of several), Markdown tables (Excel, CSV), or the whole
 * reply as a document (PDF, Word, text).
 */
object ReplyFiles {
    fun title(reply: String, request: String): String {
        val heading = Markdown.parse(reply).filterIsInstance<MdBlock.Heading>().firstOrNull()?.text
        val raw = heading ?: request.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        return raw.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().take(40).ifBlank { "Kiln" }
    }

    /** Writes the files into [dir] and returns them. Never throws: a file that fails is skipped. */
    fun build(request: String, reply: String, dir: File): List<File> {
        if (reply.isBlank()) return emptyList()
        val kinds = FileIntent.detect(request)
        val code = CodeFiles.unique(CodeFiles.extract(reply)).filter { CodeFiles.safe(it.path) }
        val tables = Tables.extract(reply)
        val name = title(reply, request)
        val out = ArrayList<File>()
        dir.mkdirs()
        fun make(fileName: String, write: (java.io.OutputStream) -> Unit) {
            runCatching { File(dir, fileName).also { f -> f.outputStream().use(write); out += f } }
        }

        // Code: one file, or a zip when several (or when a zip was asked for).
        if (code.isNotEmpty() && FileIntent.asksForFiles(request)) {
            val real = code.filter { !it.path.startsWith("snippet.") }.ifEmpty { code }
            if (real.size == 1 && FileKind.Zip !in kinds) make(real[0].path.substringAfterLast('/')) { it.write(real[0].content.toByteArray()) }
            else make("$name.zip") { CodeFiles.zip(real, it) }
        }
        if (tables.isNotEmpty()) {
            if (FileKind.Excel in kinds) make("$name.xlsx") { MessageExport.write(MessageExport.Format.Excel, reply, it) }
            if (FileKind.Csv in kinds) make("$name.csv") { w -> w.write(csv(tables.first().rows).toByteArray()) }
        } else if (FileKind.Csv in kinds) {
            // The model may have written CSV text in a plain block.
            Markdown.parse(reply).filterIsInstance<MdBlock.Code>().firstOrNull { it.code.contains(',') }?.let { c -> make("$name.csv") { it.write(c.code.toByteArray()) } }
        }
        if (FileKind.Pdf in kinds) make("$name.pdf") { MessageExport.write(MessageExport.Format.Pdf, reply, it) }
        if (FileKind.Word in kinds) make("$name.docx") { MessageExport.write(MessageExport.Format.Word, reply, it) }
        if (FileKind.Text in kinds) make("$name.txt") { MessageExport.write(MessageExport.Format.Text, reply, it) }
        return out.filter { it.length() > 0 }
    }

    fun csv(rows: List<List<String>>): String = rows.joinToString("\r\n") { r ->
        r.joinToString(",") { c -> if (c.any { it == ',' || it == '"' || it == '\n' }) "\"" + c.replace("\"", "\"\"") + "\"" else c }
    }
}
