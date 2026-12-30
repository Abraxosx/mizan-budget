package app.mizan.budget.account

import app.mizan.core.data.LedgerException
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import java.security.SecureRandom
import org.json.JSONObject

/** How a key can be had again. */
enum class KeySlotType { PASSWORD, BLOCK_STORE, RECOVERY_KEY }

/**
 * What is known about the key [keyId] of the copies. It lies next to them, readable for the server, and says nothing about the key
 * itself. [recovery] is the key once more, sealed with a recovery key that only the person has; empty when none was made.
 */
data class KeySlot(
    val keyId: String,
    val type: KeySlotType,
    val createdAt: Long,
    val iterations: Int,
    val encryptionVersion: Int = VERSION,
    val app: String = "",
    val recovery: String = "",
) {
    fun json(): String = JSONObject().put("keyId", keyId).put("encryptionVersion", encryptionVersion)
        .put("kdfParams", JSONObject().put("name", KDF).put("iterations", iterations).put("salt", "account"))
        .put("keySlotType", type.name).put("createdAt", createdAt).put("app", app).put("recovery", recovery).toString()

    companion object {
        const val VERSION = 1
        const val KDF = "pbkdf2-hmac-sha256"

        fun parse(json: String): KeySlot? = runCatching {
            val o = JSONObject(json)
            KeySlot(o.getString("keyId"), KeySlotType.entries.firstOrNull { it.name == o.optString("keySlotType") } ?: KeySlotType.PASSWORD, o.optLong("createdAt"), o.optJSONObject("kdfParams")?.optInt("iterations") ?: 0, o.optInt("encryptionVersion", VERSION), o.optString("app"), o.optString("recovery"))
        }.getOrNull()
    }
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

    fun check(typed: String) { if (clean(typed).length != LENGTH) throw LedgerException("A recovery key has 32 letters and digits. Check what you entered.") }
}
