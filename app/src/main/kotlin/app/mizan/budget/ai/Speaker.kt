package app.mizan.budget.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Reads answers aloud with the voice that is installed on the phone. Nothing is sent anywhere. */
class Speaker(private val context: Context) {
    private var engine: TextToSpeech? = null
    private var ready = false
    private var waiting: (() -> Unit)? = null
    private val talking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = talking
    private var after: () -> Unit = {}
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()

    /** [onDone] runs once, on the main thread, when it was said, was stopped by something else, or cannot be said at all. */
    fun say(text: String, language: String, rate: Float, onMissing: () -> Unit = {}, onDone: () -> Unit) {
        stop()
        if (text.isBlank()) return onDone()
        after = onDone
        val go = {
            val e = engine!!
            val locale = Locale.forLanguageTag(if (language == "en") "en-US" else language)
            // Kurdish voices are rare; Arabic letters are at least read by an Arabic voice.
            val fits = listOf(locale, Locale.forLanguageTag("ar")).firstOrNull { (it == locale || language != "en") && e.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
            if (fits == null) { onMissing(); finish() }
            else {
                e.language = fits; e.setSpeechRate(rate); e.setAudioAttributes(attributes)
                audio?.requestAudioFocus(focus)
                talking.value = true
                if (e.speak(text, TextToSpeech.QUEUE_FLUSH, null, "answer") != TextToSpeech.SUCCESS) { onMissing(); finish() }
            }
        }
        if (ready) go() else {
            waiting = go
            if (engine == null) engine = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) = Unit
                        override fun onDone(id: String?) = main { finish() }
                        @Deprecated("Deprecated in Java") override fun onError(id: String?) = main { finish() }
                    })
                    waiting?.invoke()
                } else { engine = null; onMissing(); finish() }
                waiting = null
            }
        }
    }

    private fun main(block: () -> Unit) { androidx.core.content.ContextCompat.getMainExecutor(context).execute(block) }
    private fun finish() { talking.value = false; audio?.abandonAudioFocusRequest(focus); val f = after; after = {}; f() }

    /** Silence at once. What should have followed does not follow. */
    fun stop() { after = {}; waiting = null; engine?.stop(); if (talking.value) { talking.value = false; audio?.abandonAudioFocusRequest(focus) } }
    fun release() { stop(); engine?.shutdown(); engine = null; ready = false }
}
