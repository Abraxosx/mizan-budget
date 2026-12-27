package app.mizan.budget.account

import android.util.Base64
import app.mizan.budget.security.PasswordHash
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * One password, two unrelated values: [secret] proves to the server who somebody is, [data] encrypts the copies and never
 * leaves the phone. Neither can be worked out from the other, so the server cannot open what it stores.
 */
class AccountKeys private constructor(val secret: String, val data: String) {
    val id: String get() = keyId(data)

    companion object {
        fun of(email: String, password: String, iterations: Int = PasswordHash.BACKUP_ITERATIONS): AccountKeys {
            // The salt has to be the same on every phone, so it is made from the address.
            val salt = MessageDigest.getInstance("SHA-256").digest("mizan-account:${email.trim().lowercase()}".toByteArray()).copyOf(16)
            val master = PasswordHash.derive(password.toCharArray(), salt, iterations)
            fun part(name: String) = text(Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(master, "HmacSHA256")); doFinal(name.toByteArray()) })
            return AccountKeys(part("login"), part("data"))
        }

        fun keyId(data: String): String = MessageDigest.getInstance("SHA-256").digest("mizan-key:$data".toByteArray()).take(6).joinToString("") { "%02x".format(it) }

        fun verifier(): String = text(ByteArray(48).also { SecureRandom().nextBytes(it) })
        fun challenge(verifier: String): String = text(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

        private fun text(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }
}
