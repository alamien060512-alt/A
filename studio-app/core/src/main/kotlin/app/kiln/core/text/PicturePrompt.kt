package app.kiln.core.text

/** How hard the on-device picture maker works: more steps look better and take longer. */
enum class PictureQuality(val id: String, val label: String, val steps: Int, val size: Int) {
    Fast("fast", "Fast (smaller picture, about half the time)", 1, 384),
    Balanced("balanced", "Balanced", 2, 512),
    Best("best", "Best (slowest)", 4, 512);

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Balanced }
}

/**
 * Turns what a person typed ("make me an image of a tiger") into a prompt a picture model likes
 * ("a tiger, ...detail words"). Picture models want the subject and a style, not a request.
 */
object PicturePrompt {
    private val lead = Regex(
        """^\s*(?:(?:hey|hi|please|can you|could you|would you|will you|i want you to|i need|i want)\s+)*(?:(?:make|create|draw|generate|design|paint|produce|render|illustrate|sketch|show|give|imagine)\s+(?:me\s+)?)?(?:(?:an?\s+|the\s+|some\s+)?(?:image|images|picture|pictures|photo|photograph|illustration|drawing|painting|portrait|artwork|render)\s*)?(?:(?:of|showing|about)\s+)?""",
        RegexOption.IGNORE_CASE)
    private val vector = Regex("""\b(logo|icon|vector|flat|sticker|emblem|badge|mascot|clipart|symbol)\b""", RegexOption.IGNORE_CASE)
    private val styled = Regex("""\b(cartoon|anime|oil painting|watercolou?r|sketch|pixel art|3d|render|cinematic|photo|photograph|realistic|illustration|poster)\b""", RegexOption.IGNORE_CASE)

    fun clean(request: String): String {
        val t = request.trim().replace(Regex("""\s+"""), " ").trimEnd('.', '!', '?')
        val stripped = lead.replace(t, "").trim().ifEmpty { t }
        return stripped.take(300)
    }

    /** The prompt to give the picture model. */
    fun build(request: String): String {
        val subject = clean(request)
        val extra = when {
            vector.containsMatchIn(request) -> "vector illustration, flat design, clean simple shapes, centered, white background"
            styled.containsMatchIn(request) -> "highly detailed, sharp focus, beautiful composition"
            else -> "highly detailed, sharp focus, natural light, professional photo"
        }
        return "$subject, $extra"
    }

    /** What to avoid; used only when the model honours guidance. */
    const val Negative = "blurry, low quality, deformed, text, watermark, extra limbs"
}
