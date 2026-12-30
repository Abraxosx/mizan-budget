package app.mizan.budget.ui

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mizan.budget.backup.BackupException
import app.mizan.budget.backup.BackupManager
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.DemoHousehold
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.security.PinHasher
import app.mizan.core.data.LedgerException
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.ErrorKind
import app.mizan.core.domain.SetupChange
import app.mizan.core.domain.SetupEffect
import app.mizan.core.domain.Starter
import app.mizan.core.domain.StarterCategory
import app.mizan.core.domain.StarterTemplate
import app.mizan.core.domain.TelemetryEvent
import app.mizan.core.math.MoneyPlan
import app.mizan.core.math.Bucket
import app.mizan.core.math.BudgetCycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [key] is an English sentence with placeholders; [undo] adds an Undo button. */
class UiMessage(val key: String, val args: List<String> = emptyList(), val undo: (suspend () -> Unit)? = null, val edit: (() -> Unit)? = null)

object Messages {
    private val flow = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val all: SharedFlow<UiMessage> = flow.asSharedFlow()
    /** [edit] adds a second button that opens what was just written. */
    fun show(key: String, vararg args: String, undo: (suspend () -> Unit)? = null, edit: (() -> Unit)? = null) { flow.tryEmit(UiMessage(key, args.toList(), undo, edit)) }
}

/** Runs work off the main thread and turns every failure into a plain sentence. */
abstract class MizanViewModel : ViewModel() {
    protected fun work(after: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            if (attempt(block)) after()
        }
    }

    protected suspend fun attempt(block: suspend () -> Unit): Boolean = try {
        withContext(Dispatchers.Default) { block() }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: LedgerException) {
        Messages.show(e.key); false
    } catch (e: BackupException) {
        Messages.show(e.key); false
    } catch (e: ArithmeticException) {
        Messages.show("That amount is too large. Enter a smaller one."); false
    } catch (e: android.database.sqlite.SQLiteFullException) {
        Messages.show("There is not enough free storage. Free up some space, then try again."); false
    } catch (e: java.io.IOException) {
        // A full phone also shows up while writing a photo, a copy or a file.
        val full = generateSequence<Throwable>(e) { it.cause }.any { (it as? android.system.ErrnoException)?.errno == android.system.OsConstants.ENOSPC }
        if (!full) Diagnostics.error(ErrorKind.OTHER, e)
        Messages.show(if (full) "There is not enough free storage. Free up some space, then try again." else "Something went wrong. Check whether your last change was saved, then try again."); false
    } catch (e: Exception) {
        Diagnostics.error(if (e is android.database.SQLException) ErrorKind.DATABASE else ErrorKind.OTHER, e)
        Messages.show("Something went wrong. Check whether your last change was saved, then try again."); false
    }

    protected fun <T> Flow<T>.keep(initial: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)
}

/** One lock for the whole process, shared by the main window and floating Quick-Add. */
class AppLock(context: Context, private val settings: SettingsStore, private val pins: PinHasher, scope: CoroutineScope) {
    private val resolver = context.contentResolver
    private val open = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = open.asStateFlow()
    private var leftAt: Long? = null
    private var errandAt: Long? = null

    /** Kept at hand, because the decision to lock has to fall before the first frame is drawn. */
    @Volatile private var timeout = 0L

    init { scope.launch { settings.settings.collect { timeout = it.lockTimeoutSeconds * 1_000L } } }

    /** The app itself opened a file picker, the camera or a sign-in page, so coming back is not a new visit. */
    fun expectReturn() { errandAt = SystemClock.elapsedRealtime() }

    fun onBackground() { leftAt = SystemClock.elapsedRealtime() }

    fun onForeground() {
        val left = leftAt ?: return
        val now = SystemClock.elapsedRealtime()
        val errand = errandAt?.let { now - it < ERRAND } == true
        leftAt = null
        errandAt = null
        if (!errand && now - left >= timeout) open.value = false
    }

