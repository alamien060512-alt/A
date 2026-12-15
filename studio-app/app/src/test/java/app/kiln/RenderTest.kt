package app.kiln

import app.kiln.chat.MessageExport
import app.kiln.core.docs.DocumentText
import app.kiln.ui.components.SvgRender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Things that draw: they need Robolectric's real (native) graphics. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class RenderTest {
    @Test fun svgIsRenderedAsAPicture() {
        val bmp = SvgRender.bitmap("<svg width=\"100\" height=\"50\" viewBox=\"0 0 100 50\"><rect width=\"100\" height=\"50\" fill=\"#ff0000\"/></svg>", 200)!!
        assertEquals(200, bmp.width); assertEquals(100, bmp.height)
        assertEquals(android.graphics.Color.RED, bmp.getPixel(100, 50))
        assertTrue(SvgRender.isSvg("", "  <svg></svg>") && SvgRender.isSvg("SVG", "x") && !SvgRender.isSvg("kotlin", "val x"))
        assertEquals(null, SvgRender.bitmap("this is not svg"))
    }

    @Test fun answersExportAsPdfWordAndExcel() {
        val md = "# Budget\n\nSome **text** here.\n\n| Item | Cost |\n|---|---|\n| Rent | 1200 |\n\n```svg\n<svg width=\"10\" height=\"10\"><rect width=\"10\" height=\"10\"/></svg>\n```\n"
        val formats = MessageExport.available(md)
        assertTrue(formats.containsAll(listOf(MessageExport.Format.Pdf, MessageExport.Format.Word, MessageExport.Format.Excel)))
        // Robolectric has no native PDF writer ("document is closed!"), so the PDF itself is only verified on a device.
        val pdfWorksHere = runCatching { android.graphics.pdf.PdfDocument().let { d -> d.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(10, 10, 1).create()); d.close() } }.isSuccess
        if (pdfWorksHere) {
            val pdf = java.io.ByteArrayOutputStream().also { MessageExport.write(MessageExport.Format.Pdf, md, it) }.toByteArray()
            assertTrue("PDF header", pdf.size > 200 && String(pdf, 0, 5) == "%PDF-")
        }
        val xlsx = java.io.ByteArrayOutputStream().also { MessageExport.write(MessageExport.Format.Excel, md, it) }.toByteArray()
        assertTrue(DocumentText.extract("a.xlsx", xlsx.inputStream()).fullText.contains("1200"))
        val docx = java.io.ByteArrayOutputStream().also { MessageExport.write(MessageExport.Format.Word, md, it) }.toByteArray()
        assertTrue(DocumentText.extract("a.docx", docx.inputStream()).fullText.contains("Rent"))
        assertEquals("My plan.pdf", MessageExport.fileName("My plan?", MessageExport.Format.Pdf))
    }

    @Test fun halfWrittenSvgCanBeDrawnWhileItStreams() {
        val half = "<svg width=\"100\" height=\"100\" viewBox=\"0 0 100 100\"><defs><linearGradient id=\"a\"><stop offset=\"0\" stop-color=\"#00f\"/></linearGradient></defs>" +
            "<rect width=\"100\" height=\"100\" fill=\"#ff0000\"/><g><circle cx=\"50\" cy=\"5"
        val done = SvgRender.partial(half)!!
        assertTrue(done, done.endsWith("</g></svg>") && !done.contains("circle"))
        val bmp = SvgRender.bitmap(done, 100)!!
        assertEquals(android.graphics.Color.RED, bmp.getPixel(50, 50))
        assertEquals(null, SvgRender.partial("no svg here"))
        assertEquals(null, SvgRender.partial("<svg width=\"1"))
    }
}
