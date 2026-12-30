package app.mizan.budget

import android.app.Application
import androidx.work.Configuration
import androidx.work.WorkManager
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.HomeCard
import app.mizan.budget.data.Journal
import app.mizan.budget.data.LinkKind
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.RoomTogetherRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.TransactionFilter
import app.mizan.budget.platform.DesktopServer
import app.mizan.budget.platform.FreshRates
import app.mizan.budget.platform.StreetRateCheck
import app.mizan.budget.platform.WatchLink
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.screens.desktopFigures
import app.mizan.core.data.BulkEdit
import app.mizan.core.data.FxQuote
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Averaging
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.Installment
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Rule
import app.mizan.core.domain.RuleTrial
import app.mizan.core.domain.TxType
import app.mizan.core.math.Frequency
import app.mizan.core.math.Recurrence
import com.google.crypto.tink.subtle.ChaCha20Poly1305
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tools that move money, taking anything back, rates that refresh themselves, and the simple mode. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class EffortlessTest {
    private lateinit var db: MizanDatabase
    private lateinit var app: KoinApplication
    private lateinit var ledger: RoomLedgerRepository
    private lateinit var planning: RoomPlanningRepository
    private lateinit var settings: SettingsStore
    private lateinit var store: FinanceStore
    private val today = Clock.today()
    private var cash = 0L
    private var food = 0L

    @Before
    fun start() = runBlocking<Unit> {
        if (!WorkManager.isInitialized()) WorkManager.initialize(testContext(), Configuration.Builder().build())
        db = inMemoryDatabase()
        app = koinApplication { androidContext(testContext()); modules(appModule, module { single { db } }) }
        settings = app.koin.get(); ledger = app.koin.get(); planning = app.koin.get(); store = app.koin.get()
        settings.clear(); settings.update { it.copy(baseCurrency = "IQD") }
        cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD", openingBalance = 1_000_000))
        food = ledger.saveCategory(Category(name = "Groceries", kind = CategoryKind.EXPENSE))
    }

    @After
    fun stop() { app.koin.get<CoroutineScope>().cancel(); app.close(); db.close() }

    private suspend fun spend(amount: Long, payee: String = "", category: Long? = food, back: Int = 0) = ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = cash, amount = amount, date = today.plusDays(-back), utcMillis = Clock.now() - back * 86_400_000L, categoryId = category, payee = payee))
    private suspend fun balance() = ledger.balances().first().first { it.account.id == cash }.current
    private suspend fun goal(name: String = "Car") = planning.saveGoal(Goal(name = name, kind = GoalKind.SAVINGS, target = 1_000_000))
    private suspend fun saved(id: Long) = planning.goals().first().first { it.id == id }.saved

    @Test
    fun whatAToolPaidGoesBackWithTheEntry() = runBlocking<Unit> {
        val together = app.koin.get<RoomTogetherRepository>()
        val plan = together.saveInstallment(Installment(name = "Phone", total = 300_000, count = 3, paid = 0, every = Recurrence(Frequency.MONTHLY, 1, today), accountId = cash))
        val paid = together.payInstallment(plan, today, Clock.now())
        assertEquals(900_000, balance()); assertEquals(1, together.installments.first().single().paid)
        ledger.trashTransactions(setOf(paid)); assertEquals(1_000_000, balance()); assertEquals(0, together.installments.first().single().paid)
        ledger.restoreTransactions(ledger.trash().first().filter { it.id == paid }.map { it.id }.toSet().ifEmpty { setOf(paid) }.let { ids -> ids })
        assertEquals(900_000, balance()); assertEquals(1, together.installments.first().single().paid)

        val debt = planning.saveDebt(Debt(name = "Shop", balance = 50_000, aprBps = 0, minimum = 0))
        val id = ledger.saveLinked(EntryDraft(type = TxType.EXPENSE, accountId = cash, amount = 20_000, date = today, utcMillis = Clock.now(), payee = "Shop"), LinkKind.DEBT, debt)
        planning.debts().first().single().let { d -> if (d.balance == 50_000L) planning.saveDebt(d.copy(balance = 30_000)) }
        ledger.trashTransactions(setOf(id)); assertEquals(50_000, planning.debts().first().single().balance); assertEquals(900_000, balance())
    }

    @Test
    fun smallChangeGoesToTheGoalAndComesBack() = runBlocking<Unit> {
        val car = goal()
        val id = spend(4_300)
        assertEquals(700, planning.roundUp(id, car, 1_000)); assertEquals(700, saved(car)); assertEquals(0, planning.roundUp(id, car, 1_000), "never twice")
        ledger.trashTransactions(setOf(id)); assertEquals(0, saved(car)); assertEquals(1_000_000, balance())
        assertEquals(0, planning.roundUp(spend(5_000), car, 1_000)); assertEquals(0, saved(car))
        val left = planning.contributeId(car, 9_000, today, ""); assertEquals(9_000, saved(car)); planning.takeBack(left, car, 9_000); assertEquals(0, saved(car))
    }

    @Test
    fun everythingCanBeTakenBackFromTheHistory() = runBlocking<Unit> {
        val journal = Journal(db); assumeTrue(journal.watch())
        val id = spend(4_000, "Nali"); journal.collect()
        ledger.bulkEdit(setOf(id), BulkEdit(categoryId = null, date = today.plusDays(-1))); journal.collect()
        ledger.trashTransactions(setOf(id)); journal.collect()
        val steps = db.links().steps().first()
        assertEquals(listOf("Entry deleted", "Entry changed", "Entry added"), steps.map { it.title }); assertEquals("Nali", steps[0].detail)
        // An older step cannot be taken back over a newer one.
        assertFailsWith<LedgerException> { journal.undo(steps[1].id) }
        journal.undo(steps[0].id); assertEquals(996_000, balance())
        journal.undo(steps[1].id); assertEquals(today, ledger.transaction(id)!!.date)
        journal.undo(steps[2].id); assertEquals(1_000_000, balance()); assertNull(ledger.transaction(id))
        assertTrue(db.links().steps().first().all { it.undone })
        // Taking back is not a change of its own.
        journal.collect(); assertEquals(3, db.links().steps().first().size)
        // A mark on an entry is named after the entry.
        val second = spend(2_000, "Bazaar"); val raw = db.openHelper.writableDatabase
        raw.execSQL("INSERT INTO tags (id, name, color) VALUES (77, 'Trip', 0)"); journal.collect()
        raw.execSQL("INSERT INTO transaction_tags (transactionId, tagId) VALUES ($second, 77)"); journal.collect()
        db.links().steps().first().first().let { assertEquals("Entry changed" to "Bazaar", it.title to it.detail) }
    }

    @Test
    fun aRuleReachesBackAndCanBeUndone() = runBlocking<Unit> {
        val fuel = ledger.saveCategory(Category(name = "Fuel", kind = CategoryKind.EXPENSE))
        repeat(3) { spend(1_000L + it, "Total station $it") }; spend(500, "Bakery")
        val before = ledger.transactions(null).first()
        val changes = RuleTrial.changes(Rule(name = "Fuel", payeeContains = "total", setCategoryId = fuel), before)
        assertEquals(3, changes.size)
        ledger.saveAll(changes.map { it.second })
        assertEquals(3, ledger.transactions(null).first().count { it.categoryId == fuel }); val now = balance()
        ledger.restoreState(changes.map { it.first })
        assertEquals(0, ledger.transactions(null).first().count { it.categoryId == fuel }); assertEquals(now, balance())
    }

    private class Rates(var works: Boolean) : FxRepository {
        var asked = 0
        override fun quotes(): Flow<List<FxQuote>> = kotlinx.coroutines.flow.flowOf(emptyList())
        override suspend fun rate(from: String, to: String, on: app.mizan.core.math.CalendarDate?): Long? = 1_310_000_000_000L
        override suspend fun refresh(base: String): Boolean { asked++; return works }
        override suspend fun clearManual(from: String, to: String) = Unit
        override suspend fun setManual(from: String, to: String, rateNanos: Long, date: app.mizan.core.math.CalendarDate) = Unit
    }

    @Test
    fun ratesRefreshThemselvesAndSurviveBeingOffline() = runBlocking<Unit> {
        settings.update { it.copy(fxAuto = true, streetOn = true, lastFxAt = 0, lastStreetAt = 0) }
        val list = Rates(true); var street = 0
        suspend fun run(at: Long) = FreshRates.run(settings, list, at, metals = { true }) { s, _ -> street++; s.update { it.copy(lastStreetAt = at) }; StreetRateCheck.Result.OFFLINE.let { StreetRateCheck.Result.entries.first { r -> r != StreetRateCheck.Result.OFFLINE } } }
        val t0 = 1_800_000_000_000L
        assertTrue(run(t0)); assertEquals(1 to 1, list.asked to street); assertEquals(t0, settings.now().lastFxAt)
        run(t0 + 5 * 60_000); assertEquals(1 to 1, list.asked to street, "nothing is old yet")
        run(t0 + 11 * 60_000); assertEquals(1 to 2, list.asked to street, "the market is asked more often")
        list.works = false
        assertFalse(run(t0 + 31 * 60_000)); assertEquals(t0, settings.now().lastFxAt, "a failed try is no update"); assertNotNull(list.rate("USD", "IQD"), "the last known rate stays")
        // My own rate: nobody overwrites it.
        settings.update { it.copy(fxAuto = false, streetOn = false) }; val n = list.asked to street
        assertTrue(run(t0 + 10 * 3_600_000)); assertEquals(n, list.asked to street)
    }

    @Test
    fun aBillThatChangesCountsWithItsAverage() = runBlocking<Unit> {
        for ((back, v) in listOf(95 to 30_000L, 62 to 60_000L, 31 to 90_000L)) spend(v, "Generator", back = back)
        planning.saveRecurring(RecurringItem(name = "Generator", type = TxType.EXPENSE, amount = 10_000, accountId = cash, recurrence = Recurrence(Frequency.MONTHLY, 1, today.plusDays(3)), nextDate = today.plusDays(3), averaging = Averaging.LAST_THREE))
        val s = store.state.first { it != null && it.context.recurring.isNotEmpty() }!!
        assertEquals(60_000, s.context.recurring.single().amount)
    }

    @Test
    fun theSearchForgives() = runBlocking<Unit> {
        spend(3_000, "Coffee House"); spend(75_000, "Carrefour", back = 2); spend(2_000, "قهوة الصباح", back = 40)
        val s = store.state.first { it != null && it.transactions.size == 3 }!!
        fun find(q: String) = ledger.search(q, s) { if (it == "Groceries") "بقالة" else it }.let { (ids, only) -> s.transactions.filter { it.id in ids }.map { it.payee } to only }
        assertEquals(listOf("Coffee House") to false, find("cofee")); assertEquals(listOf("Carrefour") to true, find("over 50k")); assertEquals(listOf("قهوة الصباح") to false, find("قهوه"))
        assertEquals(3, find("بقاله").first.size, "the category in the other language")
        val (ids, only) = ledger.search("over 50k", s) { it }
        val page = ledger.page(TransactionFilter(text = "over 50k"), ids, only).load(androidx.paging.PagingSource.LoadParams.Refresh(null, 50, false)) as androidx.paging.PagingSource.LoadResult.Page
        assertEquals(listOf("Carrefour"), page.data.map { it.tx.payee })
    }

    @Test
    fun theWatchWritesOneSentence() = runBlocking<Unit> {
        spend(1_000, "Bakery")
        val s = store.state.first { it != null && it.transactions.isNotEmpty() }!!
        val id = assertNotNull(WatchLink.write("taxi 3000", s, ledger)); assertEquals(-3_000, ledger.transaction(id)!!.amount); assertNull(WatchLink.write("hello there", s, ledger))
    }

    @Test
    fun theBrowserSeesOnlyWhatTheCodeOpens() = runBlocking<Unit> {
        spend(3_000, "Coffee House")
        val s = store.state.first { it != null && it.transactions.isNotEmpty() }!!
        val f = Formatter(Strings.load(testContext(), "en"), s.settings)
        val server = DesktopServer("<html>".toByteArray(), InetAddress.getByName("127.0.0.1")) { desktopFigures(s, f) }; server.start()
        try {
            fun get(path: String, host: String? = null) = (URL(server.url + path).openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection).let { c -> host?.let { c.setRequestProperty("Host", it) }; c.responseCode to (if (c.responseCode == 200) c.inputStream.readBytes() else ByteArray(0)) }
            assertContentEquals("<html>".toByteArray(), get("/").second); assertEquals(404, get("/files").first)
            val box = get("/data").second
            assertFalse(String(box, Charsets.ISO_8859_1).contains("Coffee"))
            val key = DesktopServer.stretch(server.code, box.copyOf(16))
            val o = JSONObject(String(ChaCha20Poly1305(key).decrypt(box.copyOfRange(16, box.size), ByteArray(0))))
            assertEquals("Coffee House", o.getJSONArray("entries").getJSONArray(0).getString(1)); assertEquals(1, server.asked)
            assertFailsWith<java.security.GeneralSecurityException> { ChaCha20Poly1305(DesktopServer.stretch("AAAAAAAAAA", box.copyOf(16))).decrypt(box.copyOfRange(16, box.size), ByteArray(0)) }
        } finally { server.stop() }
    }

    @Test
    fun attachedFilesAreSealed() = runBlocking<Unit> {
        val id = spend(12_000, "Hotel")
        val s = store.state.first { it != null && it.transactions.isNotEmpty() }!!
        val vault = ReceiptVault(testContext(), NoSeal)
        val memo = vault.keep(byteArrayOf(1, 2, 3), "m4a"); assertTrue(memo in vault.names()); assertContentEquals(byteArrayOf(1, 2, 3), vault.read(memo)); assertEquals("pdf", ReceiptVault.endOf("application/pdf")); assertNull(ReceiptVault.endOf("application/zip"))
        assertEquals(id, s.transactions.single().id)
    }

    @Test
    fun simpleModeKeepsTheDailyThings() {
        assertTrue(listOf(HomeCard.SAFE, HomeCard.ACTIONS, HomeCard.BUDGETS, HomeCard.RECENT, HomeCard.ACCOUNTS).all { it in HomeCard.SIMPLE })
        assertFalse(listOf(HomeCard.WORTH, HomeCard.RULE, HomeCard.FLOW, HomeCard.HEATMAP, HomeCard.DEBTS).any { it in HomeCard.SIMPLE })
    }
}
