package app.kiln.hardware

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import app.kiln.core.capability.Capability
import app.kiln.core.capability.CapabilityKind
import app.kiln.core.capability.CapabilityState
import app.kiln.llama.RuntimeInfo
import java.io.File

data class CpuCluster(val maxFreqKHz: Long, val cores: List<Int>)

data class HardwareReport(
    val capabilities: List<Capability>,
    val abi: String,
    val cores: Int,
    val clusters: List<CpuCluster>,
    val cpuFeatures: Set<String>,
    val socModel: String?,
    val socManufacturer: String?,
    val glRenderer: String?,
    val glVendor: String?,
    val vulkanVersion: String?,
    val ramTotal: Long,
    val storageFree: Long,
    val sdk: Int,
    val runtime: RuntimeInfo?,
) {
    val usable: Set<CapabilityKind> get() = capabilities.filter { it.state is CapabilityState.Usable }.map { it.kind }.toSet()
    fun state(kind: CapabilityKind) = capabilities.first { it.kind == kind }.state

    /** Cores in the fastest clusters: the "prime" and "performance" cores. */
    val fastCores: Int get() {
        if (clusters.isEmpty()) return cores
        val slowest = clusters.minOf { it.maxFreqKHz }
        val fast = clusters.filter { it.maxFreqKHz > slowest }.sumOf { it.cores.size }
        return if (fast == 0) cores else fast
    }
}

/**
 * Probes what this device actually offers, using Android APIs and files the
 * app is allowed to read. Never infers anything from the device or SoC name.
 * Each probe is isolated: one failing marks only that capability as
 * DetectionFailed.
 */
class HardwareProbe(private val context: Context) {

    fun probe(runtime: RuntimeInfo?): HardwareReport {
        val cores = Runtime.getRuntime().availableProcessors()
        val features = safe { readCpuFeatures() } ?: emptySet()
        val clusters = safe { readClusters() } ?: emptyList()
        val gl = safe { readGl() }
        val vk = safe { vulkanVersion() }
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        val runtimeGpu = runtime?.devices?.firstOrNull { (it.type == "gpu" || it.type == "igpu") && !it.name.startsWith("HTP") }

        val caps = listOf(
            Capability(CapabilityKind.Cpu, cpuState(runtime, features)),
            Capability(CapabilityKind.Gpu, probeState {
                when {
                    gl?.first == null -> CapabilityState.NotDetected
                    runtimeGpu != null -> CapabilityState.Usable("${gl.first} via ${runtimeGpu.name}")
                    else -> CapabilityState.DetectedUnsupported("${gl.first}. No llama.cpp GPU backend could start on it (OpenCL is not exposed to apps on this device, or this build is CPU-only).")
                }
            }),
            Capability(CapabilityKind.Vulkan, probeState {
                when {
                    vk == null -> CapabilityState.NotDetected
                    runtime?.devices?.any { it.name.startsWith("Vulkan", ignoreCase = true) } == true -> CapabilityState.Usable("Vulkan $vk")
                    else -> CapabilityState.DetectedUnsupported("Vulkan $vk is reported by the device. Kiln's llama.cpp build does not include the Vulkan backend yet.")
                }
            }),
            Capability(CapabilityKind.OpenCl, probeState { openClState(runtime) }),
            Capability(CapabilityKind.Nnapi, probeState {
                if (Build.VERSION.SDK_INT >= 35) CapabilityState.DetectedUnsupported("NNAPI is deprecated from Android 15, and no bundled runtime uses it.")
                else CapabilityState.DetectedUnsupported("NNAPI is present (Android ${Build.VERSION.RELEASE}), but no bundled runtime uses it for LLMs.")
            }),
            Capability(CapabilityKind.QualcommQnn, probeState { qnnState(runtime) }),
            Capability(CapabilityKind.ThermalStatus, probeState { thermalState() }),
        )

        return HardwareReport(
            capabilities = caps,
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            cores = cores,
            clusters = clusters,
            cpuFeatures = features,
            socModel = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else null,
            socManufacturer = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER else null,
            glRenderer = gl?.first,
            glVendor = gl?.second,
            vulkanVersion = vk,
            ramTotal = mem.totalMem,
            storageFree = StatFs(context.filesDir.absolutePath).availableBytes,
            sdk = Build.VERSION.SDK_INT,
            runtime = runtime,
        )
    }

    private fun cpuState(runtime: RuntimeInfo?, features: Set<String>): CapabilityState = when {
        Build.SUPPORTED_ABIS.firstOrNull() != "arm64-v8a" ->
            CapabilityState.Unavailable("Kiln ships native code for arm64-v8a only; this device reports ${Build.SUPPORTED_ABIS.joinToString()}.")
        runtime == null -> CapabilityState.Unavailable("The llama.cpp runtime failed to initialise.")
        else -> {
            val active = runtime.cpuFeatures.joinToString(", ").ifEmpty { "baseline" }
            val kernel = listOf("asimddp" to "dotprod", "i8mm" to "i8mm", "sve" to "SVE", "sve2" to "SVE2", "bf16" to "BF16")
                .filter { it.first in features }.joinToString(", ") { it.second }
            CapabilityState.Usable("Kernel reports: ${kernel.ifEmpty { "no dotprod/i8mm" }}. llama.cpp CPU backend active with: $active.")
        }
    }

