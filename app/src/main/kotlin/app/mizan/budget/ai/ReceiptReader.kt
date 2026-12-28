package app.mizan.budget.ai

import android.content.Context
import android.graphics.Bitmap
import app.mizan.budget.scan.Flatten
import app.mizan.core.scan.Box
import app.mizan.core.scan.EasternDigits
import app.mizan.core.scan.PageText
import app.mizan.core.scan.Word
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Reads one kind of print. [Seen.angle] is how far the words lean, clockwise in degrees. */
fun interface PrintReader { suspend fun read(b: Bitmap): Seen }
class Seen(val words: List<Word>, val angle: Float = 0f)

/**
 * Reads receipts on the phone, without a connection. Three readers share the work: ML Kit knows Latin letters and 0–9,
 * Tesseract knows Arabic letters, and a small network made for this app knows the digits ٠–٩, which neither of them reads.
 */
class ReceiptReader(private val latin: PrintReader, private val arabic: PrintReader, private val digits: () -> EasternDigits) {
    private val eastern by lazy(digits)

    /** The lines of a straightened, cleaned page. [always] also looks for Arabic letters when nothing points to them. */
    suspend fun lines(page: Bitmap, always: Boolean): List<String> = withContext(Dispatchers.Default) {
        val west = part { latin.read(page).words }
        ensureActive()
        val east = part { eastern.read(Flatten.ink(page)) }
        ensureActive()
        // Arabic names come back from the other reader as a handful of odd pieces, so little text is a reason to look again.
        val names = if (always || east.isNotEmpty() || west.sumOf { w -> w.text.count { it.isLetter() } } < FEW) part { arabic.read(page).words } else emptyList()
        PageText.lines(west, names, east)
    }

    /** How many quarter turns clockwise make the print stand upright. */
    suspend fun quarters(page: Bitmap): Int {
        val a = runCatching { latin.read(page) }.getOrElse { if (it is CancellationException) throw it; return 0 }.angle
        return when { abs(a) > 135 -> 2; a > 45 -> 3; a < -45 -> 1; else -> 0 }
    }

    /** One reader that fails does not take the others with it. */
    private inline fun part(read: () -> List<Word>): List<Word> = try { read() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() } catch (_: LinkageError) { emptyList() }

    private companion object { const val FEW = 24 }
}

/** The model that is part of the app. It needs no Google services. */
class LatinPrint : PrintReader {
    override suspend fun read(b: Bitmap): Seen = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use { client ->
        val lines = client.process(InputImage.fromBitmap(b, 0)).await().textBlocks.flatMap { it.lines }
        val words = lines.flatMap { it.elements }.mapNotNull { e -> e.boundingBox?.let { Word(e.text, Box(it.left, it.top, it.right, it.bottom)) } }
        // The long lines know best which way the page is turned.
        val angle = if (lines.size < 3) 0f else lines.filter { it.text.length >= 4 }.sortedBy { it.angle }.let { l -> var n = l.sumOf { it.text.length } / 2; l.firstOrNull { n -= it.text.length; n <= 0 }?.angle ?: 0f }
        Seen(words, angle)
    }
}

/** Tesseract with the small Arabic model. It is loaded for one receipt and then freed, because it is rarely needed. */
class ArabicPrint(private val context: Context) : PrintReader {
    private val lock = Mutex()

    override suspend fun read(b: Bitmap): Seen = lock.withLock {
        withContext(Dispatchers.Default) {
            val api = TessBaseAPI()
            try {
                if (!api.init(folder().path, "ara", TessBaseAPI.OEM_LSTM_ONLY)) return@withContext Seen(emptyList())
                api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
                api.setImage(b)
                api.utF8Text
                val words = ArrayList<Word>()
                val at = api.resultIterator ?: return@withContext Seen(emptyList())
                val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
                at.begin()
                do {
                    val text = at.getUTF8Text(level) ?: continue
                    if (at.confidence(level) < SURE) continue
                    val r = at.getBoundingRect(level) ?: continue
                    words += Word(text.trim(), Box(r.left, r.top, r.right, r.bottom))
                } while (at.next(level))
                at.delete()
                Seen(words)
            } finally {
                api.recycle()
            }
        }
    }

    /** Tesseract only opens real files, so its model is unpacked once. */
    private fun folder(): File {
        val home = File(context.noBackupFilesDir, "reader")
        val model = File(home, "tessdata/ara.traineddata")
        if (!model.exists()) {
            model.parentFile!!.mkdirs()
            val part = File(model.path + ".part")
            context.assets.open("tessdata/ara.traineddata").use { from -> part.outputStream().use { from.copyTo(it) } }
            part.renameTo(model)
        }
        return home
    }

    private companion object { const val SURE = 25f }
}
