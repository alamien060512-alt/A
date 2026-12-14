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
import app.kiln.llama.LlamaEngine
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

    private val _hardware = MutableStateFlow<HardwareReport?>(null)
    val hardware: StateFlow<HardwareReport?> = _hardware.asStateFlow()
    private val _runtimeError = MutableStateFlow<String?>(null)
    val runtimeError: StateFlow<String?> = _runtimeError.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository(this)
        val initial = runBlocking { settingsRepo.snapshot.first() }
        settings = settingsRepo.snapshot.stateIn(scope, SharingStarted.Eagerly, initial)
        db = KilnDb.open(this, persistent = true)
        if (!initial[Settings.keepHistory]) scope.launch { db.chat().deleteAll() }
        engine = LlamaEngine(this)
        models = ModelRepository(this, scope) { settings.value[Settings.storageQuotaGb].toLong() * 1_000_000_000L }
        inference = InferenceController(this, engine, settings, hardware, scope)
        providers = ProviderRepository(db, SecretStore(this), OpenAiCompatibleClient { settings.value[Settings.requestTimeoutSeconds].toInt() })
        chat = ChatService(this, db, settings, inference, models, providers, scope)
        refreshHardware()
    }

    fun refreshHardware() = scope.launch(Dispatchers.IO) {
        val runtime = runCatching { engine.runtimeInfo() }.onFailure { _runtimeError.value = it.message ?: it.toString() }.getOrNull()
        _hardware.value = HardwareProbe(this@KilnApp).probe(runtime)
    }
}
