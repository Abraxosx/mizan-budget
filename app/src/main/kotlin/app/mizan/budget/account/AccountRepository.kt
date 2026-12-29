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
import app.mizan.core.data.LedgerSync
import app.mizan.core.parsing.Numerals
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** What is happening between this phone and the account. */
sealed interface CloudState {
    data object Idle : CloudState
    data object Saving : CloudState
    /** Somebody came back. [photos] of [all] photos are here. */
    data class Restoring(val photos: Int, val all: Int) : CloudState
}

/**
 * The optional account. It keeps encrypted copies of the ledger, so logging in on another phone brings everything back. The entries
 * are one small file that goes up a moment after every change; every photo is a file of its own that goes up once.
 */
class AccountRepository(
    context: Context,
    private val settings: SettingsStore,
    private val backup: BackupManager,
    private val http: AccountHttp = AccountHttp.SECURE,
    private val cipher: Sealer = KeystoreCipher(KeystoreCipher.FILES),
    private val iterations: Int = app.mizan.budget.security.PasswordHash.BACKUP_ITERATIONS,
    private val keeper: KeyKeeper = KeyKeeper.None,
) {
    /** What this phone remembers, sealed with a key that never leaves it. An empty [data] means the backup password is still missing. */
    private data class Saved(val service: String, val user: String, val email: String, val access: String, val refresh: String, val expires: Long, val secret: String, val data: String)

    private val file = File(context.noBackupFilesDir, "account.key")
    private val waiting = File(context.noBackupFilesDir, "account.login")
    private val one = Mutex()
    private val met = MetCopies(File(context.noBackupFilesDir, "met"), cipher)

    private val now = MutableStateFlow<CloudState>(CloudState.Idle)
    val state: kotlinx.coroutines.flow.StateFlow<CloudState> = now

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
        met.clear()
        settings.update { it.copy(accountEmail = email, accountReady = true, accountSeparate = false, accountProblem = false, accountKeyHere = false, accountLoading = true, lastAccountBackupAt = 0) }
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
        var data = known?.data.orEmpty()
        // After a new installation the phone still knows the key, if Google services kept it. Only the one that opens the newest copy counts.
        if (data.isEmpty()) keeper.find(session.userId)?.let { key ->
            val newest = runCatching { service(address).copies(session.access, session.userId).firstOrNull() }.getOrNull()
            if (newest == null || newest.keyId == AccountKeys.keyId(key)) data = key
        }
        val saved = save(Saved(address, "", "", "", "", 0, known?.secret.orEmpty(), data).with(session))
        if (known == null) met.clear()
        settings.update { it.copy(accountEmail = saved.email.ifEmpty { name }, accountReady = data.isNotEmpty(), accountSeparate = true, accountProblem = false, accountKeyHere = known != null && it.accountKeyHere, accountLoading = data.isNotEmpty(), lastAccountBackupAt = 0) }
    }

    /** After Google or a phone number: chooses the backup password, or enters it when copies are there already. */
    suspend fun setPassword(password: String) = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (password.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val keys = AccountKeys.of(a.email, password, iterations)
        val newest = service(a.service).copies(token(a), a.user).firstOrNull()
        if (newest != null && newest.keyId != keys.id) throw LedgerException("This is not the password your copies were saved with.")
        save((load() ?: a).copy(data = keys.data))
        keeper.keep(a.user, keys.data)
        settings.update { it.copy(accountReady = true, accountProblem = false, accountKeyHere = false, accountLoading = true) }
    } }

    /**
     * Nobody has to invent a password after Google. The phone makes a key and Google services keep it for the next installation.
     * False when they cannot, because copies that nobody can open again would only look like safety.
     */
    suspend fun ownKey(): Boolean = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (service(a.service).copies(token(a), a.user).isNotEmpty()) throw LedgerException("Your account has copies already. Enter the password they were saved with.")
        val key = AccountKeys.verifier()
        if (!keeper.keep(a.user, key)) return@withContext false
        save((load() ?: a).copy(data = key))
        settings.update { it.copy(accountReady = true, accountProblem = false, accountKeyHere = true, accountLoading = false) }
        true
    } }

    /** The password is lost for good. The old copies go, and this phone starts new ones. */
    suspend fun startOver(password: String) {
        one.withLock { withContext(Dispatchers.IO) {
            val a = saved()
            if (password.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
            val token = token(a); val s = service(a.service)
            while (true) { val l = s.copies(token, a.user); if (l.isEmpty()) break; s.delete(token, a.user, l.map { it.name }) }
            s.deletePhotos(token, a.user, s.photos(token, a.user).keys)
        } }
        setPassword(password)
    }

    suspend fun copies(): List<AccountCopy> = one.withLock { withContext(Dispatchers.IO) { val a = saved(); service(a.service).copies(token(a), a.user) } }

    /** Saves now, whatever happened before. */
    suspend fun backUp() { meet(force = true) }

    /**
     * Brings this phone and the account together: takes over what another phone has changed and sends what is new here. Two phones
     * can be used at the same time. [send] false only looks whether there is something new. Returns whether this phone changed.
     */
    suspend fun meet(send: Boolean = true, force: Boolean = false): Boolean = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (a.data.isEmpty()) throw LedgerException("Enter your backup password first.")
        val token = token(a)
        val s = service(a.service)
        val keyId = AccountKeys.keyId(a.data)
        val phone = settings.phoneId()
        var changed = false
        try {
            // Another phone may save in the very same moment. Then both are brought together once more.
            for (round in 1..4) {
                val there = s.copies(token, a.user)
                // Another phone changed the password. Going on would leave copies the new password cannot open.
                if (there.isNotEmpty() && there.first().keyId != keyId) { settings.update { it.copy(accountProblem = true) }; throw LedgerException(CHANGED) }
                val mine = met.names()
                val newest = there.firstOrNull()
                var chain = met.names().firstOrNull()?.let { n -> met.read(n)?.let { listOf(n) + backup.open(it).chain } }.orEmpty()
                // A copy from this very phone, made before copies were remembered, is nothing new.
                if (newest != null && newest.name !in mine && !(mine.isEmpty() && newest.phone == phone)) {
                    val file = s.download(token, a.user, newest.name)
                    val bundle = backup.unseal(file, a.data)
                    val theirs = backup.open(bundle)
                    val base = LedgerSync.ancestor(mine, theirs.chain)?.let(met::read)
                    if (base != null) backup.sync(backup.open(base), theirs)
                    // Never met before. An empty ledger never takes the place of a full one, and what was written here is added.
                    else { backup.merge(ByteArrayInputStream(file), a.data); fetchPhotos(s, token, a) }
                    changed = true
                    chain = (listOf(newest.name) + theirs.chain + chain).distinct().take(CHAIN)
                    val after = backup.open(backup.bundle(emptyList()))
                    val state = backup.mark(after)
                    if (state == backup.mark(theirs)) { met.add(newest.name, bundle, state); settings.update { it.copy(lastAccountBackupAt = newest.at, accountProblem = false) }; if (base != null) fetchPhotos(s, token, a); break }
                    // What came down is in here now, so it counts as met even if the way up fails.
                    met.add(newest.name, bundle, "")
                    if (base != null) fetchPhotos(s, token, a)
                } else {
                    if (!send && !force) break
                    val state = backup.mark(backup.open(backup.bundle(emptyList())))
                    if (newest != null && state == met.state() && !force) break
                }
                now.value = CloudState.Saving
                // The clock of this phone may be slow, but the newest copy has to be the newest by name.
                val at = maxOf(Clock.now(), (newest?.at ?: 0) + 1)
                val name = AccountService.name(at, keyId, phone)
                val bundle = backup.bundle(chain)
                s.upload(token, a.user, name, backup.seal(bundle, a.data))
                met.add(name, bundle, backup.mark(backup.open(bundle)))
                settings.update { it.copy(lastAccountBackupAt = at, accountProblem = false) }
                val now = s.copies(token, a.user)
                s.delete(token, a.user, now.filter { it.phone == phone }.drop(KEEP).map { it.name })
                sendPhotos(s, token, a)
                // Somebody was faster: their copy does not know this one yet.
                if (now.none { it.name != name && it.at > (newest?.at ?: 0) }) break
                if (now.first().name == name) { val other = now.first { it.name != name && it.at > (newest?.at ?: 0) }; if (blend(s, token, a, other)) changed = true else break }
            }
        } finally { now.value = CloudState.Idle }
        changed
    } }

    /** A copy that came up beside ours, and is not the newest by name, would be overlooked. */
    private suspend fun blend(s: AccountService, token: String, a: Saved, other: AccountCopy): Boolean {
        val theirs = backup.open(backup.unseal(s.download(token, a.user, other.name), a.data))
        val base = LedgerSync.ancestor(met.names(), theirs.chain)?.let(met::read) ?: return false
        backup.sync(backup.open(base), theirs)
        return true
    }

    /** Photos that are not up there yet, the newest first, as long as there is room for them. */
    private suspend fun sendPhotos(s: AccountService, token: String, a: Saved) {
        val mine = backup.photos()
        if (mine.isEmpty()) return
        val there = s.photos(token, a.user)
        var room = PHOTOS - there.values.sum()
        val box = photoBox(a.data)
        for (name in mine) if (name !in there) {
            val bytes = backup.photo(name) ?: continue
            room -= bytes.size
            if (room < 0) break
            s.uploadPhoto(token, a.user, name, box.encrypt(bytes, name.toByteArray()))
        }
    }

    private suspend fun fetchPhotos(s: AccountService, token: String, a: Saved) {
        val here = backup.photos().toSet()
        val missing = s.photos(token, a.user).keys.filter { it !in here }
        val box = photoBox(a.data)
        missing.forEachIndexed { i, name ->
            now.value = CloudState.Restoring(i, missing.size)
            // One damaged photo must not stand in the way of the others.
            runCatching { backup.putPhoto(name, box.decrypt(s.downloadPhoto(token, a.user, name), name.toByteArray())) }.onFailure { if (it is CancellationException) throw it }
        }
    }

    private fun photoBox(data: String) = com.google.crypto.tink.subtle.AesGcmJce(com.google.crypto.tink.subtle.Hkdf.computeHkdf("HmacSha256", data.toByteArray(), ByteArray(0), "mizan photos".toByteArray(), 32))


    /** What was found in the account after logging in. */
    data class Welcome(val rows: Int, val added: Int, val undo: app.mizan.budget.backup.Snapshot?)

    /**
     * Somebody logged in. If the account knows them, everything comes back by itself. What was written on this phone before is added to
     * it, or becomes the first copy of a new account. Null when there was nothing to load.
     */
    suspend fun welcomeBack(): Welcome? = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (a.data.isEmpty()) return@withContext null
        val token = token(a); val s = service(a.service)
        val newest = s.copies(token, a.user).firstOrNull() ?: run { settings.update { it.copy(accountLoading = false) }; return@withContext null }
        if (newest.keyId != AccountKeys.keyId(a.data)) { settings.update { it.copy(accountProblem = true) }; throw LedgerException(CHANGED) }
        now.value = CloudState.Restoring(0, 0)
        try {
            val here = settings.now()
            val file = s.download(token, a.user, newest.name)
            val merged = if (here.onboarded && !here.demo) backup.merge(ByteArrayInputStream(file), a.data) else null
            val rows = merged?.restored ?: backup.restore(ByteArrayInputStream(file), a.data)
            val bundle = backup.unseal(file, a.data)
            met.add(newest.name, bundle, if (merged == null || merged.added == 0) backup.mark(backup.open(backup.bundle(emptyList()))) else "")
            settings.update { it.copy(onboarded = true, demo = false, seenVersion = BuildConfig.VERSION_CODE, accountLoading = false, accountProblem = false, lastAccountBackupAt = newest.at) }
            fetchPhotos(s, token, a)
            Welcome(rows, merged?.added ?: 0, merged?.before?.takeIf { merged.added > 0 })
        } finally { now.value = CloudState.Idle }
    } }

    /** For what belongs to the account but not to the copies, such as finding friends. */
    suspend fun <T> online(block: suspend (AccountService, String) -> T): T = one.withLock { withContext(Dispatchers.IO) { val a = saved(); block(service(a.service), token(a)) } }

    suspend fun restore(copy: AccountCopy): Int = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (copy.keyId != AccountKeys.keyId(a.data)) throw LedgerException("This copy was saved with another password.")
        val s = service(a.service); val token = token(a)
        now.value = CloudState.Restoring(0, 0)
        try { backup.restore(ByteArrayInputStream(s.download(token, a.user, copy.name)), a.data).also { fetchPhotos(s, token, a) } } finally { now.value = CloudState.Idle }
    } }

    /** The copies are saved again under the new password before the old ones go, so there is never a moment without one. */
    suspend fun changePassword(old: String, new: String) = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (!settings.now().accountKeyHere && AccountKeys.of(a.email, old, iterations).data != a.data) throw LedgerException("The old password is wrong.")
        if (new.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val keys = AccountKeys.of(a.email, new, iterations)
        val token = token(a)
        val s = service(a.service)
        val before = s.copies(token, a.user)
        // The photos up there open only with the old password. Whatever is missing here comes down before they go.
        fetchPhotos(s, token, a); now.value = CloudState.Idle
        val at = Clock.now()
        val name = AccountService.name(at, keys.id, settings.phoneId())
        val bundle = backup.bundle(emptyList())
        s.upload(token, a.user, name, backup.seal(bundle, keys.data))
        if (a.secret.isNotEmpty()) try { s.changeSecret(token, keys.secret) } catch (e: LedgerException) { runCatching { s.delete(token, a.user, listOf(name)) }; throw e }
        save((load() ?: a).copy(data = keys.data, secret = if (a.secret.isEmpty()) "" else keys.secret))
        met.clear(); met.add(name, bundle, backup.mark(backup.open(bundle)))
        if (a.secret.isEmpty()) keeper.keep(a.user, keys.data)
        settings.update { it.copy(lastAccountBackupAt = at, accountKeyHere = false) }
        s.delete(token, a.user, before.map { it.name })
        s.deletePhotos(token, a.user, s.photos(token, a.user).keys)
        sendPhotos(s, token, saved())
    } }

    suspend fun logOut() = one.withLock { withContext(Dispatchers.IO) {
        // A key that nobody could type again stays with Google services. A password is asked for the next time.
        load()?.let { a -> runCatching { service(a.service).logOut(a.access) }; if (!settings.now().accountKeyHere) keeper.forget(a.user) }
        forget()
    } }

    /** Removes the copies and the account itself from the server. What is on the phone stays. */
    suspend fun deleteAccount() = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        val token = token(a)
        val s = service(a.service)
        while (true) { val l = s.copies(token, a.user); if (l.isEmpty()) break; s.delete(token, a.user, l.map { it.name }) }
        s.deletePhotos(token, a.user, s.photos(token, a.user).keys)
        s.deleteAccount(token)
        keeper.forget(a.user)
        forget()
    } }

    private suspend fun forget() {
        file.delete()
        waiting.delete()
        met.clear()
        settings.update { it.copy(accountEmail = "", accountReady = false, accountSeparate = false, accountProblem = false, accountKeyHere = false, accountLoading = false, lastAccountBackupAt = 0) }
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
    suspend fun backUpQuietly(): Boolean = try { meet(); false } catch (e: CancellationException) { throw e } catch (e: LedgerException) { e.key == AccountService.OFFLINE } catch (_: Exception) { false }

    /** While the app is in front: has another phone written something? */
    suspend fun lookQuietly() { val c = settings.now(); if (c.accountReady && c.accountBackup && !c.accountProblem && c.onboarded && !c.demo) try { meet(send = false) } catch (e: CancellationException) { throw e } catch (_: Exception) { } }

    companion object {
        private const val CHAIN = 60
        const val SHORTEST = 8
        const val CHANGED = "The password of this account was changed on another phone. Log in again."
        private const val KEEP = 3
        /** What the photos of one account may take of the free storage. */
        private const val PHOTOS = 120_000_000L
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
