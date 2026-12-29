package app.mizan.core.domain

import app.mizan.core.math.BillItem
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.SplitMode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedSheetTest {
    private val day = CalendarDate.parse("2026-12-29")
    private val bill = Outing(
        id = 7, name = "Dinner = good\n\\o/", date = day, currency = "IQD", people = listOf(OutingPerson("Ali", uid = "a"), OutingPerson("Omar", uid = "b", put = 4_000, tags = setOf(PersonTag.DRIVER, PersonTag.LATE)), OutingPerson("Sara", uid = "c", fixed = 0)),
        items = listOf(BillItem("Rice", 2, 9_000, setOf(0, 1), uid = "r"), BillItem("Kebab", 6, 1_500, emptySet(), SplitMode.PIECES, mapOf(0 to 120, 2 to 90), "k")), tax = 300, tip = 1_000, discount = 500, roundTo = 250, payer = 1, note = "x",
        payments = listOf(OutingPayment(0, 1, 2_000, day, entry = 55, uid = "t1")), transactionId = 9, spaceId = "s", printed = 27_800,
    )

    @Test fun everyFieldSurvives() {
        assertEquals(bill, SharedOuting.read(SharedOuting.values(bill), "a", bill))
        // On Omar's phone he comes first, and Ali's ledger is not mentioned.
        val his = SharedOuting.read(SharedOuting.values(bill), "b", null)!!
        assertEquals(listOf("Omar", "Ali", "Sara"), his.people.map { it.name }); assertEquals(0, his.payer); assertNull(his.transactionId); assertNull(his.payments.single().entry)
        assertEquals(listOf(1, 0, 2).map { bill.bill.shares[it].total }, his.bill.shares.map { it.total })
        assertEquals(SharedOuting.values(bill), SharedOuting.values(his))
        assertNull(SharedOuting.read(emptyMap(), "a", null))
    }

    @Test fun everybodyTapsAtOnce() {
        val start = SharedSheet().merge(SharedSheet().changes(SharedOuting.values(bill.copy(people = bill.people.map { it.copy(fixed = null) }, items = bill.items.map { it.copy(eaters = emptySet(), parts = emptyMap()) })), "ali"))
        fun on(me: String, change: (Outing) -> Outing) = start.changes(SharedOuting.values(change(SharedOuting.read(start.live, me, null)!!)), me)
        val news = listOf(on("a") { it.toggle(0, 0) }, on("b") { it.toggle(0, 0).toggle(1, 0) }, on("c") { it.toggle(1, 0).toggle(1, 0).toggle(1, 0) }, on("a") { it.copy(tip = 2_000) })
        val random = Random(2)
        val ends = List(20) { news.shuffled(random).fold(start) { s, n -> s.merge(n) } }
        assertEquals(1, ends.toSet().size)
        val end = SharedOuting.read(ends[0].live, "a", null)!!
        assertEquals(setOf(0, 1), end.items[0].eaters); assertEquals(mapOf(1 to 60L, 2 to 60L), end.items[1].parts); assertEquals(2_000, end.tip)
        // A dish that was deleted stays deleted, although somebody still tapped it.
        val gone = ends[0].merge(ends[0].changes(SharedOuting.values(end.copy(items = end.items.drop(1))), "a"))
        assertEquals(listOf("Kebab"), SharedOuting.read(gone.merge(news[1]).live, "a", null)!!.items.map { it.name })
        assertTrue(gone.changes(gone.live, "a").isEmpty())
    }

    @Test fun groups() {
        val g = SplitGroup(3, "Flat", "IQD", listOf("Ali", "Omar", "Sara"), ratios = listOf(2, 1, 1), cap = 900_000, uids = listOf("a", "b", "c"), spaceId = "s")
        val costs = listOf(SplitCost(1, 3, "Rent", 400_000, 0, listOf(2, 1, 1), date = day, transactionId = 5, uid = "e1"), SplitCost(2, 3, "", 5_000, 1, listOf(1, 0, 0), date = day, settlement = true, uid = "e2"), SplitCost(4, 3, "Hotel", 130_000, 2, listOf(50_000, 50_000, 30_000), true, day, foreign = 10_000, foreignCurrency = "USD", uid = "e3"))
        assertEquals(g to costs, SharedGroup.read(SharedGroup.values(g, costs), "a", g, costs))
        val (h, c) = SharedGroup.read(SharedGroup.values(g, costs), "c", null, emptyList())!!
        assertEquals(listOf("Sara", "Ali", "Omar"), h.members); assertEquals(listOf(1L, 2L, 1L), h.ratios)
        val mine = SplitMath.balances(3, costs); assertEquals(listOf(mine[2], mine[0], mine[1]), SplitMath.balances(3, c)); assertTrue(c.all { it.transactionId == null })
    }
}
