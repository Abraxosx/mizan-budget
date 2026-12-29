package app.mizan.budget.family

import app.mizan.budget.account.AccountHttp
import app.mizan.budget.data.Clock
import app.mizan.budget.platform.SecureHttp
import app.mizan.core.data.FamilyPacket
import app.mizan.core.data.FamilyPage
import app.mizan.core.data.LedgerException
import app.mizan.core.math.FamilyRole
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The server itself is not ready: a key is missing in this build, or the project was not set up. Trying again does not help. */
class FamilySetupException(key: String) : LedgerException(key)

/** Two phones wrote the same number, which happens when a backup of one member is used on two phones. */
class SeqTakenException : IOException("seq taken")

/**
 * Carries encrypted packets over the internet. The rules in `docs/family.sql` check membership and role once more on the
 * server, which stores what it cannot read. The sign-in has no name and no address: the server learns a random number.
 *
 * [comeBack] is asked after a sign-in got lost. It tells the server who this phone was, with a secret only it has.
 */
class FamilyServer(
    address: String, private val http: AccountHttp, private var session: JSONObject,
    private val keepSession: suspend (JSONObject) -> Unit, private val comeBack: (suspend (FamilyServer) -> Unit)? = null,
) {
    val url = address.substringBefore('|')
    val key = address.substringAfter('|', "")

    init { if (address.isEmpty()) throw FamilySetupException(NO_KEYS) }

    /** A valid token, new if needed. */
    suspend fun token(): String {
        if (session.optLong("expires") > Clock.now() + 60_000) return session.getString("access")
        val refresh = session.optString("refresh")
        if (refresh.isNotEmpty()) try { return keep(auth("token?grant_type=refresh_token", JSONObject().put("refresh_token", refresh))) } catch (e: SecureHttp.HttpException) { if (e.code !in 400..403) throw e }
        val fresh = keep(auth("signup", JSONObject().put("data", JSONObject())))
        comeBack?.invoke(this)
        return fresh
    }

    private suspend fun keep(o: JSONObject): String {
        session = JSONObject().put("access", o.getString("access_token")).put("refresh", o.getString("refresh_token")).put("expires", Clock.now() + o.getLong("expires_in") * 1_000)
        keepSession(session)
        return session.getString("access")
    }

    private suspend fun auth(path: String, body: JSONObject): JSONObject = JSONObject(send("POST", "/auth/v1/$path", null, body.toString()))

    private suspend fun send(method: String, path: String, bearer: String?, body: String? = null, extra: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        try {
            http.send(method, url + path, buildMap { put("apikey", key); if (bearer != null) put("Authorization", "Bearer $bearer"); put("Content-Type", "application/json"); putAll(extra) }, body?.toByteArray()).decodeToString()
        } catch (e: SecureHttp.HttpException) { throw sentence(e) ?: e } catch (e: java.security.NoSuchAlgorithmException) { throw FamilySetupException("Family sync needs Android 10 or newer.") }
    }

    private suspend fun call(name: String, vararg args: Pair<String, Any>): String = send("POST", "/rest/v1/rpc/family_$name", token(), JSONObject().apply { args.forEach { (k, v) -> put("p_$k", v) } }.toString())

    suspend fun push(packets: List<FamilyPacket>) {
        if (packets.isEmpty()) return
        send("POST", "/rest/v1/family_packets?on_conflict=family_id,id", token(), JSONArray(packets.map(PacketText::toJson)).toString(), mapOf("Prefer" to "resolution=ignore-duplicates,return=minimal"))
    }

    suspend fun pull(familyId: String, after: Long): FamilyPage {
        val o = JSONObject(call("pull", "family" to familyId, "after" to after))
        val rows = o.getJSONArray("packets").let { a -> List(a.length()) { a.getJSONObject(it) } }
        return FamilyPage(if (o.isNull("role")) null else o.getString("role"), rows.map(PacketText::fromJson), rows.lastOrNull()?.getLong("n") ?: after)
    }

    suspend fun create(familyId: String, memberId: String, secret: String) { call("create", "family" to familyId, "member" to memberId, "secret" to secret) }
    suspend fun invite(familyId: String, token: String, role: FamilyRole, wrapped: String, expires: Long, uses: Int = 1) {
        val all = listOf<Pair<String, Any>>("family" to familyId, "hash" to hash(token), "role" to role.name, "wrapped" to wrapped, "expires" to expires)
        // A server that was set up before codes for many people existed still gives one that lets in one person.
        if (uses > 1) try { call("invite", *all.toTypedArray(), "uses" to uses); return } catch (e: FamilySetupException) { if (e.key != NO_TABLES) throw e }
        call("invite", *all.toTypedArray())
    }
    suspend fun revoke(familyId: String) { call("revoke", "family" to familyId) }
    /** The family keys, still locked. */
    suspend fun join(familyId: String, token: String, memberId: String, secret: String): Pair<FamilyRole, String> =
        JSONObject(call("join", "family" to familyId, "token" to token, "member" to memberId, "secret" to secret)).let { FamilyRole.valueOf(it.getString("role")) to it.getString("wrapped") }
    suspend fun reclaim(familyId: String, memberId: String, secret: String) { call("reclaim", "family" to familyId, "member" to memberId, "secret" to secret) }
    suspend fun setRole(familyId: String, memberId: String, role: FamilyRole) { call("set_role", "family" to familyId, "member" to memberId, "role" to role.name) }
    suspend fun remove(familyId: String, memberId: String) { call("remove", "family" to familyId, "member" to memberId) }
    suspend fun leave(familyId: String) { call("leave", "family" to familyId) }

    /** Where new packets are announced. */
    fun socketAddress(): String = url.replaceFirst("http", "ws") + "/realtime/v1/websocket?apikey=${URLEncoder.encode(key, "UTF-8")}&vsn=1.0.0"

    private fun hash(text: String) = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** What went wrong, in words for the person. Null when only trying again helps. */
    private fun sentence(e: SecureHttp.HttpException): Exception? = e.text.let { text ->
        when {
            "invite_expired" in text -> LedgerException("This invitation has run out. Ask for a new one.")
            "invite_used" in text -> LedgerException("This invitation was used already. Ask for a new one.")
            "invite_unknown" in text -> LedgerException("This invitation is not valid any more. Ask for a new one.")
            "family_full" in text -> LedgerException("This family is full.")
            "owner_only" in text -> LedgerException("Your role in the family does not allow this.")
            "too_many" in text -> LedgerException("That is too many. Try again later.")
            "anonymous_provider_disabled" in text || "anonymous sign-ins are disabled" in text.lowercase() -> FamilySetupException(NO_ANONYMOUS)
            "PGRST202" in text || "PGRST205" in text || "42P01" in text || "PGRST106" in text -> FamilySetupException(NO_TABLES)
            e.code == 401 && ("Invalid API key" in text || "No API key" in text) -> FamilySetupException(NO_KEYS)
            e.code == 409 && "seq" in text -> SeqTakenException()
            else -> null
        }
    }

    companion object {
        /** Address and public key as one text, for whoever uses a server of their own. */
        fun address(url: String, key: String): String = url.trim().trimEnd('/') + "|" + key.trim()
        fun check(address: String) {
            if (!Regex("https://[a-z0-9.-]+").matches(address.substringBefore('|')) || address.substringAfter('|', "").length < 20) throw LedgerException("Enter the project address and its public key.")
        }

        const val NO_KEYS = "This version of the app was built without a sync server. Whoever builds it sets MIZAN_ACCOUNT_URL and MIZAN_ACCOUNT_KEY."
        const val NO_ANONYMOUS = "The sync server is not ready: anonymous sign-ins are off. Turn them on in the Supabase project, under Authentication."
        const val NO_TABLES = "The sync server is not ready: the family tables are missing. Run docs/family.sql in the Supabase project."
    }
}
