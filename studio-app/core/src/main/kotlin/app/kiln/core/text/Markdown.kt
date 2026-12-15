package app.kiln.core.text

/** Block-level Markdown, enough for model output: headings, code fences, lists, quotes, paragraphs. */
sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Code(val language: String, val code: String, val closed: Boolean) : MdBlock
    data class ListItem(val ordered: Boolean, val marker: String, val text: String, val indent: Int) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    /** A pipe table. [header] may be empty; every row has the header's column count. */
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

/** Inline spans inside a block. */
sealed interface MdSpan {
    data class Text(val text: String) : MdSpan
    data class Bold(val text: String) : MdSpan
    data class Italic(val text: String) : MdSpan
    data class InlineCode(val text: String) : MdSpan
    data class Link(val text: String, val url: String) : MdSpan
}

object Markdown {
    private val heading = Regex("""^(#{1,6})\s+(.*)$""")
    private val bullet = Regex("""^(\s*)([-*+])\s+(.*)$""")
    private val ordered = Regex("""^(\s*)(\d{1,9}[.)])\s+(.*)$""")
    private val tableSep = Regex("""^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$""")

    private fun cells(line: String): List<String> {
        val t = line.trim().removePrefix("|").removeSuffix("|")
        return t.split(Regex("(?<!\\\\)\\|")).map { it.trim().replace("\\|", "|") }
    }

    private val fence = Regex("""^\s*(```|~~~)\s*([\w+#.-]*)\s*$""")

    /** Works on partial (still streaming) text: an unclosed fence is a Code block with closed=false. */
    fun parse(src: String): List<MdBlock> {
        val out = mutableListOf<MdBlock>()
        val para = StringBuilder()
        fun flush() { if (para.isNotBlank()) out += MdBlock.Paragraph(para.toString().trim()); para.clear() }
        val lines = src.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val f = fence.matchEntire(line)
            if (f != null) {
                flush()
                val marker = f.groupValues[1]
                val code = StringBuilder()
                i++
                var closed = false
                while (i < lines.size) {
                    if (lines[i].trim() == marker) { closed = true; break }
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(lines[i]); i++
                }
                out += MdBlock.Code(f.groupValues[2], code.toString(), closed)
                i++; continue
            }
            if (line.contains('|') && i + 1 < lines.size && tableSep.matches(lines[i + 1]) && lines[i + 1].contains('-')) {
                flush()
                val header = cells(line)
                val rows = mutableListOf<List<String>>()
                var j = i + 2
                while (j < lines.size && lines[j].contains('|') && lines[j].isNotBlank()) {
                    val c = cells(lines[j])
                    rows += List(header.size) { k -> c.getOrElse(k) { "" } }
                    j++
                }
                out += MdBlock.Table(header, rows)
                i = j; continue
            }
            val h = heading.matchEntire(line)
            val b = bullet.matchEntire(line)
            val o = ordered.matchEntire(line)
            val t = line.trim()
            when {
                h != null -> { flush(); out += MdBlock.Heading(h.groupValues[1].length, h.groupValues[2].trim()) }
                t == "---" || t == "***" || t == "___" -> { flush(); out += MdBlock.Rule }
                b != null -> { flush(); out += MdBlock.ListItem(false, "•", b.groupValues[3], b.groupValues[1].length / 2) }
                o != null -> { flush(); out += MdBlock.ListItem(true, o.groupValues[2], o.groupValues[3], o.groupValues[1].length / 2) }
                line.startsWith(">") -> { flush(); out += MdBlock.Quote(line.removePrefix(">").trim()) }
                line.isBlank() -> flush()
                else -> { if (para.isNotEmpty()) para.append('\n'); para.append(line) }
            }
            i++
        }
        flush()
        return out
    }

    private val inline = Regex("""`([^`]+)`|\*\*([^*]+)\*\*|__([^_]+)__|\*([^*\s][^*]*)\*|\[([^\]]+)\]\(([^)\s]+)\)""")

    fun spans(text: String): List<MdSpan> {
        val out = mutableListOf<MdSpan>()
        var last = 0
        for (m in inline.findAll(text)) {
            if (m.range.first > last) out += MdSpan.Text(text.substring(last, m.range.first))
            val g = m.groupValues
            out += when {
                g[1].isNotEmpty() -> MdSpan.InlineCode(g[1])
                g[2].isNotEmpty() -> MdSpan.Bold(g[2])
                g[3].isNotEmpty() -> MdSpan.Bold(g[3])
                g[4].isNotEmpty() -> MdSpan.Italic(g[4])
                else -> MdSpan.Link(g[5], g[6])
            }
            last = m.range.last + 1
        }
        if (last < text.length) out += MdSpan.Text(text.substring(last))
        return out
    }
}