    fun unlock() { open.value = true }

    /** Milliseconds until another attempt is allowed. */
    suspend fun waitMillis(): Long = settings.lockout.first().let { PinHasher.remaining(it.failures, it.at, it.boot, SystemClock.elapsedRealtime(), boots()) }

    /** Checks a PIN without opening the lock, for changing or removing it. */
    suspend fun check(pin: String): Boolean = withContext(Dispatchers.Default) {
        if (waitMillis() > 0) return@withContext false
        pins.verify(pin, settings.now().pinHash).also { settings.recordAttempt(it, SystemClock.elapsedRealtime(), boots()) }
    }

    suspend fun tryPin(pin: String): Boolean = check(pin).also { if (it) open.value = true }

    private fun boots(): Int = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, 0)

    private companion object { const val ERRAND = 5 * 60_000L }
}

@Immutable
data class AppUi(val settings: AppSettings, val formatter: Formatter, val finance: FinanceState?)

class AppViewModel(
    context: Context,
    private val settings: SettingsStore,
    store: FinanceStore,
    private val ledger: RoomLedgerRepository,
    private val planning: RoomPlanningRepository,
    private val backup: BackupManager,
    private val household: DemoHousehold,
) : MizanViewModel() {
    private var loaded: Strings? = null

    val ui: StateFlow<AppUi?> = combine(settings.settings, store.state) { s, finance ->
        val language = Strings.resolve(s.language)
        val strings = loaded?.takeIf { it.language == language } ?: Strings.load(context, s.language).also { loaded = it }
        AppUi(s, Formatter(strings, s), finance)
    }.flowOn(Dispatchers.Default).keep(null)

    init {
        work {
            val now = settings.now()
            // Cut short on the way out, or simply opened again: the pretended household starts fresh.
            if (now.demo) { if (now.onboarded) Strings.load(context, now.language).let { l -> household.again { l.get(it) } } else household.leave(); return@work }
            // A restored or brand-new ledger has nothing "new" to announce.
            if (settings.now().onboarded) planning.postDueItems(Clock.today(), Clock.now())
        }
    }

    fun update(change: (AppSettings) -> AppSettings) = work { settings.update(change) }

    fun finishOnboarding(template: StarterTemplate, currency: String, cycle: BudgetCycle, language: String, strings: Strings, skipped: Set<String> = emptySet(), added: List<String> = emptyList(), accounts: List<Account> = emptyList(), money: MoneyPlan? = null, failed: () -> Unit = {}) = viewModelScope.launch {
        if (!attempt { applyTemplate(template, currency, cycle, language, strings, skipped, added, accounts, money) }) failed()
    }

    /** Straight to Home from the account page of the first start, with every ready category and one cash account. All of it can be changed later. */
    fun enterNow(strings: Strings) = work { val s = settings.now(); if (!s.onboarded) applyTemplate(StarterTemplate.ZERO_BASED, s.baseCurrency, BudgetCycle.Monthly(1), s.language, strings, emptySet(), emptyList(), emptyList(), null) }

    /** Runs again safely after it was cut short: what is already there is not added twice. */
    private suspend fun applyTemplate(template: StarterTemplate, currency: String, cycle: BudgetCycle, language: String, strings: Strings, skipped: Set<String>, added: List<String>, accounts: List<Account>, money: MoneyPlan?) {
        val saving = money?.savings?.takeIf { it > 0 }
        val setup = Starter.setup(template)
        settings.update { it.copy(template = template.name, moneyPlan = money?.write().orEmpty(), baseCurrency = currency, language = language, savingsBps = saving ?: if (setup.savingsGoalBps > 0) setup.savingsGoalBps else it.savingsBps, cycle = cycle, seenVersion = app.mizan.budget.BuildConfig.VERSION_CODE) }
        if (ledger.accounts().first().isEmpty()) {
            // One lock for the whole list, so that a start cut short does not leave half of the accounts.
            ledger.saveAccounts(accounts.ifEmpty { listOf(Account(name = strings.get("Cash"), type = AccountType.CASH, currency = currency, color = 0xFF2E7D6B.toInt())) })
            if (setup.extraUsdAccount && currency != "USD" && accounts.none { it.currency == "USD" }) ledger.saveAccount(Account(name = strings.get("Dollar account"), type = AccountType.BANK, currency = "USD", color = 0xFF3F7CAC.toInt()))
        }
        val own = added.map { StarterCategory(it, CategoryKind.EXPENSE, Bucket.WANTS, "category", OWN_COLOR) }
        ledger.addCategories(setup.categories.filter { it.name !in skipped }.map { c -> c.copy(children = c.children.filter { c.name + "/" + it.name !in skipped }) } + own)
        // The part of the income to put aside. It becomes an amount with the first salary.
        if (saving != null) planning.setLimits(emptyMap(), cycle.periodContaining(Clock.today()).start, savings = 0, savingsShare = saving)
        settings.update { it.copy(onboarded = true, readyAsked = true) }
    }

    /** Looks around in a pretended household. The real setup is one tap away, and nothing of the pretence stays. */
    fun startDemo(strings: Strings, currency: String, done: () -> Unit = {}) = work(done) { if (!household.start({ strings.get(it) }, currency)) throw LedgerException("The demo only opens before your own entries are there.") }
    fun leaveDemo() = work { household.leave() }

    fun setupEffect(s: FinanceState, template: StarterTemplate, hide: Boolean): SetupEffect = SetupChange.plan(template, s.categories, inUse(s), hide, s.activeAccounts.any { it.currency == "USD" })

    /** Whatever an entry, a budget, a bucket or a bill points to stays in sight. */
    private fun inUse(s: FinanceState): Set<Long> = buildSet {
        s.transactions.forEach { t -> t.categoryId?.let(::add); t.splits.forEach { x -> x.categoryId?.let(::add) } }
        s.context.budgets.forEach { addAll(it.budget.categoryIds) }
        s.context.recurring.forEach { it.categoryId?.let(::add) }
        addAll(s.buckets.keys)
    }

    /** The choice of the first start, made again. Undo takes back every part of it. */
    fun changeSetup(s: FinanceState, template: StarterTemplate, hide: Boolean, strings: Strings, done: () -> Unit) = work(done) {
        val setup = Starter.setup(template)
        val effect = setupEffect(s, template, hide)
        val before = settings.now()
        effect.back.forEach { ledger.setCategoryArchived(it, false) }
        val added = ledger.addCategories(setup.categories)
        effect.hidden.forEach { ledger.setCategoryArchived(it, true) }
        val dollars = if (effect.dollars) ledger.saveAccount(Account(name = strings.get("Dollar account"), type = AccountType.BANK, currency = "USD", color = 0xFF3F7CAC.toInt())) else null
        settings.update { it.copy(template = template.name, savingsBps = if (setup.savingsGoalBps > 0) setup.savingsGoalBps else it.savingsBps) }
        Messages.show("Starting setup changed", undo = {
            added.reversed().forEach { ledger.moveToTrash(TrashKind.CATEGORY, it) }
            effect.hidden.forEach { ledger.setCategoryArchived(it, false) }
            effect.back.forEach { ledger.setCategoryArchived(it, true) }
            dollars?.let { ledger.moveToTrash(TrashKind.ACCOUNT, it) }
            settings.update { it.copy(template = before.template, savingsBps = before.savingsBps) }
        })
    }

    private companion object { const val OWN_COLOR = 0xFF5F6F79.toInt() }

    fun undoable(message: UiMessage) = work { message.undo?.invoke(); Diagnostics.event(TelemetryEvent.UNDONE) }

    fun snapshot(reason: String) = work { backup.snapshot(reason) }
}
