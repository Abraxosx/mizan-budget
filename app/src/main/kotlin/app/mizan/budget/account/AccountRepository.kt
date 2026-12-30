package app.mizan.budget.account

import android.content.Context
import android.net.Uri
import app.mizan.budget.BuildConfig
import app.mizan.budget.backup.BackupCrypto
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
        settings.update { it.copy(accountEmail = email, accountReady = true, accountSeparate = false, accountProblem = false, accountKeyHere = false, accountLoading = true, accountLater = false, lastAccountBackupAt = 0) }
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
            // Copies that could not be listed are no reason to lose the key. The page of the password looks again.
            val there = runCatching { service(address).copies(session.access, session.userId) }.getOrNull()
            if (there != null && (there.isEmpty() || there.first().keyId == AccountKeys.keyId(key))) data = key
        }
        val saved = save(Saved(address, "", "", "", "", 0, known?.secret.orEmpty(), data).with(session))
        if (known == null) met.clear()
        settings.update { it.copy(accountEmail = saved.email.ifEmpty { name }, accountReady = data.isNotEmpty(), accountSeparate = true, accountProblem = false, accountKeyHere = known != null && it.accountKeyHere, accountLoading = data.isNotEmpty(), accountLater = false, lastAccountBackupAt = 0) }
    }

    // ---- the key of the copies

    /** Copies that wait for their key. [slot] is null when they come from a version that did not note how they were locked. */
    data class Locked(val newest: AccountCopy, val count: Int, val slot: KeySlot?)

    /** Whether copies are waiting that this phone cannot open. Null when there are none, so a key can be chosen freely. */
    suspend fun locked(): Locked? = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); val s = service(a.service); val token = token(a)
        val there = s.copies(token, a.user)
        there.firstOrNull()?.let { Locked(it, there.size, slot(s, token, a.user, it.keyId)) }
    } }

    private fun slot(s: AccountService, token: String, user: String, keyId: String): KeySlot? =
        try { if ("$keyId.json" in s.files(token, user, SLOTS)) KeySlot.parse(s.download(token, user, "$SLOTS/$keyId.json").decodeToString()) else null } catch (_: LedgerException) { null }

    /** Notes how the copies are locked. It only helps to explain, so nothing depends on whether it works. */
    private suspend fun note(s: AccountService, token: String, a: Saved, recovery: String? = null, must: Boolean = false) {
        val id = AccountKeys.keyId(a.data)
        if (recovery == null && noted == id) return
        try {
            val before = slot(s, token, a.user, id)
            if (before == null || recovery != null) {
                val type = if (recovery != null) KeySlotType.RECOVERY_KEY else if (settings.now().accountKeyHere) KeySlotType.BLOCK_STORE else KeySlotType.PASSWORD
                val made = KeySlot(id, type, before?.createdAt ?: Clock.now(), iterations, app = BuildConfig.VERSION_NAME, recovery = recovery ?: "")
                if (before != null) s.delete(token, a.user, listOf("$SLOTS/$id.json"))
                s.upload(token, a.user, "$SLOTS/$id.json", made.json().toByteArray())
            }
            noted = id
        } catch (e: LedgerException) { if (must) throw e }
    }
    private var noted = ""

    /**
     * Every key this password can stand for: the way copies are made today, the way this one says it was made, and the ways of older
     * versions. One at a time, because each of them takes a moment to work out.
     */
    private fun keysFor(a: Saved, password: String, slot: KeySlot?): Sequence<String> = sequence {
        val rounds = listOfNotNull(iterations, slot?.iterations?.takeIf { it in 1_000..2_000_000 }).plus(OLD_ITERATIONS).distinct()
        // A login without an address was salted with nothing.
        for (r in rounds) for (name in listOf(a.email, "").distinct()) yield(AccountKeys.of(name, password, r).data)
        // Files of Backup and restore are locked with the password as it was typed.
        yield(password)
    }

    /** The key that opens one of [there], the newest first. The name of a copy tells without a download; its content has the last word. */
    private suspend fun fitting(s: AccountService, token: String, a: Saved, there: List<AccountCopy>, keys: Sequence<String>, folder: String = ""): Pair<AccountCopy, String>? {
        val newest = there.firstOrNull() ?: return null
        val tried = ArrayList<String>()
        for (k in keys) { tried += k; val id = AccountKeys.keyId(k); there.firstOrNull { it.keyId == id }?.let { return it to k } }
        val file = s.download(token, a.user, folder + newest.name)
        for (k in tried) try { backup.unseal(file, k); return newest to k } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        return null
    }

    /** Why nothing opened. "Wrong password" alone would send somebody looking for one that never existed. */
    private suspend fun reason(s: AccountService, token: String, a: Saved, newest: AccountCopy, slot: KeySlot?, folder: String = ""): String {
        val made = runCatching { BackupCrypto.made(s.download(token, a.user, folder + newest.name)) }
        return when {
            made.isSuccess && made.getOrNull() == null -> DAMAGED
            made.getOrNull()?.tooNew == true || (slot?.encryptionVersion ?: 0) > KeySlot.VERSION -> TOO_NEW
            slot?.type == KeySlotType.BLOCK_STORE -> PHONE_KEY
            else -> WRONG
        }
    }

    /** From now on the copies are locked with [data]. */
    private suspend fun take(a: Saved, data: String, phoneKey: Boolean, loading: Boolean) {
        save((load() ?: a).copy(data = data))
        settings.update { it.copy(accountReady = true, accountProblem = false, accountKeyHere = phoneKey, accountLoading = loading, accountLater = false) }
    }

    /** Uses the key that was found. Newer copies that it does not open are put aside, because the newest one leads. */
    private suspend fun open(s: AccountService, token: String, a: Saved, there: List<AccountCopy>, hit: Pair<AccountCopy, String>, phoneKey: Boolean) {
        val (copy, key) = hit
        setAside(s, token, a.user, there.filter { it.at > copy.at && it.keyId != copy.keyId })
        // An old way of naming keys: the copy is saved once more under the name its key has today.
        if (copy.keyId != AccountKeys.keyId(key)) {
            val again = AccountService.name(maxOf(Clock.now(), copy.at + 1), AccountKeys.keyId(key), copy.phone)
            s.copy(token, a.user, copy.name, again)
        }
        if (!phoneKey) keeper.keep(a.user, key)
        met.clear()
        take(a, key, phoneKey, loading = true)
    }

    /** After Google or a phone number: chooses the backup password, or enters it when copies are there already. */
    suspend fun setPassword(password: String) = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (password.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val s = service(a.service); val token = token(a)
        val there = s.copies(token, a.user)
        if (there.isEmpty()) { val key = AccountKeys.of(a.email, password, iterations).data; keeper.keep(a.user, key); take(a, key, phoneKey = false, loading = true); return@withContext }
        val slot = slot(s, token, a.user, there.first().keyId)
        val hit = fitting(s, token, a, there, keysFor(a, password, slot)) ?: throw LedgerException(reason(s, token, a, there.first(), slot))
        open(s, token, a, there, hit, phoneKey = false)
    } }

    /** Looks for the key with Google services. False when they have none that opens a copy. */
    suspend fun recover(): Boolean = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); val key = keeper.find(a.user) ?: return@withContext false
        val s = service(a.service); val token = token(a); val there = s.copies(token, a.user)
        val hit = fitting(s, token, a, there, sequenceOf(key)) ?: return@withContext false
        open(s, token, a, there, hit, phoneKey = slot(s, token, a.user, hit.first.keyId)?.type == KeySlotType.BLOCK_STORE)
        true
    } }

    /** Opens the copies with the recovery key from paper. */
    suspend fun recoverWith(code: String) = one.withLock { withContext(Dispatchers.IO) {
        RecoveryKey.check(code)
        val a = saved(); val s = service(a.service); val token = token(a); val there = s.copies(token, a.user)
        val slots = there.map { it.keyId }.distinct().mapNotNull { slot(s, token, a.user, it) }.filter { it.recovery.isNotEmpty() }
        if (slots.isEmpty()) throw LedgerException("No recovery key was made for these copies.")
        val hit = fitting(s, token, a, there, slots.asSequence().mapNotNull { RecoveryKey.open(code, it) }) ?: throw LedgerException("This recovery key does not open your copies.")
        open(s, token, a, there, hit, phoneKey = false)
    } }

    /** A key for paper. It replaces the one made before. */
    suspend fun newRecoveryKey(): String = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); if (a.data.isEmpty()) throw LedgerException("Enter your backup password first.")
        RecoveryKey.create().also { note(service(a.service), token(a), a, RecoveryKey.seal(it, AccountKeys.keyId(a.data), a.data), must = true) }
    } }

    /**
     * Nobody has to invent a password after Google. The phone makes a key and Google services keep it for the next installation.
     * False when they cannot, because copies that nobody can open again would only look like safety.
     */
    suspend fun ownKey(): Boolean = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (service(a.service).copies(token(a), a.user).isNotEmpty()) throw LedgerException(WAITING)
        val key = AccountKeys.verifier()
        if (!keeper.keep(a.user, key)) return@withContext false
        take(a, key, phoneKey = true, loading = false)
        true
    } }

    /** Goes on without the copies of the account. Nothing up there is touched. [remind] leaves a note in Settings. */
    suspend fun later(remind: Boolean) { settings.update { it.copy(accountLater = remind) } }

    /**
     * The key is lost for good. The old copies are put aside, and this phone starts new ones: with a new [password], or without one
     * with a key that Google services keep. What is on this phone stays and becomes the first new copy.
     */
    suspend fun startFresh(password: String) = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (password.isNotEmpty() && password.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val s = service(a.service); val token = token(a)
        val there = s.copies(token, a.user)
        val key = if (password.isEmpty()) AccountKeys.verifier() else AccountKeys.of(a.email, password, iterations).data
        // The very same password again: the copies can be opened after all.
        if (there.any { it.keyId == AccountKeys.keyId(key) }) { open(s, token, a, there, there.first { it.keyId == AccountKeys.keyId(key) } to key, phoneKey = false); return@withContext }
        if (!keeper.keep(a.user, key) && password.isEmpty()) throw LedgerException("Google services on this phone cannot keep a key. Choose a new password instead.")
        setAside(s, token, a.user, there)
        // Photos are locked with the same key. They go with the copies, or the new ones could not take their names.
        val photos = s.photos(token, a.user).keys
        if (photos.isNotEmpty()) {
            photos.forEach { s.copy(token, a.user, "photos/$it", "$OLD_PHOTOS/$it") }
            s.deletePhotos(token, a.user, photos)
        }
        met.clear()
        take(a, key, phoneKey = password.isEmpty(), loading = false)
    } }

    /** Copies first and deletes then, so a cut connection loses nothing. The newest few are enough. */
    private fun setAside(s: AccountService, token: String, user: String, list: List<AccountCopy>) {
        if (list.isEmpty()) return
        list.sortedByDescending { it.at }.distinctBy { it.keyId to it.phone }.take(ASIDE).forEach { s.copy(token, user, it.name, "$OLD/${it.name}") }
        list.chunked(100).forEach { l -> s.delete(token, user, l.map { it.name }) }
        aside(s, token, user).drop(ASIDE).let { l -> s.delete(token, user, l.map { "$OLD/${it.name}" }) }
        // More than one page of them.
        var more = s.copies(token, user).filter { x -> list.any { it.keyId == x.keyId } }
        while (more.isNotEmpty()) { s.delete(token, user, more.map { it.name }); more = s.copies(token, user).filter { x -> list.any { it.keyId == x.keyId } } }
    }

    private fun aside(s: AccountService, token: String, user: String): List<AccountCopy> = s.files(token, user, OLD).mapNotNull { (n, size) -> AccountService.read(n, size) }.sortedByDescending { it.at }

    /** The old copies that were put aside, the newest first. */
    suspend fun setAside(): List<AccountCopy> = one.withLock { withContext(Dispatchers.IO) { val a = saved(); aside(service(a.service), token(a), a.user) } }

    /** The old password or recovery key turned up after all. What the old copy holds is added to this phone. */
    suspend fun openOld(secret: String): Welcome = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); val s = service(a.service); val token = token(a)
        val old = aside(s, token, a.user); val newest = old.firstOrNull() ?: throw LedgerException("No copies yet.")
        val slots = old.map { it.keyId }.distinct().mapNotNull { slot(s, token, a.user, it) }
        val keys = slots.filter { it.recovery.isNotEmpty() }.asSequence().mapNotNull { RecoveryKey.open(secret, it) } + keysFor(a, secret, slots.firstOrNull { it.keyId == newest.keyId })
        val (copy, key) = fitting(s, token, a, old, keys, "$OLD/") ?: throw LedgerException(reason(s, token, a, newest, slots.firstOrNull { it.keyId == newest.keyId }, "$OLD/"))
        now.value = CloudState.Restoring(0, 0)
        try {
            val merged = backup.merge(ByteArrayInputStream(s.download(token, a.user, "$OLD/${copy.name}")), key)
            val here = backup.photos().toSet(); val box = photoBox(key)
            for (name in s.files(token, a.user, OLD_PHOTOS).keys) if (name !in here) runCatching { backup.putPhoto(name, box.decrypt(s.download(token, a.user, "$OLD_PHOTOS/$name"), name.toByteArray())) }.onFailure { if (it is CancellationException) throw it }
            Welcome(merged.restored, merged.added, merged.before)
        } finally { now.value = CloudState.Idle }
    } }

    suspend fun deleteOld() = one.withLock { withContext(Dispatchers.IO) { val a = saved(); removeOld(service(a.service), token(a), a.user) } }
    private fun removeOld(s: AccountService, token: String, user: String) = listOf(OLD_PHOTOS, OLD).forEach { folder -> empty(s, token, user, folder) }
    private fun empty(s: AccountService, token: String, user: String, folder: String) = s.files(token, user, folder).keys.filter { '.' in it }.chunked(200).forEach { l -> s.delete(token, user, l.map { "$folder/$it" }) }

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
                    // A phone that lost its ledger has not deleted anything. It takes everything over again.
                    val base = if (blank(backup.open(backup.bundle(emptyList())))) null else LedgerSync.ancestor(mine, theirs.chain)?.let(met::read)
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
                    val here = backup.open(backup.bundle(emptyList()))
                    // An empty ledger never takes the place of a full one, whoever asks for the copy.
                    if (newest != null && blank(here)) {
                        val file = s.download(token, a.user, newest.name); val bundle = backup.unseal(file, a.data); val full = backup.open(bundle)
                        if (!blank(full)) {
                            backup.merge(ByteArrayInputStream(file), a.data); fetchPhotos(s, token, a); changed = true
                            met.add(newest.name, bundle, backup.mark(backup.open(backup.bundle(emptyList())))); settings.update { it.copy(lastAccountBackupAt = newest.at, accountProblem = false) }
                            break
                        }
                    }
                    val state = backup.mark(here)
                    if (newest != null && state == met.state() && !force) break
                }
                now.value = CloudState.Saving
                // The clock of this phone may be slow, but the newest copy has to be the newest by name.
                val at = maxOf(Clock.now(), (newest?.at ?: 0) + 1)
                val name = AccountService.name(at, keyId, phone)
                val bundle = backup.bundle(chain)
                s.upload(token, a.user, name, backup.seal(bundle, a.data))
                note(s, token, a)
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

    /** Not even an account: no ledger that somebody uses looks like that. */
    private fun blank(x: BackupManager.Contents) = x.rows["accounts"].isNullOrEmpty() && x.rows["transactions"].isNullOrEmpty()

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
        // Logged in, but the copies were locked with something else, such as the backup password chosen after a login with Google.
        // Asking to log in again would lead back here for ever, so that password is asked for.
        if (newest.keyId != AccountKeys.keyId(a.data)) { save(a.copy(data = "")); settings.update { it.copy(accountReady = false, accountLoading = false, accountKeyHere = false) }; throw LedgerException(WAITING) }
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
        if (!settings.now().accountKeyHere && keysFor(a, old, null).none { it == a.data }) throw LedgerException("The old password is wrong.")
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
        // Whatever was noted about the old key, its recovery key included, opens nothing any more.
        s.delete(token, a.user, before.map { it.keyId }.distinct().filter { it != keys.id }.map { "$SLOTS/$it.json" })
        note(s, token, saved())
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
        removeOld(s, token, a.user); empty(s, token, a.user, SLOTS)
        s.deleteAccount(token)
        keeper.forget(a.user)
        forget()
    } }

    private suspend fun forget() {
        file.delete()
        waiting.delete()
        met.clear()
        settings.update { it.copy(accountEmail = "", accountReady = false, accountSeparate = false, accountProblem = false, accountKeyHere = false, accountLoading = false, accountLater = false, lastAccountBackupAt = 0) }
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
        private const val SLOTS = "keys"
        /** Copies nobody could open, kept in case the password turns up. */
        private const val OLD = "old"
        private const val OLD_PHOTOS = "old/photos"
        private const val ASIDE = 4
        /** How often a password was stretched before. A PIN still is. */
        private val OLD_ITERATIONS = listOf(app.mizan.budget.security.PasswordHash.PIN_ITERATIONS)
        const val WAITING = "Your account has copies already. Enter the password they were saved with."
        const val WRONG = "This is not the password your copies were saved with."
        const val PHONE_KEY = "These copies were never locked with a password. Google services on the phone that made them kept the key, and this phone does not have it."
        const val TOO_NEW = "These copies were made by a newer version of Mizan. Update the app, then try again."
        const val DAMAGED = "The newest copy in your account is damaged, so no password can open it."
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
