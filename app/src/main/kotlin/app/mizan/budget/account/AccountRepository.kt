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

/** A place that takes whole files, such as the hidden folder of the app in the person's own Google Drive. It only ever sees sealed ones. */
interface MirrorStore {
    suspend fun list(): List<app.mizan.core.data.EncryptedBlobStore.Blob>
    suspend fun upload(name: String, file: File)
    suspend fun download(id: String, target: File)
    suspend fun delete(id: String)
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
    /**
     * What this phone remembers, sealed with a key that never leaves it. [data] is the key of the copies; empty while nothing has opened
     * them yet. [slot] is what lies next to them. [login] is what the password of an email login gives, so that the next login opens
     * the copies too, whatever they were opened with this time.
     */
    private data class Saved(val service: String, val user: String, val email: String, val access: String, val refresh: String, val expires: Long, val secret: String, val data: String, val slot: KeySlot? = null, val login: String = "")

    private val file = File(context.noBackupFilesDir, "account.key")
    private val cache = context.cacheDir
    private val waiting = File(context.noBackupFilesDir, "account.login")
    private val one = Mutex()
    private val met = MetCopies(File(context.noBackupFilesDir, "met"), cipher)

    private val now = MutableStateFlow<CloudState>(CloudState.Idle)
    val state: kotlinx.coroutines.flow.StateFlow<CloudState> = now

    /** The link the browser came back with after a Google login. */
    val arrived = MutableStateFlow<Uri?>(null)

    private fun load(): Saved? = runCatching { if (!file.exists()) null else JSONObject(String(cipher.decrypt(file.readBytes()))).run { Saved(getString("service"), getString("user"), getString("email"), getString("access"), getString("refresh"), getLong("expires"), getString("secret"), getString("data"), optString("slot").takeIf { it.isNotEmpty() }?.let(KeySlot::parse), optString("login")) } }.getOrNull()

