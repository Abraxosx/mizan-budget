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
import app.mizan.core.theme.Appearance
import app.mizan.core.theme.Themes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK, OLED, TIMED }
enum class Digest { OFF, DAILY, WEEKLY }

enum class HomeCard {
    ACCOUNTS, SAFE, ACTIONS, LOOKS, PILLS, RECENT, START, DUE, CHECKIN, CONSCIENCE, ALERTS, CASH, SPEED, BUDGETS, PLAN, CHART, UPCOMING, TEMPLATES, RATE, DISCOVER, SAVINGS, GOALS, WORTH, SHOPPING, FAMILY, RULE, FLOW, PACE, HEATMAP, STREAK, CATEGORIES, DEBTS, TIP, NARRATIVE, SHORTCUTS, SUBSCRIPTIONS, INSTALLMENTS, OUTINGS, GROUPS, LOYALTY;

    companion object {
        /** What a new person sees. A few calm cards; notices show up only when there is something to say. */
        /** The only ones while it has to be simple. */
        val SIMPLE = setOf(SAFE, ACTIONS, PILLS, LOOKS, START, DUE, CHECKIN, ALERTS, SPEED, ACCOUNTS, BUDGETS, RECENT)
        val SHOWN = setOf(SAFE, PILLS, LOOKS, START, DUE, CHECKIN, CONSCIENCE, ALERTS, CASH, SPEED, ACCOUNTS, BUDGETS, RECENT)
        /** Everything else waits in the catalog. */
        val HIDDEN: Set<HomeCard> = entries.toSet() - SHOWN
        val COMPACT = emptySet<HomeCard>()

        /** The default of versions 1.7 to 2.3: the accounts far down, the entries at the end. */
        private val fourth = listOf(SAFE, ACTIONS, PILLS, START, DUE, CHECKIN, CONSCIENCE, ALERTS, CASH, SPEED, ACCOUNTS, BUDGETS, RECENT)
        /** Whoever never moved, added or took away a card of the default. */
        fun isDefault23(order: List<HomeCard>, hidden: Set<HomeCard>): Boolean = order.filter { it in fourth } == fourth && order.filter { it !in hidden && it != LOOKS } == fourth

        /** The default of version 2.4 still had the four quick buttons. */
        fun isDefault24(order: List<HomeCard>, hidden: Set<HomeCard>): Boolean = order == entries.toList() && hidden == HIDDEN - ACTIONS

        /** The order before Home could be edited, and what was hidden then. Whoever never changed it gets the new default. */
        private val before = listOf(SAFE, SHORTCUTS, ALERTS, CASH, TEMPLATES, ACCOUNTS, RATE, BUDGETS, PACE, UPCOMING, CATEGORIES, GOALS, NARRATIVE, STREAK, RECENT)
        /** The default of version 1.4 and 1.5. */
        private val second = listOf(SAFE, ACTIONS, PILLS, ALERTS, CASH, RATE, TEMPLATES, BUDGETS, UPCOMING, ACCOUNTS, SAVINGS, GOALS, SHOPPING, FAMILY, RULE, FLOW, PACE, HEATMAP, STREAK, CATEGORIES, DEBTS, SPEED, TIP, NARRATIVE, SHORTCUTS, RECENT)
        /** The default of version 1.6. The accounts were a small card near the end. */
        private val third = listOf(SAFE, ACTIONS, SPEED, PILLS, ALERTS, CASH, RATE, TEMPLATES, BUDGETS, UPCOMING, ACCOUNTS, SAVINGS, GOALS, SHOPPING, FAMILY, RULE, FLOW, PACE, HEATMAP, STREAK, CATEGORIES, DEBTS, TIP, NARRATIVE, SHORTCUTS, RECENT)
        private val shown16 = setOf(SAFE, ACTIONS, SPEED, PILLS, ALERTS, CASH, RATE, TEMPLATES, BUDGETS, UPCOMING, ACCOUNTS, RECENT)
        /** Whoever never arranged Home gets the calmer one of version 1.7. An own arrangement stays as it is. */
        fun isDefault16(order: List<HomeCard>, hidden: Set<HomeCard>): Boolean = order == entries.toList() || order.filter { it in third } == third && hidden.filter { it in third }.toSet() == third.toSet() - shown16

        /** The shortcuts used to be chips among the pinned favorites. Whoever changed Home keeps their order and finds them in that place. */
        fun withShortcuts(order: List<HomeCard>, hidden: Set<HomeCard>): Pair<List<HomeCard>, Set<HomeCard>> = when {
            order.filter { it in second } == second && hidden == second.toSet() - (shown16 - SPEED) -> entries.toList() to HIDDEN
            SPEED !in hidden || TEMPLATES in hidden -> order to hidden
            else -> (order - SPEED).let { l -> l.toMutableList().apply { add(l.indexOf(TEMPLATES).coerceAtLeast(0), SPEED) } } to hidden - SPEED
        }
        fun untouched(order: List<HomeCard>, hidden: Set<HomeCard>): Boolean = order.filter { it in before } == before && hidden.filter { it in before }.toSet().let { it.isEmpty() || it == setOf(PACE, CATEGORIES, GOALS, NARRATIVE, STREAK) }

        /** A saved order knows nothing of cards that came later. Each of those goes behind the card it follows by default. */
        fun complete(saved: List<HomeCard>): List<HomeCard> = entries.fold(saved.distinct()) { l, card ->
            if (card in l) l else l.toMutableList().apply { add(entries.take(card.ordinal).lastOrNull { it in l }?.let { l.indexOf(it) + 1 } ?: 0, card) }
        }
    }
}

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
    /** Pure black from the first start. Whoever has the app already has a theme written down and keeps it. */
    val theme: ThemeMode = ThemeMode.OLED,
    /** Which themes are used, and everything about the look that is not a colour. */
    val look: Appearance = Appearance(),
    /** The codes of the own themes in use, by their id. */
    val ownThemes: Map<String, String> = emptyMap(),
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
    /** Shown small. */
    val compactCards: Set<HomeCard> = HomeCard.COMPACT,
    val hiddenCards: Set<HomeCard> = HomeCard.HIDDEN,
    /** Folded away under "More on Home", and whether that is open. */
    val moreCards: Set<HomeCard> = emptySet(),
    val moreOpen: Boolean = false,
    val savedFilters: List<SavedFilter> = emptyList(),
    /** Charts the person had drawn and kept, each as the sentence that draws it. */
    val savedCharts: List<String> = emptyList(),
    val pinHash: String = "",
    val biometric: Boolean = false,
    val lockTimeoutSeconds: Int = 30,
    val secureScreen: Boolean = false,
    /** Takes receipt photos with the app's own camera screen instead of the scanner of Google Play services. */
    val ownScanner: Boolean = false,
    /** The camera takes the picture by itself once the paper is still. */
    val scanAuto: Boolean = true,
    val alertsEnabled: Boolean = false,
    val quietHours: Boolean = true,
    val digest: Digest = Digest.WEEKLY,
    val digestHour: Int = 9,
    /** The day of the weekly summary. */
    val digestDay: Weekday = Weekday.FRIDAY,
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
    /** The question after a crash is asked once. */
    val crashAsked: Boolean = false,
    /** Takes part in the beta: once a day the developer gets the figures, without names and notes, under the login of the account. */
    val betaShare: Boolean = false,
    val lastBetaAt: Long = 0,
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
    /** The friendly word on Home when spending runs ahead, and the last one that was put away. */
    val conscience: Boolean = true,
    val conscienceDone: String = "",
    /** Cards about parts of the app not used yet that were put away. */
    val discovered: Set<String> = emptySet(),
    /** A pretend household is shown. Nothing in it is kept, and nothing leaves the phone. */
    val demo: Boolean = false,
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
    /** Live prices were switched on once, by themselves. After that the switches belong to the person. */
    val liveChosen: Boolean = false,
    /** When prices of coins, shares and gold were loaded last. */
    val lastAssetsAt: Long = 0,
    /** Home was tidied up once, unless the person had arranged it already. */
    val homeTidied: Boolean = false,
    /** 2 since Home can be edited. */
    val homeLayout: Int = 0,
    /** The starting setup in use, the name of a [app.mizan.core.domain.StarterTemplate]. */
    val template: String = "",
    /** The optional account. Ready means its password is known on this phone, a problem means logging in again. */
    val accountEmail: String = "",
    val accountReady: Boolean = false,
    val accountSeparate: Boolean = false,
    /** The key was made by the phone, there is no password that opens the copies elsewhere. */
    val accountKeyHere: Boolean = false,
    /** Logged in, but what the account holds has not been loaded yet. */
    val accountLoading: Boolean = false,
    val accountProblem: Boolean = false,
    val accountBackup: Boolean = true,
    val accountServer: String = "",
    val lastAccountBackupAt: Long = 0,
    /** The username friends can find this account by, and whether its email address finds it too. */
    val handle: String = "",
    val findByEmail: Boolean = false,
    /** Routes of the tools in the first row, with commas. Empty shows the usual ones. */
    val pinnedTools: String = "",
    /** The payday the question "Is your salary in?" was last answered for. */
    val salaryAskedOn: Long = 0,
    /** The day the salary was said to arrive instead, as days since 1970. 0 follows the calendar. */
    val nextSalaryPromptDate: Long = 0,
    /** The four places of the bottom bar, as routes. Empty is the default */
    val bottomTabs: String = "",
    /** The person decided about ready categories that are missing */
    val readyAsked: Boolean = false,
    val lastMirrorAt: Long = 0,
    /** Every copy of the account also goes to the own Google Drive. */
    val driveMirror: Boolean = false,
    /** Came back from the email for a new password, which is still to be chosen. */
    val accountReset: Boolean = false,
    /** Logged in without a key for the copies, and Settings should say so. */
    val accountLater: Boolean = false,
    /** The watch gets what is left and three shortcuts. */
    val watchOn: Boolean = false,
    /** What a period leaves in its limits goes to that goal by itself. */
    val sweepAuto: Boolean = false,
    val metalsAt: Long = 0,
    val silverGram: Long = 0,
    /** One gram of pure gold in dollars, times 10^9. */
    val goldGram: Long = 0,
    /** What was typed in: trade, lent and owed. */
    val zakatExtra: String = "",
    /** The Islamic day zakat is due, as month-day. */
    val zakatDay: String = "",
    val zakatGold: Boolean = false,
    val zakatSolar: Boolean = false,
    /** Two lists of life events to compare, see [app.mizan.core.domain.LifeEvent]. */
    val scenarios: String = "",
    /** The first day of the last period whose rest was moved or left. */
    val sweepDone: Long = 0,
    val roundUpGoal: Long = 0,
    /** Expenses are rounded up to this and the rest goes to a goal. 0 is off. */
    val roundUp: Long = 0,
    /** The question whose chart is on Home. */
    val pinnedChart: String = "",
    /** Tools opened last, the newest first, with commas. */
    val recentTools: String = "",
    /** The day of the last weekly look, counted from 1970. */
    val lastCheckin: Long = 0,
    /** Whoever has seen once how Safe to spend is worked out needs no hint any more. */
    val formulaSeen: Boolean = false,
    /** Only what is needed every day. Everything else is one switch away and nothing is deleted. */
    val simpleMode: Boolean = false,
    /** How the income is divided, see [app.mizan.core.math.MoneyPlan]. Empty without a plan. */
    val moneyPlan: String = "",
    /** Routes of the tools somebody never wants to see, with commas. */
    val hiddenTools: String = "",
    /** Which currency a page shows its amounts in: "savings=USD;debts=". A page that is not named shows every amount as it is kept. */
    val viewCurrencies: String = "",
    /** Whether a year of prices is loaded for the coins somebody has. This asks the price list for each coin by its name. */
    val coinHistory: Boolean = false,
    /** Whether questions about the world are looked up in Wikipedia at once. Off until somebody has done it once by hand. */
    val webAnswers: Boolean = false,
    /** Which money the big card on Home counts: ALL, CASH or BANK. */
    val heroScope: String = "ALL",
    /** The assistant says its answers out loud in voice chat. */
    val voiceReplies: Boolean = true,
    /** How fast it speaks, in percent. */
    val speechRate: Int = 100,
    /** The language somebody speaks with it. Empty follows the app. */
    val voiceLanguage: String = "",
    /** Asks before the same amount at the same place is written down twice within minutes. */
    val duplicateGuard: Boolean = true,
    /** The first day of the period whose payday was done or put away. */
    val lastPayday: Long = 0,
    /** The first steps on Home were put away. */
    val startHidden: Boolean = false,
    /** The three cards about salary, limits and savings were seen or skipped. */
    val tourSeen: Boolean = false,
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

