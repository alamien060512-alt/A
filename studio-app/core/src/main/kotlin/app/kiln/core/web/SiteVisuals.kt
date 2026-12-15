package app.kiln.core.web

/**
 * Small models copy the placeholders in the instructions ("...", "emoji", the list of themes) or
 * write an icon as a word ("cake"). These fill the gaps with sensible choices so the page still looks finished.
 */
object SiteVisuals {
    private val words = mapOf(
        "cake" to "🎂", "bread" to "🍞", "loaf" to "🍞", "baguette" to "🥖", "croissant" to "🥐", "pastry" to "🥐", "pastries" to "🥐", "cookie" to "🍪", "donut" to "🍩", "pie" to "🥧",
        "coffee" to "☕", "tea" to "🍵", "pizza" to "🍕", "burger" to "🍔", "pasta" to "🍝", "salad" to "🥗", "fruit" to "🍎", "fruits" to "🍎", "vegetable" to "🥕", "meat" to "🥩", "fish" to "🐟",
        "food" to "🍽️", "menu" to "📋", "drink" to "🥤", "wine" to "🍷", "beer" to "🍺", "ice" to "🍨", "chocolate" to "🍫", "sweet" to "🍬", "delivery" to "🚚", "shipping" to "📦",
        "star" to "⭐", "quality" to "⭐", "heart" to "❤️", "love" to "💛", "fast" to "⚡", "speed" to "⚡", "time" to "⏰", "clock" to "⏰", "money" to "💰", "price" to "💰", "gift" to "🎁",
        "flower" to "🌸", "flowers" to "🌸", "plant" to "🌿", "garden" to "🌱", "tree" to "🌳", "eco" to "🌿", "organic" to "🌿", "natural" to "🌿", "sun" to "☀️", "water" to "💧", "fire" to "🔥",
        "music" to "🎵", "art" to "🎨", "design" to "🎨", "photo" to "📷", "camera" to "📷", "video" to "🎬", "book" to "📚", "learn" to "🎓", "school" to "🎓", "idea" to "💡", "light" to "💡",
        "code" to "💻", "computer" to "💻", "app" to "📱", "phone" to "📱", "web" to "🌐", "cloud" to "☁️", "lock" to "🔒", "security" to "🔒", "chart" to "📈", "growth" to "📈", "team" to "👥",
        "people" to "👥", "family" to "👨‍👩‍👧", "kids" to "🧸", "dog" to "🐶", "cat" to "🐱", "pet" to "🐾", "car" to "🚗", "travel" to "✈️", "map" to "🗺️", "home" to "🏠", "house" to "🏠",
        "tool" to "🛠️", "repair" to "🔧", "clean" to "🧼", "health" to "💚", "fitness" to "💪", "gym" to "🏋️", "yoga" to "🧘", "beauty" to "💄", "hair" to "💇", "support" to "💬", "chat" to "💬",
        "phone" to "📞", "email" to "✉️", "location" to "📍", "check" to "✅", "shield" to "🛡️", "trophy" to "🏆", "award" to "🏆", "rocket" to "🚀", "magic" to "✨", "new" to "✨",
    )
    private val cycle = listOf("✨", "⭐", "💡", "🎯", "🌟", "🔥", "💎", "🚀")

    private fun looksLikeEmoji(s: String) = s.isNotBlank() && s.length <= 12 && s.any { it.code > 0x2000 } && s.none { it.isLetterOrDigit() }

    /** [raw] if it is an emoji, else an emoji for the word the model wrote or for the item's title, else a pleasant default by position. */
    fun icon(raw: String, title: String, index: Int): String {
        val r = raw.trim()
        if (looksLikeEmoji(r)) return r
        // The item's own title says more than an icon word the model repeated for every item.
        val tokens = (title.split(Regex("[^A-Za-z]+")) + listOf(r)).map { it.lowercase().trim() }.filter { it.isNotEmpty() }
        for (t in tokens) (words[t] ?: words[t.removeSuffix("s")] ?: words[t.removeSuffix("es")])?.let { return it }
        return cycle[Math.floorMod(index, cycle.size)]
    }

    /** A theme from the model's words, else one that suits the subject, else a stable pick from the title. */
    fun theme(raw: String, subject: String, title: String): String {
        val r = raw.lowercase().trim()
        if (r in SiteSpec.themes) return r
        val text = "$subject $title".lowercase()
        val byTopic = listOf(
            "gold" to listOf("bak", "bread", "cake", "pastr", "coffee", "cafe", "tea", "restaurant", "jewel", "gold", "honey"),
            "sunset" to listOf("pizza", "burger", "grill", "bbq", "festival", "event", "party", "music", "dj", "taco"),
            "forest" to listOf("garden", "farm", "eco", "organic", "plant", "nature", "hike", "camp", "green", "landscap", "vegan"),
            "ocean" to listOf("ocean", "beach", "sea", "swim", "travel", "boat", "surf", "water", "dive", "clean"),
            "rose" to listOf("flower", "wedding", "beauty", "salon", "spa", "nail", "makeup", "fashion", "bridal", "cute"),
            "midnight" to listOf("tech", "code", "software", "app", "game", "gaming", "dev", "ai", "cyber", "crypto", "studio", "night"),
            "mono" to listOf("law", "lawyer", "finance", "consult", "architect", "portfolio", "photograph", "minimal", "accounting"),
        )
        byTopic.firstOrNull { (_, keys) -> keys.any { it in text } }?.let { return it.first }
        return SiteSpec.themes[Math.floorMod(title.lowercase().hashCode(), SiteSpec.themes.size)]
    }

    private val titles = mapOf(
        "features" to "Why choose us", "about" to "About us", "menu" to "Our menu", "pricing" to "Pricing", "products" to "Our products",
        "testimonials" to "What people say", "gallery" to "Gallery", "faq" to "Questions", "contact" to "Get in touch", "cta" to "Ready to start?", "steps" to "How it works",
    )

    /** A section title is missing if blank or just dots, dashes or the placeholder words from the instructions. */
    fun title(raw: String, type: String): String {
        val r = raw.trim()
        val placeholder = r.isEmpty() || r.none { it.isLetterOrDigit() } || r.lowercase() in setOf("title", "heading", "section title", "...")
        return if (placeholder) titles[type].orEmpty() else r
    }

    private val price = Regex("""(?:(?:[$€£]|USD|EUR)\s?\d+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?\s?(?:[$€£]|USD|EUR))""")

    /** Splits "Fresh loaves. $3" into the text and its price when the model put the price in the text. */
    fun splitPrice(text: String): Pair<String, String> {
        val m = price.findAll(text).lastOrNull() ?: return text to ""
        return text.removeRange(m.range).trim().trimEnd('.', ',', '-', '–', ':', ' ').let { if (it.isEmpty()) text else it } to m.value.trim()
    }
}
