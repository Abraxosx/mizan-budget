package app.mizan.budget

import app.mizan.budget.account.AccountHttp
import app.mizan.budget.data.Clock
import app.mizan.budget.platform.SecureHttp
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** The rules of docs/family.sql in memory. The job "account" runs the same tests against the real ones. */
class FakeFamilyServer : AccountHttp {
    private class Device(val member: String, var user: String, var role: String, val secret: String)
    private class Invite(val role: String, var wrapped: String, var expires: Long, var uses: Int = 1) { val members = LinkedHashSet<String>(); val usedBy: String? get() = members.lastOrNull(); val full: Boolean get() = members.size >= uses }
    private class Family { val devices = ArrayList<Device>(); val invites = HashMap<String, Invite>(); val packets = ArrayList<JSONObject>() }
    private val tokens = HashMap<String, String>()
    private val families = HashMap<String, Family>()
    /** Everything the server ever got to see. */
    val seen = StringBuilder()
    var offline = false
    var anonymous = true
    var tables = true
    /** The next answer gets lost after the server did its work. */
    var loseAnswer = false
    val people get() = families.values.sumOf { it.devices.size }

    fun forgetSignIns() = tokens.clear()
    fun expireInvites() = families.values.forEach { f -> f.invites.values.forEach { it.expires = 1 } }

    private fun fail(code: Int, text: String): Nothing = throw SecureHttp.HttpException(code, """{"message":"$text"}""")
    private fun hash(t: String) = MessageDigest.getInstance("SHA-256").digest(t.toByteArray()).joinToString("") { "%02x".format(it) }

    @Synchronized
    override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): ByteArray {
        if (offline) throw IOException("no network")
        val text = body?.decodeToString().orEmpty()
        seen.append(url).append('\n').append(text).append('\n')
        val answer = answer(url.substringAfter("example"), headers["Authorization"]?.removePrefix("Bearer "), text)
        if (loseAnswer) { loseAnswer = false; throw IOException("connection reset") }
        return answer.toByteArray()
    }

    private fun session(user: String): String {
        val (a, r) = UUID.randomUUID().toString() to UUID.randomUUID().toString()
        tokens[a] = user; tokens[r] = user
        return JSONObject().put("access_token", a).put("refresh_token", r).put("expires_in", 3_600).toString()
    }

    private fun answer(path: String, token: String?, text: String): String {
        if (path.startsWith("/auth/v1/signup")) return if (anonymous) session(UUID.randomUUID().toString()) else fail(422, "Anonymous sign-ins are disabled")
        if (path.startsWith("/auth/v1/token")) return session(tokens[JSONObject(text).getString("refresh_token")] ?: fail(400, "refresh_token_not_found"))
        val user = tokens[token] ?: fail(401, "bad_jwt")
        if (!tables) fail(404, "PGRST202")
        if (path.startsWith("/rest/v1/family_packets")) {
            val all = JSONArray(text).let { a -> List(a.length()) { a.getJSONObject(it) } }
            for (p in all) {
                val f = families[p.getString("family_id")] ?: fail(403, "row-level security"); val d = f.devices.firstOrNull { it.user == user }
                val to = p.getString("audience")
                val may = d != null && d.member == p.getString("author") && when (d.role) { "OWNER" -> true; "ADULT" -> to == "all" || to == "adults" || to.startsWith("child:"); "CHILD" -> to == "all" || to == "child:${d.member}"; else -> false }
                if (!may) fail(403, "row-level security")
                if (f.packets.any { it.getString("id") == p.getString("id") }) continue
                if (f.packets.any { it.getString("author") == p.getString("author") && it.getLong("seq") == p.getLong("seq") }) fail(409, "family_packets_family_id_author_seq_key")
                f.packets += p.put("n", f.packets.size + 1L)
            }
            return ""
        }
        val a = JSONObject(text); val id = a.getString("p_family"); val f = families[id]
        val me = f?.devices?.firstOrNull { it.user == user }
        fun owner() { if (me?.role != "OWNER") fail(400, "owner_only") }
        fun secret() = hash(a.getString("p_secret"))
        when (path.substringAfter("family_")) {
            "create" -> if (f == null) families[id] = Family().also { it.devices += Device(a.getString("p_member"), user, "OWNER", secret()) } else (f.devices.firstOrNull { it.role == "OWNER" && it.member == a.getString("p_member") && it.secret == secret() } ?: fail(400, "family_taken")).user = user
            "invite" -> { owner(); f!!.invites.getOrPut(a.getString("p_hash")) { Invite(a.getString("p_role"), a.getString("p_wrapped"), a.getLong("p_expires"), a.optInt("p_uses", 1)) } }
            "revoke" -> { owner(); f!!.invites.values.filter { !it.full }.forEach { it.expires = 0; it.wrapped = "" } }
            "join" -> {
                val i = f?.invites?.get(hash(a.getString("p_token"))) ?: fail(400, "invite_unknown"); val member = a.getString("p_member")
                if (member in i.members || i.full) (f.devices.firstOrNull { it.member == member && member in i.members && it.role != "REMOVED" && it.secret == secret() } ?: fail(400, "invite_used")).user = user
                else { if (i.expires < Clock.now()) fail(400, "invite_expired"); f.devices += Device(member, user, i.role, secret()); i.members += member }
                return JSONObject().put("role", i.role).put("wrapped", i.wrapped).toString()
            }
            "reclaim" -> f?.devices?.firstOrNull { it.member == a.getString("p_member") && it.secret == secret() }?.user = user
            "set_role" -> { owner(); f!!.devices.first { it.member == a.getString("p_member") }.role = a.getString("p_role") }
            "remove" -> { owner(); f!!.devices.first { it.member == a.getString("p_member") }.role = "REMOVED" }
            "leave" -> if (me?.role == "OWNER") families.remove(id) else me?.role = "REMOVED"
            "pull" -> {
                val rows = f?.packets.orEmpty().filter { p ->
                    val to = p.getString("audience")
                    p.getLong("n") > a.getLong("p_after") && when (me?.role) { "OWNER" -> true; "ADULT" -> !to.startsWith("keys:") || to == "keys:${me.member}"; "CHILD" -> to in listOf("all", "child:${me.member}", "keys:${me.member}"); else -> false }
                }.take(500)
                return JSONObject().put("role", me?.role ?: JSONObject.NULL).put("packets", JSONArray(rows)).toString()
            }
            else -> fail(404, "PGRST202")
        }
        return ""
    }
}
