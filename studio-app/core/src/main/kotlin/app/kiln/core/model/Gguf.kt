package app.kiln.core.model

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.InputStream

/** Metadata read from a GGUF file header, without loading any weights. */
data class GgufInfo(
    val version: Int,
    val tensorCount: Long,
    val architecture: String?,
    val name: String?,
    val sizeLabel: String?,
    val fileType: Int?,
    val contextLength: Long?,
    val blockCount: Long?,
    val embeddingLength: Long?,
    val headCount: Long?,
    val headCountKv: Long?,
    val hasChatTemplate: Boolean,
    val license: String?,
    val hasVisionProjector: Boolean,
) {
    val quantization: String get() = fileType?.let(GgufFileTypes::name) ?: "unknown"
}

class GgufFormatException(message: String) : Exception(message)

/**
 * Minimal streaming GGUF header reader (spec: github.com/ggml-org/ggml/blob/master/docs/gguf.md).
 * Reads key/value metadata only and skips large arrays (the vocabulary) without
 * holding them in memory. Hard limits stop hostile files from exhausting memory.
 */
object GgufReader {
    private const val MAX_STRING = 16 * 1024 * 1024L
    private const val MAX_KV = 100_000L

    fun read(stream: InputStream): GgufInfo {
        val r = LeReader(BufferedInputStream(stream, 64 * 1024))
        val magic = r.bytes(4)
        if (String(magic, Charsets.US_ASCII) != "GGUF") throw GgufFormatException("Not a GGUF file (bad magic).")
        val version = r.u32().toInt()
        if (version !in 2..3) throw GgufFormatException("Unsupported GGUF version $version.")
        val tensors = r.u64()
        val kvCount = r.u64()
        if (kvCount !in 0..MAX_KV) throw GgufFormatException("Implausible metadata count $kvCount.")

        val values = HashMap<String, Any>()
        var hasTemplate = false
        repeat(kvCount.toInt()) {
            val key = r.string()
            val type = r.u32().toInt()
            if (key == "tokenizer.chat_template") {
                hasTemplate = true
                r.skipValue(type)
            } else if (type == T_ARRAY) {
                r.skipValue(type)
            } else {
                values[key] = r.value(type)
            }
        }
        val arch = values["general.architecture"] as? String
        fun num(k: String) = (values[k] as? Number)?.toLong()
        return GgufInfo(
            version = version,
            tensorCount = tensors,
            architecture = arch,
            name = values["general.name"] as? String,
            sizeLabel = values["general.size_label"] as? String,
            fileType = (values["general.file_type"] as? Number)?.toInt(),
            contextLength = arch?.let { num("$it.context_length") },
            blockCount = arch?.let { num("$it.block_count") },
            embeddingLength = arch?.let { num("$it.embedding_length") },
            headCount = arch?.let { num("$it.attention.head_count") },
            headCountKv = arch?.let { num("$it.attention.head_count_kv") },
            hasChatTemplate = hasTemplate,
            license = values["general.license"] as? String,
            hasVisionProjector = arch == "clip" || values.keys.any { it.startsWith("clip.") },
        )
    }

    internal const val T_U8 = 0; internal const val T_I8 = 1; internal const val T_U16 = 2; internal const val T_I16 = 3
    internal const val T_U32 = 4; internal const val T_I32 = 5; internal const val T_F32 = 6; internal const val T_BOOL = 7
    internal const val T_STRING = 8; internal const val T_ARRAY = 9; internal const val T_U64 = 10; internal const val T_I64 = 11
    internal const val T_F64 = 12

    private class LeReader(private val input: InputStream) {
        fun bytes(n: Int): ByteArray {
            val b = ByteArray(n)
            var off = 0
            while (off < n) {
                val k = input.read(b, off, n - off)
                if (k < 0) throw EOFException("GGUF header is truncated.")
                off += k
            }
            return b
        }

        fun skip(n: Long) {
            var left = n
            while (left > 0) {
                val k = input.skip(left)
                if (k <= 0) { if (input.read() < 0) throw EOFException("GGUF header is truncated."); left-- } else left -= k
            }
        }

        private fun le(n: Int): Long {
            val b = bytes(n)
            var v = 0L
            for (i in n - 1 downTo 0) v = (v shl 8) or (b[i].toLong() and 0xFF)
            return v
        }

        fun u32() = le(4)
        fun u64(): Long = le(8).also { if (it < 0) throw GgufFormatException("Value out of range.") }

        fun string(): String {
            val len = u64()
            if (len > MAX_STRING) throw GgufFormatException("String too long ($len bytes).")
            return String(bytes(len.toInt()), Charsets.UTF_8)
        }

        fun value(type: Int): Any = when (type) {
            T_U8 -> le(1); T_I8 -> le(1).toByte().toLong()
            T_U16 -> le(2); T_I16 -> le(2).toShort().toLong()
            T_U32 -> le(4); T_I32 -> le(4).toInt().toLong()
            T_F32 -> Float.fromBits(le(4).toInt())
            T_BOOL -> le(1) != 0L
            T_STRING -> string()
            T_U64, T_I64 -> le(8)
            T_F64 -> Double.fromBits(le(8))
            else -> throw GgufFormatException("Unknown metadata type $type.")
        }

        fun skipValue(type: Int) {
            when (type) {
                T_U8, T_I8, T_BOOL -> skip(1)
                T_U16, T_I16 -> skip(2)
                T_U32, T_I32, T_F32 -> skip(4)
                T_U64, T_I64, T_F64 -> skip(8)
                T_STRING -> { val n = u64(); if (n > MAX_STRING) throw GgufFormatException("String too long."); skip(n) }
                T_ARRAY -> {
                    val inner = u32().toInt()
                    val count = u64()
                    val fixed = when (inner) {
                        T_U8, T_I8, T_BOOL -> 1; T_U16, T_I16 -> 2; T_U32, T_I32, T_F32 -> 4; T_U64, T_I64, T_F64 -> 8
                        else -> 0
                    }
                    if (fixed > 0) skip(count * fixed) else repeat(count.toInt()) { skipValue(inner) }
                }
                else -> throw GgufFormatException("Unknown metadata type $type.")
            }
        }
    }
}

/** llama_ftype values from llama.h, as human-readable quantisation names. */
object GgufFileTypes {
    private val names = mapOf(
        0 to "F32", 1 to "F16", 2 to "Q4_0", 3 to "Q4_1", 7 to "Q8_0", 8 to "Q5_0", 9 to "Q5_1",
        10 to "Q2_K", 11 to "Q3_K_S", 12 to "Q3_K_M", 13 to "Q3_K_L", 14 to "Q4_K_S", 15 to "Q4_K_M",
        16 to "Q5_K_S", 17 to "Q5_K_M", 18 to "Q6_K", 19 to "IQ2_XXS", 20 to "IQ2_XS", 21 to "Q2_K_S",
        22 to "IQ3_XS", 23 to "IQ3_XXS", 24 to "IQ1_S", 25 to "IQ4_NL", 26 to "IQ3_S", 27 to "IQ3_M",
        28 to "IQ2_S", 29 to "IQ2_M", 30 to "IQ4_XS", 31 to "IQ1_M", 32 to "BF16", 36 to "TQ1_0",
        37 to "TQ2_0", 38 to "MXFP4_MOE", 39 to "NVFP4", 40 to "Q1_0", 41 to "Q2_0", 42 to "F8_E4M3",
    )
    fun name(type: Int): String = names[type] ?: "type $type"
}
