package app.mizan.budget.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.mizan.budget.account.AccountRepository
import app.mizan.budget.backup.BackupManager
import app.mizan.budget.backup.DriveBlobStore
import app.mizan.budget.backup.ExportFormat
import app.mizan.budget.backup.Exporter
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.Digest
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.ShareRepository
import app.mizan.budget.data.StartupGate
import app.mizan.budget.family.FamilySync
import app.mizan.budget.family.SyncStatus
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.core.data.FxRepository
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.AnomalyDetector
import app.mizan.core.domain.Commitments
import app.mizan.core.domain.Conscience
import app.mizan.core.domain.ErrorKind
import app.mizan.core.domain.Msg
import app.mizan.core.domain.Nudge
import app.mizan.core.domain.Nudges
import app.mizan.core.domain.PlannedStatus
import app.mizan.core.domain.ScheduleBuilder
import app.mizan.core.domain.TxType
import app.mizan.core.domain.WeekRecap
import app.mizan.core.math.AlertLevel
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

object Schedule {
    fun start(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "housekeeping", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<HousekeepingWorker>(3, TimeUnit.HOURS).build(),
        )
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "online", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<OnlineWorker>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES).build(),
        )
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "family", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<FamilyWorker>(30, TimeUnit.MINUTES).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }

    /** Soon after the last change, so a lost phone costs minutes and not days. A big ledger with photos waits longer. */
    fun accountCopy(context: Context, delayMinutes: Long) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "account", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AccountWorker>().setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES).build(),
        )
    }

    /** Once an hour while the market price is switched on, and never otherwise. */
    fun street(context: Context, on: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!on) { work.cancelUniqueWork("street"); return }
        work.enqueueUniquePeriodicWork(
            "street", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<StreetWorker>(1, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }

    /** Every hour while somebody waits for a price, and never otherwise. */
    fun prices(context: Context, on: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!on) { work.cancelUniqueWork("prices"); return }
        work.enqueueUniquePeriodicWork("prices", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<PriceWorker>(1, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    /** The second try for a change of the family, in case the app was closed or offline when it was made. */
    fun familyNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "family-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<FamilyWorker>().setInitialDelay(10, TimeUnit.SECONDS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build(),
        )
    }

    /** What was changed in a shared bill goes out at once, or as soon as there is a connection. */
    fun shareNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "share-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ShareWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build(),
        )
    }

    /** What waits for the developer leaves within seconds, or as soon as there is a connection. */
    fun reports(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "reports", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReportWorker>().setInitialDelay(3, TimeUnit.SECONDS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build(),
        )
    }

    /** Runs as soon as there is a connection and keeps retrying until it works. */
    fun onlineNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "online-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<OnlineWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build(),
        )
    }
}

private suspend fun familyAlerts(context: Context, family: FamilyRepository, f: Formatter) = family.takeAlerts().forEachIndexed { i, (name, level) ->
    Notices(context).reminder(2_000 + i, f.t("Family budget"), if (level == AlertLevel.OVER) f.t("%1 is used up.", name) else f.t("%1 is close to its limit.", name), "family")
}

object QuietHours {
    /** The window may run over midnight. Equal hours mean there is no quiet time. */
    fun isQuiet(s: AppSettings, hour: Int): Boolean = s.quietHours && when {
        s.quietStart == s.quietEnd -> false
        s.quietStart < s.quietEnd -> hour in s.quietStart until s.quietEnd
        else -> hour >= s.quietStart || hour < s.quietEnd
    }
}

/** The daily summary comes at its hour, the weekly one on its day. A phone that was off then gets it on the days after. */
object DigestTime {
    private const val DAY = 86_400_000L
    fun due(s: AppSettings, today: CalendarDate, hour: Int, now: Long): Boolean {
        if (hour < s.digestHour || QuietHours.isQuiet(s, hour)) return false
        val since = now - s.lastDigestAt
        return when (s.digest) {
            Digest.OFF -> false
            Digest.DAILY -> since >= 20 * 3_600_000L
            Digest.WEEKLY -> if (today.weekday == s.digestDay) since >= DAY else s.lastDigestAt > 0 && since >= 7 * DAY + DAY / 2
        }
    }
}

