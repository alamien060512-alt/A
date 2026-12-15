package app.kiln.agent

import app.kiln.core.agent.AgentPermission
import app.kiln.core.agent.AgentPolicy
import app.kiln.core.agent.AgentProtocol
import app.kiln.core.text.CodeFiles
import app.kiln.core.agent.Decision
import app.kiln.core.agent.ToolCall
import app.kiln.core.agent.ToolRisk
import app.kiln.core.agent.ToolSpec
import app.kiln.core.chat.PromptMessage
import app.kiln.core.chat.Role
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.core.workspace.DiffLine
import app.kiln.core.workspace.LineDiff
import app.kiln.git.GitService
import app.kiln.inference.ModelGateway
import app.kiln.terminal.ShellSession
import app.kiln.workspace.Project
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface AgentStep {
    data class Task(val text: String) : AgentStep
    data class Thought(val text: String) : AgentStep
    data class Action(
        val call: ToolCall, val risk: ToolRisk, val preview: List<DiffLine>?, val summary: String,
        val state: ActionState, val output: String? = null,
    ) : AgentStep
    data class Answer(val text: String) : AgentStep
    data class Problem(val text: String) : AgentStep
}

enum class ActionState { Waiting, Approved, AutoApproved, Declined, Done, Failed }

enum class RunStatus { Idle, Thinking, WaitingForYou, Finished, Stopped, Failed }

data class AgentRun(
    val project: String,
    val model: String,
    val steps: List<AgentStep> = emptyList(),
    val status: RunStatus = RunStatus.Idle,
    val streaming: String = "",
    val toolCalls: Int = 0,
    /** Original content of every file this run changed (null = did not exist), for undo. */
    val backups: Map<String, String?> = emptyMap(),
)

/** Extra tools (MCP servers) plugged into the agent. */
interface ToolProvider {
    fun tools(): List<ToolSpec>
    suspend fun call(call: ToolCall): String
}

/**
 * The coding agent: a model works on one project through tools. Every action is shown;
 * changes come with a diff; anything the permission mode does not allow waits for the
 * user's approval. Nothing outside the project folder is reachable (ScopedFs), commands
 * run with the app's own permissions, and each run is logged to .kiln/agent-log.md.
 */
