package app.kiln.core

import app.kiln.core.docs.DocumentText
import app.kiln.core.export.DocxWriter
import app.kiln.core.export.Sheet
import app.kiln.core.export.Tables
import app.kiln.core.export.XlsxWriter
import app.kiln.core.text.Markdown
import app.kiln.core.text.MdBlock
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExportTest {
    private val md = """
        # Budget

        Here is the **plan**:

        | Item | Cost |
        |------|-----:|
        | Rent | 1200 |
        | Food, drink | 340.50 |

        - one
        - two

        ```csv
        name,qty
        "Smith, J",3
        QUOTED,4
        ```
    """.trimIndent().replace("QUOTED", "\"say \"\"hi\"\"\"")

    @Test fun markdownTablesParse() {
        val t = Markdown.parse(md).filterIsInstance<MdBlock.Table>().single()
        assertEquals(listOf("Item", "Cost"), t.header)
        assertEquals(listOf(listOf("Rent", "1200"), listOf("Food, drink", "340.50")), t.rows)
        // A lone pipe in prose is not a table.
        assertTrue(Markdown.parse("a | b\nplain").none { it is MdBlock.Table })
    }

    @Test fun tablesAndCsvBecomeSheets() {
        val s = Tables.extract(md)
        assertEquals(2, s.size)
        assertEquals(listOf("Smith, J", "3"), s[1].rows[1])
        assertEquals(listOf("say \"hi\"", "4"), s[1].rows[2])
    }

    @Test fun xlsxRoundTripsThroughOurOwnReader() {
        val out = ByteArrayOutputStream()
        XlsxWriter.write(listOf(Sheet("Budget: 2026/27", listOf(listOf("Item", "Cost"), listOf("Rent <&>", "1200"), listOf("Zip", "007")))), out)
        val doc = DocumentText.extract("b.xlsx", out.toByteArray().inputStream())
        val text = doc.fullText
        assertTrue("Rent <&>" in text && "1200" in text && "Item" in text, text)
        assertTrue(doc.sections.single().label.contains("Budget"))
        assertEquals("A", XlsxWriter.colName(0)); assertEquals("AA", XlsxWriter.colName(26)); assertEquals("AB", XlsxWriter.colName(27))
        // Leading zeros stay text; real numbers are numeric cells.
        val xml = java.util.zip.ZipInputStream(out.toByteArray().inputStream()).let { z -> generateSequence { z.nextEntry }.first { it.name.endsWith("sheet1.xml") }.let { z.readBytes().decodeToString() } }
        assertTrue("<v>1200</v>" in xml && "007</t>" in xml)
    }

    @Test fun docxRoundTripsThroughOurOwnReader() {
        val out = ByteArrayOutputStream()
        DocxWriter.write(md, out)
        val text = DocumentText.extract("d.docx", out.toByteArray().inputStream()).fullText
        assertTrue("Budget" in text && "plan" in text && "Food, drink" in text && "340.50" in text && "one" in text, text)
    }

    @Test fun invalidXmlCharactersAreDropped() {
        val out = ByteArrayOutputStream()
        DocxWriter.write("bad \u0000 char", out)
        assertTrue(DocumentText.extract("d.docx", out.toByteArray().inputStream()).fullText.contains("bad"))
    }

    @Test fun escapedPipeStaysInsideACell() {
        val t = Markdown.parse("| a | b |\n|---|---|\n| x \\| y | z |").filterIsInstance<MdBlock.Table>().single()
        assertEquals(listOf("x | y", "z"), t.rows.single())
    }
}
