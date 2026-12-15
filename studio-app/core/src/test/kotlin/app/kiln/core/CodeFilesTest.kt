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
}
