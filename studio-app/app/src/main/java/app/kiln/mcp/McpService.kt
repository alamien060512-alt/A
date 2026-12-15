package app.kiln.mcp

import android.content.Context
import app.kiln.agent.ToolProvider
import app.kiln.core.agent.ToolCall
import app.kiln.core.agent.ToolRisk
import app.kiln.core.agent.ToolSpec
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.chat.ProcessingMode
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.data.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

data class McpServer(val id: String, val name: String, val url: String, val location: ProcessingLocation, val enabled: Boolean)

data class McpTool(val name: String, val description: String, val schema: JSONObject)

sealed interface McpStatus {
    data object Idle : McpStatus
    data object Connecting : McpStatus
    data class Ready(val serverName: String, val tools: List<McpTool>) : McpStatus
    data class Failed(val message: String) : McpStatus
}

class McpException(message: String) : IOException(message)

/**
 * Model Context Protocol client over Streamable HTTP (JSON-RPC 2.0 POSTs; replies as JSON
 * or as an SSE stream). MCP tools are offered to the coding agent with Network risk, so
 * each call is shown and needs approval. A server counts as LAN or cloud like a provider,
 * so the processing mode decides whether it may be contacted at all.
 */
class McpService(context: Context, private val secrets: SecretStore, private val settings: StateFlow<SettingsSnapshot>,
                 private val timeoutSeconds: () -> Int) : ToolProvider {
    private val prefs = context.getSharedPreferences("mcp", Context.MODE_PRIVATE)
    private val _servers = MutableStateFlow(load())
    val servers: StateFlow<List<McpServer>> = _servers.asStateFlow()
    private val _status = MutableStateFlow<Map<String, McpStatus>>(emptyMap())
    val status: StateFlow<Map<String, McpStatus>> = _status.asStateFlow()
    private val sessions = HashMap<String, String?>()
    private val ids = AtomicLong(1)
    private val lock = Mutex()

    // ---------------------------------------------------------------- servers

    fun save(existing: McpServer?, name: String, url: String, location: ProcessingLocation, token: String?): McpServer {
        val u = url.trim().trimEnd('/')
        require(u.startsWith("https://") || (u.startsWith("http://") && location == ProcessingLocation.Lan)) {
            "Use https://, or http:// only for a server on your own network (LAN)."
        }
        val s = McpServer(existing?.id ?: UUID.randomUUID().toString(), name.trim().ifBlank { URL(u).host }, u, location, existing?.enabled ?: true)
        if (token != null) { if (token.isBlank()) secrets.remove(key(s.id)) else secrets.put(key(s.id), token.trim()) }
        persist(_servers.value.filter { it.id != s.id } + s)
        synchronized(sessions) { sessions.remove(s.id) }
        _status.value = _status.value - s.id
        return s
    }

    fun setEnabled(s: McpServer, enabled: Boolean) = persist(_servers.value.map { if (it.id == s.id) it.copy(enabled = enabled) else it })

    fun delete(s: McpServer) {
        secrets.remove(key(s.id)); persist(_servers.value.filter { it.id != s.id }); _status.value = _status.value - s.id
    }

    fun hasToken(s: McpServer) = secrets.has(key(s.id))

    /** Connects (initialize + tools/list) and caches the tool list. */
    suspend fun refresh(s: McpServer): McpStatus {
        _status.value = _status.value + (s.id to McpStatus.Connecting)
        val st = try {
            gate(s)
            val init = initialize(s)
            val serverName = init.optJSONObject("serverInfo")?.optString("name").orEmpty().ifBlank { s.name }
            McpStatus.Ready(serverName, listTools(s))
        } catch (e: Exception) { McpStatus.Failed(e.message ?: e.toString()) }
        _status.value = _status.value + (s.id to st)
        return st
    }

    // ---------------------------------------------------------------- agent tools

    private fun toolName(s: McpServer, t: McpTool) = "mcp_${s.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')}__${t.name}"

    override fun tools(): List<ToolSpec> = _servers.value.filter { it.enabled }.flatMap { s ->
        (_status.value[s.id] as? McpStatus.Ready)?.tools.orEmpty().map { t ->
            val props = t.schema.optJSONObject("properties")
            val params = props?.keys()?.asSequence()?.associateWith { k ->
                val p = props.optJSONObject(k)
                listOfNotNull(p?.optString("type")?.takeIf { it.isNotEmpty() }, p?.optString("description")?.takeIf { it.isNotEmpty() }).joinToString(": ")
            }.orEmpty()
            ToolSpec(toolName(s, t), ToolRisk.Network, "[MCP ${s.name}] ${t.description}".take(400), params)
        }
    }

    override suspend fun call(call: ToolCall): String {
        val (s, t) = _servers.value.filter { it.enabled }.firstNotNullOfOrNull { s ->
            (_status.value[s.id] as? McpStatus.Ready)?.tools?.firstOrNull { toolName(s, it) == call.tool }?.let { s to it }
        } ?: throw McpException("Unknown MCP tool ${call.tool}.")
        return callTool(s, t, call.args)
    }

    suspend fun callTool(s: McpServer, t: McpTool, args: Map<String, String>): String {
        gate(s)
        val r = request(s, "tools/call", JSONObject().put("name", t.name).put("arguments", typed(t.schema, args)))
        val content = r.optJSONArray("content") ?: JSONArray()
        val text = (0 until content.length()).joinToString("\n") { i ->
            val c = content.getJSONObject(i)
            when (c.optString("type")) {
                "text" -> c.optString("text")
                "resource" -> c.optJSONObject("resource")?.optString("text").orEmpty().ifEmpty { "[resource ${c.optJSONObject("resource")?.optString("uri")}]" }
                else -> "[${c.optString("type")} content omitted]"
            }
        }.ifEmpty { r.optJSONObject("structuredContent")?.toString(2).orEmpty() }
        return if (r.optBoolean("isError")) "Tool error: $text" else text
    }

    // ---------------------------------------------------------------- protocol

    private fun gate(s: McpServer) {
        val mode = ProcessingMode.of(settings.value[Settings.processingMode])
        if (!mode.allows(s.location))
            throw McpException("Blocked: ${s.name} is ${s.location.label}, but Settings › Network allows ${mode.label}. Nothing was sent.")
    }

    private suspend fun initialize(s: McpServer): JSONObject = lock.withLock {
        synchronized(sessions) { sessions.remove(s.id) }
        val r = post(s, rpc("initialize", JSONObject().put("protocolVersion", ProtocolVersion)
            .put("capabilities", JSONObject()).put("clientInfo", JSONObject().put("name", "Kiln").put("version", "1.0"))))
        post(s, JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized"), expectReply = false)
        r
    }

    private suspend fun listTools(s: McpServer): List<McpTool> {
        val out = ArrayList<McpTool>()
        var cursor: String? = null
        do {
            val r = request(s, "tools/list", JSONObject().apply { cursor?.let { put("cursor", it) } })
            val a = r.optJSONArray("tools") ?: JSONArray()
            for (i in 0 until a.length()) a.getJSONObject(i).let { t ->
                out += McpTool(t.getString("name"), t.optString("description"), t.optJSONObject("inputSchema") ?: JSONObject())
            }
            cursor = r.optString("nextCursor").takeIf { it.isNotEmpty() }
        } while (cursor != null && out.size < 500)
        return out
    }

    /** Sends a request; re-initializes once if the server forgot the session. */
    private suspend fun request(s: McpServer, method: String, params: JSONObject): JSONObject {
        if (synchronized(sessions) { !sessions.containsKey(s.id) }) initialize(s)
        return try { post(s, rpc(method, params)) }
        catch (e: SessionExpired) { initialize(s); post(s, rpc(method, params)) }
    }

    private fun rpc(method: String, params: JSONObject) = JSONObject().put("jsonrpc", "2.0").put("id", ids.getAndIncrement()).put("method", method).put("params", params)

    private class SessionExpired : IOException("MCP session expired")

    private suspend fun post(s: McpServer, body: JSONObject, expectReply: Boolean = true): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(s.url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true
            c.connectTimeout = 15_000; c.readTimeout = timeoutSeconds() * 1000
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json, text/event-stream")
            c.setRequestProperty("MCP-Protocol-Version", ProtocolVersion)
            secrets.get(key(s.id))?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            synchronized(sessions) { sessions[s.id] }?.let { c.setRequestProperty("Mcp-Session-Id", it) }
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            if (code == 404 && synchronized(sessions) { sessions[s.id] } != null && body.optString("method") != "initialize") throw SessionExpired()
            if (code == 401 || code == 403) throw McpException("${s.name} refused access (HTTP $code). Check the token.")
            if (code !in 200..299) throw McpException("${s.name}: HTTP $code ${c.errorStream?.bufferedReader()?.readText()?.take(200).orEmpty()}")
            if (body.optString("method") == "initialize") synchronized(sessions) { sessions[s.id] = c.getHeaderField("Mcp-Session-Id") }
            if (!expectReply || code == 202) return@withContext JSONObject()
            val wantId = body.opt("id")
            val type = c.contentType.orEmpty()
            val msg: JSONObject = if (type.startsWith("text/event-stream")) {
                var found: JSONObject? = null
                c.inputStream.bufferedReader().useLines { lines ->
                    val data = StringBuilder()
                    for (line in lines) {
                        if (line.startsWith("data:")) data.append(line.removePrefix("data:").trimStart())
                        else if (line.isEmpty() && data.isNotEmpty()) {
                            val o = runCatching { JSONObject(data.toString()) }.getOrNull(); data.clear()
                            if (o != null && o.opt("id")?.toString() == wantId?.toString()) { found = o; break }
                        }
                    }
                    if (found == null && data.isNotEmpty()) found = runCatching { JSONObject(data.toString()) }.getOrNull()
                }
                found ?: throw McpException("${s.name} closed the stream without a reply.")
            } else JSONObject(c.inputStream.bufferedReader().readText())
            msg.optJSONObject("error")?.let { throw McpException("${s.name}: ${it.optString("message", "error")}") }
            msg.optJSONObject("result") ?: JSONObject()
        } finally { c.disconnect() }
    }

    private fun persist(list: List<McpServer>) {
        _servers.value = list.sortedBy { it.name.lowercase() }
        prefs.edit().putString("servers", JSONArray().apply {
            list.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url).put("location", it.location.name).put("enabled", it.enabled)) }
        }.toString()).apply()
    }

    private fun load(): List<McpServer> = runCatching {
        val a = JSONArray(prefs.getString("servers", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            McpServer(it.getString("id"), it.getString("name"), it.getString("url"), ProcessingLocation.valueOf(it.getString("location")), it.optBoolean("enabled", true))
        }
    }.getOrDefault(emptyList())

    private fun key(id: String) = "mcp:$id"

    companion object {
        const val ProtocolVersion = "2025-06-18"

        /** The agent's arguments are strings; convert them to the types the tool's JSON schema asks for. */
        fun typed(schema: JSONObject, args: Map<String, String>): JSONObject {
            val props = schema.optJSONObject("properties") ?: JSONObject()
            return JSONObject().apply {
                args.forEach { (k, v) ->
                    val type = props.optJSONObject(k)?.opt("type").let { if (it is JSONArray) it.optString(0) else it as? String }
                    put(k, when (type) {
                        "integer" -> v.trim().toLongOrNull() ?: v
                        "number" -> v.trim().toDoubleOrNull() ?: v
                        "boolean" -> v.trim().lowercase().toBooleanStrictOrNull() ?: v
                        "object" -> runCatching { JSONObject(v) }.getOrDefault(v)
                        "array" -> runCatching { JSONArray(v) }.getOrElse { JSONArray(v.split(',').map(String::trim)) }
                        else -> v
                    })
                }
            }
        }
    }
}
