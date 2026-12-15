package app.kiln.core.settings

import app.kiln.core.capability.CapabilityKind
import app.kiln.core.nav.Destination

/**
 * The settings that exist today. A setting is added here only when the app
 * honours it; there are no controls for features that have not shipped.
 */
object Settings {
    val theme = ChoiceSetting(
        "general.theme", "Theme",
        "Light, dark, or follow the system setting.",
        SettingsSection.General,
        listOf(ChoiceOption("system", "System"), ChoiceOption("dark", "Dark"), ChoiceOption("light", "Light")),
        default = "system",
    )

    val accent = ChoiceSetting(
        "general.accent", "Accent colour",
        "Colour used for selection, focus and primary actions.",
        SettingsSection.General,
        listOf(
            ChoiceOption("ember", "Ember"),
            ChoiceOption("teal", "Teal"),
            ChoiceOption("violet", "Violet"),
            ChoiceOption("slate", "Slate"),
        ),
        default = "ember",
    )

    val density = ChoiceSetting(
        "general.density", "Layout density",
        "Compact fits more on screen; comfortable gives larger touch targets.",
        SettingsSection.General,
        listOf(ChoiceOption("comfortable", "Comfortable"), ChoiceOption("compact", "Compact")),
        default = "comfortable",
    )

    val textScale = IntRangeSetting(
        "general.textScale", "Text size",
        "Scales app text on top of the Android font size setting.",
        SettingsSection.General,
        range = 80..150, step = 10, default = 100, unit = "%",
    )

    val reduceMotion = ToggleSetting(
        "general.reduceMotion", "Reduce motion",
        "Turns off non-essential animations such as panel slides.",
        SettingsSection.General, default = false,
    )

    val startDestination = ChoiceSetting(
        "general.startDestination", "Open on launch",
        "The screen shown when the app starts.",
        SettingsSection.General,
        Destination.entries.map { ChoiceOption(it.route, it.label) },
        default = Destination.Chat.route,
    )

    // --- Models: generation defaults (each one is passed to llama.cpp's sampler) ---

    val contextLength = ChoiceSetting(
        "models.contextLength", "Context length",
        "Tokens the model can see at once. Larger uses more memory (the KV cache grows linearly).",
        SettingsSection.Models,
        listOf("1024", "2048", "4096", "8192", "16384").map { ChoiceOption(it, it) },
        default = "4096",
    )
    val temperature = IntRangeSetting(
        "models.temperature", "Temperature",
        "Randomness, shown x100. 0 always picks the most likely token (greedy).",
        SettingsSection.Models, range = 0..200, step = 5, default = 70,
    )
    val topP = IntRangeSetting(
        "models.topP", "Top-p", "Keeps the smallest set of tokens whose probability adds up to this (x100). 100 disables it.",
        SettingsSection.Models, range = 5..100, step = 5, default = 95,
    )
    val topK = IntRangeSetting(
        "models.topK", "Top-k", "Considers only the k most likely tokens. 0 disables it.",
        SettingsSection.Models, range = 0..200, step = 5, default = 40,
    )
    val minP = IntRangeSetting(
        "models.minP", "Min-p", "Drops tokens less likely than this fraction of the best token (x100). 0 disables it.",
        SettingsSection.Models, range = 0..50, step = 1, default = 5,
    )
    val repeatPenalty = IntRangeSetting(
        "models.repeatPenalty", "Repetition penalty", "Discourages repeating recent tokens (x100). 100 disables it.",
        SettingsSection.Models, range = 100..150, step = 1, default = 110,
    )
    val maxTokens = ChoiceSetting(
        "models.maxTokens", "Maximum reply length", "Upper limit on generated tokens per reply.",
        SettingsSection.Models,
        listOf("256", "512", "1024", "2048", "4096", "8192").map { ChoiceOption(it, it) },
        default = "1024",
    )
    val seed = IntRangeSetting(
        "models.seed", "Seed", "Fixes randomness for reproducible replies. -1 picks a new seed each time.",
        SettingsSection.Models, range = -1..999_999, step = 1, default = -1,
    )
    val stopSequences = TextSetting(
        "models.stopSequences", "Extra stop sequences",
        "Comma-separated text that ends a reply. The model's own end token always applies.",
        SettingsSection.Models, default = "", maxLength = 300,
    )
    val systemPrompt = TextSetting(
        "models.systemPrompt", "Default system prompt",
        "Instructions sent at the start of every new chat. Each chat can override it.",
        SettingsSection.Models, default = "Be friendly, clear and accurate, and answer in the language the user writes in. " +
            "You cannot generate photos. For a logo, icon or simple drawing, write it as SVG in a ```svg code block; Kiln shows it as a picture. " +
            "When the user wants code files, a website, a table or a spreadsheet, write each file or table in full (a Markdown table for spreadsheets), " +
            "with the file name in bold on the line before each code block (for example **index.html**); Kiln can preview and save them, and export answers as PDF, Word, Excel or a .zip.",
        maxLength = 4000, multiline = true,
    )

