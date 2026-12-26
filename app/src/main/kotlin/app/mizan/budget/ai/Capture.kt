package app.mizan.budget.ai

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.mizan.core.math.CalendarDate
import app.mizan.core.parsing.ParsedReceipt
import app.mizan.core.parsing.ReceiptParser
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Offline receipt reading with the bundled ML Kit model. That model reads Latin script and
 * digits; item names printed only in Arabic or Kurdish are not recognised by ML Kit.
 */
class ReceiptScanner {
    suspend fun lines(bitmap: Bitmap): List<String> {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return client.use { rows(it.process(InputImage.fromBitmap(bitmap, 0)).await()) }
    }

    suspend fun scan(bitmap: Bitmap, currency: String, today: CalendarDate): ParsedReceipt = ReceiptParser.parse(lines(bitmap), currency, today)

    /** Names and prices come back as separate blocks, so fragments on the same height are joined again. */
    private fun rows(text: Text): List<String> {
        val parts = text.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { it to l.text } }.sortedBy { it.first.centerY() }
        val rows = ArrayList<MutableList<Pair<android.graphics.Rect, String>>>()
        for (p in parts) {
            val row = rows.lastOrNull()
            val reference = row?.first()?.first
            if (reference != null && kotlin.math.abs(reference.centerY() - p.first.centerY()) < reference.height() * 6 / 10) row.add(p) else rows.add(mutableListOf(p))
        }
        return rows.map { r -> r.sortedBy { it.first.left }.joinToString("   ") { it.second } }
    }
}

sealed interface VoiceEvent {
    data object Listening : VoiceEvent
    data class Partial(val text: String) : VoiceEvent
    data class Done(val text: String) : VoiceEvent
    /** [key] is an English sentence the app translates. */
    data class Failed(val key: String) : VoiceEvent
}

class VoiceInput(private val context: Context) {
    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    /** Must be collected on the main thread. Prefers fully on-device recognition where the phone has it. */
    fun listen(language: String): Flow<VoiceEvent> = callbackFlow {
        val onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        val recognizer = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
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
        val tag = when (language) { "ar" -> "ar-IQ"; "ckb" -> "ckb-IQ"; else -> "en-US" }
        recognizer.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true),
        )
        awaitClose { recognizer.destroy() }
    }
}
