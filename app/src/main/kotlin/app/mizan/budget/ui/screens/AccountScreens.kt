package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.CloudDownload
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PhoneAndroid
import app.mizan.budget.ui.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.BuildConfig
import app.mizan.budget.account.AccountCopy
import app.mizan.budget.account.AccountRepository
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.family.FamilyServer
import app.mizan.budget.platform.Schedule
import app.mizan.budget.ui.AppLock
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroButton
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.math.CalendarDate
import app.mizan.core.parsing.Numerals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

class AccountViewModel(
    private val context: Context,
    private val account: AccountRepository,
    private val settings: SettingsStore,
    private val db: MizanDatabase,
    private val lock: AppLock,
    private val backup: app.mizan.budget.backup.BackupManager,
    private val people: app.mizan.budget.data.PeopleRepository,
    private val drive: app.mizan.budget.account.MirrorStore? = null,
) : MizanViewModel() {
    val arrived: StateFlow<Uri?> = account.arrived
    private val working = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = working
    private val found = MutableStateFlow<List<AccountCopy>?>(null)
    /** Null until the server was asked. */
    val copies: StateFlow<List<AccountCopy>?> = found

    /** Which copies come from here. */
    val phone: StateFlow<String> = flow { emit(settings.phoneId()) }.keep("")

    private fun busyWork(after: () -> Unit = {}, block: suspend () -> Unit) = work(after) {
        working.value = true
        try { block() } finally { working.value = false }
    }

    fun signUp(email: String, password: String) = busyWork { account.signUp(email, password); Messages.show("Account created"); entered(); offerCode() }
    fun logIn(email: String, password: String) = busyWork { account.logIn(email, password); entered() }
    fun setPassword(password: String, done: () -> Unit = {}) = busyWork(done) {
        val open = settings.now().accountReady
        account.setPassword(password)
        if (open) { ways.value = account.health(); Messages.show("Saved") } else entered()
        offerCode()
    }

    // ---- ways back to the data

    private val ways = MutableStateFlow<AccountRepository.Health?>(null)
    val health: StateFlow<AccountRepository.Health?> = ways
    private val tried = MutableStateFlow<AccountRepository.Drill?>(null)
    val drill: StateFlow<AccountRepository.Drill?> = tried
    /** A recovery code that was just made and waits to be written down. */
    private val offered = MutableStateFlow("")
    val code: StateFlow<String> = offered
    fun codeSeen() { offered.value = "" }
    /** Made together with a password, while somebody thinks about it anyway. Never in the way: it can wait. */
    private suspend fun offerCode() { if (settings.now().accountReady && account.health()?.code == false) try { offered.value = account.newRecoveryKey() } catch (_: app.mizan.core.data.LedgerException) { }; ways.value = account.health() }

    fun forgot(email: String, sent: () -> Unit) = busyWork(sent) { account.sendReset(email); lock.expectReturn() }
    fun finishReset(password: String) = busyWork {
        val open = account.finishReset(password)
        if (open) { Messages.show("Your new password is saved. Nothing was lost."); if (settings.now().accountLoading) entered(); offerCode() }
        else Messages.show("Your new password is saved. The copies still need the password they were made with, or your recovery code.")
    }
    fun dropReset() = work { account.dropReset() }
    fun zeroKnowledge(on: Boolean) = busyWork { account.zeroKnowledge(on); ways.value = account.health(); Messages.show(if (on) "Email recovery is off. Only your password or your recovery code opens your copies now." else "Email recovery is on.") }
    fun runDrill() = busyWork { tried.value = null; tried.value = account.drill() }
    fun drillSeen() { tried.value = null }

    private suspend fun withDrive(consent: (android.app.PendingIntent) -> Unit, block: suspend (app.mizan.budget.account.MirrorStore) -> Unit) {
        val store = drive ?: return
        try { block(store) } catch (e: app.mizan.budget.backup.DriveBlobStore.NeedsConsent) { withContext(Dispatchers.Main) { lock.expectReturn(); consent(e.intent) } }
        catch (e: java.io.IOException) { app.mizan.budget.platform.Diagnostics.error(app.mizan.core.domain.ErrorKind.DRIVE, e); Messages.show("Google Drive could not be reached. Check your internet connection and try again.") }
        catch (e: com.google.android.gms.common.api.ApiException) { app.mizan.budget.platform.Diagnostics.error(app.mizan.core.domain.ErrorKind.DRIVE, e); Messages.show("Google Drive could not be connected. This version of the app may not support it. You can use Save backup instead.") }
    }
    fun connectDrive(consent: (android.app.PendingIntent) -> Unit) = busyWork {
        withDrive(consent) { store ->
            // Asks for the permission first. Only then is the switch true.
            store.list(); settings.update { it.copy(driveMirror = true) }
            account.mirror(store); Messages.show("Google Drive is connected and holds a copy.")
        }
    }
    fun disconnectDrive() = work { settings.update { it.copy(driveMirror = false) } }
    fun loadDrive(secret: String, consent: (android.app.PendingIntent) -> Unit, done: () -> Unit) = busyWork { withDrive(consent) { store -> loaded(account.fromMirror(store, secret) ?: throw app.mizan.core.data.LedgerException("There is no copy of this account in Google Drive.")); withContext(Dispatchers.Main) { done() } } }
    private suspend fun loaded(back: AccountRepository.Welcome) {
        matchBaseCurrency(db, settings)
        val undo = back.undo
        if (undo == null) Messages.show("Your data is back. Items: %1", "${back.rows}")
        else Messages.show("Your account and this phone are one ledger now. Added from this phone: %1", "${back.added}", undo = { backup.rollback(undo); settings.update { it.copy(onboarded = true) } })
        Schedule.accountCopy(context, 0)
    }

    /** What the page of the password knows about the copies that wait. */
    sealed interface Look { data object Unknown : Look; data object None : Look; data class Found(val x: AccountRepository.Locked) : Look }
    private val looked = MutableStateFlow<Look>(Look.Unknown)
    val look: StateFlow<Look> = looked
    /** What came of asking Google services for the key: null while nobody asked. */
    enum class Search { RUNNING, NOTHING }
    private val searching = MutableStateFlow<Search?>(null)
    val search: StateFlow<Search?> = searching
    private val aside = MutableStateFlow<List<AccountCopy>>(emptyList())
    /** Copies nobody could open, put aside when somebody started fresh. */
    val old: StateFlow<List<AccountCopy>> = aside

    private suspend fun find(): Look = (account.locked()?.let { Look.Found(it) } ?: Look.None).also { looked.value = it }
    /** Only to explain. Without a connection the page works all the same. */
    fun lookAtCopies() = work { searching.value = null; try { find() } catch (_: app.mizan.core.data.LedgerException) { looked.value = Look.Unknown } }

    /**
     * Nobody is held up at the password. With copies in the account [ask] says what there is to choose, without any the phone makes a key of
     * its own, and when the account does not answer the question simply waits in Settings.
     */
    fun skip(ask: () -> Unit, home: () -> Unit) {
        if (looked.value is Look.Found) return ask()
        busyWork {
            val there = try { find() } catch (_: app.mizan.core.data.LedgerException) { null }
            if (there is Look.Found) withContext(Dispatchers.Main) { ask() }
            else if (there == null) { account.later(true); Messages.show("Cloud sync is paused until the account can be reached."); withContext(Dispatchers.Main) { home() } }
            else {
                if (account.ownKey()) { Messages.show("Copies are on. Google services on this phone keep the key."); if (settings.now().onboarded) Schedule.accountCopy(context, 0) }
                else Messages.show("Nothing is saved in your account yet. Choose a password under Account when you like.")
                withContext(Dispatchers.Main) { home() }
            }
        }
    }
    fun later(remind: Boolean, home: () -> Unit) = work(home) { account.later(remind); Messages.show(if (remind) "Cloud sync is paused. You find your account in Settings." else "You go on without the account. The copies in it stay as they are.") }

    /** Whether Google services have a key after all. */
    fun searchKey(home: () -> Unit) = busyWork {
        searching.value = Search.RUNNING
        val ok = try { account.recover() } catch (e: Exception) { searching.value = null; throw e }
        searching.value = if (ok) null else Search.NOTHING
        if (ok) { entered(); withContext(Dispatchers.Main) { home() } }
    }
    fun recoverWith(code: String, home: () -> Unit) = busyWork(home) { account.recoverWith(code); entered() }
    fun startFresh(password: String, home: () -> Unit) = busyWork(home) {
        account.startFresh(password)
        if (settings.now().accountLoading) entered()
        else {
            if (settings.now().let { it.onboarded && !it.demo }) Schedule.accountCopy(context, 0)
            Messages.show("Your account starts fresh. The old copies were put aside, and what is on this phone is saved from now on.")
        }
    }
    fun recoveryKey() = busyWork { offered.value = account.newRecoveryKey(); ways.value = account.health() }
    fun openOld(secret: String, done: () -> Unit) = busyWork(done) {
        val back = account.openOld(secret); val undo = back.undo
        matchBaseCurrency(db, settings)
        Messages.show("The old copy was added. Items: %1", "${back.rows}", undo = undo?.let { u -> { backup.rollback(u); settings.update { it.copy(onboarded = true) } } })
        Schedule.accountCopy(context, 0)
    }
    fun deleteOld() = busyWork { account.deleteOld(); aside.value = emptyList(); Messages.show("Old copies deleted") }
    /** Loads what the account holds, after a first try without a connection. */
    fun again() = busyWork { entered() }
    fun google(open: (String) -> Unit) = busyWork {
        val page = account.googlePage()
        withContext(Dispatchers.Main) { lock.expectReturn(); open(page) }
    }

    fun sendCode(phone: String, sent: (String) -> Unit) = busyWork { val bot = account.sendCode(phone); withContext(Dispatchers.Main) { sent(bot) } }
    fun checkCode(phone: String, code: String) = busyWork { account.checkCode(phone, code); if (settings.now().accountReady) entered() }
    /** Leaving for Telegram and coming back with the code should not ask for the PIN each time. */
    fun leaving() = lock.expectReturn()

    fun returned(link: Uri) {
        account.arrived.value = null
        busyWork { account.finishGoogle(link); if (settings.now().let { it.accountReady && !it.accountReset }) entered() }
    }

    /** What the account and this phone are doing right now. */
    val cloud: StateFlow<app.mizan.budget.account.CloudState> = account.state

    /** Whoever comes back finds everything again without being asked. What was written on this phone before is kept in any case. */
    private suspend fun entered() {
        val back = account.welcomeBack()
            // The account is empty. If this Google account already allowed it, its Drive is looked at without asking anything.
            ?: try { drive?.let { account.fromMirror(it) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        if (back != null) loaded(back) else if (settings.now().let { it.onboarded && !it.demo }) { Messages.show("What is on this phone is saved in your account now"); Schedule.accountCopy(context, 0) }
        found.value = account.copies(); aside.value = account.setAside(); ways.value = account.health()
    }

    fun publish(handle: String, byEmail: Boolean, done: () -> Unit = {}) = busyWork(done) { people.publish(handle, byEmail); Messages.show("Saved") }

    fun load() = work { if (settings.now().accountReady) { found.value = account.copies(); aside.value = account.setAside(); ways.value = account.health() } }

    fun backUp() = busyWork { account.backUp(); found.value = account.copies(); Messages.show("Encrypted copy saved to your account") }

    fun restore(c: AccountCopy) = busyWork {
        val rows = account.restore(c)
        settings.update { it.copy(onboarded = true, demo = false, seenVersion = BuildConfig.VERSION_CODE) }
        matchBaseCurrency(db, settings)
        Messages.show("Your data is back. Items: %1", "$rows")
    }

    fun changePassword(old: String, new: String, done: () -> Unit) = busyWork(done) { account.changePassword(old, new); found.value = account.copies(); Messages.show("Password changed"); offerCode() }
    fun logOut() = busyWork { account.logOut(); found.value = null; ways.value = null }
    fun delete() = busyWork { account.deleteAccount(); found.value = null; Messages.show("Account deleted. Your data is still on this phone.") }
    fun automatic(on: Boolean) = work { settings.update { it.copy(accountBackup = on) }; if (on) Schedule.accountCopy(context, 0) }

    fun server(url: String, key: String, done: () -> Unit) = work(done) {
        val address = if (url.isBlank() && key.isBlank()) "" else FamilyServer.address(url, key).also(FamilyServer::check)
        settings.update { it.copy(accountServer = address) }
    }
}

@Composable
private fun moment(at: Long): String { val f = fmt; val o = Clock.offset(at); return f.date(CalendarDate.fromUtcMillis(at, o)) + " " + f.time(at, o) }

/** The same page during the first start and later, so [onBack] leads to wherever it was opened. */
@Composable
fun AccountScreen(c: AppSettings, vm: AccountViewModel, onSkip: (() -> Unit)? = null, onHome: (() -> Unit)? = null, onBack: () -> Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val link by vm.arrived.collectAsStateWithLifecycle()
    val cloud by vm.cloud.collectAsStateWithLifecycle()
    LaunchedEffect(link) { link?.let(vm::returned) }
    LaunchedEffect(c.accountEmail, c.accountReady) { if (c.accountReady) vm.load() }
    val code by vm.code.collectAsStateWithLifecycle()
    if (code.isNotEmpty()) RecoverySheet(code) { vm.codeSeen() }
    Screen(t("Account"), onBack, help = HelpPage.ACCOUNT) { inner ->
        // Each of these is a page of its own, so it starts at its top and not where the form before it was left.
        androidx.compose.runtime.key(c.accountReset, c.accountEmail.isEmpty(), c.accountReady) { ScreenList(inner) {
            val back = cloud as? app.mizan.budget.account.CloudState.Restoring
            if (back != null) { item(key = "back") { WelcomeBack(back) }; return@ScreenList }
            if (busy) item(key = "busy") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            when {
                c.accountReset && c.accountEmail.isNotEmpty() -> item(key = "reset") { NewPassword(c, vm, busy) }
                // Nobody has to make an account, and nobody has to choose a password to go on.
                c.accountEmail.isEmpty() -> item(key = "enter") {
                    if (onSkip != null) TextButton(onSkip, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("account_skip")) { Text(t("Skip, go on without an account")) }
                    EnterAccount(c, vm, busy)
                }
                !c.accountReady -> item(key = "password") { BackupPassword(c, vm, busy, onHome ?: onSkip ?: onBack) }
                // Going on now could start an empty budget beside the one that waits in the account.
                c.accountLoading && !busy -> item(key = "waiting") { Waiting(vm, if (c.onboarded) null else onSkip ?: onBack) }
                else -> {
                    item(key = "mine") { MyAccount(c, vm, busy) }
                    item(key = "health") { BackupHealth(c, vm, busy) }
                    item(key = "friends") { Friends(c, vm, busy) }
                    item(key = "copies") { Copies(vm, busy) }
                    item(key = "old") { OldCopies(vm, busy) }
                    item(key = "manage") { ManageAccount(c, vm, busy) }
                }
            }
            // During the first start there is still a budget to set up.
            if (!c.onboarded && c.accountReady && !c.accountLoading) item(key = "on") { Button(onBack, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("account_continue")) { Text(t("Continue")) } }
        } }
    }
}

/** Nothing to decide and nothing to press: what was saved comes back by itself. */
@Composable
private fun WelcomeBack(x: app.mizan.budget.account.CloudState.Restoring) {
    val f = fmt
    HeroCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 20.dp).testTag("welcome_back"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Rounded.CloudDownload, null, Modifier.size(44.dp))
            Text(t("Welcome back"), style = MaterialTheme.typography.headlineSmall, color = LocalContentColor.current)
            HeroText(if (x.all == 0) t("Restoring your data…") else t("Restoring your photos: %1 of %2", f.digits("${x.photos}"), f.digits("${x.all}")))
            if (x.all == 0) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ x.photos.toFloat() / x.all }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Waiting(vm: AccountViewModel, onFresh: (() -> Unit)?) {
    SectionCard(color = MaterialTheme.colorScheme.secondaryContainer) {
        CardTitle(t("Your data could not be loaded yet"))
        Text(t("You are logged in, but the account did not answer. Check the connection and try again. Nothing in your account was changed."), style = MaterialTheme.typography.bodyMedium)
        Button({ vm.again() }, Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 52.dp).testTag("account_again")) { Text(t("Try again")) }
        if (onFresh != null) TextButton(onFresh, Modifier.fillMaxWidth()) { Text(t("Set up now, load it later")) }
    }
}