class SettingsStore(private val context: Context, private val store: androidx.datastore.core.DataStore<Preferences> = context.dataStore) {
    val settings: Flow<AppSettings> = store.data.map(::read).distinctUntilChanged()
    val baseCurrency: Flow<String> = settings.map { it.baseCurrency }.distinctUntilChanged()

    suspend fun now(): AppSettings = settings.first()

    suspend fun update(change: (AppSettings) -> AppSettings) {
        store.edit { p ->
            val s = change(read(p))
            p[ONBOARDED] = s.onboarded
            p[BASE] = s.baseCurrency
            p[CYCLE] = s.cycle.encode()
            p[LANGUAGE] = s.language
            p[THEME] = s.theme.name
            p[LOOK] = s.look.write()
            p[OWN_THEMES] = s.ownThemes.entries.joinToString("\n") { it.key + "\t" + it.value }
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
            p[MORE_CARDS] = s.moreCards.joinToString(",") { it.name }
            p[MORE_OPEN] = s.moreOpen
            p[HIDDEN_CARDS] = s.hiddenCards.joinToString(",") { it.name }
            p[CHARTS] = s.savedCharts.joinToString("\n") { it.replace('\n', ' ') }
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
            p[CONSCIENCE] = s.conscience
            p[CONSCIENCE_DONE] = s.conscienceDone
            p[DISCOVERED] = s.discovered
            p[DEMO] = s.demo
            p[DIGEST_DAY] = s.digestDay.name
            p[NOTIFIED_NUDGES] = s.notifiedNudges
            p[CASH_CHECK] = s.cashCheck
            p[LAST_CASH] = s.lastCashCheckAt
            p[LAST_CASH_NOTICE] = s.lastCashNoticeAt
            p[GEN_AMPS] = s.generatorAmps
            p[GEN_PRICE] = s.generatorPrice
            p[GEN_ITEM] = s.generatorItem
            p[STREET_ON] = s.streetOn
            p[LIVE_CHOSEN] = s.liveChosen
            p[LAST_ASSETS] = s.lastAssetsAt
            p[HOME_TIDIED] = s.homeTidied
            p[HOME_LAYOUT] = s.homeLayout
            p[COMPACT_CARDS] = s.compactCards.joinToString(",") { it.name }
            p[K_HANDLE] = s.handle
            p[K_FIND] = s.findByEmail
            p[K_PINNED] = s.pinnedTools
            p[K_SALARY_ASKED] = s.salaryAskedOn
            p[K_NEXT_SALARY] = s.nextSalaryPromptDate
            p[K_BOTTOM_TABS] = s.bottomTabs
            p[K_READY_ASKED] = s.readyAsked
            p[K_LAST_MIRROR] = s.lastMirrorAt
            p[K_DRIVE_MIRROR] = s.driveMirror
            p[K_ACCOUNT_RESET] = s.accountReset
            p[K_ACCOUNT_LATER] = s.accountLater
            p[K_WATCH_ON] = s.watchOn
            p[K_SWEEP_AUTO] = s.sweepAuto
            p[K_METALS_AT] = s.metalsAt
            p[K_SILVER_GRAM] = s.silverGram
            p[K_GOLD_GRAM] = s.goldGram
            p[K_ZAKAT_EXTRA] = s.zakatExtra
            p[K_ZAKAT_DAY] = s.zakatDay
            p[K_ZAKAT_GOLD] = s.zakatGold
            p[K_ZAKAT_SOLAR] = s.zakatSolar
            p[K_SCENARIOS] = s.scenarios
            p[K_SWEEP_DONE] = s.sweepDone
            p[K_ROUND_UP_GOAL] = s.roundUpGoal
            p[K_ROUND_UP] = s.roundUp
            p[K_PINNED_CHART] = s.pinnedChart
            p[K_RECENT_TOOLS] = s.recentTools
            p[K_LAST_CHECKIN] = s.lastCheckin
            p[K_FORMULA_SEEN] = s.formulaSeen
            p[K_SIMPLE_MODE] = s.simpleMode
            p[K_MONEY_PLAN] = s.moneyPlan
            p[K_HIDDEN_TOOLS] = s.hiddenTools
            p[K_VIEW_CURRENCIES] = s.viewCurrencies
            p[K_COIN_HISTORY] = s.coinHistory
            p[K_WEB_ANSWERS] = s.webAnswers
            p[K_HERO] = s.heroScope
            p[K_VOICE] = s.voiceReplies
            p[K_RATE] = s.speechRate
            p[K_VOICE_LANG] = s.voiceLanguage
            p[K_GUARD] = s.duplicateGuard
            p[K_PAYDAY] = s.lastPayday
            p[START_HIDDEN] = s.startHidden
            p[TOUR_SEEN] = s.tourSeen
            p[K_TEMPLATE] = s.template
            p[K_ACCOUNT_EMAIL] = s.accountEmail
            p[K_ACCOUNT_READY] = s.accountReady
            p[K_ACCOUNT_SEPARATE] = s.accountSeparate
            p[K_ACCOUNT_KEY_HERE] = s.accountKeyHere
            p[K_ACCOUNT_LOADING] = s.accountLoading
            p[K_ACCOUNT_PROBLEM] = s.accountProblem
            p[K_ACCOUNT_BACKUP] = s.accountBackup
            p[K_ACCOUNT_SERVER] = s.accountServer
            p[K_LAST_ACCOUNT] = s.lastAccountBackupAt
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
            p[OWN_SCANNER] = s.ownScanner
            p[SCAN_AUTO] = s.scanAuto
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
            p[CRASH_ASKED] = s.crashAsked
            p[BETA] = s.betaShare
            p[BETA_AT] = s.lastBetaAt
            p[SMS] = s.smsUpTo
            p[LAST_DIGEST] = s.lastDigestAt
        }
    }

