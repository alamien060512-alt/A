package app.kiln.providers

import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.chat.ProviderRules
import app.kiln.data.KilnDb
import app.kiln.data.ProviderEntity
import app.kiln.data.SecretStore
import app.kiln.data.UsageEntity
import java.time.LocalDate
import java.util.UUID

class ProviderRepository(private val db: KilnDb, private val secrets: SecretStore, val client: OpenAiCompatibleClient) {
    val providers = db.providers().providers()

    fun location(p: ProviderEntity) = if (p.location == "lan") ProcessingLocation.Lan else ProcessingLocation.Cloud
    fun hasKey(id: String) = secrets.has("provider:$id")
    internal fun key(id: String) = secrets.get("provider:$id")

    /** Saves a provider. A blank [apiKey] keeps the stored key; null removes it. */
    suspend fun save(existing: ProviderEntity?, name: String, location: ProcessingLocation, baseUrl: String, model: String,
                     apiKey: String?, dailyRequests: Int, dailyTokens: Long, enabled: Boolean): ProviderEntity {
        val url = when (val c = ProviderRules.checkBaseUrl(baseUrl, location)) {
            is ProviderRules.UrlCheck.Ok -> c.normalized
            is ProviderRules.UrlCheck.Invalid -> throw ProviderException(c.reason)
        }
        require(name.isNotBlank()) { "Give the provider a name." }
        require(model.isNotBlank()) { "Enter the model id the server expects." }
        val p = ProviderEntity(
            id = existing?.id ?: UUID.randomUUID().toString(), name = name.trim(),
            location = if (location == ProcessingLocation.Lan) "lan" else "cloud",
            baseUrl = url, model = model.trim(), enabled = enabled,
            dailyRequestLimit = dailyRequests.coerceAtLeast(0), dailyTokenLimit = dailyTokens.coerceAtLeast(0),
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
        )
        db.providers().upsert(p)
        when {
            apiKey == null -> secrets.remove("provider:${p.id}")
            apiKey.isNotBlank() -> secrets.put("provider:${p.id}", apiKey.trim())
        }
        return p
    }

    suspend fun delete(p: ProviderEntity) { db.providers().delete(p.id); secrets.remove("provider:${p.id}") }
    suspend fun get(id: String) = db.providers().get(id)

    /** Connection test: lists models; reports whether the configured one is served. */
    suspend fun test(p: ProviderEntity): String {
        val models = client.listModels(p.baseUrl, key(p.id))
        return if (models.isEmpty()) "Connected. The server did not list any models."
        else if (p.model in models) "Connected. '${p.model}' is available (${models.size} models listed)."
        else "Connected, but '${p.model}' is not in the server's list: ${models.take(8).joinToString()}."
    }

    private fun today() = LocalDate.now().toString()

    suspend fun limitReason(p: ProviderEntity): String? {
        val u = db.usage().get(today(), p.id)
        return ProviderRules.limitReason(
            ProviderRules.Limits(p.dailyRequestLimit, p.dailyTokenLimit),
            ProviderRules.Used(u?.requests ?: 0, (u?.promptTokens ?: 0) + (u?.completionTokens ?: 0)),
        )
    }

    suspend fun record(providerId: String, prompt: Long, completion: Long, estimated: Boolean) {
        val day = today()
        val u = db.usage().get(day, providerId)
        db.usage().upsert(
            UsageEntity(day, providerId, (u?.requests ?: 0) + 1, (u?.promptTokens ?: 0) + prompt,
                (u?.completionTokens ?: 0) + completion, estimated || (u?.estimated ?: false)),
        )
    }
}