/** What would be left if the phone were gone, in one look, and each gap one tap from being closed. */
@Composable
private fun BackupHealth(c: AppSettings, vm: AccountViewModel, busy: Boolean) {
    val x by vm.health.collectAsStateWithLifecycle()
    val cloud by vm.cloud.collectAsStateWithLifecycle()
    val drill by vm.drill.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    var loading by rememberSaveable { mutableStateOf(false) }
    val consent = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()) { r -> if (r.resultCode == android.app.Activity.RESULT_OK) vm.connectDrive { } }
    fun ask(p: android.app.PendingIntent) = consent.launch(androidx.activity.result.IntentSenderRequest.Builder(p.intentSender).build())
    val offline = remember(c.lastAccountBackupAt, busy) { runCatching { context.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork == null }.getOrDefault(false) }
    SectionCard(Modifier.testTag("backup_health")) {
        CardTitle(t("Backup health"))
        Health(
            t("Cloud account"), c.lastAccountBackupAt > 0 && !c.accountProblem,
            when {
                cloud == app.mizan.budget.account.CloudState.Saving -> t("Saving…")
                offline -> t("Offline. Changes wait and go out later.")
                c.lastAccountBackupAt == 0L -> t("No copy from this phone yet.")
                Clock.now() - c.lastAccountBackupAt < 120_000 -> t("Synced just now")
                else -> t("Last copy: %1", moment(c.lastAccountBackupAt))
            },
        )
        val email = x?.email == true
        Health(
            t("Email recovery"), email,
            when { x == null -> t("Loading"); x!!.zero -> t("Off. You chose zero-knowledge only."); !email -> t("Off. A lost password would lock your copies."); c.accountEmail.startsWith("+") -> t("Ready. A login with your number opens your copies."); else -> t("Ready for %1", c.accountEmail) },
            if (x != null && !email && !x!!.zero) t("Turn on") else null, "health_email", !busy,
        ) { vm.zeroKnowledge(false) }
        Health(t("Recovery code"), x?.code == true, if (x?.code == true) t("Made. It opens your copies without an email or Google.") else t("None yet"), if (x?.code == true) t("Make a new one") else t("Make one"), "health_code", !busy) { vm.recoveryKey() }
        Health(t("Backup password"), x?.password == true, if (x?.password == true) t("Chosen") else t("None. You do not need one."), if (x?.password == false) t("Choose") else null, "health_password", !busy) { choosing = true }
        Health(
            t("Google Drive"), c.driveMirror && c.lastMirrorAt > 0,
            when { !c.driveMirror -> t("A second copy in your own Drive, locked in the same way."); c.lastMirrorAt == 0L -> t("Connected. The first copy is on its way."); else -> t("Connected. Last saved %1", moment(c.lastMirrorAt)) },
            if (c.driveMirror) t("Disconnect") else t("Connect"), "health_drive", !busy,
        ) { if (c.driveMirror) vm.disconnectDrive() else vm.connectDrive(::ask) }
        VSpace(8.dp)
        OutlinedButton({ vm.runDrill() }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("health_test"), enabled = !busy) { Text(t("Test recovery on a new phone")) }
        LinkButton({ loading = true }, enabled = !busy) { Text(t("Load a copy from Google Drive")) }
    }
    drill?.let { d -> DrillSheet(d) { vm.drillSeen() } }
    if (choosing) {
        var new by remember { mutableStateOf("") }; var again by remember { mutableStateOf("") }
        FormSheet(t("Choose a password"), { choosing = false }, t("Save"), !busy && new.length >= AccountRepository.SHORTEST && new == again, { vm.setPassword(new) { choosing = false } }) {
            Hint(t("One more way to open your copies. If you forget it, the others still work."))
            SecretBox(new, { new = it }, t("New password, at least 8 characters")); SecretBox(again, { again = it }, t("Repeat the password"))
        }
    }
    if (loading) {
        var secret by remember { mutableStateOf("") }
        FormSheet(t("Load a copy from Google Drive"), { loading = false }, t("Load it"), !busy, { vm.loadDrive(secret, ::ask) { loading = false } }) {
            Hint(t("What it holds is added to this phone. The password is only needed if the copy was locked by another account."))
            SecretBox(secret, { secret = it }, t("Password or recovery code (optional)"))
        }
    }
}

