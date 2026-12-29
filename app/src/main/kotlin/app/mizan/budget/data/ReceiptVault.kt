package app.mizan.budget.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import app.mizan.budget.security.KeystoreCipher
import app.mizan.budget.security.Sealer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

/** Receipt photos: compressed and encrypted with a Keystore key. What is stored is always drawn anew, so no place, time or phone model is in the file. */
class ReceiptVault(private val context: Context, private val cipher: Sealer = KeystoreCipher(KeystoreCipher.FILES)) {
    private val directory = File(context.filesDir, "receipts")
    private val safeName = Regex("[A-Za-z0-9-]{1,64}\\.(?:jpg|webp|png|pdf|m4a)")

    fun names(): List<String> = directory.list().orEmpty().filter(safeName::matches)
    /** Seals any other file: a contract, a voice memo. */
    fun keep(bytes: ByteArray, end: String): String = "${UUID.randomUUID()}.$end".also { write(it, bytes) }
    fun newestFirst(): List<String> = names().sortedByDescending { file(it).lastModified() }
    fun size(name: String): Long = file(name).length()
    fun read(name: String): ByteArray = cipher.decrypt(file(name).readBytes())
    fun delete(name: String) { file(name).delete(); thumbs.remove(name) }
    /** Deletes photos nothing refers to any more and returns how many there were. */
    fun sweep(known: Set<String>, olderThan: Long): Int = names().filter { it !in known && file(it).lastModified() < olderThan }.onEach(::delete).size

    fun sizeBytes(): Long = directory.listFiles().orEmpty().sumOf { it.length() }

    fun restore(name: String, picture: ByteArray) {
        if (safeName.matches(name)) write(name, picture)
    }

    /** [twoColours] is for black and white scans, which are smaller and sharper without loss. */
    fun store(bitmap: Bitmap, twoColours: Boolean = false): String {
        val out = ByteArrayOutputStream()
        if (Build.VERSION.SDK_INT >= 30) bitmap.compress(if (twoColours) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY, if (twoColours) 50 else QUALITY, out)
        else @Suppress("DEPRECATION") bitmap.compress(Bitmap.CompressFormat.WEBP, QUALITY, out)
        return "${UUID.randomUUID()}.webp".also { write(it, out.toByteArray()) }
    }

    private val thumbs = object : LruCache<String, Bitmap>(12_000) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1_024 }

    /** A small version for lists. It is kept in memory, so scrolling does not decrypt the photo again. */
    fun thumb(name: String): Bitmap? = thumbs.get(name) ?: bitmap(name, THUMB)?.also { thumbs.put(name, it) }
    fun thumbNow(name: String): Bitmap? = thumbs.get(name)

    fun bitmap(name: String, maxSide: Int = MAX_SIDE): Bitmap? = runCatching {
        val bytes = read(name)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample(bounds, maxSide) })
    }.getOrNull()

    /** Opens a photo or screenshot, upright and at a workable size. */
    fun load(uri: Uri): Bitmap {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply { inSampleSize = sample(bounds, MAX_SIDE) }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException("unreadable image")
        val degrees = runCatching { resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } }.getOrNull() ?: 0
        return if (degrees == 0) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
    }

    private fun write(name: String, picture: ByteArray) {
        directory.mkdirs()
        file(name).writeBytes(cipher.encrypt(picture))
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

    companion object {
        private const val MAX_SIDE = 1_800; private const val THUMB = 480; private const val QUALITY = 82
        const val LARGEST = 15 * 1024 * 1024
        /** What a file is called inside, or null when Mizan does not take this kind. */
        fun endOf(mime: String): String? = when { mime == "application/pdf" -> "pdf"; mime.startsWith("audio/") -> "m4a"; mime == "image/png" -> "png"; mime == "image/webp" -> "webp"; mime.startsWith("image/") -> "jpg"; else -> null }
    }
}
