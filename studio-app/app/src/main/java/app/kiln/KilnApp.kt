package app.kiln

import android.app.Application
import app.kiln.chat.ChatService
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.data.KilnDb
import app.kiln.data.SecretStore
import app.kiln.data.SettingsRepository
import app.kiln.hardware.HardwareProbe
import app.kiln.hardware.HardwareReport
import app.kiln.inference.InferenceController
import app.kiln.llama.EngineState
import app.kiln.llama.LlamaEngine
import app.kiln.models.TransferState
import app.kiln.work.WorkService
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import app.kiln.models.ModelRepository
import app.kiln.providers.OpenAiCompatibleClient
import app.kiln.providers.ProviderRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** Manual dependency container; one instance per process. */
class KilnApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var settingsRepo: SettingsRepository; private set
    lateinit var settings: StateFlow<SettingsSnapshot>; private set
    lateinit var db: KilnDb; private set
    lateinit var engine: LlamaEngine; private set
    lateinit var models: ModelRepository; private set
    lateinit var inference: InferenceController; private set
    lateinit var providers: ProviderRepository; private set
    lateinit var chat: ChatService; private set
    lateinit var secrets: SecretStore; private set
    lateinit var projects: app.kiln.workspace.ProjectRepository; private set
    lateinit var git: app.kiln.git.GitService; private set
    lateinit var gateway: app.kiln.inference.ModelGateway; private set
    lateinit var agent: app.kiln.agent.AgentService; private set
    lateinit var media: app.kiln.media.MediaService; private set
    lateinit var imageGen: app.kiln.media.ImageGenService; private set
    lateinit var mcp: app.kiln.mcp.McpService; private set
    lateinit var builds: app.kiln.build.BuildService; private set
    lateinit var automation: app.kiln.automation.AutomationService; private set
    val recorder by lazy { app.kiln.media.Recorder(scope) }
    val speech by lazy { app.kiln.media.Speech(this) }
    /** Extra agent tools (MCP servers); filled in by the MCP feature. */
    val toolProviders = java.util.concurrent.CopyOnWriteArrayList<app.kiln.agent.ToolProvider>()
    private val shells = HashMap<String, app.kiln.terminal.ShellSession>()

    /** Environment for project shells: a private HOME and TMP inside Kiln's storage. */
    fun shellEnv(p: app.kiln.workspace.Project): Map<String, String> {
        val home = java.io.File(filesDir, "home").apply { mkdirs() }
        val tmp = java.io.File(cacheDir, "tmp").apply { mkdirs() }
        return mapOf("HOME" to home.path, "TMPDIR" to tmp.path, "PROJECT" to p.dir.path, "TERM" to "dumb")
    }

    fun shell(p: app.kiln.workspace.Project): app.kiln.terminal.ShellSession =
        synchronized(shells) { shells.getOrPut(p.name) { app.kiln.terminal.ShellSession(p.dir, scope, shellEnv(p)) } }

    private val _hardware = MutableStateFlow<HardwareReport?>(null)
    val hardware: StateFlow<HardwareReport?> = _hardware.asStateFlow()
    private val _runtimeError = MutableStateFlow<String?>(null)
    val runtimeError: StateFlow<String?> = _runtimeError.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        // The picture engine's own process (":sd") only runs that service: no database, settings or services here.
        app.kiln.diag.CrashReport.install(this)
        if (getProcessName().endsWith(":sd")) return
        settingsRepo = SettingsRepository(this)
        val initial = runBlocking { settingsRepo.snapshot.first() }
        settings = settingsRepo.snapshot.stateIn(scope, SharingStarted.Eagerly, initial)
        db = KilnDb.open(this, persistent = true)
        if (!initial[Settings.keepHistory]) scope.launch { db.chat().deleteAll() }
        engine = LlamaEngine(this)
        models = ModelRepository(this, scope) { settings.value[Settings.storageQuotaGb].toLong() * 1_000_000_000L }
        inference = InferenceController(this, engine, settings, hardware, scope)
        secrets = SecretStore(this)
        providers = ProviderRepository(db, secrets, OpenAiCompatibleClient { settings.value[Settings.requestTimeoutSeconds].toInt() })
        chat = ChatService(this, db, settings, inference, models, providers, scope)
        projects = app.kiln.workspace.ProjectRepository(this)
        git = app.kiln.git.GitService(secrets)
        gateway = app.kiln.inference.ModelGateway(this, settings, inference, models, providers)
        agent = app.kiln.agent.AgentService(gateway, git, settings, scope, ::shellEnv) { toolProviders.toList() }
        media = app.kiln.media.MediaService(this, gateway, providers)
        imageGen = app.kiln.media.ImageGenService(this, scope, models, inference, settings, media.outputDir)
        media.deviceGenerator = { prompt -> imageGen.generate(prompt) }
        chat.deviceImageGenerator = { request, onProgress -> imageGen.generate(request, onProgress) }
        chat.deviceImageAvailable = { imageGen.available }
        chat.imageStop = { imageGen.stop() }
        chat.imageGenerator = { ref, prompt, size -> media.generateImage(ref, prompt, size) }
        chat.imageProviderRef = { media.imageProviderRef }
        mcp = app.kiln.mcp.McpService(this, secrets, settings) { settings.value[Settings.requestTimeoutSeconds].toInt() }
        toolProviders.add(mcp)
        builds = app.kiln.build.BuildService(scope, ::shellEnv)
        automation = app.kiln.automation.AutomationService(this)
        scope.launch { media.refresh() }
        refreshHardware()
        WorkService.follow(this, scope, currentWork)
    }

    /** What long-running work is in progress, as notification text; null when idle. */
    val currentWork: StateFlow<String?> by lazy {
        combine(combine(chat.live, engine.state, models.transfers, agent.run, media.busy) { a, b, c, d, e -> listOf(a, b, c, d, e) },
            builds.current, imageGen.busy) { l, build, picture ->
            val live = l[0] as app.kiln.chat.LiveReply?
            val engine = l[1] as EngineState
            @Suppress("UNCHECKED_CAST") val transfers = l[2] as Map<String, TransferState>
            val agentRun = l[3] as app.kiln.agent.AgentRun?
            val mediaBusy = l[4] as String?
            when {
                build?.running == true -> "Building: ${build.task.name}"
                picture != null -> picture
                live != null -> if (live.phase.startsWith("Loading")) live.phase else "Writing a reply…"
                mediaBusy != null -> mediaBusy
                agentRun?.status == app.kiln.agent.RunStatus.Thinking -> "Coding agent is working…"
                engine is EngineState.Loading -> "Loading model…"
                transfers.values.any { it is TransferState.Verifying } -> "Verifying a download…"
                transfers.values.any { it is TransferState.Importing } -> "Importing a model…"
                else -> null
            }
        }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)
    }

    fun stopAllWork() {
        chat.stop()
        agent.stop()
        engine.stop()
        if (::imageGen.isInitialized) imageGen.stop()
        if (::media.isInitialized) mediaJobs.forEach { it.cancel() }
        if (::builds.isInitialized) builds.stop()
    }

    /** Media tasks started from the UI, so the notification's Stop can cancel them. */
    val mediaJobs = java.util.concurrent.CopyOnWriteArraySet<kotlinx.coroutines.Job>()

    fun refreshHardware() = scope.launch(Dispatchers.IO) {
        val runtime = runCatching { engine.runtimeInfo() }.onFailure { _runtimeError.value = it.message ?: it.toString() }.getOrNull()
        _hardware.value = HardwareProbe(this@KilnApp).probe(runtime)
    }
}