    private fun save(s: Saved): Saved = s.also {
        val o = JSONObject().put("service", s.service).put("user", s.user).put("email", s.email).put("access", s.access).put("refresh", s.refresh).put("expires", s.expires).put("secret", s.secret).put("data", s.data).put("slot", s.slot?.json().orEmpty()).put("login", s.login)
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
        val s = service(address)
        val session = how(s, email, keys)
        val there = s.copies(session.access, session.userId)
        val a = Saved(address, "", email, "", "", 0, keys.secret, "", login = keys.data).with(session)
        met.clear(); noted = ""
        val opened = if (there.isEmpty()) newKey(s, session.access, a.user, keys.data, false) else {
            val slots = slots(s, session.access, a.user)
            there.firstNotNullOfOrNull { c -> slots[c.keyId]?.let { x -> KeyWrap.open(keys.data, KeyWrap.PASSWORD, x.keyId, x.password)?.let { it to x } } }?.takeIf { AccountKeys.keyId(it.first) == there.first().keyId }
                ?: (keys.data to slots[keys.id]).takeIf { there.first().keyId == keys.id }
        }
        save(a.copy(data = opened?.first.orEmpty(), slot = opened?.second))
        settings.update { it.copy(accountEmail = email, accountReady = opened != null, accountSeparate = false, accountProblem = false, accountKeyHere = false, accountLoading = opened != null, accountLater = false, accountReset = false, lastAccountBackupAt = 0) }
        // The login is right, but something else locked the copies.
        if (opened == null) throw LedgerException(WAITING)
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

    /** Sends an email with a link that opens this app. Whoever can read the emails of an account may choose a new password. */
    suspend fun sendReset(typed: String) = withContext(Dispatchers.IO) {
        val email = typed.trim().lowercase()
        if (!EMAIL.matches(email)) throw LedgerException("Enter a valid email address.")
        val address = load()?.service ?: address()
        val verifier = AccountKeys.verifier()
        service(address).resetMail(email, AccountKeys.challenge(verifier))
        waiting.writeBytes(cipher.encrypt(JSONObject().put("service", address).put("verifier", verifier).put("reset", true).toString().toByteArray()))
    }

    /** Google, or the link of an email, came back to the app. Both prove who somebody is, and that opens the email slot. */
    suspend fun finishGoogle(link: Uri) = one.withLock { withContext(Dispatchers.IO) {
        val started = runCatching { JSONObject(String(cipher.decrypt(waiting.readBytes()))) }.getOrNull()
        val reset = started?.optBoolean("reset") == true
        // The server tells what went wrong after a "?" or a "#".
        val wrong = listOfNotNull(link.getQueryParameter("error_code"), link.getQueryParameter("error"), link.fragment).joinToString(" ")
        val code = link.getQueryParameter("code")
        if (reset && code.isNullOrEmpty() && "error" in link.toString()) throw LedgerException(if ("expired" in wrong || "denied" in wrong) "This link is too old or was used already. Send a new email." else UNFINISHED)
        if (code.isNullOrEmpty() || started == null) { waiting.delete(); throw LedgerException(UNFINISHED) }
        waiting.delete()
        val address = started.getString("service")
        val session = service(address).exchange(code, started.getString("verifier"))
        proven(address, session, "Google", reset)
    } }

    /** Google, a phone number or an email shows who somebody is, and gives no password to encrypt with. */
    private suspend fun proven(address: String, session: AccountSession, name: String, reset: Boolean = false) {
        val s = service(address)
        // The same person logging in again on this phone keeps the key.
        val known = load()?.takeIf { it.user == session.userId && it.service == address }
        var data = known?.data.orEmpty(); var slot = known?.slot; var phoneKey = known != null && settings.now().accountKeyHere
        if (known == null) { met.clear(); noted = "" }
        // Copies that could not be listed are no reason to lose the key. The page of the password looks again.
        val there = if (data.isEmpty()) runCatching { s.copies(session.access, session.userId) }.getOrNull() else null
        if (there != null && there.isEmpty()) {
            // A new account, and nobody has to invent a password for it.
            val (key, made) = newKey(s, session.access, session.userId, "", false)
            val kept = keeper.keep(session.userId, key)
            if (made.email.isNotEmpty() || kept) { data = key; slot = made; phoneKey = made.email.isEmpty() }
        } else if (there != null) {
            val id = there.first().keyId
            // After a new installation the phone still knows the key, if Google services kept it. Otherwise the email slot opens it.
            keeper.find(session.userId)?.takeIf { AccountKeys.keyId(it) == id }?.let { data = it }
            slot = runCatching { slots(s, session.access, session.userId)[id] }.getOrNull()
            if (data.isEmpty()) data = byEmail(s, session.access, slot).orEmpty()
            phoneKey = data.isNotEmpty() && slot?.safe != true
        }
        val saved = save(Saved(address, "", "", "", "", 0, known?.secret.orEmpty(), data, slot, known?.login.orEmpty()).with(session))
        val separate = if (reset) !session.mailLogin else known?.secret.isNullOrEmpty()
        settings.update { it.copy(accountEmail = saved.email.ifEmpty { name }, accountReady = data.isNotEmpty(), accountSeparate = separate, accountProblem = false, accountKeyHere = phoneKey, accountLoading = known?.data.isNullOrEmpty() && data.isNotEmpty(), accountLater = false, accountReset = reset, lastAccountBackupAt = if (known == null) 0 else it.lastAccountBackupAt) }
    }

    /** Null when there is no email slot, or the proof of who it is is too old. */
    private fun byEmail(s: AccountService, token: String, slot: KeySlot?): String? = slot?.takeIf { it.email.isNotEmpty() }?.let { x ->
        try { s.recoveryGet(token, x.keyId) } catch (_: LedgerException) { null }?.let { KeyWrap.open(it, KeyWrap.EMAIL, x.keyId, x.email) }
    }

    /** A key made of nothing but chance. [login] opens the password slot; the email slot is there unless [zero]. */
    private fun newKey(s: AccountService, token: String, user: String, login: String, zero: Boolean): Pair<String, KeySlot> {
        val key = AccountKeys.verifier(); val id = AccountKeys.keyId(key)
        val slot = KeySlot(id, if (login.isEmpty()) KeySlotType.BLOCK_STORE else KeySlotType.PASSWORD, Clock.now(), iterations, app = BuildConfig.VERSION_NAME, password = if (login.isEmpty()) "" else KeyWrap.seal(login, KeyWrap.PASSWORD, id, key), zero = zero, random = true)
        // A server without docs/recovery.sql has no email slot. Everything else works all the same.
        return key to if (zero) slot else try { slot.copy(email = escrow(s, token, id, key)) } catch (_: LedgerException) { slot }
    }

    private fun escrow(s: AccountService, token: String, id: String, key: String): String { val secret = AccountKeys.verifier(); s.recoveryPut(token, id, secret); return KeyWrap.seal(secret, KeyWrap.EMAIL, id, key) }

    // ---- the key of the copies

    /** Copies that wait for their key. [slot] is null when they come from a version that did not note how they were locked. */
    data class Locked(val newest: AccountCopy, val count: Int, val slot: KeySlot?)

    /** Whether copies are waiting that this phone cannot open. Null when there are none, so a key can be chosen freely. */
    suspend fun locked(): Locked? = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); val s = service(a.service); val token = token(a)
        val there = s.copies(token, a.user)
        there.firstOrNull()?.let { Locked(it, there.size, slot(s, token, a.user, it.keyId)) }
    } }

    private fun slot(s: AccountService, token: String, user: String, keyId: String): KeySlot? = try { slots(s, token, user, keyId)[keyId] } catch (_: LedgerException) { null }

    /** What lies next to the copies, for every key. A slot is written anew before the old one goes, so the newest file counts. */
    private fun slots(s: AccountService, token: String, user: String, only: String? = null): Map<String, KeySlot> =
        s.files(token, user, SLOTS).keys.mapNotNull { SLOT.matchEntire(it) }.groupBy { it.groupValues[1] }.filterKeys { only == null || it == only }
            .mapNotNull { (id, files) -> KeySlot.parse(s.download(token, user, "$SLOTS/" + files.maxBy { it.groupValues[2] }.value).decodeToString())?.let { id to it } }.toMap()

    /** There is no moment without a slot: the new one goes up first. */
    private fun write(s: AccountService, token: String, user: String, slot: KeySlot) {
        val before = s.files(token, user, SLOTS).keys.mapNotNull { SLOT.matchEntire(it) }.filter { it.groupValues[1] == slot.keyId }
        val at = maxOf(Clock.now(), (before.maxOfOrNull { it.groupValues[2].toLongOrNull() ?: 0 } ?: 0) + 1)
        s.upload(token, user, "$SLOTS/${slot.keyId}-$at.json", slot.json().toByteArray())
        s.delete(token, user, before.map { "$SLOTS/${it.value}" })
        noted = slot.keyId
    }

    private suspend fun keep(s: AccountService, token: String, slot: KeySlot) { val a = saved(); write(s, token, a.user, slot); save(a.copy(slot = slot)); settings.update { it.copy(accountKeyHere = !slot.safe && slot.random) } }

    /**
     * Makes sure that the slot lies next to the copies before a copy goes up. For a key made of chance that is a must: a copy without it
     * could never be opened on another phone. For an older account it is only a note, and nothing depends on it.
     */
    private suspend fun note(s: AccountService, token: String, a: Saved) {
        val id = AccountKeys.keyId(a.data)
        if (noted == id) return
        val mine = a.slot?.takeIf { it.keyId == id }
        try {
            val there = slots(s, token, a.user, id)[id]
            if (there != null) { save((load() ?: a).copy(slot = there)); noted = id }
            else {
                val slot = mine ?: settings.now().accountKeyHere.let { here -> KeySlot(id, if (here) KeySlotType.BLOCK_STORE else KeySlotType.PASSWORD, Clock.now(), iterations, app = BuildConfig.VERSION_NAME, random = here) }
                write(s, token, a.user, slot); save((load() ?: a).copy(slot = slot))
            }
        } catch (e: LedgerException) { if (mine != null) throw e }
    }
    private var noted = ""

    /**
     * Every key this password can stand for: the way copies are made today, the way this one says it was made, and the ways of older
     * versions. One at a time, because each of them takes a moment to work out.
     */
    private fun keysFor(a: Saved, password: String, slots: Collection<KeySlot>): Sequence<String> = sequence {
        val rounds = (listOf(iterations) + slots.map { it.iterations }.filter { it in 1_000..2_000_000 } + OLD_ITERATIONS).distinct()
        // A login without an address was salted with nothing.
        for (r in rounds) for (name in listOf(a.email, "").distinct()) {
            val given = AccountKeys.of(name, password, r).data
            for (x in slots) KeyWrap.open(given, KeyWrap.PASSWORD, x.keyId, x.password)?.let { yield(it) }
            yield(given)
        }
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
    private suspend fun take(a: Saved, data: String, slot: KeySlot?, phoneKey: Boolean, loading: Boolean) {
        save((load() ?: a).copy(data = data, slot = slot))
        settings.update { it.copy(accountReady = true, accountProblem = false, accountKeyHere = phoneKey, accountLoading = loading, accountLater = false) }
    }

    /**
     * Uses the key that was found. Newer copies that it does not open are put aside, because the newest one leads. From now on [given],
     * what the password of the person gives, opens it as well.
     */
    private suspend fun open(s: AccountService, token: String, a: Saved, there: List<AccountCopy>, hit: Pair<AccountCopy, String>, given: String = "") {
        val (copy, key) = hit; val id = AccountKeys.keyId(key)
        setAside(s, token, a.user, there.filter { it.at > copy.at && it.keyId != copy.keyId })
        // An old way of naming keys: the copy is saved once more under the name its key has today.
        if (copy.keyId != id) s.copy(token, a.user, copy.name, AccountService.name(maxOf(Clock.now(), copy.at + 1), id, copy.phone))
        val before = slot(s, token, a.user, id)
        val with = a.login.ifEmpty { given }
        var slot = before
        if (with.isNotEmpty() && with != key && KeyWrap.open(with, KeyWrap.PASSWORD, id, before?.password.orEmpty()) == null) {
            slot = (before ?: KeySlot(id, KeySlotType.PASSWORD, Clock.now(), iterations, app = BuildConfig.VERSION_NAME)).copy(password = KeyWrap.seal(with, KeyWrap.PASSWORD, id, key), iterations = iterations)
            write(s, token, a.user, slot)
        }
        keeper.keep(a.user, key)
        met.clear()
        // Without any slot, only the phones that have the key open the copies, unless the password gives it directly.
        take(a, key, slot, phoneKey = slot?.safe != true && slot?.random == true, loading = true)
    }

    /** Chooses the backup password. When copies wait it has to be theirs, and when they are open already it is an additional way in. */
    suspend fun setPassword(password: String) = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (password.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val s = service(a.service); val token = token(a)
        val given = AccountKeys.of(a.email, password, iterations).data
        if (a.data.isNotEmpty()) {
            val id = AccountKeys.keyId(a.data)
            val slot = slot(s, token, a.user, id) ?: a.slot ?: KeySlot(id, KeySlotType.PASSWORD, Clock.now(), iterations, app = BuildConfig.VERSION_NAME)
            keep(s, token, slot.copy(type = KeySlotType.PASSWORD, iterations = iterations, password = KeyWrap.seal(given, KeyWrap.PASSWORD, id, a.data)))
            return@withContext
        }
        val there = s.copies(token, a.user)
        if (there.isEmpty()) {
            val (key, slot) = newKey(s, token, a.user, a.login.ifEmpty { given }, false)
            keeper.keep(a.user, key); take(a, key, slot, phoneKey = false, loading = true); return@withContext
        }
        val slots = try { slots(s, token, a.user) } catch (_: LedgerException) { emptyMap() }
        val hit = fitting(s, token, a, there, keysFor(a, password, slots.values)) ?: throw LedgerException(reason(s, token, a, there.first(), slots[there.first().keyId]))
        open(s, token, a, there, hit, given)
    } }

    /**
     * The new password after an email. The key of the copies stays the same and is only sealed anew, so nothing is lost and nothing has
     * to be sent again. False when the copies are still locked: their key was never sealed with the email.
     */
    suspend fun finishReset(password: String): Boolean = one.withLock { withContext(Dispatchers.IO) {
        if (password.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val a = saved(); val s = service(a.service); val token = token(a)
        val keys = AccountKeys.of(a.email, password, iterations)
        val login = !settings.now().accountSeparate
        // The slot first. If the rest fails, the old password still logs in and the email can be used again.
        if (a.data.isNotEmpty()) {
            val id = AccountKeys.keyId(a.data)
            val slot = slot(s, token, a.user, id) ?: a.slot ?: KeySlot(id, KeySlotType.PASSWORD, Clock.now(), iterations, app = BuildConfig.VERSION_NAME)
            keep(s, token, slot.copy(type = KeySlotType.PASSWORD, iterations = iterations, password = KeyWrap.seal(keys.data, KeyWrap.PASSWORD, id, a.data)))
            keeper.keep(a.user, a.data)
        }
        if (login) {
            try { s.changeSecret(token, keys.secret) } catch (e: LedgerException) { if (e.key != AccountService.SAME) throw e }
            save(saved().copy(secret = keys.secret, login = keys.data))
        }
        settings.update { it.copy(accountReset = false, accountProblem = false) }
        a.data.isNotEmpty()
    } }

    /** Leaves the page of the new password without choosing one. */
    suspend fun dropReset() { settings.update { it.copy(accountReset = false) } }

    /** Looks for the key with Google services, then behind the email slot. False when neither has one that opens a copy. */
    suspend fun recover(): Boolean = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); val s = service(a.service); val token = token(a); val there = s.copies(token, a.user)
        val slots = try { slots(s, token, a.user) } catch (_: LedgerException) { emptyMap() }
        val kept = keeper.find(a.user)
        val hit = fitting(s, token, a, there, sequence { kept?.let { yield(it) }; for (c in there.distinctBy { it.keyId }) byEmail(s, token, slots[c.keyId])?.let { yield(it) } }) ?: return@withContext false
        open(s, token, a, there, hit)
        true
    } }

    /** Opens the copies with the recovery key from paper. */
    suspend fun recoverWith(code: String) = one.withLock { withContext(Dispatchers.IO) {
        RecoveryKey.check(code)
        val a = saved(); val s = service(a.service); val token = token(a); val there = s.copies(token, a.user)
        val slots = there.map { it.keyId }.distinct().mapNotNull { slot(s, token, a.user, it) }.filter { it.recovery.isNotEmpty() }
        if (slots.isEmpty()) throw LedgerException("No recovery code was made for these copies.")
        val hit = fitting(s, token, a, there, slots.asSequence().mapNotNull { RecoveryKey.open(code, it) }) ?: throw LedgerException("This recovery code does not open your copies.")
        open(s, token, a, there, hit)
    } }

    /** A code for paper. It replaces the one made before. */
    suspend fun newRecoveryKey(): String = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); if (a.data.isEmpty()) throw LedgerException("Enter your backup password first.")
        val s = service(a.service); val token = token(a); val id = AccountKeys.keyId(a.data)
        val slot = slots(s, token, a.user, id)[id] ?: a.slot ?: KeySlot(id, KeySlotType.PASSWORD, Clock.now(), iterations, app = BuildConfig.VERSION_NAME)
        RecoveryKey.create().also { keep(s, token, slot.copy(type = KeySlotType.RECOVERY_KEY, recovery = RecoveryKey.seal(it, id, a.data))) }
    } }

    /** With [on], nobody but the person can open the copies, the server included, and no email helps after the password is lost. */
    suspend fun zeroKnowledge(on: Boolean) = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); if (a.data.isEmpty()) throw LedgerException("Enter your backup password first.")
        val s = service(a.service); val token = token(a); val id = AccountKeys.keyId(a.data)
        val slot = slots(s, token, a.user, id)[id] ?: a.slot ?: KeySlot(id, KeySlotType.PASSWORD, Clock.now(), iterations, app = BuildConfig.VERSION_NAME)
        if (on) {
            if (slot.password.isEmpty() && slot.recovery.isEmpty() && a.login.isEmpty() && !direct(a)) throw LedgerException("Choose a backup password or make a recovery code first. Otherwise only this phone could open your copies.")
            keep(s, token, slot.copy(email = "", zero = true)); s.recoveryDrop(token, null)
        } else keep(s, token, slot.copy(email = escrow(s, token, id, a.data), zero = false))
    } }

    /** An account from before 2.3 that never got another key: there the password gives the key without any slot. */
    private suspend fun direct(a: Saved): Boolean = a.slot?.random != true && !settings.now().accountKeyHere

    /** Which ways lead back to the data after the phone is lost. */
    data class Health(val password: Boolean, val email: Boolean, val code: Boolean, val zero: Boolean, val address: String)
    suspend fun health(): Health? = one.withLock { withContext(Dispatchers.IO) {
        val a = load()?.takeIf { it.data.isNotEmpty() } ?: return@withContext null
        val id = AccountKeys.keyId(a.data)
        val slot = runCatching { slots(service(a.service), token(a), a.user, id)[id] }.getOrNull()?.also { save((load() ?: a).copy(slot = it)) } ?: a.slot
        Health(slot?.password?.isNotEmpty() == true || direct(a), slot?.email?.isNotEmpty() == true, slot?.recovery?.isNotEmpty() == true, slot?.zero == true, a.email)
    } }

    /** What a new phone would find right now. Everything is looked at on the server and really opened, nothing is taken for granted. */
    data class Drill(val copyAt: Long, val rows: Int, val photosMissing: Int, val password: Boolean, val email: Boolean, val code: Boolean) { val ready: Boolean get() = rows > 0 && (password || email || code) }
    suspend fun drill(): Drill = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); if (a.data.isEmpty()) throw LedgerException("Enter your backup password first.")
        val s = service(a.service); val token = token(a); val id = AccountKeys.keyId(a.data)
        val newest = s.copies(token, a.user).firstOrNull()
        val rows = newest?.takeIf { it.keyId == id }?.let { backup.open(backup.unseal(s.download(token, a.user, it.name), a.data)).rows.values.sumOf { r -> r.size } } ?: 0
        val slot = slots(s, token, a.user, id)[id]
        val up = s.photos(token, a.user).keys
        Drill(newest?.at ?: 0, rows, backup.photos().count { it !in up }, slot?.password?.isNotEmpty() == true || direct(a), slot?.email?.isNotEmpty() == true && s.recoveryReady(token, id), slot?.recovery?.isNotEmpty() == true)
    } }

    /**
     * Nobody has to invent a password after Google. The phone makes a key and Google services keep it for the next installation.
     * False when they cannot, because copies that nobody can open again would only look like safety.
     */
    suspend fun ownKey(): Boolean = one.withLock { withContext(Dispatchers.IO) {
        val a = saved()
        if (service(a.service).copies(token(a), a.user).isNotEmpty()) throw LedgerException(WAITING)
        val s = service(a.service)
        val (key, slot) = newKey(s, token(a), a.user, a.login, false)
        if (!keeper.keep(a.user, key) && !slot.safe) return@withContext false
        take(a, key, slot, phoneKey = !slot.safe, loading = false)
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
        val given = if (password.isEmpty()) "" else AccountKeys.of(a.email, password, iterations).data
        // The very same password again: the copies can be opened after all.
        there.firstOrNull { given.isNotEmpty() && it.keyId == AccountKeys.keyId(given) }?.let { open(s, token, a, there, it to given, given); return@withContext }
        val (key, slot) = newKey(s, token, a.user, a.login.ifEmpty { given }, false)
        if (!keeper.keep(a.user, key) && !slot.safe) throw LedgerException("Google services on this phone cannot keep a key. Choose a new password instead.")
        setAside(s, token, a.user, there)
        // Photos are locked with the same key. They go with the copies, or the new ones could not take their names.
        val photos = s.photos(token, a.user).keys
        if (photos.isNotEmpty()) {
            photos.forEach { s.copy(token, a.user, "photos/$it", "$OLD_PHOTOS/$it") }
            s.deletePhotos(token, a.user, photos)
        }
        met.clear()
        take(a, key, slot, phoneKey = !slot.safe, loading = false)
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
        val keys = slots.filter { it.recovery.isNotEmpty() }.asSequence().mapNotNull { RecoveryKey.open(secret, it) } + slots.asSequence().mapNotNull { byEmail(s, token, it) } + keysFor(a, secret, slots)
        val (copy, key) = fitting(s, token, a, old, keys, "$OLD/") ?: throw LedgerException(reason(s, token, a, newest, slots.firstOrNull { it.keyId == newest.keyId }, "$OLD/"))
        now.value = CloudState.Restoring(0, 0)
        try {
            val merged = backup.merge(ByteArrayInputStream(s.download(token, a.user, "$OLD/${copy.name}")), key)
            val here = backup.photos().toSet(); val box = photoBox(key)
            for (name in s.files(token, a.user, OLD_PHOTOS).keys) if (name !in here) runCatching { backup.putPhoto(name, box.decrypt(s.download(token, a.user, "$OLD_PHOTOS/$name"), name.toByteArray())) }.onFailure { if (it is CancellationException) throw it }
            Welcome(merged.restored, merged.added, merged.before)
        } finally { now.value = CloudState.Idle }
    } }

    suspend fun deleteOld() = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); val s = service(a.service); val token = token(a)
        val ids = aside(s, token, a.user).map { it.keyId }.distinct() - AccountKeys.keyId(a.data)
        removeOld(s, token, a.user)
        forgetKeys(s, token, a.user, ids)
    } }
    /** The slots of keys that lock nothing any more. */
    private fun forgetKeys(s: AccountService, token: String, user: String, ids: Collection<String>) {
        if (ids.isEmpty()) return
        s.delete(token, user, s.files(token, user, SLOTS).keys.filter { it.take(12) in ids }.map { "$SLOTS/$it" })
        ids.forEach { try { s.recoveryDrop(token, it) } catch (_: LedgerException) { } }
    }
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
                note(s, token, a)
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

    // ---- the same copy once more, in the person's own Google Drive

    /** Puts a whole copy, photos included, and the slots of its key into [store]. It is locked in the same way as the ones in the account. */
    suspend fun mirror(store: MirrorStore) = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); if (a.data.isEmpty()) return@withContext
        val id = AccountKeys.keyId(a.data)
        // Nothing takes the place of a full copy with an empty one.
        if (blank(backup.open(backup.bundle(emptyList())))) return@withContext
        val at = Clock.now()
        a.slot?.takeIf { it.keyId == id }?.let { slot -> small(slot.json()) { store.upload("$MIRROR$id-$at.json", it) } }
        backup.packed(a.data, PHOTOS) { store.upload("$MIRROR$id-$at.bak", it) }
        store.list().filter { it.name.startsWith(MIRROR) }.groupBy { it.name.substringAfterLast('.') }.values.forEach { l -> l.sortedByDescending { it.name.substringAfterLast('-') }.drop(KEEP).forEach { store.delete(it.id) } }
        settings.update { it.copy(lastMirrorAt = at) }
    } }
    private suspend fun small(text: String, use: suspend (File) -> Unit) { val f = File.createTempFile("slot", ".tmp", cache); try { f.writeText(text); use(f) } finally { f.delete() } }

    /**
     * Loads the newest copy from [store]. The key of this account usually opens it; otherwise [secret], a backup password or a recovery
     * code, does. Null when there is nothing. What is on this phone is added.
     */
    suspend fun fromMirror(store: MirrorStore, secret: String = ""): Welcome? = one.withLock { withContext(Dispatchers.IO) {
        val a = saved(); val s = service(a.service)
        val files = store.list().filter { it.name.startsWith(MIRROR) }.sortedByDescending { it.name.substringAfterLast('-') }
        val newest = files.firstOrNull { it.name.endsWith(".bak") } ?: return@withContext null
        val id = newest.name.removePrefix(MIRROR).substringBefore('-')
        val temp = File.createTempFile("mirror", ".tmp", cache)
        try {
            val slot = files.firstOrNull { it.name.endsWith(".json") && it.name.startsWith("$MIRROR$id-") }?.let { store.download(it.id, temp); KeySlot.parse(temp.readText()) }
            val token = token(a)
            val keys = sequence {
                if (a.data.isNotEmpty()) yield(a.data)
                byEmail(s, token, slot)?.let { yield(it) }
                if (secret.isNotEmpty()) { slot?.let { RecoveryKey.open(secret, it) }?.let { yield(it) }; yieldAll(keysFor(a, secret, listOfNotNull(slot))) }
            }
            val key = keys.firstOrNull { AccountKeys.keyId(it) == id } ?: throw LedgerException(if (secret.isEmpty()) "The copy in Google Drive is locked with another password." else WRONG)
            now.value = CloudState.Restoring(0, 0)
            store.download(newest.id, temp)
            val here = settings.now()
            val merged = if (here.onboarded && !here.demo) temp.inputStream().buffered().use { backup.merge(it, key) } else null
            val rows = merged?.restored ?: temp.inputStream().buffered().use { backup.restore(it, key) }
            settings.update { it.copy(onboarded = true, demo = false, seenVersion = BuildConfig.VERSION_CODE, accountLoading = false) }
            Welcome(rows, merged?.added ?: 0, merged?.before?.takeIf { merged.added > 0 })
        } finally { now.value = CloudState.Idle; temp.delete() }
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
        val token = token(a)
        val s = service(a.service)
        val mine = slot(s, token, a.user, AccountKeys.keyId(a.data)) ?: a.slot
        if (keysFor(a, old, listOfNotNull(mine)).none { it == a.data }) throw LedgerException("The old password is wrong.")
        if (new.length < SHORTEST) throw LedgerException("Choose a password with at least 8 characters.")
        val given = AccountKeys.of(a.email, new, iterations)
        // Somebody who knew the old password may have kept the key, so the copies get another one.
        val (key, slot) = newKey(s, token, a.user, given.data, mine?.zero == true || mine?.email.isNullOrEmpty())
            .let { (k, x) -> k to x.copy(zero = mine?.zero == true) }
        val before = s.copies(token, a.user)
        // The photos up there open only with the old password. Whatever is missing here comes down before they go.
        fetchPhotos(s, token, a); now.value = CloudState.Idle
        val at = Clock.now()
        val name = AccountService.name(at, slot.keyId, settings.phoneId())
        val bundle = backup.bundle(emptyList())
        write(s, token, a.user, slot)
        s.upload(token, a.user, name, backup.seal(bundle, key))
        if (a.secret.isNotEmpty()) try { s.changeSecret(token, given.secret) } catch (e: LedgerException) { runCatching { s.delete(token, a.user, listOf(name)); forgetKeys(s, token, a.user, listOf(slot.keyId)) }; throw e }
        save((load() ?: a).copy(data = key, slot = slot, secret = if (a.secret.isEmpty()) "" else given.secret, login = if (a.secret.isEmpty()) "" else given.data))
        met.clear(); met.add(name, bundle, backup.mark(backup.open(bundle)))
        keeper.keep(a.user, key)
        settings.update { it.copy(lastAccountBackupAt = at, accountKeyHere = false) }
        s.delete(token, a.user, before.map { it.name })
        s.deletePhotos(token, a.user, s.photos(token, a.user).keys)
        // Whatever opened the old key, its recovery code included, opens nothing any more. Copies that were put aside keep theirs.
        forgetKeys(s, token, a.user, before.map { it.keyId }.distinct() - slot.keyId - aside(s, token, a.user).map { it.keyId }.toSet())
        sendPhotos(s, token, saved())
    } }

    suspend fun logOut() = one.withLock { withContext(Dispatchers.IO) {
        // A key that nothing else opens stays with Google services.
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
        try { s.recoveryDrop(token, null) } catch (_: LedgerException) { }
        s.deleteAccount(token)
        keeper.forget(a.user)
        forget()
    } }

    private suspend fun forget() {
        file.delete()
        waiting.delete()
        met.clear()
        settings.update { it.copy(accountEmail = "", accountReady = false, accountSeparate = false, accountProblem = false, accountKeyHere = false, accountLoading = false, accountLater = false, accountReset = false, lastAccountBackupAt = 0) }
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
    suspend fun backUpQuietly(): Boolean = try { meet(); false } catch (e: CancellationException) { throw e } catch (e: LedgerException) { e.key == AccountService.OFFLINE } catch (e: Exception) { app.mizan.budget.platform.Diagnostics.error(app.mizan.core.domain.ErrorKind.ACCOUNT, e); false }

    /** While the app is in front: has another phone written something? */
    suspend fun lookQuietly() { val c = settings.now(); if (c.accountReady && c.accountBackup && !c.accountProblem && c.onboarded && !c.demo) try { meet(send = false) } catch (e: CancellationException) { throw e } catch (_: Exception) { } }

    companion object {
        private const val CHAIN = 60
        private const val SLOTS = "keys"
        /** How the files of [mirror] begin in Google Drive. */
        const val MIRROR = "account-"
        private val SLOT = Regex("([0-9a-f]{12})(?:-([0-9]{13}))?\\.json")
        private const val UNFINISHED = "The login was not finished. Try again."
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