@Composable
private fun Health(name: String, good: Boolean, about: String, action: String? = null, tag: String = "", enabled: Boolean = true, onClick: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (good) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (good) t("Ready") else t("Missing"), Modifier.size(22.dp), tint = if (good) app.mizan.budget.ui.moneyColors.income else MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleMedium); Hint(about) }
        if (action != null) LinkButton(onClick, Modifier.testTag(tag), enabled = enabled) { Text(action) }
    }
}

/** The answer to "what if my phone is gone tomorrow?". */
@Composable
private fun DrillSheet(d: AccountRepository.Drill, onDismiss: () -> Unit) {
    val f = fmt
    FormSheet(if (d.ready) t("You could restore everything now") else t("Something is still missing"), onDismiss) {
        Health(t("Newest copy"), d.rows > 0, if (d.rows > 0) t("From %1. It was loaded and opened just now. Items: %2", moment(d.copyAt), f.digits("${d.rows}")) else t("There is no copy yet that this account can open. Tap Save a copy now."))
        Health(t("Photos and documents"), d.photosMissing == 0, if (d.photosMissing == 0) t("All of them are in the account.") else t("Not in the account yet: %1", f.digits("${d.photosMissing}")))
        Health(t("Email recovery"), d.email, if (d.email) t("Log in with Google or tap the link in an email, and your copies open.") else t("Off"))
        Health(t("Recovery code"), d.code, if (d.code) t("It opens your copies without an email or Google.") else t("None yet"))
        Health(t("Backup password"), d.password, if (d.password) t("Chosen") else t("None. You do not need one."))
        CardTitle(t("On the new phone"))
        Hint(t("Install Mizan, tap Log in, and use the same account. Everything comes back by itself: entries, accounts, budgets, goals, photos, documents, your Home and your theme."))
        Button(onDismiss, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("drill_ok")) { Text(t("Got it")) }
    }
}

