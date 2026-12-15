package app.kiln.models

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.kiln.core.model.CatalogModel
import app.kiln.core.model.GgufInfo
import app.kiln.core.model.GgufReader
import app.kiln.core.model.ModelCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class InstalledModel(
    val file: File,
    val bytes: Long,
    val info: GgufInfo?,
    val error: String?,
    val catalog: CatalogModel?,
) {
    val name: String get() = catalog?.displayName ?: info?.name ?: file.nameWithoutExtension
    val ref: String get() = "local:${file.name}"
    /** A vision/audio projector (mmproj, architecture "clip"), not a model you can chat with. */
    val isProjector: Boolean get() = catalog?.isProjector == true || info?.architecture == "clip" || file.name.startsWith("mmproj")
    /** A picture-making model (run by the image engine, never offered for chat). */
    val isImage: Boolean get() = catalog?.isImage == true
}

sealed interface TransferState {
    val label: String
    data class Downloading(val model: CatalogModel, val done: Long, val total: Long, val id: Long) : TransferState {
        override val label get() = model.displayName
    }
    data class Verifying(val model: CatalogModel, val done: Long, val total: Long) : TransferState {
        override val label get() = model.displayName
    }
    data class Importing(val name: String, val done: Long, val total: Long) : TransferState {
        override val label get() = name
    }
    data class Failed(override val label: String, val message: String) : TransferState
}

class ModelException(message: String) : Exception(message)

/**
 * Installed GGUF models live in the app's own external files directory (no
 * storage permission needed; removed with the app). Downloads go through
 * Android's DownloadManager, so they survive the app being closed, and are
 * checked against the catalog's SHA-256 before they appear as installed.
 */
class ModelRepository(private val context: Context, private val scope: CoroutineScope, private val quotaBytes: () -> Long) {
    val dir: File = (context.getExternalFilesDir("models") ?: File(context.filesDir, "models")).apply { mkdirs() }
    private val prefs = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val headerCache = HashMap<String, Pair<GgufInfo?, String?>>()

    private val _all = MutableStateFlow<List<InstalledModel>>(emptyList())
    /** Every installed GGUF, projectors included (for storage management). */
    val all: StateFlow<List<InstalledModel>> = _all.asStateFlow()
    private val _installed = MutableStateFlow<List<InstalledModel>>(emptyList())
    /** Models that can generate text (projectors excluded). */
    val installed: StateFlow<List<InstalledModel>> = _installed.asStateFlow()
    private val _images = MutableStateFlow<List<InstalledModel>>(emptyList())
    /** Installed picture models. */
    val images: StateFlow<List<InstalledModel>> = _images.asStateFlow()
    private val pairs = context.getSharedPreferences("projectors", Context.MODE_PRIVATE)

    /** The projector for [m]: the one paired by hand, else the catalog's own. */
    fun projectorFor(m: InstalledModel): InstalledModel? {
        val projectors = all.value.filter { it.isProjector }
        pairs.getString(m.file.name, null)?.let { n -> projectors.firstOrNull { it.file.name == n }?.let { return it } }
        val id = m.catalog?.id ?: return null
        return projectors.firstOrNull { it.catalog?.projectorFor == id }
    }

    fun pairProjector(m: InstalledModel, projector: InstalledModel?) {
        pairs.edit().apply { if (projector == null) remove(m.file.name) else putString(m.file.name, projector.file.name) }.apply()
        _all.value = _all.value.toList() // nudge observers
    }

    private val _transfers = MutableStateFlow<Map<String, TransferState>>(emptyMap())
    val transfers: StateFlow<Map<String, TransferState>> = _transfers.asStateFlow()

    init {
        scope.launch {
            refresh()
            // Resume tracking downloads that were running when the app was last closed.
            prefs.all.forEach { (catalogId, id) ->
                val model = ModelCatalog.byId(catalogId)
                if (model != null && id is Long) track(model, id) else prefs.edit().remove(catalogId).apply()
            }
        }
    }

