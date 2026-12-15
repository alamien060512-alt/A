package app.kiln.core.export

import app.kiln.core.text.Markdown
import app.kiln.core.text.MdBlock
import app.kiln.core.text.MdSpan
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A grid of cells, from a Markdown table or a CSV/TSV block. */
data class Sheet(val name: String, val rows: List<List<String>>)

/** Finds tabular data in a reply, so "make me a spreadsheet" can become a real .xlsx. */
object Tables {
    fun extract(markdown: String): List<Sheet> {
        val out = ArrayList<Sheet>()
        Markdown.parse(markdown).forEach { b ->
            when (b) {
                is MdBlock.Table -> out += Sheet("Sheet${out.size + 1}", (if (b.header.isNotEmpty()) listOf(b.header) else emptyList()) + b.rows)
                is MdBlock.Code -> {
                    val lang = b.language.lowercase()
                    if (lang == "csv" || lang == "tsv") out += Sheet("Sheet${out.size + 1}", parseDelimited(b.code, if (lang == "tsv") '\t' else ','))
                }
                else -> {}
            }
        }
        return out.filter { it.rows.isNotEmpty() }
    }

    /** RFC 4180-style: quotes, doubled quotes, delimiters and newlines inside quotes. */
    fun parseDelimited(text: String, sep: Char): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row.add(cell.toString()); cell.clear() }
        fun endRow() { endCell(); if (row.any { it.isNotEmpty() } || row.size > 1) rows.add(row); row = ArrayList() }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == sep -> endCell()
                !quoted && c == '\n' -> endRow()
                !quoted && c == '\r' -> {}
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }
}

private fun esc(s: String): String = buildString {
    for (ch in s) when {
        ch == '&' -> append("&amp;"); ch == '<' -> append("&lt;"); ch == '>' -> append("&gt;"); ch == '"' -> append("&quot;")
        ch.code < 32 && ch != '\n' && ch != '\t' -> {}   // control characters are not valid XML
        else -> append(ch)
    }
}

private fun ZipOutputStream.file(name: String, text: String) { putNextEntry(ZipEntry(name)); write(text.toByteArray(Charsets.UTF_8)); closeEntry() }

/** Writes a minimal but valid .xlsx (Excel, LibreOffice, Google Sheets, Numbers all open it). */
object XlsxWriter {
    fun colName(i: Int): String { var n = i; val sb = StringBuilder(); do { sb.insert(0, 'A' + n % 26); n = n / 26 - 1 } while (n >= 0); return sb.toString() }

    fun sheetName(raw: String, used: Set<String>): String {
        var base = raw.replace(Regex("[\\[\\]:*?/\\\\]"), " ").trim().take(28).ifBlank { "Sheet" }
        var n = base; var k = 2
        while (n.lowercase() in used) n = "$base ${k++}"
        return n
    }

    private val number = Regex("""^-?\d{1,15}(\.\d+)?$""")

