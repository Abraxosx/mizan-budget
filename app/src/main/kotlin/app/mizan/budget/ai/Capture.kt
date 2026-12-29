package app.mizan.budget.ai

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

sealed interface VoiceEvent {
    data object Listening : VoiceEvent
    data class Partial(val text: String) : VoiceEvent
    data class Done(val text: String) : VoiceEvent
    /** [key] is an English sentence the app translates. */
    data class Failed(val key: String) : VoiceEvent
}

class VoiceInput(private val context: Context) {
    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    private var current: SpeechRecognizer? = null
    /** Let go of the button: what was said until now is the sentence. */
    fun finish() { current?.stopListening() }

    /** Must be collected on the main thread. Prefers fully on-device recognition where the phone has it. */
    fun listen(language: String): Flow<VoiceEvent> = callbackFlow {
        val onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        val recognizer = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
        current = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            private fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            override fun onReadyForSpeech(params: Bundle?) { trySend(VoiceEvent.Listening) }
            override fun onPartialResults(partialResults: Bundle?) { best(partialResults).takeIf { it.isNotBlank() }?.let { trySend(VoiceEvent.Partial(it)) } }
            override fun onResults(results: Bundle?) {
                trySend(best(results).let { if (it.isBlank()) VoiceEvent.Failed("I did not catch that. Try again.") else VoiceEvent.Done(it) })
                close()
            }
            override fun onError(error: Int) {
                val key = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I did not catch that. Try again."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone access is off. You can turn it on in the phone's settings."
                    12, 13 -> "This phone has no speech recognition for your language. Type the sentence instead."
                    else -> "Voice input is not available right now. Type the sentence instead."
                }
                trySend(VoiceEvent.Failed(key))
                close()
            }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val tag = when (language) { "en" -> "en-US"; "ar" -> "ar-IQ"; "ku" -> "ckb-IQ"; else -> language }
        recognizer.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true),
        )
        awaitClose { if (current === recognizer) current = null; recognizer.destroy() }
    }
}
