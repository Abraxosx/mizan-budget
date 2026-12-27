package app.mizan.budget.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/** The phone no longer has the key that protects stored data, for example after moving it to another phone. */
class KeyLostException : IOException("The Keystore key is gone")

/** Seals small secrets. The Keystore exists only on a phone, so tests bring their own. */
interface Sealer { fun encrypt(plain: ByteArray): ByteArray; fun decrypt(sealed: ByteArray): ByteArray }

/** AES-256-GCM with a key that never leaves the Android Keystore. */
class KeystoreCipher(private val alias: String) : Sealer {
    override fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, existing() ?: create())
        return byteArrayOf(c.iv.size.toByte()) + c.iv + c.doFinal(plain)
    }

    override fun decrypt(sealed: ByteArray): ByteArray {
        val ivLength = sealed[0].toInt()
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.DECRYPT_MODE, existing() ?: throw KeyLostException(), GCMParameterSpec(128, sealed, 1, ivLength))
        return c.doFinal(sealed, 1 + ivLength, sealed.size - 1 - ivLength)
    }

    private fun existing(): SecretKey? = KeyStore.getInstance(STORE).apply { load(null) }.getKey(alias, null) as? SecretKey

    /** Only sealing something new may create a key. A fresh key could never open older data. */
    private fun create(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    companion object {
        private const val STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val DATABASE = "mizan_database"
        const val FILES = "mizan_files"
        const val PIN = "mizan_pin"

        /** A Keystore-bound HMAC, so a stolen PIN hash cannot be brute-forced off the device. */
        fun mac(data: ByteArray): ByteArray {
            val store = KeyStore.getInstance(STORE).apply { load(null) }
            val key = store.getKey(PIN, null) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, STORE).run {
                init(KeyGenParameterSpec.Builder(PIN, KeyProperties.PURPOSE_SIGN).build())
                generateKey()
            }
            return Mac.getInstance("HmacSHA256").run { init(key); doFinal(data) }
        }
    }
}

/** Random 256-bit SQLCipher key, wrapped by the Keystore and kept outside every backup. */
class DatabaseKey(context: Context, private val cipher: KeystoreCipher = KeystoreCipher(KeystoreCipher.DATABASE)) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "db.key"))
    private val databaseFile = context.getDatabasePath("mizan.db")

    /** SQLCipher's raw key syntax. It skips the slow passphrase stretching a random key does not need. */
    @Synchronized
    fun passphrase(): ByteArray {
        val raw = if (file.baseFile.exists()) cipher.decrypt(file.readFully()) else {
            // Never invent a new key for data that already exists: that would look like data loss.
            if (databaseFile.exists()) throw KeyLostException()
            ByteArray(32).also { SecureRandom().nextBytes(it); save(cipher.encrypt(it)) }
        }
        val hex = raw.joinToString("") { "%02x".format(Locale.ROOT, it) }
        raw.fill(0)
        return "x'$hex'".toByteArray(Charsets.US_ASCII)
    }

    /** Written in one step, so a crash cannot leave half a key behind. */
    private fun save(sealed: ByteArray) {
        val out = file.startWrite()
        try { out.write(sealed); file.finishWrite(out) } catch (e: IOException) { file.failWrite(out); throw e }
    }

    fun delete() { file.delete(); databaseFile.parentFile?.listFiles().orEmpty().filter { it.name.startsWith(databaseFile.name) }.forEach { it.delete() } }
}

object PasswordHash {
    const val PIN_ITERATIONS = 210_000
    const val BACKUP_ITERATIONS = 600_000

    fun salt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun derive(password: CharArray, salt: ByteArray, iterations: Int, bits: Int = 256): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, bits)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
}

/** Salted PBKDF2, then a Keystore HMAC. The stored form is `iterations:salt:hash`. */
class PinHasher(private val seal: (ByteArray) -> ByteArray = KeystoreCipher::mac) {
    fun hash(pin: String, iterations: Int = PasswordHash.PIN_ITERATIONS): String {
        val salt = PasswordHash.salt()
        return listOf(iterations.toString(), encode(salt), encode(seal(PasswordHash.derive(pin.toCharArray(), salt, iterations)))).joinToString(":")
    }

    fun verify(pin: String, stored: String): Boolean {
        val parts = stored.split(':')
        if (parts.size != 3) return false
        val iterations = parts[0].toIntOrNull()?.takeIf { it > 0 } ?: return false
        val salt = decodeOrNull(parts[1])?.takeIf { it.isNotEmpty() } ?: return false
        val expected = decodeOrNull(parts[2]) ?: return false
        return MessageDigest.isEqual(seal(PasswordHash.derive(pin.toCharArray(), salt, iterations)), expected)
    }

    private fun encode(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    private fun decodeOrNull(s: String): ByteArray? = try { Base64.getDecoder().decode(s) } catch (_: IllegalArgumentException) { null }

    companion object {
        /** No delay for the first four misses, then 30 s, 1 min, 2 min and so on up to an hour. */
        fun lockoutMillis(failures: Int): Long = if (failures < 5) 0L else minOf(3_600_000L, 30_000L shl minOf(failures - 5, 10))

        /** What is left of the pause. After a restart it counts from the restart, so rebooting never shortens it. */
        fun remaining(failures: Int, failedAt: Long, failedBoot: Int, now: Long, boot: Int): Long =
            (lockoutMillis(failures) - if (boot == failedBoot) now - failedAt else now).coerceAtLeast(0L)
    }
}
