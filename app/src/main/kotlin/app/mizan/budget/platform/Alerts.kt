package app.mizan.budget.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.mizan.budget.AppActivity
import app.mizan.budget.R
import app.mizan.budget.data.Clock
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.SuggestionEntity
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.parsing.BankAlertParser
import app.mizan.core.parsing.EntryKind
import app.mizan.core.parsing.Fingerprint
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

/** Turns alert text into a suggestion. The text itself lives only in memory and is never stored or logged. */
class AlertIntake(private val planning: RoomPlanningRepository, private val settings: SettingsStore) {
    suspend fun offer(text: String, at: Long): Boolean {
        val currency = settings.now().baseCurrency
        val day = CalendarDate.fromUtcMillis(at, Clock.offset(at))
        val e = BankAlertParser.parse(text, currency, day) ?: return false
        val type = when (e.kind) { EntryKind.INCOME -> TxType.INCOME; EntryKind.TRANSFER -> TxType.TRANSFER; EntryKind.EXPENSE -> TxType.EXPENSE }
        return planning.addSuggestion(
            SuggestionEntity(
                type = type, amount = e.amount, currency = e.currency, payee = app.mizan.core.parsing.ShopNames.clean(e.merchant.orEmpty()), categoryHint = e.categoryHint, accountHint = e.accountHint,
                date = e.date ?: day, utcMillis = at,
                // The same purchase often arrives as a push and as an SMS within a few minutes.
                dedupeKey = Fingerprint.of(e.date ?: day, e.amount, "${e.kind}${e.currency}${e.balanceAfter ?: (at / 600_000)}"),
            ),
        )
    }
}

class BankNotificationListener : NotificationListenerService() {
    private val intake: AlertIntake by inject()
    private val settings: SettingsStore by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** With the feature off, the system connection is given back too. */
    override fun onListenerConnected() {
        scope.launch { if (!settings.now().alertsEnabled) requestUnbind() }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing || sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val app = sbn.packageName
        val extras = sbn.notification.extras
        val text = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT),
        ).joinToString(". ")
        val at = sbn.postTime
        scope.launch {
            val s = settings.now()
            if (!s.alertsEnabled || app !in s.alertApps || !intake.offer(text.take(MAX_TEXT), at)) return@launch
            // During quiet hours the inbox on Home fills silently and the summary mentions it.
            if (!QuietHours.isQuiet(s, Calendar.getInstance().get(Calendar.HOUR_OF_DAY))) Notices(this@BankNotificationListener).reviewAlerts(Formatter(Strings.load(applicationContext, s.language), s))
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val MAX_TEXT = 2_000

        fun rebind(context: Context) = requestRebind(ComponentName(context, BankNotificationListener::class.java))

        fun isGranted(context: Context): Boolean = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        fun settingsIntent(context: Context): Intent = if (android.os.Build.VERSION.SDK_INT >= 30) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, BankNotificationListener::class.java).flattenToString())
        } else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }
}

/** Opt-in, user-started scan of recent bank SMS. Everything that is not a bank alert is skipped in memory. */
class SmsScanner(private val context: Context, private val intake: AlertIntake, private val settings: SettingsStore) {
    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    suspend fun scan(): Int = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext 0
        val now = System.currentTimeMillis()
        val since = maxOf(settings.now().smsUpTo, now - 60L * 86_400_000L)
        var found = 0
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} > ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} ASC",
        )?.use { c -> while (c.moveToNext()) if (intake.offer(c.getString(0).orEmpty(), c.getLong(1))) found++ }
        settings.update { it.copy(smsUpTo = now) }
        found
    }
}

/** Notifications never contain amounts, so nothing leaks onto the lock screen. */
class Notices(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        val m = context.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT))
        m.createNotificationChannel(NotificationChannel(DIGEST, context.getString(R.string.channel_digest), NotificationManager.IMPORTANCE_LOW))
    }

    fun reviewAlerts(f: Formatter) = post(1, ALERTS, f.t("New bank alerts to review"), f.t("Open Mizan to confirm them."), "review")
    fun nudge(id: Int, title: String, body: String, route: String) = post(id, ALERTS, title, body, route)
    fun digest(title: String, body: String) = post(2, DIGEST, title, body, "home")
    fun reminder(id: Int, title: String, body: String, route: String) = post(id, DIGEST, title, body, route)

    private fun post(id: Int, channel: String, title: String, body: String, route: String) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(
            context, id, Intent(context, AppActivity::class.java).putExtra(AppActivity.ROUTE, route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            id,
            NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_tile).setContentTitle(title).setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body)).setContentIntent(open).setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build(),
        )
    }

    companion object {
        const val ALERTS = "alerts"
        const val DIGEST = "digest"
    }
}
