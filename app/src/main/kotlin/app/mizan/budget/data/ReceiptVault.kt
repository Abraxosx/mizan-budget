package app.mizan.budget.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import app.mizan.budget.security.KeystoreCipher
import app.mizan.budget.security.Sealer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

/** Receipt photos: shrunk, compressed and encrypted with a Keystore key. */
class ReceiptVault(private val context: Context, private val cipher: Sealer = KeystoreCipher(KeystoreCipher.FILES)) {
    private val directory = File(context.filesDir, "receipts")
    private val safeName = Regex("[A-Za-z0-9-]{1,64}\\.jpg")

    fun names(): List<String> = directory.list().orEmpty().filter(safeName::matches)
    fun newestFirst(): List<String> = names().sortedByDescending { file(it).lastModified() }
    fun size(name: String): Long = file(name).length()
    fun read(name: String): ByteArray = cipher.decrypt(file(name).readBytes())
    fun delete(name: String) { file(name).delete() }
    /** Deletes photos nothing refers to any more and returns how many there were. */
    fun sweep(known: Set<String>, olderThan: Long): Int = names().filter { it !in known && file(it).lastModified() < olderThan }.onEach(::delete).size

    /** Deletes a camera picture from the cache. Pictures of other apps are never touched. */
    fun forgetCapture(uri: Uri) { if (uri.authority == "${context.packageName}.files") File(File(context.cacheDir, "capture"), uri.lastPathSegment?.substringAfterLast('/') ?: return).delete() }

    fun sizeBytes(): Long = directory.listFiles().orEmpty().sumOf { it.length() }

    fun restore(name: String, jpeg: ByteArray) {
        if (safeName.matches(name)) write(name, jpeg)
    }

    fun store(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        shrink(bitmap, MAX_SIDE).compress(Bitmap.CompressFormat.JPEG, 78, out)
        return "${UUID.randomUUID()}.jpg".also { write(it, out.toByteArray()) }
    }

    fun bitmap(name: String, maxSide: Int = MAX_SIDE): Bitmap? = runCatching {
        val bytes = read(name)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample(bounds, maxSide) })
    }.getOrNull()

    /** Opens a photo, screenshot or the first page of a PDF, upright and at a workable size. */
    fun load(uri: Uri): Bitmap {
        val resolver = context.contentResolver
        if (resolver.getType(uri) == "application/pdf") return pdfPage(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply { inSampleSize = sample(bounds, MAX_SIDE) }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException("unreadable image")
        val degrees = runCatching { resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } }.getOrNull() ?: 0
        return if (degrees == 0) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
    }

    private fun pdfPage(uri: Uri): Bitmap {
        // PdfRenderer needs a seekable file, which a shared stream is not always.
        val copy = File(context.cacheDir, "shared.pdf")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> copy.outputStream().use { input.copyTo(it) } } ?: throw IOException("unreadable file")
            ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    pdf.openPage(0).use { page ->
                        val scale = MAX_SIDE.toFloat() / maxOf(page.width, page.height)
                        val bitmap = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        return bitmap
                    }
                }
            }
        } finally {
            copy.delete()
        }
    }

    private fun write(name: String, jpeg: ByteArray) {
        directory.mkdirs()
        file(name).writeBytes(cipher.encrypt(jpeg))
    }

    private fun file(name: String): File {
        require(safeName.matches(name)) { "invalid receipt name" }
        return File(directory, name)
    }

    private fun sample(o: BitmapFactory.Options, max: Int): Int {
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2
        return s
    }

    private fun shrink(b: Bitmap, max: Int): Bitmap {
        val side = maxOf(b.width, b.height)
        if (side <= max) return b
        return Bitmap.createScaledBitmap(b, b.width * max / side, b.height * max / side, true)
    }

    private companion object { const val MAX_SIDE = 1_800 }
}