/** Behind the link of the email. */
@Composable
private fun NewPassword(c: AppSettings, vm: AccountViewModel, busy: Boolean) {
    var new by remember { mutableStateOf("") }; var again by remember { mutableStateOf("") }
    SectionCard {
        CardTitle(t("Set a new password"))
        Text(t("Logged in as %1", c.accountEmail), style = MaterialTheme.typography.bodyMedium)
        VSpace(6.dp)
        Hint(if (c.accountReady) t("Your copies are open. The new password locks the same data again, so nothing is lost.") else t("The email opens your account. These copies were locked before email recovery was on, so they also need their old password or your recovery code."))
        VSpace(10.dp)
        SecretBox(new, { new = it }, t("New password, at least 8 characters")); VSpace(8.dp); SecretBox(again, { again = it }, t("Repeat the password"))
        VSpace(12.dp)
        Button({ vm.finishReset(new) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("reset_save"), enabled = !busy && new.length >= AccountRepository.SHORTEST && new == again) { Text(t("Save")) }
        LinkButton({ vm.dropReset() }, Modifier.testTag("reset_later")) { Text(t("Not now")) }
    }
}

@Composable
private fun ForgotSheet(vm: AccountViewModel, busy: Boolean, email: String, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf(email) }
    var sent by rememberSaveable { mutableStateOf(false) }
    FormSheet(t("Forgot your password?"), onDismiss) {
        if (!sent) {
            Hint(t("You get an email with a link. Tap it on this phone, and choose a new password in Mizan. Your data stays."))
            TextBox(typed, { typed = it.trim().take(120) }, t("Email"), Modifier.testTag("forgot_email"), keyboard = KeyboardType.Email)
            Button({ vm.forgot(typed) { sent = true } }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("forgot_send"), enabled = !busy && typed.isNotEmpty()) { Text(t("Send reset email")) }
        } else {
            Hint(t("If %1 has an account, the email is on its way. Look in the spam folder too. The link works for one hour, on this phone.", typed), Modifier.testTag("forgot_sent"))
            Button(onDismiss, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(t("Got it")) }
            LinkButton({ sent = false }) { Text(t("Send it again")) }
        }
    }
}

