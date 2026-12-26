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
import app.mizan.budget.backup.BackupManager
import app.mizan.budget.backup.DriveBlobStore
import app.mizan.budget.backup.ExportFormat
import app.mizan.budget.backup.Exporter
import app.mizan.budget.data.Clock
import app.mizan.budget.data.Digest
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.core.data.FxRepository
import app.mizan.core.domain.AnomalyDetector
import app.mizan.core.domain.PlannedStatus
import app.mizan.core.math.BudgetLevel
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

object Schedule {
    fun start(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "housekeeping", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<HousekeepingWorker>(6, TimeUnit.HOURS).build(),
        )
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "online", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<OnlineWorker>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES).build(),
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

/** Offline chores: due bills, trash clean-up, reminders, digest and the monthly report file. */
class HousekeepingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val settings: SettingsStore by inject()
    private val ledger: RoomLedgerRepository by inject()
    private val planning: RoomPlanningRepository by inject()
    private val store: FinanceStore by inject()

    override suspend fun doWork(): Result {
        val s = settings.now()
        if (!s.onboarded) return Result.success()
        val now = Clock.now()
        val today = Clock.today()
        planning.postDueItems(today, now)
        ledger.purgeTrash(now - TRASH_DAYS * DAY)

        val notices = Notices(applicationContext)
        val f = Formatter(Strings.load(applicationContext, s.language), s)
        val state = store.current()

        for (p in planning.planned().first().filter { it.status == PlannedStatus.WAITING && it.decideAt <= now }) {
            notices.reminder(1_000 + p.id.toInt(), f.t("Still want it?"), f.t("The waiting time for %1 is over.", p.name), "planned")
        }
        if (s.backupReminder && now - s.lastBackupAt > 30 * DAY && now - s.lastDriveBackupAt > 30 * DAY && state.transactions.isNotEmpty() && today.day == 1) {
            notices.reminder(3, f.t("Time for a backup"), f.t("Your last encrypted backup is more than a month old."), "backup")
        }
        if (s.digest != Digest.OFF) digest(notices, f, s.digest, s.digestHour, s.lastDigestAt, now)
        if (s.monthlyReport && s.reportFolder.isNotEmpty() && today == state.context.period.start) report(f)
        SafeToSpendWidget.refresh(applicationContext)
        return Result.success()
    }

    private suspend fun digest(notices: Notices, f: Formatter, kind: Digest, hour: Int, last: Long, now: Long) {
        val wait = if (kind == Digest.DAILY) 20 * 3_600_000L else 6 * DAY + 12 * 3_600_000L
        if (now - last < wait || Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < hour) return
        val state = store.current()
        val over = state.context.budgets.count { it.status.level == BudgetLevel.OVER }
        val waiting = planning.suggestions().first().size
        val found = AnomalyDetector.scan(state.analytics, state.transactions, state.context.period, state.context.cycle, state.today, state.context.recurring).count { it.severity >= 2 }
        val lines = listOfNotNull(
            if (over > 0) f.t("Budgets over their limit: %1", f.digits("$over")) else f.t("All budgets are within their limits."),
            if (waiting > 0) f.t("Alerts to review: %1", f.digits("$waiting")) else null,
            if (found > 0) f.t("Things worth a look: %1", f.digits("$found")) else null,
        )
        notices.digest(f.t("Your summary"), lines.joinToString("\n"))
        settings.update { it.copy(lastDigestAt = now) }
    }

    private suspend fun report(f: Formatter) {
        val state = store.current()
        val finished = state.context.cycle.previous(state.context.period)
        val tree = Uri.parse(state.settings.reportFolder)
        val name = "mizan-${finished.start}.pdf"
        runCatching {
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val file = DocumentsContract.createDocument(applicationContext.contentResolver, folder, ExportFormat.PDF.mime, name) ?: throw IOException("no file")
            applicationContext.contentResolver.openOutputStream(file)?.use { Exporter(state, f).write(ExportFormat.PDF, finished, it) }
        }
    }

    private companion object {
        const val DAY = 86_400_000L
        const val TRASH_DAYS = 30L
    }
}

/** Optional online chores. Anything that fails is retried later with growing pauses. */
class OnlineWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val settings: SettingsStore by inject()
    private val fx: FxRepository by inject()
    private val backup: BackupManager by inject()
    private val drive: DriveBlobStore by inject()

    override suspend fun doWork(): Result {
        val s = settings.now()
        var failed = false
        if (s.fxAuto && !fx.refresh(s.baseCurrency)) failed = true
        val password = backup.rememberedPassword()
        if (s.driveBackup && password != null) {
            try {
                val bytes = ByteArrayOutputStream().also { backup.export(it, password) }.toByteArray()
                drive.upload("mizan-${Clock.today()}.bak", bytes)
                settings.update { it.copy(lastDriveBackupAt = Clock.now()) }
            } catch (e: DriveBlobStore.NeedsConsent) {
                // Only the person can approve this again, so retrying is pointless.
                settings.update { it.copy(driveBackup = false) }
                val f = Formatter(Strings.load(applicationContext, s.language), s)
                Notices(applicationContext).reminder(4, f.t("Drive backup is paused"), f.t("Open Backup and connect Google Drive again."), "backup")
            } catch (e: Exception) {
                failed = true
            }
        }
        return if (failed && runAttemptCount < 8) Result.retry() else Result.success()
    }
}
