package app.kiln.core.text

/**
 * Notices "make me an image of a tiger" typed as plain chat, so it can go to an image maker
 * instead of a text model that will refuse or draw a blue circle. Questions about an existing
 * picture ("what is in this image?") and code requests ("make a page with an image gallery")
 * are not picture requests.
 */
object ImageIntent {
    private val verb = Regex("""\b(make|create|draw|generate|design|paint|produce|render|illustrate|sketch|show|give|imagine|picture)\b""", RegexOption.IGNORE_CASE)
    private val noun = Regex("""\b(image|images|picture|pictures|photo|photograph|illustration|logo|icon|poster|wallpaper|drawing|painting|portrait|artwork|avatar|banner|sticker|cartoon|mascot|thumbnail|render)\b""", RegexOption.IGNORE_CASE)
    private val notAPicture = Regex("""\b(website|web ?page|html|css|javascript|python|kotlin|java|code|script|function|gallery|slideshow|spreadsheet|table|pdf|zip|file|csv|excel|word document|describe|explain|analy[sz]e|what is|what's|what are|caption|resize|convert|compress|edit)\b""", RegexOption.IGNORE_CASE)

    fun detect(text: String): Boolean {
        val t = text.trim()
        if (t.length < 6 || t.length > 600) return false
        if (notAPicture.containsMatchIn(t)) return false
        val v = verb.find(t) ?: return false
        val n = noun.find(t, v.range.first) ?: return false
        if (n.range.first - v.range.last > 45) return false
        // "can you make image" names no subject yet: let the model ask what to draw.
        return t.substring(n.range.last + 1).trim().split(Regex("\\s+")).count { it.isNotEmpty() } >= 2
    }
}
