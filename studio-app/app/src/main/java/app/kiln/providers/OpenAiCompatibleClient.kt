package app.kiln.providers

import app.kiln.core.chat.PromptMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ProviderException(message: String) : IOException(message)

sealed interface RemoteEvent {
    data class Text(val text: String) : RemoteEvent
    /** Token usage as reported by the server; null fields mean it did not say. */
    data class Done(val promptTokens: Long?, val completionTokens: Long?, val finishReason: String?) : RemoteEvent
}

data class RemoteSampling(val temperature: Float, val topP: Float, val maxTokens: Int, val seed: Int?, val stop: List<String>)

/**
 * Minimal client for the OpenAI-compatible chat API that llama.cpp's
 * llama-server, Ollama, LM Studio, vLLM and most cloud gateways expose.
 * The API key is sent only in the Authorization header, and only to the
 * provider's own base URL.
 */
class OpenAiCompatibleClient(private val timeoutSeconds: () -> Int) {

    private fun open(url: String, apiKey: String?, method: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = timeoutSeconds() * 1000
            instanceFollowRedirects = false // never forward the key to another host
            setRequestProperty("Accept", if (method == "POST") "text/event-stream" else "application/json")
            if (!apiKey.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
        }

    suspend fun listModels(baseUrl: String, apiKey: String?): List<String> = withContext(Dispatchers.IO) {
        val c = open("$baseUrl/models", apiKey, "GET")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw ProviderException("HTTP $code: ${c.errorStream?.bufferedReader()?.readText()?.take(300).orEmpty()}")
            val data = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("data") ?: JSONArray()
            (0 until data.length()).map { data.getJSONObject(it).optString("id") }.filter { it.isNotEmpty() }
        } finally { c.disconnect() }
    }

    /** An image or audio clip attached to the last user message. */
    data class Attachment(val mime: String, val bytes: ByteArray)

    fun streamChat(baseUrl: String, apiKey: String?, model: String, messages: List<PromptMessage>, s: RemoteSampling,
                   attachments: List<Attachment> = emptyList()): Flow<RemoteEvent> = flow {
        val lastUser = messages.indexOfLast { it.role == app.kiln.core.chat.Role.User }
        val body = JSONObject().apply {
            put("model", model)
            put("stream", true)
            put("stream_options", JSONObject().put("include_usage", true))
            put("temperature", s.temperature.toDouble())
            put("top_p", s.topP.toDouble())
            put("max_tokens", s.maxTokens)
            s.seed?.let { put("seed", it) }
            if (s.stop.isNotEmpty()) put("stop", JSONArray(s.stop.take(4)))
            put("messages", JSONArray().apply {
                messages.forEachIndexed { i, m ->
                    if (i == lastUser && attachments.isNotEmpty()) {
                        // OpenAI-style content parts: images as data URLs, audio as input_audio.
                        val parts = JSONArray()
                        attachments.forEach { a ->
                            val b64 = android.util.Base64.encodeToString(a.bytes, android.util.Base64.NO_WRAP)
                            if (a.mime.startsWith("image/")) parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:${a.mime};base64,$b64")))
                            else parts.put(JSONObject().put("type", "input_audio").put("input_audio", JSONObject().put("data", b64).put("format", a.mime.substringAfter('/').replace("mpeg", "mp3").replace("x-wav", "wav"))))
                        }
                        parts.put(JSONObject().put("type", "text").put("text", m.content))
                        put(JSONObject().put("role", m.role.wire).put("content", parts))
                    } else put(JSONObject().put("role", m.role.wire).put("content", m.content))
                }
            })
        }
        val c = open("$baseUrl/chat/completions", apiKey, "POST")
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) {
                val err = c.errorStream?.bufferedReader()?.readText().orEmpty()
                val msg = runCatching { JSONObject(err).optJSONObject("error")?.optString("message") }.getOrNull()
                throw ProviderException("HTTP $code${if (!msg.isNullOrBlank()) ": $msg" else if (err.isNotBlank()) ": ${err.take(300)}" else ""}")
            }
            var prompt: Long? = null
            var completion: Long? = null
            var finish: String? = null
            c.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    currentCoroutineContext().ensureActive()
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val obj = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    obj.optJSONObject("error")?.let { throw ProviderException(it.optString("message", "Provider error")) }
                    obj.optJSONObject("usage")?.let { u ->
                        prompt = u.optLong("prompt_tokens", -1).takeIf { it >= 0 }
                        completion = u.optLong("completion_tokens", -1).takeIf { it >= 0 }
                    }
                    val choice = obj.optJSONArray("choices")?.optJSONObject(0) ?: continue
                    choice.optString("finish_reason").takeIf { it.isNotEmpty() && it != "null" }?.let { finish = it }
                    val delta = choice.optJSONObject("delta")?.optString("content").orEmpty()
                    if (delta.isNotEmpty()) emit(RemoteEvent.Text(delta))
                }
            }
            emit(RemoteEvent.Done(prompt, completion, finish))
        } finally { c.disconnect() }
    }.flowOn(Dispatchers.IO)

    private fun fail(c: HttpURLConnection, code: Int): Nothing {
        val err = c.errorStream?.bufferedReader()?.readText().orEmpty()
        val msg = runCatching { JSONObject(err).optJSONObject("error")?.optString("message") }.getOrNull()
        throw ProviderException("HTTP $code${if (!msg.isNullOrBlank()) ": $msg" else if (err.isNotBlank()) ": ${err.take(300)}" else ""}")
    }

    /** POST /images/generations; returns PNG/JPEG bytes (b64_json). */
    suspend fun generateImage(baseUrl: String, apiKey: String?, model: String, prompt: String, size: String): ByteArray = withContext(Dispatchers.IO) {
        val c = open("$baseUrl/images/generations", apiKey, "POST")
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json")
            c.outputStream.use { it.write(JSONObject().put("model", model).put("prompt", prompt).put("size", size).put("n", 1).put("response_format", "b64_json").toString().toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) fail(c, code)
            val d = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("data")?.optJSONObject(0) ?: throw ProviderException("No image in the response.")
            val b64 = d.optString("b64_json")
            if (b64.isEmpty()) throw ProviderException("The provider returned a URL instead of image data; Kiln does not fetch other hosts.")
            android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
        } finally { c.disconnect() }
    }

    /** POST /audio/transcriptions (multipart), e.g. whisper.cpp server, LocalAI, OpenAI. */
    suspend fun transcribe(baseUrl: String, apiKey: String?, model: String, fileName: String, mime: String, audio: ByteArray, language: String?): String = withContext(Dispatchers.IO) {
        val boundary = "kiln" + System.nanoTime()
        val c = open("$baseUrl/audio/transcriptions", apiKey, "POST")
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            c.setRequestProperty("Accept", "application/json")
            c.outputStream.use { o ->
                fun field(n: String, v: String) = o.write("--$boundary\r\nContent-Disposition: form-data; name=\"$n\"\r\n\r\n$v\r\n".toByteArray())
                field("model", model)
                field("response_format", "json")
                if (!language.isNullOrBlank()) field("language", language)
                o.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${fileName.replace("\"", "")}\"\r\nContent-Type: $mime\r\n\r\n".toByteArray())
                o.write(audio)
                o.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = c.responseCode
            if (code !in 200..299) fail(c, code)
            val body = c.inputStream.bufferedReader().readText()
            runCatching { JSONObject(body).optString("text") }.getOrNull() ?: body
        } finally { c.disconnect() }
    }
}
