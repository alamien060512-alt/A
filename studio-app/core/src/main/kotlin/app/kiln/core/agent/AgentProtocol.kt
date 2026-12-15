package app.kiln.core.agent

import org.json.JSONObject

/** What a tool can do, which decides whether it needs the user's approval. */
enum class ToolRisk(val label: String) { Read("Reads project files"), Write("Changes project files"), Execute("Runs a command"), Network("Contacts an external service") }

data class ToolSpec(val name: String, val risk: ToolRisk, val description: String, val params: Map<String, String>)

data class ToolCall(val tool: String, val args: Map<String, String>) {
    fun arg(name: String): String = args[name] ?: throw IllegalArgumentException("Missing argument \"$name\" for $tool")
    fun argOr(name: String, default: String) = args[name] ?: default
}

/** How much the agent may do without asking. Commands and network calls always ask unless [trustCommands]. */
enum class AgentPermission(val id: String, val label: String) {
    AskAll("ask", "Ask before every action"),
    AutoRead("read", "Read freely, ask before changes"),
    AutoEdit("edit", "Read and edit freely, ask before commands");

    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } ?: AutoRead }
}

enum class Decision { Allow, Ask, Deny }

object AgentPolicy {
    fun decide(risk: ToolRisk, permission: AgentPermission, trustCommands: Boolean = false): Decision = when (risk) {
        ToolRisk.Read -> if (permission == AgentPermission.AskAll) Decision.Ask else Decision.Allow
        ToolRisk.Write -> if (permission == AgentPermission.AutoEdit) Decision.Allow else Decision.Ask
        ToolRisk.Execute -> if (trustCommands && permission == AgentPermission.AutoEdit) Decision.Allow else Decision.Ask
        ToolRisk.Network -> Decision.Ask
    }
}

/**
 * Text protocol for tool use. It works the same with small local models and with remote
 * providers: the model writes one fenced block
 *
 *     ```tool
 *     {"tool": "read_file", "path": "src/Main.kt"}
 *     ```
 *
 * and stops. Kiln runs it (after approval when needed) and replies with the result.
 * A reply without a tool block is the final answer.
 */
object AgentProtocol {
    val builtinTools = listOf(
        ToolSpec("list_files", ToolRisk.Read, "List files in a project folder.", mapOf("path" to "folder, \"\" for the root", "recursive" to "\"true\" or \"false\"")),
        ToolSpec("read_file", ToolRisk.Read, "Read a text file.", mapOf("path" to "file path")),
        ToolSpec("search", ToolRisk.Read, "Search text in project files (case-insensitive).", mapOf("query" to "text to find", "path" to "optional folder")),
        ToolSpec("write_file", ToolRisk.Write, "Create or overwrite a file with the full new content.", mapOf("path" to "file path", "content" to "complete file content")),
        ToolSpec("edit_file", ToolRisk.Write, "Replace one exact snippet in a file. Use for small changes.", mapOf("path" to "file path", "find" to "exact existing text, unique in the file", "replace" to "new text")),
        ToolSpec("delete_file", ToolRisk.Write, "Delete a file or folder.", mapOf("path" to "path")),
        ToolSpec("run_command", ToolRisk.Execute, "Run a shell command in the project folder (Android toybox shell, 120 s limit).", mapOf("command" to "command line")),
        ToolSpec("git_status", ToolRisk.Read, "Show changed files in the project's Git repository.", emptyMap()),
        ToolSpec("git_diff", ToolRisk.Read, "Show uncommitted changes.", mapOf("path" to "optional file")),
    )

    fun systemPrompt(projectName: String, tree: String, tools: List<ToolSpec>, extra: String = ""): String = buildString {
        appendLine("You are Kiln's coding agent working in the project \"$projectName\". All paths are relative to the project root.")
        appendLine("To use a tool, reply with exactly one fenced block and nothing after it:")
        appendLine("```tool")
        appendLine("{\"tool\": \"<name>\", \"<arg>\": \"<value>\"}")
        appendLine("```")
        appendLine("Use valid JSON with string values; escape newlines in content as \\n. You will get the result back, then continue.")
        appendLine("When the task is done, reply normally (no tool block) with a short summary of what you changed.")
        appendLine("Read files before editing them. Prefer edit_file for small changes. Never invent file contents you have not read.")
        appendLine("You only change the project through tools. If the user asks you to create, build or change something, do it with write_file or edit_file, one file per call, with the complete content. Never just describe changes or paste code in a normal reply: nothing is saved that way, and never claim a change you did not make with a tool.")
        appendLine("Do not call a tool just to look around when the request is clear. For a new website, write index.html, style.css and app.js straight away. Example:")
        appendLine("```tool")
        appendLine("{\"tool\": \"write_file\", \"path\": \"index.html\", \"content\": \"<!doctype html>\\n<html>...</html>\\n\"}")
        appendLine("```")
        appendLine()
        appendLine("Tools:")
        tools.forEach { t ->
            append("- ").append(t.name).append(": ").append(t.description)
            if (t.params.isNotEmpty()) append(" Args: ").append(t.params.entries.joinToString { "${it.key} (${it.value})" })
            appendLine()
        }
        appendLine()
        appendLine("Project files (partial):")
        appendLine(tree)
        if (extra.isNotBlank()) { appendLine(); appendLine(extra) }
    }

    private val fence = Regex("```(?:tool|json)?\\s*\\n(\\{[\\s\\S]*?\\})\\s*\\n?```")

    /** The first tool call in [reply], or null if it is a final answer. Malformed JSON is reported, not ignored. */
    fun parse(reply: String): Result<ToolCall>? {
        val m = fence.find(reply) ?: return null
        return runCatching {
            val o = JSONObject(m.groupValues[1])
            val name = o.optString("tool").ifBlank { o.optString("name") }
            require(name.isNotBlank()) { "The tool block has no \"tool\" field." }
            val args = LinkedHashMap<String, String>()
            val src = o.optJSONObject("args") ?: o.optJSONObject("arguments") ?: o
            for (k in src.keys()) if (k != "tool" && k != "name") args[k] = src.get(k).toString()
            ToolCall(name, args)
        }
    }

    /** Text before the tool block: the model's reasoning shown to the user. */
    fun narration(reply: String): String = fence.find(reply)?.let { reply.substring(0, it.range.first).trim() } ?: reply.trim()

    /** Applies edit_file: the snippet must occur exactly once. */
    fun applyEdit(content: String, find: String, replace: String): String {
        require(find.isNotEmpty()) { "\"find\" is empty." }
        val first = content.indexOf(find)
        require(first >= 0) { "The text to replace was not found in the file." }
        require(content.indexOf(find, first + 1) < 0) { "The text to replace occurs more than once; include more surrounding lines." }
        return content.substring(0, first) + replace + content.substring(first + find.length)
    }

    fun toolResult(call: ToolCall, output: String, limit: Int = 12_000): String {
        val body = if (output.length > limit) output.take(limit) + "\n… (${output.length - limit} more characters cut)" else output
        return "Result of ${call.tool}:\n$body"
    }
}
