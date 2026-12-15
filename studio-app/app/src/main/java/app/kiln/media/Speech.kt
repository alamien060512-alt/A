package app.kiln.media

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Read-aloud through Android's TextToSpeech. Which engine runs (and whether it is on-device)
 * is the system's setting, which Kiln reports rather than assumes.
 */
class Speech(context: Context) {
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()
    private val _ready = MutableStateFlow<Boolean?>(null)
    /** null while starting, false if no TTS engine is installed. */
    val ready: StateFlow<Boolean?> = _ready.asStateFlow()

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status -> _ready.value = status == TextToSpeech.SUCCESS }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { _speaking.value = true }
            override fun onDone(id: String?) { _speaking.value = false }
            @Deprecated("Deprecated in Java") override fun onError(id: String?) { _speaking.value = false }
        })
    }

    val engineName: String get() = runCatching { tts.defaultEngine }.getOrNull().orEmpty()

    fun speak(text: String, rate: Float = 1f) {
        if (_ready.value != true) return
        tts.setSpeechRate(rate)
        tts.language = Locale.getDefault()
        // Speak in pieces: engines limit one utterance's length.
        val parts = text.replace(Regex("```[\\s\\S]*?```"), " (code omitted) ").replace(Regex("[*_#`>]"), "")
            .chunked(TextToSpeech.getMaxSpeechInputLength() - 1)
        parts.forEachIndexed { i, p -> tts.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "kiln-$i") }
    }

    fun stop() { tts.stop(); _speaking.value = false }
    fun shutdown() = tts.shutdown()
}
