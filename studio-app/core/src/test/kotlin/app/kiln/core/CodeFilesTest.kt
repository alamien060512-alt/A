package app.kiln.core

import app.kiln.core.text.CodeFile
import app.kiln.core.text.CodeFiles
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CodeFilesTest {
    @Test fun namesFromHeadingsCommentsFenceAndDefaults() {
        val md = """
            Here is the page:

            **index.html**
            ```html
            <html><link rel="stylesheet" href="styles.css"></html>
            ```
            ### styles.css
            ```css
            body { color: teal }
            ```
            ```javascript
            // js/app.js
            console.log(1)
            ```
            ```python run.py
            print(1)
            ```
            ```js
            alert(2)
            ```
            ```tool
            {"tool":"x"}
            ```
        """.trimIndent()
        val f = CodeFiles.extract(md)
        assertEquals(listOf("index.html", "styles.css", "js/app.js", "run.py", "script.js"), f.map { it.path })
        assertEquals("body { color: teal }\n", f[1].content)
    }

    @Test fun mergeKeepsLatestVersionAndZipIsSafe() {
        val a = "```html\n<p>v1</p>\n```"
        val b = "Updated **index.html**:\n```html\n<p>v2</p>\n```\n```css\na{}\n```"
        val files = CodeFiles.merge(listOf(a, b))
        assertEquals(listOf("index.html", "styles.css"), files.map { it.path })
        assertEquals("<p>v2</p>\n", files[0].content)

        val out = ByteArrayOutputStream()
        CodeFiles.zip(files + CodeFile("../evil.sh", "x"), out)
        val names = ArrayList<String>()
        ZipInputStream(out.toByteArray().inputStream()).use { z -> while (true) { names += (z.nextEntry ?: break).name } }
        assertEquals(listOf("index.html", "styles.css"), names)
    }

    @Test fun uniqueNumbersRepeats() {
        assertEquals(listOf("script.js", "script-2.js"), CodeFiles.unique(listOf(CodeFile("script.js", ""), CodeFile("script.js", ""))).map { it.path })
        assertNull(CodeFiles.fileName("see www.example.com for more"))
        assertEquals("app.py", CodeFiles.fileName("Save this as `app.py`:"))
    }

    @Test fun previewInlinesLinkedFilesAndWrapsSvg() {
        val files = listOf(
            CodeFile("index.html", "<html><head><link rel=\"stylesheet\" href=\"styles.css\"></head><body><script src=\"./script.js\"></script></body></html>"),
            CodeFile("styles.css", "body{color:red} /* $1 */"),
            CodeFile("script.js", "alert('$')"),
        )
        val page = CodeFiles.previewHtml(files)!!
        kotlin.test.assertTrue("<style>\nbody{color:red} /* $1 */</style>" in page)
        kotlin.test.assertTrue("<script>\nalert('$')</script>" in page)
        kotlin.test.assertTrue("href=" !in page && "src=" !in page)
        val svg = CodeFiles.previewHtml(listOf(CodeFile("image.svg", "<svg width=\"10\"></svg>")))!!
        kotlin.test.assertTrue(svg.contains("<svg width=\"10\"></svg>"))
        kotlin.test.assertNull(CodeFiles.previewHtml(listOf(CodeFile("main.py", "print(1)"))))
    }
}