@Composable
private fun EnterAccount(c: AppSettings, vm: AccountViewModel, busy: Boolean) {
    val links = LocalUriHandler.current
    var creating by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf(false) }
    var calling by rememberSaveable { mutableStateOf(false) }
    val ready = AccountRepository.address(c).isNotEmpty()
    var forgot by rememberSaveable { mutableStateOf(false) }
    if (forgot) ForgotSheet(vm, busy, email) { forgot = false }
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard {
            CardTitle(t("Your data on every phone"))
            Hint(t("Optional. An account keeps an encrypted copy of everything, so you can log in on another phone and go on there. Log in with Google and there is no password to remember."))
        }
        if (!ready) SectionCard(color = MaterialTheme.colorScheme.secondaryContainer) {
            CardTitle(t("No account server yet"))
            Text(t("This version was built without one. Enter the address and public key of a free Supabase project to use accounts now."), style = MaterialTheme.typography.bodyMedium)
            Button({ server = true }, Modifier.padding(top = 10.dp).testTag("account_server")) { Text(t("Connect a server")) }
        }
        SectionCard {
            OutlinedButton({ vm.google { page -> runCatching { links.openUri(page) }.onFailure { Messages.show("No browser was found on this phone.") } } }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("account_separate"), enabled = ready && !busy) {
                Icon(Icons.Rounded.AccountCircle, null, Modifier.padding(end = 8.dp).size(20.dp)); Text(t("Continue with Google"))
            }
            VSpace(8.dp)
            OutlinedButton({ calling = !calling }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("account_phone"), enabled = ready && !busy) {
                Icon(Icons.Rounded.PhoneAndroid, null, Modifier.padding(end = 8.dp).size(20.dp)); Text(t("Continue with a phone number"))
            }
            if (calling) PhoneLogin(vm, busy)
            Text(t("or with your email"), Modifier.align(Alignment.CenterHorizontally).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Segments(listOf(false, true), creating, { if (it) t("Create account") else t("Log in") }, { if (it) "account_new" else "account_old" }) { creating = it }
            VSpace(10.dp)
            TextBox(email, { email = it.trim().take(120) }, t("Email"), Modifier.testTag("account_email"), keyboard = KeyboardType.Email)
            VSpace(8.dp)
            SecretBox(password, { password = it }, if (creating) t("Password, at least 8 characters") else t("Password"))
            if (creating) { VSpace(8.dp); SecretBox(repeat, { repeat = it }, t("Repeat the password")) }
            VSpace(12.dp)
            Button(
                { if (creating) vm.signUp(email, password) else vm.logIn(email, password) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("account_go"),
                enabled = ready && !busy && email.isNotEmpty() && password.length >= AccountRepository.SHORTEST && (!creating || password == repeat),
            ) { Text(if (creating) t("Create account") else t("Log in")) }
            if (creating) Hint(t("If you forget it, an email to this address opens your account and your copies again. For that, the server keeps a secret that could open them. You can turn this off later."), Modifier.padding(top = 8.dp))
            else LinkButton({ forgot = true }, Modifier.align(Alignment.CenterHorizontally).testTag("account_forgot"), enabled = ready) { Text(t("Forgot password?")) }
        }
        if (ready) LinkButton({ server = true }) { Text(t("Account server")) }
    }
    if (server) ServerForm(c, vm) { server = false }
}

/** The number, then the code. The first time, Telegram has to be told which number belongs to whom. */
@Composable
private fun PhoneLogin(vm: AccountViewModel, busy: Boolean) {
    val links = LocalUriHandler.current
    var phone by rememberSaveable { mutableStateOf("") }
    var bot by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    androidx.compose.foundation.layout.Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextBox(phone, { phone = it.take(24); bot = ""; code = "" }, t("Phone number"), Modifier.testTag("account_number"), keyboard = KeyboardType.Phone)
        if (bot.isEmpty()) {
            Button({ vm.sendCode(phone) { bot = it } }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("account_send"), enabled = !busy && phone.length > 6) { Text(t("Send me a code")) }
            Hint(t("The code comes as a Telegram message, because an SMS is never free."))
        } else {
            Hint(t("Open Telegram and read the code there. The first time, press Start and then Share my number."))
            OutlinedButton({ vm.leaving(); runCatching { links.openUri(bot) }.onFailure { Messages.show("Telegram could not be opened on this phone.") } }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("account_telegram")) { Text(t("Open Telegram")) }
            TextBox(code, { code = Numerals.normalize(it).filter(Char::isDigit).take(8) }, t("Code from the message"), Modifier.testTag("account_code"), keyboard = KeyboardType.Number)
            Button({ vm.checkCode(phone, code) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("account_check"), enabled = !busy && code.length >= 6) { Text(t("Log in")) }
            LinkButton({ vm.sendCode(phone) { bot = it } }, enabled = !busy) { Text(t("Send a new code")) }
        }
    }
}

