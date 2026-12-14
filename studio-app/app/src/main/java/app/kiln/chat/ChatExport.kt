package app.kiln.chat

import app.kiln.core.chat.MessageTree
import app.kiln.data.ConversationEntity
import app.kiln.data.MessageEntity
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Export keeps every branch (JSON) or the visible thread (Markdown). Import never trusts ids from the file. */
object ChatExport {
    fun toMarkdown(c: ConversationEntity, messages: List<MessageEntity>): String = buildString {
        appendLine("# ${c.title}")
        appendLine()
        val thread = MessageTree(messages, { it.id }, { it.parentId }, { it.createdAt }).thread(c.activeLeafId)
        for (m in thread) {
            val who = if (m.role == "user") "You" else "Assistant" + (m.modelLabel?.let { " ($it, ${m.location})" } ?: "")
            appendLine("**$who**")
            appendLine()
            appendLine(m.content.ifEmpty { m.error?.let { "_Error: ${it}_" } ?: "" })
            appendLine()
        }
    }

    fun toJson(c: ConversationEntity, messages: List<MessageEntity>): String = JSONObject().apply {
        put("format", "kiln-chat-v1")
        put("title", c.title); put("createdAt", c.createdAt); put("folder", c.folder); put("tags", c.tags)
        c.systemPrompt?.let { put("systemPrompt", it) }
        put("activeLeafId", c.activeLeafId)
        put("messages", JSONArray().apply {
            messages.forEach { m ->
                put(JSONObject().apply {
                    put("id", m.id); put("parentId", m.parentId ?: JSONObject.NULL); put("role", m.role)
                    put("content", m.content); put("createdAt", m.createdAt)
                    m.location?.let { put("location", it) }; m.modelLabel?.let { put("model", it) }
                })
            }
        })
    }.toString(2)

    /** Returns the new conversation with fresh ids. Throws on anything that is not a Kiln export. */
    fun fromJson(text: String): Pair<ConversationEntity, List<MessageEntity>> {
        val o = JSONObject(text)
        require(o.optString("format") == "kiln-chat-v1") { "Not a Kiln chat export." }
        val convId = UUID.randomUUID().toString()
        val arr = o.getJSONArray("messages")
        require(arr.length() <= 20_000) { "Too many messages." }
        val idMap = HashMap<String, String>()
        for (i in 0 until arr.length()) idMap[arr.getJSONObject(i).getString("id")] = UUID.randomUUID().toString()
        val msgs = (0 until arr.length()).map { i ->
            val m = arr.getJSONObject(i)
            val role = m.getString("role").takeIf { it in setOf("user", "assistant", "system") } ?: "user"
            MessageEntity(
                id = idMap.getValue(m.getString("id")), conversationId = convId,
                parentId = if (m.isNull("parentId")) null else idMap[m.getString("parentId")],
                role = role, content = m.optString("content").take(2_000_000), createdAt = m.optLong("createdAt"),
                location = m.optString("location").takeIf { it.isNotEmpty() }, modelLabel = m.optString("model").takeIf { it.isNotEmpty() },
                finishReason = "imported",
            )
        }
        val now = System.currentTimeMillis()
        val conv = ConversationEntity(
            id = convId, title = o.optString("title", "Imported chat").take(200), createdAt = o.optLong("createdAt", now), updatedAt = now,
            folder = o.optString("folder").take(100), tags = o.optString("tags").take(300),
            systemPrompt = if (o.has("systemPrompt")) o.getString("systemPrompt") else null,
            activeLeafId = if (o.isNull("activeLeafId")) null else idMap[o.optString("activeLeafId")],
        )
        return conv to msgs
    }
}
