package app.mizan.core.domain

import app.mizan.core.math.CalendarDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShortcutsTest {
    private val hour = 3_600_000L
    /** Baghdad, so that local noon and UTC noon are not the same thing. */
    private val offset = 3 * hour
    /** A Monday. */
    private val today = CalendarDate.parse("2026-12-28")
    private fun at(d: CalendarDate, h: Int, minute: Int = 0) = d.epochDay * 24 * hour + h * hour + minute * 60_000L - offset
    private val cash = Account(1, "Cash", AccountType.CASH, "IQD")
    private val savings = Account(2, "Savings", AccountType.SAVINGS, "IQD")
    private val closed = Account(3, "Old card", AccountType.CARD, "IQD", archived = true)
    private val accounts = listOf(cash, savings, closed)
    private val dining = Category(10, name = "Dining", kind = CategoryKind.EXPENSE)
    private val coffee = Category(11, name = "Coffee", kind = CategoryKind.EXPENSE)
    private val categories = listOf(dining, coffee)
    private var next = 1L

    private fun buy(ago: Int, h: Int, payee: String, amount: Long, category: Long? = 10, account: Long = 1, note: String = "", type: TxType = TxType.EXPENSE) = today.plusDays(-ago).let { d ->
        Transaction(next++, type, account, if (type == TxType.INCOME) amount else -amount, "IQD", d, at(d, h, 20), category, payee, note)
    }
    private fun habits(l: List<Transaction>, h: Int, known: List<QuickShortcut> = emptyList(), limit: Int = 6) = Shortcuts.habits(l.sortedByDescending { it.utcMillis }, accounts, categories, known, today, at(today, h), offset, limit)

    /** Lunch at Noori Food on most days, coffee in the morning, and noise. */
    private fun life(): List<Transaction> = (1..30).filter { it % 3 != 0 }.map { buy(it, 13, if (it % 2 == 0) "Noori Food" else "noori  food", if (it == 4) 12_000 else 7_000) } +
        (1..30).map { buy(it, 8, "Corner Cafe", 2_500, 11) } +
        (1..25).map { buy(it, 18, "Market", 10_000L + it * 750) } +
        listOf(buy(2, 13, "Dentist", 60_000), buy(9, 13, "Dentist", 60_000))

    @Test fun lunchComesUpAroundLunch() {
        val noon = habits(life(), 12)
        val top = noon.first()
        assertEquals("noori food", top.name.lowercase()); assertEquals(7_000, top.amount); assertEquals(10, top.categoryId); assertEquals(1, top.accountId); assertEquals("IQD", top.currency)
        assertTrue(top.suggested); assertEquals(false, top.pinned); assertTrue(top.ready)
        assertEquals("Corner Cafe", habits(life(), 8).first().name)
        // Both are habits at any hour. Only the order follows the clock.
        assertEquals(setOf("noori food", "corner cafe"), noon.map { it.name.lowercase() }.toSet())
    }

    @Test fun whatIsNoHabitStaysAway() {
        val names = habits(life(), 13).map { it.name }
        assertTrue("Dentist" !in names, "twice is a coincidence"); assertTrue("Market" !in names, "never the same amount")
        assertEquals(emptyList(), habits((60..80).map { buy(it, 13, "Old place", 5_000) }, 13), "not bought for weeks")
        assertEquals(emptyList(), habits((1..9).map { buy(0, 13, "Same day", 5_000) }, 20), "many times on one day")
        assertEquals(emptyList(), habits((1..9).map { buy(it, 13, "Closed", 5_000, account = 3) }, 13), "the account is archived")
        assertEquals(emptyList(), habits((1..9).map { buy(it, 13, "Rent", 5_000).copy(recurringId = 4) }, 13), "bills write themselves")
        assertEquals(emptyList(), habits((1..9).map { buy(it, 13, "Waiting", 5_000).copy(status = TxStatus.PENDING) }, 13))
    }

    @Test fun theDayOfTheWeekCounts() {
        // Every Monday against every Thursday, at the same hour and the same price.
        val l = (1..8).flatMap { w -> listOf(buy(w * 7, 13, "Monday market", 5_000), buy(w * 7 - 3, 13, "Thursday market", 5_000)) }
        assertEquals("Monday market", habits(l, 13).first().name)
    }

    @Test fun aNewPriceTakesOver() {
        val l = (20..40).map { buy(it, 13, "Noori Food", 7_000) } + (1..12).map { buy(it, 13, "Noori Food", 8_000) }
        assertEquals(8_000, habits(l, 13).single().amount)
    }

    @Test fun justBoughtStepsBack() {
        val l = life() + buy(0, 12, "Noori Food", 7_000)
        assertEquals("Corner Cafe", habits(l, 13).first().name)
    }

    @Test fun aNoteThatIsAlwaysThereComesAlong() {
        assertEquals("lunch meal", habits((1..9).map { buy(it, 13, "Noori Food", 7_000, note = if (it == 1) "" else "lunch meal") }, 13).single().note)
        assertEquals("", habits((1..9).map { buy(it, 13, "Noori Food", 7_000, note = "table $it") }, 13).single().note)
        // Without a payee the note is the name.
        assertEquals("Tea", habits((1..9).map { buy(it, 16, "", 500, note = "Tea") }, 16).single().name)
        assertEquals("Dining", habits((1..9).map { buy(it, 16, "", 500) }, 16).single().name)
    }

    @Test fun savingIsAHabitToo() {
        val l = (1..5).flatMap { w -> val g = "g$w"; listOf(buy(w * 7, 10, "", 50_000, null).copy(type = TxType.TRANSFER, transferGroup = g, excludeFromStats = true), buy(w * 7, 10, "", 50_000, null).copy(type = TxType.TRANSFER, accountId = 2, amount = 50_000, transferGroup = g, excludeFromStats = true)) }
        val s = habits(l, 10).single()
        assertEquals(TxType.TRANSFER, s.type); assertEquals(1, s.accountId); assertEquals(2, s.toAccountId); assertEquals(50_000, s.amount)
        val d = assertNotNull(Shortcuts.draft(s, accounts, categories, today, 5)); assertEquals(2, d.toAccountId); assertNull(d.categoryId)
        // Taking money back out is not saving.
        assertEquals(emptyList(), habits(l.map { it.copy(amount = -it.amount) }, 10))
    }

    @Test fun ownShortcutsNeverDrop() {
        val own = (1L..9L).map { QuickShortcut(it, "Own $it", TxType.EXPENSE, 1_000, 1, 10, pinned = it % 2 == 0L, sortOrder = (10 - it).toInt()) }
        val found = habits(life(), 13, own)
        assertEquals(listOf(8L, 6L, 4L, 2L, 9L, 7L, 5L, 3L, 1L), Shortcuts.own(own).map { it.id })
        // Whatever the day brings, all of them stand before the first guess.
        val r = Random(7)
        repeat(50) {
            val l = life().shuffled(r).take(r.nextInt(60)) + (1..r.nextInt(1, 40)).map { buy(it, r.nextInt(24), "Shop ${r.nextInt(3)}", 1_000L * r.nextInt(1, 3)) }
            val all = Shortcuts.shown(own, habits(l, r.nextInt(24), own), 14)
            assertEquals(Shortcuts.own(own), all.take(9))
            assertTrue(all.drop(9).all { it.suggested })
        }
        assertTrue(found.isNotEmpty())
    }

    @Test fun keptAndDismissedAreNotSuggestedAgain() {
        val lunch = habits(life(), 13).first { it.name.lowercase() == "noori food" }
        assertTrue(habits(life(), 13, listOf(lunch.copy(id = 1, name = "Lunch", amount = 9_000, pinned = true, suggested = false, payee = "NOORI FOOD"))).none { it.name.lowercase() == "noori food" })
        val away = lunch.copy(id = 2, dismissed = true)
        assertTrue(habits(life(), 13, listOf(away)).none { it.name.lowercase() == "noori food" })
        assertEquals(emptyList(), Shortcuts.own(listOf(away)))
        assertNull(Shortcuts.draft(away, accounts, categories, today, 0))
    }

    @Test fun aTapWritesExactlyWhatItSays() {
        val x = QuickShortcut(5, "Noori Food", TxType.EXPENSE, 7_000, 1, 10, "Noori Food", note = "lunch meal", currency = "IQD")
        assertEquals(EntryDraft(type = TxType.EXPENSE, accountId = 1, amount = 7_000, date = today, utcMillis = 99, categoryId = 10, payee = "Noori Food", note = "lunch meal", source = TxSource.TEMPLATE), Shortcuts.draft(x, accounts, categories, today, 99))
        // What cannot be saved as it stands opens the form.
        assertNull(Shortcuts.draft(x.copy(amount = null), accounts, categories, today, 0)); assertNull(Shortcuts.draft(x.copy(accountId = 3), accounts, categories, today, 0))
        assertNull(Shortcuts.draft(x.copy(currency = "USD"), accounts, categories, today, 0)); assertNull(Shortcuts.draft(x.copy(type = TxType.TRANSFER), accounts, categories, today, 0))
        assertNull(Shortcuts.draft(x, accounts, listOf(dining.copy(archived = true)), today, 0)!!.categoryId)
        assertEquals("Lunch", Shortcuts.draft(x.copy(name = "Lunch", payee = ""), accounts, categories, today, 0)!!.payee)
        // Large amounts stay exact.
        assertEquals(9_007_199_254_740_993, Shortcuts.draft(x.copy(amount = 9_007_199_254_740_993), accounts, categories, today, 0)!!.amount)
    }

    @Test fun manyYearsAreReadQuickly() {
        val l = (0 until 60_000).map { buy(it % 3_000, it % 24, "Shop ${it % 90}", 1_000L * (it % 5 + 1)) }
        val start = kotlin.time.TimeSource.Monotonic.markNow()
        habits(l, 13)
        assertTrue(start.elapsedNow().inWholeMilliseconds < 1_500)
    }
}
