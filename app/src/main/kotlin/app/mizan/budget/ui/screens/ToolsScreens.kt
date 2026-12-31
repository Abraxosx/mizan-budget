package app.mizan.budget.ui.screens

import app.mizan.budget.ui.MizanDialog
import app.mizan.budget.ui.LinkButton
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Verified
import app.mizan.budget.ui.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.BuildConfig
import app.mizan.budget.ai.LocalLlm
import app.mizan.budget.backup.BackupManager
import app.mizan.budget.backup.DriveBlobStore
import app.mizan.budget.backup.ExportFormat
import app.mizan.budget.backup.Exporter
import app.mizan.budget.backup.Snapshot
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.Digest
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.ThemeMode
import app.mizan.budget.platform.BankNotificationListener
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.platform.Schedule
import app.mizan.budget.platform.SmsScanner
import app.mizan.budget.platform.UpdateCheck
import app.mizan.budget.security.KeystoreCipher
import app.mizan.budget.security.PinHasher
import app.mizan.budget.ui.AccentChoices
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.AppLock
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ColorChoice
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.CurrencyPicker
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.HueSlider
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.EncryptedBlobStore
import app.mizan.core.data.IntegrityReport
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.ErrorKind
import app.mizan.core.domain.TelemetryEvent
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.Period
import app.mizan.core.math.Versions
import app.mizan.core.math.Weekday
import app.mizan.core.parsing.AmountParser
import app.mizan.core.parsing.DateOrder
import app.mizan.core.parsing.Numerals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ToolsViewModel(
    private val context: Context,
    private val settings: SettingsStore,
    private val store: FinanceStore,
    private val ledger: RoomLedgerRepository,
    private val backup: BackupManager,
    private val drive: DriveBlobStore,
    private val fx: RoomFxRepository,
    val llm: LocalLlm,
    private val sms: SmsScanner,
    private val pins: PinHasher,
    private val lock: AppLock,
    private val db: MizanDatabase,
) : MizanViewModel() {
    val quotes = fx.quotes().keep(emptyList())
    val download = llm.download.keep(LocalLlm.Download.Idle)
    private val busyState = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = busyState.asStateFlow()
    private val report = MutableStateFlow<IntegrityReport?>(null)
    val integrity: StateFlow<IntegrityReport?> = report.asStateFlow()
    private val remote = MutableStateFlow<List<EncryptedBlobStore.Blob>?>(null)
    val driveFiles: StateFlow<List<EncryptedBlobStore.Blob>?> = remote.asStateFlow()
    private val points = MutableStateFlow<List<Snapshot>>(emptyList())
    val snapshots: StateFlow<List<Snapshot>> = points.asStateFlow()
    private val installed = MutableStateFlow(llm.installed)
    val modelInstalled: StateFlow<Boolean> = installed.asStateFlow()

    private fun busyWork(after: () -> Unit = {}, block: suspend () -> Unit) = work(after) {
        busyState.value = true
        try { block() } finally { busyState.value = false }
    }

    fun export(uri: Uri, format: ExportFormat, period: Period, f: Formatter) = busyWork {
        val s = store.current()
        withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")?.use { Exporter(s, f).write(format, period, it) } }
        Messages.show("Export saved")
    }

    fun backupTo(uri: Uri, password: String) = busyWork {
        withContext(Dispatchers.IO) {
            // Preparing the key takes a few seconds. The chosen file is only touched once everything is ready, so an
            // interruption cannot leave half a backup that looks like a whole one.
            val ready = java.io.File(context.cacheDir, BackupManager.EXPORT)
            try {
                ready.outputStream().use { backup.export(it, password) }
                context.contentResolver.openOutputStream(uri, "wt")?.use { out -> ready.inputStream().use { it.copyTo(out) } } ?: throw LedgerException("The file could not be saved. Try again, or choose another folder.")
            } catch (e: Exception) {
                runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) }
                throw e
            } finally {
                ready.delete()
            }
        }
        // Only now is the file complete and closed, so only now does it count as a backup.
        settings.update { it.copy(lastBackupAt = Clock.now()) }
        Diagnostics.event(TelemetryEvent.BACKUP_SAVED)
        Messages.show("Encrypted backup saved")
    }

    fun restoreFrom(uri: Uri, password: String) = busyWork {
        val rows = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { backup.restore(it, password) } ?: throw LedgerException("That file could not be read. Try again, or choose another file.") }
        settings.update { it.copy(onboarded = true, demo = false, seenVersion = BuildConfig.VERSION_CODE) }
        matchBaseCurrency(db, settings)
        Diagnostics.event(TelemetryEvent.RESTORED)
        Messages.show("Backup restored. Items: %1", "$rows")
    }

    fun loadSnapshots() = work { points.value = withContext(Dispatchers.IO) { backup.listSnapshots() } }
    fun rollback(s: Snapshot) = busyWork { backup.rollback(s); matchBaseCurrency(db, settings); Messages.show("Safety copy restored"); points.value = backup.listSnapshots() }

    private suspend fun withDrive(consent: (IntentSenderRequest) -> Unit, block: suspend () -> Unit) {
        try { block() } catch (e: DriveBlobStore.NeedsConsent) {
            withContext(Dispatchers.Main) { consent(IntentSenderRequest.Builder(e.intent.intentSender).build()) }
        } catch (e: java.io.IOException) {
            Diagnostics.error(ErrorKind.DRIVE, e)
            Messages.show("Google Drive could not be reached. Check your internet connection and try again.")
        } catch (e: com.google.android.gms.common.api.ApiException) {
            Diagnostics.error(ErrorKind.DRIVE, e)
            Messages.show("Google Drive could not be connected. This version of the app may not support it. You can use Save backup instead.")
        }
    }

    fun connectDrive(password: String, consent: (IntentSenderRequest) -> Unit) = busyWork {
        withDrive(consent) {
            backup.rememberPassword(password)
            remote.value = drive.list().filter { !it.name.startsWith(app.mizan.budget.account.AccountRepository.MIRROR) }
            settings.update { it.copy(driveBackup = true, lastDriveBackupAt = 0) }
            Schedule.onlineNow(context)
            Messages.show("Google Drive is connected. The first backup runs in the background.")
        }
    }

    fun disconnectDrive() = work { backup.rememberPassword(null); settings.update { it.copy(driveBackup = false) } }
    fun loadDrive(consent: (IntentSenderRequest) -> Unit) = busyWork { withDrive(consent) { remote.value = drive.list().filter { !it.name.startsWith(app.mizan.budget.account.AccountRepository.MIRROR) } } }
    fun restoreDrive(b: EncryptedBlobStore.Blob, password: String, consent: (IntentSenderRequest) -> Unit) = busyWork {
        withDrive(consent) { 
            val file = java.io.File(context.cacheDir, BackupManager.DOWNLOAD)
            try { drive.download(b.id, file); withContext(Dispatchers.IO) { file.inputStream().buffered() }.use { backup.restore(it, password) } } finally { file.delete() }
            settings.update { it.copy(onboarded = true, demo = false, seenVersion = BuildConfig.VERSION_CODE) }; matchBaseCurrency(db, settings); Messages.show("Backup restored") }
    }

    fun check() = busyWork { report.value = ledger.checkIntegrity() }

    fun setPin(pin: String?, done: () -> Unit) = work(done) {
        val hash = pin?.let(pins::hash).orEmpty()
        // Choosing a PIN is not a reason to be asked for it a second later.
        lock.unlock()
        settings.update { it.copy(pinHash = hash, biometric = it.biometric && pin != null) }
    }

    /** Changing or removing the PIN needs the old one, so an unlocked phone on a table is not enough. */
    fun confirmPin(pin: String, then: () -> Unit) { var ok = false; work({ if (ok) then() }) { ok = lock.check(pin); if (!ok) Messages.show(if (lock.waitMillis() > 0) "Too many attempts. Wait a moment and try again." else "Wrong PIN") } }

    fun changeBase(code: String) = busyWork {
        backup.snapshot("currency")
        val old = settings.now()
        settings.update { it.copy(pendingBase = code) }
        try { ledger.rebase(code) } catch (e: Exception) { settings.update { it.copy(pendingBase = "") }; throw e }
        val limit = if (old.coolingThreshold == 0L || old.baseCurrency == code) old.coolingThreshold else fx.rate(old.baseCurrency, code)?.let { Fx.convert(old.coolingThreshold, Currencies.of(old.baseCurrency), Currencies.of(code), it) } ?: 0L
        settings.update { it.copy(baseCurrency = code, coolingThreshold = limit, pendingBase = "") }
        Messages.show("Main currency changed to %1", code)
    }

    fun setRate(from: String, to: String, text: String, done: () -> Unit) = work(done) {
        fx.setManual(from, to, AmountParser.parse(text, 9)?.takeIf { it > 0 } ?: throw LedgerException("Enter the exchange rate as a number above zero."), Clock.today())
        if ("USD" in listOf(from, to)) settings.update { it.copy(streetUsed = false) }
    }
    fun clearRate(from: String, to: String) = work { if ("USD" in listOf(from, to)) settings.update { it.copy(streetUsed = false) }; fx.clearManual(from, to) }
    /** The free service asks not to be called more often than its rates change. */
    fun setWatch(on: Boolean) = work { settings.update { it.copy(watchOn = on) } }
    fun setSimple(on: Boolean) = work { settings.update { it.copy(simpleMode = on) }; Messages.show(if (on) "Simple mode is on" else "Everything is back", undo = { settings.update { it.copy(simpleMode = !on) } }) }
    fun setUpdateCheck(on: Boolean) = work { settings.update { it.copy(updateCheck = on) }; if (on) checkUpdate() }
    fun checkUpdate() = busyWork {
        val newer = UpdateCheck.run(settings)
        Messages.show(when (newer) { null -> "GitHub could not be reached. Check your internet connection and try again."; true -> "A new version is ready"; false -> "You have the newest version." })
    }
    fun refreshRates() = busyWork {
        val s = settings.now()
        if (Clock.now() - s.lastFxAt < 120_000L) return@busyWork Messages.show("Rates updated")
        val ok = fx.refresh(s.baseCurrency)
        if (ok) settings.update { it.copy(lastFxAt = Clock.now()) }
        Messages.show(if (ok) "Rates updated" else "Rates could not be downloaded, so the saved ones stay in use. Check your internet connection and try again.")
    }

    fun scanSms() = busyWork { val n = sms.scan(); Messages.show("Bank messages found: %1", "$n") }
    fun installModel(uri: Uri) = busyWork { llm.install(uri); installed.value = true; settings.update { it.copy(llmEnabled = true) }; Messages.show("Model installed") }
    fun removeModel() = work { llm.remove(); installed.value = false; settings.update { it.copy(llmEnabled = false) } }
    fun checkModel() { installed.value = llm.installed }

    fun pauseSeen() = work { settings.update { it.copy(accountLater = false) } }

    /** Android itself erases everything this app has ever stored, its keys and permissions included, and closes it. */
    fun wipe() = work {
        Diagnostics.allow(false)
        androidx.work.WorkManager.getInstance(context).cancelAllWork()
        if (!context.getSystemService(android.app.ActivityManager::class.java).clearApplicationUserData()) throw LedgerException("The phone refused to delete the data. Clear it in the phone's app settings instead.")
    }

    /** Apps with an icon, the likely ones first: banks, wallets and whatever shows SMS. */
    val apps: StateFlow<List<AppChoice>> = flow {
        val pm = context.packageManager
        val sms = android.provider.Telephony.Sms.getDefaultSmsPackage(context)
        val found = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }.filter { it.first != context.packageName }
        val likely = Regex("bank|pay|wallet|cash|card|money|credit|fast|zain|asia|qi|fib|مصرف|بنك", RegexOption.IGNORE_CASE)
        emit(found.map { (id, name) -> AppChoice(id, name, id == sms || likely.containsMatchIn(name) || likely.containsMatchIn(id.substringAfterLast('.'))) }.sortedWith(compareByDescending<AppChoice> { it.likely }.thenBy { it.name.lowercase() }))
    }.flowOn(Dispatchers.IO).keep(emptyList())
}

