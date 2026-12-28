package app.mizan.budget.family

import android.util.Base64
import app.mizan.core.data.FamilyAccess
import app.mizan.core.data.FamilyPacket
import app.mizan.core.math.FamilyRole
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Ed25519Sign
import com.google.crypto.tink.subtle.Ed25519Verify
import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import org.json.JSONArray
import org.json.JSONObject

/** One member's own keys. The public halves are shared, the private ones never leave the encrypted database. */
class MemberKeys(val sign: ByteArray, val signPublic: ByteArray, val box: ByteArray, val boxPublic: ByteArray) {
    /** Derived from the signing key, so nobody can claim another member's identity. */
    val id: String get() = FamilyCrypto.memberId(signPublic)

    companion object {
        fun create(): MemberKeys {
            val sign = Ed25519Sign.KeyPair.newKeyPair()
            val box = X25519.generatePrivateKey()
            return MemberKeys(sign.privateKey, sign.publicKey, box, X25519.publicFromPrivate(box))
        }
    }
}

/** Signing with Ed25519, sealing with AES-256-GCM, key hand-over with X25519. All of it from Google Tink. */
object FamilyCrypto {
    fun encode(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    fun decode(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    fun random(bytes: Int): ByteArray = ByteArray(bytes).also { SecureRandom().nextBytes(it) }
    fun hash(b: ByteArray): String = encode(MessageDigest.getInstance("SHA-256").digest(b))

    fun memberId(signPublic: ByteArray): String = "m" + hash(signPublic).take(22)
    fun familyId(founder: String): String = "f" + hash(founder.toByteArray()).take(22)

    private fun header(familyId: String, id: String, author: String, seq: Long, audience: String, keyId: String) = "mizan|$familyId|$id|$author|$seq|$audience|$keyId".toByteArray()

    fun seal(familyId: String, id: String, author: MemberKeys, seq: Long, audience: String, keyId: String, key: ByteArray, text: String): FamilyPacket =
        sign(familyId, id, author, seq, audience, keyId, encode(AesGcmJce(key).encrypt(text.toByteArray(), header(familyId, id, author.id, seq, audience, keyId))))

    /** Seals [text] so that only the holder of the private half of [recipient] can read it. */
    fun sealFor(familyId: String, id: String, author: MemberKeys, seq: Long, audience: String, recipient: ByteArray, text: String): FamilyPacket {
        val once = X25519.generatePrivateKey()
        val public = X25519.publicFromPrivate(once)
        val key = boxKey(X25519.computeSharedSecret(once, recipient), public, recipient)
        val body = public + AesGcmJce(key).encrypt(text.toByteArray(), header(familyId, id, author.id, seq, audience, BOX))
        return sign(familyId, id, author, seq, audience, BOX, encode(body))
    }

    private fun sign(familyId: String, id: String, author: MemberKeys, seq: Long, audience: String, keyId: String, body: String): FamilyPacket =
        FamilyPacket(id, familyId, author.id, seq, audience, keyId, body, encode(Ed25519Sign(author.sign).sign(header(familyId, id, author.id, seq, audience, keyId) + body.toByteArray())))

    /** Checks the signature and that the key really belongs to the author named in the packet. */
    fun isGenuine(p: FamilyPacket, signPublic: ByteArray): Boolean = try {
        memberId(signPublic) == p.author && Ed25519Verify(signPublic).verify(decode(p.signature), header(p.familyId, p.id, p.author, p.seq, p.audience, p.keyId) + p.body.toByteArray()).let { true }
    } catch (_: GeneralSecurityException) { false } catch (_: IllegalArgumentException) { false }

    fun open(p: FamilyPacket, key: ByteArray): String? = quietly { AesGcmJce(key).decrypt(decode(p.body), header(p.familyId, p.id, p.author, p.seq, p.audience, p.keyId)) }

    fun openBox(p: FamilyPacket, mine: MemberKeys): String? = quietly {
        val raw = decode(p.body)
        val public = raw.copyOf(32)
        AesGcmJce(boxKey(X25519.computeSharedSecret(mine.box, public), public, mine.boxPublic)).decrypt(raw.copyOfRange(32, raw.size), header(p.familyId, p.id, p.author, p.seq, p.audience, p.keyId))
    }

    private fun boxKey(shared: ByteArray, once: ByteArray, recipient: ByteArray) = Hkdf.computeHkdf("HmacSha256", shared, once + recipient, "mizan family box".toByteArray(), 32)
    private fun quietly(block: () -> ByteArray): String? = try { block().decodeToString() } catch (_: GeneralSecurityException) { null } catch (_: IllegalArgumentException) { null } catch (_: IndexOutOfBoundsException) { null }

    // ---- invitations

    /** The proof that somebody held an invitation. Its public half stands in the owner's signed event, so every phone can check it. */
    fun inviteSigner(linkKey: ByteArray): Ed25519Sign.KeyPair = Ed25519Sign.KeyPair.newKeyPairFromSeed(derive(linkKey, "mizan invite sign"))
    private fun greeting(familyId: String, invite: String, memberId: String, sign: String, box: String) = "mizan-hello|$familyId|$invite|$memberId|$sign|$box".toByteArray()
    fun prove(linkKey: ByteArray, familyId: String, invite: String, me: MemberKeys): String = encode(Ed25519Sign(inviteSigner(linkKey).privateKey).sign(greeting(familyId, invite, me.id, encode(me.signPublic), encode(me.boxPublic))))
    fun proven(proof: String, inviteKey: String, familyId: String, invite: String, memberId: String, sign: String, box: String): Boolean =
        try { Ed25519Verify(decode(inviteKey)).verify(decode(proof), greeting(familyId, invite, memberId, sign, box)); true } catch (_: GeneralSecurityException) { false } catch (_: IllegalArgumentException) { false }

    /** Locks the family keys so that only the QR code opens them. The server keeps the result and can do nothing with it. */
    fun wrap(linkKey: ByteArray, familyId: String, text: String): String = encode(AesGcmJce(derive(linkKey, "mizan invite wrap")).encrypt(text.toByteArray(), "mizan-invite|$familyId".toByteArray()))
    fun unwrap(linkKey: ByteArray, familyId: String, wrapped: String): String? = quietly { AesGcmJce(derive(linkKey, "mizan invite wrap")).decrypt(decode(wrapped), "mizan-invite|$familyId".toByteArray()) }

    /** A child's own key. The adults work it out from theirs, so nobody has to hand it over when a child joins. */
    fun childKey(adults: ByteArray, invite: String): ByteArray = derive(adults, "mizan child $invite")

    /** Brings a phone back that lost its sign-in at the server. Only this phone can make it. */
    fun phoneSecret(me: MemberKeys, familyId: String): String = encode(derive(me.sign, "mizan phone $familyId"))

    private fun derive(from: ByteArray, purpose: String): ByteArray = Hkdf.computeHkdf("HmacSha256", from, ByteArray(0), purpose.toByteArray(), 32)

    const val BOX = "box"
}

/** An invitation that is still open. [id] is the event the rest of the family knows it by. */
data class PendingInvite(val id: String, val token: String, val key: String, val role: FamilyRole, val expires: Long)

/** What this phone still has to say about itself after joining. */
data class Greeting(val invite: String, val name: String, val proof: String)

/** Everything secret about one family on this phone. Stored as one text inside the encrypted database. */
data class FamilySecrets(
    /** Usually only me. In the demo every pretend member lives here. */
    val members: Map<String, MemberKeys>,
    val founderSign: String,
    val founderBox: String,
    /** Family keys by id, for example `adults/2`. Old ones stay to read old events. */
    val keys: Map<String, String> = emptyMap(),
    val invites: List<PendingInvite> = emptyList(),
    /** Sign-in at the server. */
    val session: String = "{}",
    /** The server knows this family and this phone. */
    val linked: Boolean = false,
    val access: FamilyAccess = FamilyAccess.OPEN,
    val greeting: Greeting? = null,
) {
    /** The newest key for an audience. */
    fun current(audience: String): Pair<String, ByteArray>? = keys.keys.filter { it.substringBeforeLast('/') == audience }.maxByOrNull { it.substringAfterLast('/').toInt() }?.let { it to FamilyCrypto.decode(keys.getValue(it)) }

    fun withNewKey(audience: String): FamilySecrets = copy(keys = keys + ("$audience/${(current(audience)?.first?.substringAfterLast('/')?.toInt() ?: 0) + 1}" to FamilyCrypto.encode(FamilyCrypto.random(32))))

    fun toJson(): String = JSONObject().apply {
        put("members", JSONObject().also { o -> members.forEach { (id, k) -> o.put(id, JSONArray(listOf(k.sign, k.signPublic, k.box, k.boxPublic).map(FamilyCrypto::encode))) } })
        put("founderSign", founderSign); put("founderBox", founderBox); put("keys", JSONObject(keys as Map<*, *>)); put("session", JSONObject(session)); put("linked", linked); put("access", access.name)
        put("invites", JSONArray(invites.map { JSONObject().put("id", it.id).put("token", it.token).put("key", it.key).put("role", it.role.name).put("expires", it.expires) }))
        greeting?.let { put("greeting", JSONObject().put("invite", it.invite).put("name", it.name).put("proof", it.proof)) }
    }.toString()

    companion object {
        fun fromJson(text: String): FamilySecrets {
            val o = JSONObject(text)
            val m = o.getJSONObject("members")
            val k = o.getJSONObject("keys")
            val i = o.getJSONArray("invites")
            return FamilySecrets(
                m.keys().asSequence().associateWith { id -> m.getJSONArray(id).let { a -> List(4) { FamilyCrypto.decode(a.getString(it)) } }.let { MemberKeys(it[0], it[1], it[2], it[3]) } },
                o.getString("founderSign"), o.getString("founderBox"), k.keys().asSequence().associateWith { k.getString(it) },
                // Invitations of versions before 1.10 had no id. They cannot be used any more.
                List(i.length()) { n -> i.getJSONObject(n) }.filter { it.has("id") }.map { PendingInvite(it.getString("id"), it.getString("token"), it.getString("key"), FamilyRole.valueOf(it.getString("role")), it.getLong("expires")) },
                o.optJSONObject("session")?.toString() ?: "{}", o.optBoolean("linked"), FamilyAccess.entries.firstOrNull { it.name == o.optString("access") } ?: FamilyAccess.OPEN,
                o.optJSONObject("greeting")?.let { Greeting(it.getString("invite"), it.getString("name"), it.getString("proof")) },
            )
        }
    }
}

/** Packets as text, for the database and the server. */
object PacketText {
    fun toJson(p: FamilyPacket): JSONObject = JSONObject().put("id", p.id).put("family_id", p.familyId).put("author", p.author).put("seq", p.seq).put("audience", p.audience).put("key_id", p.keyId).put("body", p.body).put("signature", p.signature)
    fun fromJson(o: JSONObject) = FamilyPacket(o.getString("id"), o.getString("family_id"), o.getString("author"), o.getLong("seq"), o.getString("audience"), o.getString("key_id"), o.getString("body"), o.getString("signature"))
}