    /** Failed PIN attempts are kept apart, so changing a setting never resets the lockout. */
    val lockout: Flow<Lockout> = store.data.map { Lockout(it[FAILURES] ?: 0, it[LAST_FAILURE] ?: 0L, it[FAILURE_BOOT] ?: 0) }.distinctUntilChanged()

    /** [at] is time since the phone started and [boot] counts its restarts, because the clock can be changed by hand. */
    suspend fun recordAttempt(success: Boolean, at: Long, boot: Int) {
        store.edit {
            it[FAILURES] = if (success) 0 else (it[FAILURES] ?: 0) + 1
            it[LAST_FAILURE] = if (success) 0L else at
            it[FAILURE_BOOT] = boot
        }
    }

    /** Preferences worth carrying to another phone. Locks, permissions and dates of this phone stay out. */
    suspend fun portable(): String {
        val out = JSONObject()
        for ((k, v) in store.data.first().asMap()) if (k.name !in LOCAL_ONLY) when (v) {
            is Set<*> -> out.put(k.name, JSONArray(v.toList()))
            else -> out.put(k.name, v)
        }
        return out.toString()
    }

    /** Changes with every setting that travels with the copies. */
    val portableChanges: kotlinx.coroutines.flow.Flow<Int> = store.data.map { p -> p.asMap().filterKeys { it.name !in LOCAL_ONLY }.entries.sumOf { (k, v) -> k.name.hashCode() * 31 + v.hashCode() } }.distinctUntilChanged()