/** Neither Google nor a phone number gives a password, and without one the copies could not be encrypted. */
@Composable
private fun BackupPassword(c: AppSettings, vm: AccountViewModel, busy: Boolean, onHome: () -> Unit) {
    val f = fmt
    var password by remember { mutableStateOf("") }
    var skipping by rememberSaveable { mutableStateOf(false) }
    var lost by rememberSaveable { mutableStateOf(false) }
    val look by vm.look.collectAsStateWithLifecycle()
    LaunchedEffect(c.accountEmail) { vm.lookAtCopies() }
    val found = (look as? AccountViewModel.Look.Found)?.x
    SectionCard {
        CardTitle(t("Backup password"))
        Text(t("Logged in as %1", c.accountEmail), style = MaterialTheme.typography.bodyMedium)
        VSpace(6.dp)
        if (found == null) Hint(t("One more step. This password encrypts your data. If you used this account before, enter the same one."))
        else {
            Hint(t("Encrypted copies in your account: %1. The newest is from %2. Enter the password they were saved with.", f.digits("${found.count}"), moment(found.newest.at)), Modifier.testTag("copies_found"))
            Hint(t(lockedWith(found)), Modifier.padding(top = 4.dp))
        }
        VSpace(10.dp)
        SecretBox(password, { password = it }, t("Password, at least 8 characters"))
        VSpace(12.dp)
        Button({ vm.setPassword(password) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("password_go"), enabled = !busy && password.length >= AccountRepository.SHORTEST) { Text(t("Continue")) }
        VSpace(8.dp)
        // These two are the way out, so nothing may switch them off: not an empty box, and not something that is still loading.
        OutlinedButton({ vm.skip({ skipping = true }, onHome) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("password_skip")) { Text(t("Skip for now")) }
        if (found == null) Hint(t("Without a password, Google services on this phone keep a key for you, if they can. If not, nothing is saved in your account until you choose one."), Modifier.padding(top = 6.dp))
        if (look != AccountViewModel.Look.None) LinkButton({ lost = true }, Modifier.testTag("password_lost")) { Text(t("I lost the old password")) }
        LinkButton({ vm.logOut() }) { Text(t("Log out")) }
    }
    if (skipping) FormSheet(t("Go on without the password?"), { skipping = false }) {
        Hint(t("Your account has copies that are locked with another password. They stay as they are, and nothing is written over them."))
        Way(t("Continue on this phone only"), t("Open the app now. The old copies in your account are not touched."), Icons.Rounded.PhoneAndroid, "skip_local") { skipping = false; vm.later(false, onHome) }
        Way(t("Enter the password later"), t("Open the app now. A note in Settings reminds you."), Icons.Rounded.Key, "skip_later") { skipping = false; vm.later(true, onHome) }
    }
    if (lost) LostPassword(c, vm, busy, found, onHome) { lost = false }
}

@Composable
private fun Way(title: String, about: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String, onClick: () -> Unit) =
    androidx.compose.foundation.layout.Box(Modifier.testTag(tag)) { NavRow(title, icon, about) { onClick() } }

private fun lockedWith(x: AccountRepository.Locked): String = when (x.slot?.type) {
    null -> "They come from an older version of Mizan, which did not note whether a password or a key of the phone locked them."
    app.mizan.budget.account.KeySlotType.PASSWORD -> "They were locked with a password."
    app.mizan.budget.account.KeySlotType.BLOCK_STORE -> "No password was ever chosen for them. Google services on the phone that made them kept the key."
    app.mizan.budget.account.KeySlotType.RECOVERY_KEY -> "A recovery code was made for them."
}

/** Three ways out, the ones that lose nothing first. */
@Composable
private fun LostPassword(c: AppSettings, vm: AccountViewModel, busy: Boolean, found: AccountRepository.Locked?, onHome: () -> Unit, onDismiss: () -> Unit) {
    val search by vm.search.collectAsStateWithLifecycle()
    var code by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var sure by rememberSaveable { mutableStateOf(false) }
    val home = { onDismiss(); onHome() }
    LaunchedEffect(Unit) { vm.searchKey(home) }
    FormSheet(t("Get back into your account"), onDismiss) {
        if (found != null) Hint(t("Newest copy: %1", moment(found.newest.at)) + ". " + t(lockedWith(found)))
        val links = LocalUriHandler.current
        var mailing by rememberSaveable { mutableStateOf(false) }
        if (mailing) ForgotSheet(vm, busy, c.accountEmail) { mailing = false }
        val mail = c.accountEmail.contains('@')
        CardTitle(t("1. Show that it is you"))
        when (search) {
            AccountViewModel.Search.RUNNING -> { Hint(t("Looking for the key…")); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            AccountViewModel.Search.NOTHING -> Hint(
                if (found?.slot?.email?.isNotEmpty() == true) t("Log in with Google again, or tap the link in an email. Then your copies open by themselves.")
                else t("These copies were made before email recovery was on, so neither Google nor an email can open them. No key was found on this phone either."), Modifier.testTag("key_nothing"),
            )
            null -> Hint(t("If an earlier installation kept a key, your copies open without a password."))
        }
        // An email that could not open these copies would only raise hopes. It still gives an email login a new password.
        if (found?.slot?.email?.isNotEmpty() == true || !c.accountSeparate) {
            if (c.accountSeparate && mail) OutlinedButton({ vm.google { page -> runCatching { links.openUri(page) }.onFailure { Messages.show("No browser was found on this phone.") } } }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("lost_google"), enabled = !busy) { Text(t("Continue with Google")) }
            if (mail) OutlinedButton({ mailing = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("lost_email"), enabled = !busy) { Text(t("Send reset email to %1", c.accountEmail)) }
        }
        LinkButton({ vm.searchKey(home) }, Modifier.testTag("key_search"), enabled = search != AccountViewModel.Search.RUNNING) { Text(t("Look again")) }
        CardTitle(t("2. Your recovery code"))
        Hint(t("Only if you made one under Account and wrote it down."))
        TextBox(code, { code = it.take(60) }, t("Recovery code"), Modifier.testTag("recovery_code"), keyboard = KeyboardType.Password)
        OutlinedButton({ vm.recoverWith(code, home) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("recovery_go"), enabled = !busy && code.isNotBlank()) { Text(t("Open with the recovery code")) }
        CardTitle(t("3. Start fresh"))
        Hint(t("Your account saves again from now on. What is on this phone stays and becomes the first new copy."))
        SecretBox(password, { password = it }, t("New password (optional), at least 8 characters"))
        Hint(t("Without one, a login with this account opens the new copies."))
        Button({ sure = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("fresh_start"), enabled = !busy && (password.isEmpty() || password.length >= AccountRepository.SHORTEST)) { Text(t("Start fresh with this account")) }
    }
    if (sure) ConfirmDialog(t("Start fresh?"), t("Your old encrypted copies cannot be read without the old password. They are put aside in your account, so that new ones can be saved. If the password turns up, you can still open them under Account."), t("Start fresh"), { sure = false }, danger = true) { vm.startFresh(password, home) }
}

/** What was put aside by starting fresh. The old password may still turn up. */
@Composable
private fun OldCopies(vm: AccountViewModel, busy: Boolean) {
    val list by vm.old.collectAsStateWithLifecycle()
    val newest = list.firstOrNull() ?: return
    var opening by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    SectionCard(Modifier.testTag("old_copies")) {
        CardTitle(t("Old copies, put aside"))
        Hint(t("They are locked with another password. The newest is from %1.", moment(newest.at)))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            LinkButton({ opening = true }, Modifier.testTag("old_open")) { Text(t("I found the password")) }
            LinkButton({ deleting = true }) { Text(t("Delete"), color = MaterialTheme.colorScheme.error) }
        }
    }
    if (opening) {
        var secret by remember { mutableStateOf("") }
        FormSheet(t("Open the old copies"), { opening = false }, t("Open"), !busy && secret.length >= AccountRepository.SHORTEST, { vm.openOld(secret) { opening = false } }) {
            Hint(t("What they hold is added to this phone. Nothing on it is lost, and Undo takes it back."))
            SecretBox(secret, { secret = it }, t("Old password or recovery code"))
        }
    }
    if (deleting) ConfirmDialog(t("Delete the old copies?"), t("They are removed from the server for good. Your current copies stay."), t("Delete"), { deleting = false }, danger = true) { vm.deleteOld() }
}

/** Shown once, right after it was made. */
@Composable
private fun RecoverySheet(key: String, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val note = t("My recovery code for Mizan: %1", key)
    FormSheet(t("Your recovery code"), onDismiss) {
        Hint(t("It opens your copies if the password is lost, even without an email or Google. Keep it in a password manager, in a note to yourself, or on paper. It is shown only once, and a new one replaces it."))
        androidx.compose.foundation.text.selection.SelectionContainer { Text(key.split('-').chunked(4).joinToString("-\n") { it.joinToString("-") }, Modifier.fillMaxWidth().testTag("recovery_key"), style = MaterialTheme.typography.titleLarge.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, textDirection = androidx.compose.ui.text.style.TextDirection.Ltr)) }
        OutlinedButton({
            context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Mizan", key).apply { description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) } })
            Messages.show("Copied")
        }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t("Copy")) }
        OutlinedButton({
            runCatching { context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, note), null)) }
        }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("recovery_share")) { Text(t("Save to Gmail, Drive or a password manager")) }
        Button(onDismiss, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("recovery_done")) { Text(t("I kept it")) }
    }
}

