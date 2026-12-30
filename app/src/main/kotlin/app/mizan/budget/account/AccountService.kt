package app.mizan.budget.account

import app.mizan.budget.platform.SecureHttp
import app.mizan.core.data.LedgerException
import java.io.IOException
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/** One request. Swapped in tests for a plain connection to a service on the same machine. */
fun interface AccountHttp {
    fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): ByteArray

    companion object {
        val SECURE = AccountHttp { method, url, headers, body -> SecureHttp.request(method, url, headers, body?.let { b -> { it.write(b) } }) { it.readBytes() } }
    }
}

/** [mailLogin] is true when a password of its own opens this account, and not only Google or a phone number. */
data class AccountSession(val userId: String, val email: String, val access: String, val refresh: String, val expiresIn: Long, val mailLogin: Boolean = false)

/** [name] is "time-key-phone.bak". The key part tells which password opens it, without giving anything about the password away. */
data class AccountCopy(val name: String, val at: Long, val keyId: String, val phone: String, val size: Long)

/** Talks to the sign-in and the storage of a Supabase project. It only ever sees what [AccountKeys] made of the password. */
class AccountService(address: String, private val http: AccountHttp = AccountHttp.SECURE) {
    private val url = address.substringBefore('|')
    private val key = address.substringAfter('|')

    private fun call(method: String, path: String, token: String? = null, body: ByteArray? = null, type: String = "application/json"): ByteArray =
        http.send(method, url + path, buildMap { put("apikey", key); if (token != null) put("Authorization", "Bearer $token"); if (body != null) put("Content-Type", type) }, body)

    private fun json(method: String, path: String, token: String? = null, body: JSONObject? = null): JSONObject =
        JSONObject(call(method, path, token, body?.toString()?.toByteArray()).decodeToString().ifBlank { "{}" })

    private fun session(o: JSONObject): AccountSession = o.getJSONObject("user").let { AccountSession(it.getString("id"), it.optString("email").ifEmpty { it.optString("phone").let { p -> if (p.isEmpty()) "" else "+" + p.removePrefix("+") } }, o.getString("access_token"), o.getString("refresh_token"), o.getLong("expires_in"), it.optJSONObject("app_metadata")?.optJSONArray("providers")?.let { a -> (0 until a.length()).any { i -> a.getString(i) == "email" } } == true) }

    private inline fun <T> explain(block: () -> T): T = try { block() } catch (e: SecureHttp.HttpException) { throw LedgerException(sentence(e)) } catch (e: IOException) { throw LedgerException(OFFLINE) }

    fun signUp(email: String, secret: String): AccountSession = explain {
        val o = json("POST", "/auth/v1/signup", body = JSONObject().put("email", email).put("password", secret))
        if (!o.has("access_token")) throw LedgerException("This account server asks to confirm the email address first. Turn off Confirm email in the Supabase project.")
        session(o)
    }

    fun logIn(email: String, secret: String): AccountSession = explain { session(json("POST", "/auth/v1/token?grant_type=password", body = JSONObject().put("email", email).put("password", secret))) }

    /** The second half of the Google login. Without the [verifier] kept on this phone, the code from the link is worth nothing. */
    fun exchange(code: String, verifier: String): AccountSession = explain { session(json("POST", "/auth/v1/token?grant_type=pkce", body = JSONObject().put("auth_code", code).put("code_verifier", verifier))) }

    /** Not explained, because the caller has to tell "expired" from "no connection". */
    fun refresh(token: String): AccountSession = session(json("POST", "/auth/v1/token?grant_type=refresh_token", body = JSONObject().put("refresh_token", token)))

    fun hasGoogle(): Boolean = explain { json("GET", "/auth/v1/settings").optJSONObject("external")?.optBoolean("google") == true }

    fun googlePage(challenge: String): String = "$url/auth/v1/authorize?provider=google&redirect_to=${URLEncoder.encode(RETURN, "UTF-8")}&code_challenge=$challenge&code_challenge_method=s256"

    /** Sends the link for a new password. The server answers the same for an address it does not know. */
    fun resetMail(email: String, challenge: String) { explain { call("POST", "/auth/v1/recover?redirect_to=${URLEncoder.encode(RETURN, "UTF-8")}", body = JSONObject().put("email", email).put("code_challenge", challenge).put("code_challenge_method", "s256").toString().toByteArray()) } }

    // ---- the secret of the email slot, see docs/recovery.sql