class AgentService(
    private val gateway: ModelGateway,
    private val git: GitService,
    private val settings: StateFlow<SettingsSnapshot>,
    private val scope: CoroutineScope,
    private val shellEnv: (Project) -> Map<String, String>,
    private val extraTools: () -> List<ToolProvider>,
) {
    private val _run = MutableStateFlow<AgentRun?>(null)
    val run: StateFlow<AgentRun?> = _run.asStateFlow()
    private var job: Job? = null
    private var pending: CompletableDeferred<Boolean>? = null
    private val history = ArrayList<PromptMessage>()
    private var project: Project? = null

    val isActive get() = job?.isActive == true

    private fun update(f: (AgentRun) -> AgentRun) { _run.value = _run.value?.let(f) }
    private fun add(step: AgentStep) = update { it.copy(steps = it.steps + step) }
    private fun replaceLast(step: AgentStep.Action) = update { r ->
        val i = r.steps.indexOfLast { it is AgentStep.Action }
        r.copy(steps = r.steps.toMutableList().also { l -> l[i] = step })
    }

    /** Starts a new task, or continues the current conversation with [task] as a follow-up. */
    fun start(p: Project, modelRef: String?, task: String, continueRun: Boolean) {
        if (isActive) return
        val fresh = !continueRun || _run.value?.project != p.name
        if (fresh) {
            history.clear()
            _run.value = AgentRun(p.name, modelRef.orEmpty())
            history += PromptMessage(Role.System, AgentProtocol.systemPrompt(p.name, tree(p), allTools(p)))
        }
        project = p
        add(AgentStep.Task(task))
        history += PromptMessage(Role.User, task)
        log(p, "\n## ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}\n**Task:** $task\n")
        job = scope.launch { loop(p, modelRef) }
    }

    fun approve(yes: Boolean) { pending?.complete(yes) }

    fun stop() {
        pending?.complete(false)
        job?.cancel()
        update { it.copy(status = RunStatus.Stopped, streaming = "") }
    }

    fun clear() { if (!isActive) { _run.value = null; history.clear() } }

    /** Restores every file this run changed. */
    fun undoRun(): Int {
        val p = project ?: return 0
        val b = _run.value?.backups ?: return 0
        b.forEach { (path, old) -> runCatching { if (old == null) p.fs.delete(path) else p.fs.write(path, old) } }
        log(p, "Undid ${b.size} file change(s).\n")
        update { it.copy(backups = emptyMap()) }
        return b.size
    }

    /** Git tools are offered only in a Git repository, so small models don't keep calling them and failing. */
    private fun allTools(p: Project) = AgentProtocol.builtinTools.filter { p.isGit || !it.name.startsWith("git_") } + extraTools().flatMap { it.tools() }

    private fun tree(p: Project): String {
        val list = runCatching { p.fs.list("", recursive = true, limit = 300) }.getOrDefault(emptyList())
        return list.joinToString("\n") { if (it.isDirectory) "${it.path}/" else it.path }.ifEmpty { "(empty project)" }
    }

    private suspend fun loop(p: Project, modelRef: String?) {
        val max = settings.value[Settings.agentMaxSteps]
        var nudged = false
        var lastSig: String? = null
        var repeats = 0
        try {
            while (true) {
                update { it.copy(status = RunStatus.Thinking, streaming = "") }
                val sb = StringBuilder()
                var last = 0L
                gateway.complete(modelRef, history, maxTokens = 4096, temperature = 0.2f).collect { t ->
                    sb.append(t)
                    val now = System.currentTimeMillis()
                    if (now - last > 100) { last = now; update { it.copy(streaming = sb.toString()) } }
                }
                val reply = sb.toString()
                update { it.copy(streaming = "") }
                history += PromptMessage(Role.Assistant, reply)
                val parsed = AgentProtocol.parse(reply)
                if (parsed == null) {
                    // A small model sometimes pastes code in its answer instead of saving it. Ask once to save it for real.
                    val wrote = _run.value?.steps.orEmpty().any { it is AgentStep.Action && it.risk == ToolRisk.Write }
                    if (!nudged && !wrote && CodeFiles.extract(reply).any { it.path.contains('.') }) {
                        nudged = true
                        add(AgentStep.Problem("The model wrote code in its answer but saved nothing. Asking it to save the files with write_file."))
                        history += PromptMessage(Role.User, "Nothing was saved: code in a normal reply is not written to the project. " +
                            "Save each file now with a write_file tool call, one file per call, with the complete content.")
                        continue
                    }
                    add(AgentStep.Answer(reply.trim()))
                    log(p, "**Answer:** ${reply.trim()}\n")
                    update { it.copy(status = RunStatus.Finished) }
                    return
                }
                AgentProtocol.narration(reply).takeIf { it.isNotBlank() }?.let { add(AgentStep.Thought(it)) }
                val call = parsed.getOrNull()
                if (call == null) {
                    val e = parsed.exceptionOrNull()
                    add(AgentStep.Problem("The model wrote an invalid tool call: ${e?.message}"))
                    history += PromptMessage(Role.User, "Your tool block was not valid JSON (${e?.message}). Write one valid ```tool block.")
                    continue
                }
                if ((_run.value?.toolCalls ?: 0) >= max) {
                    add(AgentStep.Problem("Reached the step limit ($max). Send a message to let it continue."))
                    update { it.copy(status = RunStatus.Stopped) }
                    return
                }
                // Small models can get stuck repeating one call. Refuse an immediate repeat once,
                // then stop the run instead of burning the step budget.
                val sig = call.tool + call.args.toSortedMap().toString()
                repeats = if (sig == lastSig) repeats + 1 else 0
                lastSig = sig
                if (repeats >= 2) {
                    add(AgentStep.Problem("The model kept repeating the same action (${call.tool}). Stopped. Rephrase the task or try a larger model."))
                    update { it.copy(status = RunStatus.Stopped) }
                    return
                }
                if (repeats == 1) {
                    add(AgentStep.Problem("Skipped a repeat of the previous ${call.tool} call."))
                    history += PromptMessage(Role.User, "You just made this exact ${call.tool} call; its result is above and will not change. " +
                        "Do not repeat it. Take a different step, or reply without a tool block to finish.")
                    continue
                }
                update { it.copy(toolCalls = it.toolCalls + 1) }
                history += PromptMessage(Role.User, act(p, call))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            add(AgentStep.Problem(e.message ?: e.javaClass.simpleName))
            update { it.copy(status = RunStatus.Failed, streaming = "") }
        }
    }

    /** Runs one tool call (with approval when needed) and returns the text sent back to the model. */
    private suspend fun act(p: Project, call: ToolCall): String {
        val spec = allTools(p).firstOrNull { it.name == call.tool }
            ?: return "Unknown tool \"${call.tool}\". Available: ${allTools(p).joinToString { it.name }}."
        val (preview, summary) = runCatching { describe(p, call) }.getOrElse { e ->
            add(AgentStep.Action(call, spec.risk, null, "${call.tool}: ${e.message}", ActionState.Failed, e.message))
            return AgentProtocol.toolResult(call, "Error: ${e.message}")
        }
        val s = settings.value
        val decision = AgentPolicy.decide(spec.risk, AgentPermission.of(s[Settings.agentPermission]), s[Settings.agentTrustCommands])
        var step = AgentStep.Action(call, spec.risk, preview, summary, if (decision == Decision.Allow) ActionState.AutoApproved else ActionState.Waiting)
        add(step)
        if (decision != Decision.Allow) {
            update { it.copy(status = RunStatus.WaitingForYou) }
            val d = CompletableDeferred<Boolean>().also { pending = it }
            val ok = d.await()
            pending = null
            update { it.copy(status = RunStatus.Thinking) }
            if (!ok) {
                replaceLast(step.copy(state = ActionState.Declined))
                log(p, "- declined: $summary\n")
                return AgentProtocol.toolResult(call, "The user declined this action. Do not retry it; ask or choose another approach.")
            }
            step = step.copy(state = ActionState.Approved)
            replaceLast(step)
        }
        val result = runCatching { execute(p, call) }
        val out = result.getOrElse { "Error: ${it.message}" }
        replaceLast(step.copy(state = if (result.isSuccess) ActionState.Done else ActionState.Failed, output = out))
        log(p, "- ${if (result.isSuccess) "done" else "failed"}: $summary\n")
        return AgentProtocol.toolResult(call, out)
    }

    private fun describe(p: Project, c: ToolCall): Pair<List<DiffLine>?, String> = when (c.tool) {
        "write_file" -> {
            val path = c.arg("path"); p.fs.resolve(path)
            val old = if (p.fs.exists(path)) p.fs.read(path) else ""
            val d = LineDiff.diff(old, c.arg("content"))
            val (a, r) = LineDiff.stats(d)
            d to "${if (p.fs.exists(path)) "Edit" else "Create"} $path (+$a −$r)"
        }
        "edit_file" -> {
            val path = c.arg("path")
            val old = p.fs.read(path)
            val d = LineDiff.diff(old, AgentProtocol.applyEdit(old, c.arg("find"), c.argOr("replace", "")))
            val (a, r) = LineDiff.stats(d)
            d to "Edit $path (+$a −$r)"
        }
        "delete_file" -> { p.fs.resolve(c.arg("path")); null to "Delete ${c.arg("path")}" }
        "run_command" -> null to "Run: ${c.arg("command")}"
        "read_file" -> { p.fs.resolve(c.arg("path")); null to "Read ${c.arg("path")}" }
        "list_files" -> null to "List ${c.argOr("path", "").ifEmpty { "project root" }}"
        "search" -> null to "Search for \"${c.arg("query")}\""
        "git_status" -> null to "Git status"
        "git_diff" -> null to "Git diff${c.args["path"]?.let { " of $it" } ?: ""}"
        else -> null to "${c.tool} ${c.args.entries.joinToString { "${it.key}=${it.value.take(60)}" }}"
    }

    private fun backup(p: Project, path: String) {
        val key = p.fs.relative(p.fs.resolve(path))
        if (_run.value?.backups?.containsKey(key) == true) return
        val old = if (p.fs.exists(path) && p.fs.resolve(path).isFile) runCatching { p.fs.read(path) }.getOrNull() else null
        update { it.copy(backups = it.backups + (key to old)) }
    }

    private suspend fun execute(p: Project, c: ToolCall): String = when (c.tool) {
        "list_files" -> p.fs.list(c.argOr("path", ""), c.argOr("recursive", "false") == "true", 500)
            .joinToString("\n") { if (it.isDirectory) "${it.path}/" else "${it.path} (${it.size} B)" }.ifEmpty { "(empty)" }
        "read_file" -> p.fs.read(c.arg("path")).lines().mapIndexed { i, l -> "${i + 1}| $l" }.joinToString("\n")
        "search" -> p.fs.search(c.arg("query"), c.argOr("path", "")).joinToString("\n") { "${it.path}:${it.line}: ${it.text}" }.ifEmpty { "No matches." }
        "write_file" -> { backup(p, c.arg("path")); p.fs.write(c.arg("path"), c.arg("content")); "Wrote ${c.arg("path")}." }
        "edit_file" -> {
            val path = c.arg("path"); backup(p, path)
            p.fs.write(path, AgentProtocol.applyEdit(p.fs.read(path), c.arg("find"), c.argOr("replace", "")))
            "Edited $path."
        }
        "delete_file" -> { backup(p, c.arg("path")); p.fs.delete(c.arg("path")); "Deleted ${c.arg("path")}." }
        "run_command" -> {
            val r = ShellSession.run(p.dir, c.arg("command"), shellEnv(p), 120)
            buildString {
                append(r.output.ifBlank { "(no output)" })
                append(if (r.timedOut) "\n[stopped after 120 s]" else "\n[exit code ${r.exitCode}]")
            }
        }
        "git_status" -> git.summary(p).let { s -> "Branch ${s.branch}\n" + s.changes.joinToString("\n") { "${it.kind}: ${it.path}" }.ifEmpty { "Clean." } }
        "git_diff" -> git.diff(p, c.args["path"])
        else -> extraTools().firstOrNull { tp -> tp.tools().any { it.name == c.tool } }?.call(c) ?: throw IllegalArgumentException("Unknown tool ${c.tool}")
    }

    private fun log(p: Project, text: String) {
        runCatching { File(p.dir, ".kiln").mkdirs(); File(p.dir, ".kiln/agent-log.md").appendText(text) }
    }
}
