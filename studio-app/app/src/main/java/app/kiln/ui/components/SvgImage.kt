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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
    val bmp = remember(code, streaming) { if (streaming) null else SvgRender.bitmap(code) }
    var showCode by remember { mutableStateOf(bmp == null) }
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (bmp != null) Surface(shape = RoundedCornerShape(12.dp), color = androidx.compose.ui.graphics.Color.White,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Image(bmp.asImageBitmap(), "Picture", Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(8.dp), contentScale = ContentScale.Fit)
        }
        if (bmp == null && !streaming) Text("This drawing could not be shown, so here is its code.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (bmp != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ SvgRender.share(context, bmp) }) { Icon(Icons.Outlined.Share, null, Modifier.size(16.dp)); Text("  Share picture") }
            TextButton({ showCode = !showCode }) { Text(if (showCode) "Hide code" else "Show code") }
        }
        if (showCode || streaming) CodeBlock("svg", code, highlightCode = !streaming)
    }
}
