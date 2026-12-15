package app.kiln.core.docs

import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Extracted text with page/sheet/slide boundaries kept, so answers can cite where they came from. */
data class DocText(val title: String, val sections: List<Section>) {
    data class Section(val label: String, val text: String)
    val fullText get() = sections.joinToString("\n\n") { it.text }
    val chars get() = sections.sumOf { it.text.length }
}

class DocumentException(message: String) : Exception(message)

enum class DocKind(val extensions: Set<String>) {
    Pdf(setOf("pdf")), Docx(setOf("docx")), Xlsx(setOf("xlsx")), Pptx(setOf("pptx")), Odf(setOf("odt", "ods", "odp")),
    Html(setOf("html", "htm")), Text(setOf("txt", "md", "markdown", "csv", "tsv", "json", "xml", "yaml", "yml", "log", "ini", "toml",
        "kt", "kts", "java", "py", "js", "ts", "c", "h", "cpp", "hpp", "rs", "go", "swift", "sh", "gradle", "css", "sql", "rb", "php"));

    companion object {
        fun of(name: String): DocKind? { val e = name.substringAfterLast('.', "").lowercase(); return entries.firstOrNull { e in it.extensions } }
    }
}

/**
 * Text extraction for Office Open XML (docx/xlsx/pptx), OpenDocument, HTML and plain
 * text, with no external libraries. PDF is handled by the app (PDFBox). Limits protect
 * against zip bombs: entries over [MaxEntry] bytes are skipped.
 */
object DocumentText {
    private const val MaxEntry = 50_000_000L

    fun extract(name: String, input: InputStream): DocText = when (DocKind.of(name)) {
        DocKind.Docx -> docx(name, input)
        DocKind.Xlsx -> xlsx(name, input)
        DocKind.Pptx -> pptx(name, input)
        DocKind.Odf -> odf(name, input)
        DocKind.Html -> DocText(name, listOf(DocText.Section("page", html(input.readBytes().toString(Charsets.UTF_8)))))
        DocKind.Text -> DocText(name, listOf(DocText.Section("text", input.readBytes().toString(Charsets.UTF_8))))
        DocKind.Pdf -> throw DocumentException("PDF needs the PDF reader.")
        null -> throw DocumentException(when (name.substringAfterLast('.', "").lowercase()) {
            "xls", "doc", "ppt" -> "$name is an old Office format. Open it and use Save As to make a .xlsx, .docx or .pptx, then attach that."
            "pages", "numbers", "key" -> "$name is an Apple format. Export it as PDF, .docx or .xlsx first."
            else -> "Kiln can't read $name. It reads PDF, Word, Excel, PowerPoint, OpenDocument, HTML, text, CSV and code files."
        })
    }

    private fun unzip(input: InputStream, want: (String) -> Boolean): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory && want(e.name)) {
                    val buf = java.io.ByteArrayOutputStream()
                    val b = ByteArray(16384); var total = 0L
                    while (true) { val n = z.read(b); if (n < 0) break; total += n; if (total > MaxEntry) throw DocumentException("${e.name} is too large."); buf.write(b, 0, n) }
                    out[e.name] = buf.toByteArray()
                }
            }
        }
        if (out.isEmpty()) throw DocumentException("Not a valid document (no content found).")
        return out
    }

    private fun xml(bytes: ByteArray): org.w3c.dom.Document {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = true
        // No external entities or DTDs (XXE).
        runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        f.isExpandEntityReferences = false
        return f.newDocumentBuilder().parse(bytes.inputStream())
    }

    private fun Node.walk(visit: (Element) -> Unit) {
        val kids = childNodes
        for (i in 0 until kids.length) { val k = kids.item(i); if (k is Element) { visit(k); k.walk(visit) } }
    }

    private fun docx(name: String, input: InputStream): DocText {
        val files = unzip(input) { it == "word/document.xml" }
        val doc = xml(files["word/document.xml"] ?: throw DocumentException("No document body."))
        val paras = ArrayList<String>()
        doc.documentElement.walk { e ->
            if (e.localName == "p") {
                val sb = StringBuilder()
                e.walk { r -> when (r.localName) { "t" -> sb.append(r.textContent); "tab" -> sb.append('\t'); "br" -> sb.append('\n') } }
                paras += sb.toString()
            }
        }
        return DocText(name, listOf(DocText.Section("document", paras.joinToString("\n").trim())))
    }

    private fun xlsx(name: String, input: InputStream): DocText {
        val files = unzip(input) { it == "xl/sharedStrings.xml" || it == "xl/workbook.xml" || (it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml")) }
        val shared = files["xl/sharedStrings.xml"]?.let { b ->
            val l = ArrayList<String>()
            xml(b).documentElement.walk { e -> if (e.localName == "si") { val sb = StringBuilder(); e.walk { t -> if (t.localName == "t") sb.append(t.textContent) }; l += sb.toString() } }
            l
        } ?: emptyList()
        val sheetNames = files["xl/workbook.xml"]?.let { b -> val l = ArrayList<String>(); xml(b).documentElement.walk { if (it.localName == "sheet") l += it.getAttribute("name") }; l } ?: emptyList()
        val sheets = files.keys.filter { it.startsWith("xl/worksheets/") }.sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        return DocText(name, sheets.mapIndexed { i, key ->
            val rows = ArrayList<String>()
            xml(files.getValue(key)).documentElement.walk { row ->
                if (row.localName == "row") {
                    val cells = ArrayList<String>()
                    row.walk { c ->
                        if (c.localName == "c") {
                            var v = ""
                            c.walk { x -> if (x.localName == "v" || (x.localName == "t" && c.getAttribute("t") == "inlineStr")) v = x.textContent }
                            // Empty cells are not stored, so place this one by its column letter (B7 -> 1).
                            val col = c.getAttribute("r").takeWhile { it.isLetter() }.uppercase().fold(0) { a, ch -> a * 26 + (ch - 'A' + 1) } - 1
                            while (col > cells.size) cells += ""
                            cells += if (c.getAttribute("t") == "s") shared.getOrElse(v.toIntOrNull() ?: -1) { v } else v
                        }
                    }
                    rows += cells.joinToString("\t")
                }
            }
            DocText.Section("sheet ${sheetNames.getOrElse(i) { "${i + 1}" }}", rows.joinToString("\n"))
        })
    }

    private fun pptx(name: String, input: InputStream): DocText {
        val files = unzip(input) { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
        val slides = files.keys.sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        return DocText(name, slides.mapIndexed { i, key ->
            val paras = ArrayList<String>()
            xml(files.getValue(key)).documentElement.walk { p ->
                if (p.localName == "p") { val sb = StringBuilder(); p.walk { t -> if (t.localName == "t") sb.append(t.textContent) }; if (sb.isNotBlank()) paras += sb.toString() }
            }
            DocText.Section("slide ${i + 1}", paras.joinToString("\n"))
        })
    }

    private fun odf(name: String, input: InputStream): DocText {
        val files = unzip(input) { it == "content.xml" }
        val doc = xml(files["content.xml"] ?: throw DocumentException("No content.xml."))
        val lines = ArrayList<String>()
        doc.documentElement.walk { e -> if (e.localName == "p" || e.localName == "h") lines += e.textContent }
        return DocText(name, listOf(DocText.Section("document", lines.joinToString("\n"))))
    }

    fun html(s: String): String = s
        .replace(Regex("(?is)<(script|style|noscript)[^>]*>.*?</\\1>"), " ")
        .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</h[1-6]>|</li>|</tr>"), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .lines().map { it.replace(Regex("[ \\t]+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}
