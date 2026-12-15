package app.kiln.core.web

import org.json.JSONArray
import org.json.JSONObject

/** One block of a page. Unused fields stay empty; [type] decides which are shown. */
data class SiteSection(
    val type: String,
    val title: String = "",
    val text: String = "",
    val items: List<SiteItem> = emptyList(),
    val button: String = "",
    val email: String = "",
    val phone: String = "",
    val address: String = "",
)

/** A card, menu line, quote, question or statistic, depending on the section. */
data class SiteItem(val icon: String = "", val title: String = "", val text: String = "", val price: String = "", val tag: String = "")

data class SiteSpec(val title: String, val tagline: String, val theme: String, val emoji: String, val sections: List<SiteSection>) {
    fun toJson(): String = JSONObject().put("title", title).put("tagline", tagline).put("theme", theme).put("emoji", emoji)
        .put("sections", JSONArray().apply {
            sections.forEach { s ->
                put(JSONObject().put("type", s.type).put("title", s.title).put("text", s.text).put("button", s.button).put("email", s.email).put("phone", s.phone).put("address", s.address)
                    .put("items", JSONArray().apply { s.items.forEach { i -> put(JSONObject().put("icon", i.icon).put("title", i.title).put("text", i.text).put("price", i.price).put("tag", i.tag)) } }))
            }
        }).toString()

    companion object {
        val themes = listOf("aurora", "sunset", "forest", "ocean", "midnight", "rose", "mono", "gold")
        val types = setOf("hero", "features", "about", "menu", "pricing", "products", "testimonials", "gallery", "faq", "contact", "cta", "steps")

        /** The JSON object in [reply], however the model wrapped, broke or cut it; null if there is none. */
        fun readObject(reply: String): JSONObject? = LenientJson.parseObject(reply)

        /** Reads what a model wrote. Never fails: missing or broken parts fall back to sensible defaults built from [request]. */
        fun parse(reply: String, request: String): SiteSpec = from(readObject(reply), request)


        fun from(o: JSONObject?, request: String): SiteSpec {
            fun s(j: JSONObject?, k: String) = j?.optString(k, "")?.trim().orEmpty().replace(Regex("\\s+"), " ").take(400)
            val subject = Subject.of(request)
            val title = s(o, "title").ifBlank { subject.replaceFirstChar { it.uppercase() } }.take(60)
            val tagline = s(o, "tagline").ifBlank { "Welcome to $title" }
            val theme = SiteVisuals.theme(s(o, "theme"), subject, title)
            val emoji = SiteVisuals.icon(s(o, "emoji"), "$subject $title", 0)
            val secs = ArrayList<SiteSection>()
            o?.optJSONArray("sections")?.let { a ->
                for (i in 0 until a.length()) {
                    val j = a.optJSONObject(i) ?: continue
                    val type = s(j, "type").lowercase().let { if (it in types) it else if (it.isEmpty()) "about" else "about" }
                    val items = ArrayList<SiteItem>()
                    val priced = type in setOf("menu", "pricing", "products")
                    j.optJSONArray("items")?.let { ia ->
                        for (k in 0 until ia.length()) {
                            val it = ia.optJSONObject(k)
                            if (it != null) {
                                val itTitle = s(it, "title").ifBlank { s(it, "name") }
                                var itText = s(it, "text").ifBlank { s(it, "description").ifBlank { s(it, "quote") } }
                                var itPrice = s(it, "price")
                                if (priced && itPrice.isBlank()) SiteVisuals.splitPrice(itText).let { (t, p) -> itText = t; itPrice = p }
                                val wantsIcon = type in setOf("features", "steps", "menu", "pricing", "products", "gallery")
                                items += SiteItem(if (wantsIcon) SiteVisuals.icon(s(it, "icon"), itTitle, k) else "", itTitle, itText, itPrice, s(it, "tag").ifBlank { s(it, "role") })
                            } else if (ia.optString(k).isNotBlank()) items += SiteItem(title = ia.optString(k).take(120))
                        }
                    }
                    val sec = SiteSection(type, SiteVisuals.title(s(j, "title").ifBlank { s(j, "heading") }, type), s(j, "text").ifBlank { s(j, "subtitle") }, items.take(12), s(j, "button"), s(j, "email"), s(j, "phone"), s(j, "address"))
                    if (sec.title.isNotBlank() || sec.text.isNotBlank() || sec.items.isNotEmpty() || type == "hero") secs += sec
                }
            }
            return SiteSpec(title, tagline, theme, emoji, normalise(secs.take(10), title, tagline, subject))
        }

        /** Every site starts with a hero, and a bare outline still comes out as a complete page. */
        private fun normalise(list: List<SiteSection>, title: String, tagline: String, subject: String): List<SiteSection> {
            val out = list.toMutableList()
            if (out.none { it.type == "hero" }) out.add(0, SiteSection("hero", title, tagline, button = "Get in touch"))
            else out[out.indexOfFirst { it.type == "hero" }] = out.first { it.type == "hero" }.let { if (it.title.isBlank()) it.copy(title = title) else it }
            if (out.size < 3) {
                out += SiteSection("features", "Why $title", "", listOf(SiteItem("⭐", "Made with care", "Everything about $subject is done with attention to detail."),
                    SiteItem("⚡", "Simple and fast", "Easy to use, quick to get started."), SiteItem("💬", "Friendly help", "Questions? We are always happy to talk.")))
                out += SiteSection("contact", "Get in touch", "We would love to hear from you.")
            }
            if (out.none { it.type == "contact" }) out += SiteSection("contact", "Get in touch", "We would love to hear from you.")
            return out
        }
    }
}