@Composable
private fun MyAccount(c: AppSettings, vm: AccountViewModel, busy: Boolean) {
    HeroCard(alarm = c.accountProblem) {
        HeroText(if (c.accountEmail.startsWith("+")) t("Logged in with your phone number") else if (c.accountSeparate) t("Logged in with Google") else t("Logged in"))
        Text(c.accountEmail, Modifier.testTag("account_name"), style = MaterialTheme.typography.titleLarge, color = LocalContentColor.current)
        VSpace(4.dp)
        HeroText(if (c.accountProblem) t("Log in again to go on.") else if (c.lastAccountBackupAt == 0L) t("No copy from this phone yet.") else t("Last copy: %1", moment(c.lastAccountBackupAt)))
        VSpace(12.dp)
        if (c.accountProblem) HeroButton(t("Log in again"), Icons.Rounded.AccountCircle) { vm.logOut() }
        else if (c.onboarded) HeroButton(if (busy) t("Loading") else t("Save a copy now"), Icons.Rounded.CloudUpload, Modifier.testTag("account_copy")) { if (!busy) vm.backUp() }
    }
}

/** Being found by friends is off until somebody wants it. */
@Composable
private fun Friends(c: AppSettings, vm: AccountViewModel, busy: Boolean) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val on = c.handle.isNotEmpty() || c.findByEmail
    SectionCard {
        NavRow(t("Friends can find me"), Icons.Rounded.PersonSearch, if (!on) t("Off. Switch it on to share bills by username or email.") else listOfNotNull(c.handle.takeIf { it.isNotEmpty() }?.let { "@$it" }, if (c.findByEmail) c.accountEmail else null).joinToString(" · ")) { editing = true }
    }
    if (editing) {
        var handle by rememberSaveable { mutableStateOf(c.handle) }
        var mail by rememberSaveable { mutableStateOf(c.findByEmail) }
        FormSheet(t("Friends can find me"), { editing = false }, t("Save"), !busy, { vm.publish(handle, mail) { editing = false } }) {
            Hint(t("Somebody who types exactly this can send you an invitation to a shared bill or group. They see nothing else of you."))
            TextBox(handle, { handle = it.trim().lowercase().take(30) }, t("Username (optional)"), Modifier.testTag("account_handle"))
            if (!c.accountEmail.startsWith("+")) SwitchRow(t("By my email address"), mail) { mail = it }
        }
    }
}

