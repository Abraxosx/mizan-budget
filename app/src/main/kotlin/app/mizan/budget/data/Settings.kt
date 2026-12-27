package app.mizan.budget.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.Weekday
import app.mizan.core.parsing.DateOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK, OLED }
enum class Digest { OFF, DAILY, WEEKLY }

enum class HomeCard { SAFE, ALERTS, CASH, TEMPLATES, ACCOUNTS, RATE, PACE, BUDGETS, UPCOMING, CATEGORIES, GOALS, NARRATIVE, STREAK, RECENT, PLANS }

/** A filter kept for the pinned bar on Home, stored as the route that opens it. */
@Immutable
data class SavedFilter(val name: String, val route: String)

@Immutable
data class AppSettings(
    val onboarded: Boolean = false,
    val baseCurrency: String = "IQD",
    val cycle: BudgetCycle = BudgetCycle.Monthly(1),
    /** Empty follows the phone's language. */
    val language: String = "",
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val accent: Int = DEFAULT_ACCENT,
    val compact: Boolean = false,
    val hideBalances: Boolean = false,
    val easternDigits: Boolean = false,
    val hideDecimals: Boolean = false,
    val thousandSeparator: String = ",",
    val decimalSeparator: String = ".",
    val symbolAfter: Boolean = false,
    val dateOrder: DateOrder = DateOrder.DMY,
    val firstWeekday: Weekday = Weekday.SATURDAY,
    val homeCards: List<HomeCard> = HomeCard.entries.toList(),
    val hiddenCards: Set<HomeCard> = emptySet(),
    val savedFilters: List<SavedFilter> = emptyList(),
    val pinHash: String = "",
    val biometric: Boolean = false,
    val lockTimeoutSeconds: Int = 30,
    val secureScreen: Boolean = false,
    val alertsEnabled: Boolean = false,
    val quietHours: Boolean = true,
    val digest: Digest = Digest.WEEKLY,
    val digestHour: Int = 20,
    val fxAuto: Boolean = false,
    val driveBackup: Boolean = false,
    val monthlyReport: Boolean = false,
    /** Where scheduled reports are written; a folder the user picked. */
    val reportFolder: String = "",
    val backupReminder: Boolean = true,
    val lastBackupAt: Long = 0,
    val lastDriveBackupAt: Long = 0,
    val coolingThreshold: Long = 0,
    val coolingHours: Int = 24,
    val runwayMonths: Int = 6,
    val savingsBps: Long = 2_000,
    val streaks: Boolean = true,
    val seenVersion: Int = 0,
    val llmEnabled: Boolean = false,
    val llmUrl: String = "",
    val crashReports: Boolean = false,
    val smsUpTo: Long = 0,
    val lastDigestAt: Long = 0,
    /** Hours of the day between which no notification is shown. */
    val quietStart: Int = 22,
    val quietEnd: Int = 8,
    /** Packages whose notifications may be read. Nothing is read from any other app. */
    val alertApps: Set<String> = emptySet(),
    /** Set while the main currency is being changed, so an interrupted change can be finished. */
    val pendingBase: String = "",
    val lastReportPeriod: Long = 0,
    val lastReminderAt: Long = 0,
    val notifiedPlanned: Set<String> = emptySet(),
    val voiceNoticeSeen: Boolean = false,
    val lastFxAt: Long = 0,
    /** Asks GitHub once a day whether a newer version exists. */
    val updateCheck: Boolean = false,
    val latestVersion: String = "",
    val lastUpdateCheckAt: Long = 0,
    /** Alerts about budgets, prices and double charges as they happen, not only in the summary. */
    val nudges: Boolean = true,
    val notifiedNudges: Set<String> = emptySet(),
    val cashCheck: Boolean = false,
    val lastCashCheckAt: Long = 0,
    val lastCashNoticeAt: Long = 0,
    /** The generator subscription: thousandths of an ampere, the price of one, and the bill they belong to. */
    val generatorAmps: Long = 0,
    val generatorPrice: Long = 0,
    val generatorItem: Long = 0,
    /** The market price of the dollar, read from a public channel of money changers. The city is only a label. */
    val streetOn: Boolean = false,
    val streetChannel: String = STREET_CHANNEL,
    val streetCity: String = STREET_CITY,
    val streetCurrency: String = "IQD",
    /** Whether the person's own money is counted at that price. */
    val streetUsed: Boolean = false,
    /** The last price: one dollar in [streetCurrency] times 10^9, when it was posted, and the last price of the day before. */
    val street: Long = 0,
    val streetAt: Long = 0,
    val streetBefore: Long = 0,
    val streetClosed: Boolean = false,
    /** Other currencies in dollars, such as "EUR=1065000000;GBP=1260000000". */
    val streetOthers: String = "",
    val lastStreetAt: Long = 0,
) {
    val locked: Boolean get() = pinHash.isNotEmpty()

    companion object {
        const val DEFAULT_ACCENT: Int = 0xFF0F766E.toInt()
        const val STREET_CHANNEL = "PMCgroup"
        const val STREET_CITY = "Sulaymaniyah"
    }
}