/** A restored ledger may have been kept in another main currency. */
suspend fun matchBaseCurrency(db: MizanDatabase, settings: SettingsStore) {
    val used = db.ledger().allRaw().groupingBy { it.baseCurrency }.eachCount().maxByOrNull { it.value }?.key ?: return
    settings.update { it.copy(baseCurrency = used) }
}

/** What is set right now, so many questions are answered without opening the page. */
@Composable
private fun settingNow(route: String, s: FinanceState): String? {
    val f = fmt
    val c = s.settings
    return when (route) {
        "appearance" -> (Strings.LANGUAGES.firstOrNull { it.first == f.strings.language }?.second.orEmpty()) + " · " + c.baseCurrency
        "look" -> f.t(app.mizan.budget.ui.rememberTokens(c).name)
        "security" -> f.t(if (c.locked) "Locked with a PIN" else "No lock")
        "backup" -> maxOf(c.lastBackupAt, c.lastDriveBackupAt).let { at -> if (at == 0L) f.t("No backup yet") else f.t("Last backup %1", f.date(app.mizan.core.math.CalendarDate.fromUtcMillis(at, Clock.offset(at)))) }
        "alerts" -> f.t("Bank notifications, SMS and reminders")
        "rates" -> if (c.streetOn) f.t("Live prices are on") else null
        "setup" -> app.mizan.core.domain.StarterTemplate.entries.firstOrNull { it.name == c.template }?.let { f.t(it.title) } ?: f.t("Change what you chose at the start")
        "categories" -> s.activeCategories.count { it.parentId == null }.let { f.t("%1 categories", f.digits("$it")) }
        "accounts" -> f.t("%1 accounts", f.digits("${s.activeAccounts.size}"))
        else -> null
    }
}

@androidx.compose.runtime.Immutable
data class AppChoice(val id: String, val name: String, val likely: Boolean)