/** Offline chores: due bills, trash clean-up, reminders, digest and the monthly report file. */
class HousekeepingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val settings: SettingsStore by inject()
    private val ledger: RoomLedgerRepository by inject()
    private val planning: RoomPlanningRepository by inject()
    private val store: FinanceStore by inject()
    private val vault: ReceiptVault by inject()
    private val backup: BackupManager by inject()
    private val family: FamilyRepository by inject()
    private val wealth: app.mizan.budget.data.RoomWealthRepository by inject()
    private val documents: app.mizan.budget.vault.IdVault by inject()
    private val gate: StartupGate by inject()

    override suspend fun doWork(): Result {
        if (!gate.isReady()) return Result.success()
        val s = settings.now()
        if (!s.onboarded || s.demo) return Result.success()
        val now = Clock.now()
        val today = Clock.today()
        planning.postDueItems(today, now)
        ledger.purgeTrash(now - TRASH_DAYS * DAY)
        planning.expireSuggestions(now - TRASH_DAYS * DAY)
        // A safety copy may still point at an old photo, so photos wait until those copies are gone.
        if (backup.listSnapshots().none { now - it.createdAt < TRASH_DAYS * DAY }) vault.sweep(planning.receiptFiles(), now - DAY)

        val f = Formatter(Strings.load(applicationContext, s.language), s)
        val state = store.current()
        if (!QuietHours.isQuiet(s, Calendar.getInstance().get(Calendar.HOUR_OF_DAY))) { reminders(s, state, f, now); familyAlerts(applicationContext, family, f) }
        if (s.digest != Digest.OFF) digest(Notices(applicationContext), f, s, now)
        if (s.monthlyReport && s.reportFolder.isNotEmpty()) report(s, state, f)
        MoneyWidgets.refresh(applicationContext)
        return Result.success()
    }

    /** Each reminder is shown once, not on every run. */
    private suspend fun reminders(s: AppSettings, state: FinanceState, f: Formatter, now: Long) {
        val notices = Notices(applicationContext)
        val due = planning.planned().first().filter { it.status == PlannedStatus.WAITING && it.decideAt <= now }
        for (p in due) if ("${p.id}" !in s.notifiedPlanned) notices.reminder(1_000 + p.id.toInt(), f.t("Still want it?"), f.t("The waiting time for %1 is over.", p.name), "planned")
        val shown = due.map { "${it.id}" }.toSet()
        if (shown != s.notifiedPlanned.filter { it[0].isDigit() }.toSet()) settings.update { it.copy(notifiedPlanned = shown + it.notifiedPlanned.filterNot { k -> k[0].isDigit() }) }
        if (s.nudges) {
            val found = Nudges.find(state.context, state.buckets.values, AnomalyDetector.scan(state.analytics, state.transactions, state.context.period, state.context.cycle, state.today, state.context.recurring)) + listOfNotNull(if (s.conscience) Conscience.speak(state.context)?.let { Nudge("conscience:${it.key}", Msg("A friendly word"), it.text, "reports/THIS_MONTH") } else null)
            val fresh = found.filter { it.key !in s.notifiedNudges }
            fresh.take(MAX_NUDGES).forEach { n -> notices.nudge(NUDGE_IDS + (n.key.hashCode() and 0xFFFF), f.message(n.title), f.message(n.body), n.destination) }
            // What is over is forgotten, so the list does not grow for ever; facts of this period stay known even if they come and go.
            val keep = s.notifiedNudges.filter { k -> k.endsWith(state.context.period.start.toString()) || found.any { it.key == k } }.toSet() + fresh.map { it.key }
            if (keep != s.notifiedNudges) settings.update { it.copy(notifiedNudges = keep) }
        }
        // Payments and payouts of installments and circles, each round once.
        val promised = Commitments.reminders(state.installments, state.circles, state.today)
        for (r in promised) if ("m${r.key}" !in s.notifiedPlanned) {
            notices.reminder(3_000 + (r.key.hashCode() and 0xFFF), r.name, if (r.payout) f.t("It is your turn on %1.", f.date(r.on)) else f.t("A payment is due on %1.", f.date(r.on)), "commitments")
        }
        val rounds = promised.map { "m${it.key}" }.toSet()
        if (s.notifiedPlanned.filter { it.startsWith("m") }.toSet() != rounds) settings.update { it.copy(notifiedPlanned = it.notifiedPlanned.filterNot { k -> k.startsWith("m") }.toSet() + rounds) }
        // Renewals, free trials, warranties, documents, cards, limits of trips and payday, each occasion once.
        val occasions = Reminders.find(state, wealth.cards().first(), planning.receiptTexts().first(), documents.ending(), wealth.groups().first(), wealth.costs().first(), state.today, f)
        for (o in occasions) if ("n${o.key}" !in s.notifiedPlanned) notices.reminder(20_000 + (o.key.hashCode() and 0xFFFF), o.title, o.body, o.route)
        val told = occasions.map { "n${it.key}" }.toSet()
        if (s.notifiedPlanned.filter { it.startsWith("n") }.toSet() != told) settings.update { it.copy(notifiedPlanned = it.notifiedPlanned.filterNot { k -> k.startsWith("n") }.toSet() + told) }
        if (s.cashCheck && state.balances.any { it.account.type == AccountType.CASH && !it.account.archived } && now - maxOf(s.lastCashCheckAt, s.lastCashNoticeAt) > 7 * DAY) {
            notices.reminder(6, f.t("Time to count your cash"), f.t("Compare your wallet with Mizan and find what was forgotten."), "cash")
            settings.update { it.copy(lastCashNoticeAt = now) }
        }
        if (s.backupReminder && state.transactions.isNotEmpty() && now - maxOf(s.lastBackupAt, s.lastDriveBackupAt, s.lastAccountBackupAt, s.lastReminderAt) > 30 * DAY) {
            notices.reminder(3, f.t("Time for a backup"), f.t("There is no encrypted backup from the last month. Save one now."), "backup")
            settings.update { it.copy(lastReminderAt = now) }
        }
    }

    private suspend fun digest(notices: Notices, f: Formatter, s: AppSettings, now: Long) {
        val state = store.current()
        if (!DigestTime.due(s, state.today, Calendar.getInstance().get(Calendar.HOUR_OF_DAY), now)) return
        val over = state.context.budgets.count { it.status.level == BudgetLevel.OVER }
        val waiting = planning.suggestions().first().size
        val found = AnomalyDetector.scan(state.analytics, state.transactions, state.context.period, state.context.cycle, state.today, state.context.recurring).count { it.severity >= 2 }
        val bills = ScheduleBuilder.upcoming(state.context.recurring.filter { it.type == TxType.EXPENSE }, Period(state.today, state.today.plusDays(6)), state.context.toBase).size
        // The week in figures. With hidden balances only what tells no amount is written on the lock screen.
        val recap = if (s.digest == Digest.WEEKLY && !s.hideBalances && state.analytics.earliest != null) WeekRecap.of(state.analytics, state.today).lines(amounts = !s.locked).map(f::plainMessage) else emptyList()
        val lines = recap + listOfNotNull(
            if (bills > 0) f.t("Bills in the next 7 days: %1", f.digits("$bills")) else null,
            if (over > 0) f.t("Categories over their limit: %1", f.digits("$over")) else f.t("Every category is within its limit."),
            if (waiting > 0) f.t("Alerts to review: %1", f.digits("$waiting")) else null,
            if (found > 0) f.t("Things worth a look: %1", f.digits("$found")) else null,
        )
        notices.digest(f.t(if (s.digest == Digest.WEEKLY) "Your week" else "Your summary"), lines.joinToString("\n"))
        settings.update { it.copy(lastDigestAt = now) }
    }

    /** Remembers the last period it wrote, so a phone that was off on the first day still gets its report. */
    private suspend fun report(s: AppSettings, state: FinanceState, f: Formatter) {
        val finished = state.context.cycle.previous(state.context.period)
        if (finished.start.epochDay <= s.lastReportPeriod) return
        val tree = Uri.parse(s.reportFolder)
        val saved = runCatching {
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val resolver = applicationContext.contentResolver
            val file = DocumentsContract.createDocument(resolver, folder, ExportFormat.PDF.mime, "mizan-${finished.start}.pdf") ?: throw IOException("no file")
            resolver.openOutputStream(file)?.use { Exporter(state, f).write(ExportFormat.PDF, finished, it) } ?: throw IOException("no stream")
        }.isSuccess
        if (saved) settings.update { it.copy(lastReportPeriod = finished.start.epochDay.toLong()) }
        else Notices(applicationContext).reminder(5, f.t("The report could not be saved"), f.t("Choose the report folder again under Export."), "export")
    }

    private companion object {
        const val DAY = 86_400_000L
        const val TRASH_DAYS = 30L
        const val MAX_NUDGES = 4
        const val NUDGE_IDS = 100_000
    }
}

