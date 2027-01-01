package app.mizan.budget

import android.app.Application
import androidx.work.Configuration
import androidx.work.WorkManager
import app.mizan.core.data.FxRepository
import app.mizan.core.domain.Foreign
import app.mizan.core.math.Currencies
import app.mizan.core.math.CrossRate
import app.mizan.core.math.Fx
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.DemoHousehold
import app.mizan.budget.data.Digest
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomTogetherRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.platform.DigestTime
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Installment
import app.mizan.core.domain.Outing
import app.mizan.core.domain.OutingPayment
import app.mizan.core.domain.OutingPerson
import app.mizan.core.domain.SavingsCircle
import app.mizan.core.domain.TxType
import app.mizan.core.math.BillItem
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Recurrence
import app.mizan.core.math.Weekday
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Shared bills, installments, savings circles and the demo: every tap that costs money is an ordinary entry, and Undo takes all of it back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TogetherTest {
    private lateinit var db: MizanDatabase
    private lateinit var app: KoinApplication
    private lateinit var ledger: RoomLedgerRepository
    private lateinit var together: RoomTogetherRepository
    private lateinit var settings: SettingsStore
    private val today = Clock.today()

    @Before
    fun start() = runBlocking {
        if (!WorkManager.isInitialized()) WorkManager.initialize(testContext(), Configuration.Builder().build())
        db = inMemoryDatabase()
        app = koinApplication { androidContext(testContext()); modules(appModule, module { single { db } }) }
        settings = app.koin.get(); ledger = app.koin.get(); together = app.koin.get()
        settings.clear()
    }

    @After
    fun stop() { app.koin.get<CoroutineScope>().cancel(); app.close(); db.close() }

    private fun monthly(first: CalendarDate) = Recurrence(Frequency.MONTHLY, 1, first)
    private suspend fun balance(id: Long): Long = db.ledger().allRaw().filter { it.accountId == id && it.deletedAt == null }.sumOf { it.amount }

    /** A phone for 1,200 dollars, paid in dinars: 150,000 leave the pocket, 100 dollars leave the plan, and neither ever changes again. */
    @Test
    fun aDollarPlanIsPaidInDinars() = runBlocking<Unit> {
        val fx = app.koin.get<FxRepository>()
        fx.setManual("USD", "IQD", 1_310 * Fx.SCALE, today)
        val cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD"))
        val id = together.saveInstallment(Installment(name = "Phone", total = 1, count = 12, paid = 0, every = monthly(today), accountId = cash, foreign = Foreign(1_200_00, "USD")))
        suspend fun left() = together.installments.first().single().agreed.remaining
        val dollar = Currencies.of("USD"); val dinar = Currencies.of("IQD")
        val own = CrossRate(dollar, dinar, 1_500 * Fx.SCALE)
        val first = together.payInstallment(id, today, Clock.now(), cash, own)
        assertEquals(-150_000L, balance(cash)); assertEquals(1_100_00L, left())
        val second = together.payInstallment(id, today, Clock.now(), cash)
        assertEquals(-150_000L - 131_000L, balance(cash)); assertEquals(1_000_00L, left())
        // The rate of one payment belongs to it alone, whatever the market or the table of rates does later.
        fx.setManual("USD", "IQD", 2_000 * Fx.SCALE, today)
        val paid = together.payments.first().associateBy { it.transactionId }
        assertEquals(listOf(100_00L, "USD", 1_500 * Fx.SCALE, "USD"), paid.getValue(first).let { listOf(it.amount, it.currency, it.rateNanos, it.rateUnit) })
        assertEquals(1_310 * Fx.SCALE, paid.getValue(second).rateNanos)
        assertEquals(-150_000L - 131_000L, balance(cash))
        assertEquals(150_000L, -ledger.transaction(first)!!.baseAmount); assertTrue("100.00 USD" in ledger.transaction(first)!!.note)
        // The entry is corrected: the plan still knows a hundred dollars.
        together.unpayInstallment(id, first); assertEquals(-131_000L, balance(cash)); assertEquals(1_100_00L, left())
        ledger.restoreTransactions(setOf(first)); assertEquals(-281_000L, balance(cash)); assertEquals(1_000_00L, left())
    }

    /** The other way round: a price in dinars, paid from a dollar account. */
    @Test
    fun aDinarPlanIsPaidInDollars() = runBlocking<Unit> {
        val cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD"))
        val bank = ledger.saveAccount(Account(name = "Bank", type = AccountType.BANK, currency = "USD"))
        app.koin.get<FxRepository>().setManual("USD", "IQD", 1_310 * Fx.SCALE, today)
        val id = together.saveInstallment(Installment(name = "Sofa", total = 1_800_000, count = 12, paid = 0, every = monthly(today), accountId = cash))
        val own = CrossRate(Currencies.of("USD"), Currencies.of("IQD"), 1_500 * Fx.SCALE)
        val entry = together.payInstallment(id, today, Clock.now(), bank, own)
        assertEquals(0L, balance(cash)); assertEquals(-100_00L, balance(bank)); assertEquals(1_650_000L, together.installments.first().single().agreed.remaining)
        // The whole price was 150,000 dinars, so that is what counts as spent, not what the market says.
        assertEquals(-150_000L, ledger.transaction(entry)!!.baseAmount)
        assertEquals("IQD" to 150_000L, together.payments.first().single().let { it.currency to it.amount })
        assertEquals(1_310 * Fx.SCALE, together.rate("IQD", "USD")!!.nanos)
        // Without an own rate nothing is lost on the way through 1/1310 either.
        val live = together.payInstallment(id, today, Clock.now(), bank)
        assertEquals(-114_50L, ledger.transaction(live)!!.amount)
    }

    @Test
    fun installmentsAndCirclesCountTheirRounds() = runBlocking {
        val cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD"))
        val id = together.saveInstallment(Installment(name = "Phone", total = 100, count = 3, paid = 0, every = monthly(today), accountId = cash))
        val entries = List(3) { together.payInstallment(id, today, Clock.now()) }
        assertEquals(-100, balance(cash))
        assertEquals(3, together.installments.first().single().paid)
        assertFailsWith<LedgerException> { together.payInstallment(id, today, Clock.now()) }
        together.unpayInstallment(id, entries.last())
        assertEquals(2, together.installments.first().single().paid)

        val circle = together.saveCircle(SavingsCircle(name = "Work", share = 50, members = 4, turn = 2, every = monthly(today), accountId = cash))
        val before = balance(cash)
        val paid = together.payCircle(circle, today, Clock.now())
        val pot = together.receiveCircle(circle, today, Clock.now())
        assertEquals(before - 50 + 200, balance(cash))
        // The pot is no income, and what goes in is set aside.
        assertTrue(ledger.transaction(pot)!!.excludeFromStats)
        assertEquals("Savings", ledger.categories().first().single { it.id == ledger.transaction(paid)!!.categoryId }.name)
        assertFailsWith<LedgerException> { together.receiveCircle(circle, today, Clock.now()) }
        together.undoCircle(circle, pot, payout = true); together.undoCircle(circle, paid, payout = false)
        assertEquals(before, balance(cash))
        assertEquals(0 to false, together.circles.first().single().let { it.paid to it.received })
        assertFailsWith<LedgerException> { together.saveCircle(SavingsCircle(name = "x", share = 5, members = 3, turn = 4, every = monthly(today), accountId = cash)) }
        Unit
    }

    @Test
    fun aBillReachesTheLedgerWithOnlyMyShareAsSpending() = runBlocking {
        val cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD"))
        val dining = ledger.saveCategory(Category(name = "Dining", kind = CategoryKind.EXPENSE))
        val people = listOf("Me", "Sara", "Omar").map { OutingPerson(it) }
        val id = together.saveOuting(Outing(name = "Dinner", date = today, currency = "IQD", people = people, items = listOf(BillItem("Rice", 1, 30_000, setOf(0, 1, 2)), BillItem("Fish", 1, 20_000, setOf(1))), service = 5_000))
        suspend fun now() = together.outings.first().single { it.id == id }
        val shares = now().bill.shares.map { it.total }
        assertEquals(55_000, shares.sum()); assertEquals(11_000, shares[0])
        val entry = together.book(now(), cash, dining, Clock.now())
        assertEquals(-55_000, balance(cash))
        val spent = ledger.transaction(entry)!!
        assertEquals(11_000, spent.splits.single { !it.excluded }.amount)
        assertFailsWith<LedgerException> { together.book(now(), cash, dining, Clock.now()) }
        // Half of it now, the rest later. Then it is taken back.
        together.pay(now(), OutingPayment(1, 0, 10_000, today), Clock.now())
        assertEquals(-45_000, balance(cash)); assertEquals(shares[1] - 10_000 + shares[2], now().open)
        together.pay(now(), OutingPayment(1, 0, shares[1] - 10_000, today), Clock.now())
        assertEquals(-55_000 + shares[1], balance(cash))
        assertEquals(0L, now().owed[1]); assertEquals(shares[2], now().open)
        repeat(2) { together.unpay(now(), now().payments.first()) }
        assertEquals(-55_000, balance(cash))
        // Thrown away by hand, the bill can be booked again.
        ledger.trashTransactions(setOf(entry))
        together.book(now(), cash, dining, Clock.now())
        assertEquals(-55_000, balance(cash))
        together.deleteOuting(id)
        assertEquals(emptyList(), db.together().outingItems().first())

        val theirs = together.saveOuting(Outing(name = "Lunch", date = today, currency = "IQD", people = people, payer = 1, items = listOf(BillItem("Pizza", 2, 9_000, setOf(0, 1)))))
        val before = balance(cash)
        together.outings.first().single { it.id == theirs }.let { together.book(it, cash, dining, Clock.now()) }
        assertEquals(before - 9_000, balance(cash))
        assertEquals(0L, together.outings.first().single { it.id == theirs }.owed[0])
    }

    @Test
    fun theDemoNeverMeetsRealEntries() = runBlocking {
        val demo = app.koin.get<DemoHousehold>()
        settings.update { it.copy(language = "en", accountEmail = "a@b.c") }
        assertTrue(demo.start({ it }, "IQD"))
        assertTrue(settings.now().let { it.demo && it.onboarded })
        val s = app.koin.get<FinanceStore>().current()
        assertEquals(4, s.activeAccounts.size)
        assertTrue(s.transactions.size > 150, "${s.transactions.size} entries")
        assertTrue(s.transactions.none { it.date > today })
        assertTrue(s.installments.size == 1 && s.circles.size == 1 && s.outings.single().bill.open == 0L)
        // Round figures that fit the currency, and money that lasts.
        assertTrue(s.transactions.all { it.amount % 1_000 == 0L })
        assertTrue(s.balances.filter { it.account.type != AccountType.CARD }.all { it.current > 0 }, s.balances.joinToString { "${it.account.name} ${it.current}" })
        ledger.saveCategory(Category(name = "Mine", kind = CategoryKind.EXPENSE))
        demo.again { it }
        assertTrue(ledger.categories().first().none { it.name == "Mine" })
        demo.leave()
        assertEquals(emptyList(), ledger.accounts().first())
        assertEquals(0, db.ledger().allRaw().size)
        settings.now().let { assertFalse(it.demo); assertFalse(it.onboarded); assertEquals("a@b.c", it.accountEmail) }
        // Real accounts are never touched.
        ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD"))
        assertFalse(demo.start({ it }, "IQD"))
        demo.leave(); demo.again { it }
        assertEquals("Cash", ledger.accounts().first().single().name)
    }

    @Test
    fun theWeeklyRecapComesOnItsDay() {
        val friday = CalendarDate.parse("2026-12-18")
        val s = AppSettings(digest = Digest.WEEKLY, digestDay = Weekday.FRIDAY, digestHour = 9, quietHours = true)
        val day = 86_400_000L
        val now = 1_000 * day
        assertFalse(DigestTime.due(s, friday, 8, now)); assertTrue(DigestTime.due(s, friday, 9, now))
        assertFalse(DigestTime.due(s, friday, 23, now))
        assertFalse(DigestTime.due(s.copy(lastDigestAt = now - 3_600_000), friday, 15, now))
        assertFalse(DigestTime.due(s.copy(lastDigestAt = now - 3 * day), friday.plusDays(3), 12, now))
        // Switched off all Friday: it comes on Saturday.
        assertTrue(DigestTime.due(s.copy(lastDigestAt = now - 8 * day), friday.plusDays(1), 12, now))
        assertFalse(DigestTime.due(s, friday.plusDays(2), 12, now), "a new phone waits for its first Friday")
        assertTrue(DigestTime.due(s.copy(digest = Digest.DAILY, lastDigestAt = now - day), friday.plusDays(2), 12, now))
        assertFalse(DigestTime.due(s.copy(digest = Digest.OFF), friday, 12, now))
    }
}
