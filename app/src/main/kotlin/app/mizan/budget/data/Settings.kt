package app.mizan.budget.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.Weekday
import app.mizan.core.parsing.DateOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK, OLED }
enum class Digest { OFF, DAILY, WEEKLY }

enum class HomeCard { SAFE, ALERTS, TEMPLATES, ACCOUNTS, PACE, BUDGETS, UPCOMING, CATEGORIES, GOALS, NARRATIVE, STREAK, RECENT }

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
    val digest: Digest = Digest.OFF,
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
) {
    val locked: Boolean get() = pinHash.isNotEmpty()

    companion object { const val DEFAULT_ACCENT: Int = 0xFF0F766E.toInt() }
}

private val Context.dataStore by preferencesDataStore("settings")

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
    val lockout: Flow<Pair<Int, Long>> = context.dataStore.data.map { (it[FAILURES] ?: 0) to (it[LAST_FAILURE] ?: 0L) }.distinctUntilChanged()

    suspend fun recordAttempt(success: Boolean, at: Long) {
        context.dataStore.edit {
            it[FAILURES] = if (success) 0 else (it[FAILURES] ?: 0) + 1
            it[LAST_FAILURE] = if (success) 0L else at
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
        val LAST_FAILURE = longPreferencesKey("last_failure")
    }
}
