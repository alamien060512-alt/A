package app.kiln.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.caverock.androidsvg.SVG
import java.io.File

/**
 * Renders SVG written by a model as a picture. AndroidSVG draws shapes, paths, gradients and
 * text only: no scripts, and it does not fetch anything from the network.
 */
object SvgRender {
    fun isSvg(language: String, code: String) =
        language.equals("svg", true) || code.trimStart().let { it.startsWith("<svg") || (it.startsWith("<?xml") && "<svg" in it) }

    private val tag = Regex("""<(/?)([A-Za-z][\w:.-]*)((?:"[^"]*"|'[^']*'|[^>"'])*?)(/?)>""")

    /**
     * Turns the start of an SVG that is still being written into one that can be drawn: cuts a
     * half-written tag and closes every element that is still open. Null if there is no `<svg` yet.
     */
    fun partial(code: String): String? {
        val start = code.indexOf("<svg")
        if (start < 0) return null
        var text = code.substring(start)
        val lastClose = text.lastIndexOf('>')
        if (lastClose < 0) return null
        text = text.substring(0, lastClose + 1)
        val stack = ArrayList<String>()
        for (m in tag.findAll(text)) {
            val closing = m.groupValues[1] == "/"; val name = m.groupValues[2]; val selfClosing = m.groupValues[4] == "/"
            when {
                closing -> { val i = stack.lastIndexOf(name); if (i >= 0) while (stack.size > i) stack.removeAt(stack.size - 1) }
                !selfClosing -> stack += name
            }
        }
        // A <text> or <style> left open would swallow what follows; the closers below handle that.
        return text + stack.reversed().joinToString("") { "</$it>" }
    }

    /** A bitmap at most [maxPx] wide/high on a white background, or null if the SVG can't be drawn. */
    fun bitmap(code: String, maxPx: Int = 1024): Bitmap? = runCatching {
        val svg = SVG.getFromString(code.trim())
        var w = svg.documentWidth; var h = svg.documentHeight
        if (w <= 0f || h <= 0f) {
            val vb = svg.documentViewBox
            if (vb != null && vb.width() > 0 && vb.height() > 0) { w = vb.width(); h = vb.height() } else { w = 512f; h = 512f }
        }
        val scale = maxPx / maxOf(w, h)
        val bw = (w * scale).toInt().coerceAtLeast(1); val bh = (h * scale).toInt().coerceAtLeast(1)
        svg.documentWidth = bw.toFloat(); svg.documentHeight = bh.toFloat()
        if (svg.documentViewBox == null) svg.setDocumentViewBox(0f, 0f, w, h)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        svg.renderToCanvas(canvas)
        bmp
    }.getOrNull()

    /** Writes [bmp] as a PNG that can be shared, and starts the share sheet. */
    fun share(context: Context, bmp: Bitmap, name: String = "kiln-image") {
        val dir = File(context.filesDir, "media").apply { mkdirs() }
        val f = File(dir, "$name-${System.currentTimeMillis()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shareFile(context, f, "image/png")
    }

    fun shareFile(context: Context, f: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
    }
}

/** An SVG code block shown as the picture it describes, with the code one tap away. */
@Composable
fun SvgBlock(code: String, streaming: Boolean) {
    // While the drawing is written, show what exists so far, blurred; it sharpens when the SVG is complete.
    val step = code.length / 120
    val progress = remember(step, streaming) { if (streaming) SvgRender.partial(code)?.let { SvgRender.bitmap(it, 384) } else null }
    val bmp = remember(code, streaming) { if (streaming) null else SvgRender.bitmap(code) ?: SvgRender.partial(code)?.let { SvgRender.bitmap(it) } }
    if (streaming) { ShimmerPicture("Drawing…", progress); return }
    var showCode by remember { mutableStateOf(bmp == null) }
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (bmp != null) {
            // Sharpens from blurred when the picture is finished, like image tools do.
            var sharp by remember { mutableStateOf(false) }
            androidx.compose.runtime.LaunchedEffect(Unit) { sharp = true }
            val blur by androidx.compose.animation.core.animateDpAsState(if (sharp) 0.dp else 14.dp, androidx.compose.animation.core.tween(500), label = "sharpen")
            Surface(shape = RoundedCornerShape(16.dp), color = androidx.compose.ui.graphics.Color.White,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Image(bmp.asImageBitmap(), "Picture", Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(8.dp).blur(blur), contentScale = ContentScale.Fit)
            }
        }
        if (bmp == null && !streaming) Text("This drawing could not be shown, so here is its code.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (bmp != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ SvgRender.share(context, bmp) }) { Icon(Icons.Outlined.Share, null, Modifier.size(16.dp)); Text("  Share picture") }
            TextButton({ showCode = !showCode }) { Text(if (showCode) "Hide code" else "Show code") }
        }
        if (showCode) CodeBlock("svg", code, highlightCode = true)
    }
}


/**
 * What an image tool shows while it works: the picture so far (if any), blurred, under a moving
 * shimmer and a label. [progress] is the partial drawing; null means nothing to show yet.
 */
@Composable
fun ShimmerPicture(label: String, progress: Bitmap? = null) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-1f, 2f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600, easing = androidx.compose.animation.core.LinearEasing)), label = "x")
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val hi = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.2f)
    Surface(shape = RoundedCornerShape(16.dp), color = base, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().androidx_aspect()) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth()) {
            if (progress != null) Image(progress.asImageBitmap(), null, Modifier.fillMaxWidth().padding(8.dp).blur(18.dp), contentScale = ContentScale.Fit)
            androidx.compose.foundation.layout.Box(Modifier.matchParentSize().androidx_shimmer(x, hi))
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(14.dp))
        }
    }
}

private fun Modifier.androidx_aspect(): Modifier = this.aspectRatio(1f)

private fun Modifier.androidx_shimmer(x: Float, highlight: androidx.compose.ui.graphics.Color): Modifier = this.drawBehind {
    val w = size.width
    drawRect(androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(androidx.compose.ui.graphics.Color.Transparent, highlight.copy(alpha = 0.55f), androidx.compose.ui.graphics.Color.Transparent),
        start = androidx.compose.ui.geometry.Offset(w * x, 0f), end = androidx.compose.ui.geometry.Offset(w * (x + 0.6f), size.height)))
}
