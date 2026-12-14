package app.kiln.core.text

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Turns a stream of byte chunks into text. A token can end in the middle of a
 * multi-byte UTF-8 character; those bytes are held until the character is
 * complete. Invalid sequences become U+FFFD instead of throwing.
 */
class Utf8StreamDecoder {
    private val decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    private var pending = ByteArray(0)

    fun feed(bytes: ByteArray): String {
        val input = ByteBuffer.wrap(pending + bytes)
        val out = CharBuffer.allocate(input.remaining() * 2 + 4)
        decoder.decode(input, out, false)
        pending = ByteArray(input.remaining()).also { input.get(it) }
        out.flip()
        return out.toString()
    }

    /** Flushes anything held back; an incomplete trailing character becomes U+FFFD. */
    fun finish(): String {
        val input = ByteBuffer.wrap(pending)
        val out = CharBuffer.allocate(pending.size * 2 + 4)
        decoder.decode(input, out, true)
        decoder.flush(out)
        decoder.reset()
        pending = ByteArray(0)
        out.flip()
        return out.toString()
    }
}
