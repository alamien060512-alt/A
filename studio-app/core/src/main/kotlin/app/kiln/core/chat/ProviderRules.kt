package app.kiln.core.chat

import java.net.URI

/**
 * Rules for user-configured OpenAI-compatible endpoints. Cloud endpoints must
 * use HTTPS. Plain HTTP is accepted only for hosts that are clearly on the
 * local network, so a typo can never send a prompt across the internet unencrypted.
 */
object ProviderRules {
    sealed interface UrlCheck {
        data class Ok(val normalized: String) : UrlCheck
        data class Invalid(val reason: String) : UrlCheck
    }

    fun checkBaseUrl(raw: String, location: ProcessingLocation): UrlCheck {
        val trimmed = raw.trim().trimEnd('/')
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return UrlCheck.Invalid("Not a valid URL.")
        val scheme = uri.scheme?.lowercase() ?: return UrlCheck.Invalid("Include http:// or https://.")
        val host = uri.host ?: return UrlCheck.Invalid("The URL has no host name.")
        if (scheme != "http" && scheme != "https") return UrlCheck.Invalid("Only http and https are supported.")
        if (uri.userInfo != null) return UrlCheck.Invalid("Do not put credentials in the URL; use the API key field.")
        if (location == ProcessingLocation.Local) return UrlCheck.Invalid("Local models do not use a URL.")
        val local = isLocalHost(host)
        if (location == ProcessingLocation.Cloud && scheme != "https") return UrlCheck.Invalid("Cloud providers must use https://.")
        if (location == ProcessingLocation.Lan && !local) return UrlCheck.Invalid("$host is not a local-network address. Add it as a cloud provider instead.")
        if (scheme == "http" && !local) return UrlCheck.Invalid("Plain http is only allowed on the local network.")
        return UrlCheck.Ok(trimmed)
    }

    fun isLocalHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("[").removeSuffix("]")
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa")) return true
        val parts = h.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size == 4 && h.count { it == '.' } == 3) {
            val (a, b) = parts
            return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254) || (a == 100 && b in 64..127)
        }
        if (':' in h) return h == "::1" || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")
        return !h.contains('.') // single-label names resolve only on the local network
    }

    /** Rough token estimate (about 4 characters per token); always labelled as an estimate. */
    fun estimateTokens(text: String): Long = (text.length + 3) / 4L

    data class Limits(val dailyRequests: Int, val dailyTokens: Long)
    data class Used(val requests: Int, val tokens: Long)

    fun limitReason(limits: Limits, used: Used): String? = when {
        limits.dailyRequests > 0 && used.requests >= limits.dailyRequests -> "Daily request limit (${limits.dailyRequests}) reached."
        limits.dailyTokens > 0 && used.tokens >= limits.dailyTokens -> "Daily token limit (${limits.dailyTokens}) reached."
        else -> null
    }
}