    fun find(ref: String?): InstalledModel? = ref?.removePrefix("local:")?.let { n -> installed.value.firstOrNull { it.file.name == n } }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".gguf") }.orEmpty().sortedBy { it.name.lowercase() }
        _all.value = files.map { f ->
            val key = "${f.name}:${f.length()}:${f.lastModified()}"
            val cat = ModelCatalog.models.firstOrNull { it.file == f.name }
            // A picture model's GGUF has no language-model header to read.
            val (info, err) = if (cat?.isImage == true) (null to null) else headerCache.getOrPut(key) {
                runCatching { FileInputStream(f).use { GgufReader.read(it) } }
                    .fold({ it to null }, { null to (it.message ?: "Unreadable GGUF header") })
            }
            InstalledModel(f, f.length(), info, err, cat)
        }
        _installed.value = _all.value.filterNot { it.isProjector || it.isImage }
        _images.value = _all.value.filter { it.isImage }
    }

    fun usedBytes() = all.value.sumOf { it.bytes }

    private fun checkSpace(bytes: Long) {
        val quota = quotaBytes()
        if (quota > 0 && usedBytes() + bytes > quota) {
            throw ModelException("This would exceed the model storage limit (${gb(quota)}). Delete a model or raise the limit in Settings › Models.")
        }
        if (dir.usableSpace < bytes + 512L * 1024 * 1024) {
            throw ModelException("Not enough free storage: ${gb(bytes)} needed, ${gb(dir.usableSpace)} free.")
        }
    }

    fun startDownload(model: CatalogModel) {
        if (File(dir, model.file).exists()) throw ModelException("${model.displayName} is already installed.")
        if (transfers.value.containsKey(model.id)) return
        checkSpace(model.bytes)
        val req = DownloadManager.Request(Uri.parse(model.url))
            .setTitle("Kiln: ${model.displayName}")
            .setDescription(model.file)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, "models", model.file + ".part")
            .setAllowedOverMetered(true)
        val id = dm.enqueue(req)
        prefs.edit().putLong(model.id, id).apply()
        track(model, id)
    }

    fun cancel(catalogId: String) {
        val t = transfers.value[catalogId]
        if (t is TransferState.Downloading) dm.remove(t.id)
        prefs.edit().remove(catalogId).apply()
        File(dir, (ModelCatalog.byId(catalogId)?.file ?: return) + ".part").delete()
        _transfers.update { it - catalogId }
    }

    fun dismiss(key: String) = _transfers.update { it - key }

    private fun track(model: CatalogModel, id: Long) = scope.launch(Dispatchers.IO) {
        while (isActive) {
            val c = dm.query(DownloadManager.Query().setFilterById(id)) ?: break
            val row = c.use {
                if (!it.moveToFirst()) null
                else Triple(
                    it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                    it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                    it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
                )
            }
            if (row == null) { fail(model, "The download was removed."); break }
            val (status, done, reason) = row
            when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> { prefs.edit().remove(model.id).apply(); verify(model); break }
                DownloadManager.STATUS_FAILED -> { prefs.edit().remove(model.id).apply(); dm.remove(id); fail(model, "Download failed (reason $reason)."); break }
                else -> _transfers.update { it + (model.id to TransferState.Downloading(model, done, model.bytes, id)) }
            }
            delay(1000)
        }
    }

    private suspend fun verify(model: CatalogModel) {
        val part = File(dir, model.file + ".part")
        if (part.length() != model.bytes) { part.delete(); fail(model, "Size mismatch: expected ${model.bytes} bytes, got ${part.length()}."); return }
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        var done = 0L
        FileInputStream(part).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
                done += n
                if (done % (64L shl 20) < n) _transfers.update { it + (model.id to TransferState.Verifying(model, done, model.bytes)) }
            }
        }
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        if (hex != model.sha256) { part.delete(); fail(model, "Checksum mismatch: the file is corrupt or was altered. It has been deleted."); return }
        if (!part.renameTo(File(dir, model.file))) { fail(model, "Could not move the verified file into place."); return }
        _transfers.update { it - model.id }
        refresh()
    }

    private fun fail(model: CatalogModel, message: String) {
        _transfers.update { it + (model.id to TransferState.Failed(model.displayName, message)) }
    }

    /** Copies a user-picked GGUF in. The header is checked before anything is copied. */
    fun import(uri: Uri) = scope.launch(Dispatchers.IO) {
        val cr = context.contentResolver
        var name = "model.gguf"
        var size = -1L
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                name = c.getString(0) ?: name
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        // Only a plain file name, never a path, may reach the file system.
        val safe = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").let { if (it.endsWith(".gguf", true)) it else "$it.gguf" }
        val key = "import:$safe"
        try {
            cr.openInputStream(uri)?.use { GgufReader.read(it) } ?: throw ModelException("Could not open the file.")
            if (File(dir, safe).exists()) throw ModelException("A model named $safe is already installed.")
            if (size > 0) checkSpace(size)
            val tmp = File(dir, "$safe.part")
            var done = 0L
            cr.openInputStream(uri)!!.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done % (32L shl 20) < n) _transfers.update { it + (key to TransferState.Importing(safe, done, size)) }
                    }
                }
            }
            if (!tmp.renameTo(File(dir, safe))) throw ModelException("Could not move the imported file into place.")
            _transfers.update { it - key }
            refresh()
        } catch (e: Exception) {
            File(dir, "$safe.part").delete()
            _transfers.update { it + (key to TransferState.Failed(safe, e.message ?: "Import failed.")) }
        }
    }

    suspend fun delete(model: InstalledModel) = withContext(Dispatchers.IO) {
        model.file.delete()
        refresh()
    }

    companion object {
        fun gb(b: Long) = String.format(java.util.Locale.US, "%.1f GB", b / 1e9)
    }
}
