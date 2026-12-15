package app.kiln.core.workspace

import java.io.File
import java.io.IOException

class ScopeException(message: String) : IOException(message)

data class FileEntry(val path: String, val isDirectory: Boolean, val size: Long, val modified: Long)

data class SearchHit(val path: String, val line: Int, val text: String)

/**
 * File access confined to one project directory. Every path is resolved against the
 * root and rejected if it escapes it: through "..", an absolute path, or a symlink
 * that points outside. The coding agent, the editor and the terminal's file panel all
 * go through this. Nothing outside the project can be read or written this way.
 */
class ScopedFs(root: File) {
    val root: File = root.canonicalFile

    /** Resolves a project-relative path ("src/Main.kt", "./a", "") to a file inside the root. */
    fun resolve(path: String): File {
        val clean = path.trim().replace('\\', '/').removePrefix("./")
        if (clean.startsWith("/")) throw ScopeException("Absolute paths are not allowed: $path")
        if (clean.split('/').any { it == ".." }) throw ScopeException("Paths may not leave the project: $path")
        val f = File(root, clean).canonicalFile
        if (f != root && !f.path.startsWith(root.path + File.separator)) throw ScopeException("Path resolves outside the project: $path")
        return f
    }

    fun relative(f: File): String = f.canonicalFile.relativeTo(root).invariantSeparatorsPath

    fun list(path: String = "", recursive: Boolean = false, limit: Int = 2000): List<FileEntry> {
        val dir = resolve(path)
        if (!dir.isDirectory) throw ScopeException("Not a directory: $path")
        val seq = if (recursive) dir.walkTopDown().onEnter { it == dir || it.name !in Ignored }.drop(1) else (dir.listFiles()?.asSequence() ?: emptySequence())
        return seq.filter { it.name !in Ignored || !recursive }
            .take(limit)
            .map { FileEntry(relative(it), it.isDirectory, if (it.isFile) it.length() else 0, it.lastModified()) }
            .sortedWith(compareBy({ !it.isDirectory }, { it.path.lowercase() }))
            .toList()
    }

    fun read(path: String, maxBytes: Long = MaxRead): String {
        val f = resolve(path)
        if (!f.isFile) throw ScopeException("No such file: $path")
        if (f.length() > maxBytes) throw ScopeException("$path is ${f.length()} bytes; the limit is $maxBytes.")
        val bytes = f.readBytes()
        if (looksBinary(bytes)) throw ScopeException("$path looks like a binary file.")
        return bytes.toString(Charsets.UTF_8)
    }

    fun exists(path: String): Boolean = runCatching { resolve(path).exists() }.getOrDefault(false)

    fun write(path: String, content: String) {
        val f = resolve(path)
        if (f == root) throw ScopeException("Cannot write the project root.")
        f.parentFile?.mkdirs()
        // Write then rename, so a crash never leaves half a file.
        val tmp = File(f.parentFile, ".${f.name}.kiln-tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(f)) { f.writeText(content); tmp.delete() }
    }

    fun mkdirs(path: String) { resolve(path).mkdirs() }

    fun delete(path: String) {
        val f = resolve(path)
        if (f == root) throw ScopeException("Cannot delete the project root.")
        if (!f.deleteRecursively()) throw ScopeException("Could not delete $path")
    }

    fun rename(from: String, to: String) {
        val a = resolve(from); val b = resolve(to)
        if (a == root) throw ScopeException("Cannot rename the project root.")
        if (b.exists()) throw ScopeException("$to already exists.")
        b.parentFile?.mkdirs()
        if (!a.renameTo(b)) throw ScopeException("Could not rename $from")
    }

    /** Plain-text search (case-insensitive) over text files, skipping build output and VCS folders. */
    fun search(query: String, path: String = "", maxHits: Int = 200): List<SearchHit> {
        if (query.isBlank()) return emptyList()
        val hits = ArrayList<SearchHit>()
        val start = resolve(path)
        for (f in start.walkTopDown().onEnter { it == start || it.name !in Ignored }) {
            if (!f.isFile || f.length() > MaxRead) continue
            val bytes = runCatching { f.readBytes() }.getOrNull() ?: continue
            if (looksBinary(bytes)) continue
            bytes.toString(Charsets.UTF_8).lineSequence().forEachIndexed { i, line ->
                if (hits.size < maxHits && line.contains(query, ignoreCase = true)) hits += SearchHit(relative(f), i + 1, line.trim().take(240))
            }
            if (hits.size >= maxHits) break
        }
        return hits
    }

    companion object {
        const val MaxRead = 1_000_000L
        val Ignored = setOf(".git", "build", ".gradle", "node_modules", ".idea", ".kiln")
        fun looksBinary(b: ByteArray): Boolean {
            val n = minOf(b.size, 8000)
            for (i in 0 until n) if (b[i] == 0.toByte()) return true
            return false
        }
    }
}
