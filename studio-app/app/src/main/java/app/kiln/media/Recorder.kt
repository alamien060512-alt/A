package app.kiln.media

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Records the microphone to 16 kHz mono WAV in memory. Audio stays on the device; it is
 * only sent anywhere when the user then asks a LAN/cloud model about it.
 */
class Recorder(private val scope: CoroutineScope) {
    data class State(val recording: Boolean, val seconds: Int, val level: Float)
    private val _state = MutableStateFlow(State(false, 0, 0f))
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null
    private val pcm = ByteArrayOutputStream()

    /** Caller must hold RECORD_AUDIO. */
    @SuppressLint("MissingPermission")
    fun start(maxSeconds: Int = MediaCodecs.MaxAudioSeconds) {
        if (job?.isActive == true) return
        pcm.reset()
        val rate = MediaCodecs.SampleRate
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); throw IllegalStateException("The microphone is not available.") }
        job = scope.launch(Dispatchers.IO) {
            val buf = ByteArray(3200)
            rec.startRecording()
            try {
                while (isActive && pcm.size() < maxSeconds * rate * 2) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    synchronized(pcm) { pcm.write(buf, 0, n) }
                    val sb = ByteBuffer.wrap(buf, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    var peak = 0
                    while (sb.hasRemaining()) peak = maxOf(peak, kotlin.math.abs(sb.get().toInt()))
                    _state.value = State(true, pcm.size() / (rate * 2), peak / 32768f)
                }
            } finally {
                runCatching { rec.stop() }; rec.release()
                _state.value = _state.value.copy(recording = false, level = 0f)
            }
        }
        _state.value = State(true, 0, 0f)
    }

    /** Stops and returns the WAV, or null if nothing was recorded. */
    suspend fun stop(): ByteArray? {
        job?.let { it.cancel(); it.join() }
        job = null
        val bytes = synchronized(pcm) { pcm.toByteArray() }
        if (bytes.isEmpty()) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val f = FloatArray(bb.remaining()) { bb.get() / 32768f }
        return MediaCodecs.wav(f, MediaCodecs.SampleRate)
    }
}
