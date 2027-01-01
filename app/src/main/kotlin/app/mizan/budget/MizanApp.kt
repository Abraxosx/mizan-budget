package app.mizan.budget

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.mizan.budget.account.AccountRepository
import app.mizan.budget.ai.ArabicPrint
import app.mizan.budget.ai.LatinPrint
import app.mizan.budget.ai.LocalLlm
import app.mizan.budget.ai.ReceiptReader
import app.mizan.budget.ai.VoiceInput
import app.mizan.budget.backup.BackupManager
import app.mizan.budget.backup.DriveBlobStore
import app.mizan.budget.data.ChangeExecutor
import app.mizan.budget.data.Clock
import app.mizan.budget.data.DemoHousehold
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.HomeCard
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomBucketRepository
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.RoomShoppingRepository
import app.mizan.budget.data.RoomTogetherRepository
import app.mizan.budget.data.RoomWealthRepository
import app.mizan.budget.data.PeopleRepository
import app.mizan.budget.data.ShareRepository
import app.mizan.budget.vault.IdVault
import app.mizan.budget.vault.VaultKeys
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.StartupGate
import app.mizan.budget.family.FamilySync
import app.mizan.budget.platform.AlertIntake
import app.mizan.budget.platform.AssetUpdater
import app.mizan.budget.platform.CrashReports
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.platform.ReportCenter
import app.mizan.budget.platform.MoneyWidgets
import app.mizan.budget.platform.Notices
import app.mizan.budget.platform.OneTap
import app.mizan.budget.platform.Schedule
import app.mizan.budget.platform.ShoppingWidget
import app.mizan.budget.platform.SmsScanner
import app.mizan.budget.scan.ReceiptScannerManager
import app.mizan.budget.scan.ScanViewModel
import app.mizan.budget.security.DatabaseKey
import app.mizan.budget.security.PinHasher
import app.mizan.budget.ui.AppLock
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.screens.AccountViewModel
import app.mizan.budget.ui.screens.BucketsViewModel
import app.mizan.budget.ui.screens.CategoryViewModel
import app.mizan.budget.ui.screens.CopilotViewModel
import app.mizan.budget.ui.screens.FamilyViewModel
import app.mizan.budget.ui.screens.ImportViewModel
import app.mizan.budget.ui.screens.PlanViewModel
import app.mizan.budget.ui.screens.QuickAddViewModel
import app.mizan.budget.ui.screens.ShoppingViewModel
import app.mizan.budget.ui.screens.TogetherViewModel
import app.mizan.budget.ui.screens.ToolsViewModel
import app.mizan.budget.ui.screens.TransactionsViewModel
import app.mizan.budget.ui.screens.WealthViewModel
import app.mizan.core.data.BucketRepository
import app.mizan.core.data.FamilySyncRepository
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerRepository
import app.mizan.core.data.PlanningRepository
import app.mizan.core.data.ShoppingRepository
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.KnowledgeBase
import app.mizan.core.domain.SmallTalk
import app.mizan.core.scan.EasternDigits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import org.koin.core.logger.Level
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module

/** The database is opened by [databaseModule] only, so tests can swap in an in-memory one. */
val databaseModule = module {
    single { MizanDatabase.open(get(), get()) }
}

