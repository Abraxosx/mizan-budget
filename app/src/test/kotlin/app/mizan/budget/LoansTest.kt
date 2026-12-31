package app.mizan.budget

import android.app.Application
import app.mizan.budget.data.ChangeExecutor
import app.mizan.budget.data.Clock
import app.mizan.budget.data.DebtRepository
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.FormDrafts
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.PaydayRepository
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.RoomTogetherRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.StartupGate
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.screens.allowanceText
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Foreign
import app.mizan.core.domain.Installment
import app.mizan.core.domain.KnowledgeBase
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Renewals
import app.mizan.core.domain.SubscriptionInfo
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.domain.step
import app.mizan.core.math.Frequency
import app.mizan.core.math.Fx
import app.mizan.core.math.Recurrence
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Loans in both directions, what waits to be paid, prices in other currencies, and subscriptions that were paused. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LoansTest {
    private lateinit var db: MizanDatabase
    private lateinit var koin: Koin
    private var cash = 0L
    private val today = Clock.today()
    private val ledger get() = koin.get<RoomLedgerRepository>()
    private val planning get() = koin.get<RoomPlanningRepository>()
    private val loans get() = koin.get<DebtRepository>()

    @Before
    fun start() {
        db = inMemoryDatabase()
        koin = startKoin { androidContext(testContext()); modules(appModule, module { single { db }; single { StartupGate(get(), { db }, {}) } }) }.koin
        runBlocking {
            koin.get<StartupGate>().open(); koin.get<SettingsStore>().let { it.clear(); it.update { s -> s.copy(onboarded = true) } }
            cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD", openingBalance = 1_000_000))
            koin.get<RoomFxRepository>().setManual("USD", "IQD", 1_300 * Fx.SCALE, today)
        }
    }

    @After
    fun stop() { stopKoin(); db.close() }

    private fun state(ready: (FinanceState) -> Boolean): FinanceState = runBlocking { withTimeout(30_000) { koin.get<FinanceStore>().state.first { it != null && ready(it) }!! } }
    private suspend fun balance(id: Long = cash) = ledger.balances().first().first { it.account.id == id }.current
    private suspend fun debt(id: Long) = planning.debts().first().first { it.id == id }

    /** Home, the assistant and the sheet divide the same money by the same days: today, the payday and those between. */
    @Test
    fun theAssistantSaysTheSameDailyFigureAsHome() = runBlocking<Unit> {
        koin.get<SettingsStore>().update { it.copy(nextSalaryPromptDate = today.plusDays(1).epochDay) }
        val s = state { it.context.safe.total == 1_000_000L && it.context.safe.nextSalary == today.plusDays(1) }
        assertEquals(2, s.context.safe.daysRemaining); assertEquals(500_000L, s.context.safe.dailyAllowance)
        val f = Formatter(Strings.load(testContext(), "en"), s.settings)
        val answer = Copilot(KnowledgeBase(emptyList())).answer("How much can I spend today?", s.context)
        assertEquals("${f.money(500_000)} today", f.plainMessage(answer.messages[0]).replace("\u2066", "").replace("\u2069", "").let { x -> x.ifEmpty { "" } })
        assertTrue(f.money(1_000_000) in f.plainMessage(answer.messages[1])); assertTrue(f.money(500_000) in allowanceText(s, f))
    }

    @Test
    fun aLoanMovesTheMoneyAndEveryPaymentTooOrNothingDoes() = runBlocking<Unit> {
        val o = loans.open(Debt(name = "Ahmed", balance = 300_000, aprBps = 0, minimum = 100_000, nextDue = today, openedOn = today), cash, Clock.now())
        assertEquals(1_300_000, balance())
        // Borrowed money is no income.
        assertTrue(ledger.transaction(o.entry!!)!!.excludeFromStats)
        val first = loans.pay(o.id, 100_000, cash, today, Clock.now())
        assertEquals(1_200_000, balance()); debt(o.id).let { assertEquals(200_000L, it.balance); assertEquals(today.plusMonths(1), it.nextDue) }
        // Deleting the entry takes the payment back, restoring brings it again.
        ledger.trashTransactions(setOf(first.entry!!)); assertEquals(1_300_000, balance()); debt(o.id).let { assertEquals(300_000L, it.balance); assertEquals(today, it.nextDue) }
        ledger.restoreTransactions(setOf(first.entry!!)); assertEquals(200_000L, debt(o.id).balance)
        // A smaller part lowers the debt, and the payment that is due stays due. Only noted, no balance moves.
        loans.pay(o.id, 30_000, null, today, Clock.now()); assertEquals(1_200_000, balance()); debt(o.id).let { assertEquals(170_000L, it.balance); assertEquals(today.plusMonths(1), it.nextDue) }
        assertEquals(listOf(100_000L, 30_000L, 300_000L), loans.payments.first().sortedBy { if (it.opening) 2 else if (it.transactionId == null) 1 else 0 }.map { it.amount })
        loans.payments.first().first { it.transactionId == null }.let { loans.unnote(it.id, it.debtId) }; assertEquals(200_000L, debt(o.id).balance)
        assertFailsWith<LedgerException> { loans.pay(o.id, 900_000, cash, today, Clock.now()) }; assertEquals(1_200_000, balance()); assertEquals(200_000L, debt(o.id).balance)
        // Deleted and brought back with its history.
        val back = loans.delete(o.id); assertTrue(planning.debts().first().isEmpty()); back(); assertEquals(200_000L, debt(o.id).balance)
    }

    @Test
    fun moneyLentComesBackInPartsAndIsNoIncome() = runBlocking<Unit> {
        val o = loans.open(Debt(name = "Sara", balance = 200_000, aprBps = 0, minimum = 0, lent = true, nextDue = today.plusDays(10)), cash, Clock.now())
        assertEquals(800_000, balance())
        val s = state { it.debts.any { d -> d.lent } }
        assertTrue(s.context.debts.isEmpty(), "what others owe is not a debt of one's own"); assertEquals(200_000L, s.lent.single().balance); assertTrue(s.pending(31).isEmpty())
        loans.pay(o.id, 50_000, cash, today, Clock.now()); assertEquals(850_000, balance()); assertEquals(150_000L, debt(o.id).balance)
        val rest = loans.pay(o.id, 150_000, cash, today, Clock.now()); assertEquals(1_000_000, balance()); assertEquals(0L, debt(o.id).balance)
        assertTrue(ledger.transaction(rest.entry!!)!!.let { it.excludeFromStats && it.type == TxType.INCOME })
        loans.undo(rest); assertEquals(150_000L, debt(o.id).balance); assertEquals(850_000, balance())
    }

    /** 900 dollars stay 900 dollars, whatever the rest of the app is kept in. */
    @Test
    fun aDebtInDollarsIsPaidFromDinars() = runBlocking<Unit> {
        val o = loans.open(Debt(name = "Car", balance = 900_00, aprBps = 0, minimum = 100_00, currency = "USD", nextDue = today), null, Clock.now())
        val s = state { it.context.debts.isNotEmpty() }
        assertEquals(1_170_000L, s.context.debts.single().balance); assertEquals("USD" to 900_00L, s.debts.single().let { it.currency to it.balance }); assertEquals("IQD", s.settings.baseCurrency)
        assertEquals(130_000L, s.pending(7).single().amount); assertEquals(1_000_000L - 130_000L, s.context.safe.let { it.input.atHand - 130_000L })
        val p = loans.pay(o.id, 100_00, cash, today, Clock.now())
        assertEquals(870_000, balance()); assertEquals(800_00L, debt(o.id).balance)
        // The entry is corrected to half of it, and the debt follows in dollars.
        val t = ledger.transaction(p.entry!!)!!
        ledger.save(EntryDraft(id = t.id, type = TxType.EXPENSE, accountId = cash, amount = 65_000, date = t.date, utcMillis = t.utcMillis, payee = t.payee))
        assertEquals(850_00L, debt(o.id).balance)
        // Edited by the assistant in dinars, stored in dollars.
        assertEquals(400_00L, state { it.context.debts.single().balance == 1_105_000L }.context.debts.single().copy(balance = 520_000).stored().balance)
    }

    private suspend fun spotify(next: Int, info: SubscriptionInfo = SubscriptionInfo(0), auto: Boolean = true): Long = planning.saveSubscription(
        RecurringItem(name = "Spotify", type = TxType.EXPENSE, amount = 10_000, accountId = cash, recurrence = Recurrence(Frequency.MONTHLY, 1, today.plusDays(next)), nextDate = today.plusDays(next), autoPost = auto, subscription = true), info,
    )
    private suspend fun item(id: Long) = planning.recurring().first().first { it.id == id }
    private suspend fun info(id: Long) = planning.subscriptionInfo().first().getValue(id)

    @Test
    fun datesOfAPausedSubscriptionStayAsTheyWereSet() = runBlocking<Unit> {
        val id = spotify(-1 + 31)
        planning.pause(id, true, today)
        // Moved to next week, with an end before the payment after it.
        val end = today.plusDays(20); val next = today.plusDays(7)
        planning.saveSubscription(Renewals.settle(item(id).copy(nextDate = next, recurrence = item(id).recurrence.copy(anchor = next)), info(id).copy(endsOn = end), today), info(id).copy(endsOn = end))
        // What runs at every start must not touch it.
        planning.postDueItems(today, Clock.now()); planning.postDueItems(today.plusDays(3), Clock.now())
        item(id).let { assertEquals(next, it.nextDate); assertFalse(it.active) }; assertEquals(end, info(id).endsOn); assertEquals(today, info(id).pausedOn)

        val (r, i) = Renewals.resume(item(id), info(id), today)
        planning.saveSubscription(r, i)
        item(id).let { assertTrue(it.active); assertEquals(next, it.nextDate) }; assertNull(info(id).pausedOn); assertEquals(end, info(id).endsOn); assertEquals(1_000_000, balance())
        // It is among what is coming, so it is on the calendar and in Entries again.
        assertEquals(next, state { s -> s.context.recurring.any { it.name == "Spotify" && it.active } }.pending(31).single().on)
        // It pays on its day, and then it rests until the end without another payment.
        planning.postDueItems(next, Clock.now()); assertEquals(990_000, balance()); assertTrue(item(id).active)
        planning.postDueItems(end, Clock.now()); assertFalse(item(id).active); assertEquals(990_000, balance())
    }

    @Test
    fun oneTapPaysWhatWaits() = runBlocking<Unit> {
        val sub = spotify(3); val together = koin.get<RoomTogetherRepository>(); val payday = koin.get<PaydayRepository>()
        val phone = together.saveInstallment(Installment(name = "Phone", total = 120_00, count = 12, paid = 0, every = Recurrence(Frequency.MONTHLY, 1, today.plusDays(1)), accountId = cash, foreign = Foreign(120_00, "USD")))
        val house = loans.open(Debt(name = "House", balance = 600_000, aprBps = 0, minimum = 200_000, nextDue = today.plusDays(2)), null, Clock.now()).id
        val s = state { it.pending(7).size == 3 }
        assertEquals(listOf("Phone" to 13_000L, "House" to 200_000L, "Spotify" to 10_000L), s.pending(7).map { it.name to it.amount })
        // It was taken off before it was paid, so the total does not move when it is.
        val before = s.context.safe.total
        val done = s.pending(7).map { payday.run(null, listOf(it.step()), "Savings", s, today, Clock.now()) }
        assertEquals(1_000_000L - 223_000, balance()); assertEquals(1, together.installments.first().single { it.id == phone }.paid); assertEquals(400_000L, debt(house).balance); assertEquals(today.plusDays(3).plusMonths(1), item(sub).nextDate)
        assertTrue(ledger.transactions().first().all { it.status == TxStatus.CLEARED })
        val after = state { it.context.safe.input.atHand == 777_000L && it.context.debts.single().balance == 400_000L }
        if (s.context.safe.nextSalary > today.plusDays(3)) assertEquals(before, after.context.safe.total)
        done.reversed().forEach { payday.undo(it) }
        assertEquals(1_000_000, balance()); assertEquals(0, together.installments.first().single().paid); assertEquals(600_000L, debt(house).balance); assertEquals(today.plusDays(3), item(sub).nextDate)
    }

    /** The price is in dollars and follows the rate of the day. The account and the app stay in dinars. */
    @Test
    fun aSubscriptionInDollarsCostsWhatADollarCosts() = runBlocking<Unit> {
        val id = spotify(0).also { planning.saveRecurring(item(it).copy(foreign = Foreign(10_00, "USD"), amount = 13_000)) }
        koin.get<RoomFxRepository>().setManual("USD", "IQD", 1_500 * Fx.SCALE, today)
        assertEquals(15_000L, state { s -> s.context.recurring.any { it.amount == 15_000L } }.context.recurring.single().amount)
        planning.postDueItems(today, Clock.now()); assertEquals(985_000, balance()); assertEquals(Foreign(10_00, "USD"), item(id).foreign)
        assertTrue(state { it.context.recurring.isNotEmpty() }.hikes.isEmpty(), "a rate is no higher price")
    }

    @Test
    fun theAssistantReallyKeepsTheDebt() = runBlocking<Unit> {
        val desk = koin.get<ChangeExecutor>(); val book = Copilot(KnowledgeBase(emptyList())); val q = "make me a debt of 900 USD and take 100 USD monthly for 9 months"
        val s = state { it.balances.isNotEmpty() }
        val plan = assertNotNull(book.commands.read(q, s.context, desk.records(s), null, desk.figures(q, s), desk.entries(q, s)))
        assertTrue(book.commands.direct(plan))
        val batch = desk.apply(plan.changes, emptyList(), s)
        planning.debts().first().single().let { assertEquals(listOf<Any?>("USD", 900_00L, 100_00L, today.plusMonths(1)), listOf(it.currency, it.balance, it.minimum, it.nextDue)) }
        desk.undo(batch); assertTrue(planning.debts().first().isEmpty())
    }

    @Test
    fun draftsStayUntilTheyAreCleared() {
        val d = koin.get<FormDrafts>()
        assertNull(d.read("installment:0")); d.save("installment:0", "{\"a\":1}"); d.save("debt:7", "x")
        assertEquals("{\"a\":1}", d.read("installment:0")); assertEquals(listOf("installment:0"), d.waiting("installment:")); d.clear("installment:0"); assertNull(d.read("installment:0")); assertEquals("x", d.read("debt:7"))
    }
}