    fun recoveryPut(token: String, keyId: String, secret: String) { explain { call("POST", "/rest/v1/rpc/recovery_put", token, JSONObject().put("p_key_id", keyId).put("p_secret", secret).toString().toByteArray()) } }
    /** Null when there is none. Refused with [VERIFY] when the last proof of who it is was too long ago. */
    fun recoveryGet(token: String, keyId: String): String? = explain { call("POST", "/rest/v1/rpc/recovery_get", token, JSONObject().put("p_key_id", keyId).toString().toByteArray()).decodeToString().trim().trim('"').takeIf { it.isNotEmpty() && it != "null" } }
    fun recoveryReady(token: String, keyId: String): Boolean = explain { call("POST", "/rest/v1/rpc/recovery_ready", token, JSONObject().put("p_key_id", keyId).toString().toByteArray()).decodeToString().trim() == "true" }
    fun recoveryDrop(token: String, keyId: String?) { explain { call("POST", "/rest/v1/rpc/recovery_drop", token, JSONObject().put("p_key_id", keyId ?: JSONObject.NULL).toString().toByteArray()) } }

    /** The Telegram bot that brings the codes, or null when this server has no login by phone number. */
    fun phoneBot(): String? = try { call("POST", "/rest/v1/rpc/mizan_phone_bot", body = "{}".toByteArray()).decodeToString().trim().trim('"').takeIf { BOT.matches(it) && it != "null" } }
    catch (e: SecureHttp.HttpException) { if (e.code == 404) null else throw LedgerException(sentence(e)) } catch (e: IOException) { throw LedgerException(OFFLINE) }

    fun sendCode(phone: String) { explain { call("POST", "/auth/v1/otp", body = JSONObject().put("phone", phone).put("create_user", true).toString().toByteArray()) } }
    fun checkCode(phone: String, code: String): AccountSession = explain { session(json("POST", "/auth/v1/verify", body = JSONObject().put("type", "sms").put("phone", phone).put("token", code))) }

    fun changeSecret(token: String, secret: String) { explain { json("PUT", "/auth/v1/user", token, JSONObject().put("password", secret)) } }

    /** Ends this phone's session only. */
    fun logOut(token: String) { call("POST", "/auth/v1/logout?scope=local", token) }

    fun copies(token: String, userId: String): List<AccountCopy> = explain {
        val body = JSONObject().put("prefix", userId).put("limit", 100).put("sortBy", JSONObject().put("column", "name").put("order", "desc"))
        val a = JSONArray(call("POST", "/storage/v1/object/list/$BUCKET", token, body.toString().toByteArray()).decodeToString())
        List(a.length()) { a.getJSONObject(it) }.mapNotNull { o ->
            read(o.getString("name"), o.optJSONObject("metadata")?.optLong("size") ?: 0)
        }.sortedByDescending { it.at }
    }

    fun upload(token: String, userId: String, name: String, bytes: ByteArray) { explain { call("POST", "/storage/v1/object/$BUCKET/$userId/$name", token, bytes, "application/octet-stream") } }
    fun download(token: String, userId: String, name: String): ByteArray = explain { call("GET", "/storage/v1/object/authenticated/$BUCKET/$userId/$name", token) }
    fun delete(token: String, userId: String, names: List<String>) {
        if (names.isNotEmpty()) explain { call("DELETE", "/storage/v1/object/$BUCKET", token, JSONObject().put("prefixes", JSONArray(names.map { "$userId/$it" })).toString().toByteArray()) }
    }

    // ---- photos, each one an object of its own that is written once

    fun photos(token: String, userId: String): Map<String, Long> = files(token, userId, "photos")
    /** Everything in a folder of the account, with its size. */
    fun files(token: String, userId: String, folder: String): Map<String, Long> = explain {
        val out = HashMap<String, Long>()
        while (true) {
            val body = JSONObject().put("prefix", "$userId/$folder").put("limit", 1_000).put("offset", out.size).put("sortBy", JSONObject().put("column", "name").put("order", "asc"))
            val a = JSONArray(call("POST", "/storage/v1/object/list/$BUCKET", token, body.toString().toByteArray()).decodeToString())
            for (i in 0 until a.length()) a.getJSONObject(i).let { o -> out[o.getString("name")] = o.optJSONObject("metadata")?.optLong("size") ?: 0L }
            if (a.length() < 1_000) break
        }
        out
    }
    /** A second one on the server itself, nothing goes over the phone. One that is there already is fine. */
    fun copy(token: String, userId: String, from: String, to: String) { explain { try { call("POST", "/storage/v1/object/copy", token, JSONObject().put("bucketId", BUCKET).put("sourceKey", "$userId/$from").put("destinationKey", "$userId/$to").toString().toByteArray()) } catch (e: SecureHttp.HttpException) { if (e.code != 409 && "Duplicate" !in e.text && "already exists" !in e.text) throw e } } }
    fun uploadPhoto(token: String, userId: String, name: String, bytes: ByteArray) { explain { try { call("POST", "/storage/v1/object/$BUCKET/$userId/photos/$name", token, bytes, "application/octet-stream") } catch (e: SecureHttp.HttpException) { if (e.code != 409 && "Duplicate" !in e.text) throw e } } }
    fun downloadPhoto(token: String, userId: String, name: String): ByteArray = download(token, userId, "photos/$name")
    fun deletePhotos(token: String, userId: String, names: Collection<String>) = names.chunked(200).forEach { l -> delete(token, userId, l.map { "photos/$it" }) }

