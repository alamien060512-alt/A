package dev.localstudio.core.capability

/**
 * The outcome of probing one hardware feature or API at runtime.
 * Never derived from the device model name.
 */
sealed interface CapabilityState {
    /** Detected, and the installed runtime can actually use it. */
    data class Usable(val detail: String) : CapabilityState

    /** Present on the device, but no installed runtime can drive it. */
    data class DetectedUnsupported(val detail: String) : CapabilityState

    /** Present, but a driver or dependency is missing or broken. */
    data class Unavailable(val reason: String) : CapabilityState

    /** Probe ran and found nothing. */
    data object NotDetected : CapabilityState

    /** Probe itself threw or timed out. */
    data class DetectionFailed(val error: String) : CapabilityState
}

enum class CapabilityKind(val label: String, val isAccelerator: Boolean) {
    Cpu("CPU", false),
    Gpu("GPU", true),
    Vulkan("Vulkan", true),
    OpenCl("OpenCL", true),
    Nnapi("NNAPI", true),
    QualcommQnn("Qualcomm QNN / NPU", true),
    ThermalStatus("Thermal status", false),
}

data class Capability(val kind: CapabilityKind, val state: CapabilityState)

/**
 * The dynamic UI rule from the spec: ordinary settings, selectors and
 * utilisation cards exist only for capabilities that are Usable. Anything
 * else appears only on the diagnostics page.
 */
object CapabilityVisibility {
    fun showInSettings(capability: Capability): Boolean = capability.state is CapabilityState.Usable

    fun settingsKinds(capabilities: List<Capability>): List<CapabilityKind> =
        capabilities.filter(::showInSettings).map { it.kind }

    /** The diagnostics page lists everything, with the reason for each state. */
    fun diagnosticsLine(capability: Capability): String = when (val s = capability.state) {
        is CapabilityState.Usable -> "${capability.kind.label}: usable. ${s.detail}"
        is CapabilityState.DetectedUnsupported -> "${capability.kind.label}: detected, not supported by the installed runtime. ${s.detail}"
        is CapabilityState.Unavailable -> "${capability.kind.label}: unavailable. ${s.reason}"
        CapabilityState.NotDetected -> "${capability.kind.label}: not detected."
        is CapabilityState.DetectionFailed -> "${capability.kind.label}: detection failed. ${s.error}"
    }
}
