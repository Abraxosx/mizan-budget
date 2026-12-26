package app.mizan.budget.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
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

/** AES-256-GCM with a key that never leaves the Android Keystore. */
class KeystoreCipher(private val alias: String) {
    fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, key())
        return byteArrayOf(c.iv.size.toByte()) + c.iv + c.doFinal(plain)
    }

    fun decrypt(sealed: ByteArray): ByteArray {
        val ivLength = sealed[0].toInt()
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 1, ivLength))
        return c.doFinal(sealed, 1 + ivLength, sealed.size - 1 - ivLength)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    companion object {
        private const val STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val DATABASE = "mizan_database"
        const val FILES = "mizan_files"
        const val PIN = "mizan_pin"

        fun deleteAll() {
            val store = KeyStore.getInstance(STORE).apply { load(null) }
            store.aliases().toList().filter { it.startsWith("mizan_") }.forEach(store::deleteEntry)
        }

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
    private val file = File(context.noBackupFilesDir, "db.key")
    private val databaseFile = context.getDatabasePath("mizan.db")

    /** SQLCipher's raw key syntax. It skips the slow passphrase stretching a random key does not need. */
    @Synchronized
    fun passphrase(): ByteArray {
        val raw = if (file.exists()) cipher.decrypt(file.readBytes()) else {
            // Never invent a new key for data that already exists: that would look like data loss.
            if (databaseFile.exists()) throw IOException("The database key is missing")
            ByteArray(32).also { SecureRandom().nextBytes(it); file.writeBytes(cipher.encrypt(it)) }
        }
        val hex = raw.joinToString("") { "%02x".format(Locale.ROOT, it) }
        raw.fill(0)
        return "x'$hex'".toByteArray(Charsets.US_ASCII)
    }

    fun delete() { file.delete() }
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
    }
}
