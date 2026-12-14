package app.kiln.core.chat

enum class Role(val wire: String) { System("system"), User("user"), Assistant("assistant") }

data class PromptMessage(val role: Role, val content: String)

/** Generic ChatML, used only when a model has no usable template of its own. */
object ChatMlFormatter {
    fun format(messages: List<PromptMessage>, addAssistant: Boolean = true): String = buildString {
        for (m in messages) append("<|im_start|>").append(m.role.wire).append('\n').append(m.content).append("<|im_end|>\n")
        if (addAssistant) append("<|im_start|>assistant\n")
    }
    val stops = listOf("<|im_end|>", "<|im_start|>")
}

/**
 * Drops the oldest turns until the conversation fits the token budget. The
 * system prompt and the latest user message are always kept; if even those do
 * not fit, the result says so and the caller refuses to send.
 */
object ContextWindow {
    data class Result(val messages: List<PromptMessage>, val droppedTurns: Int, val fits: Boolean)

    suspend fun fit(messages: List<PromptMessage>, budgetTokens: Int, countTokens: suspend (List<PromptMessage>) -> Int): Result {
        if (countTokens(messages) <= budgetTokens) return Result(messages, 0, true)
        val system = messages.takeWhile { it.role == Role.System }
        val rest = messages.drop(system.size).toMutableList()
        var dropped = 0
        while (rest.size > 1) {
            rest.removeAt(0)
            dropped++
            // Keep turns aligned: never start the history with an assistant reply.
            while (rest.size > 1 && rest.first().role == Role.Assistant) { rest.removeAt(0); dropped++ }
            if (countTokens(system + rest) <= budgetTokens) return Result(system + rest, dropped, true)
        }
        val minimal = system + rest
        return Result(minimal, dropped, countTokens(minimal) <= budgetTokens)
    }
}

/** Where a request is processed. Shown on every reply. */
enum class ProcessingLocation(val label: String) { Local("On device"), Lan("LAN"), Cloud("Cloud") }

enum class ProcessingMode(val id: String, val label: String) {
    LocalOnly("local", "Local only"),
    Lan("lan", "Local + LAN"),
    Hybrid("hybrid", "Local + LAN + cloud"),
    ;
    fun allows(loc: ProcessingLocation) = when (this) {
        LocalOnly -> loc == ProcessingLocation.Local
        Lan -> loc != ProcessingLocation.Cloud
        Hybrid -> true
    }
    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } ?: LocalOnly }
}
