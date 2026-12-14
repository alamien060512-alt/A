package app.kiln.core.model

import app.kiln.core.LlamaRuntime

sealed interface CompatIssue {
    val message: String
    val blocking: Boolean

    data class UnsupportedArchitecture(val arch: String?) : CompatIssue {
        override val message = if (arch == null) "The file does not declare a model architecture."
            else "Architecture '$arch' is not supported by the bundled llama.cpp (${LlamaRuntime.VERSION})."
        override val blocking = true
    }
    data object VisionProjectorOnly : CompatIssue {
        override val message = "This is a vision projector (mmproj), not a language model. It is used alongside a model for image input."
        override val blocking = true
    }
    data class NotEnoughMemory(val needBytes: Long, val availBytes: Long) : CompatIssue {
        override val message = "Estimated ${gib(needBytes)} needed, ${gib(availBytes)} available now. Try a smaller context or a smaller model."
        override val blocking = true
    }
    data class TightMemory(val needBytes: Long, val availBytes: Long) : CompatIssue {
        override val message = "Estimated ${gib(needBytes)} of ${gib(availBytes)} available. Android may close other apps, or this one."
        override val blocking = false
    }
    data object NoChatTemplate : CompatIssue {
        override val message = "No chat template in the file; Kiln will use a generic ChatML prompt, which may produce worse answers."
        override val blocking = false
    }
}

/** An estimate, and labelled as one wherever it is shown. */
data class MemoryEstimate(val weightsBytes: Long, val kvCacheBytes: Long, val overheadBytes: Long) {
    val totalBytes get() = weightsBytes + kvCacheBytes + overheadBytes
}

object ModelCompatibility {
    private const val OVERHEAD = 350L * 1024 * 1024

    /**
     * Weights are roughly the file size (memory-mapped). KV cache in F16:
     * 2 (K and V) x layers x context x kv-width x 2 bytes, where
     * kv-width = embedding x kvHeads / heads. Unknown fields make the KV part 0
     * and the result is still labelled an estimate.
     */
    fun estimate(info: GgufInfo, fileBytes: Long, nCtx: Int): MemoryEstimate {
        val layers = info.blockCount ?: 0
        val embd = info.embeddingLength ?: 0
        val heads = info.headCount ?: 0
        val kvHeads = info.headCountKv ?: heads
        val kvWidth = if (heads > 0) embd * kvHeads / heads else embd
        val kv = 2L * layers * nCtx * kvWidth * 2
        return MemoryEstimate(fileBytes, kv, OVERHEAD)
    }

    fun check(info: GgufInfo, fileBytes: Long, nCtx: Int, availableRamBytes: Long?): List<CompatIssue> {
        val issues = mutableListOf<CompatIssue>()
        when {
            info.architecture == "clip" || (info.hasVisionProjector && info.architecture !in LlamaRuntime.ARCHITECTURES) ->
                issues += CompatIssue.VisionProjectorOnly
            info.architecture == null || info.architecture !in LlamaRuntime.ARCHITECTURES ->
                issues += CompatIssue.UnsupportedArchitecture(info.architecture)
        }
        if (availableRamBytes != null) {
            val need = estimate(info, fileBytes, nCtx).totalBytes
            if (need > availableRamBytes) issues += CompatIssue.NotEnoughMemory(need, availableRamBytes)
            else if (need > availableRamBytes * 0.8) issues += CompatIssue.TightMemory(need, availableRamBytes)
        }
        if (!info.hasChatTemplate) issues += CompatIssue.NoChatTemplate
        return issues
    }
}

internal fun gib(b: Long) = String.format(java.util.Locale.US, "%.1f GiB", b / 1_073_741_824.0)
