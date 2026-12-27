package app.mizan.budget

import android.app.Application
import androidx.paging.PagingSource
import app.mizan.budget.data.Clock
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.TransactionFilter
import app.mizan.budget.data.toDomain
import app.mizan.budget.ui.MizanNavigation
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxSplit
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import app.mizan.core.math.Weekday
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The list of entries is filtered by the database. Every filter is compared with the same question asked in plain Kotlin. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FilterTest {
    private lateinit var db: MizanDatabase
    private lateinit var ledger: RoomLedgerRepository
    private val first = CalendarDate.of(2026, 11, 1)

    @Before
    fun open() {
        db = inMemoryDatabase()
        ledger = RoomLedgerRepository(db, RoomFxRepository(db) { first }, MutableStateFlow("IQD")) { 1L }
    }

    @After
    fun close() = db.close()

    private suspend fun shown(f: TransactionFilter): List<Transaction> {
        val page = ledger.page(f).load(PagingSource.LoadParams.Refresh(null, 1_000, false))
        return assertIs<PagingSource.LoadResult.Page<Int, app.mizan.budget.data.TransactionWithParts>>(page).data.map { it.toDomain() }
    }

    private fun ask(f: TransactionFilter, right: (Transaction) -> Boolean) = f to right

    @Test
    fun everyFilterFindsExactlyTheRightEntries() = runBlocking<Unit> {
        val accounts = listOf("Cash", "Bank").map { ledger.saveAccount(Account(name = it, type = AccountType.CASH, currency = "IQD")) }
        val vehicle = ledger.saveCategory(Category(name = "Vehicle", kind = CategoryKind.EXPENSE, bucket = Bucket.NEEDS))
        val fuel = ledger.saveCategory(Category(name = "Fuel", kind = CategoryKind.EXPENSE, bucket = Bucket.NEEDS, parentId = vehicle))
        val food = ledger.saveCategory(Category(name = "Food", kind = CategoryKind.EXPENSE, bucket = Bucket.WANTS))
        val salary = ledger.saveCategory(Category(name = "Salary", kind = CategoryKind.INCOME))
        val tag = ledger.saveTag(app.mizan.core.domain.Tag(name = "Trip"))
        val random = Random(7)
        val payees = listOf("Baker", "Fuel stop", "50% off", "Cafe_One", "")
        repeat(160) { i ->
            val income = random.nextInt(6) == 0
            val day = first.plusDays(random.nextInt(60))
            val amount = random.nextLong(2, 90_000)
            val categories = listOf(null, vehicle, fuel, food)
            val split = !income && random.nextInt(4) == 0
            ledger.save(EntryDraft(
                type = if (income) TxType.INCOME else TxType.EXPENSE, accountId = accounts[random.nextInt(2)], amount = amount, date = day,
                utcMillis = day.epochDay * 86_400_000L + random.nextLong(86_400_000L), payee = payees[random.nextInt(payees.size)], note = if (random.nextInt(5) == 0) "with Sara" else "",
                categoryId = if (income) salary else categories[random.nextInt(4)], status = if (random.nextInt(5) == 0) TxStatus.PENDING else TxStatus.CLEARED,
                tagIds = if (random.nextInt(4) == 0) listOf(tag) else emptyList(), scope = if (random.nextInt(4) == 0) TxScope.BUSINESS else TxScope.PERSONAL, taxDeductible = random.nextInt(5) == 0,
                splits = if (split) listOf(TxSplit(categoryId = categories[random.nextInt(4)], amount = 1, note = if (i % 3 == 0) "tyres" else ""), TxSplit(categoryId = food, amount = amount - 1)) else emptyList(),
            ))
        }
        ledger.save(EntryDraft(type = TxType.TRANSFER, accountId = accounts[0], toAccountId = accounts[1], amount = 5_000, date = first, utcMillis = first.epochDay * 86_400_000L))
        val all = ledger.transactions().first()
        val buckets = ledger.categories().first().associate { it.id to it.bucket }
        fun Transaction.under(ids: Set<Long>) = (listOf(categoryId) + splits.map { it.categoryId }).any { it in ids }
        val offset = Clock.offset()
        val november = Period(first, CalendarDate.of(2026, 11, 30))

        val questions = listOf(
            ask(TransactionFilter()) { true },
            ask(TransactionFilter(accountId = accounts[0])) { it.accountId == accounts[0] },
            ask(TransactionFilter(categoryId = vehicle)) { it.under(setOf(vehicle, fuel)) },
            ask(TransactionFilter(categoryId = fuel)) { it.under(setOf(fuel)) },
            ask(TransactionFilter(categoryIds = setOf(vehicle, salary))) { it.under(setOf(vehicle, fuel, salary)) },
            ask(TransactionFilter(categoryIds = setOf(fuel, food), period = november)) { it.under(setOf(fuel, food)) && it.date in november },
            ask(TransactionFilter(type = TxType.EXPENSE)) { it.type == TxType.EXPENSE },
            ask(TransactionFilter(type = TxType.TRANSFER)) { it.type == TxType.TRANSFER },
            ask(TransactionFilter(status = TxStatus.PENDING)) { it.status == TxStatus.PENDING },
            ask(TransactionFilter(period = november)) { it.date in november },
            ask(TransactionFilter(payee = "Baker")) { it.payee == "Baker" },
            ask(TransactionFilter(tagId = tag)) { tag in it.tagIds },
            ask(TransactionFilter(taxOnly = true)) { it.taxDeductible },
            ask(TransactionFilter(scope = TxScope.BUSINESS)) { it.scope == TxScope.BUSINESS },
            ask(TransactionFilter(billsOnly = true)) { it.recurringId != null },
            ask(TransactionFilter(uncategorized = true)) { it.categoryId == null && it.type != TxType.TRANSFER },
            ask(TransactionFilter(bucket = Bucket.WANTS)) { x -> x.type == TxType.EXPENSE && (listOf(x.categoryId) + x.splits.map { it.categoryId }).any { it != null && buckets[it] == Bucket.WANTS } },
            ask(TransactionFilter(text = "sara")) { it.note.contains("sara", true) },
            ask(TransactionFilter(text = "tyres")) { x -> x.splits.any { it.note == "tyres" } },
            // These two characters mean something else to a database.
            ask(TransactionFilter(text = "%")) { "%" in it.payee },
            ask(TransactionFilter(text = "e_o")) { it.payee.contains("e_o", true) },
            ask(TransactionFilter(text = "\\")) { false },
        ) + Weekday.entries.map { d -> ask(TransactionFilter(weekday = d)) { x -> x.date.weekday == d } } +
            (0..7).map { h -> ask(TransactionFilter(hours = h)) { x -> Math.floorMod((x.utcMillis + offset) / 10_800_000L, 8) == h } }

        for ((filter, right) in questions) {
            val wanted = all.filter(right)
            val found = shown(filter)
            assertEquals(wanted.map { it.id }.toSet(), found.map { it.id }.toSet(), "$filter")
            assertEquals(found.map { it.date }.sortedDescending(), found.map { it.date }, "newest first: $filter")
            // A chart or a pinned chip opens the list through a route, so nothing may get lost on the way.
            assertEquals(filter, MizanNavigation.filterFrom(MizanNavigation.routeFor(filter)), "route of $filter")
        }
        assertTrue(all.size > 150)
    }
}
