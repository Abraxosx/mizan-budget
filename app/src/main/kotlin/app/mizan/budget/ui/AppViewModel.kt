package app.mizan.budget.ui

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mizan.budget.backup.BackupException
import app.mizan.budget.backup.BackupManager
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.security.PinHasher
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Category
import app.mizan.core.domain.Starter
import app.mizan.core.domain.StarterTemplate
import app.mizan.core.math.BudgetCycle
import kotlinx.coroutines.CancellationException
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
class UiMessage(val key: String, val args: List<String> = emptyList(), val undo: (suspend () -> Unit)? = null)

object Messages {
    private val flow = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val all: SharedFlow<UiMessage> = flow.asSharedFlow()
    fun show(key: String, vararg args: String, undo: (suspend () -> Unit)? = null) { flow.tryEmit(UiMessage(key, args.toList(), undo)) }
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
        Messages.show("That amount is too large."); false
    } catch (e: android.database.sqlite.SQLiteFullException) {
        Messages.show("There is not enough free storage."); false
    } catch (e: Exception) {
        Messages.show("Something went wrong. Nothing was changed."); false
    }

    protected fun <T> Flow<T>.keep(initial: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)
}

/** One lock for the whole process, shared by the main window and floating Quick-Add. */
class AppLock(private val settings: SettingsStore, private val pins: PinHasher) {
    private val open = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = open.asStateFlow()
    private var leftAt: Long? = null

    fun onBackground() { leftAt = SystemClock.elapsedRealtime() }

    suspend fun onForeground() {
        val left = leftAt ?: return
        leftAt = null
        if (SystemClock.elapsedRealtime() - left >= settings.now().lockTimeoutSeconds * 1_000L) open.value = false
    }

    fun unlock() { open.value = true }

    /** Milliseconds until another attempt is allowed. */
    suspend fun waitMillis(): Long = settings.lockout.first().let { (failures, last) -> (last + PinHasher.lockoutMillis(failures) - System.currentTimeMillis()).coerceIn(0, 3_600_000L) }

    suspend fun tryPin(pin: String): Boolean = withContext(Dispatchers.Default) {
        if (waitMillis() > 0) return@withContext false
        val ok = pins.verify(pin, settings.now().pinHash)
        settings.recordAttempt(ok, System.currentTimeMillis())
        if (ok) open.value = true
        ok
    }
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
) : MizanViewModel() {
    private var loaded: Strings? = null

    val ui: StateFlow<AppUi?> = combine(settings.settings, store.state) { s, finance ->
        val language = Strings.resolve(s.language)
        val strings = loaded?.takeIf { it.language == language } ?: Strings.load(context, s.language).also { loaded = it }
        AppUi(s, Formatter(strings, s), finance)
    }.flowOn(Dispatchers.Default).keep(null)

    init {
        work {
            if (settings.now().onboarded) planning.postDueItems(Clock.today(), Clock.now())
        }
    }

    fun update(change: (AppSettings) -> AppSettings) = work { settings.update(change) }

    fun finishOnboarding(template: StarterTemplate, currency: String, cycle: BudgetCycle, language: String, strings: Strings) = work {
        val setup = Starter.setup(template)
        val names = ledger.categories().first().map { it.name }.toSet()
        settings.update { it.copy(baseCurrency = currency, language = language, savingsBps = if (setup.savingsGoalBps > 0) setup.savingsGoalBps else it.savingsBps, cycle = cycle, seenVersion = app.mizan.budget.BuildConfig.VERSION_CODE) }
        if (ledger.accounts().first().isEmpty()) {
            ledger.saveAccount(Account(name = strings.get("Cash"), type = AccountType.CASH, currency = currency, color = 0xFF2E7D6B.toInt()))
            if (setup.extraUsdAccount && currency != "USD") ledger.saveAccount(Account(name = strings.get("Dollar account"), type = AccountType.BANK, currency = "USD", color = 0xFF3F7CAC.toInt()))
        }
        setup.categories.forEachIndexed { i, c ->
            val name = strings.get(c.name)
            if (name in names) return@forEachIndexed
            val id = ledger.saveCategory(Category(name = name, kind = c.kind, bucket = c.bucket, icon = c.icon, color = c.color, sortOrder = i))
            c.children.forEachIndexed { j, child -> ledger.saveCategory(Category(parentId = id, name = strings.get(child), kind = c.kind, bucket = c.bucket, icon = c.icon, color = c.color, sortOrder = j)) }
        }
        settings.update { it.copy(onboarded = true) }
    }

    fun undoable(message: UiMessage) = work { message.undo?.invoke() }

    fun snapshot(reason: String) = work { backup.snapshot(reason) }
}