    fun write(sheets: List<Sheet>, out: OutputStream) {
        val list = sheets.ifEmpty { listOf(Sheet("Sheet1", emptyList())) }
        val names = ArrayList<String>()
        list.forEach { names += sheetName(it.name, names.map(String::lowercase).toSet()) }
        ZipOutputStream(out).use { z ->
            z.file("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>${list.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" }}</Types>""")
            z.file("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            z.file("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>${names.indices.joinToString("") { """<sheet name="${esc(names[it])}" sheetId="${it + 1}" r:id="rId${it + 1}"/>""" }}</sheets></workbook>""")
            z.file("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">${list.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" }}<Relationship Id="rId${list.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            // Style 1 = bold (the header row).
            z.file("xl/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs></styleSheet>""")
            list.forEachIndexed { si, sh ->
                val cols = sh.rows.maxOfOrNull { it.size } ?: 0
                val sb = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
                sb.append("<cols>").append((0 until cols).joinToString("") { c ->
                    val w = ((sh.rows.take(200).maxOfOrNull { it.getOrNull(c)?.length ?: 0 } ?: 8) + 2).coerceIn(8, 60)
                    """<col min="${c + 1}" max="${c + 1}" width="$w" customWidth="1"/>"""
                }).append("</cols>").let { if (cols == 0) sb.setLength(sb.length - "<cols></cols>".length) }
                sb.append("<sheetData>")
                sh.rows.forEachIndexed { r, row ->
                    sb.append("""<row r="${r + 1}">""")
                    row.forEachIndexed { c, v ->
                        if (v.isEmpty()) return@forEachIndexed
                        val ref = colName(c) + (r + 1)
                        val style = if (r == 0 && sh.rows.size > 1) """ s="1"""" else ""
                        val t = v.trim()
                        if (number.matches(t) && !(t.length > 1 && t.startsWith("0") && !t.startsWith("0.")))
                            sb.append("""<c r="$ref"$style><v>$t</v></c>""")
                        else sb.append("""<c r="$ref"$style t="inlineStr"><is><t xml:space="preserve">${esc(v)}</t></is></c>""")
                    }
                    sb.append("</row>")
                }
                sb.append("</sheetData></worksheet>")
                z.file("xl/worksheets/sheet${si + 1}.xml", sb.toString())
            }
        }
    }
}

/** Writes a .docx from Markdown: headings, paragraphs with bold/italic/code, lists, quotes, code blocks and tables. */
object DocxWriter {
    private fun runs(text: String, size: Int? = null, bold: Boolean = false, mono: Boolean = false): String {
        fun run(t: String, b: Boolean, i: Boolean, m: Boolean): String {
            val props = buildString {
                if (m) append("""<w:rFonts w:ascii="Consolas" w:hAnsi="Consolas"/>""")
                if (b || bold) append("<w:b/>")
                if (i) append("<w:i/>")
                if (size != null) append("""<w:sz w:val="$size"/>""")
            }
            val parts = t.split('\n')
            return "<w:r>${if (props.isNotEmpty()) "<w:rPr>$props</w:rPr>" else ""}" +
                parts.joinToString("<w:br/>") { """<w:t xml:space="preserve">${esc(it)}</w:t>""" } + "</w:r>"
        }
        return Markdown.spans(text).joinToString("") { sp ->
            when (sp) {
                is MdSpan.Text -> run(sp.text, false, false, mono)
                is MdSpan.Bold -> run(sp.text, true, false, mono)
                is MdSpan.Italic -> run(sp.text, false, true, mono)
                is MdSpan.InlineCode -> run(sp.text, false, false, true)
                is MdSpan.Link -> run("${sp.text} (${sp.url})", false, false, mono)
            }
        }
    }

    private fun para(inner: String, ppr: String = "") = "<w:p>${if (ppr.isNotEmpty()) "<w:pPr>$ppr</w:pPr>" else ""}$inner</w:p>"

    fun body(markdown: String): String = buildString {
        Markdown.parse(markdown).forEach { b ->
            when (b) {
                is MdBlock.Heading -> append(para(runs(b.text, size = when (b.level) { 1 -> 40; 2 -> 32; 3 -> 28; else -> 24 }, bold = true), """<w:spacing w:before="240" w:after="80"/>"""))
                is MdBlock.Paragraph -> append(para(runs(b.text), """<w:spacing w:after="120"/>"""))
                is MdBlock.ListItem -> append(para(runs((if (b.ordered) b.marker else "•") + " " + b.text), """<w:ind w:left="${360 + b.indent * 360}" w:hanging="260"/>"""))
                is MdBlock.Quote -> append(para(runs(b.text), """<w:ind w:left="480"/><w:pBdr><w:left w:val="single" w:sz="12" w:space="8" w:color="999999"/></w:pBdr>"""))
                is MdBlock.Code -> b.code.split('\n').forEach { append(para(runs(it.ifEmpty { " " }, size = 20, mono = true), """<w:shd w:val="clear" w:color="auto" w:fill="F0F0F0"/><w:spacing w:after="0"/>""")) }
                MdBlock.Rule -> append(para("", """<w:pBdr><w:bottom w:val="single" w:sz="6" w:space="1" w:color="999999"/></w:pBdr>"""))
                is MdBlock.Table -> {
                    val all = (if (b.header.isNotEmpty()) listOf(b.header) else emptyList()) + b.rows
                    append("""<w:tbl><w:tblPr><w:tblBorders>""" + listOf("top", "left", "bottom", "right", "insideH", "insideV").joinToString("") { """<w:$it w:val="single" w:sz="4" w:color="999999"/>""" } + """</w:tblBorders></w:tblPr>""")
                    all.forEachIndexed { r, row ->
                        append("<w:tr>")
                        row.forEach { c -> append("<w:tc>" + para(runs(c, bold = r == 0 && b.header.isNotEmpty())) + "</w:tc>") }
                        append("</w:tr>")
                    }
                    append("</w:tbl>").append(para(""))
                }
            }
        }
    }

    fun write(markdown: String, out: OutputStream) {
        ZipOutputStream(out).use { z ->
            z.file("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
            z.file("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            z.file("word/document.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>${body(markdown)}<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>""")
        }
    }
}