/** Optional online chores. Anything that fails is retried later with growing pauses. */
class OnlineWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val settings: SettingsStore by inject()
    private val fx: FxRepository by inject()
    private val backup: BackupManager by inject()
    private val drive: DriveBlobStore by inject()
    private val assets: AssetUpdater by inject()
    private val gate: StartupGate by inject()
    private val reports: ReportCenter by inject()

    override suspend fun doWork(): Result {
        if (!gate.isReady()) return Result.success()
        val s = settings.now()
        val now = Clock.now()
        var failed = false
        // Each chore keeps its own time, so a failing one never makes the other run again.
        if (s.fxAuto && now - s.lastFxAt > NEARLY_A_DAY) {
            if (fx.refresh(s.baseCurrency)) settings.update { it.copy(lastFxAt = now) } else failed = true
        }
        if (now - s.lastAssetsAt > NEARLY_A_DAY && !assets.run()) failed = true
        if (s.updateCheck && now - s.lastUpdateCheckAt > NEARLY_A_DAY) {
            val before = s.latestVersion
            when (UpdateCheck.run(settings)) {
                null -> failed = true
                // Told once for every version, not every day.
                true -> if (settings.now().latestVersion != before) { val f = Formatter(Strings.load(applicationContext, s.language), s); Notices(applicationContext).reminder(7, f.t("A new version is ready"), f.t("Open Settings to download it."), "settings") }
                false -> Unit
            }
        }
        val password = backup.rememberedPassword()
        if (s.driveBackup && !s.demo && password != null && now - s.lastDriveBackupAt > NEARLY_A_DAY) {
            try {
                backup.packed(password) { drive.upload("mizan-${Clock.today()}.bak", it) }
                settings.update { it.copy(lastDriveBackupAt = Clock.now()) }
            } catch (e: DriveBlobStore.NeedsConsent) {
                // Only the person can approve this again, so retrying is pointless.
                settings.update { it.copy(driveBackup = false) }
                val f = Formatter(Strings.load(applicationContext, s.language), s)
                Notices(applicationContext).reminder(4, f.t("Drive backup is paused"), f.t("Open Backup and restore, then connect Google Drive again."), "backup")
            } catch (e: Exception) {
                Diagnostics.error(ErrorKind.DRIVE, e)
                failed = true
            }
        }
        try { reports.collect(); reports.snapshot(); reports.flush() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Diagnostics.error(ErrorKind.OTHER, e) }
        if (s.accountReady && s.accountBackup && now - s.lastAccountBackupAt > NEARLY_A_DAY) Schedule.accountCopy(applicationContext, 0)
        return if (failed && runAttemptCount < 8) Result.retry() else Result.success()
    }

    private companion object { const val NEARLY_A_DAY = 20 * 3_600_000L }
}

