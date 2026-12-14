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

    fun streamChat(baseUrl: String, apiKey: String?, model: String, messages: List<PromptMessage>, s: RemoteSampling): Flow<RemoteEvent> = flow {
        val body = JSONObject().apply {
            put("model", model)
            put("stream", true)
            put("stream_options", JSONObject().put("include_usage", true))
            put("temperature", s.temperature.toDouble())
            put("top_p", s.topP.toDouble())
            put("max_tokens", s.maxTokens)
            s.seed?.let { put("seed", it) }
            if (s.stop.isNotEmpty()) put("stop", JSONArray(s.stop.take(4)))
            put("messages", JSONArray().apply { messages.forEach { put(JSONObject().put("role", it.role.wire).put("content", it.content)) } })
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
}
