package app.kiln.core

import app.kiln.core.docs.DocumentException
import app.kiln.core.docs.DocumentText
import app.kiln.core.docs.Retrieval
import app.kiln.core.docs.DocText
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DocumentsTest {
    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z -> files.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
        return bos.toByteArray()
    }

    @Test fun docx() {
        val xml = """<?xml version="1.0"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
            <w:p><w:r><w:t>Quarterly </w:t></w:r><w:r><w:t>report</w:t></w:r></w:p>
            <w:p><w:r><w:t>Revenue</w:t><w:tab/><w:t>42</w:t></w:r></w:p></w:body></w:document>"""
        val d = DocumentText.extract("r.docx", zip("word/document.xml" to xml).inputStream())
        assertEquals("Quarterly report\nRevenue\t42", d.fullText)
    }

    @Test fun xlsxWithSharedStrings() {
        val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val d = DocumentText.extract("b.xlsx", zip(
            "xl/workbook.xml" to """<workbook xmlns="$ns"><sheets><sheet name="Costs"/></sheets></workbook>""",
            "xl/sharedStrings.xml" to """<sst xmlns="$ns"><si><t>Item</t></si><si><t>Price</t></si><si><t>Tea</t></si></sst>""",
            "xl/worksheets/sheet1.xml" to """<worksheet xmlns="$ns"><sheetData><row><c t="s"><v>0</v></c><c t="s"><v>1</v></c></row><row><c t="s"><v>2</v></c><c><v>3.5</v></c></row></sheetData></worksheet>""",
        ).inputStream())
        assertEquals("sheet Costs", d.sections.single().label)
        assertEquals("Item\tPrice\nTea\t3.5", d.fullText)
    }

    @Test fun pptxSlidesInOrder() {
        val a = "http://schemas.openxmlformats.org/drawingml/2006/main"
        fun slide(t: String) = """<p:sld xmlns:p="x" xmlns:a="$a"><a:p><a:r><a:t>$t</a:t></a:r></a:p></p:sld>"""
        val d = DocumentText.extract("s.pptx", zip("ppt/slides/slide10.xml" to slide("Ten"), "ppt/slides/slide2.xml" to slide("Two")).inputStream())
        assertEquals(listOf("slide 1" to "Two", "slide 2" to "Ten"), d.sections.map { it.label to it.text })
    }

    @Test fun rejectsXxeAndJunk() {
        val evil = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><w:document xmlns:w="w"><w:p><w:t>&e;</w:t></w:p></w:document>"""
        assertFailsWith<Exception> { DocumentText.extract("e.docx", zip("word/document.xml" to evil).inputStream()) }
        assertFailsWith<DocumentException> { DocumentText.extract("x.docx", "not a zip".byteInputStream()) }
        assertFailsWith<DocumentException> { DocumentText.extract("x.exe", "".byteInputStream()) }
    }

    @Test fun html() {
        assertEquals("Title\nHello & bye", DocumentText.html("<html><style>p{}</style><h1>Title</h1><p>Hello &amp; <b>bye</b></p><script>x()</script></html>"))
    }

    @Test fun retrievalFindsTheRightPassage() {
        val filler = (1..60).joinToString(" ") { "lorem ipsum dolor sit amet $it." }
        val doc = DocText("manual", listOf(
            DocText.Section("page 1", filler),
            DocText.Section("page 2", "To reset the router, hold the reset button for ten seconds. $filler"),
            DocText.Section("page 3", filler),
        ))
        val chunks = Retrieval.chunks(doc, size = 400, overlap = 50)
        assertTrue(chunks.size > 6)
        assertTrue(chunks.all { it.text.length <= 400 })
        val top = Retrieval.rank(chunks, "How do I reset the router?", k = 2)
        assertTrue(top.first().label == "page 2" && "reset button" in top.first().text)
        assertTrue("[${top.first().index + 1}] (page 2)" in Retrieval.prompt("manual", "q", top, false))
    }

    @Test fun chatContextRanksAcrossDocumentsWithinBudget() {
        val a = DocText("budget.xlsx", listOf(DocText.Section("sheet Q1", "rent\t1200\n" + "filler words here ".repeat(300))))
        val b = DocText("notes.docx", listOf(DocText.Section("page 1", "The launch code is 42. " + "unrelated text ".repeat(300))))
        val small = Retrieval.chatContext(listOf(DocText("x", listOf(DocText.Section("p", "tiny")))), "q", 5000)!!
        assertTrue("tiny" in small && "attached these documents" in small)
        val big = Retrieval.chatContext(listOf(a, b), "what is the launch code?", 1500)!!
        assertTrue("launch code is 42" in big && "(notes.docx, page 1)" in big)
        assertTrue(big.length < 2600)
        kotlin.test.assertNull(Retrieval.chatContext(emptyList(), "q", 100))
    }

    @Test fun xlsxKeepsColumnPositionsOfBlankCells() {
        val out = java.io.ByteArrayOutputStream()
        app.kiln.core.export.XlsxWriter.write(listOf(app.kiln.core.export.Sheet("S", listOf(listOf("a", "", "c"), listOf("", "y")))), out)
        val rows = DocumentText.extract("s.xlsx", out.toByteArray().inputStream()).sections.single().text.lines()
        assertEquals("a\t\tc", rows[0]); assertEquals("\ty", rows[1])
    }
}
