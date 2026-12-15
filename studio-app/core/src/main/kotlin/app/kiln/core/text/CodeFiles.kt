package app.kiln.core.text

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A file taken from a code block in a reply. */
data class CodeFile(val path: String, val content: String)

/**
 * Turns the fenced code blocks of model replies into files, so "give me a .zip" works even
 * though a language model can only write text. A file's name comes from, in order: a name
 * in the fence info (```html index.html), a name on the line just before the block
 * (**index.html**, ### styles.css, `script.js`:), a name in a first-line comment, and
 * otherwise a default for the language. Later replies win when names repeat.
 */
object CodeFiles {
    private val fence = Regex("^(\\s*)(```+|~~~+)\\s*([^\\n`]*)$")
    private val nameRx = Regex("""(?:^|[\s*`"'(\[:#/])((?:[\w.-]+/)*[\w-]+(?:\.[\w-]+)*\.[A-Za-z][\w]{0,9})(?=$|[\s*`"'):,\]])""")
    private val known = setOf("html", "htm", "css", "js", "mjs", "ts", "tsx", "jsx", "json", "py", "kt", "kts", "java", "c", "h", "cpp", "hpp",
        "rs", "go", "rb", "php", "sh", "md", "txt", "yml", "yaml", "toml", "xml", "sql", "swift", "dart", "vue", "svelte", "scss", "less", "gradle", "ini", "cfg", "csv", "svg")
    private val defaults = mapOf(
        "html" to "index.html", "htm" to "index.html", "css" to "styles.css", "scss" to "styles.scss", "javascript" to "script.js", "js" to "script.js",
        "typescript" to "index.ts", "ts" to "index.ts", "tsx" to "App.tsx", "jsx" to "App.jsx", "json" to "data.json", "python" to "main.py", "py" to "main.py",
        "kotlin" to "Main.kt", "kt" to "Main.kt", "java" to "Main.java", "c" to "main.c", "cpp" to "main.cpp", "c++" to "main.cpp", "rust" to "main.rs",
        "rs" to "main.rs", "go" to "main.go", "ruby" to "main.rb", "php" to "index.php", "bash" to "script.sh", "sh" to "script.sh", "shell" to "script.sh",
        "sql" to "query.sql", "yaml" to "config.yaml", "yml" to "config.yaml", "toml" to "config.toml", "xml" to "data.xml", "markdown" to "README.md",
        "md" to "README.md", "swift" to "main.swift", "dart" to "main.dart", "vue" to "App.vue", "svg" to "image.svg",
    )

    fun fileName(s: String): String? = nameRx.findAll(s).map { it.groupValues[1] }
        .firstOrNull { it.substringAfterLast('.').lowercase() in known && !it.startsWith("www.") && !it.contains("..") }

    /** All files in [markdown], in order. */
    fun extract(markdown: String): List<CodeFile> {
        val lines = markdown.lines()
        val out = ArrayList<CodeFile>()
        var i = 0
        while (i < lines.size) {
            val m = fence.matchEntire(lines[i])
            if (m == null) { i++; continue }
            val marker = m.groupValues[2]
            val info = m.groupValues[3].trim()
            val start = i + 1
            var end = start
            while (end < lines.size && !lines[end].trimStart().startsWith(marker)) end++
            val body = lines.subList(start, minOf(end, lines.size)).joinToString("\n")
            val lang = info.substringBefore(' ').lowercase()
            if (body.isNotBlank() && lang != "tool") {
                val before = (i - 1 downTo maxOf(0, i - 2)).map { lines[it] }.firstOrNull { it.isNotBlank() }.orEmpty()
                val firstLine = body.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                val name = fileName(info.substringAfter(' ', ""))
                    ?: before.takeIf { it.length < 160 }?.let(::fileName)
                    ?: firstLine.takeIf { it.trimStart().let { t -> t.startsWith("<!--") || t.startsWith("//") || t.startsWith("/*") || t.startsWith("#") } }?.let(::fileName)
                    ?: defaults[lang] ?: "snippet.${lang.ifBlank { "txt" }.filter { it.isLetterOrDigit() }.ifBlank { "txt" }}"
                out += CodeFile(name.trimStart('/'), body + "\n")
            }
            i = end + 1
        }
        return out
    }

