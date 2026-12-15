package app.kiln.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kiln.core.text.Markdown
import app.kiln.core.text.MdBlock
import app.kiln.core.text.MdSpan
import app.kiln.ui.theme.MonoStyle

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, streaming: Boolean = false) {
    val blocks = remember(text) { Markdown.parse(text) }
    val content: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (b in blocks) when (b) {
                is MdBlock.Heading -> Text(inline(b.text), style = when (b.level) {
                    1 -> MaterialTheme.typography.titleLarge; 2 -> MaterialTheme.typography.titleMedium; else -> MaterialTheme.typography.titleSmall
                })
                is MdBlock.Paragraph -> Text(inline(b.text), style = MaterialTheme.typography.bodyLarge)
                is MdBlock.ListItem -> Row(Modifier.padding(start = (12 * b.indent).dp)) {
                    Text(b.marker, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(24.dp))
                    Text(inline(b.text), style = MaterialTheme.typography.bodyLarge)
                }
                is MdBlock.Quote -> Text(inline(b.text), style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
                is MdBlock.Code -> if (SvgRender.isSvg(b.language, b.code) && (b.closed || !streaming)) SvgBlock(b.code, streaming && !b.closed)
                    else CodeBlock(b.language, b.code, highlightCode = !streaming)
                is MdBlock.Table -> TableBlock(b)
                MdBlock.Rule -> HorizontalDivider()
            }
        }
    }
    // Selection handling is costly while text changes 12 times a second; enable it once the reply is done.
    if (streaming) Box(modifier) { content() } else SelectionContainer(modifier) { content() }
}

@Composable
private fun inline(text: String): AnnotatedString {
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val link = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        for (s in Markdown.spans(text)) when (s) {
            is MdSpan.Text -> append(s.text)
            is MdSpan.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(s.text) }
            is MdSpan.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.text) }
            is MdSpan.InlineCode -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, fontSize = 14.sp)) { append(s.text) }
            // Links are shown, never opened automatically: model output is untrusted.
            is MdSpan.Link -> withStyle(SpanStyle(color = link, textDecoration = TextDecoration.Underline)) { append("${s.text} (${s.url})") }
        }
    }
}

private val keywords = setOf(
    "fun", "val", "var", "class", "object", "interface", "if", "else", "when", "for", "while", "return", "import", "package",
    "def", "lambda", "from", "as", "in", "is", "not", "and", "or", "function", "const", "let", "public", "private", "protected",
    "static", "void", "int", "new", "try", "catch", "finally", "throw", "async", "await", "true", "false", "null", "None", "True",
    "False", "self", "this", "struct", "enum", "impl", "pub", "fn", "match", "use", "mod", "export", "default", "extends", "override",
)

/** Light, language-agnostic highlighting: keywords, strings, comments, numbers. */
fun highlight(code: String, kw: Color, str: Color, comment: Color, num: Color): AnnotatedString = buildAnnotatedString {
    val token = Regex("""(//[^\n]*|#[^\n]*|/\*[\s\S]*?\*/)|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')|\b(\d+(?:\.\d+)?)\b|\b([A-Za-z_]\w*)\b""")
    var last = 0
    for (m in token.findAll(code)) {
        append(code.substring(last, m.range.first))
        val g = m.groupValues
        when {
            g[1].isNotEmpty() -> withStyle(SpanStyle(color = comment, fontStyle = FontStyle.Italic)) { append(g[1]) }
            g[2].isNotEmpty() -> withStyle(SpanStyle(color = str)) { append(g[2]) }
            g[3].isNotEmpty() -> withStyle(SpanStyle(color = num)) { append(g[3]) }
            g[4] in keywords -> withStyle(SpanStyle(color = kw, fontWeight = FontWeight.SemiBold)) { append(g[4]) }
            else -> append(m.value)
        }
        last = m.range.last + 1
    }
    append(code.substring(last))
}

@Composable
fun CodeBlock(language: String, code: String, highlightCode: Boolean = true) {
    val clipboard = LocalClipboardManager.current
    val c = MaterialTheme.colorScheme
    // Highlighting is skipped while a reply streams (it is redone once, when the reply ends).
    val highlighted = remember(code, c.primary, highlightCode) {
        if (highlightCode) highlight(code, c.primary, Color(0xFF8FBF7F), c.onSurfaceVariant, Color(0xFFD7A65F)) else AnnotatedString(code)
    }
    Surface(shape = RoundedCornerShape(8.dp), color = c.surfaceContainer, border = BorderStroke(1.dp, c.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().background(c.surfaceContainerHigh).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(language.ifEmpty { "code" }, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                IconButton(onClick = { clipboard.setText(AnnotatedString(code)) }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy code", modifier = Modifier.size(18.dp))
                }
            }
            Text(highlighted, style = MonoStyle, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp))
        }
    }
}


/** A pipe table as a grid that scrolls sideways when it is wider than the screen. */
@Composable
private fun TableBlock(t: MdBlock.Table) {
    val c = MaterialTheme.colorScheme
    val cols = t.header.size.coerceAtLeast(t.rows.maxOfOrNull { it.size } ?: 0)
    Surface(shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, c.outlineVariant), color = c.surface) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            @Composable fun row(cells: List<String>, header: Boolean) {
                Row(Modifier.then(if (header) Modifier.background(c.surfaceContainerHigh) else Modifier)) {
                    for (i in 0 until cols) Text(inline(cells.getOrElse(i) { "" }), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal),
                        modifier = Modifier.width(150.dp).padding(horizontal = 10.dp, vertical = 8.dp))
                }
            }
            if (t.header.isNotEmpty()) { row(t.header, true); HorizontalDivider(color = c.outlineVariant) }
            t.rows.forEachIndexed { i, r -> row(r, false); if (i < t.rows.lastIndex) HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.5f)) }
        }
    }
}