@Composable
fun SettingsScreen(s: FinanceState, vm: ToolsViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    var changelog by rememberSaveable { mutableStateOf(false) }
    val links = LocalUriHandler.current
    Screen(t("Settings"), onBack, help = HelpPage.SETTINGS) { inner ->
        ScreenList(inner) {
            if (Versions.isNewer(s.settings.latestVersion, BuildConfig.VERSION_NAME)) item(key = "update") {
                SectionCard(onClick = { runCatching { links.openUri(UpdateCheck.PAGE) } }, color = MaterialTheme.colorScheme.primaryContainer) {
                    CardTitle(t("Version %1 is ready", fmt.digits(s.settings.latestVersion)))
                    Hint(t("Tap to download it from GitHub. Your data stays on the phone when you install it."))
                }
            }
            if (s.settings.accountLater && s.settings.accountEmail.isNotEmpty() && !s.settings.accountReady) item(key = "paused") {
                SectionCard(Modifier.testTag("sync_paused"), onClick = { go("account") }, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { CardTitle(t("Cloud sync is paused")); Hint(t("Enter or reset your backup password.")) }
                        IconButton({ vm.pauseSeen() }, Modifier.testTag("sync_paused_close")) { Icon(Icons.Rounded.Close, t("Close")) }
                    }
                }
            }
            item(key = "account") { SectionCard {
                val c = s.settings
                NavRow(if (c.accountEmail.isEmpty()) t("Log in or create an account") else c.accountEmail, Icons.Rounded.AccountCircle, when { c.accountEmail.isEmpty() -> t("Your data on every phone"); !c.accountReady -> t("Paused, the copies in it are not touched"); c.accountProblem -> t("Your account needs you"); else -> t("Encrypted copies are saved to your account") }, 0xFF2B6CB0) { go("account") }
            } }
            item(key = "simple") { SectionCard { SwitchRow(t("Simple mode"), s.settings.simpleMode, t("Only Home, entries, limits and the most needed tools. Everything else waits until you switch this off.")) { v -> vm.setSimple(v) } } }
            settingPlaces.map { (title, places) -> title to if (s.settings.simpleMode) places.filter { it.route != "rules" && it.route != "assistant" && it.route != "changes" } else places }.filter { it.second.isNotEmpty() }.forEach { (title, places) ->
                item(key = title) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionLabel(t(title))
                        SectionCard { places.forEach { p -> NavRow(t(p.name), p.icon, settingNow(p.route, s), p.color) { go(p.route) } } }
                    }
                }
            }
            item { SectionCard {
                SwitchRow(t("Show Mizan on my watch"), s.settings.watchOn, t("For watches with Wear OS and the Mizan app for watches. The watch gets what is left and three shortcuts.")) { v -> vm.setWatch(v) }
                SwitchRow(t("Tell me about new versions"), s.settings.updateCheck, t("Asks GitHub once a day. Nothing about you or your money is sent.")) { v -> vm.setUpdateCheck(v) }
                LinkButton({ vm.checkUpdate() }) { Text(t("Check now")) }
            } }
            item { LinkButton({ changelog = true }) { Text("Mizan " + fmt.digits(BuildConfig.VERSION_NAME) + " · " + t("What is new")) } }
            item { LinkButton({ go("licenses") }) { Text(t("Open source licenses")) } }
        }
    }
    if (changelog) ChangelogDialog { changelog = false }
}

@Composable
fun ChangelogDialog(onDismiss: () -> Unit) = MizanDialog(
    onDismiss, title = { Text(t("What is new")) }, confirmButton = { TextButton(onDismiss) { Text(t("Close")) } },
    text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { listOf(
        "Money you type as the balance of an account counts everywhere now: Safe to spend, Home, Insights, Reports and the widgets.", "Home says what you can spend each day until your next salary, and on payday Mizan asks whether it is in or when it comes.",
        "Limits and Categories are two clear pages, and Insights stands on the bottom bar.", "Subscriptions have an end date, several reminders and their invoices, and one tap renews them.", "Ask Mizan is at the top of every main page and opens the right page by itself.", "A short and a full tour, and a switch for every tool you want to hide.",
        "Pure AMOLED is the first look now, and the dark themes are a cool blue slate instead of gray.", "Home begins with your accounts. Your last entries stand right under what remains, and Insights and Reports are one tap away.", "Hold the bottom bar to put any page or tool on it, two on each side of the +.",
        "All 30 ready categories are in your list. Ready categories has a Save button, and nothing is lost when you go back.", "Ask Mizan does what you say: add all categories, add an expense, change the theme, move cards on Home and much more, with Undo.", "The cash check says plainly what it expects and how much more or less you have.",
        "The + button is in the exact middle of the bottom bar, with two tabs on each side. Insights opens from the top of Budgets and from Tools.", "Every page was checked again: straight edges, even gaps, clearer words, and room for large letters.", "A new phone needs only your login. With Google there is no backup password to remember, and a forgotten one is reset by email.", "Backup health shows every way back to your data, and tests it.", "Nobody is locked out any more: go on without the backup password, find the key again, or start fresh and keep the old copies aside.", "A recovery code for paper opens your copies if the password is lost.", "Log in after reinstalling, and everything is back before the first question. Two phones can be used at the same time.", "Simple mode: only what you need every day, with one switch.", "Undo history: take back any change of the last 180 days.", "The dollar rate updates by itself, and every tool asks which account the money comes from.", "Your savings plan stays with you, with its parts and how the month compares.", "Zakat, gold by karat and mithqal, two futures side by side, expense claims as a PDF, files and voice notes.", "Round up and save, pocket money with chores, and Mizan in the browser of your computer.",
        "31 themes, from calm to vivid, seven of them for OLED screens.", "Make a theme of your own, with a check that everything can be read, and send it to a friend as a code.", "Two colors, a finish and a sign for every account, category, goal and card.", "Choose the font, corners, bottom bar, icons and the icon of the app.",
        "Log in on a new phone or after reinstalling, and everything is back by itself: entries, photos, documents and your Home.", "My outings reads whole restaurant bills with tax, service, tip and discount. Everybody can tap their dishes on their own phone.", "Subscriptions have a page of their own, with ready names, a calendar, free trials and a warning when a price goes up.", "Talk with Mizan: ask out loud, hear the answer, and say apply.", "After a scan you choose: deduct it, sort it yourself, or only keep the receipt with its warranty.", "An IDs Vault behind your fingerprint, with reminders before a document runs out.", "Payday in one go, loyalty and gift cards with balance and points, and ready names on every page.",
        "Your family now syncs by itself over the internet. No more files to send.", "Join with one scan of a QR code, or by pasting the invitation.", "A line on top tells when the family was last synced. Offline changes wait and go out later.",
        "A real scanner for receipts: it finds the paper, straightens it and makes the print crisp. Long receipts can have several pages.", "Arabic receipts are read too, with their digits.", "Add a receipt to any entry afterwards, and look at it on the whole screen.",
        "Save a percentage of your income: set a goal, see your rate, and what each percentage brings in 1 and 5 years.", "Monthly limits can be a percentage, and they follow your income.", "You can skip the account and the backup password, and choose one later.", "Your month in four colors, and every account in its own color and in the order you choose.", "A calculator that knows your income, a net worth widget, and a list of expenses out of the ordinary.",
        "A calmer Home: one figure, four buttons, your month, and rows for shortcuts and accounts. Everything else is in Edit Home.", "Reports for any span: every month, category and subcategory, down to the entries behind each figure.", "All your accounts on Home with their balances, and a button to deposit.", "My outings: photograph a bill, tap who had what, and send everyone their part.",
        "Installment plans and savings circles, with a reminder before every round.", "Say 50 coffee and 120 gas, and save both with one tap. A missing category is made on the spot.", "A recap of your week, and a friendly word when spending runs ahead. Both can be switched off.",
        "One tap saves what you buy often, in Mizan and on your phone's home screen. New buttons come from your habits.", "Tell the assistant what to change. It shows before and after, and Undo takes it back.", "Comparisons, projections and the pace of your spending as charts in the chat. Tap a bar to see its entries.", "A note on everything: expenses, salary, savings, transfers, bills and shopping.",
        "Tools is a tab of its own, with a search on top.", "Make Home yours: add, move, shrink and remove widgets, and go back to the default with one tap.", "One tap on the speed dial saves what you buy often.", "A form that was closed by accident comes back with Undo.",
        "Four buttons on Home: add an expense, add your salary, move money to savings, open your categories.", "Categories and monthly limits on one page. Tap a number to change it.", "Divide your whole income in one go.", "Tap the question mark on any page for help.",
        "Ask for any chart in words, and keep it under Insights.", "What a month costs you, and how far the next one is paid for.", "Categories drop down with their subcategories.", "Group costs by percent, in other currencies, and with a reminder for whoever still owes you.", "Swipe on Budgets to see earlier periods.", "A reminder the day before a bill is due.",
        "An optional account: log in with Google, your phone number or your email, and your data comes back on any phone.", "Coins, gold and shares with live prices, and wallets and exchanges that can be linked.", "Outlook: your balance and cash flow for the months ahead.", "Reports with every category and month, and trends with an estimate.", "The assistant draws charts, answers what-if questions and understands follow-ups.", "Group costs for trips and shared flats, with who pays whom.", "Shop cards, a loan calculator and a page for every account.", "The starting setup can be changed at any time in Settings.", "Live exchange rates are on from the start.",
        "Arabic, with the whole layout from right to left.", "Type 25 and get 25,000 with one tap.", "The live market price of 100 dollars for your city, next to the international rate.", "Many ready subcategories, such as fuel, leasing and parking under Vehicle.", "A new look, with every tool on one page.", "A bill for your generator: amperes times price.",
        "Shopping lists remember what you paid last time.", "Year in review, with a picture you can share.", "A weekly cash check that finds the gap.", "Home screen widgets for budgets and coming bills.", "Alerts when a budget runs low or a price goes up.",
    ).forEach { Text("•  " + t(it)) } } },
)

