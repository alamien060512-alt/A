package app.kiln.core

import app.kiln.core.chat.ChatMlFormatter
import app.kiln.core.chat.ContextWindow
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.chat.ProcessingMode
import app.kiln.core.chat.PromptMessage
import app.kiln.core.chat.Role
import app.kiln.core.model.CompatIssue
import app.kiln.core.model.GgufFormatException
import app.kiln.core.model.GgufReader
import app.kiln.core.model.ModelCatalog
import app.kiln.core.model.ModelCompatibility
import app.kiln.core.text.Markdown
import app.kiln.core.text.MdBlock
import app.kiln.core.text.MdSpan
import app.kiln.core.text.StopSequenceFilter
import app.kiln.core.text.Utf8StreamDecoder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TextAndModelTest {
    @Test fun `utf8 decoder holds split multibyte characters`() {
        val bytes = "héllo 🔥 世界".toByteArray()
        val d = Utf8StreamDecoder()
        val out = StringBuilder()
        bytes.forEach { out.append(d.feed(byteArrayOf(it))) }
        out.append(d.finish())
        assertEquals("héllo 🔥 世界", out.toString())
    }

    @Test fun `utf8 decoder replaces garbage instead of throwing`() {
        val d = Utf8StreamDecoder()
        val s = d.feed(byteArrayOf(0xFF.toByte(), 'a'.code.toByte())) + d.finish()
        assertEquals("�a", s)
    }

    @Test fun `stop filter never shows the stop sequence`() {
        val f = StopSequenceFilter(listOf("<|im_end|>"))
        val shown = listOf("Hello", " wor", "ld<|im", "_end|>tail").joinToString("") { f.push(it) } + f.finish()
        assertEquals("Hello world", shown)
        assertTrue(f.stopped)
    }

    @Test fun `stop filter releases held text that turned out not to be a stop`() {
        val f = StopSequenceFilter(listOf("</s>"))
        assertEquals("a", f.push("a</"))
        assertEquals("</b", f.push("b"))
        assertEquals("", f.finish())
        assertFalse(f.stopped)
    }

    @Test fun `context window drops oldest turns but keeps system and latest`() {
        val msgs = listOf(PromptMessage(Role.System, "sys")) +
            (1..6).flatMap { listOf(PromptMessage(Role.User, "u$it"), PromptMessage(Role.Assistant, "a$it")) } +
            PromptMessage(Role.User, "latest")
        val r = kotlinx.coroutines.runBlocking { ContextWindow.fit(msgs, budgetTokens = 5) { it.size } }
        assertTrue(r.fits)
        assertEquals(Role.System, r.messages.first().role)
        assertEquals("latest", r.messages.last().content)
        assertEquals(Role.User, r.messages[1].role)
        assertTrue(r.messages.size <= 5)
    }

    @Test fun `context window reports when even the latest message cannot fit`() {
        val r = kotlinx.coroutines.runBlocking { ContextWindow.fit(listOf(PromptMessage(Role.User, "x".repeat(100))), 10) { m -> m.sumOf { it.content.length } } }
        assertFalse(r.fits)
    }

    @Test fun `chatml fallback format`() {
        val s = ChatMlFormatter.format(listOf(PromptMessage(Role.User, "hi")))
        assertEquals("<|im_start|>user\nhi<|im_end|>\n<|im_start|>assistant\n", s)
    }

    @Test fun `processing modes gate locations`() {
        assertTrue(ProcessingMode.LocalOnly.allows(ProcessingLocation.Local))
        assertFalse(ProcessingMode.LocalOnly.allows(ProcessingLocation.Lan))
        assertFalse(ProcessingMode.Lan.allows(ProcessingLocation.Cloud))
        assertTrue(ProcessingMode.Hybrid.allows(ProcessingLocation.Cloud))
        assertEquals(ProcessingMode.LocalOnly, ProcessingMode.of("garbage"))
    }

    @Test fun `markdown parses streaming code fence and inline spans`() {
        val blocks = Markdown.parse("# Title\nSome **bold** and `code`.\n\n- one\n1. two\n```kotlin\nval x = 1")
        assertIs<MdBlock.Heading>(blocks[0])
        assertIs<MdBlock.Paragraph>(blocks[1])
        assertIs<MdBlock.ListItem>(blocks[2])
        assertTrue((blocks[3] as MdBlock.ListItem).ordered)
        val code = blocks[4] as MdBlock.Code
        assertEquals("kotlin", code.language); assertEquals("val x = 1", code.code); assertFalse(code.closed)
        val spans = Markdown.spans("Some **bold** and `code` [k](https://x.y).")
        assertTrue(spans.any { it is MdSpan.Bold && it.text == "bold" })
        assertTrue(spans.any { it is MdSpan.InlineCode && it.text == "code" })
        assertTrue(spans.any { it is MdSpan.Link && it.url == "https://x.y" })
    }

    // --- GGUF -------------------------------------------------------------

    private class GgufBuilder {
        private val body = ByteArrayOutputStream()
        private var count = 0L
        private fun le(n: Int, v: Long) { val b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array(); body.write(b, 0, n) }
        private fun str(s: String) { val b = s.toByteArray(); le(8, b.size.toLong()); body.write(b) }
        fun string(k: String, v: String) = apply { str(k); le(4, 8); str(v); count++ }
        fun u32(k: String, v: Long) = apply { str(k); le(4, 4); le(4, v); count++ }
        fun stringArray(k: String, items: List<String>) = apply { str(k); le(4, 9); le(4, 8); le(8, items.size.toLong()); items.forEach(::str); count++ }
        fun f32Array(k: String, n: Int) = apply { str(k); le(4, 9); le(4, 6); le(8, n.toLong()); repeat(n) { le(4, 0) }; count++ }
        fun build(): ByteArray {
            val head = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            head.put("GGUF".toByteArray()); head.putInt(3); head.putLong(7); head.putLong(count)
            return head.array() + body.toByteArray()
        }
    }

    private fun sampleGguf(arch: String = "qwen2", template: Boolean = true) = GgufBuilder()
        .string("general.architecture", arch)
        .string("general.name", "Test Model")
        .u32("general.file_type", 15)
        .u32("$arch.context_length", 32768)
        .u32("$arch.block_count", 28)
        .u32("$arch.embedding_length", 1536)
        .u32("$arch.attention.head_count", 12)
        .u32("$arch.attention.head_count_kv", 2)
        .stringArray("tokenizer.ggml.tokens", List(1000) { "tok$it" })
        .f32Array("tokenizer.ggml.scores", 1000)
        .apply { if (template) string("tokenizer.chat_template", "{{ messages }}") }
        .build()

    @Test fun `gguf reader extracts metadata and skips arrays`() {
        val info = GgufReader.read(ByteArrayInputStream(sampleGguf()))
        assertEquals(3, info.version)
        assertEquals(7, info.tensorCount)
        assertEquals("qwen2", info.architecture)
        assertEquals("Test Model", info.name)
        assertEquals("Q4_K_M", info.quantization)
        assertEquals(32768, info.contextLength)
        assertEquals(28, info.blockCount)
        assertEquals(2, info.headCountKv)
        assertTrue(info.hasChatTemplate)
    }

    @Test fun `gguf reader rejects non gguf and truncated files`() {
        assertFailsWith<GgufFormatException> { GgufReader.read(ByteArrayInputStream("NOPE....................".toByteArray())) }
        val full = sampleGguf()
        assertFailsWith<java.io.EOFException> { GgufReader.read(ByteArrayInputStream(full.copyOf(full.size / 2))) }
    }

    @Test fun `compatibility uses the pinned runtime architecture list`() {
        assertTrue("llama" in LlamaRuntime.ARCHITECTURES)
        assertTrue("qwen2" in LlamaRuntime.ARCHITECTURES)
        assertTrue("gemma3" in LlamaRuntime.ARCHITECTURES)
        val ok = GgufReader.read(ByteArrayInputStream(sampleGguf()))
        assertTrue(ModelCompatibility.check(ok, 1_000_000_000, 4096, 6_000_000_000).none { it.blocking })
        val bad = GgufReader.read(ByteArrayInputStream(sampleGguf(arch = "made-up-arch")))
        assertTrue(ModelCompatibility.check(bad, 1, 4096, null).any { it is CompatIssue.UnsupportedArchitecture })
    }

    @Test fun `memory estimate includes kv cache and flags shortfalls`() {
        val info = GgufReader.read(ByteArrayInputStream(sampleGguf()))
        val est = ModelCompatibility.estimate(info, 1_000_000_000, 4096)
        // 2 * 28 layers * 4096 ctx * (1536*2/12 = 256) * 2 bytes
        assertEquals(2L * 28 * 4096 * 256 * 2, est.kvCacheBytes)
        assertTrue(ModelCompatibility.check(info, 1_000_000_000, 4096, 500_000_000).any { it is CompatIssue.NotEnoughMemory })
        assertTrue(ModelCompatibility.check(info, 1_000_000_000, 4096, null).none { it is CompatIssue.NotEnoughMemory })
        val noTemplate = GgufReader.read(ByteArrayInputStream(sampleGguf(template = false)))
        assertTrue(ModelCompatibility.check(noTemplate, 1, 512, null).any { it is CompatIssue.NoChatTemplate })
    }

    @Test fun `catalog entries are well formed`() {
        val ids = ModelCatalog.models.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (m in ModelCatalog.models) {
            assertTrue(m.sha256.matches(Regex("[0-9a-f]{64}")), m.id)
            assertTrue(m.file.endsWith(".gguf") && m.bytes > 100_000_000, m.id)
            assertTrue(m.url.startsWith("https://huggingface.co/"), m.id)
        }
    }
}
