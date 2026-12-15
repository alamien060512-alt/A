package app.kiln.chat

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import app.kiln.core.export.DocxWriter
import app.kiln.core.export.Tables
import app.kiln.core.export.XlsxWriter
import app.kiln.core.text.CodeFiles
import app.kiln.core.text.Markdown
import app.kiln.core.text.MdBlock
import app.kiln.core.text.MdSpan
import app.kiln.ui.components.SvgRender
import java.io.OutputStream

/** Turns a reply into a file the user can keep or send: Word, PDF, Excel, text or a .zip of its code. */
object MessageExport {
    enum class Format(val label: String, val ext: String, val mime: String) {
        Word("Word document", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        Pdf("PDF", "pdf", "application/pdf"),
        Excel("Excel spreadsheet", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
        Zip("Code files (.zip)", "zip", "application/zip"),
        Text("Plain text", "txt", "text/plain"),
    }

    fun available(markdown: String): List<Format> = buildList {
        add(Format.Word); add(Format.Pdf)
        if (Tables.extract(markdown).isNotEmpty()) add(Format.Excel)
        if (CodeFiles.extract(markdown).isNotEmpty()) add(Format.Zip)
        add(Format.Text)
    }

    fun fileName(title: String, f: Format): String =
        title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().take(40).ifBlank { "Kiln" } + "." + f.ext

    fun write(f: Format, markdown: String, out: OutputStream) {
        when (f) {
            Format.Word -> DocxWriter.write(markdown, out)
            Format.Pdf -> pdf(markdown, out)
            Format.Excel -> XlsxWriter.write(Tables.extract(markdown), out)
            Format.Zip -> CodeFiles.zip(CodeFiles.unique(CodeFiles.extract(markdown)), out)
            Format.Text -> out.write(markdown.toByteArray())
        }
    }

    // ------------------------------------------------------------------ PDF

    private const val PageW = 595; private const val PageH = 842; private const val Margin = 48
    private const val ContentW = PageW - 2 * Margin

    private class Pager(val doc: PdfDocument) {
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = Margin.toFloat()
        var n = 0
        fun ensure(): Canvas {
            if (canvas == null) { n++; page = doc.startPage(PdfDocument.PageInfo.Builder(PageW, PageH, n).create()); canvas = page!!.canvas; y = Margin.toFloat() }
            return canvas!!
        }
        fun newPage() { page?.let { doc.finishPage(it) }; page = null; canvas = null }
        fun room() = PageH - Margin - y
        fun finish() { page?.let { doc.finishPage(it) }; page = null; canvas = null }
    }

    private fun spanned(text: String, paint: TextPaint, bold: Boolean = false): CharSequence {
        val sb = SpannableStringBuilder()
        for (s in Markdown.spans(text)) {
            val start = sb.length
            when (s) {
                is MdSpan.Text -> sb.append(s.text)
                is MdSpan.Bold -> { sb.append(s.text); sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                is MdSpan.Italic -> { sb.append(s.text); sb.setSpan(StyleSpan(Typeface.ITALIC), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                is MdSpan.InlineCode -> { sb.append(s.text); sb.setSpan(TypefaceSpan("monospace"), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                is MdSpan.Link -> sb.append("${s.text} (${s.url})")
            }
        }
        if (bold) sb.setSpan(StyleSpan(Typeface.BOLD), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    private fun layout(text: CharSequence, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setLineSpacing(2f, 1f).setIncludePad(false)
            .setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()

    /** Draws [l] at [x], continuing onto new pages between lines. [bg] fills behind each chunk. */
    private fun draw(p: Pager, l: StaticLayout, x: Float, bg: Int? = null, after: Float = 6f) {
        var line = 0
        while (line < l.lineCount) {
            if (p.room() < l.getLineBottom(line) - l.getLineTop(line)) { p.newPage() }
            val c = p.ensure()
            var last = line
            val top = l.getLineTop(line)
            while (last + 1 < l.lineCount && l.getLineBottom(last + 1) - top <= p.room()) last++
            val h = (l.getLineBottom(last) - top).toFloat()
            if (bg != null) c.drawRect(x - 4, p.y - 2, x + l.width + 4, p.y + h + 2, Paint().apply { color = bg })
            c.save(); c.translate(x, p.y - top); c.clipRect(0f, top.toFloat(), l.width.toFloat(), l.getLineBottom(last).toFloat()); l.draw(c); c.restore()
            p.y += h; line = last + 1
            if (line < l.lineCount) p.newPage()
        }
        p.y += after
    }

    fun pdf(markdown: String, out: OutputStream) {
        val doc = PdfDocument()
        val p = Pager(doc)
        fun paint(size: Float, bold: Boolean = false, mono: Boolean = false, color: Int = Color.BLACK) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = if (mono) Typeface.MONOSPACE else if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
        }
        for (b in Markdown.parse(markdown)) when (b) {
            is MdBlock.Heading -> { val sz = when (b.level) { 1 -> 20f; 2 -> 16f; else -> 13f }; p.y += 6; draw(p, layout(spanned(b.text, paint(sz, true), true), paint(sz, true), ContentW), Margin.toFloat(), after = 4f) }
            is MdBlock.Paragraph -> draw(p, layout(spanned(b.text, paint(11f)), paint(11f), ContentW), Margin.toFloat())
            is MdBlock.ListItem -> { val ind = 14 + b.indent * 14; draw(p, layout(spanned((if (b.ordered) b.marker else "•") + " " + b.text, paint(11f)), paint(11f), ContentW - ind), (Margin + ind).toFloat(), after = 3f) }
            is MdBlock.Quote -> draw(p, layout(spanned(b.text, paint(11f, color = Color.DKGRAY)), paint(11f, color = Color.DKGRAY), ContentW - 20), (Margin + 20).toFloat())
            is MdBlock.Code -> if (SvgRender.isSvg(b.language, b.code)) {
                SvgRender.bitmap(b.code, 900)?.let { bmp ->
                    val w = minOf(ContentW.toFloat(), 360f); val h = w * bmp.height / bmp.width
                    if (p.room() < h) p.newPage()
                    p.ensure().drawBitmap(bmp, null, android.graphics.RectF(Margin.toFloat(), p.y, Margin + w, p.y + h), null)
                    p.y += h + 8
                } ?: draw(p, layout(b.code, paint(9f, mono = true), ContentW - 8), (Margin + 4).toFloat(), Color.rgb(240, 240, 240), 8f)
            } else draw(p, layout(b.code.ifEmpty { " " }, paint(9f, mono = true), ContentW - 8), (Margin + 4).toFloat(), Color.rgb(240, 240, 240), 8f)
            MdBlock.Rule -> { val c = p.ensure(); c.drawLine(Margin.toFloat(), p.y, (PageW - Margin).toFloat(), p.y, Paint().apply { color = Color.GRAY }); p.y += 8 }
            is MdBlock.Table -> {
                val rows = (if (b.header.isNotEmpty()) listOf(b.header) else emptyList()) + b.rows
                val cols = rows.maxOfOrNull { it.size } ?: 1
                val cw = ContentW / cols
                val line = Paint().apply { color = Color.GRAY; strokeWidth = 0.5f }
                rows.forEachIndexed { r, row ->
                    val head = r == 0 && b.header.isNotEmpty()
                    val ls = (0 until cols).map { layout(spanned(row.getOrElse(it) { "" }, paint(10f, head), head), paint(10f, head), cw - 8) }
                    val h = (ls.maxOf { it.height } + 8).toFloat()
                    if (p.room() < h) p.newPage()
                    val c = p.ensure()
                    if (head) c.drawRect(Margin.toFloat(), p.y, (Margin + cw * cols).toFloat(), p.y + h, Paint().apply { color = Color.rgb(235, 235, 235) })
                    ls.forEachIndexed { i, l -> c.save(); c.translate((Margin + i * cw + 4).toFloat(), p.y + 4); l.draw(c); c.restore() }
                    for (i in 0..cols) c.drawLine((Margin + i * cw).toFloat(), p.y, (Margin + i * cw).toFloat(), p.y + h, line)
                    c.drawLine(Margin.toFloat(), p.y, (Margin + cw * cols).toFloat(), p.y, line); c.drawLine(Margin.toFloat(), p.y + h, (Margin + cw * cols).toFloat(), p.y + h, line)
                    p.y += h
                }
                p.y += 8
            }
        }
        p.ensure()   // an empty reply still gives a valid one-page PDF
        p.finish()
        doc.writeTo(out); doc.close()
    }
}