    /** Takes over what [portable] wrote. Unknown or damaged values are skipped. */
    suspend fun restorePortable(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        store.edit { p ->
            for (name in o.keys()) if (name !in LOCAL_ONLY) {
                val v = o.get(name)
                // A value of another kind than the app expects would stop it at every start.
                when (KINDS[name]) {
                    "boolean" -> if (v is Boolean) p[booleanPreferencesKey(name)] = v
                    "string" -> if (v is String) p[stringPreferencesKey(name)] = v
                    "set" -> if (v is JSONArray) p[stringSetPreferencesKey(name)] = List(v.length()) { v.getString(it) }.toSet()
                    "long" -> if (v is Number) p[longPreferencesKey(name)] = v.toLong()
                    "int" -> if (v is Number) p[intPreferencesKey(name)] = v.toInt()
                }
            }
        }
    }

    /** Tells the copies of several phones apart. It is random and says nothing about the phone. */
    /** A number for reports. It has nothing to do with any other number, and is a new one after a reinstall. */
    suspend fun reportId(): String {
        store.edit { p -> if (p[REPORT_ID] == null) p[REPORT_ID] = java.util.UUID.randomUUID().toString() }
        return store.data.first()[REPORT_ID]!!
    }

    suspend fun phoneId(): String {
        store.data.first()[PHONE]?.let { return it }
        store.edit { p -> if (p[PHONE] == null) p[PHONE] = java.util.UUID.randomUUID().toString().take(8) }
        return store.data.first()[PHONE]!!
    }