@Composable
fun AppearanceScreen(s: FinanceState, app: AppViewModel, vm: ToolsViewModel, onBack: () -> Unit) {
    val f = fmt
    val c = s.settings
    var newBase by rememberSaveable { mutableStateOf<String?>(null) }
    fun set(change: (AppSettings) -> AppSettings) = app.update(change)
    Screen(t("Language and formats"), onBack, help = HelpPage.SETTINGS) { inner ->
        ScreenList(inner) {
            if (Strings.LANGUAGES.size > 1) item { SectionCard {
                CardTitle(t("Language"))
                VSpace(8.dp)
                ChoiceChips(listOf("" to f.t("Phone language")) + Strings.LANGUAGES, (listOf("" to f.t("Phone language")) + Strings.LANGUAGES).first { it.first == c.language }, { it.second }) { (code, _) -> set { it.copy(language = code) } }
            } }
            item { SectionCard {
                CardTitle(t("Numbers and dates"))
                Text(f.money(1_234_567_89, "USD", reveal = true) + "   " + f.money(1_250_000, "IQD", reveal = true) + "   " + f.date(s.today), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
                SwitchRow(t("Eastern Arabic digits (٠١٢٣)"), c.easternDigits) { v -> set { it.copy(easternDigits = v) } }
                SwitchRow(t("Hide decimals"), c.hideDecimals) { v -> set { it.copy(hideDecimals = v) } }
                SwitchRow(t("Currency symbol after the number"), c.symbolAfter) { v -> set { it.copy(symbolAfter = v) } }
                val separators = listOf("," to ".", "." to ",", " " to ",", "'" to ".")
                ChoiceChips(separators, c.thousandSeparator to c.decimalSeparator, { (a, b) -> f.digits("1${a}234${b}56") }) { (a, b) -> set { it.copy(thousandSeparator = a, decimalSeparator = b) } }
                VSpace(8.dp)
                ChoiceChips(DateOrder.entries.toList(), c.dateOrder, { when (it) { DateOrder.DMY -> "DD/MM/YYYY"; DateOrder.MDY -> "MM/DD/YYYY"; DateOrder.YMD -> "YYYY-MM-DD" } }) { v -> set { it.copy(dateOrder = v) } }
                VSpace(8.dp)
                Text(t("First day of the week"), style = MaterialTheme.typography.titleSmall)
                ChoiceChips(listOf(Weekday.SATURDAY, Weekday.SUNDAY, Weekday.MONDAY), c.firstWeekday, { f.t(f.weekdayName(it)) }) { v -> set { it.copy(firstWeekday = v) } }
            } }
            item { SectionCard {
                CardTitle(t("Main currency"))
                Hint(t("Totals and charts use this currency. Changing it converts your history with the saved rates."))
                VSpace(8.dp)
                CurrencyPicker(t("Currency"), s.base) { v -> if (v.code != c.baseCurrency) newBase = v.code }
            } }
            item { SectionCard { CardTitle(t("Budget period")); CycleEditor(c.cycle, s.today) { v -> set { it.copy(cycle = v) } } } }
        }
    }
    newBase?.let { code -> ConfirmDialog(t("Change the main currency?"), t("Entries, budgets, goals and debts are converted to %1. Your accounts keep their own currencies. A safety copy is saved first.", code), t("Change"), { newBase = null }) { vm.changeBase(code) } }
}

@Composable
fun CycleEditor(cycle: BudgetCycle, today: app.mizan.core.math.CalendarDate, onChange: (BudgetCycle) -> Unit) {
    val f = fmt
    val kinds = listOf("Monthly", "Every two weeks", "Every week", "My paydays")
    val kind = when (cycle) { is BudgetCycle.Monthly -> 0; is BudgetCycle.EveryDays -> if (cycle.length == 7) 2 else 1; is BudgetCycle.Paydays -> 3 }
    ChoiceChips(kinds, kinds[kind], { f.t(it) }) { k -> onChange(when (kinds.indexOf(k)) { 0 -> BudgetCycle.Monthly(1); 1 -> BudgetCycle.EveryDays(today, 14); 2 -> BudgetCycle.EveryDays(today, 7); else -> BudgetCycle.Paydays(listOf(today)) }) }
    VSpace(8.dp)
    when (cycle) {
        is BudgetCycle.Monthly -> Picker(t("Starts on day"), (1..31).toList(), cycle.startDay, { f.digits("$it") }) { d -> d?.let { onChange(BudgetCycle.Monthly(it)) } }
        is BudgetCycle.EveryDays -> DateBox(t("A recent payday"), cycle.anchor) { d -> d?.let { onChange(cycle.copy(anchor = it)) } }
        is BudgetCycle.Paydays -> {
            cycle.dates.sorted().forEach { d -> ListRow(f.date(d), trailing = { if (cycle.dates.size > 1) LinkButton({ onChange(BudgetCycle.Paydays(cycle.dates - d)) }) { Text(t("Remove")) } }) }
            DateBox(t("Add a payday"), null) { d -> d?.let { onChange(BudgetCycle.Paydays(cycle.dates + it)) } }
        }
    }
    val p = cycle.periodContaining(today)
    Hint(t("Current period: %1 to %2", f.date(p.start), f.date(p.end)), Modifier.padding(top = 6.dp))
}

@Composable
fun SecurityScreen(s: FinanceState, app: AppViewModel, vm: ToolsViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val c = s.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settingPin by rememberSaveable { mutableStateOf(false) }
    var wiping by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    val biometrics = remember { androidx.biometric.BiometricManager.from(context).canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS }
    Screen(t("Security and privacy"), onBack, help = HelpPage.SECURITY) { inner ->
        ScreenList(inner) {
            item { SectionCard {
                CardTitle(t("App lock"))
                SwitchRow(t("Lock with a PIN"), c.locked) { on -> if (on) settingPin = true else asking = "remove" }
                if (c.locked) {
                    if (biometrics) SwitchRow(t("Unlock with fingerprint or face"), c.biometric) { v -> app.update { it.copy(biometric = v) } }
                    Text(t("Lock again after"), style = MaterialTheme.typography.titleSmall)
                    ChoiceChips(listOf(0, 30, 60, 300), c.lockTimeoutSeconds, { f.t(when (it) { 0 -> "Immediately"; 30 -> "30 seconds"; 60 -> "1 minute"; else -> "5 minutes" }) }) { v -> app.update { it.copy(lockTimeoutSeconds = v) } }
                    LinkButton({ asking = "change" }) { Text(t("Change PIN")) }
                }
                Hint(t("There is no way to recover a forgotten PIN. Keep an encrypted backup."))
            } }
            item { SectionCard {
                CardTitle(t("Privacy"))
                SwitchRow(t("Block screenshots"), c.secureScreen, t("Also hides what Mizan shows in the list of recent apps")) { v -> app.update { it.copy(secureScreen = v) } }
                Box(Modifier.testTag("own_scanner")) { SwitchRow(t("Scan with Mizan's own camera"), c.ownScanner, t("Instead of the scanner of Google Play services. Both straighten the photo on the phone.")) { v -> app.update { it.copy(ownScanner = v) } } }
                SwitchRow(t("Hide balances"), c.hideBalances) { v -> app.update { it.copy(hideBalances = v) } }
                Hint(t("Your data is encrypted with a key kept in this phone's secure hardware. There are no ads, and copies in your account or on Google Drive are encrypted before they leave the phone."))
            } }
            item { SectionCard {
                CardTitle(t("Shared with the developer"))
                ShareChoices(c, { v -> app.update { it.copy(crashReports = v, crashAsked = true) } }) { v -> app.update { it.copy(betaShare = v) } }
                LinkButton({ go("report") }, Modifier.testTag("open_report")) { Text(t("Report a bug")) }
                LinkButton({ scope.launch { shareLog(context) } }, Modifier.testTag("export_log")) { Text(t("Export debug log")) }
            } }
            item { SectionCard { CardTitle(t("Delete all data")); Hint(t("Deletes all entries, photos, safety copies, settings and encryption keys from this phone. Backup files, exported files and Google Drive backups are kept.")); LinkButton({ wiping = true }) { Text(t("Delete everything"), color = MaterialTheme.colorScheme.error) } } }
        }
    }
    if (wiping) ConfirmDialog(t("Delete everything?"), t("This cannot be undone. The app closes when it is done."), t("Delete everything"), { wiping = false }, danger = true) { vm.wipe() }
    asking?.let { what ->
        var old by remember { mutableStateOf("") }
        FormSheet(t("Enter your PIN"), { asking = null }, t("Continue"), old.length >= 4, { vm.confirmPin(old) { asking = null; if (what == "change") settingPin = true else vm.setPin(null) {} } }) { SecretBox(old, { old = it.filter(Char::isDigit).take(12) }, t("Current PIN"), digits = true) }
    }
    if (settingPin) {
        var first by remember { mutableStateOf("") }
        var second by remember { mutableStateOf("") }
        FormSheet(t("Choose a PIN"), { settingPin = false }, t("Save"), first.length in 4..12 && first == second, { vm.setPin(first) { settingPin = false } }) {
            SecretBox(first, { first = it.filter(Char::isDigit).take(12) }, t("PIN, at least 4 digits"), digits = true)
            SecretBox(second, { second = it.filter(Char::isDigit).take(12) }, t("Repeat the PIN"), digits = true)
        }
    }
}

@Composable
fun SecretBox(value: String, onChange: (String) -> Unit, label: String, digits: Boolean = false) = OutlinedTextField(
    value, { onChange(Numerals.normalize(it)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.medium, visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = if (digits) KeyboardType.NumberPassword else KeyboardType.Password),
)

@Composable
fun BackupScreen(s: FinanceState?, vm: ToolsViewModel, onBack: () -> Unit) {
    val f = fmt
    val busy by vm.busy.collectAsStateWithLifecycle()
    val drive by vm.driveFiles.collectAsStateWithLifecycle()
    val points by vm.snapshots.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadSnapshots() }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var restoring by remember { mutableStateOf<Uri?>(null) }
    var restoringDrive by remember { mutableStateOf<EncryptedBlobStore.Blob?>(null) }
    var rolling by remember { mutableStateOf<Snapshot?>(null) }
    var driveSetup by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let { vm.backupTo(it, password); password = ""; repeat = "" } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoring = it }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> if (r.resultCode == Activity.RESULT_OK && pending.isNotEmpty()) vm.connectDrive(pending) { } }
    fun time(ms: Long) = f.date(app.mizan.core.math.CalendarDate.fromUtcMillis(ms, Clock.offset(ms))) + " " + f.digits(java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(ms)))
    Screen(t("Backup and restore"), onBack, help = HelpPage.BACKUP) { inner ->
        ScreenList(inner) {
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (s != null) item { SectionCard {
                CardTitle(t("Encrypted backup file"))
                Hint(if (s.settings.lastBackupAt == 0L) t("No backup yet.") else t("Last backup: %1", time(s.settings.lastBackupAt)))
                VSpace(8.dp)
                SecretBox(password, { password = it }, t("Backup password, at least 8 characters"))
                VSpace(8.dp)
                SecretBox(repeat, { repeat = it }, t("Repeat the password"))
                VSpace(10.dp)
                Button({ save.launch("mizan-${s.today}.bak") }, Modifier.fillMaxWidth(), enabled = password.length >= 8 && password == repeat && !busy) { Text(t("Save backup")) }
                Hint(t("Without this password nobody can open the file, not even you. Write it down."), Modifier.padding(top = 6.dp))
            } }
            item { SectionCard { CardTitle(t("Restore a backup")); Hint(t("Replaces all your data in the app. A safety copy of your current data is saved first.")); OutlinedButton({ open.launch(arrayOf("*/*")) }, Modifier.padding(top = 8.dp), enabled = !busy) { Text(t("Choose backup file")) } } }
            if (s != null) item { SectionCard {
                CardTitle(t("Google Drive"))
                Hint(t("Optional. Once a day, uploads the encrypted backup to a hidden folder in your own Google Drive. Google cannot read what is in it."))
                if (s.settings.driveBackup) {
                    if (s.settings.lastDriveBackupAt > 0) Text(t("Last backup: %1", time(s.settings.lastDriveBackupAt)), Modifier.padding(top = 6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { LinkButton({ vm.loadDrive { consent.launch(it) } }) { Text(t("Show backups")) }; LinkButton({ vm.disconnectDrive() }) { Text(t("Disconnect")) } }
                    drive?.forEach { b -> ListRow(b.name, subtitle = time(b.modifiedAt), trailing = { LinkButton({ restoringDrive = b }) { Text(t("Restore")) } }) }
                } else OutlinedButton({ driveSetup = true }, Modifier.padding(top = 8.dp), enabled = !busy) { Text(t("Connect Google Drive")) }
            } }
            if (points.isNotEmpty()) item { SectionCard {
                CardTitle(t("Safety copies"))
                Hint(t("Saved automatically before an import, a restore, a currency change or a change to many entries. Receipt photos are not included."))
                points.forEach { p -> ListRow(f.t(when (p.reason) { "import" -> "Before an import"; "bulk-edit" -> "Before editing many entries"; "bulk-delete" -> "Before deleting many entries"; "restore" -> "Before a restore"; else -> "Before a currency change" }), subtitle = time(p.createdAt), trailing = { LinkButton({ rolling = p }) { Text(t("Go back")) } }) }
            } }
        }
    }
    rolling?.let { p -> ConfirmDialog(t("Go back to this safety copy?"), t("Everything you added or changed since %1 will be lost. This cannot be undone.", time(p.createdAt)), t("Go back"), { rolling = null }) { vm.rollback(p) } }
    if (restoring != null || restoringDrive != null) {
        var secret by remember { mutableStateOf("") }
        FormSheet(t("Restore a backup"), { restoring = null; restoringDrive = null }, t("Restore"), secret.isNotEmpty(), {
            restoring?.let { vm.restoreFrom(it, secret) }
            restoringDrive?.let { vm.restoreDrive(it, secret) { r -> consent.launch(r) } }
            restoring = null; restoringDrive = null
        }) { SecretBox(secret, { secret = it }, t("Backup password")) }
    }
    if (driveSetup) {
        var secret by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        FormSheet(t("Connect Google Drive"), { driveSetup = false }, t("Connect"), secret.length >= 8 && secret == again, { pending = secret; vm.connectDrive(secret) { consent.launch(it) }; driveSetup = false }) {
            Hint(t("Choose a password for your Google Drive backups. You need it to restore them. It cannot be recovered, so write it down."))
            SecretBox(secret, { secret = it }, t("Backup password, at least 8 characters"))
            SecretBox(again, { again = it }, t("Repeat the password"))
        }
    }
}

@Composable
fun ExportScreen(s: FinanceState, app: AppViewModel, vm: ToolsViewModel, onBack: () -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    var from by remember { mutableStateOf(s.context.period.start) }
    var to by remember { mutableStateOf(s.today) }
    var format by rememberSaveable { mutableStateOf(ExportFormat.XLSX) }
    var warning by rememberSaveable { mutableStateOf(false) }
    val period = Period(minOf(from, to), maxOf(from, to))
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mime)) { uri -> uri?.let { vm.export(it, format, period, f) } }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION); app.update { it.copy(monthlyReport = true, reportFolder = uri.toString(), lastReportPeriod = maxOf(it.lastReportPeriod, s.context.cycle.previous(s.context.period).start.epochDay)) } }
    }
    Screen(t("Export"), onBack, help = HelpPage.EXPORT) { inner ->
        ScreenList(inner) {
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { SectionCard {
                CardTitle(t("Export entries"))
                VSpace(8.dp)
                ChoiceChips(ExportFormat.entries.toList(), format, { when (it) { ExportFormat.CSV -> "CSV"; ExportFormat.XLSX -> "Excel"; ExportFormat.PDF -> "PDF" } }) { format = it }
                VSpace(8.dp); DateBox(t("From"), from) { d -> d?.let { from = it } }; VSpace(8.dp); DateBox(t("To"), to) { d -> d?.let { to = it } }; VSpace(8.dp)
                Hint(t("Entries: %1", f.digits("${s.transactions.count { it.date in period }}")))
                Button({ warning = true }, Modifier.fillMaxWidth().padding(top = 8.dp), enabled = !busy) { Text(t("Export")) }
            } }
            item { SectionCard {
                CardTitle(t("Report for every period"))
                SwitchRow(t("Save a PDF when a period ends"), s.settings.monthlyReport, t("Written to a folder you choose. The PDF is not encrypted.")) { on -> if (on) folder.launch(null) else app.update { it.copy(monthlyReport = false) } }
            } }
        }
    }
    if (warning) ConfirmDialog(t("This file is not encrypted"), t("Anyone who opens this file can read your entries. To keep your data safe, save an encrypted backup instead."), t("Export"), { warning = false }) { save.launch("mizan-${period.start}-${period.end}.${format.extension}") }
}

