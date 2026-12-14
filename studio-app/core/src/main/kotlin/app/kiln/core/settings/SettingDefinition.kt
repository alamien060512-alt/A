package app.kiln.core.settings

import app.kiln.core.capability.CapabilityKind

enum class SettingsSection(val label: String, val description: String) {
    General("General", "Appearance, layout and start-up behaviour."),
    Models("Models", "Model storage paths and default generation parameters."),
    Hardware("Hardware", "Backends and resource controls for hardware this device can actually use."),
    Agent("Agent", "Permission mode, iteration and retry limits for the coding agent."),
    Network("Network", "Local, LAN and cloud providers, timeouts and retries."),
    Usage("Usage", "Quotas, budgets and rate limits."),
    PrivacySecurity("Privacy & Security", "Credentials, workspace access, retention and logs."),
    Developer("Developer", "Diagnostics and experimental features."),
    Multimodal("Multimodal", "Image, audio, video and document processing."),
}

sealed interface ValidationResult {
    data object Valid : ValidationResult
    data class Invalid(val message: String) : ValidationResult
}

/**
 * One user-facing setting. Every setting carries a description, a default,
 * validation, and a string encoding for storage. A stored value that fails to
 * decode or validate is treated as absent, so the default applies; corrupt
 * storage never crashes the app.
 *
 * [requires] ties a setting to a hardware capability: it is shown only when
 * that capability is usable (see CapabilityVisibility).
 */
sealed class SettingDefinition<T : Any>(
    val key: String,
    val title: String,
    val description: String,
    val section: SettingsSection,
    val default: T,
    val requires: CapabilityKind? = null,
) {
    abstract fun validate(value: T): ValidationResult
    abstract fun encode(value: T): String
    abstract fun decodeOrNull(raw: String): T?

    fun decodeValid(raw: String?): T? =
        raw?.let(::decodeOrNull)?.takeIf { validate(it) == ValidationResult.Valid }
}

class ToggleSetting(
    key: String, title: String, description: String, section: SettingsSection,
    default: Boolean, requires: CapabilityKind? = null,
) : SettingDefinition<Boolean>(key, title, description, section, default, requires) {
    override fun validate(value: Boolean) = ValidationResult.Valid
    override fun encode(value: Boolean) = value.toString()
    override fun decodeOrNull(raw: String) = raw.toBooleanStrictOrNull()
}

data class ChoiceOption(val id: String, val label: String)

class ChoiceSetting(
    key: String, title: String, description: String, section: SettingsSection,
    val options: List<ChoiceOption>, default: String, requires: CapabilityKind? = null,
) : SettingDefinition<String>(key, title, description, section, default, requires) {
    init {
        require(options.isNotEmpty()) { "$key has no options" }
        require(options.map { it.id }.toSet().size == options.size) { "$key has duplicate option ids" }
        require(options.any { it.id == default }) { "$key default '$default' is not an option" }
    }

    override fun validate(value: String) =
        if (options.any { it.id == value }) ValidationResult.Valid
        else ValidationResult.Invalid("'$value' is not a valid choice for $title.")

    override fun encode(value: String) = value
    override fun decodeOrNull(raw: String) = raw
    fun labelOf(id: String) = options.firstOrNull { it.id == id }?.label ?: id
}

class IntRangeSetting(
    key: String, title: String, description: String, section: SettingsSection,
    val range: IntRange, val step: Int = 1, default: Int, val unit: String = "",
    requires: CapabilityKind? = null,
) : SettingDefinition<Int>(key, title, description, section, default, requires) {
    init {
        require(step > 0) { "$key step must be positive" }
        require(default in range) { "$key default $default outside $range" }
    }

    override fun validate(value: Int) = when {
        value !in range -> ValidationResult.Invalid("$title must be between ${range.first} and ${range.last}$unit.")
        (value - range.first) % step != 0 -> ValidationResult.Invalid("$title must move in steps of $step.")
        else -> ValidationResult.Valid
    }

    override fun encode(value: Int) = value.toString()
    override fun decodeOrNull(raw: String) = raw.toIntOrNull()
}

class TextSetting(
    key: String, title: String, description: String, section: SettingsSection,
    default: String, val maxLength: Int = 2000, val multiline: Boolean = false,
    requires: CapabilityKind? = null,
) : SettingDefinition<String>(key, title, description, section, default, requires) {
    override fun validate(value: String) =
        if (value.length <= maxLength) ValidationResult.Valid
        else ValidationResult.Invalid("$title must be at most $maxLength characters.")
    override fun encode(value: String) = value
    override fun decodeOrNull(raw: String) = raw
}