    private fun openClState(runtime: RuntimeInfo?): CapabilityState {
        val listed = publicLibraries().any { it.equals("libOpenCL.so", true) }
        val loads = runCatching { System.loadLibrary("OpenCL"); true }.getOrDefault(false)
        val dev = runtime?.devices?.firstOrNull { it.name.contains("OpenCL", true) }
        return when {
            dev != null -> CapabilityState.Usable("llama.cpp OpenCL backend running on ${dev.description.ifBlank { dev.name }}.")
            loads -> CapabilityState.DetectedUnsupported("libOpenCL.so loads, but llama.cpp's OpenCL backend did not accept this GPU (it supports Adreno 7xx/8xx with a recent driver).")
            listed -> CapabilityState.Unavailable("libOpenCL.so is listed as public but failed to load.")
            File("/vendor/lib64/libOpenCL.so").exists() || File("/system/vendor/lib64/libOpenCL.so").exists() ->
                CapabilityState.Unavailable("libOpenCL.so exists but the vendor does not expose it to third-party apps.")
            else -> CapabilityState.NotDetected
        }
    }

    private fun qnnState(runtime: RuntimeInfo?): CapabilityState {
        val qualcomm = Build.VERSION.SDK_INT >= 31 && Build.SOC_MANUFACTURER.equals("QTI", true)
        val dsp = runCatching { System.loadLibrary("cdsprpc"); true }.getOrDefault(false)
        val htp = runtime?.devices?.filter { it.name.startsWith("HTP") }.orEmpty()
        return when {
            htp.isNotEmpty() -> CapabilityState.Usable("Hexagon NPU via llama.cpp's Hexagon backend: ${htp.joinToString { it.description.ifBlank { it.name } }}.")
            dsp -> CapabilityState.DetectedUnsupported("The Hexagon interface (libcdsprpc) is reachable, but llama.cpp's Hexagon backend could not open an NPU session (unsigned NPU code may be blocked by this firmware, or the NPU is older than v73).")
            qualcomm -> CapabilityState.Unavailable("Qualcomm SoC reported, but the NPU interface library is not exposed to apps.")
            else -> CapabilityState.NotDetected
        }
    }

    private fun thermalState(): CapabilityState {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val status = pm.currentThermalStatus
        val headroom = if (Build.VERSION.SDK_INT >= 30) pm.getThermalHeadroom(10) else Float.NaN
        return if (!headroom.isNaN()) CapabilityState.Usable("Thermal status ${thermalLabel(status)}; headroom ${"%.2f".format(headroom)} (1.0 = throttling).")
        else CapabilityState.Usable("Thermal status ${thermalLabel(status)}; headroom not reported by this device.")
    }

    private fun publicLibraries(): List<String> = listOf("/vendor/etc/public.libraries.txt", "/system/etc/public.libraries.txt")
        .flatMap { p -> runCatching { File(p).readLines() }.getOrDefault(emptyList()) }
        .map { it.trim().substringBefore(' ') }.filter { it.isNotEmpty() && !it.startsWith("#") }

    private fun readCpuFeatures(): Set<String> = File("/proc/cpuinfo").readLines()
        .firstOrNull { it.startsWith("Features") }?.substringAfter(':')?.trim()?.split(Regex("\\s+"))?.toSet() ?: emptySet()

    private fun readClusters(): List<CpuCluster> {
        val n = Runtime.getRuntime().availableProcessors()
        return (0 until n).mapNotNull { i ->
            runCatching { i to File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
        }.groupBy({ it.second }, { it.first }).map { (f, c) -> CpuCluster(f, c) }.sortedBy { it.maxFreqKHz }
    }

    private fun vulkanVersion(): String? {
        val pm = context.packageManager
        val f = pm.systemAvailableFeatures.firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION } ?: return null
        val v = f.version
        return "${v ushr 22}.${(v ushr 12) and 0x3FF}.${v and 0xFFF}"
    }

    /** Renderer/vendor via a throwaway 1x1 offscreen GLES context. */
    private fun readGl(): Pair<String?, String?> {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) return null to null
        try {
            val attrs = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
            val configs = arrayOfNulls<EGLConfig>(1)
            val num = IntArray(1)
            if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, num, 0) || num[0] == 0) return null to null
            val ctx = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            val surf = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            try {
                EGL14.eglMakeCurrent(display, surf, surf, ctx)
                return GLES20.glGetString(GLES20.GL_RENDERER) to GLES20.glGetString(GLES20.GL_VENDOR)
            } finally {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, surf)
                EGL14.eglDestroyContext(display, ctx)
            }
        } finally {
            EGL14.eglTerminate(display)
        }
    }

    private fun <T> safe(block: () -> T): T? = runCatching(block).getOrNull()
    private fun probeState(block: () -> CapabilityState): CapabilityState =
        runCatching(block).getOrElse { CapabilityState.DetectionFailed(it.message ?: it.javaClass.simpleName) }

    companion object {
        fun thermalLabel(status: Int) = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "none"
            PowerManager.THERMAL_STATUS_LIGHT -> "light"
            PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "severe"
            PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
            else -> "unknown"
        }
    }
}
