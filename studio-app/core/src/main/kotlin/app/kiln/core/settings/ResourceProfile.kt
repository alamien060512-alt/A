package app.kiln.core.settings

/** Turns the resource profile into concrete llama.cpp thread and batch values. */
object ResourceProfile {
    data class Resolved(val threads: Int, val batch: Int)

    /**
     * [fastCores] = cores in the highest-frequency clusters (performance + prime),
     * measured from cpufreq; falls back to all cores when unknown.
     */
    fun resolve(profile: String, totalCores: Int, fastCores: Int, customThreads: Int, customBatch: Int): Resolved {
        val total = totalCores.coerceAtLeast(1)
        val fast = fastCores.coerceIn(1, total)
        return when (profile) {
            "battery" -> Resolved((fast / 2).coerceAtLeast(1), 64)
            "performance" -> Resolved(fast, 512)
            "custom" -> Resolved(customThreads.coerceIn(1, total), customBatch)
            else -> Resolved(fast.coerceAtMost(4).coerceAtLeast(1), 256)
        }
    }
}