    suspend fun clear() { store.edit { it.clear() } }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        val order = p[CARDS]?.split(',')?.mapNotNull { n -> HomeCard.entries.firstOrNull { it.name == n } }.orEmpty()
        return AppSettings(
            onboarded = p[ONBOARDED] ?: d.onboarded,
            baseCurrency = p[BASE] ?: d.baseCurrency,
            cycle = p[CYCLE]?.let(BudgetCycle::decode) ?: d.cycle,
            language = p[LANGUAGE] ?: d.language,
            theme = p[THEME].toEnum(d.theme),
            // Whoever used the colours of the wallpaper before there were themes keeps them.
            look = p[LOOK]?.let(Appearance::read) ?: if (p[DYNAMIC] == true) Appearance(light = Themes.DYNAMIC, dark = Themes.DYNAMIC) else d.look,
            ownThemes = p[OWN_THEMES].orEmpty().split('\n').filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') },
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
            // Widgets added in an update wait in the catalog unless they belong to the default.
            homeCards = HomeCard.complete(order),
            hiddenCards = p[HIDDEN_CARDS]?.split(',')?.mapNotNull { n -> HomeCard.entries.firstOrNull { it.name == n } }?.toSet()?.let { hidden -> hidden + HomeCard.HIDDEN.filter { it !in order } } ?: d.hiddenCards,
            moreCards = p[MORE_CARDS].orEmpty().split(',').mapNotNull { n -> HomeCard.entries.firstOrNull { it.name == n } }.toSet(),
            moreOpen = p[MORE_OPEN] ?: d.moreOpen,
            savedCharts = p[CHARTS].orEmpty().split('\n').filter { it.isNotBlank() },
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
            conscience = p[CONSCIENCE] ?: d.conscience,
            conscienceDone = p[CONSCIENCE_DONE] ?: d.conscienceDone,
            discovered = p[DISCOVERED] ?: d.discovered,
            demo = p[DEMO] ?: d.demo,
            digestDay = p[DIGEST_DAY].toEnum(d.digestDay),
            cashCheck = p[CASH_CHECK] ?: d.cashCheck,
            lastCashCheckAt = p[LAST_CASH] ?: d.lastCashCheckAt,
            lastCashNoticeAt = p[LAST_CASH_NOTICE] ?: d.lastCashNoticeAt,
            generatorAmps = p[GEN_AMPS] ?: d.generatorAmps,
            generatorPrice = p[GEN_PRICE] ?: d.generatorPrice,
            generatorItem = p[GEN_ITEM] ?: d.generatorItem,
            streetOn = p[STREET_ON] ?: d.streetOn,
            liveChosen = p[LIVE_CHOSEN] ?: d.liveChosen,
            lastAssetsAt = p[LAST_ASSETS] ?: d.lastAssetsAt,
            homeTidied = p[HOME_TIDIED] ?: d.homeTidied,
            homeLayout = p[HOME_LAYOUT] ?: d.homeLayout,
            compactCards = p[COMPACT_CARDS]?.split(',')?.mapNotNull { n -> HomeCard.entries.firstOrNull { it.name == n } }?.toSet() ?: d.compactCards,
            handle = p[K_HANDLE] ?: d.handle,
            findByEmail = p[K_FIND] ?: d.findByEmail,
            pinnedTools = p[K_PINNED] ?: d.pinnedTools,
            salaryAskedOn = p[K_SALARY_ASKED] ?: d.salaryAskedOn,
            nextSalaryPromptDate = p[K_NEXT_SALARY] ?: d.nextSalaryPromptDate,
            bottomTabs = p[K_BOTTOM_TABS] ?: d.bottomTabs,
            readyAsked = p[K_READY_ASKED] ?: d.readyAsked,
            lastMirrorAt = p[K_LAST_MIRROR] ?: d.lastMirrorAt,
            driveMirror = p[K_DRIVE_MIRROR] ?: d.driveMirror,
            accountReset = p[K_ACCOUNT_RESET] ?: d.accountReset,
            accountLater = p[K_ACCOUNT_LATER] ?: d.accountLater,
            watchOn = p[K_WATCH_ON] ?: d.watchOn,
            sweepAuto = p[K_SWEEP_AUTO] ?: d.sweepAuto,
            metalsAt = p[K_METALS_AT] ?: d.metalsAt,
            silverGram = p[K_SILVER_GRAM] ?: d.silverGram,
            goldGram = p[K_GOLD_GRAM] ?: d.goldGram,
            zakatExtra = p[K_ZAKAT_EXTRA] ?: d.zakatExtra,
            zakatDay = p[K_ZAKAT_DAY] ?: d.zakatDay,
            zakatGold = p[K_ZAKAT_GOLD] ?: d.zakatGold,
            zakatSolar = p[K_ZAKAT_SOLAR] ?: d.zakatSolar,
            scenarios = p[K_SCENARIOS] ?: d.scenarios,
            sweepDone = p[K_SWEEP_DONE] ?: d.sweepDone,
            roundUpGoal = p[K_ROUND_UP_GOAL] ?: d.roundUpGoal,
            roundUp = p[K_ROUND_UP] ?: d.roundUp,
            pinnedChart = p[K_PINNED_CHART] ?: d.pinnedChart,
            recentTools = p[K_RECENT_TOOLS] ?: d.recentTools,
            lastCheckin = p[K_LAST_CHECKIN] ?: d.lastCheckin,
            formulaSeen = p[K_FORMULA_SEEN] ?: d.formulaSeen,
            simpleMode = p[K_SIMPLE_MODE] ?: d.simpleMode,
            moneyPlan = p[K_MONEY_PLAN] ?: d.moneyPlan,
            hiddenTools = p[K_HIDDEN_TOOLS] ?: d.hiddenTools,
            viewCurrencies = p[K_VIEW_CURRENCIES] ?: d.viewCurrencies,
            coinHistory = p[K_COIN_HISTORY] ?: d.coinHistory,
            webAnswers = p[K_WEB_ANSWERS] ?: d.webAnswers,
            heroScope = p[K_HERO] ?: d.heroScope,
            voiceReplies = p[K_VOICE] ?: d.voiceReplies,
            speechRate = p[K_RATE] ?: d.speechRate,
            voiceLanguage = p[K_VOICE_LANG] ?: d.voiceLanguage,
            duplicateGuard = p[K_GUARD] ?: d.duplicateGuard,
            lastPayday = p[K_PAYDAY] ?: d.lastPayday,
            startHidden = p[START_HIDDEN] ?: d.startHidden,
            tourSeen = p[TOUR_SEEN] ?: d.tourSeen,
            template = p[K_TEMPLATE] ?: d.template,
            accountEmail = p[K_ACCOUNT_EMAIL] ?: d.accountEmail,
            accountReady = p[K_ACCOUNT_READY] ?: d.accountReady,
            accountSeparate = p[K_ACCOUNT_SEPARATE] ?: d.accountSeparate,
            accountKeyHere = p[K_ACCOUNT_KEY_HERE] ?: false,
            accountLoading = p[K_ACCOUNT_LOADING] ?: false,
            accountProblem = p[K_ACCOUNT_PROBLEM] ?: d.accountProblem,
            accountBackup = p[K_ACCOUNT_BACKUP] ?: d.accountBackup,
            accountServer = p[K_ACCOUNT_SERVER] ?: d.accountServer,
            lastAccountBackupAt = p[K_LAST_ACCOUNT] ?: d.lastAccountBackupAt,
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
            ownScanner = p[OWN_SCANNER] ?: d.ownScanner,
            scanAuto = p[SCAN_AUTO] ?: d.scanAuto,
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
            crashAsked = p[CRASH_ASKED] ?: d.crashAsked,
            betaShare = p[BETA] ?: d.betaShare,
            lastBetaAt = p[BETA_AT] ?: d.lastBetaAt,
            smsUpTo = p[SMS] ?: d.smsUpTo,
            lastDigestAt = p[LAST_DIGEST] ?: d.lastDigestAt,
        )
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T = enumValues<T>().firstOrNull { it.name == this } ?: default

