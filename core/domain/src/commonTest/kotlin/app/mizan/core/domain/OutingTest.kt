package app.mizan.core.domain

import app.mizan.core.math.BillExtras
import app.mizan.core.math.BillItem
import app.mizan.core.math.BillMath
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.SplitMode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutingTest {
    private val day = CalendarDate.parse("2026-12-29")
    private val names = listOf("Me", "Omar", "Sara", "Zana", "Lana", "Dara", "Hana", "Rebin", "Shad", "Noor", "Avin", "Karwan")

    /** Twelve people at an expensive restaurant. Five of the seven who sat at the bar drank wine, and two shared a dessert. */
    private fun dinner(): Outing {
        val all = names.indices.toSet()
        return Outing(
            name = "Dinner", date = day, currency = "IQD", people = names.mapIndexed { i, n -> OutingPerson(n, tags = if (i in setOf(5, 6)) setOf(PersonTag.NO_ALCOHOL) else emptySet(), put = when (i) { 1 -> 180_000; 2 -> 90_000; else -> 0 }) },
            items = names.indices.map { BillItem("Main ${it + 1}", 1, 18_000L + it * 1_250, setOf(it)) } + listOf(
                BillItem("Mezze", 3, 15_000, all), BillItem("Wine", 2, 65_000, setOf(0, 1, 2, 3, 4)), BillItem("Cake", 1, 7_000, setOf(10, 11)),
                BillItem("Water", 12, 500, emptySet(), SplitMode.PIECES, names.indices.associateWith { BillItem.PIECE }),
            ),
            tax = 23_117, service = 41_003, tip = 20_000, discount = 35_000, payer = 0,
        )
    }

    private fun Outing.sound() {
        assertEquals(items.sumOf { it.total } + extras.sum, bill.total, "the shares add up to the paper")
        assertEquals(bill.total, puts.sum()); assertEquals(0, balances.sum())
        assertEquals(balances, List(people.size) { i -> plan.filter { it.to == i }.sumOf { it.amount } - plan.filter { it.from == i }.sumOf { it.amount } }, "the payments settle everything")
    }

    @Test fun twelvePeopleAtOneTable() {
        val x = dinner(); x.sound()
        assertEquals(0, x.bill.open); assertTrue(x.check().fine)
        // The two who sat with the drinkers but had no wine pay nothing for it, not even its tax.
        val dry = x.copy(items = x.items.filter { it.name != "Wine" })
        val wine = 130_000L
        for (i in listOf(5, 6)) { assertTrue(x.proof(i).none { it.first.name == "Wine" }); assertEquals(dry.bill.shares[i].items, x.bill.shares[i].items) }
        assertEquals(wine, (0..4).sumOf { i -> x.proof(i).filter { it.first.name == "Wine" }.sumOf { it.second } })
        // Every extra is divided by what was eaten, to the last dinar.
        val food = x.bill.shares.sumOf { it.items }
        for ((sum, part) in listOf<Pair<Long, (app.mizan.core.math.BillShare) -> Long>>(x.tax to { it.tax }, x.service to { it.service }, x.tip to { it.tip }, x.discount to { it.discount })) {
            assertEquals(sum, x.bill.shares.sumOf(part))
            x.bill.shares.forEach { s -> assertTrue(part(s) - sum * s.items / food in 0..1, "a fair part, never more than one unit off") }
        }
        // Three people paid at the till. Ali covered what the others did not.
        assertEquals(listOf(x.bill.total - 270_000, 180_000L, 90_000L), x.puts.take(3))
        assertTrue(x.plan.size <= 11)
        // Everybody can read what they pay for.
        names.indices.forEach { i -> assertEquals(x.bill.shares[i].items, x.proof(i).sumOf { it.second }) }
    }

    @Test fun peopleComeAndGo() {
        val x = dinner()
        // Somebody leaves the list: shared dishes, tax and tip are divided anew at once.
        assertEquals(listOf(3), x.onlyBy(3))
        val gone = x.without(3); gone.sound()
        assertEquals(11, gone.people.size); assertEquals("Lana", gone.people[3].name); assertEquals(setOf(0, 1, 2, 3), gone.items.first { it.name == "Wine" }.eaters)
        assertEquals(listOf(3, 15), gone.check().untaken, "the main dish and one water have nobody now"); assertEquals(18_000L + 3 * 1_250 + 500, gone.bill.open)
        val again = gone.change(3) { it.copy(eaters = setOf(0)) }.change(15) { it.copy(parts = it.parts + (0 to 2 * BillItem.PIECE)) }
        again.sound(); assertEquals(0, again.bill.open); assertTrue(again.check().fine)
        // The payer leaves as well: the owner of the phone takes over.
        val other = x.copy(payer = 1).without(1); assertEquals(0, other.payer); other.sound()
        // Somebody comes late and has a part of the mezze.
        val more = x.copy(people = x.people + OutingPerson("Late")).toggle(12, 12); more.sound()
        assertTrue(more.bill.shares[12].total in 1..<5_000); assertTrue(more.mine < x.mine)
        // Back again is the same as before.
        assertEquals(x.bill, more.toggle(12, 12).without(12).bill)
    }

    @Test fun everyWayToShareALine() {
        val base = Outing(name = "x", date = day, currency = "IQD", people = names.take(4).map { OutingPerson(it) })
        fun parts(mode: SplitMode, quantity: Int, price: Long, vararg p: Pair<Int, Long>) = base.copy(items = listOf(BillItem("Dish", quantity, price, emptySet(), mode, p.toMap()))).also { it.sound() }.bill
        val kebab = parts(SplitMode.PIECES, 6, 2_500, 0 to 120, 1 to 60, 2 to 90)
        assertEquals(listOf(5_000L, 2_500L, 3_750L, 0L), kebab.shares.map { it.total }); assertEquals(3_750, kebab.open)
        assertEquals(listOf(3_334L, 3_333L, 3_333L, 0L), parts(SplitMode.PIECES, 1, 10_000, 0 to 20, 1 to 20, 2 to 20).shares.map { it.total })
        assertEquals(listOf(6_667L, 3_333L, 0L, 0L), parts(SplitMode.WEIGHTS, 1, 10_000, 0 to 2, 1 to 1).shares.map { it.total })
        val exact = parts(SplitMode.AMOUNTS, 1, 10_000, 0 to 4_000, 3 to 5_000); assertEquals(1_000, exact.open)
        assertEquals(listOf(2_500L, 7_500L, 0L, 0L), parts(SplitMode.PERCENT, 1, 10_000, 0 to 2_500, 1 to 7_500).shares.map { it.total })
        val over = base.copy(items = listOf(BillItem("Dish", 1, 10_000, emptySet(), SplitMode.AMOUNTS, mapOf(0 to 11_000L)))); assertEquals(-1_000, over.bill.open); assertEquals(listOf(0), over.check().overdrawn)
    }

    @Test fun tagsAndShortcuts() {
        val x = dinner().let { o -> o.copy(people = o.people.mapIndexed { i, p -> if (i == 11) p.copy(tags = setOf(PersonTag.EXEMPT)) else if (i == 10) p.copy(tags = setOf(PersonTag.VEGETARIAN)) else p }) }
        assertEquals(names.indices.toSet() - 11, x.give(12, TableGroup.ALL).items[12].eaters)
        assertEquals(names.indices.toSet() - setOf(5, 6, 11), x.give(13, TableGroup.DRINKS).items[13].eaters)
        assertEquals(names.indices.toSet() - setOf(10, 11), x.give(12, TableGroup.MEAT).items[12].eaters)
        // Before anything is taken, an exempt guest does not pay for the service either.
        val start = Outing(name = "x", date = day, currency = "IQD", people = listOf(OutingPerson("Me"), OutingPerson("Guest", tags = setOf(PersonTag.EXEMPT))), service = 900)
        assertEquals(listOf(900L, 0L), start.bill.shares.map { it.total })
    }

    @Test fun setByHandAndRounded() {
        val x = dinner().let { o -> o.copy(people = o.people.mapIndexed { i, p -> if (i == 4) p.copy(fixed = 25_000) else p }) }; x.sound()
        assertEquals(25_000, x.bill.shares[4].total); assertEquals(dinner().bill.total, x.bill.total)
        val round = dinner().copy(roundTo = 500); round.sound()
        (1..11).forEach { assertEquals(0, round.bill.shares[it].total % 500) }
        assertTrue(kotlin.math.abs(round.mine - dinner().mine) <= 250 * 11)
        val all = dinner().let { o -> o.copy(people = o.people.map { it.copy(fixed = 10_000) }) }; assertEquals(all.bill.total - 120_000, all.bill.open); all.sound()
    }

    @Test fun paymentsAndPaper() {
        var x = dinner().copy(printed = dinner().bill.total)
        assertEquals(0, x.check().missing); assertEquals(-4_000, x.copy(printed = x.bill.total - 4_000).check().missing)
        while (x.plan.isNotEmpty()) { val p = x.plan.first(); val half = maxOf(1, p.amount / 2); x = x.copy(payments = x.payments + OutingPayment(p.from, p.to, half, day)); x.sound() }
        assertTrue(x.settled)
        // A bill from before partial payments, with a tick for "has paid".
        val old = Outing(name = "Old", date = day, currency = "IQD", people = listOf(OutingPerson("Me"), OutingPerson("Sara", paid = true), OutingPerson("Ali")), items = listOf(BillItem("Rice", 1, 30_000, setOf(0, 1, 2))))
        assertEquals(listOf(0L, 0L, 10_000L), old.owed); assertEquals(10_000, old.toMe)
        assertEquals(9_000, old.copy(cap = 33_333).capUsed!!.let { it / 1_000 * 1_000 })
    }

    @Test fun nothingIsEverLost() {
        val random = Random(11)
        repeat(2_000) {
            val n = random.nextInt(1, 14)
            fun some() = (0 until n).filter { random.nextInt(3) == 0 }
            val items = List(random.nextInt(0, 7)) {
                val quantity = random.nextInt(1, 7); val price = random.nextLong(0, 40_001); val mode = SplitMode.entries.random(random); val who = some()
                BillItem("x", quantity, price, who.toSet(), mode, when (mode) {
                    SplitMode.EQUAL -> emptyMap(); SplitMode.WEIGHTS -> who.associateWith { random.nextLong(1, 5) }
                    SplitMode.AMOUNTS -> who.associateWith { quantity * price / (who.size + 1) }; SplitMode.PIECES -> who.associateWith { quantity * BillItem.PIECE / (who.size + 1) }; SplitMode.PERCENT -> who.associateWith { BillItem.WHOLE / (who.size + 1) }
                })
            }
            val x = Outing(name = "x", date = day, currency = "USD", people = List(n) { OutingPerson("$it", fixed = if (random.nextInt(9) == 0) random.nextLong(0, 9_000) else null, put = if (random.nextInt(4) == 0) random.nextLong(0, 9_000) else 0, tags = if (random.nextInt(6) == 0) setOf(PersonTag.EXEMPT) else emptySet()) },
                items = items, tax = random.nextLong(0, 5_000), service = random.nextLong(0, 5_000), tip = random.nextLong(0, 3_000), fees = random.nextLong(0, 2_000), discount = random.nextLong(0, 9_000), payer = random.nextInt(n), roundTo = listOf(0L, 250L, 1_000L).random(random))
            x.sound()
            if (n > 1) x.without(random.nextInt(1, n)).sound()
        }
    }

    @Test fun theFewestPayments() {
        // Two pairs and a trio, each even among themselves: four payments, where paying the largest first needs more.
        assertEquals(4, SplitMath.settle(listOf(-70L, 70L, -30L, 30L, -50L, 20L, 30L)).size)
        val b = listOf(-6L, -5L, -4L, 3L, 3L, 9L); assertEquals(b, List(6) { i -> SplitMath.settle(b).let { l -> l.filter { it.to == i }.sumOf { it.amount } - l.filter { it.from == i }.sumOf { it.amount } } })
        assertEquals(4, SplitMath.settle(b).size)
        val random = Random(5)
        repeat(300) { val l = List(random.nextInt(2, 16)) { random.nextLong(-50, 51) }.let { x -> x + -x.sum() }; val p = SplitMath.settle(l); assertTrue(p.all { it.amount > 0 } && p.size < l.size); assertEquals(l, l.indices.map { i -> p.filter { it.to == i }.sumOf { it.amount } - p.filter { it.from == i }.sumOf { it.amount } }) }
    }

    @Test fun leavingAGroup() {
        val costs = listOf(SplitCost(1, 1, "Rent", 90_000, 0, listOf(1, 1, 1), date = day), SplitCost(2, 1, "Net", 10_000, 0, listOf(5_000, 2_500, 2_500), date = day), SplitCost(3, 1, "Gift", 6_000, 0, listOf(0, 0, 6_000), true, day))
        val l = SplitMath.without(costs, 2)!!
        assertEquals(listOf(listOf(1L, 1L), listOf(6_667L, 3_333L), listOf(3_000L, 3_000L)), l.map { it.shares }); assertTrue(l.all { SplitMath.valid(it, 2) })
        assertNull(SplitMath.without(costs + SplitCost(4, 1, "Gas", 1_000, 2, listOf(1, 1, 1), date = day), 2))
    }
}
