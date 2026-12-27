package app.mizan.budget.account

import android.content.Context
import android.net.Uri
import app.mizan.budget.BuildConfig
import app.mizan.budget.backup.BackupManager
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.platform.SecureHttp
import app.mizan.budget.security.KeystoreCipher
import app.mizan.budget.security.Sealer
import app.mizan.core.data.LedgerException
import app.mizan.core.parsing.Numerals
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The optional account. It keeps encrypted copies of the ledger, so logging in on another phone brings everything back.
 * Copies are not merged: loading one replaces what is on the phone, after a safety copy.
 */
class AccountRepository(
    context: Context,
    private val settings: SettingsStore,
    private val backup: BackupManager,
    private val http: AccountHttp = AccountHttp.SECURE,
    private val cipher: Sealer = KeystoreCipher(KeystoreCipher.FILES),
    private val iterations: Int = app.mizan.budget.security.PasswordHash.BACKUP_ITERATIONS,
) {
    /** What this phone remembers, sealed with a key that never leaves it. An empty [data] means the backup password is still missing. */
    private data class Saved(val service: String, val user: String, val email: String, val access: String, val refresh: String, val expires: Long, val secret: String, val data: String)

    private val file = File(context.noBackupFilesDir, "account.key")
    private val waiting = File(context.noBackupFilesDir, "account.login")
    private val one = Mutex()

    /** The link the browser came back with after a Google login. */
    val arrived = MutableStateFlow<Uri?>(null)

    private fun load(): Saved? = runCatching { if (!file.exists()) null else JSONObject(String(cipher.decrypt(file.readBytes()))).run { Saved(getString("service"), getString("user"), getString("email"), getString("access"), getString("refresh"), getLong("expires"), getString("secret"), getString("data")) } }.getOrNull()

    private fun save(s: Saved): Saved = s.also {
        val o = JSONObject().put("service", s.service).put("user", s.user).put("email", s.email).put("access", s.access).put("refresh", s.refresh).put("expires", s.expires).put("secret", s.secret).put("data", s.data)
        val next = File(file.path + ".new")
        next.writeBytes(cipher.encrypt(o.toString().toByteArray()))
        if (!next.renameTo(file)) { file.writeBytes(next.readBytes()); next.delete() }
    }

    private fun Saved.with(s: AccountSession) = copy(user = s.userId, email = s.email.ifEmpty { email }, access = s.access, refresh = s.refresh, expires = Clock.now() + s.expiresIn * 1_000)
    private fun service(address: String) = AccountService(address, http)
    private suspend fun address(): String = address(settings.now()).ifEmpty { throw LedgerException("Enter the address and the public key of the account server first.") }

    suspend fun signUp(email: String, password: String) = enter(email, password) { s, mail, keys -> s.signUp(mail, keys.secret) }
    suspend fun logIn(email: String, password: String) = enter(email, password) { s, mail, keys -> s.logIn(mail, keys.secret) }

    private suspend fun enter(typed: String, password: String, how: (AccountService, String, AccountKeys) -> AccountSession) = one.withLock { withContext(Dispatchers.IO) {
        val email = typed.trim().lowercase()
        if (!EMAIL.matches(email)) throw LedgerException("Enter a valid email address.")
        if (password.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val address = address()
        val keys = AccountKeys.of(email, password, iterations)
        val session = how(service(address), email, keys)
        save(Saved(address, "", email, "", "", 0, keys.secret, keys.data).with(session))
        settings.update { it.copy(accountEmail = email, accountReady = true, accountSeparate = false, accountProblem = false, lastAccountBackupAt = 0) }
    } }

    /** Asks for a code and returns the address of the bot that brings it. Telegram carries it, because every SMS costs money. */
    suspend fun sendCode(typed: String): String = withContext(Dispatchers.IO) {
        val number = phone(typed)
        val s = service(address())
        val bot = s.phoneBot() ?: throw LedgerException(AccountService.NO_PHONE)
        s.sendCode(number)
        "https://t.me/$bot?start=login"
    }

    suspend fun checkCode(typed: String, code: String) = one.withLock { withContext(Dispatchers.IO) {
        val address = address()
        val number = phone(typed)
        proven(address, service(address).checkCode(number, code.trim()), number)
    } }

    /** The page to open in the browser. Google's own page asks for the Google password, this app never sees it. */
    suspend fun googlePage(): String = withContext(Dispatchers.IO) {
        val address = address()
        val s = service(address)
        if (!s.hasGoogle()) throw LedgerException("Google login is not turned on for this account server yet.")
        val verifier = AccountKeys.verifier()
        waiting.writeBytes(cipher.encrypt(JSONObject().put("service", address).put("verifier", verifier).toString().toByteArray()))
        s.googlePage(AccountKeys.challenge(verifier))
    }

    /** Google proves who somebody is but gives no password to encrypt with, so that one is asked for separately. */
    suspend fun finishGoogle(link: Uri) = one.withLock { withContext(Dispatchers.IO) {
        val code = link.getQueryParameter("code")
        val started = runCatching { JSONObject(String(cipher.decrypt(waiting.readBytes()))) }.getOrNull()
        waiting.delete()
        if (code.isNullOrEmpty() || started == null) throw LedgerException("The Google login was not finished. Try again.")
        val address = started.getString("service")
        val session = service(address).exchange(code, started.getString("verifier"))
        proven(address, session, "Google")
    } }

    /** Google or the phone number shows who somebody is, but there is no password to encrypt with yet. */
    private suspend fun proven(address: String, session: AccountSession, name: String) {
        // The same person logging in again on this phone keeps the backup password.
        val known = load()?.takeIf { it.user == session.userId && it.service == address }
        val saved = save(Saved(address, "", "", "", "", 0, known?.secret.orEmpty(), known?.data.orEmpty()).with(session))
        settings.update { it.copy(accountEmail = saved.email.ifEmpty { name }, accountReady = saved.data.isNotEmpty(), accountSeparate = true, accountProblem = false, lastAccountBackupAt = 0) }
    }

    /** After Google or a phone number: chooses the backup password, or enters it when copies are there already. */
    suspend fun setPassword(password: String) = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (password.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val keys = AccountKeys.of(a.email, password, iterations)
        val newest = service(a.service).copies(token(a), a.user).firstOrNull()
        if (newest != null && newest.keyId != keys.id) throw LedgerException("This is not the password your copies were saved with.")
        save((load() ?: a).copy(data = keys.data))
        settings.update { it.copy(accountReady = true, accountProblem = false) }
    } }

    suspend fun copies(): List<AccountCopy> = one.withLock { withContext(Dispatchers.IO) { val a = saved(); service(a.service).copies(token(a), a.user) } }

    suspend fun backUp() = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (a.data.isEmpty()) throw LedgerException("Enter your backup password first.")
        val token = token(a)
        val s = service(a.service)
        val keyId = AccountKeys.keyId(a.data)
        val there = s.copies(token, a.user)
        // Another phone changed the password. Going on would leave copies the new password cannot open.
        if (there.isNotEmpty() && there.first().keyId != keyId) { settings.update { it.copy(accountProblem = true) }; throw LedgerException(CHANGED) }
        val phone = settings.phoneId()
        val at = Clock.now()
        s.upload(token, a.user, AccountService.name(at, keyId, phone), pack(a.data))
        s.delete(token, a.user, there.filter { it.phone == phone }.drop(KEEP - 1).map { it.name })
        settings.update { it.copy(lastAccountBackupAt = at, accountProblem = false) }
    } }

    /** Photos are left out when the copy would not fit. Entries always come first. */
    private suspend fun pack(key: String): ByteArray {
        val whole = ByteArrayOutputStream().also { backup.export(it, key) }
        if (whole.size() <= LARGEST) return whole.toByteArray()
        return ByteArrayOutputStream().also { backup.export(it, key, withReceipts = false) }.toByteArray()
    }

    suspend fun restore(copy: AccountCopy): Int = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (copy.keyId != AccountKeys.keyId(a.data)) throw LedgerException("This copy was saved with another password.")
        backup.restore(ByteArrayInputStream(service(a.service).download(token(a), a.user, copy.name)), a.data)
    } }

    /** The copies are saved again under the new password before the old ones go, so there is never a moment without one. */
    suspend fun changePassword(old: String, new: String) = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (AccountKeys.of(a.email, old, iterations).data != a.data) throw LedgerException("The old password is wrong.")
        if (new.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val keys = AccountKeys.of(a.email, new, iterations)
        val token = token(a)
        val s = service(a.service)
        val before = s.copies(token, a.user)
        val at = Clock.now()
        val name = AccountService.name(at, keys.id, settings.phoneId())
        s.upload(token, a.user, name, pack(keys.data))
        if (a.secret.isNotEmpty()) try { s.changeSecret(token, keys.secret) } catch (e: LedgerException) { runCatching { s.delete(token, a.user, listOf(name)) }; throw e }
        save((load() ?: a).copy(data = keys.data, secret = if (a.secret.isEmpty()) "" else keys.secret))
        settings.update { it.copy(lastAccountBackupAt = at) }
        s.delete(token, a.user, before.map { it.name })
    } }

    suspend fun logOut() = one.withLock { withContext(Dispatchers.IO) {
        load()?.let { a -> runCatching { service(a.service).logOut(a.access) } }
        forget()
    } }

    /** Removes the copies and the account itself from the server. What is on the phone stays. */
    suspend fun deleteAccount() = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        val token = token(a)
        val s = service(a.service)
        while (true) { val l = s.copies(token, a.user); if (l.isEmpty()) break; s.delete(token, a.user, l.map { it.name }) }
        s.deleteAccount(token)
        forget()
    } }

    private suspend fun forget() {
        file.delete()
        waiting.delete()
        settings.update { it.copy(accountEmail = "", accountReady = false, accountSeparate = false, accountProblem = false, lastAccountBackupAt = 0) }
    }

    private fun saved(): Saved = load() ?: throw LedgerException("Log in again to go on.")

    /** A session lasts an hour and is renewed quietly. When that fails for good, the person has to log in again. */
    private suspend fun token(a: Saved): String {
        if (a.expires > Clock.now() + 60_000) return a.access
        val s = service(a.service)
        val session = try { s.refresh(a.refresh) } catch (e: SecureHttp.HttpException) {
            if (e.code !in 400..403) throw LedgerException(AccountService.OFFLINE)
            if (a.secret.isEmpty()) expired()
            try { s.logIn(a.email, a.secret) } catch (_: LedgerException) { expired() }
        } catch (e: IOException) { throw LedgerException(AccountService.OFFLINE) }
        return save(a.with(session)).access
    }

    private suspend fun expired(): Nothing { settings.update { it.copy(accountProblem = true) }; throw LedgerException("Log in again to go on.") }

    /** For the background: true when it is worth trying again soon. */
    suspend fun backUpQuietly(): Boolean = try { backUp(); false } catch (e: CancellationException) { throw e } catch (e: LedgerException) { e.key == AccountService.OFFLINE } catch (_: Exception) { false }

    companion object {
        const val SHORTEST = 8
        const val CHANGED = "The password of this account was changed on another phone. Log in again."
        private const val KEEP = 3
        private const val LARGEST = 45_000_000
        private val EMAIL = Regex("[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}")

        /** "0770…" is taken for an Iraqi number; every other country needs its code. */
        fun phone(typed: String): String {
            val text = Numerals.normalize(typed).filter { it.isDigit() || it == '+' }
            val digits = text.filter { it.isDigit() }
            val full = when {
                text.startsWith("+") -> digits
                digits.startsWith("00") -> digits.drop(2)
                digits.startsWith("07") && digits.length == 11 -> "964" + digits.drop(1)
                digits.startsWith("7") && digits.length == 10 -> "964$digits"
                digits.startsWith("964") -> digits
                else -> ""
            }.let { if (it.startsWith("9640")) "964" + it.drop(4) else it }
            if (full.length !in 8..15 || full.startsWith("0")) throw LedgerException("Enter the phone number with its country code, for example +964 770 123 4567.")
            return "+$full"
        }

        /** The server this app was built with, unless the person uses their own. */
        fun address(s: AppSettings): String = s.accountServer.ifEmpty { if (BuildConfig.ACCOUNT_URL.isEmpty() || BuildConfig.ACCOUNT_KEY.isEmpty()) "" else BuildConfig.ACCOUNT_URL.trimEnd('/') + "|" + BuildConfig.ACCOUNT_KEY }
        val builtIn: Boolean get() = BuildConfig.ACCOUNT_URL.isNotEmpty() && BuildConfig.ACCOUNT_KEY.isNotEmpty()
    }
}