@Composable
private fun Copies(vm: AccountViewModel, busy: Boolean) {
    val f = fmt
    val list by vm.copies.collectAsStateWithLifecycle()
    var asked by remember { mutableStateOf<AccountCopy?>(null) }
    val here by vm.phone.collectAsStateWithLifecycle()
    SectionCard {
        CardTitle(t("Copies in your account"))
        Hint(t("Every change is saved within a minute. Loading an older copy replaces what is on this phone, after a safety copy."))
        Hint(t("You can use several phones at the same time. Each one takes over what the others changed, within half a minute while it is open."))
        Hint(t("Photos are saved next to the copies, up to 120 MB, the newest first. A backup file or Google Drive keeps all of them."))
        val l = list
        when {
            l == null -> Hint(t("Loading"), Modifier.padding(top = 8.dp))
            l.isEmpty() -> Hint(t("No copies yet."), Modifier.padding(top = 8.dp))
            else -> l.take(12).forEach { x ->
                ListRow(moment(x.at), subtitle = (if (x.phone == here) t("This phone") else t("Another phone")) + " · " + size(f, x.size), trailing = { LinkButton({ asked = x }, enabled = !busy) { Text(t("Load")) } })
            }
        }
    }
    asked?.let { x -> ConfirmDialog(t("Load this copy?"), t("It replaces everything on this phone with the copy from %1. A safety copy is saved first.", moment(x.at)), t("Load it"), { asked = null }) { vm.restore(x) } }
}

private fun size(f: Formatter, bytes: Long): String = f.digits(if (bytes < 1_000_000) "${(bytes + 999) / 1_000} KB" else "${bytes / 1_000_000}.${bytes % 1_000_000 / 100_000} MB")

@Composable
private fun ManageAccount(c: AppSettings, vm: AccountViewModel, busy: Boolean) {
    var changing by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var strict by rememberSaveable { mutableStateOf(false) }
    var forgot by rememberSaveable { mutableStateOf(false) }
    val x by vm.health.collectAsStateWithLifecycle()
    if (strict) ConfirmDialog(t("Turn email recovery off?"), t("If you lose both the password and the recovery code, nobody can open your copies any more, and neither can you. What is on your phone is not affected."), t("Turn it off"), { strict = false }, danger = true) { vm.zeroKnowledge(true) }
    if (forgot) ForgotSheet(vm, busy, c.accountEmail) { forgot = false }
    SectionCard {
        SwitchRow(t("Save copies automatically"), c.accountBackup, t("Within a minute after a change, when there is a connection.")) { vm.automatic(it) }
        if (x?.password == true) NavRow(if (c.accountSeparate) t("Change the backup password") else t("Change password"), Icons.Rounded.Key) { if (!busy) changing = true }
        SwitchRow(t("Zero-knowledge only"), x?.zero == true, t("Nobody but you can open your copies, the server included. Then no email helps: without the password and the recovery code they stay locked.")) { on -> if (!busy) { if (on) strict = true else vm.zeroKnowledge(false) } }
        NavRow(t("Log out"), Icons.AutoMirrored.Rounded.Logout, t("Your data stays on this phone"), 0xFF5F6F79) { leaving = true }
        NavRow(t("Delete account"), Icons.Rounded.Delete, t("Removes the account and its copies"), 0xFFB5483A) { deleting = true }
    }
    if (leaving) ConfirmDialog(t("Log out?"), t("Your data stays on this phone and in your account. New changes are no longer copied."), t("Log out"), { leaving = false }) { vm.logOut() }
    if (deleting) ConfirmDialog(t("Delete your account?"), t("The account and all its copies are removed from the server. This cannot be undone. Your data on this phone stays."), t("Delete account"), { deleting = false }, danger = true) { vm.delete() }
    if (changing) {
        var old by remember { mutableStateOf("") }
        var new by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        FormSheet(t("Change password"), { changing = false }, t("Save"), !busy && old.isNotEmpty() && new.length >= AccountRepository.SHORTEST && new == again, { vm.changePassword(old, new) { changing = false } }) {
            Hint(t("A new copy from this phone is saved. All older copies, also from other phones, are deleted, because they open only with the old password."))
            SecretBox(old, { old = it }, t("Old password"))
            SecretBox(new, { new = it }, t("New password, at least 8 characters"))
            SecretBox(again, { again = it }, t("Repeat the password"))
            if (c.accountEmail.contains('@')) LinkButton({ changing = false; forgot = true }, Modifier.testTag("change_forgot")) { Text(t("I forgot the old one")) }
        }
    }
}

@Composable
private fun ServerForm(c: AppSettings, vm: AccountViewModel, onDismiss: () -> Unit) {
    var url by rememberSaveable { mutableStateOf(c.accountServer.substringBefore('|')) }
    var key by rememberSaveable { mutableStateOf(c.accountServer.substringAfter('|', "")) }
    FormSheet(t("Account server"), onDismiss, t("Save"), (url.isBlank() == key.isBlank()), { vm.server(url, key, onDismiss) }) {
        Hint(t("A free project at supabase.com. The steps are in the file ACCOUNT_SETUP.md on Mizan's GitHub page. The public key is safe to enter here. Never enter the secret key."))
        TextBox(url, { url = it.trim() }, t("Project address"), Modifier.testTag("server_url"), keyboard = KeyboardType.Uri)
        TextBox(key, { key = it.trim() }, t("Public key"), Modifier.testTag("server_key"), keyboard = KeyboardType.Password)
        if (AccountRepository.builtIn) Hint(t("Leave both empty to use the server that comes with Mizan."))
    }
}
