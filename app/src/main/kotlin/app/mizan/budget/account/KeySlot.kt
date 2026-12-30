package app.mizan.budget.account

import app.mizan.core.data.LedgerException
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import java.security.SecureRandom
import org.json.JSONObject

/** How a key can be had again. */
enum class KeySlotType { PASSWORD, BLOCK_STORE, RECOVERY_KEY }

/**
 * The key of the copies is random. It lies next to them three times over, each time sealed with something else, so that losing one
 * of them loses nothing: [password] with what the backup password gives, [email] with a secret the server hands out only after the
 * person proved who they are, and [recovery] with a code on paper. An empty one does not exist. The rest says how the copies were
 * locked, to explain it later. Whoever reads this learns nothing about the key.
 *
 * Accounts older than 2.3 used what the password gives as the key itself. For them [password] may be empty.
 */
data class KeySlot(
    val keyId: String,
    val type: KeySlotType,
    val createdAt: Long,
    val iterations: Int,
    val encryptionVersion: Int = VERSION,
    val app: String = "",
    val recovery: String = "",
    val password: String = "",
    val email: String = "",
    /** The person does not want email recovery. */
    val zero: Boolean = false,
    /** Made of nothing but chance. In older accounts the password itself gives the key. */
    val random: Boolean = false,
) {
    /** Whether anything but this phone can open the copies. */
    val safe: Boolean get() = password.isNotEmpty() || email.isNotEmpty() || recovery.isNotEmpty()

    fun json(): String = JSONObject().put("keyId", keyId).put("encryptionVersion", encryptionVersion)
        .put("kdfParams", JSONObject().put("name", KDF).put("iterations", iterations).put("salt", "account"))
        .put("keySlotType", type.name).put("createdAt", createdAt).put("app", app)
        .put("recovery", recovery).put("password", password).put("email", email).put("zeroKnowledge", zero).put("random", random).toString()

    companion object {
        const val VERSION = 1
        const val KDF = "pbkdf2-hmac-sha256"

        fun parse(json: String): KeySlot? = runCatching {
            val o = JSONObject(json)
            KeySlot(o.getString("keyId"), KeySlotType.entries.firstOrNull { it.name == o.optString("keySlotType") } ?: KeySlotType.PASSWORD, o.optLong("createdAt"), o.optJSONObject("kdfParams")?.optInt("iterations") ?: 0, o.optInt("encryptionVersion", VERSION), o.optString("app"), o.optString("recovery"), o.optString("password"), o.optString("email"), o.optBoolean("zeroKnowledge"), o.optBoolean("random", o.optString("keySlotType") == KeySlotType.BLOCK_STORE.name))
        }.getOrNull()
    }
}

/** Seals the key of the copies with another secret (AES-256-GCM of Tink). [name] keeps the three slots apart. */
object KeyWrap {
    const val PASSWORD = "mizan slot password"
    const val EMAIL = "mizan slot email"
    private const val FLAGS = android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
    private fun box(secret: String, name: String) = AesGcmJce(Hkdf.computeHkdf("HmacSha256", secret.toByteArray(), ByteArray(0), name.toByteArray(), 32))

    fun seal(secret: String, name: String, keyId: String, key: String): String = android.util.Base64.encodeToString(box(secret, name).encrypt(key.toByteArray(), keyId.toByteArray()), FLAGS)
    fun open(secret: String, name: String, keyId: String, sealed: String): String? =
        if (sealed.isEmpty()) null else runCatching { String(box(secret, name).decrypt(android.util.Base64.decode(sealed, FLAGS), keyId.toByteArray())) }.getOrNull()
}

/** A key on paper: 32 letters and digits, 160 bits, without the ones that look alike. */
object RecoveryKey {
    private const val LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val LENGTH = 32

    fun create(): String = SecureRandom().let { r -> String(CharArray(LENGTH) { LETTERS[r.nextInt(LETTERS.length)] }) }.chunked(4).joinToString("-")

    /** Typed by hand: small letters, spaces, and O for 0 are all fine. */
    fun clean(typed: String): String = typed.uppercase().map { when (it) { 'O' -> '0'; 'I', 'L' -> '1'; else -> it } }.filter { it in LETTERS }.joinToString("")

    private fun box(code: String) = AesGcmJce(Hkdf.computeHkdf("HmacSha256", clean(code).toByteArray(), ByteArray(0), "mizan recovery".toByteArray(), 32))
    private const val FLAGS = android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP

    fun seal(code: String, keyId: String, data: String): String = android.util.Base64.encodeToString(box(code).encrypt(data.toByteArray(), keyId.toByteArray()), FLAGS)
    fun open(code: String, slot: KeySlot): String? = runCatching { String(box(code).decrypt(android.util.Base64.decode(slot.recovery, FLAGS), slot.keyId.toByteArray())) }.getOrNull()

    fun check(typed: String) { if (clean(typed).length != LENGTH) throw LedgerException("A recovery code has 32 letters and digits. Check what you entered.") }
}
