package app.kiln.workspace

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.kiln.core.workspace.ScopedFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

data class Project(val name: String, val dir: File) {
    val fs get() = ScopedFs(dir)
    val isGit get() = File(dir, ".git").isDirectory
}

/**
 * Projects are folders in Kiln's private storage, so the agent, editor and terminal can
 * work on them without any storage permission. Folders from elsewhere are imported
 * (copied in) and can be exported back through the system file picker.
 */
class ProjectRepository(private val context: Context) {
    val base: File = File(context.filesDir, "projects").apply { mkdirs() }

    private val _projects = MutableStateFlow(scan())
    val projects: StateFlow<List<Project>> = _projects.asStateFlow()

    /** The project the editor, terminal, Git and agent screens are working on. */
    val current = MutableStateFlow<String?>(null)

    fun refresh() { _projects.value = scan() }
    private fun scan() = (base.listFiles()?.filter { it.isDirectory } ?: emptyList()).sortedBy { it.name.lowercase() }.map { Project(it.name, it) }

    fun get(name: String?): Project? = name?.let { n -> projects.value.firstOrNull { it.name == n } }

    fun validName(name: String): String {
        val n = name.trim()
        require(n.isNotEmpty()) { "Enter a project name." }
        require(n.length <= 64 && Regex("[A-Za-z0-9._ -]+").matches(n) && n != "." && n != "..") { "Use letters, digits, space, dot, dash or underscore (up to 64)." }
        require(!File(base, n).exists()) { "A project called \"$n\" already exists." }
        return n
    }

    fun create(name: String, template: String = "empty"): Project {
        val dir = File(base, validName(name)).apply { mkdirs() }
        val fs = ScopedFs(dir)
        when (template) {
            "kotlin" -> {
                fs.write("README.md", "# ${dir.name}\n")
                fs.write("src/Main.kt", "fun main() {\n    println(\"Hello from ${dir.name}\")\n}\n")
            }
            "python" -> {
                fs.write("README.md", "# ${dir.name}\n")
                fs.write("main.py", "def main():\n    print(\"Hello from ${dir.name}\")\n\n\nif __name__ == \"__main__\":\n    main()\n")
            }
            "web" -> {
                fs.write("index.html", "<!doctype html>\n<html>\n<head><meta charset=\"utf-8\"><title>${dir.name}</title><link rel=\"stylesheet\" href=\"style.css\"></head>\n<body>\n  <h1>${dir.name}</h1>\n  <script src=\"app.js\"></script>\n</body>\n</html>\n")
                fs.write("style.css", "body { font-family: sans-serif; margin: 2rem; }\n")
                fs.write("app.js", "console.log('ready');\n")
            }
            else -> fs.write("README.md", "# ${dir.name}\n")
        }
        refresh()
        return Project(dir.name, dir)
    }

    fun delete(p: Project) {
        p.dir.deleteRecursively()
        if (current.value == p.name) current.value = null
        refresh()
    }

    /** Copies a folder the user picked (SAF tree) into a new project. */
    suspend fun importTree(tree: Uri, name: String): Project = withContext(Dispatchers.IO) {
        val src = DocumentFile.fromTreeUri(context, tree) ?: throw IllegalArgumentException("That folder cannot be read.")
        val dir = File(base, validName(name))
        dir.mkdirs()
        var bytes = 0L
        fun copy(d: DocumentFile, to: File) {
            d.listFiles().forEach { c ->
                val nm = c.name ?: return@forEach
                if (nm == "." || nm == ".." || '/' in nm) return@forEach
                val target = File(to, nm)
                if (c.isDirectory) { if (nm !in setOf("build", ".gradle", "node_modules")) { target.mkdirs(); copy(c, target) } }
                else context.contentResolver.openInputStream(c.uri)?.use { inp ->
                    target.outputStream().use { out -> bytes += inp.copyTo(out) }
                }
                if (bytes > 2_000_000_000L) throw IllegalStateException("Folders over 2 GB are not imported.")
            }
        }
        try { copy(src, dir) } catch (e: Exception) { dir.deleteRecursively(); throw e }
        refresh()
        Project(dir.name, dir)
    }

    /** Copies a project into a folder the user picked. */
    suspend fun exportTo(p: Project, tree: Uri) = withContext(Dispatchers.IO) {
        val dst = DocumentFile.fromTreeUri(context, tree) ?: throw IllegalArgumentException("That folder cannot be written.")
        val root = dst.findFile(p.name) ?: dst.createDirectory(p.name) ?: throw IllegalStateException("Could not create ${p.name}")
        fun copy(from: File, to: DocumentFile) {
            from.listFiles()?.forEach { f ->
                if (f.isDirectory) { copy(f, to.findFile(f.name) ?: to.createDirectory(f.name) ?: return@forEach) }
                else {
                    to.findFile(f.name)?.delete()
                    val doc = to.createFile("application/octet-stream", f.name) ?: return@forEach
                    context.contentResolver.openOutputStream(doc.uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
                }
            }
        }
        copy(p.dir, root)
    }
}
