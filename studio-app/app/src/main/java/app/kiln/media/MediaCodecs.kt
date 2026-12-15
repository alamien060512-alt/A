package app.kiln.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Conversions that put user media into forms every model path accepts. */
object MediaCodecs {
    const val SampleRate = 16_000
    const val MaxAudioSeconds = 600

    /** Any image Android can decode (incl. HEIC/WebP) to JPEG, longest side <= [maxSide]. */
    fun imageToJpeg(context: Context, uri: Uri, maxSide: Int = 1536): ByteArray {
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            val w = info.size.width; val h = info.size.height
            val scale = minOf(1.0, maxSide.toDouble() / maxOf(w, h))
            if (scale < 1.0) d.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return jpeg(bmp)
    }

    fun jpeg(bmp: Bitmap, quality: Int = 88): ByteArray = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    /**
     * Decodes the first audio track of any file Android can play (m4a, aac, ogg, opus, mp3,
     * wav, flac, or the soundtrack of a video) to 16 kHz mono 16-bit WAV.
     */
    fun audioToWav(context: Context, uri: Uri, maxSeconds: Int = MaxAudioSeconds): ByteArray {
        val ex = MediaExtractor()
        ex.setDataSource(context, uri, null)
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ?: run { ex.release(); throw IllegalArgumentException("No audio track found.") }
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var pcmFloat = false
        val mono = FloatArrayBuilder()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0 || ex.sampleTime > maxSeconds * 1_000_000L) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    pcmFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    val out = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                    out.position(info.offset); out.limit(info.offset + info.size)
                    if (pcmFloat) {
                        val fb = out.asFloatBuffer()
                        while (fb.remaining() >= channels) { var sum = 0f; repeat(channels) { sum += fb.get() }; mono.add(sum / channels) }
                    } else {
                        val sb = out.asShortBuffer()
                        while (sb.remaining() >= channels) { var sum = 0f; repeat(channels) { sum += sb.get() / 32768f }; mono.add(sum / channels) }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { codec.stop() }; codec.release(); ex.release()
        }
        return wav(resample(mono.toArray(), rate, SampleRate), SampleRate)
    }

    fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || x.isEmpty()) return x
        val n = (x.size.toLong() * to / from).toInt()
        val ratio = from.toDouble() / to
        return FloatArray(n) { i ->
            val pos = i * ratio; val j = pos.toInt(); val f = (pos - j).toFloat()
            val a = x[minOf(j, x.lastIndex)]; val b = x[minOf(j + 1, x.lastIndex)]
            a + (b - a) * f
        }
    }

    fun wav(samples: FloatArray, rate: Int): ByteArray {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { data.putShort((it.coerceIn(-1f, 1f) * 32767).toInt().toShort()) }
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt(36 + data.capacity()); h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1); h.putInt(rate); h.putInt(rate * 2); h.putShort(2); h.putShort(16)
        h.put("data".toByteArray()); h.putInt(data.capacity())
        return h.array() + data.array()
    }

    data class Frame(val atMs: Long, val jpeg: ByteArray)

    /** [count] frames spread over the video, each scaled to <= [maxSide]. */
    fun videoFrames(context: Context, uri: Uri, count: Int, maxSide: Int = 768): Pair<Long, List<Frame>> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frames = (0 until count).mapNotNull { i ->
                val t = if (count == 1) dur / 2 else dur * (2 * i + 1) / (2 * count)
                val bmp = r.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxSide, maxSide) ?: return@mapNotNull null
                Frame(t, jpeg(bmp, 85)).also { bmp.recycle() }
            }
            return dur to frames
        } finally { r.release() }
    }

    /** Renders PDF pages to JPEG (for scanned documents read by a vision model). */
    fun pdfPages(context: Context, uri: Uri, pages: IntRange, width: Int = 1240): List<ByteArray> {
        val fd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IllegalArgumentException("Cannot open the PDF.")
        return fd.use { pfd ->
            PdfRenderer(pfd).use { r ->
                pages.filter { it in 0 until r.pageCount }.map { i ->
                    r.openPage(i).use { p ->
                        val h = (width.toLong() * p.height / p.width).toInt()
                        val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        jpeg(bmp).also { bmp.recycle() }
                    }
                }
            }
        }
    }

    fun pdfPageCount(context: Context, uri: Uri): Int =
        context.contentResolver.openFileDescriptor(uri, "r")?.use { PdfRenderer(it).use { r -> r.pageCount } } ?: 0

    private class FloatArrayBuilder {
        private var a = FloatArray(1 shl 16); private var n = 0
        fun add(v: Float) { if (n == a.size) a = a.copyOf(a.size * 2); a[n++] = v }
        fun toArray() = a.copyOf(n)
    }
}