private val Context.dataStore by preferencesDataStore("settings")

/** Failed PIN attempts: how many, when the last one was, and in which start of the phone. */
data class Lockout(val failures: Int, val at: Long, val boot: Int)

class SettingsStore(private val context: Context) {
    val settings: Flow<AppSettings> = context.dataStore.data.map(::read).distinctUntilChanged()
    val baseCurrency: Flow<String> = settings.map { it.baseCurrency }.distinctUntilChanged()

    suspend fun now(): AppSettings = settings.first()

    suspend fun update(change: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val s = change(read(p))
            p[ONBOARDED] = s.onboarded
            p[BASE] = s.baseCurrency
            p[CYCLE] = s.cycle.encode()
            p[LANGUAGE] = s.language
            p[THEME] = s.theme.name
            p[DYNAMIC] = s.dynamicColor
            p[ACCENT] = s.accent
            p[COMPACT] = s.compact
            p[HIDE] = s.hideBalances
            p[EASTERN] = s.easternDigits
            p[NO_DECIMALS] = s.hideDecimals
            p[THOUSANDS] = s.thousandSeparator
            p[DECIMAL] = s.decimalSeparator
            p[SYMBOL_AFTER] = s.symbolAfter
            p[DATE_ORDER] = s.dateOrder.name
            p[WEEKDAY] = s.firstWeekday.name
            p[CARDS] = s.homeCards.joinToString(",") { it.name }
            p[HIDDEN_CARDS] = s.hiddenCards.joinToString(",") { it.name }
            p[FILTERS] = s.savedFilters.joinToString("\n") { it.name.replace(Regex("[\\n\\t]"), " ") + "\t" + it.route }
            p[PIN] = s.pinHash
            p[QUIET_START] = s.quietStart
            p[QUIET_END] = s.quietEnd
            p[ALERT_APPS] = s.alertApps
            p[PENDING_BASE] = s.pendingBase
            p[LAST_REPORT] = s.lastReportPeriod
            p[LAST_REMINDER] = s.lastReminderAt
            p[NOTIFIED] = s.notifiedPlanned
            p[VOICE_OK] = s.voiceNoticeSeen
            p[LAST_FX] = s.lastFxAt
            p[UPDATE_CHECK] = s.updateCheck
            p[LATEST] = s.latestVersion
            p[LAST_UPDATE_CHECK] = s.lastUpdateCheckAt
            p[NUDGES] = s.nudges
            p[NOTIFIED_NUDGES] = s.notifiedNudges
            p[CASH_CHECK] = s.cashCheck
            p[LAST_CASH] = s.lastCashCheckAt
            p[LAST_CASH_NOTICE] = s.lastCashNoticeAt
            p[GEN_AMPS] = s.generatorAmps
            p[GEN_PRICE] = s.generatorPrice
            p[GEN_ITEM] = s.generatorItem
            p[STREET_ON] = s.streetOn
            p[STREET_CHANNEL] = s.streetChannel
            p[STREET_CITY] = s.streetCity
            p[STREET_CURRENCY] = s.streetCurrency
            p[STREET_USED] = s.streetUsed
            p[STREET] = s.street
            p[STREET_AT] = s.streetAt
            p[STREET_BEFORE] = s.streetBefore
            p[STREET_CLOSED] = s.streetClosed
            p[STREET_OTHERS] = s.streetOthers
            p[LAST_STREET] = s.lastStreetAt
            p[BIOMETRIC] = s.biometric
            p[TIMEOUT] = s.lockTimeoutSeconds
            p[SECURE] = s.secureScreen
            p[ALERTS] = s.alertsEnabled
            p[QUIET] = s.quietHours
            p[DIGEST] = s.digest.name
            p[DIGEST_HOUR] = s.digestHour
            p[FX_AUTO] = s.fxAuto
            p[DRIVE] = s.driveBackup
            p[REPORT] = s.monthlyReport
            p[REPORT_FOLDER] = s.reportFolder
            p[REMINDER] = s.backupReminder
            p[LAST_BACKUP] = s.lastBackupAt
            p[LAST_DRIVE] = s.lastDriveBackupAt
            p[COOLING] = s.coolingThreshold
            p[COOLING_HOURS] = s.coolingHours
            p[RUNWAY] = s.runwayMonths
            p[SAVINGS] = s.savingsBps
            p[STREAKS] = s.streaks
            p[SEEN] = s.seenVersion
            p[LLM] = s.llmEnabled
            p[LLM_URL] = s.llmUrl
            p[CRASH] = s.crashReports
            p[SMS] = s.smsUpTo
            p[LAST_DIGEST] = s.lastDigestAt
        }
    }

    /** Failed PIN attempts are kept apart, so changing a setting never resets the lockout. */
    val lockout: Flow<Lockout> = context.dataStore.data.map { Lockout(it[FAILURES] ?: 0, it[LAST_FAILURE] ?: 0L, it[FAILURE_BOOT] ?: 0) }.distinctUntilChanged()

    /** [at] is time since the phone started and [boot] counts its restarts, because the clock can be changed by hand. */
    suspend fun recordAttempt(success: Boolean, at: Long, boot: Int) {
        context.dataStore.edit {
            it[FAILURES] = if (success) 0 else (it[FAILURES] ?: 0) + 1
            it[LAST_FAILURE] = if (success) 0L else at
            it[FAILURE_BOOT] = boot
        }
    }

    /** Preferences worth carrying to another phone. Locks, permissions and dates of this phone stay out. */
    suspend fun portable(): String {
        val out = JSONObject()
        for ((k, v) in context.dataStore.data.first().asMap()) if (k.name !in LOCAL_ONLY) when (v) {
            is Set<*> -> out.put(k.name, JSONArray(v.toList()))
            else -> out.put(k.name, v)
        }
        return out.toString()
    }

    /** Takes over what [portable] wrote. Unknown or damaged values are skipped. */
    suspend fun restorePortable(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        context.dataStore.edit { p ->
            for (name in o.keys()) if (name !in LOCAL_ONLY) when (val v = o.get(name)) {
                is Boolean -> p[booleanPreferencesKey(name)] = v
                is String -> p[stringPreferencesKey(name)] = v
                is JSONArray -> p[stringSetPreferencesKey(name)] = List(v.length()) { v.getString(it) }.toSet()
                is Number -> if (name in LONGS) p[longPreferencesKey(name)] = v.toLong() else p[intPreferencesKey(name)] = v.toInt()
            }
        }
    }

    suspend fun clear() { context.dataStore.edit { it.clear() } }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        val order = p[CARDS]?.split(',')?.mapNotNull { n -> HomeCard.entries.firstOrNull { it.name == n } }.orEmpty()
        return AppSettings(
            onboarded = p[ONBOARDED] ?: d.onboarded,
            baseCurrency = p[BASE] ?: d.baseCurrency,
            cycle = p[CYCLE]?.let(BudgetCycle::decode) ?: d.cycle,
            language = p[LANGUAGE] ?: d.language,
            theme = p[THEME].toEnum(d.theme),
            dynamicColor = p[DYNAMIC] ?: d.dynamicColor,
            accent = p[ACCENT] ?: d.accent,
            compact = p[COMPACT] ?: d.compact,
            hideBalances = p[HIDE] ?: d.hideBalances,
            easternDigits = p[EASTERN] ?: d.easternDigits,
            hideDecimals = p[NO_DECIMALS] ?: d.hideDecimals,
            thousandSeparator = p[THOUSANDS] ?: d.thousandSeparator,
            decimalSeparator = p[DECIMAL] ?: d.decimalSeparator,
            symbolAfter = p[SYMBOL_AFTER] ?: d.symbolAfter,
            dateOrder = p[DATE_ORDER].toEnum(d.dateOrder),
            firstWeekday = p[WEEKDAY].toEnum(d.firstWeekday),
            // Cards added in an update appear at the end of a customised order.
            homeCards = order + HomeCard.entries.filter { it !in order },
            hiddenCards = p[HIDDEN_CARDS]?.split(',')?.mapNotNull { n -> HomeCard.entries.firstOrNull { it.name == n } }?.toSet() ?: d.hiddenCards,
            savedFilters = p[FILTERS].orEmpty().split('\n').filter { '\t' in it }.map { SavedFilter(it.substringBefore('\t'), it.substringAfter('\t')) },
            pinHash = p[PIN] ?: d.pinHash,
            quietStart = p[QUIET_START] ?: d.quietStart,
            quietEnd = p[QUIET_END] ?: d.quietEnd,
            alertApps = p[ALERT_APPS] ?: d.alertApps,
            pendingBase = p[PENDING_BASE] ?: d.pendingBase,
            lastReportPeriod = p[LAST_REPORT] ?: d.lastReportPeriod,
            lastReminderAt = p[LAST_REMINDER] ?: d.lastReminderAt,
            notifiedPlanned = p[NOTIFIED] ?: d.notifiedPlanned,
            voiceNoticeSeen = p[VOICE_OK] ?: d.voiceNoticeSeen,
            lastFxAt = p[LAST_FX] ?: d.lastFxAt,
            updateCheck = p[UPDATE_CHECK] ?: d.updateCheck,
            latestVersion = p[LATEST] ?: d.latestVersion,
            lastUpdateCheckAt = p[LAST_UPDATE_CHECK] ?: d.lastUpdateCheckAt,
            nudges = p[NUDGES] ?: d.nudges,
            notifiedNudges = p[NOTIFIED_NUDGES] ?: d.notifiedNudges,
            cashCheck = p[CASH_CHECK] ?: d.cashCheck,
            lastCashCheckAt = p[LAST_CASH] ?: d.lastCashCheckAt,
            lastCashNoticeAt = p[LAST_CASH_NOTICE] ?: d.lastCashNoticeAt,
            generatorAmps = p[GEN_AMPS] ?: d.generatorAmps,
            generatorPrice = p[GEN_PRICE] ?: d.generatorPrice,
            generatorItem = p[GEN_ITEM] ?: d.generatorItem,
            streetOn = p[STREET_ON] ?: d.streetOn,
            streetChannel = p[STREET_CHANNEL] ?: d.streetChannel,
            streetCity = p[STREET_CITY] ?: d.streetCity,
            streetCurrency = p[STREET_CURRENCY] ?: d.streetCurrency,
            streetUsed = p[STREET_USED] ?: d.streetUsed,
            street = p[STREET] ?: d.street,
            streetAt = p[STREET_AT] ?: d.streetAt,
            streetBefore = p[STREET_BEFORE] ?: d.streetBefore,
            streetClosed = p[STREET_CLOSED] ?: d.streetClosed,
            streetOthers = p[STREET_OTHERS] ?: d.streetOthers,
            lastStreetAt = p[LAST_STREET] ?: d.lastStreetAt,
            biometric = p[BIOMETRIC] ?: d.biometric,
            lockTimeoutSeconds = p[TIMEOUT] ?: d.lockTimeoutSeconds,
            secureScreen = p[SECURE] ?: d.secureScreen,
            alertsEnabled = p[ALERTS] ?: d.alertsEnabled,
            quietHours = p[QUIET] ?: d.quietHours,
            digest = p[DIGEST].toEnum(d.digest),
            digestHour = p[DIGEST_HOUR] ?: d.digestHour,
            fxAuto = p[FX_AUTO] ?: d.fxAuto,
            driveBackup = p[DRIVE] ?: d.driveBackup,
            monthlyReport = p[REPORT] ?: d.monthlyReport,
            reportFolder = p[REPORT_FOLDER] ?: d.reportFolder,
            backupReminder = p[REMINDER] ?: d.backupReminder,
            lastBackupAt = p[LAST_BACKUP] ?: d.lastBackupAt,
            lastDriveBackupAt = p[LAST_DRIVE] ?: d.lastDriveBackupAt,
            coolingThreshold = p[COOLING] ?: d.coolingThreshold,
            coolingHours = p[COOLING_HOURS] ?: d.coolingHours,
            runwayMonths = p[RUNWAY] ?: d.runwayMonths,
            savingsBps = p[SAVINGS] ?: d.savingsBps,
            streaks = p[STREAKS] ?: d.streaks,
            seenVersion = p[SEEN] ?: d.seenVersion,
            llmEnabled = p[LLM] ?: d.llmEnabled,
            llmUrl = p[LLM_URL] ?: d.llmUrl,
            crashReports = p[CRASH] ?: d.crashReports,
            smsUpTo = p[SMS] ?: d.smsUpTo,
            lastDigestAt = p[LAST_DIGEST] ?: d.lastDigestAt,
        )
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T = enumValues<T>().firstOrNull { it.name == this } ?: default

    private companion object {
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val BASE = stringPreferencesKey("base")
        val CYCLE = stringPreferencesKey("cycle")
        val LANGUAGE = stringPreferencesKey("language")
        val THEME = stringPreferencesKey("theme")
        val DYNAMIC = booleanPreferencesKey("dynamic")
        val ACCENT = intPreferencesKey("accent")
        val COMPACT = booleanPreferencesKey("compact")
        val HIDE = booleanPreferencesKey("hide")
        val EASTERN = booleanPreferencesKey("eastern")
        val NO_DECIMALS = booleanPreferencesKey("no_decimals")
        val THOUSANDS = stringPreferencesKey("thousands")
        val DECIMAL = stringPreferencesKey("decimal")
        val SYMBOL_AFTER = booleanPreferencesKey("symbol_after")
        val DATE_ORDER = stringPreferencesKey("date_order")
        val WEEKDAY = stringPreferencesKey("weekday")
        val CARDS = stringPreferencesKey("cards")
        val HIDDEN_CARDS = stringPreferencesKey("hidden_cards")
        val PIN = stringPreferencesKey("pin")
        val QUIET_START = intPreferencesKey("quiet_start")
        val QUIET_END = intPreferencesKey("quiet_end")
        val ALERT_APPS = stringSetPreferencesKey("alert_apps")
        val PENDING_BASE = stringPreferencesKey("pending_base")
        val LAST_REPORT = longPreferencesKey("last_report")
        val LAST_REMINDER = longPreferencesKey("last_reminder")
        val NOTIFIED = stringSetPreferencesKey("notified_planned")
        val VOICE_OK = booleanPreferencesKey("voice_notice")
        val LAST_FX = longPreferencesKey("last_fx")
        val UPDATE_CHECK = booleanPreferencesKey("update_check")
        val STREET_ON = booleanPreferencesKey("street_on")
        val STREET_CHANNEL = stringPreferencesKey("street_channel")
        val STREET_CITY = stringPreferencesKey("street_city")
        val STREET_CURRENCY = stringPreferencesKey("street_currency")
        val STREET_USED = booleanPreferencesKey("street_used")
        val STREET = longPreferencesKey("street")
        val STREET_AT = longPreferencesKey("street_at")
        val STREET_BEFORE = longPreferencesKey("street_before")
        val STREET_CLOSED = booleanPreferencesKey("street_closed")
        val STREET_OTHERS = stringPreferencesKey("street_others")
        val LAST_STREET = longPreferencesKey("last_street")
        val LATEST = stringPreferencesKey("latest_version")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
        val NUDGES = booleanPreferencesKey("nudges")
        val NOTIFIED_NUDGES = stringSetPreferencesKey("notified_nudges")
        val CASH_CHECK = booleanPreferencesKey("cash_check")
        val LAST_CASH = longPreferencesKey("last_cash")
        val LAST_CASH_NOTICE = longPreferencesKey("last_cash_notice")
        val GEN_AMPS = longPreferencesKey("generator_amps")
        val GEN_PRICE = longPreferencesKey("generator_price")
        val GEN_ITEM = longPreferencesKey("generator_item")
        val FILTERS = stringPreferencesKey("saved_filters")
        val BIOMETRIC = booleanPreferencesKey("biometric")
        val TIMEOUT = intPreferencesKey("timeout")
        val SECURE = booleanPreferencesKey("secure")
        val ALERTS = booleanPreferencesKey("alerts")
        val QUIET = booleanPreferencesKey("quiet")
        val DIGEST = stringPreferencesKey("digest")
        val DIGEST_HOUR = intPreferencesKey("digest_hour")
        val FX_AUTO = booleanPreferencesKey("fx_auto")
        val DRIVE = booleanPreferencesKey("drive")
        val REPORT = booleanPreferencesKey("report")
        val REPORT_FOLDER = stringPreferencesKey("report_folder")
        val REMINDER = booleanPreferencesKey("reminder")
        val LAST_BACKUP = longPreferencesKey("last_backup")
        val LAST_DRIVE = longPreferencesKey("last_drive")
        val COOLING = longPreferencesKey("cooling")
        val COOLING_HOURS = intPreferencesKey("cooling_hours")
        val RUNWAY = intPreferencesKey("runway")
        val SAVINGS = longPreferencesKey("savings")
        val STREAKS = booleanPreferencesKey("streaks")
        val SEEN = intPreferencesKey("seen")
        val LLM = booleanPreferencesKey("llm")
        val LLM_URL = stringPreferencesKey("llm_url")
        val CRASH = booleanPreferencesKey("crash")
        val SMS = longPreferencesKey("sms")
        val LAST_DIGEST = longPreferencesKey("last_digest")
        val FAILURES = intPreferencesKey("failures")
        val FAILURE_BOOT = intPreferencesKey("failure_boot")
        val LONGS = setOf("last_report", "last_reminder", "last_fx", "last_backup", "last_drive", "cooling", "savings", "sms", "last_digest", "last_failure", "last_update_check", "last_cash", "last_cash_notice", "generator_amps", "generator_price", "generator_item")
        val LOCAL_ONLY = setOf(
            "onboarded", "pin", "biometric", "alerts", "alert_apps", "drive", "report", "report_folder",
            "last_backup", "last_drive", "seen", "llm", "llm_url", "crash", "sms", "last_digest",
            "failures", "failure_boot", "last_failure", "pending_base", "last_report", "last_reminder", "notified_planned", "voice_notice",
            "last_fx", "latest_version", "last_update_check", "notified_nudges", "last_cash_notice",
        )
        val LAST_FAILURE = longPreferencesKey("last_failure")
    }
}
