package app.mizan.budget.scan

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import app.mizan.budget.ai.ReceiptReader
import app.mizan.budget.data.ReceiptVault
import app.mizan.core.math.CalendarDate
import app.mizan.core.parsing.ParsedReceipt
import app.mizan.core.parsing.ReceiptParser
import app.mizan.core.scan.PaperFinder
import app.mizan.core.scan.Quad
import app.mizan.core.scan.ScanFilter
import app.mizan.core.scan.Size
import app.mizan.core.scan.SmartFit
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Everything between a photo of a receipt and an entry: finding the paper, straightening it, cleaning the print, reading it and
 * storing it encrypted. Photos from the camera, the gallery and other apps all take this same way.
 *
 * Google's document scanner takes the pictures where the phone has it. Without Google Play services, or when the person
 * prefers it, the app's own camera screen does.
 */
class ReceiptScannerManager(private val context: Context, private val vault: ReceiptVault, private val reader: ReceiptReader, private val words: suspend () -> Map<String, String> = { emptyMap() }, private val language: suspend () -> String) {
    private val folder = File(context.cacheDir, "capture")
    /** Full-size pictures are worked on one at a time. Two of them at once could be too much for a small phone. */
    private val heavy = Mutex()
    private val views = object : LruCache<String, Bitmap>(28_000) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1_024 }
    /** Pages that are in the vault already, so that saving an entry does not have to wait for them. */
    private val stored = HashMap<String, String>()

    /** Photos are opened as large as the phone can take. Fine print needs it, and most of the photo is table anyway. */
    private val room: Long = ActivityManager.MemoryInfo().also { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }.let { if (it.totalMem > 3_000_000_000L) 17_000_000L else 8_400_000L }

    // ---- Google's scanner

    /** Opens Google's scanner, or null when this phone does not have it. */
    suspend fun google(activity: Activity, pages: Int): IntentSender? {
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) return null
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setGalleryImportAllowed(true)
            .setPageLimit(pages.coerceIn(1, ScanPage.MAX))
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .build()
        return try {
            withTimeoutOrNull(WAIT) { GmsDocumentScanning.getClient(options).getStartScanIntent(activity).await() }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    /** What came back from Google's scanner. Those pages are straight and clean already. */
    suspend fun fromGoogle(result: GmsDocumentScanningResult?): List<ScanPage> = withContext(Dispatchers.IO) {
        result?.pages.orEmpty().take(ScanPage.MAX).mapNotNull { p ->
            val uri = p.imageUri
            runCatching { copy(uri) }.getOrNull()?.let { file ->
                // Its own copy lies unencrypted in the cache.
                if (uri.scheme == "file") uri.path?.let { File(it).takeIf { f -> f.canonicalPath.startsWith(context.cacheDir.canonicalPath) || f.canonicalPath.startsWith(context.filesDir.canonicalPath) }?.delete() }
                ScanPage(file.name, filter = ScanFilter.ORIGINAL, finished = true, quarters = upright(file))
            }
        }
    }

    // ---- photos

    fun newFile(): File = File(folder.apply { mkdirs() }, "scan-${UUID.randomUUID()}.jpg")
    private fun file(p: ScanPage) = File(folder, p.file)
    fun exists(p: ScanPage): Boolean = file(p).exists()

    /** A photo, a screenshot or every page of a PDF, with the paper already found. */
    suspend fun bring(uri: Uri, max: Int = ScanPage.MAX): List<ScanPage> = withContext(Dispatchers.IO) {
        if (context.contentResolver.getType(uri) == "application/pdf") return@withContext pdf(uri, max).map { ScanPage(it.name, filter = ScanFilter.ORIGINAL, finished = true) }
        val png = context.contentResolver.getType(uri).let { it == "image/png" || it == "image/gif" }
        listOf(photographed(copy(uri), null, png))
    }

    /** A photo of the app's own camera. [seen] is the outline the viewfinder had, upright. */
    suspend fun photographed(file: File, seen: Quad? = null, screenshot: Boolean = false): ScanPage = withContext(Dispatchers.Default) {
        val turn = upright(file)
        val b = decode(file, SEARCH)
        val (quad, dark) = try {
            val g = Flatten.gray(b)
            (PaperFinder.findExactly(g)?.quad?.trimmed() ?: seen?.turned(-turn)) to (g.data.average() < 90)
        } finally { b.recycle() }
        // Without any paper it is a screenshot, which is clean already, or a photo with nothing but the receipt in it.
        val page = ScanPage(file.name, quad ?: Quad.FULL, turn, if (quad == null && (screenshot || dark)) ScanFilter.ORIGINAL else ScanFilter.ENHANCE)
        if (quad == null && screenshot) page else page.turned(reader.quarters(render(page, SEARCH)))
    }

    /** The paper in the photo of [p], or null when none stands out. */
    suspend fun edges(p: ScanPage): Quad? = withContext(Dispatchers.Default) { val b = decode(file(p), SEARCH); try { PaperFinder.findExactly(Flatten.gray(b))?.quad?.trimmed() } finally { b.recycle() } }

    /** The photo itself, small enough for the screen and not turned. */
    suspend fun photo(p: ScanPage): Bitmap? = cached("${p.file}/photo") { decode(file(p), SCREEN) }

    /** How the finished page will look. */
    suspend fun view(p: ScanPage): Bitmap? = cached("${p.encode()}/view") { render(p, SCREEN) }
    suspend fun thumb(p: ScanPage): Bitmap? = cached("${p.encode()}/thumb") { view(p)?.let { val s = THUMB / maxOf(it.width, it.height).toFloat(); if (s >= 1) it else Flatten.shrunk(it, maxOf(1, (it.width * s).toInt()), maxOf(1, (it.height * s).toInt())) } ?: throw IOException("unreadable image") }

    private suspend fun cached(key: String, make: suspend () -> Bitmap): Bitmap? = views.get(key) ?: withContext(Dispatchers.Default) {
        try { make().also { views.put(key, it) } } catch (e: CancellationException) { throw e } catch (_: Exception) { null } catch (_: OutOfMemoryError) { views.evictAll(); null }
    }

    /** The page as it is saved: the paper alone, straight, upright and cleaned. */
    suspend fun render(p: ScanPage, maxPixels: Long = SmartFit.MAX_PIXELS): Bitmap = withContext(Dispatchers.Default) {
        // Only what lies between the corners is kept, so a small receipt in a large photo is worth opening larger.
        val source = decode(file(p), minOf(room, (maxPixels / p.quad.area.coerceIn(0.12f, 1f)).toLong() * 2))
        val flat = try { Flatten.straight(source, p.quad, p.quarters, maxPixels) } finally { source.recycle() }
        Flatten.clean(flat, p.filter)
    }

    // ---- reading and keeping

    /** The text of all pages, in their order. Clean print is read best, whichever look the person likes to keep. */
    suspend fun lines(pages: List<ScanPage>): List<String> {
        val arabic = language() == "ar"
        val own = words()
        return pages.flatMap { p -> heavy.withLock { val b = render(if (p.finished || p.filter == ScanFilter.ORIGINAL && p.quad == Quad.FULL) p else p.copy(filter = ScanFilter.ENHANCE)); try { reader.lines(b, arabic) } finally { b.recycle() } } }.map { app.mizan.core.parsing.OcrWords.fix(it, own) }
    }

    suspend fun read(pages: List<ScanPage>, currency: String, today: CalendarDate): ParsedReceipt = ReceiptParser.parse(lines(pages), currency, today)

    /** Puts the pages into the encrypted vault and returns their names there. A page that is there already is not stored twice. */
    suspend fun keep(pages: List<ScanPage>): List<String> = pages.map { p ->
        heavy.withLock {
            stored[p.encode()]?.takeIf { it in vault.names() } ?: withContext(Dispatchers.Default) {
                val b = render(p)
                try { vault.store(b, p.filter == ScanFilter.BLACK_WHITE) } finally { b.recycle() }
            }.also { stored[p.encode()] = it }
        }
    }

    /** The entry is saved, so the photos of the camera are no longer needed. */
    fun forget(pages: List<ScanPage>) { for (p in pages) { file(p).delete(); stored.remove(p.encode()) } }

    /** Deletes photos that were never saved. */
    fun tidy() { folder.listFiles { f -> System.currentTimeMillis() - f.lastModified() > 86_400_000L }?.forEach { it.delete() } }

    // ---- files

    private fun copy(uri: Uri): File {
        val to = newFile()
        try {
            val from = if (uri.scheme == "file") File(uri.path!!).inputStream() else context.contentResolver.openInputStream(uri)
            from?.use { i -> to.outputStream().use { o -> val buffer = ByteArray(65_536); var all = 0L; while (true) { val n = i.read(buffer); if (n < 0) break; all += n; if (all > LARGEST) throw IOException("too large"); o.write(buffer, 0, n) } } } ?: throw IOException("unreadable image")
            return to
        } catch (e: Exception) { to.delete(); throw e }
    }

    /** Quarter turns that the camera wrote into the photo. */
    private fun upright(f: File): Int = runCatching { ExifInterface(f).rotationDegrees }.getOrDefault(0) / 90

    private fun decode(f: File, maxPixels: Long): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("unreadable image")
        var sample = SmartFit.sample(Size(bounds.outWidth, bounds.outHeight), minOf(maxPixels, room))
        while (true) {
            try {
                return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: throw IOException("unreadable image")
            } catch (e: OutOfMemoryError) {
                // A smaller picture is better than none.
                views.evictAll(); sample *= 2
                if (sample > 32) throw IOException("unreadable image", e)
            }
        }
    }

    private fun pdf(uri: Uri, max: Int): List<File> {
        // PdfRenderer needs a seekable file, which a shared stream is not always.
        val copy = copy(uri)
        try {
            return ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    (0 until minOf(pdf.pageCount, max)).map { i ->
                        pdf.openPage(i).use { page ->
                            val z = SmartFit.size(Quad.FULL, Size(page.width * 4, page.height * 4), 4_000_000)
                            val b = Bitmap.createBitmap(z.width, z.height, Bitmap.Config.ARGB_8888)
                            b.eraseColor(Color.WHITE)
                            page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            newFile().also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) }; b.recycle() }
                        }
                    }
                }
            }
        } finally { copy.delete() }
    }

    private companion object { const val SEARCH = 1_600_000L; const val SCREEN = 1_500_000L; const val THUMB = 260f; const val WAIT = 8_000L; const val LARGEST = 80_000_000L }
}
