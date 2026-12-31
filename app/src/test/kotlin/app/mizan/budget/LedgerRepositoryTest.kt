package app.mizan.budget

import app.mizan.budget.data.RoomBucketRepository
import android.app.Application
import android.database.sqlite.SQLiteException
import app.mizan.budget.data.EntryExtras
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.core.data.BulkEdit
import app.mizan.core.data.LedgerException
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountBalance
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.Iou
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Tag
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxSplit
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.Allocation
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Fx
import app.mizan.core.math.Recurrence
import app.mizan.core.math.RolloverMode
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LedgerRepositoryTest {
    private val day = CalendarDate.of(2026, 12, 20)
    private val noon = Instant.parse("2026-12-20T12:00:00Z").toEpochMilli()
    private val base = MutableStateFlow("IQD")
    private var tick = 1_000L
    private lateinit var db: MizanDatabase
    private lateinit var fx: RoomFxRepository
    private lateinit var ledger: RoomLedgerRepository
    private lateinit var planning: RoomPlanningRepository

    @Before
    fun open() {
        db = inMemoryDatabase()
        fx = RoomFxRepository(db) { day }
        ledger = RoomLedgerRepository(db, fx, base) { ++tick }
        planning = RoomPlanningRepository(db, ledger, fx)
    }

    @After
    fun close() = db.close()

    private suspend fun account(name: String, currency: String = "IQD", opening: Long = 0): Long =
        ledger.saveAccount(Account(name = name, type = AccountType.CASH, currency = currency, openingBalance = opening))

    private suspend fun category(name: String): Long = ledger.saveCategory(Category(name = name, kind = CategoryKind.EXPENSE))

    private fun draft(account: Long, amount: Long, type: TxType = TxType.EXPENSE) =
        EntryDraft(type = type, accountId = account, amount = amount, date = day, utcMillis = noon)

    private fun transfer(from: Long, to: Long, amount: Long) = draft(from, amount, TxType.TRANSFER).copy(toAccountId = to)

    private suspend fun balance(id: Long): AccountBalance = ledger.balances().first().first { it.account.id == id }
    private suspend fun entries(): List<Transaction> = ledger.transactions().first()
    private suspend fun entry(id: Long): Transaction = assertNotNull(ledger.transaction(id))
    private fun rate(text: String): Long = Fx.parseRate(text)!!
    private fun execute(sql: String) = db.openHelper.writableDatabase.execSQL(sql)

    @Test
    fun amountsAreSignedAndPendingOnlyCountsAsProjected() = runBlocking<Unit> {
        val cash = account("Cash", opening = 100_000)
        val income = ledger.save(draft(cash, 50_000, TxType.INCOME))
        val expense = ledger.save(draft(cash, 20_000))
        ledger.save(draft(cash, 5_000).copy(status = TxStatus.PENDING))

        assertEquals(50_000, entry(income).amount)
        assertEquals(-20_000, entry(expense).amount)
        assertEquals(130_000, balance(cash).current)
        assertEquals(125_000, balance(cash).projected)
        assertEquals(130_000, balance(cash).base)
    }

    @Test
    fun aZeroAmountIsRejected() = runBlocking<Unit> {
        val cash = account("Cash")
        assertFailsWith<LedgerException> { ledger.save(draft(cash, 0)) }
        assertTrue(entries().isEmpty())
    }

    @Test
    fun aTransferWritesTwoMatchingLegs() = runBlocking<Unit> {
        val cash = account("Cash", opening = 100_000)
        val bank = account("Bank")
        ledger.save(transfer(cash, bank, 30_000))

        val legs = entries().sortedBy { it.amount }
        assertEquals(listOf(cash to -30_000L, bank to 30_000L), legs.map { it.accountId to it.amount })
        assertNotNull(legs[0].transferGroup)
        assertEquals(legs[0].transferGroup, legs[1].transferGroup)
        assertEquals(70_000, balance(cash).current)
        assertEquals(30_000, balance(bank).current)
    }

    @Test
    fun editingEitherSideOfATransferUpdatesBoth() = runBlocking<Unit> {
        val cash = account("Cash")
        val bank = account("Bank")
        val out = ledger.save(transfer(cash, bank, 30_000))
        val incoming = entries().first { it.id != out }.id

        ledger.save(transfer(cash, bank, 45_000).copy(id = out))
        assertEquals(-45_000, entry(out).amount)
        assertEquals(45_000, entry(incoming).amount)

        val later = day.plusDays(1)
        assertEquals(incoming, ledger.save(transfer(cash, bank, 60_000).copy(id = incoming, date = later)))
        assertEquals(-60_000, entry(out).amount)
        assertEquals(60_000, entry(incoming).amount)
        assertEquals(listOf(later, later), entries().map { it.date })
        assertEquals(2, entries().size)
    }

    @Test
    fun trashingOrRestoringOneSideOfATransferMovesBoth() = runBlocking<Unit> {
        val cash = account("Cash", opening = 100_000)
        val bank = account("Bank")
        val out = ledger.save(transfer(cash, bank, 30_000))
        val incoming = entries().first { it.id != out }.id

        assertEquals(setOf(out, incoming), ledger.trashTransactions(setOf(incoming)))
        assertTrue(entries().isEmpty())
        assertEquals(100_000, balance(cash).current)
        assertEquals(1, ledger.trash().first().size)

        ledger.restoreTransactions(setOf(out))
        assertEquals(setOf(out, incoming), entries().map { it.id }.toSet())
        assertEquals(30_000, balance(bank).current)
    }

    @Test
    fun aTransferCannotBecomeAnExpense() = runBlocking<Unit> {
        val cash = account("Cash")
        val id = ledger.save(transfer(cash, account("Bank"), 1_000))
        assertFailsWith<LedgerException> { ledger.save(draft(cash, 1_000).copy(id = id)) }
        assertEquals(2, entries().size)
    }

    @Test
    fun aFailedSaveLeavesNothingBehind() = runBlocking<Unit> {
        val cash = account("Cash")
        val euro = account("Euro", "EUR")

        assertFailsWith<LedgerException> { ledger.save(transfer(cash, 999, 1_000)) }
        assertFailsWith<LedgerException> { ledger.save(draft(cash, 1_000).copy(splits = listOf(TxSplit(categoryId = null, amount = 999)))) }
        // Here the first leg is already written when the second one fails, because no euro rate exists.
        assertFailsWith<LedgerException> { ledger.save(transfer(cash, euro, 1_000).copy(toAmount = 100)) }
        // Here the entry is already written when the unknown tag is refused.
        assertFailsWith<SQLiteException> { ledger.save(draft(cash, 1_000).copy(tagIds = listOf(999))) }
        assertFailsWith<LedgerException> { ledger.saveAll(listOf(draft(cash, 1_000), draft(cash, 0))) }

        assertTrue(db.ledger().allRaw().isEmpty())
        assertTrue(db.ledger().allSplits().isEmpty())
    }

    @Test
    fun splitsMustAddUpToTheFullAmount() = runBlocking<Unit> {
        val cash = account("Cash")
        val food = category("Food")
        val home = category("Home")
        fun parts(a: Long, b: Long) = draft(cash, 10_000).copy(splits = listOf(TxSplit(categoryId = food, amount = a), TxSplit(categoryId = home, amount = b, note = "soap")))

        assertEquals("The split parts must add up to the full amount.", assertFailsWith<LedgerException> { ledger.save(parts(7_000, 2_999)) }.key)
        assertEquals("Every split part needs an amount above zero.", assertFailsWith<LedgerException> { ledger.save(parts(10_000, 0)) }.key)

        val id = ledger.save(parts(7_000, 3_000))
        assertEquals(listOf(food to 7_000L, home to 3_000L), entry(id).splits.map { it.categoryId to it.amount })

        ledger.save(parts(4_000, 6_000).copy(id = id))
        assertEquals(listOf(4_000L, 6_000L), entry(id).splits.map { it.amount })
        assertEquals(2, db.ledger().allSplits().size)
    }

    @Test
    fun theExchangeRateStaysLockedOnTheEntry() = runBlocking<Unit> {
        val dollars = account("Dollars", "USD")
        fx.setManual("USD", "IQD", rate("1310"), day)
        val first = ledger.save(draft(dollars, 10_00))
        assertEquals(-13_100, entry(first).baseAmount)
        assertEquals(rate("1310"), entry(first).fxRateNanos)

        fx.setManual("USD", "IQD", rate("1400"), day)
        assertEquals(-13_100, entry(first).baseAmount)
        ledger.save(draft(dollars, 20_00).copy(id = first))
        assertEquals(-26_200, entry(first).baseAmount)

        assertEquals(-14_000, entry(ledger.save(draft(dollars, 10_00))).baseAmount)
        assertEquals(-15_000, entry(ledger.save(draft(dollars, 10_00).copy(fxRateNanos = rate("1500")))).baseAmount)
        assertEquals(-56_000, balance(dollars).base)
    }

    @Test
    fun aMissingRateIsExplained() = runBlocking<Unit> {
        val euro = account("Euro", "EUR", opening = 50_00)
        val e = assertFailsWith<LedgerException> { ledger.save(draft(euro, 1_00)) }
        assertEquals("Add an exchange rate for this currency first.", e.key)
        // An entry needs a real rate. A total takes one that is about right rather than leaving the account out.
        assertTrue(balance(euro).base > 0)
    }

    @Test
    fun aCrossCurrencyTransferConvertsTheReceivedAmount() = runBlocking<Unit> {
        val dollars = account("Dollars", "USD", opening = 500_00)
        val cash = account("Cash")
        fx.setManual("USD", "IQD", rate("1310"), day)

        ledger.save(transfer(dollars, cash, 100_00))
        assertEquals(400_00, balance(dollars).current)
        assertEquals(131_000, balance(cash).current)
        assertEquals(listOf(-131_000L, 131_000L), entries().map { it.baseAmount }.sorted())

        ledger.save(transfer(dollars, cash, 100_00).copy(toAmount = 129_500))
        assertEquals(260_500, balance(cash).current)
        assertTrue(ledger.checkIntegrity().clean)
    }

    @Test
    fun theAuditLogKeepsTheOldAndTheNewAmount() = runBlocking<Unit> {
        val cash = account("Cash")
        val id = ledger.save(draft(cash, 12_000).copy(payee = "Baker"))
        assertTrue(ledger.history(id).first().isEmpty())

        ledger.save(draft(cash, 15_000).copy(id = id, payee = "Baker"))
        val change = ledger.history(id).first().single()
        assertEquals("amount", change.field)
        assertEquals("-12000 IQD", change.before)
        assertEquals("-15000 IQD", change.after)
    }

    @Test
    fun aBulkEditCanBeUndoneExactly() = runBlocking<Unit> {
        val cash = account("Cash")
        val food = category("Food")
        val home = category("Home")
        val old = ledger.saveTag(Tag(name = "old"))
        val new = ledger.saveTag(Tag(name = "new"))
        val a = ledger.save(draft(cash, 1_000).copy(categoryId = food, tagIds = listOf(old)))
        val b = ledger.save(draft(cash, 2_000))
        val original = entries().associateBy { it.id }

        val previous = ledger.bulkEdit(setOf(a, b), BulkEdit(categoryId = home, addTagId = new, date = day.plusDays(-2), status = TxStatus.PENDING))
        for (x in entries()) {
            assertEquals(home, x.categoryId)
            assertEquals(day.plusDays(-2), x.date)
            assertEquals(noon - 2 * 86_400_000L, x.utcMillis)
            assertEquals(TxStatus.PENDING, x.status)
            assertTrue(new in x.tagIds)
        }

        ledger.restoreState(previous)
        assertEquals(original, entries().associateBy { it.id })
    }

    @Test
    fun aBulkEditKeepsBothSidesOfATransferTogether() = runBlocking<Unit> {
        val id = ledger.save(transfer(account("Cash"), account("Bank"), 1_000))
        ledger.bulkEdit(setOf(id), BulkEdit(date = day.plusDays(3), status = TxStatus.PENDING))
        assertEquals(listOf(day.plusDays(3), day.plusDays(3)), entries().map { it.date })
        assertTrue(entries().all { it.status == TxStatus.PENDING })
    }

    @Test
    fun aBulkMoveToAnotherCurrencyChangesNothing() = runBlocking<Unit> {
        val cash = account("Cash")
        val dollars = account("Dollars", "USD")
        val id = ledger.save(draft(cash, 1_000))
        assertFailsWith<LedgerException> { ledger.bulkEdit(setOf(id), BulkEdit(accountId = dollars, status = TxStatus.PENDING)) }
        assertEquals(cash, entry(id).accountId)
        assertEquals(TxStatus.CLEARED, entry(id).status)
    }

    @Test
    fun importedEntriesAreRecognisedByTheirFingerprint() = runBlocking<Unit> {
        val cash = account("Cash")
        val id = ledger.save(draft(cash, 1_000).copy(fingerprint = "row-7", source = TxSource.IMPORT))
        assertEquals(setOf("row-7"), ledger.knownFingerprints(List(1_200) { "row-$it" }))

        assertFailsWith<SQLiteException> { ledger.save(draft(cash, 1_000).copy(fingerprint = "row-7")) }
        assertEquals(1, entries().size)

        // A deleted import must not come back with the next one.
        ledger.trashTransactions(setOf(id))
        assertEquals(setOf("row-7"), ledger.knownFingerprints(listOf("row-7", "row-8")))
    }

    @Test
    fun reconcileAddsTheExactDifference() = runBlocking<Unit> {
        val cash = account("Cash", opening = 100_000)
        ledger.save(draft(cash, 30_000))
        ledger.save(draft(cash, 5_000).copy(status = TxStatus.PENDING))

        val adjustment = entry(assertNotNull(ledger.reconcile(cash, 68_500, day)))
        assertEquals(-1_500, adjustment.amount)
        assertEquals(TxType.ADJUSTMENT, adjustment.type)
        assertEquals(TxSource.RECONCILE, adjustment.source)
        assertTrue(adjustment.excludeFromStats)
        assertEquals(68_500, balance(cash).current)
        assertNull(ledger.reconcile(cash, 68_500, day))
    }

    @Test
    fun theIntegrityCheckFindsDamage() = runBlocking<Unit> {
        val cash = account("Cash", opening = 100_000)
        val bank = account("Bank")
        ledger.save(transfer(cash, bank, 30_000))
        ledger.save(draft(cash, 10_000).copy(splits = listOf(TxSplit(categoryId = null, amount = 4_000), TxSplit(categoryId = null, amount = 6_000))))

        val healthy = ledger.checkIntegrity()
        assertTrue(healthy.clean)
        assertEquals(2, healthy.accountsChecked)
        assertEquals(3, healthy.transactionsChecked)

        execute("UPDATE transactions SET amount = amount + 1 WHERE type = 'TRANSFER' AND amount > 0")
        assertEquals(1, ledger.checkIntegrity().brokenTransfers)
        execute("UPDATE splits SET amount = amount + 1 WHERE amount = 4000")
        val damaged = ledger.checkIntegrity()
        assertFalse(damaged.clean)
        assertEquals(1, damaged.brokenSplits)
        assertEquals(0, damaged.balanceMismatches)
    }

    @Test
    fun aTrashedAccountTakesItsTransfersAlongAndBringsThemBack() = runBlocking<Unit> {
        val cash = account("Cash", opening = 100_000)
        val bank = account("Bank", opening = 10_000)
        ledger.save(transfer(cash, bank, 30_000))
        ledger.save(draft(cash, 1_000))
        val kept = ledger.save(draft(bank, 2_000))
        val alreadyGone = ledger.save(draft(cash, 7_000))
        ledger.trashTransactions(setOf(alreadyGone))
        val before = entries().map { it.id }.toSet()

        ledger.moveToTrash(TrashKind.ACCOUNT, cash)
        assertEquals(listOf(bank), ledger.accounts().first().map { it.id })
        assertEquals(listOf(kept), entries().map { it.id })
        assertEquals(8_000, balance(bank).current)
        assertTrue(ledger.checkIntegrity().clean)

        ledger.restore(ledger.trash().first().first { it.kind == TrashKind.ACCOUNT && it.id == cash })
        assertEquals(before, entries().map { it.id }.toSet())
        assertEquals(69_000, balance(cash).current)
        assertEquals(38_000, balance(bank).current)
        assertTrue(ledger.checkIntegrity().clean)
    }

    @Test
    fun purgingRemovesOnlyOldTrash() = runBlocking<Unit> {
        val cash = account("Cash")
        val bank = account("Bank")
        val split = ledger.save(draft(cash, 10).copy(splits = listOf(TxSplit(categoryId = null, amount = 4), TxSplit(categoryId = null, amount = 6))))
        val moved = ledger.save(transfer(cash, bank, 500))
        val kept = ledger.save(draft(cash, 1_000))
        ledger.trashTransactions(setOf(split, moved))

        assertEquals(0, ledger.purgeTrash(0))
        assertEquals(3, ledger.purgeTrash(Long.MAX_VALUE))
        assertEquals(listOf(kept), db.ledger().allRaw().map { it.id })
        assertTrue(db.ledger().allSplits().isEmpty())

        ledger.moveToTrash(TrashKind.ACCOUNT, cash)
        assertEquals(2, ledger.purgeTrash(Long.MAX_VALUE))
        assertEquals(listOf(bank), ledger.accounts().first().map { it.id })
        assertTrue(ledger.trash().first().isEmpty())
    }

    @Test
    fun dueItemsCatchUpWithoutDriftingFromTheMonthEnd() = runBlocking<Unit> {
        val cash = account("Cash")
        val start = CalendarDate.of(2026, 1, 31)
        val today = CalendarDate.of(2026, 4, 30)
        suspend fun bill(name: String, autoPost: Boolean) = planning.saveRecurring(
            RecurringItem(name = name, type = TxType.EXPENSE, amount = 9_000, accountId = cash, recurrence = Recurrence(Frequency.MONTHLY, 1, start), nextDate = start, autoPost = autoPost),
        )
        bill("Rent", autoPost = true)
        bill("Gym", autoPost = false)

        assertEquals(8, planning.postDueItems(today, noon))
        val expected = listOf("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30").map(CalendarDate::parse)
        val (rent, gym) = entries().sortedBy { it.date }.partition { it.payee == "Rent" }
        assertEquals(expected, rent.map { it.date })
        assertEquals(expected, gym.map { it.date })
        assertTrue(rent.all { it.status == TxStatus.CLEARED && it.source == TxSource.RECURRING && it.recurringId != null })
        assertTrue(gym.all { it.status == TxStatus.PENDING })
        assertEquals(noon - 89 * 86_400_000L, rent.first().utcMillis)

        assertTrue(planning.recurring().first().all { it.active && it.nextDate == CalendarDate.of(2026, 5, 31) })
        assertEquals(0, planning.postDueItems(today, noon))
    }

    @Test
    fun oneBrokenBillDoesNotBlockTheOthers() = runBlocking<Unit> {
        val cash = account("Cash")
        val euro = account("Euro", "EUR")
        val once = Recurrence(Frequency.MONTHLY, 1, day, until = day)
        planning.saveRecurring(RecurringItem(name = "Hosting", type = TxType.EXPENSE, amount = 5_00, accountId = euro, recurrence = once, nextDate = day, autoPost = true))
        planning.saveRecurring(RecurringItem(name = "Rent", type = TxType.EXPENSE, amount = 9_000, accountId = cash, recurrence = once, nextDate = day, autoPost = true))

        assertEquals(1, planning.postDueItems(day, noon))
        assertEquals("Rent", entries().single().payee)
        val items = planning.recurring().first().associateBy { it.name }
        assertTrue(items.getValue("Hosting").active)
        assertFalse(items.getValue("Rent").active)
    }

    @Test
    fun rebaseExpressesTheHistoryInTheNewCurrency() = runBlocking<Unit> {
        val cash = account("Cash")
        val dollars = account("Dollars", "USD")
        fx.setManual("USD", "IQD", rate("1310"), day)
        val spent = ledger.save(draft(cash, 131_000))
        val earned = ledger.save(draft(dollars, 10_00, TxType.INCOME))

        ledger.rebase("USD")
        assertEquals(-100_00, entry(spent).baseAmount)
        assertEquals(10_00, entry(earned).baseAmount)
        assertEquals(Fx.SCALE, entry(earned).fxRateNanos)
        assertTrue(entries().all { it.baseCurrency == "USD" })
        assertEquals(-131_000, entry(spent).amount)

        val before = entries()
        assertFailsWith<LedgerException> { ledger.rebase("EUR") }
        assertEquals(before, entries())
    }

    @Test
    fun theLocalDateDoesNotFollowTheUtcInstant() = runBlocking<Unit> {
        val cash = account("Cash")
        // Half past one at night in Baghdad is still the evening before in UTC.
        val instant = Instant.parse("2026-12-19T22:30:00Z").toEpochMilli()
        val id = ledger.save(draft(cash, 1_000).copy(utcMillis = instant))

        assertEquals(day, entry(id).date)
        assertEquals(instant, entry(id).utcMillis)
        db.openHelper.readableDatabase.query("SELECT date, utcMillis FROM transactions").use { c ->
            c.moveToFirst()
            assertEquals("2026-12-20", c.getString(0))
            assertEquals(instant, c.getLong(1))
        }
    }

    @Test
    fun changingTheMainCurrencyConvertsPlansToo() = runBlocking<Unit> {
        fx.setManual("USD", "IQD", rate("1310"), day)
        val budget = planning.saveBudget(Budget(name = "Food", categoryIds = emptyList(), limit = 262_000, startDate = day))
        planning.saveGoal(Goal(name = "Fund", kind = GoalKind.SAVINGS, target = 1_310_000, saved = 131_000, monthly = 13_100))
        planning.saveDebt(Debt(name = "Loan", balance = 655_000, aprBps = 0, minimum = 65_500))

        ledger.rebase("USD")
        assertEquals(200_00, planning.budgets().first().single { it.id == budget }.limit)
        assertEquals(listOf(1_000_00L, 100_00L, 10_00L), planning.goals().first().single().let { listOf(it.target, it.saved, it.monthly) })
        assertEquals(500_00L to 50_00L, planning.debts().first().single().let { it.balance to it.minimum })
        // A debt that comes down keeps the height it came from, and one that grows starts from there.
        val loan = planning.debts().first().single()
        planning.saveDebt(loan.copy(balance = 200_00))
        assertEquals(500_00L to 6_000L, planning.debts().first().single().let { it.original to it.paidBps })
        planning.saveDebt(planning.debts().first().single().copy(balance = 800_00))
        assertEquals(800_00L to 0L, planning.debts().first().single().let { it.original to it.paidBps })
    }

    @Test
    fun aTrashedAccountTakesNoNewEntries() = runBlocking<Unit> {
        val cash = account("Cash")
        val old = account("Old")
        val move = ledger.save(transfer(cash, old, 1_000))
        ledger.moveToTrash(TrashKind.ACCOUNT, old)

        assertFailsWith<LedgerException> { ledger.save(draft(old, 500)) }
        assertFailsWith<LedgerException> { ledger.save(transfer(cash, old, 500)) }
        assertFailsWith<LedgerException> { ledger.restoreTransactions(setOf(move)) }
        assertTrue(ledger.checkIntegrity().clean)
    }

    @Test
    fun billsPostOnceWhenTwoRunsStartTogether() = runBlocking<Unit> {
        val cash = account("Cash")
        planning.saveRecurring(RecurringItem(name = "Rent", type = TxType.EXPENSE, amount = 1_000, accountId = cash, recurrence = Recurrence(Frequency.MONTHLY, 1, day), nextDate = day))
        val posted = (1..4).map { async(Dispatchers.Default) { planning.postDueItems(day, noon) } }.awaitAll()

        assertEquals(1, posted.sum())
        assertEquals(1, entries().size)
    }

    @Test
    fun aTypedRateIsAlwaysForOneUnitOfTheForeignCurrency() = runBlocking<Unit> {
        fx.setManual("USD", "IQD", rate("1300"), day)
        val dinar = account("Cash", opening = 5_000_000)
        val dollar = account("Dollars", "USD", opening = 1_000_00)
        ledger.save(transfer(dinar, dollar, 1_500_000).copy(fxRateNanos = rate("1500")))
        assertEquals(2_000_00, balance(dollar).current)
        ledger.save(transfer(dollar, dinar, 100_00).copy(fxRateNanos = rate("1450")))
        assertEquals(3_645_000, balance(dinar).current)
        assertEquals(0L, entries().groupBy { it.transferGroup }.values.sumOf { legs -> legs.sumOf { it.baseAmount } })
    }

    @Test
    fun anEntryIsStoredWithEverythingThatBelongsToItOrNotAtAll() = runBlocking<Unit> {
        val cash = account("Cash", opening = 100_000)
        val food = category("Food"); val fuel = category("Fuel")
        val share = Iou(person = "Sara", amount = 5_000, currency = "IQD", date = day)
        val broken = EntryExtras(listOf(share), listOf(Receipt(transactionId = null, fileName = "a.jpg", createdAt = 1)), moves = listOf(Allocation(999, day, 5)))
        assertFailsWith<Exception> { ledger.saveEntry(draft(cash, 10_000), broken) }
        assertTrue(entries().isEmpty() && planning.ious().first().isEmpty() && planning.receipts(null).first().isEmpty())

        val id = ledger.saveEntry(draft(cash, 10_000).copy(categoryId = food), EntryExtras(listOf(share), moves = listOf(Allocation(food, day, 5, 3), Allocation(fuel, day, 5, -3))))
        assertEquals(1, planning.ious().first().size); assertEquals(2, db.modules().allAllocations().size)
        ledger.trashTransactions(setOf(id)); assertTrue(planning.ious().first().isEmpty(), "a share is hidden with its entry")
        ledger.restoreTransactions(setOf(id)); assertEquals(1, planning.ious().first().size)
        ledger.saveEntry(draft(cash, 9_000).copy(id = id), EntryExtras(listOf(share.copy(person = "Omar", amount = 4_500)))); assertEquals("Omar", planning.ious().first().single().person)
        ledger.settle(planning.ious().first().single(), draft(cash, 4_500, TxType.INCOME).copy(excludeFromStats = true), day)
        ledger.saveEntry(draft(cash, 8_000).copy(id = id), EntryExtras(emptyList())); assertEquals(1, planning.ious().first().size, "a paid share is history")
        ledger.trashTransactions(setOf(id)); ledger.purgeTrash(Long.MAX_VALUE); assertTrue(planning.ious().first().isEmpty())
    }

    private suspend fun goal(id: Long) = planning.goals().first().first { it.id == id }
    private suspend fun limits() = planning.budgets().first().associate { it.categoryIds.single() to it.limit }

    @Test
    fun puttingMoneyInSavingsMovesItAndFillsTheGoal() = runBlocking<Unit> {
        val cash = account("Cash", opening = 500_000)
        // Nothing to save into yet: the first time opens a savings account.
        val first = planning.putInSavings(draft(cash, 100_000), null, 100_000, "Savings")
        val box = assertNotNull(first.newAccountId)
        assertEquals(400_000L to 100_000L, balance(cash).current to balance(box).current)
        assertTrue(balance(box).account.savings)
        val trip = planning.startGoal(" Trip ", 1_000_000, "IQD", "Savings")
        assertEquals("Trip" to box, goal(trip).name to goal(trip).accountId)

        val saved = planning.putInSavings(draft(cash, 150_000), trip, 150_000, "Savings")
        assertEquals(250_000L to 250_000L, balance(cash).current to balance(box).current)
        assertEquals(150_000L, goal(trip).saved)
        // The goal follows its transfer, whatever is done to it.
        val id = assertNotNull(saved.transactionId)
        ledger.save(transfer(cash, box, 120_000).copy(id = id, date = day.plusDays(-1)))
        assertEquals(120_000L, goal(trip).saved)
        assertEquals(day.plusDays(-1), db.planning().linkedContributions().single().date)
        planning.undoSavings(saved)
        assertEquals(0L to 400_000L, goal(trip).saved to balance(cash).current)
        ledger.restoreTransactions(setOf(id))
        assertEquals(120_000L, goal(trip).saved)
        ledger.moveToTrash(TrashKind.ACCOUNT, box)
        assertEquals(0L, goal(trip).saved)
        ledger.restore(ledger.trash().first().first { it.kind == TrashKind.ACCOUNT })
        assertEquals(120_000L, goal(trip).saved)
        assertTrue(ledger.checkIntegrity().clean)
    }

    @Test
    fun aGoalWithoutAnAccountOnlyKeepsTheMark() = runBlocking<Unit> {
        val cash = account("Cash", opening = 500_000)
        val car = planning.saveGoal(Goal(name = "Car", kind = GoalKind.SAVINGS, target = 900_000))
        val saved = planning.putInSavings(draft(cash, 70_000), car, 70_000, "Savings")
        assertEquals(70_000L to 500_000L, goal(car).saved to balance(cash).current)
        planning.undoSavings(saved)
        assertEquals(0L, goal(car).saved)
        assertTrue(db.planning().allContributions().isEmpty())
        assertFailsWith<LedgerException> { planning.putInSavings(draft(cash, 1), 99, 1, "Savings") }
        assertFailsWith<LedgerException> { planning.putInSavings(draft(cash, 0), car, 0, "Savings") }
    }

    @Test
    fun allLimitsAreSavedInOneStepAndTakenBackInOne() = runBlocking<Unit> {
        val food = category("Food"); val rent = category("Rent"); val fun_ = category("Fun")
        planning.saveBudget(Budget(name = "Food", categoryIds = listOf(food), limit = 100, startDate = day))
        planning.saveBudget(Budget(name = "Fun", categoryIds = listOf(fun_), limit = 50, startDate = day))
        planning.saveBudget(Budget(name = "Both", categoryIds = listOf(food, fun_), limit = 9, startDate = day))
        fun own(l: List<Budget>) = l.filter { it.categoryIds.size == 1 }.associate { it.categoryIds.single() to it.limit }
        val before = planning.setLimits(mapOf(food to 120, rent to 400, fun_ to 0), day)
        assertEquals(mapOf(food to 120L, rent to 400L), own(planning.budgets().first()))
        planning.undoLimits(before)
        assertEquals(mapOf(food to 100L, fun_ to 50L), own(planning.budgets().first()))
        assertEquals(3, planning.budgets().first().size)
        assertFailsWith<LedgerException> { planning.setLimits(mapOf(food to 5, rent to -1), day) }
        assertEquals(100L, own(planning.budgets().first())[food])
        assertFalse(planning.setLimits(mapOf(food to 100), day).changed)
    }

    @Test
    fun aLimitCanBeAShareOfTheIncome() = runBlocking<Unit> {
        val food = category("Food"); val rent = category("Rent")
        fun parts() = runBlocking { planning.budgets().first() }.associate { it.categoryIds.single() to (it.limit to it.shareBps) }
        planning.setLimits(mapOf(food to 270, rent to 400), day, shares = mapOf(food to 1_800L))
        assertEquals(mapOf(food to (270L to 1_800L), rent to (400L to null)), parts())
        // A fixed amount takes the share away again, and undo brings it back.
        val before = planning.setLimits(mapOf(food to 300), day)
        assertEquals(300L to null, parts()[food])
        planning.undoLimits(before)
        assertEquals(270L to 1_800L, parts()[food])
        // Without any income yet a share is worth nothing, and is kept all the same.
        planning.setLimits(emptyMap(), day, savings = 0, savingsShare = 1_500)
        val aside = ledger.categories().first().single { it.name == "Savings" }
        assertEquals(0L to 1_500L, parts()[aside.id])
        planning.setLimits(emptyMap(), day, savings = 0)
        assertFalse(aside.id in parts())
        for (wrong in listOf(0L, -5L, 10_001L)) assertFailsWith<LedgerException> { planning.setLimits(mapOf(food to 5), day, shares = mapOf(food to wrong)) }
        assertEquals(270L to 1_800L, parts()[food])
    }

    @Test
    fun accountsKeepTheOrderTheyAreGiven() = runBlocking<Unit> {
        val a = account("A"); val b = account("B"); val c = account("C")
        assertEquals(listOf(a, b, c), ledger.accounts().first().map { it.id })
        ledger.orderAccounts(listOf(c, a, b))
        assertEquals(listOf(c, a, b), ledger.accounts().first().map { it.id })
        // A new one goes to the end, and editing an old one leaves it in its place.
        val d = account("D")
        ledger.saveAccount(ledger.accounts().first().first { it.id == a }.copy(name = "A2"))
        assertEquals(listOf(c, a, b, d), ledger.accounts().first().map { it.id })
    }

    @Test
    fun aCategoryAndItsLimitAreOneStep() = runBlocking<Unit> {
        val id = planning.saveCategory(Category(name = "Transportation", kind = CategoryKind.EXPENSE), 90_000, RolloverMode.UNUSED_ONLY, day)
        assertEquals(mapOf(id to 90_000L), limits())
        val c = ledger.categories().first().single()
        planning.saveCategory(c.copy(name = "Getting around"), 80_000, RolloverMode.NONE, day)
        assertEquals(listOf("Getting around" to 80_000L), planning.budgets().first().map { it.name to it.limit })
        planning.saveCategory(c.copy(name = "Getting around"), 0, RolloverMode.NONE, day)
        assertTrue(planning.budgets().first().isEmpty())
        assertFailsWith<LedgerException> { planning.saveCategory(Category(name = " ", kind = CategoryKind.EXPENSE), 5, RolloverMode.NONE, day) }
        assertTrue(planning.budgets().first().isEmpty())
    }

    @Test
    fun everyKindOfRecordKeepsItsNote() = runBlocking<Unit> {
        val cash = account("Cash", opening = 1_000_000); val bank = account("Bank"); val food = category("Food"); val sweets = category("Sweets")
        // Income, a transfer (both sides), a correction, and the parts of a split entry.
        val salary = ledger.save(draft(cash, 500_000, TxType.INCOME).copy(note = "with bonus"))
        val moved = ledger.save(transfer(cash, bank, 50_000).copy(note = "for the rent"))
        val fixed = assertNotNull(ledger.reconcile(cash, 1_400_000, day, "coins under the sofa"))
        val split = ledger.save(draft(cash, 9_000).copy(splits = listOf(TxSplit(categoryId = food, amount = 6_000, note = "bread"), TxSplit(categoryId = sweets, amount = 3_000))))
        assertEquals(listOf("with bonus", "for the rent", "coins under the sofa"), listOf(salary, moved, fixed).map { entry(it).note })
        ledger.setNote(moved, "  for the deposit ")
        assertEquals(listOf("for the deposit", "for the deposit"), entries().filter { it.type == TxType.TRANSFER }.map { it.note })
        ledger.setSplitNote(entry(split).splits.first { it.categoryId == sweets }.id, "cake")
        assertEquals(setOf("bread", "cake"), entry(split).splits.map { it.note }.toSet())
        // A bill hands its note to every entry it makes.
        planning.saveRecurring(RecurringItem(name = "Rent", type = TxType.EXPENSE, amount = 1_000, accountId = cash, recurrence = Recurrence(Frequency.MONTHLY, 1, day), nextDate = day, note = "third floor"))
        assertEquals(1, planning.postDueItems(day, noon))
        assertEquals("third floor", entries().first { it.payee == "Rent" }.note)
        // Money for a goal, and its note changed later.
        val goal = planning.saveGoal(Goal(name = "Trip", kind = GoalKind.SAVINGS, target = 100_000))
        planning.contribute(goal, 5_000, day, "first step")
        val row = RoomBucketRepository(db).goalContributions().first().single()
        assertEquals("first step", row.note)
        planning.noteOnContribution(row.id, "from grandma")
        assertEquals("from grandma", RoomBucketRepository(db).goalContributions().first().single().note)
    }
}