@Composable
fun IntegrityScreen(vm: ToolsViewModel, onBack: () -> Unit) {
    val f = fmt
    val r by vm.integrity.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.check() }
    Screen(t("Check the ledger"), onBack, help = HelpPage.BACKUP) { inner ->
        ScreenList(inner) {
            item { Hint(t("Adds up every balance again from your entries and looks for broken transfers and splits.")) }
            if (busy) item { CircularProgressIndicator() }
            r?.let { x ->
                item { SectionCard {
                    Text(if (x.clean) t("Everything adds up") else t("Problems were found"), style = MaterialTheme.typography.headlineSmall, color = if (x.clean) moneyColors.income else moneyColors.expense)
                    listOf("Accounts checked" to x.accountsChecked, "Entries checked" to x.transactionsChecked, "Balance differences" to x.balanceMismatches, "Broken transfers" to x.brokenTransfers, "Broken splits" to x.brokenSplits, "Entries without an account" to x.orphans).forEach { (k, v) -> ListRow(t(k), trailing = { Text(f.digits("$v")) }) }
                    if (!x.clean) Hint(t("Open Backup and restore, then go back to a safety copy or restore your last backup."))
                    OutlinedButton({ vm.check() }) { Text(t("Check again")) }
                } }
            }
        }
    }
}