/** Puts an encrypted copy into the person's account. */
class AccountWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val drive: DriveBlobStore by inject()
    private val settings: SettingsStore by inject()
    private val account: AccountRepository by inject()
    private val gate: StartupGate by inject()

    override suspend fun doWork(): Result {
        val s = settings.now()
        if (!gate.isReady() || !s.onboarded || s.demo || !s.accountReady || !s.accountBackup || s.accountProblem) return Result.success()
        val again = account.backUpQuietly()
        if (settings.now().accountProblem) { val f = Formatter(Strings.load(applicationContext, s.language), s); Notices(applicationContext).reminder(8, f.t("Your account needs you"), f.t("Log in again, so that copies are saved."), "account") }
        // Not after every entry: a whole copy with photos is large. The account has each change within a minute anyway.
        val late = settings.now().let { it.driveMirror && Clock.now() - it.lastMirrorAt > MIRROR_EVERY && it.lastAccountBackupAt > it.lastMirrorAt }
        if (late) try { account.mirror(drive) } catch (e: DriveBlobStore.NeedsConsent) {
            settings.update { it.copy(driveMirror = false) }
            val f = Formatter(Strings.load(applicationContext, s.language), s)
            Notices(applicationContext).reminder(4, f.t("Drive backup is paused"), f.t("Open Account and connect Google Drive again."), "account")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Diagnostics.error(ErrorKind.DRIVE, e) }
        return if (again && runAttemptCount < 8) Result.retry() else Result.success()
    }

    private companion object { const val MIRROR_EVERY = 6 * 3_600_000L }
}