val appModule: Module = module {
    single { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single { SettingsStore(get()) }
    single { DatabaseKey(get()) }
    single { StartupGate(get(), { get() }) { get<BackupManager>().removeLeftovers(); finishCurrencyChange(get(), get()) } }
    single { ReceiptVault(get()) }
    single { RoomFxRepository(get()) { Clock.today() } } bind FxRepository::class
    single { RoomLedgerRepository(get(), get(), get<SettingsStore>().baseCurrency) } bind LedgerRepository::class
    single { RoomPlanningRepository(get(), get(), get()) } bind PlanningRepository::class
    single { RoomBucketRepository(get()) } bind BucketRepository::class
    single {
        val context = androidContext(); val settings = get<SettingsStore>(); val koin = getKoin()
        // Out at once, and once more from the background in case the app is closed before that worked.
        FamilyRepository(get(), address = { AccountRepository.address(settings.now()) }) { koin.get<FamilySync>().now(); Schedule.familyNow(context) }
    } bind FamilySyncRepository::class
    single { FamilySync(androidContext(), get(), get()) }
    single {
        val context = androidContext(); val koin = getKoin(); val settings = get<SettingsStore>()
        ReportCenter(context, get(), settings, login = { if (settings.now().accountReady) koin.get<AccountRepository>().online { _, token -> token } else null }, wake = { Schedule.reports(context) })
    }
    single { RoomShoppingRepository(get(), get()) { get() } } bind ShoppingRepository::class
    single { RoomWealthRepository(get(), get()) }
    single {
        val context = androidContext(); val settings = get<SettingsStore>()
        AssetUpdater(get(), get(), get(), get(), get()) { l ->
            val f = app.mizan.budget.ui.Strings.load(context, settings.now().language)
            l.forEach { a -> app.mizan.budget.platform.Notices(context).nudge(9_000 + (a.watch.symbol.hashCode() and 511), a.watch.name.ifBlank { a.watch.symbol }, f.get(if (a.above) "The price is above the one you set." else "The price is below the one you set."), "assets") }
        }
    }
    single { RoomTogetherRepository(get(), get(), get(), get<SettingsStore>().baseCurrency) }
    single { app.mizan.budget.data.DebtRepository(get(), get(), get(), get<SettingsStore>().baseCurrency) }
    single { app.mizan.budget.data.PaydayRepository(get(), get(), get(), get(), get()) }
    single { FinanceStore(get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { app.mizan.budget.data.LooksRepository(get(), get(), get()) }
    single { VaultKeys(get()) }
    single { IdVault(get(), get(), get()) }
    single { BackupManager(get(), get(), get(), get(), keys = get()) }
    single { val settings = get<SettingsStore>(); val context = androidContext(); ShareRepository(get(), get(), get(), address = { AccountRepository.address(settings.now()) }) { Schedule.shareNow(context) } }
    single { PeopleRepository(get(), get(), get()) }
    single { DriveBlobStore(get()) }
    single { app.mizan.budget.data.Journal(get()) }
    single { AccountRepository(get(), get(), get(), keeper = app.mizan.budget.account.BlockStoreKeeper(get())) }
    single { AlertIntake(get(), get()) }
    single { SmsScanner(get(), get(), get()) }
    single { LocalLlm(get()) }
    single { val context = androidContext(); ReceiptReader(LatinPrint(), ArabicPrint(context)) { EasternDigits(context.assets.open("digits.bin").use { it.readBytes() }) } }
    single { val settings = get<SettingsStore>(); ReceiptScannerManager(get(), get(), get(), { val l = get<MizanDatabase>().links(); l.words().first().associate { it.wrong to it.right } }) { Strings.resolve(settings.now().language) } }
    single { VoiceInput(get()) }
    single { PinHasher() }
    single { DemoHousehold(get(), get(), get(), get(), get(), get(), get()) }
    single { OneTap(get(), get()) }
    single { app.mizan.budget.data.FormDrafts(androidContext()) }
    single { ChangeExecutor(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { AppLock(get(), get(), get(), get()) }
    single { Copilot(knowledge(get(), Strings.resolve(""))).also { it.talk = smallTalk(get(), Strings.resolve("")) } }
    viewModel { ScanViewModel(get(), get(), get()) }
    viewModel { AccountViewModel(get(), get(), get(), get(), get(), get(), get(), get<DriveBlobStore>()) }
    viewModel { app.mizan.budget.ui.look.LooksViewModel(androidContext(), get(), get()) }
    viewModel { AppViewModel(get(), get(), get(), get(), get(), get(), get()) }
    viewModel { QuickAddViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { TransactionsViewModel(get(), get(), get(), get(), get()) }
    viewModel { PlanViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { CopilotViewModel(get(), get(), get(), get(), get(), get(), get(), app.mizan.budget.ai.Speaker(androidContext()), get()) }
    viewModel { app.mizan.budget.ui.screens.ExtrasViewModel(get<MizanDatabase>().links(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { WealthViewModel(get(), get(), get(), get(), get(), get(), get(), androidContext()) }
    viewModel { ShoppingViewModel(get(), get(), get(), get()) }
    viewModel { BucketsViewModel(get(), get()) }
    viewModel { CategoryViewModel(get(), get()) }
    viewModel { TogetherViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { app.mizan.budget.ui.screens.ShareViewModel(get(), get(), get(), get()) }
    viewModel { app.mizan.budget.ui.screens.VaultViewModel(get(), get(), get(), get()) }
    viewModel { FamilyViewModel(get(), get(), get()) }
    viewModel { ImportViewModel(get(), get(), get(), get(), get()) }
    viewModel { app.mizan.budget.ui.screens.ReportViewModel(get()) }
    viewModel { ToolsViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
}

/** A crash between the ledger and the setting must not leave them in two currencies. */
private suspend fun finishCurrencyChange(settings: SettingsStore, ledger: RoomLedgerRepository) {
    val pending = settings.now().pendingBase.ifEmpty { return }
    val finished = ledger.isKeptIn(pending)
    settings.update { it.copy(baseCurrency = if (finished) pending else it.baseCurrency, pendingBase = "") }
}

private fun book(context: Context, name: String, language: String): String {
    fun text(code: String) = runCatching { context.assets.open("kb/$name$code.md").use { it.readBytes().decodeToString() } }.getOrNull()
    return text(language) ?: text("en").orEmpty()
}

private fun knowledge(context: Context, language: String): KnowledgeBase = KnowledgeBase.parse(book(context, "", language))
private fun smallTalk(context: Context, language: String): SmallTalk = SmallTalk(book(context, "chat_", language))

class MizanApp : Application() {
    /** Every change moves the copy a minute ahead, so a row of entries makes one copy. Downloaded rates do not count. */
    private suspend fun copyAfterChanges(settings: SettingsStore, db: MizanDatabase) {
        settings.settings.map { it.onboarded && !it.demo && it.accountReady && it.accountBackup && !it.accountProblem }.distinctUntilChanged().collectLatest { on ->
            // Themes, plans and the arrangement of Home are settings and count as well. In front it goes up at once, so that a second phone sees it.
            if (on) kotlinx.coroutines.flow.merge(db.invalidationTracker.createFlow(*(MizanDatabase.TABLES - "fx_rates").toTypedArray(), emitInitialState = false).map { }, settings.portableChanges.drop(1).map { }).debounce(4_000).collect {
                Schedule.accountCopy(this@MizanApp, if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) 0 else 1)
            }
        }
    }

    /** Prices are live from the start, for new and for older installations. A rate the person typed stays in use. */
    private suspend fun livePrices(settings: SettingsStore, fx: FxRepository) {
        val s = settings.settings.first { it.onboarded }
        if (s.homeLayout < 2) settings.update {
            if (HomeCard.untouched(it.homeCards, it.hiddenCards)) it.copy(homeLayout = 2, homeTidied = true, homeCards = HomeCard.entries.toList(), hiddenCards = HomeCard.HIDDEN, compactCards = HomeCard.COMPACT)
            else it.copy(homeLayout = 2, homeTidied = true)
        }
        if (settings.now().homeLayout < 3) settings.update { val (order, hidden) = HomeCard.withShortcuts(it.homeCards, it.hiddenCards); it.copy(homeLayout = 3, homeCards = order, hiddenCards = hidden) }
        if (settings.now().homeLayout < 4) settings.update { if (HomeCard.isDefault16(it.homeCards, it.hiddenCards)) it.copy(homeLayout = 4, homeCards = HomeCard.entries.toList(), hiddenCards = HomeCard.HIDDEN, compactCards = HomeCard.COMPACT) else it.copy(homeLayout = 4) }
        // Accounts first, the entries right under what remains, Insights and Reports one tap away. An own arrangement stays.
        if (settings.now().homeLayout < 5) settings.update { if (HomeCard.isDefault23(it.homeCards, it.hiddenCards)) it.copy(homeLayout = 6, homeCards = HomeCard.entries.toList(), hiddenCards = HomeCard.HIDDEN) else it.copy(homeLayout = 5) }
        // The four quick buttons are something to add now. Whoever arranged Home keeps them.
        if (settings.now().homeLayout < 6) settings.update { if (HomeCard.isDefault24(it.homeCards, it.hiddenCards)) it.copy(homeLayout = 6, hiddenCards = HomeCard.HIDDEN) else it.copy(homeLayout = 6) }
        if (!s.liveChosen) {
            val local = s.baseCurrency == s.streetCurrency
            val own = !s.streetOn && fx.quotes().first().any { it.manual && it.base == "USD" && it.quote == s.streetCurrency }
            settings.update { it.copy(liveChosen = true, fxAuto = true, streetOn = it.streetOn || local, streetUsed = it.streetUsed || local && !own) }
            Schedule.onlineNow(this)
        }
        settings.settings.map { it.streetOn || it.fxAuto }.distinctUntilChanged().collect { Schedule.street(this, it) }
    }

    override fun onCreate() {
        super.onCreate()
        val koin = startKoin {
            if (BuildConfig.DEBUG) androidLogger(Level.ERROR)
            androidContext(this@MizanApp)
            modules(databaseModule, appModule)
        }.koin
        Notices(this).createChannels()
        Diagnostics.open(this)
        CrashReports.start()
        Schedule.start(this)
        val scope = koin.get<CoroutineScope>()
        val lock = koin.get<AppLock>()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            private var watch: kotlinx.coroutines.Job? = null
            private var twin: kotlinx.coroutines.Job? = null
            // The family stays connected while the app is in front.
            override fun onStart(owner: LifecycleOwner) {
                lock.onForeground()
                twin?.cancel(); twin = scope.launch { if (koin.get<StartupGate>().isReady()) { launch { while (true) { koin.get<app.mizan.budget.account.AccountRepository>().lookQuietly(); kotlinx.coroutines.delay(30_000) } }; while (true) { app.mizan.budget.platform.FreshRates.run(koin.get(), koin.get(), metals = { koin.get<AssetUpdater>().metals() }); kotlinx.coroutines.delay(60_000) } } }
                watch?.cancel(); watch = scope.launch { if (koin.get<StartupGate>().isReady()) koin.get<FamilySync>().run { start(); try { kotlinx.coroutines.awaitCancellation() } finally { stop() } } }
            }
            override fun onStop(owner: LifecycleOwner) { lock.onBackground(); watch?.cancel(); twin?.cancel() }
        })
        // The assistant answers in the language of the app.
        scope.launch {
            var current = Strings.resolve("")
            koin.get<SettingsStore>().settings.map { Strings.resolve(it.language) }.distinctUntilChanged().collect { language ->
                val strings = Strings.load(this@MizanApp, language)
                koin.get<Copilot>().shownName = { strings.get(it) }
                if (language != current) { current = language; koin.get<Copilot>().let { it.knowledge = knowledge(this@MizanApp, language); it.talk = smallTalk(this@MizanApp, language) } }
            }
        }
        scope.launch(Dispatchers.IO) {
            koin.get<SettingsStore>().settings.map { it.crashReports to it.crashAsked }.distinctUntilChanged().collect { (on, asked) ->
                Diagnostics.allow(on)
                if (on) Schedule.reports(this@MizanApp) else if (asked) Diagnostics.forget()
            }
        }
        // Whoever takes a yes back also takes back what was sent because of it.
        scope.launch {
            val gate = koin.get<StartupGate>(); gate.open()
            if (!gate.isReady()) return@launch
            val reports = koin.get<ReportCenter>()
            var before: Pair<Boolean, Boolean>? = null
            koin.get<SettingsStore>().settings.map { it.crashReports to it.betaShare }.distinctUntilChanged().collect { now ->
                val was = before; before = now
                if (was == null) return@collect
                runCatching {
                    if (was.first && !now.first) reports.forget(ReportCenter.TELEMETRY)
                    if (was.second && !now.second) reports.forget(ReportCenter.SNAPSHOT)
                    if (!was.second && now.second) { reports.snapshot(force = true); Schedule.reports(this@MizanApp) }
                }
            }
        }
        // The widget follows the ledger without the app being on screen.
        scope.launch {
            val gate = koin.get<StartupGate>()
            gate.open()
            if (!gate.isReady()) return@launch
            runCatching { koin.get<app.mizan.budget.data.RoomLedgerRepository>().tidy() }
            launch {
                runCatching { koin.get<ReportCenter>().run { collect(); started(); snapshot() } }
                Schedule.reports(this@MizanApp)
                Diagnostics.noticed = { Schedule.reports(this@MizanApp) }
            }
            koin.get<app.mizan.budget.data.Journal>().start(this)
            launch { copyAfterChanges(koin.get(), koin.get()) }
            launch { livePrices(koin.get(), koin.get()) }
            launch { koin.get<RoomShoppingRepository>().items().debounce(1_000).collect { ShoppingWidget.refresh(this@MizanApp) } }
            koin.get<FinanceStore>().state.filterNotNull()
                .distinctUntilChangedBy { listOf(it.context.safe, it.settings, it.context.budgets, it.buckets, it.context.recurring, it.allShortcuts, it.transactions.size) }
                .debounce(1_000)
                .collect { s -> MoneyWidgets.refresh(this@MizanApp); watch(s) }
        }
    }

    private var toldWatch = false
    /** Only while somebody wants it, and once more to clear the watch when it is switched off. */
    private fun watch(s: app.mizan.budget.data.FinanceState) {
        if (!s.settings.watchOn && !toldWatch) return
        toldWatch = s.settings.watchOn
        app.mizan.budget.platform.WatchLink.show(this, s, app.mizan.budget.ui.Formatter(app.mizan.budget.ui.Strings.load(this, s.settings.language), s.settings))
    }
}
