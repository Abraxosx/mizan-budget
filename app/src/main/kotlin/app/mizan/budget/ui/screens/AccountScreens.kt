package app.mizan.budget.ui.screens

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
import androidx.compose.material.icons.rounded.CloudUpload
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

    fun signUp(email: String, password: String) = busyWork { account.signUp(email, password); Messages.show("Account created"); entered() }
    fun logIn(email: String, password: String) = busyWork { account.logIn(email, password); entered() }
    fun setPassword(password: String) = busyWork { account.setPassword(password); entered() }
    fun startOver(password: String) = busyWork { account.startOver(password); entered() }
    /** Loads what the account holds, after a first try without a connection. */
    fun again() = busyWork { entered() }
    /** Goes on without a password. Copies start all the same when Google services can keep a key. */
    fun withoutPassword(done: () -> Unit) = busyWork(done) {
        if (account.ownKey()) { Messages.show("Copies are on. Google services on this phone keep the key."); if (settings.now().onboarded) Schedule.accountCopy(context, 0) }
        else Messages.show("Nothing is saved in your account yet. Choose a password under Account when you like.")
    }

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
        busyWork { account.finishGoogle(link); if (settings.now().accountReady) entered() }
    }

    /** What the account and this phone are doing right now. */
    val cloud: StateFlow<app.mizan.budget.account.CloudState> = account.state

    /** Whoever comes back finds everything again without being asked. What was written on this phone before is kept in any case. */
    private suspend fun entered() {
        val back = account.welcomeBack()
        if (back != null) {
            matchBaseCurrency(db, settings)
            val undo = back.undo
            if (undo == null) Messages.show("Your data is back. Items: %1", "${back.rows}")
            else Messages.show("Your account and this phone are one ledger now. Added from this phone: %1", "${back.added}", undo = { backup.rollback(undo); settings.update { it.copy(onboarded = true) } })
            Schedule.accountCopy(context, 0)
        } else if (settings.now().let { it.onboarded && !it.demo }) { Messages.show("What is on this phone is saved in your account now"); Schedule.accountCopy(context, 0) }
        found.value = account.copies()
    }

    fun publish(handle: String, byEmail: Boolean, done: () -> Unit = {}) = busyWork(done) { people.publish(handle, byEmail); Messages.show("Saved") }

    fun load() = work { if (settings.now().accountReady) found.value = account.copies() }

    fun backUp() = busyWork { account.backUp(); found.value = account.copies(); Messages.show("Encrypted copy saved to your account") }

    fun restore(c: AccountCopy) = busyWork {
        val rows = account.restore(c)
        settings.update { it.copy(onboarded = true, demo = false, seenVersion = BuildConfig.VERSION_CODE) }
        matchBaseCurrency(db, settings)
        Messages.show("Your data is back. Items: %1", "$rows")
    }

    fun changePassword(old: String, new: String, done: () -> Unit) = busyWork(done) { account.changePassword(old, new); found.value = account.copies(); Messages.show("Password changed") }
    fun logOut() = busyWork { account.logOut(); found.value = null }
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
fun AccountScreen(c: AppSettings, vm: AccountViewModel, onSkip: (() -> Unit)? = null, onBack: () -> Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val link by vm.arrived.collectAsStateWithLifecycle()
    val cloud by vm.cloud.collectAsStateWithLifecycle()
    LaunchedEffect(link) { link?.let(vm::returned) }
    LaunchedEffect(c.accountEmail, c.accountReady) { if (c.accountReady) vm.load() }
    Screen(t("Account"), onBack, help = HelpPage.ACCOUNT) { inner ->
        ScreenList(inner) {
            val back = cloud as? app.mizan.budget.account.CloudState.Restoring
            if (back != null) { item(key = "back") { WelcomeBack(back) }; return@ScreenList }
            if (busy) item(key = "busy") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            when {
                // Nobody has to make an account, and nobody has to choose a password to go on.
                c.accountEmail.isEmpty() -> item(key = "enter") {
                    if (onSkip != null) TextButton(onSkip, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("account_skip")) { Text(t("Skip, go on without an account")) }
                    EnterAccount(c, vm, busy)
                }
                !c.accountReady -> item(key = "password") { BackupPassword(c, vm, busy, onSkip ?: onBack) }
                // Going on now could start an empty budget beside the one that waits in the account.
                c.accountLoading && !busy -> item(key = "waiting") { Waiting(vm, if (c.onboarded) null else onSkip ?: onBack) }
                else -> {
                    if (c.accountKeyHere) item(key = "keyhere") { KeyHere(vm, busy) }
                    item(key = "mine") { MyAccount(c, vm, busy) }
                    item(key = "friends") { Friends(c, vm, busy) }
                    item(key = "copies") { Copies(vm, busy) }
                    item(key = "manage") { ManageAccount(c, vm, busy) }
                }
            }
            // During the first start there is still a budget to set up.
            if (!c.onboarded && c.accountReady && !c.accountLoading) item(key = "on") { Button(onBack, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("account_continue")) { Text(t("Continue")) } }
        }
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

@Composable
private fun KeyHere(vm: AccountViewModel, busy: Boolean) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    SectionCard {
        CardTitle(t("Copies open on this phone only"))
        Hint(t("Google services keep the key, also after installing Mizan again. To open your copies on another phone in any case, choose a password."))
        TextButton({ choosing = true }, enabled = !busy) { Text(t("Choose a password")) }
    }
    if (choosing) {
        var new by remember { mutableStateOf("") }; var again by remember { mutableStateOf("") }
        FormSheet(t("Choose a password"), { choosing = false }, t("Save"), !busy && new.length >= AccountRepository.SHORTEST && new == again, { vm.changePassword("", new) { choosing = false } }) {
            Hint(t("The password also encrypts your data, so nobody can reset it for you. Write it down."))
            SecretBox(new, { new = it }, t("New password, at least 8 characters")); SecretBox(again, { again = it }, t("Repeat the password"))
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
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard {
            CardTitle(t("Your data on every phone"))
            Hint(t("Optional. An account keeps an encrypted copy of everything, so you can log in on another phone and go on there. Nobody else can read it, not even the server."))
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
            if (creating) Hint(t("The password also encrypts your data, so nobody can reset it for you. Write it down."), Modifier.padding(top = 8.dp))
        }
        if (ready) TextButton({ server = true }) { Text(t("Account server")) }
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
            TextButton({ vm.sendCode(phone) { bot = it } }, enabled = !busy) { Text(t("Send a new code")) }
        }
    }
}

/** Neither Google nor a phone number gives a password, and without one the copies could not be encrypted. */
@Composable
private fun BackupPassword(c: AppSettings, vm: AccountViewModel, busy: Boolean, onSkip: () -> Unit) {
    var password by remember { mutableStateOf("") }
    SectionCard {
        CardTitle(t("Backup password"))
        Text(t("Logged in as %1", c.accountEmail), style = MaterialTheme.typography.bodyMedium)
        VSpace(6.dp)
        Hint(t("One more step. This password encrypts your data, so that nobody else can read it, not even the server. If you used this account before, enter the same one. Nobody can reset it, so write it down."))
        VSpace(10.dp)
        SecretBox(password, { password = it }, t("Password, at least 8 characters"))
        VSpace(12.dp)
        Button({ vm.setPassword(password) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !busy && password.length >= AccountRepository.SHORTEST) { Text(t("Continue")) }
        VSpace(8.dp)
        OutlinedButton({ vm.withoutPassword(onSkip) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("password_skip"), enabled = !busy) { Text(t("Skip for now")) }
        Hint(t("Without a password, Google services on this phone keep a key for you, if they can. If not, nothing is saved in your account until you choose one."), Modifier.padding(top = 6.dp))
        var lost by rememberSaveable { mutableStateOf(false) }
        TextButton({ lost = true }, enabled = !busy && password.length >= AccountRepository.SHORTEST) { Text(t("I lost the old password")) }
        if (lost) ConfirmDialog(t("Start new copies?"), t("The copies in your account cannot be opened without their password. They are deleted, and new ones are saved with the password you typed. What is on this phone stays."), t("Delete and start new"), { lost = false }, danger = true) { vm.startOver(password) }
        TextButton({ vm.logOut() }) { Text(t("Log out")) }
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
                ListRow(moment(x.at), subtitle = (if (x.phone == here) t("This phone") else t("Another phone")) + " · " + size(f, x.size), trailing = { TextButton({ asked = x }, enabled = !busy) { Text(t("Load")) } })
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
    SectionCard {
        SwitchRow(t("Save copies automatically"), c.accountBackup, t("Within a minute after a change, when there is a connection.")) { vm.automatic(it) }
        NavRow(if (c.accountSeparate) t("Change the backup password") else t("Change password"), Icons.Rounded.Key) { if (!busy) changing = true }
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