/** Looks at the prices somebody is waiting for. What was crossed is told once. */
class PriceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val gate: StartupGate by inject()
    private val assets: AssetUpdater by inject()
    override suspend fun doWork(): Result { if (gate.isReady()) assets.run(); return Result.success() }
}

/** Keeps the rates fresh while the app is closed. */
class StreetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val settings: SettingsStore by inject()
    private val fx: FxRepository by inject()
    private val gate: StartupGate by inject()
    private val assets: AssetUpdater by inject()

    override suspend fun doWork(): Result {
        if (gate.isReady()) FreshRates.run(settings, fx, metals = { assets.metals() })
        return Result.success()
    }
}

/** Exchanges encrypted packets with the family's sync service and tells about budgets that are running out. */
class FamilyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val family: FamilyRepository by inject()
    private val sync: FamilySync by inject()
    private val share: ShareRepository by inject()
    private val settings: SettingsStore by inject()
    private val gate: StartupGate by inject()

    override suspend fun doWork(): Result {
        if (!gate.isReady()) return Result.success()
        if (settings.now().demo) return Result.success()
        runCatching { share.syncAll() }
        val synced = sync.once()
        val s = settings.now()
        if (!QuietHours.isQuiet(s, Calendar.getInstance().get(Calendar.HOUR_OF_DAY))) {
            val f = Formatter(Strings.load(applicationContext, s.language), s)
            familyAlerts(applicationContext, family, f)
        }
        // What is written on the server's side does not get better by asking again and again.
        return if (synced || runAttemptCount >= 8 || sync.statuses.value.values.all { it is SyncStatus.Problem || it is SyncStatus.Synced || it is SyncStatus.Unknown }) Result.success() else Result.retry()
    }
}

/** Shared bills and groups, when their page is not open or was offline. */
class ShareWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val share: ShareRepository by inject()
    private val people: app.mizan.budget.data.PeopleRepository by inject()
    private val settings: SettingsStore by inject()

    /** Somebody shares a bill with this account. It is told once and waits on the page of the outings. */
    private suspend fun letters() {
        val s = settings.now()
        if (s.accountEmail.isEmpty()) return
        val known = people.letters.value.map { it.id }.toSet()
        people.check()
        val f = Formatter(Strings.load(applicationContext, s.language), s)
        for (x in people.letters.value) if (x.id !in known && "l${x.id}" !in s.notifiedPlanned) { Notices(applicationContext).reminder(19_000 + (x.id % 500).toInt(), x.what, f.t("%1 shares \"%2\" with you", x.from, x.what), "outings"); settings.update { it.copy(notifiedPlanned = it.notifiedPlanned + "l${x.id}") } }
    }
    private val gate: StartupGate by inject()

    override suspend fun doWork(): Result {
        if (!gate.isReady()) return Result.success()
        runCatching { letters() }
        return try { share.syncAll(); Result.success() } catch (e: IOException) { if (runAttemptCount >= 8) Result.success() else Result.retry() } catch (_: app.mizan.core.data.LedgerException) { Result.success() }
    }
}

/** Sends what waits for the developer. Nothing waits unless somebody wrote a report or allowed it. */
class ReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val reports: ReportCenter by inject()
    private val gate: StartupGate by inject()

    override suspend fun doWork(): Result {
        if (!gate.isReady() || !reports.configured) return Result.success()
        reports.collect()
        return if (reports.flush() || runAttemptCount >= 8) Result.success() else Result.retry()
    }
}