@Composable
fun RatesScreen(s: FinanceState, app: AppViewModel, vm: ToolsViewModel, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val quotes by vm.quotes.collectAsStateWithLifecycle()
    val links = LocalUriHandler.current
    val base = s.settings.baseCurrency
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val used = (s.accounts.map { it.currency } + quotes.filter { it.manual }.flatMap { listOf(it.base, it.quote) } + s.missingRates).distinct().filter { it != base }
    Screen(t("Exchange rates"), onBack, help = HelpPage.RATES) { inner ->
        ScreenList(inner) {
            if (wantsDollarRate(s)) item(key = "dollar") { DollarCard(s, plan) }
            // The dollar card offers to turn it on; the list below is about the other currencies.
            if (s.settings.streetOn || !wantsDollarRate(s)) item(key = "street") { StreetCard(s, plan) }
            items(used.size, key = { used[it] }) { i ->
                val code = used[i]
                val live = s.settings.streetUsed && s.settings.streetOn && ((code == "USD" && base == s.settings.streetCurrency) || (base == "USD" && code == s.settings.streetCurrency))
                val manual = quotes.firstOrNull { it.manual && ((it.base == code && it.quote == base) || (it.base == base && it.quote == code)) }
                val sample = if (base == "USD") quotes.firstOrNull { !it.manual && it.quote == code } else null
                SectionCard {
                    ListRow(code, onClick = { editing = code }, subtitle = when { live && manual != null -> t("Market price: 1 %1 = %2 %3", manual.base, f.digits(Fx.formatRate(manual.rateNanos)), manual.quote); manual != null -> t("Your own rate: 1 %1 = %2 %3", manual.base, f.digits(Fx.formatRate(manual.rateNanos)), manual.quote); code in s.missingRates -> t("No rate yet"); sample != null -> t("Downloaded on %1", f.date(sample.date)); else -> t("Downloaded rate") }, trailing = { LinkButton({ editing = code }) { Text(t("Set my rate")) } })
                    LiveOrOwn(live || manual == null, "rate_$code", { if (code == "USD") plan.useLive() else vm.clearRate(code, base) }, { editing = code })
                    if (live || manual == null) { VSpace(6.dp); FreshBadge(if (live) s.settings.lastStreetAt else s.settings.lastFxAt, true) }
                }
            }
            item { SectionCard { CurrencyPicker(t("Add a currency"), null, without = base) { c -> editing = c.code } } }
            item { SectionCard {
                SwitchRow(t("Keep rates up to date"), s.settings.fxAuto, t("When you open Mizan and from time to time in the background. It downloads one public list and sends nothing about your money.")) { v -> app.update { it.copy(fxAuto = v) }; if (v) vm.refreshRates() }
                LinkButton({ vm.refreshRates() }) { Text(t("Update now")) }
                LinkButton({ runCatching { links.openUri(RoomFxRepository.ATTRIBUTION) } }) { Text("Rates By Exchange Rate API") }
            } }
            item { Hint(t("Your own rate, such as the street rate, is always used first. Each entry keeps the rate it was saved with.")) }
        }
    }
    editing?.let { code ->
        var text by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Set my rate"), { editing = null }, t("Save"), text.isNotBlank(), { vm.setRate(code, base, text) { editing = null } }) { TextBox(text, { text = it }, t("1 %1 in %2", code, base), keyboard = KeyboardType.Decimal); AmountParser.parse(text, 9)?.takeIf { it > 0 }?.let { Hint("1 $code = " + f.digits(Fx.formatRate(it)) + " " + base) } }
    }
}