/** A short noun phrase for what the site is about, taken from the request ("a website for my bakery" -> "my bakery"). */
object Subject {
    private val lead = Regex("""^\s*(?:please\s+|can you\s+|could you\s+|i want\s+|i need\s+)*(?:make|build|create|design|generate|write|give)\s+(?:me\s+)?(?:an?\s+|the\s+)?(?:(?:beautiful|beutiful|nice|modern|simple|great|cool|professional|responsive|pretty|amazing)\s+)*(?:website|web ?site|web ?page|landing page|site|page|portfolio)\s*(?:for|about|of|on)?\s*""", RegexOption.IGNORE_CASE)
    fun of(request: String): String = lead.replace(request.trim().trimEnd('.', '!', '?'), "").trim().ifBlank { "my project" }.take(60)
}

/**
 * Closes whatever a model left open in JSON it was still writing or that hit the length limit:
 * drops a half-written key or value, closes strings, arrays and objects. The result may be
 * shorter than intended but is valid.
 */
object JsonRepair {
    fun complete(text: String): String {
        val sb = StringBuilder()
        val stack = ArrayList<Char>()
        var inStr = false; var esc = false
        var lastSafe = 0            // length of sb at the last point where the JSON is complete enough to cut
        var safeStack = 0
        var safeStackCopy: List<Char> = emptyList()
        for (ch in text) {
            sb.append(ch)
            if (inStr) {
                if (esc) esc = false else if (ch == '\\') esc = true else if (ch == '"') { inStr = false }
                continue
            }
            when (ch) {
                '"' -> inStr = true
                '{', '[' -> stack += ch
                '}', ']' -> { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1); if (stack.isEmpty()) return sb.toString() }
            }
            if (ch == ',' || ch == '{' || ch == '[' ) { lastSafe = sb.length; safeStack = stack.size; safeStackCopy = stack.toList() }
        }
        if (stack.isEmpty()) return sb.toString()
        // Cut back to the last comma or opening bracket outside a string, then close what is open there.
        val cut = if (lastSafe > 0) sb.substring(0, lastSafe).trimEnd(',') else sb.toString()
        val open = if (lastSafe > 0) safeStackCopy else stack
        val closers = open.reversed().joinToString("") { if (it == '{') "}" else "]" }
        return cut + closers
    }
}