    private companion object {
        /** Every key with its kind. A backup file only knows "a number", so the kind has to come from here. */
        val KINDS = HashMap<String, String>()
        private fun boolean(n: String) = booleanPreferencesKey(n).also { KINDS[n] = "boolean" }
        private fun string(n: String) = stringPreferencesKey(n).also { KINDS[n] = "string" }
        private fun int(n: String) = intPreferencesKey(n).also { KINDS[n] = "int" }
        private fun long(n: String) = longPreferencesKey(n).also { KINDS[n] = "long" }
        private fun stringSet(n: String) = stringSetPreferencesKey(n).also { KINDS[n] = "set" }

        val ONBOARDED = boolean("onboarded")
        val BASE = string("base")
        val CYCLE = string("cycle")
        val LANGUAGE = string("language")
        val THEME = string("theme")
        val DYNAMIC = boolean("dynamic")
        val LOOK = string("look")
        val OWN_THEMES = string("own_themes")
        val ACCENT = int("accent")
        val COMPACT = boolean("compact")
        val HIDE = boolean("hide")
        val EASTERN = boolean("eastern")
        val NO_DECIMALS = boolean("no_decimals")
        val THOUSANDS = string("thousands")
        val DECIMAL = string("decimal")
        val SYMBOL_AFTER = boolean("symbol_after")
        val DATE_ORDER = string("date_order")
        val WEEKDAY = string("weekday")
        val CARDS = string("cards")
        val HIDDEN_CARDS = string("hidden_cards")
        val MORE_CARDS = string("more_cards")
        val MORE_OPEN = boolean("more_open")
        val PIN = string("pin")
        val QUIET_START = int("quiet_start")
        val QUIET_END = int("quiet_end")
        val ALERT_APPS = stringSet("alert_apps")
        val PENDING_BASE = string("pending_base")
        val LAST_REPORT = long("last_report")
        val LAST_REMINDER = long("last_reminder")
        val NOTIFIED = stringSet("notified_planned")
        val VOICE_OK = boolean("voice_notice")
        val LAST_FX = long("last_fx")
        val UPDATE_CHECK = boolean("update_check")
        val STREET_ON = boolean("street_on")
        val LIVE_CHOSEN = boolean("live_chosen")
        val LAST_ASSETS = long("last_assets")
        val HOME_TIDIED = boolean("home_tidied")
        val HOME_LAYOUT = int("home_layout")
        val COMPACT_CARDS = string("compact_cards")
        val K_HANDLE = string("handle")
        val K_FIND = boolean("find_email")
        val K_PINNED = string("pinned_tools")
        val K_SALARY_ASKED = long("salary_asked")
        val K_NEXT_SALARY = long("next_salary")
        val K_BOTTOM_TABS = string("bottom_tabs")
        val K_READY_ASKED = boolean("ready_asked")
        val K_LAST_MIRROR = long("last_mirror")
        val K_DRIVE_MIRROR = boolean("drive_mirror")
        val K_ACCOUNT_RESET = boolean("account_reset")
        val K_ACCOUNT_LATER = boolean("account_later")
        val K_WATCH_ON = boolean("watch_on")
        val K_SWEEP_AUTO = boolean("sweep_auto")
        val K_METALS_AT = long("metals_at")
        val K_SILVER_GRAM = long("silver_gram")
        val K_GOLD_GRAM = long("gold_gram")
        val K_ZAKAT_EXTRA = string("zakat_extra")
        val K_ZAKAT_DAY = string("zakat_day")
        val K_ZAKAT_GOLD = boolean("zakat_gold")
        val K_ZAKAT_SOLAR = boolean("zakat_solar")
        val K_SCENARIOS = string("scenarios")
        val K_SWEEP_DONE = long("sweep_done")
        val K_ROUND_UP_GOAL = long("round_up_goal")
        val K_ROUND_UP = long("round_up")
        val K_PINNED_CHART = string("pinned_chart")
        val K_RECENT_TOOLS = string("recent_tools")
        val K_LAST_CHECKIN = long("last_checkin")
        val K_FORMULA_SEEN = boolean("formula_seen")
        val K_SIMPLE_MODE = boolean("simple_mode")
        val K_MONEY_PLAN = string("money_plan")
        val K_HIDDEN_TOOLS = string("hidden_tools")
        val K_VIEW_CURRENCIES = string("view_currencies")
        private val K_WEB_ANSWERS = booleanPreferencesKey("web_answers")
        private val K_COIN_HISTORY = booleanPreferencesKey("coin_history")
        val K_HERO = string("hero_scope")
        val K_VOICE = boolean("voice_replies")
        val K_RATE = int("speech_rate")
        val K_VOICE_LANG = string("voice_language")
        val K_GUARD = boolean("duplicate_guard")
        val K_PAYDAY = long("last_payday")
        val START_HIDDEN = boolean("start_hidden")
        val TOUR_SEEN = boolean("tour_seen")
        val K_TEMPLATE = string("template")
        val K_ACCOUNT_EMAIL = string("account_email")
        val K_ACCOUNT_READY = boolean("account_ready")
        val K_ACCOUNT_SEPARATE = boolean("account_separate")
        val K_ACCOUNT_KEY_HERE = boolean("account_key_here")
        val K_ACCOUNT_LOADING = boolean("account_loading")
        val K_ACCOUNT_PROBLEM = boolean("account_problem")
        val K_ACCOUNT_BACKUP = boolean("account_backup")
        val K_ACCOUNT_SERVER = string("account_server")
        val K_LAST_ACCOUNT = long("last_account")
        val PHONE = string("phone_id")
        val STREET_CHANNEL = string("street_channel")
        val STREET_CITY = string("street_city")
        val STREET_CURRENCY = string("street_currency")
        val STREET_USED = boolean("street_used")
        val STREET = long("street")
        val STREET_AT = long("street_at")
        val STREET_BEFORE = long("street_before")
        val STREET_CLOSED = boolean("street_closed")
        val STREET_OTHERS = string("street_others")
        val LAST_STREET = long("last_street")
        val LATEST = string("latest_version")
        val LAST_UPDATE_CHECK = long("last_update_check")
        val NUDGES = boolean("nudges")
        val CONSCIENCE = boolean("conscience")
        val CONSCIENCE_DONE = string("conscience_done")
        val DISCOVERED = stringSet("discovered")
        val DEMO = boolean("demo")
        val DIGEST_DAY = string("digest_day")
        val NOTIFIED_NUDGES = stringSet("notified_nudges")
        val CASH_CHECK = boolean("cash_check")
        val LAST_CASH = long("last_cash")
        val LAST_CASH_NOTICE = long("last_cash_notice")
        val GEN_AMPS = long("generator_amps")
        val GEN_PRICE = long("generator_price")
        val GEN_ITEM = long("generator_item")
        val FILTERS = string("saved_filters")
        val CHARTS = string("saved_charts")
        val BIOMETRIC = boolean("biometric")
        val TIMEOUT = int("timeout")
        val SECURE = boolean("secure")
        val OWN_SCANNER = boolean("own_scanner")
        val SCAN_AUTO = boolean("scan_auto")
        val ALERTS = boolean("alerts")
        val QUIET = boolean("quiet")
        val DIGEST = string("digest")
        val DIGEST_HOUR = int("digest_hour")
        val FX_AUTO = boolean("fx_auto")
        val DRIVE = boolean("drive")
        val REPORT = boolean("report")
        val REPORT_FOLDER = string("report_folder")
        val REMINDER = boolean("reminder")
        val LAST_BACKUP = long("last_backup")
        val LAST_DRIVE = long("last_drive")
        val COOLING = long("cooling")
        val COOLING_HOURS = int("cooling_hours")
        val RUNWAY = int("runway")
        val SAVINGS = long("savings")
        val STREAKS = boolean("streaks")
        val SEEN = int("seen")
        val LLM = boolean("llm")
        val LLM_URL = string("llm_url")
        // Reports say more since 2.7, so a yes to the earlier ones is not a yes to these.
        val CRASH = boolean("crash_2")
        val CRASH_ASKED = boolean("crash_asked_2")
        val BETA = boolean("beta_share")
        val BETA_AT = long("beta_at")
        val REPORT_ID = string("report_id")
        val SMS = long("sms")
        val LAST_DIGEST = long("last_digest")
        val FAILURES = int("failures")
        val FAILURE_BOOT = int("failure_boot")
        val LOCAL_ONLY = setOf(
            "onboarded", "demo", "account_later", "account_reset", "drive_mirror", "last_mirror", "gold_gram", "pin", "biometric", "alerts", "alert_apps", "drive", "report", "report_folder",
            "last_backup", "last_drive", "seen", "tour_seen", "llm", "llm_url", "crash", "crash_asked", "sms", "last_digest",
            "failures", "failure_boot", "last_failure", "pending_base", "last_report", "last_reminder", "notified_planned", "voice_notice",
            "last_fx", "phone_id", "account_email", "account_ready", "account_separate", "account_key_here", "account_loading", "account_problem", "account_backup", "account_server", "last_account", "last_street", "last_assets", "latest_version", "last_update_check", "notified_nudges", "last_cash_notice",
        )
        val LAST_FAILURE = long("last_failure")
    }
}