    // ---- finding friends, see docs/people.sql

    fun publish(token: String, handle: String, byEmail: Boolean, box: String) { explain { call("POST", "/rest/v1/rpc/people_publish", token, JSONObject().put("p_handle", handle).put("p_by_email", byEmail).put("p_box", box).toString().toByteArray()) } }
    /** Who it is and the key for a letter, or null when nobody wants to be found by that. */
    fun find(token: String, who: String): Pair<String, String>? = explain {
        val text = call("POST", "/rest/v1/rpc/people_find", token, JSONObject().put("p_who", who).toString().toByteArray()).decodeToString().trim()
        if (text.isEmpty() || text == "null") null else JSONObject(text).let { it.getString("id") to it.getString("box") }
    }
    fun write(token: String, to: String, body: String) { explain { call("POST", "/rest/v1/rpc/people_send", token, JSONObject().put("p_to", to).put("p_body", body).toString().toByteArray()) } }
    fun letters(token: String): List<Pair<Long, String>> = explain { JSONArray(call("POST", "/rest/v1/rpc/people_letters", token, "{}".toByteArray()).decodeToString()).let { a -> List(a.length()) { a.getJSONObject(it).let { o -> o.getLong("id") to o.getString("body") } } } }
    fun lettersRead(token: String, until: Long) { explain { call("POST", "/rest/v1/rpc/people_read", token, JSONObject().put("p_until", until).toString().toByteArray()) } }

    fun deleteAccount(token: String) { explain { call("POST", "/rest/v1/rpc/delete_account", token, "{}".toByteArray()) } }

    companion object {
        const val RETURN = "mizan://login"
        const val OFFLINE = "The account server could not be reached. Check your internet connection and try again."
        const val SAME = "Choose a password that is different from the old one."
        const val VERIFY = "Show again that it is you: log in with Google, or tap the link in a new email."
        const val NO_RECOVERY = "Email recovery is not set up on this account server yet."
        const val NO_PEOPLE = "Finding friends is not set up on this account server yet. Send the invitation instead."
        const val NO_PHONE = "Phone login is not turned on for this account server yet."
        private const val BUCKET = "backups"
        private val BOT = Regex("[A-Za-z0-9_]{4,40}")
        private val NAME = Regex("([0-9]{13})-([0-9a-f]{12})-([0-9a-f]{8})\\.bak")

        fun name(at: Long, keyId: String, phone: String) = "$at-$keyId-$phone.bak"
        fun read(name: String, size: Long): AccountCopy? = NAME.matchEntire(name)?.let { m -> AccountCopy(name, m.groupValues[1].toLong(), m.groupValues[2], m.groupValues[3], size) }

        /** The answers of the service differ between versions, so the code decides first and the text only helps. */
        private fun sentence(e: SecureHttp.HttpException): String = e.text.lowercase().let { text ->
            when {
                e.code == 429 && "email" !in text -> "Too many attempts. Wait a moment and try again."
                "handle_taken" in text -> "Somebody else has this name already. Choose another one."
                "too_many_looks" in text || "too_many_letters" in text -> "That is too many. Try again later."
                "verify_first" in text -> VERIFY
                "pgrst202" in text && "recovery_" in text -> NO_RECOVERY
                "pgrst202" in text -> NO_PEOPLE
                "email_address_not_authorized" in text || "not authorized" in text && "email" in text -> "This account server cannot send emails to this address yet. Log in with Google instead, or use your recovery code."
                "over_email_send_rate_limit" in text || "email rate limit" in text -> "The server has sent too many emails this hour. Try again later, or log in with Google instead."
                "phone_provider_disabled" in text || "unsupported phone" in text -> NO_PHONE
                "otp_expired" in text || "otp_disabled" in text || "token has expired or is invalid" in text -> "This code is wrong or too old. Ask for a new one."
                "already" in text -> "There is already an account with this email. Log in instead."
                "email_not_confirmed" in text || "not confirmed" in text -> "This account server asks to confirm the email address first. Turn off Confirm email in the Supabase project."
                "email_address_invalid" in text || "validate email" in text || "invalid format" in text -> "Enter a valid email address."
                "invalid_credentials" in text || "invalid login" in text -> "Wrong email or password."
                "same_password" in text -> SAME
                "signup_disabled" in text || "signups not allowed" in text -> "This account server does not accept new accounts."
                "flow_state" in text || "code verifier" in text || "code challenge" in text -> "The Google login was not finished. Try again."
                e.code == 429 -> "Too many attempts. Wait a moment and try again."
                e.code == 413 -> "The copy is too large for the account."
                e.code == 401 -> "Log in again to go on."
                else -> "The account server refused the request. Check that it was set up as described."
            }
        }
    }
}
