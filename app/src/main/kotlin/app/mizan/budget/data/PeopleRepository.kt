package app.mizan.budget.data

import android.util.Base64
import app.mizan.budget.account.AccountRepository
import app.mizan.budget.vault.VaultKeys
import app.mizan.core.data.LedgerException
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** An invitation that a friend sent to this account. */
data class Letter(val id: Long, val from: String, val what: String, val link: String)

/**
 * Inviting a friend by email address or username. It works between people who switched it on, and nobody else can be found. The letter
 * is locked with the key of its receiver, so the server learns that there is one, but not what is in it.
 */
class PeopleRepository(private val account: AccountRepository, private val keys: VaultKeys, private val settings: SettingsStore) {
    val letters = MutableStateFlow<List<Letter>>(emptyList())

    private fun text(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    private fun bytes(s: String) = Base64.decode(s, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)

    /** Makes this account findable by [handle], by its email address, by both, or not at all. */
    suspend fun publish(handle: String, byEmail: Boolean) {
        val h = handle.trim().lowercase().removePrefix("@")
        if (h.isNotEmpty() && !HANDLE.matches(h)) throw LedgerException("A username has 3 to 30 letters, digits, dots or underscores.")
        account.online { s, token -> s.publish(token, h, byEmail, text(keys.box().second)) }
        settings.update { it.copy(handle = h, findByEmail = byEmail) }
    }

    /** Sends the invitation [link] for [what] to whoever has the email address or username [who]. */
    suspend fun invite(who: String, me: String, what: String, link: String) {
        val s = settings.now()
        if (!s.accountReady) throw LedgerException("Log in under Account first.")
        // Whoever looks for others can be found by them. Without a card the server does not answer.
        if (s.handle.isEmpty() && !s.findByEmail) throw LedgerException("Choose a username under Account first, so that your friends see who is asking.")
        account.online { a, token ->
            val (id, box) = a.find(token, who.trim().lowercase().removePrefix("@")) ?: throw LedgerException("Nobody can be found by that. Your friend has to switch on \"Friends can find me\" under Account, or you send the invitation another way.")
            a.write(token, id, seal(JSONObject().put("from", s.handle.ifEmpty { me }).put("what", what).put("link", link).toString(), bytes(box)))
        }
    }

    /** What friends sent. Letters that cannot be opened are thrown away. */
    suspend fun check() {
        val s = settings.now()
        if (!s.accountReady || s.accountProblem || s.handle.isEmpty() && !s.findByEmail) { letters.value = emptyList(); return }
        val l = account.online { a, token -> a.letters(token) }
        letters.value = l.mapNotNull { (id, body) -> open(body)?.let { runCatching { JSONObject(it) }.getOrNull() }?.let { Letter(id, it.optString("from").take(60), it.optString("what").take(80), it.optString("link").take(400)) } }
    }

    suspend fun done(x: Letter) { account.online { a, token -> a.lettersRead(token, x.id) }; letters.value = letters.value.filter { it.id > x.id } }

    private fun lock(shared: ByteArray, once: ByteArray, to: ByteArray) = Hkdf.computeHkdf("HmacSha256", shared, once + to, "mizan letter".toByteArray(), 32)
    internal fun seal(plain: String, to: ByteArray): String {
        val once = X25519.generatePrivateKey(); val public = X25519.publicFromPrivate(once)
        return text(public + AesGcmJce(lock(X25519.computeSharedSecret(once, to), public, to)).encrypt(plain.toByteArray(), LETTER))
    }
    internal fun open(sealed: String): String? = runCatching {
        val raw = bytes(sealed); val once = raw.copyOf(32); val (private, public) = keys.box()
        AesGcmJce(lock(X25519.computeSharedSecret(private, once), once, public)).decrypt(raw.copyOfRange(32, raw.size), LETTER).decodeToString()
    }.getOrNull()

    private companion object { val HANDLE = Regex("[a-z0-9_.]{3,30}"); val LETTER = "mizan-letter".toByteArray() }
}