    val pictureQuality = ChoiceSetting(
        "multimodal.pictureQuality", "Picture quality (on this device)",
        "How the on-device picture maker trades speed for detail. Pictures made by an online maker or your own provider ignore this.",
        SettingsSection.Multimodal,
        app.kiln.core.text.PictureQuality.entries.map { ChoiceOption(it.id, it.label) },
        default = app.kiln.core.text.PictureQuality.Balanced.id,
    )

    val storageQuotaGb = ChoiceSetting(
        "models.storageQuota", "Model storage limit",
        "Downloads and imports are refused if they would push installed models past this size.",
        SettingsSection.Models,
        listOf(ChoiceOption("0", "No limit"), ChoiceOption("8", "8 GB"), ChoiceOption("16", "16 GB"),
            ChoiceOption("32", "32 GB"), ChoiceOption("64", "64 GB")),
        default = "16",
    )

    // --- Hardware: shown only for capabilities detected as usable ---
    /**
     * "auto": the best accelerator llama.cpp registered (NPU, then GPU), else CPU.
     * "cpu": CPU only. Anything else: a ggml device name such as "HTP0" or "GPUOpenCL".
     * The Settings screen lists only devices the runtime actually registered.
     */
    val computeDevice = TextSetting(
        "hardware.device", "Compute device",
        "Where the model runs. Only devices that llama.cpp could actually start are listed.",
        SettingsSection.Hardware, default = "auto", requires = CapabilityKind.Cpu, maxLength = 64,
    )
    val gpuLayers = IntRangeSetting(
        "hardware.gpu_layers", "Layers on the accelerator",
        "How many of the model's layers run on the GPU/NPU; the rest run on the CPU. 999 means all.",
        SettingsSection.Hardware, range = 0..999, default = 999, requires = CapabilityKind.Gpu,
    )

    val profile = ChoiceSetting(
        "hardware.profile", "Resource profile",
        "Battery saver uses fewer threads and a smaller batch; Performance uses all fast cores. Custom uses the values below.",
        SettingsSection.Hardware,
        listOf(ChoiceOption("battery", "Battery saver"), ChoiceOption("balanced", "Balanced"),
            ChoiceOption("performance", "Performance"), ChoiceOption("custom", "Custom")),
        default = "balanced", requires = CapabilityKind.Cpu,
    )
    val threads = IntRangeSetting(
        "hardware.threads", "CPU threads (Custom)",
        "Threads used for inference. More than the number of fast cores usually slows it down.",
        SettingsSection.Hardware, range = 1..16, default = 4, requires = CapabilityKind.Cpu,
    )
    val batchSize = ChoiceSetting(
        "hardware.batchSize", "Prompt batch size (Custom)",
        "Tokens processed together while reading the prompt. Larger is faster but uses more memory.",
        SettingsSection.Hardware, listOf("64", "128", "256", "512").map { ChoiceOption(it, it) },
        default = "256", requires = CapabilityKind.Cpu,
    )
    val useMmap = ToggleSetting(
        "hardware.mmap", "Memory-map model files",
        "Lets Android page model weights in from storage instead of copying them all into RAM. Recommended on 8 GB devices.",
        SettingsSection.Hardware, default = true, requires = CapabilityKind.Cpu,
    )
    val flashAttention = ChoiceSetting(
        "hardware.flashAttention", "Flash attention",
        "A faster, leaner attention kernel. Auto lets llama.cpp decide per model.",
        SettingsSection.Hardware,
        listOf(ChoiceOption("-1", "Auto"), ChoiceOption("1", "On"), ChoiceOption("0", "Off")),
        default = "-1", requires = CapabilityKind.Cpu,
    )
    val idleUnloadMinutes = ChoiceSetting(
        "hardware.idleUnload", "Unload model when idle",
        "Frees the model's memory after this long without use. It reloads on the next message.",
        SettingsSection.Hardware,
        listOf(ChoiceOption("0", "Never"), ChoiceOption("5", "5 min"), ChoiceOption("15", "15 min"), ChoiceOption("60", "1 hour")),
        default = "15", requires = CapabilityKind.Cpu,
    )
    val pauseWhenHot = ToggleSetting(
        "hardware.pauseWhenHot", "Pause generation when the device is hot",
        "Stops generation when Android reports severe thermal status or worse.",
        SettingsSection.Hardware, default = true, requires = CapabilityKind.ThermalStatus,
    )

