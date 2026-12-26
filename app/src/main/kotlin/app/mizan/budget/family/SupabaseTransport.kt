package app.mizan.budget.family

import app.mizan.budget.data.Clock
import app.mizan.budget.platform.SecureHttp
import app.mizan.core.data.FamilyPacket
import app.mizan.core.data.FamilyPage
import app.mizan.core.data.FamilyTransport
import app.mizan.core.data.LedgerException
import app.mizan.core.math.FamilyRole
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Carries encrypted packets through the family's own free Supabase project. The rules in `docs/supabase.sql` check
 * membership and role once more on the server. It stores what it cannot read.
 */
class SupabaseTransport(service: String, private var session: JSONObject, private val keepSession: suspend (JSONObject) -> Unit) : FamilyTransport {
    private val url = service.substringBefore('|')
    private val key = service.substringAfter('|')

    /** An anonymous sign-in: the service learns a random number, no name and no address. */
    private suspend fun token(): String {
        if (session.optLong("expires") > Clock.now() + 60_000) return session.getString("access")
        val refresh = session.optString("refresh")
        val o = try {
            if (refresh.isNotEmpty()) auth("token?grant_type=refresh_token", JSONObject().put("refresh_token", refresh)) else auth("signup", JSONObject())
        } catch (e: SecureHttp.HttpException) {
            // Never sign up a second time: that would be a different person for the service.
            throw LedgerException(if (e.code == 422 || e.code == 400) "The sync service refused the sign-in. Turn on anonymous sign-ins in the Supabase project." else "The sync service could not be reached.")
        }
        session = JSONObject().put("access", o.getString("access_token")).put("refresh", o.getString("refresh_token")).put("expires", Clock.now() + o.getLong("expires_in") * 1_000)
        keepSession(session)
        return session.getString("access")
    }

    private fun auth(path: String, body: JSONObject): JSONObject = JSONObject(send("POST", "/auth/v1/$path", key, body.toString()))

    private fun send(method: String, path: String, bearer: String, body: String? = null, extra: Map<String, String> = emptyMap()): String =
        SecureHttp.request(method, url + path, mapOf("apikey" to key, "Authorization" to "Bearer $bearer", "Content-Type" to "application/json") + extra, body?.let { text -> { it.write(text.toByteArray()) } }) { it.readBytes().decodeToString() }

    private suspend fun call(name: String, vararg args: Pair<String, Any>) = withContext(Dispatchers.IO) {
        send("POST", "/rest/v1/rpc/$name", token(), JSONObject().apply { args.forEach { (k, v) -> put(k, v) } }.toString())
        Unit
    }

    override suspend fun push(packets: List<FamilyPacket>) = withContext(Dispatchers.IO) {
        send("POST", "/rest/v1/family_packets?on_conflict=id", token(), JSONArray(packets.map(PacketText::toJson)).toString(), mapOf("Prefer" to "resolution=ignore-duplicates,return=minimal"))
        Unit
    }

    override suspend fun pull(familyId: String, after: Long): FamilyPage = withContext(Dispatchers.IO) {
        val a = JSONArray(send("GET", "/rest/v1/family_packets?select=*&family_id=eq.${URLEncoder.encode(familyId, "UTF-8")}&n=gt.$after&order=n&limit=500", token()))
        val rows = List(a.length()) { a.getJSONObject(it) }
        FamilyPage(rows.map(PacketText::fromJson), rows.lastOrNull()?.getLong("n") ?: after)
    }

    suspend fun createFamily(familyId: String, memberId: String) = call("create_family", "p_family" to familyId, "p_member" to memberId)
    suspend fun addInvite(familyId: String, hash: String, expires: Long) = call("add_invite", "p_family" to familyId, "p_hash" to hash, "p_expires" to expires)
    suspend fun requestJoin(familyId: String, hash: String, memberId: String) = call("request_join", "p_family" to familyId, "p_hash" to hash, "p_member" to memberId)
    suspend fun admit(familyId: String, memberId: String, role: FamilyRole) = call("admit_member", "p_family" to familyId, "p_member" to memberId, "p_role" to role.name)
    suspend fun expel(familyId: String, memberId: String) = call("expel_member", "p_family" to familyId, "p_member" to memberId)

    companion object {
        fun address(url: String, key: String): String = url.trim().trimEnd('/') + "|" + key.trim()
        fun check(address: String) {
            val url = address.substringBefore('|')
            if (!Regex("https://[a-z0-9.-]+").matches(url) || address.substringAfter('|', "").length < 20) throw LedgerException("Enter the project address and its public key.")
        }
    }
}