/** The market price and what the channel says about other currencies, in local money. */
@Composable
private fun StreetCard(s: FinanceState, plan: PlanViewModel) {
    val f = fmt
    val c = s.settings
    var source by rememberSaveable { mutableStateOf(false) }
    SectionCard {
        SwitchRow(t("Live market price"), c.streetOn, t("Reads the public Telegram channel %1 while the app is open and once an hour. Nothing about you is sent.", c.streetChannel)) { plan.liveRates(it) }
        if (c.streetOn && c.street > 0) {
            ListRow("USD", subtitle = streetWhen(c), trailing = { Text(f.digits(Fx.formatRate(c.street)) + " " + c.streetCurrency, style = MaterialTheme.typography.titleSmall) })
            app.mizan.budget.platform.StreetRateCheck.others(c).keys.sorted().forEach { code ->
                app.mizan.budget.platform.StreetRateCheck.local(c, code)?.let { v -> ListRow(code, subtitle = Currencies.find(code)?.let(f::currencyName), trailing = { Text(f.digits(Fx.formatRate(v)) + " " + c.streetCurrency, style = MaterialTheme.typography.titleSmall) }) }
            }
        }
        LinkButton({ source = true }) { Text(t("City and channel")) }
    }
    if (source) StreetForm(c, plan) { source = false }
}

@Composable
fun AlertsScreen(s: FinanceState, app: AppViewModel, vm: ToolsViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val c = s.settings
    var granted by remember { mutableStateOf(BankNotificationListener.isGranted(context)) }
    var disclosure by rememberSaveable { mutableStateOf<String?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = BankNotificationListener.isGranted(context) }
    val smsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.scanSms() else Messages.show("SMS access was not allowed. You can still share a message with Mizan from your SMS app.") }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val allowed = Build.VERSION.SDK_INT < 33 || androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun allowNotifications() { if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS) }
    Screen(t("Bank alerts"), onBack, help = HelpPage.ALERTS) { inner ->
        ScreenList(inner) {
            item { SectionCard {
                SwitchRow(t("Read bank notifications"), c.alertsEnabled && granted, t("Suggests an entry when your bank app reports a payment")) { on -> if (on) disclosure = "notifications" else app.update { it.copy(alertsEnabled = false) } }
                if (c.alertsEnabled && !granted) { Hint(t("Notification access is off, so nothing is read.")); LinkButton({ context.startActivity(BankNotificationListener.settingsIntent(context)) }) { Text(t("Open phone settings")) } }
                if (c.alertsEnabled && granted) LinkButton({ choosing = true }) { Text(if (c.alertApps.isEmpty()) t("Choose your bank apps") else t("Apps that are read: %1", f.digits("${c.alertApps.size}"))) }
                if (c.alertsEnabled && c.alertApps.isEmpty()) Hint(t("No app is chosen yet, so nothing is read."))
                LinkButton({ go("review") }) { Text(t("Alerts to review")) }
            } }
            item { SectionCard { CardTitle(t("Bank SMS")); Hint(t("Checks messages from the last 60 days, only when you tap the button.")); OutlinedButton({ disclosure = "sms" }, Modifier.padding(top = 8.dp)) { Text(t("Scan bank SMS")) }; Hint(t("You can also share one message with Mizan from your SMS app. That needs no permission."), Modifier.padding(top = 6.dp)) } }
            item { SectionCard {
                CardTitle(t("Reminders"))
                if (!allowed) { Hint(t("Notifications are off for Mizan, so no reminder can appear.")); LinkButton({ allowNotifications() }) { Text(t("Allow notifications")) } }
                SwitchRow(t("Quiet hours"), c.quietHours, t("No notifications between %1 and %2", f.digits("${c.quietStart}:00"), f.digits("${c.quietEnd}:00"))) { v -> app.update { it.copy(quietHours = v) }; allowNotifications() }
                if (c.quietHours) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Picker(t("From"), (0..23).toList(), c.quietStart, { f.digits("$it:00") }, Modifier.weight(1f)) { v -> v?.let { h -> app.update { it.copy(quietStart = h) } } }
                    Picker(t("To"), (0..23).toList(), c.quietEnd, { f.digits("$it:00") }, Modifier.weight(1f)) { v -> v?.let { h -> app.update { it.copy(quietEnd = h) } } }
                }
                ChoiceChips(Digest.entries.toList(), c.digest, { f.t(when (it) { Digest.OFF -> "No summary"; Digest.DAILY -> "Daily summary"; Digest.WEEKLY -> "Weekly summary" }) }) { v -> app.update { it.copy(digest = v, digestHour = if (v == Digest.DAILY && it.digest != v) 20 else if (v == Digest.WEEKLY && it.digest != v) 9 else it.digestHour) }; if (v != Digest.OFF) allowNotifications() }
                if (c.digest == Digest.WEEKLY) { VSpace(8.dp); Hint(t("What the week cost, where most of it went, and how it compares with the week before.")); ChoiceChips((0..6).map { Weekday.entries[(c.firstWeekday.ordinal + it) % 7] }, c.digestDay, { f.t(f.weekdayName(it)) }) { v -> app.update { it.copy(digestDay = v) } } }
                if (c.digest != Digest.OFF) { VSpace(8.dp); ChoiceChips(listOf(8, 9, 12, 18, 20), c.digestHour, { f.t("After %1", f.digits("$it:00")) }) { v -> app.update { it.copy(digestHour = v) } } }
                SwitchRow(t("Alerts about budgets and prices"), c.nudges, t("Tells you once when a budget runs low, a price goes up or something is charged twice. Turn it off to get only the summary.")) { v -> app.update { it.copy(nudges = v) }; if (v) allowNotifications() }
                SwitchRow(t("A friendly word"), c.conscience, t("On Home and as a notification, when spending runs ahead or something was unusually large")) { v -> app.update { it.copy(conscience = v) } }
                SwitchRow(t("Weekly cash check"), c.cashCheck, t("Asks you once a week to count your wallet")) { v -> app.update { it.copy(cashCheck = v) }; if (v) allowNotifications() }
                SwitchRow(t("Remind me to back up"), c.backupReminder) { v -> app.update { it.copy(backupReminder = v) } }
            } }
            item { SectionCard {
                CardTitle(t("Impulse limit"))
                Hint(t("For purchases above this amount, Mizan suggests waiting first."))
                VSpace(8.dp)
                AmountBox(c.coolingThreshold, { v -> app.update { it.copy(coolingThreshold = v ?: 0) } }, t("Amount"), c.baseCurrency)
                VSpace(8.dp)
                ChoiceChips(listOf(24, 48, 72), c.coolingHours, { f.t("%1 hours", f.digits("$it")) }) { v -> app.update { it.copy(coolingHours = v) } }
            } }
        }
    }
    if (choosing) {
        val apps by vm.apps.collectAsStateWithLifecycle()
        var search by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Choose your bank apps"), { choosing = false }, t("Done"), onSave = { choosing = false }) {
            Hint(t("Only notifications of the apps you switch on are read. If your bank sends SMS, choose your messages app."))
            TextBox(search, { search = it }, t("Search"))
            apps.filter { it.name.contains(search, true) }.sortedByDescending { it.id in c.alertApps }.take(60).forEach { a -> SwitchRow(a.name, a.id in c.alertApps) { on -> app.update { it.copy(alertApps = if (on) it.alertApps + a.id else it.alertApps - a.id) } } }
        }
    }
    disclosure?.let { kind ->
        val sms = kind == "sms"
        // Prominent disclosure, shown before the system asks for anything.
        FormSheet(if (sms) t("Before you allow SMS access") else t("Before you allow notification access"), { disclosure = null }, t("I agree"), onSave = {
            disclosure = null
            if (sms) smsPermission.launch(Manifest.permission.READ_SMS)
            else { app.update { it.copy(alertsEnabled = true) }; choosing = granted; if (granted) BankNotificationListener.rebind(context); if (!granted) context.startActivity(BankNotificationListener.settingsIntent(context)) }
        }) {
            Text(if (sms) t("When you tap Scan bank SMS, Mizan reads the SMS messages in your inbox, up to 60 days back, to find bank payments. They may contain private text.") else t("Mizan reads the text of notifications from the apps you choose next to find bank payments, also while the app is closed."))
            listOf("Reading happens only on this phone.", "Text that is not about a payment is ignored at once. The original text is never stored.", "From a payment, Mizan keeps only the amount, currency, type, shop, date, time and the last four digits of the card or account.", "Nothing is shared with anyone. If you turn on Google Drive backup, saved payments are part of the encrypted backup.", "You can take back this access at any time in your phone's settings.").forEach { Text("•  " + t(it), style = MaterialTheme.typography.bodyMedium) }
            LinkButton({ disclosure = null }) { Text(t("No thanks")) }
        }
    }
}