    // --- Network ---

    val processingMode = ChoiceSetting(
        "network.processingMode", "Where requests may be processed",
        "Local only never contacts another machine. LAN and cloud providers are used only when allowed here AND chosen for a chat.",
        SettingsSection.Network,
        listOf(ChoiceOption("local", "Local only"), ChoiceOption("lan", "Local + LAN"), ChoiceOption("hybrid", "Local + LAN + cloud")),
        default = "local",
    )
    val requestTimeoutSeconds = ChoiceSetting(
        "network.timeout", "Request timeout",
        "How long to wait for a LAN or cloud provider before giving up.",
        SettingsSection.Network, listOf("30", "60", "120", "300").map { ChoiceOption(it, "$it s") }, default = "120",
    )

    // --- Privacy ---

    // --- Agent ---
    val agentPermission = ChoiceSetting(
        "agent.permission", "Permission mode",
        "What the coding agent may do without asking. Commands and network calls always ask unless trusted below.",
        SettingsSection.Agent,
        listOf(ChoiceOption("ask", "Ask for everything"), ChoiceOption("read", "Read freely"), ChoiceOption("edit", "Read and edit freely")),
        default = "read",
    )
    val agentTrustCommands = ToggleSetting(
        "agent.trust_commands", "Run commands without asking",
        "Only applies in \"Read and edit freely\" mode. Commands run inside the project folder with the app's own permissions.",
        SettingsSection.Agent, default = false,
    )
    val agentMaxSteps = IntRangeSetting(
        "agent.max_steps", "Step limit", "Most tool calls in one task before the agent stops and asks you to continue.",
        SettingsSection.Agent, range = 3..100, default = 25,
    )
    val agentModel = TextSetting(
        "agent.model", "Agent model", "Model the agent uses: \"local:<file>\" or \"provider:<id>\". Empty uses the first installed model.",
        SettingsSection.Agent, default = "", maxLength = 300,
    )
    val gitName = TextSetting("git.name", "Git author name", "Name recorded in commits you make in Kiln.", SettingsSection.Agent, default = "Kiln user", maxLength = 100)
    val gitEmail = TextSetting("git.email", "Git author email", "Email recorded in commits you make in Kiln.", SettingsSection.Agent, default = "kiln@localhost", maxLength = 200)

    val keepHistory = ToggleSetting(
        "privacy.keepHistory", "Save chat history",
        "When off, all chats are deleted each time Kiln starts. Providers and settings are kept.",
        SettingsSection.PrivacySecurity, default = true,
    )

    val all: List<SettingDefinition<*>> = listOf(
        theme, accent, density, textScale, reduceMotion, startDestination, pictureQuality,
        contextLength, storageQuotaGb, temperature, topP, topK, minP, repeatPenalty, maxTokens, seed, stopSequences, systemPrompt,
        computeDevice, gpuLayers, profile, threads, batchSize, useMmap, flashAttention, idleUnloadMinutes, pauseWhenHot,
        processingMode, requestTimeoutSeconds, keepHistory,
        agentPermission, agentTrustCommands, agentMaxSteps, agentModel, gitName, gitEmail,
    )

    init {
        val dupes = all.groupBy { it.key }.filterValues { it.size > 1 }.keys
        require(dupes.isEmpty()) { "Duplicate setting keys: $dupes" }
    }

    /** Settings for [section] that should be visible given the usable capabilities. */
    fun visible(section: SettingsSection, usable: Set<CapabilityKind>): List<SettingDefinition<*>> =
        all.filter { it.section == section && (it.requires == null || it.requires in usable ||
            // Layer offload applies to any accelerator llama.cpp can use, GPU or NPU.
            (it === gpuLayers && (CapabilityKind.OpenCl in usable || CapabilityKind.QualcommQnn in usable || CapabilityKind.Vulkan in usable))) }
}

/** An immutable snapshot of stored settings, read with typed accessors. */
class SettingsSnapshot(private val raw: Map<String, String>) {
    operator fun <T : Any> get(def: SettingDefinition<T>): T = def.decodeValid(raw[def.key]) ?: def.default
    fun <T : Any> isDefault(def: SettingDefinition<T>): Boolean = get(def) == def.default

    companion object {
        val Defaults = SettingsSnapshot(emptyMap())
    }
}