    /** Files from several replies (oldest first): the latest version of each path wins; distinct unnamed snippets get numbered. */
    fun merge(replies: List<String>): List<CodeFile> {
        val byPath = LinkedHashMap<String, CodeFile>()
        replies.forEach { r -> extract(r).forEach { byPath.remove(it.path); byPath[it.path] = it } }
        return byPath.values.toList()
    }

    /** Within one reply, two blocks with the same default name become name.ext and name-2.ext. */
    fun unique(files: List<CodeFile>): List<CodeFile> {
        val seen = HashMap<String, Int>()
        return files.map { f ->
            val n = (seen[f.path] ?: 0) + 1
            seen[f.path] = n
            if (n == 1) f else f.copy(path = f.path.substringBeforeLast('.') + "-$n" + (f.path.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }))
        }
    }

    /**
     * One self-contained HTML page to preview [files]: the first HTML file with the reply's
     * CSS and JS files inlined where it links them (or appended), or an SVG on a blank page.
     */
    fun previewHtml(files: List<CodeFile>): String? {
        val html = files.firstOrNull { it.path.endsWith("index.html") } ?: files.firstOrNull { it.path.endsWith(".html") || it.path.endsWith(".htm") }
        val css = files.filter { it.path.endsWith(".css") }
        val js = files.filter { it.path.endsWith(".js") }
        if (html == null) {
            val svg = files.firstOrNull { it.path.endsWith(".svg") || it.content.trimStart().startsWith("<svg") } ?: return null
            return "<!doctype html><html><body style=\"margin:0;display:flex;align-items:center;justify-content:center;min-height:100vh;background:#fff\">" +
                svg.content + "</body></html>"
        }
        var page = html.content
        val usedCss = HashSet<String>(); val usedJs = HashSet<String>()
        css.forEach { f ->
            val name = Regex.escape(f.path.substringAfterLast('/'))
            val rx = Regex("<link[^>]*href=[\"']?(?:\\./)?(?:[\\w./-]*/)?$name[\"']?[^>]*>", RegexOption.IGNORE_CASE)
            if (rx.containsMatchIn(page)) { page = rx.replace(page) { "<style>\n${f.content}</style>" }; usedCss += f.path }
        }
        js.forEach { f ->
            val name = Regex.escape(f.path.substringAfterLast('/'))
            val rx = Regex("<script[^>]*src=[\"']?(?:\\./)?(?:[\\w./-]*/)?$name[\"']?[^>]*>\\s*</script>", RegexOption.IGNORE_CASE)
            if (rx.containsMatchIn(page)) { page = rx.replace(page) { "<script>\n${f.content}</script>" }; usedJs += f.path }
        }
        val extraCss = css.filter { it.path !in usedCss }.joinToString("") { "<style>\n${it.content}</style>" }
        val extraJs = js.filter { it.path !in usedJs }.joinToString("") { "<script>\n${it.content}</script>" }
        if (extraCss.isNotEmpty()) page = if (page.contains("</head>", true)) page.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), Regex.escapeReplacement(extraCss + "</head>")) else extraCss + page
        if (extraJs.isNotEmpty()) page = if (page.contains("</body>", true)) page.replaceFirst(Regex("</body>", RegexOption.IGNORE_CASE), Regex.escapeReplacement(extraJs + "</body>")) else page + extraJs
        return page
    }

    fun safe(path: String): Boolean = path.isNotBlank() && !path.startsWith("/") && path.split('/').none { it == ".." || it.isEmpty() }

    fun zip(files: List<CodeFile>, out: OutputStream) {
        ZipOutputStream(out).use { z ->
            files.filter { safe(it.path) }.forEach { f ->
                z.putNextEntry(ZipEntry(f.path)); z.write(f.content.toByteArray()); z.closeEntry()
            }
        }
    }
}