@Composable
fun AssistantScreen(s: FinanceState, app: AppViewModel, vm: ToolsViewModel, onBack: () -> Unit) {
    val f = fmt
    val download by vm.download.collectAsStateWithLifecycle()
    val installed by vm.modelInstalled.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(download) { vm.checkModel() }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::installModel) }
    var url by rememberSaveable { mutableStateOf(s.settings.llmUrl) }
    Screen(t("Assistant"), onBack, help = HelpPage.ASSISTANT) { inner ->
        ScreenList(inner) {
            item { SectionCard { CardTitle(t("Built-in assistant")); Text(t("Always on. It answers from your own entries and the built-in help, with exact calculations, draws the charts you ask for and tells jokes. Nothing to download."), style = MaterialTheme.typography.bodyMedium) } }
            item { SectionCard { SwitchRow(t("Look things up on Wikipedia"), s.settings.webAnswers, t("Questions about the world are answered from there. Only the question itself is sent, never your figures.")) { v -> app.update { it.copy(webAnswers = v) } } } }
            item { SectionCard {
                CardTitle(t("Free chat (optional)"))
                Text(t("Turns the assistant into a free chat partner for any question, from finance to fun facts. It runs on this phone, so nobody reads along. It needs about 1.6 GB of storage and is downloaded from Hugging Face, on Wi-Fi only. Mizan still works out every figure about your money itself."), style = MaterialTheme.typography.bodyMedium)
                if (!vm.llm.deviceIsCapable()) Hint(t("This phone has little memory. The model may be slow or fail to start."), Modifier.padding(top = 6.dp))
                VSpace(8.dp)
                if (installed) {
                    SwitchRow(t("Use the model"), s.settings.llmEnabled) { v -> app.update { it.copy(llmEnabled = v) } }
                    Hint(t("Size: %1 MB", f.digits("${vm.llm.sizeBytes / 1_048_576}")))
                    LinkButton({ vm.removeModel() }) { Text(t("Remove the model")) }
                } else when (val d = download) {
                    is LocalLlm.Download.Running -> { LinearProgressIndicator({ d.percent / 100f }, Modifier.fillMaxWidth()); Hint(f.digits("${d.percent}%")); TextButton({ vm.llm.cancelDownload() }) { Text(t("Cancel")) } }
                    LocalLlm.Download.Waiting -> { Hint(t("Waiting for Wi-Fi")); LinkButton({ vm.llm.cancelDownload() }) { Text(t("Cancel")) } }
                    else -> {
                        if (d is LocalLlm.Download.Failed) Text(t("The download failed. Check your Wi-Fi, the address and free storage, then try again."), color = moneyColors.expense)
                        Button({ app.update { it.copy(llmUrl = url.trim(), llmEnabled = true) }; vm.llm.startDownload(url.trim()) }, enabled = !busy) { Text(t("Download on Wi-Fi")) }
                        LinkButton({ file.launch(arrayOf("*/*")) }, enabled = !busy) { Text(t("Use a model file from this phone")) }
                        TextBox(url, { url = it }, t("Other model address (optional)"), keyboard = KeyboardType.Uri)
                    }
                }
            } }
        }
    }
}

/** The full texts, as the licenses ask for. One card per project, closed until it is tapped. */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val parts by androidx.compose.runtime.produceState(emptyList<Pair<String, String>>()) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("licenses/en.md").use { it.readBytes().decodeToString() }.split(Regex("(?m)^## ")).drop(1).map { it.substringBefore('\n').trim() to it.substringAfter('\n').trim() }
        }
    }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Screen(t("Open source licenses"), onBack) { inner ->
        ScreenList(inner) {
            item { Hint(t("Mizan is built with these free projects. Thank you to everyone who made them.")) }
            items(parts.size, key = { parts[it].first }) { i ->
                val (name, text) = parts[i]
                SectionCard(onClick = { open = if (open == name) null else name }) { Text(name, style = MaterialTheme.typography.titleMedium); if (open == name) { VSpace(8.dp); Text(text, style = MaterialTheme.typography.bodySmall) } }
            }
        }
    }
}

/** The log as a file, for whoever wants to look at it or attach it to a report by hand. */
private suspend fun shareLog(context: Context) {
    val uri = withContext(Dispatchers.IO) {
        val file = java.io.File(java.io.File(context.cacheDir, "capture").apply { mkdirs() }, Diagnostics.FILE)
        file.writeText(Diagnostics.text())
        androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/json").putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(null, uri) }
    runCatching { context.startActivity(android.content.Intent.createChooser(send, null)) }.onFailure { Messages.show("No app was found that can take this file.") }
}

/** Asked once, after the app went down by itself. Nothing is sent without a yes. */
@Composable
fun CrashQuestion(answer: (Boolean) -> Unit) {
    MizanDialog(
        { answer(false) }, title = { Text(t("Mizan closed by itself last time")) }, modifier = Modifier.testTag("crash_question"),
        text = { Text(t("May Mizan send a report, now and if it happens again? It goes to the developer and holds the type of error, the lines of code, the last pages, the theme, and the model and language of the phone. Never amounts, names or notes. You can change this under Security and privacy.")) },
        confirmButton = { TextButton({ answer(true) }) { Text(t("Send reports")) } }, dismissButton = { TextButton({ answer(false) }) { Text(t("No, thanks")) } },
    )
}
