package app.mizan.core.domain

import app.mizan.core.math.AlertLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.FamilyRole
import app.mizan.core.math.Period
import app.mizan.core.math.TimeRanges
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun day(s: String) = CalendarDate.parse(s)

class ShoppingTest {
    private val list = ShoppingList(1, "Bazaar", categoryId = 11)
    private fun item(id: Long, name: String, price: Long?, quantity: Long = 1_000, category: Long? = null, checked: Boolean = false, urgent: Boolean = false, favorite: Boolean = false) =
        ShoppingItem(id, 1, name, quantity, ShoppingUnit.KG, price, category, urgent, checked = checked, favorite = favorite)

    @Test fun subtotalsSeparateTickedItems() {
        val t = Shopping.totals(listOf(item(1, "Tomatoes", 1_500, 2_500, checked = true), item(2, "Rice", 3_000), item(3, "Salt", null)))
        assertEquals(3_750, t.checked); assertEquals(3_000, t.open); assertEquals(6_750, t.all); assertEquals(1, t.withoutPrice)
    }

    @Test fun comparesEachBucketWithItsRest() {
        val items = listOf(item(1, "Rice", 3_000), item(2, "Soap", 2_000, category = 30), item(3, "Bread", 500, category = 12))
        val c = Shopping.checks(list, items, source = { if (it == 12L) 11L else it }, remaining = { mapOf(11L to 3_000L, 30L to 9_000L)[it] })
        assertEquals(listOf(ShoppingCheck(11, 3_000, 3_500), ShoppingCheck(30, 9_000, 2_000)), c)
        assertEquals(-500, c.first().left)
    }

    @Test fun billIsSplitWithoutLosingAUnit() {
        val items = listOf(item(1, "Rice", 3_000), item(2, "Soap", 2_000, category = 30), item(3, "Oil", 2_000, category = 31))
        val e = Shopping.toExpense(list, items, 10_001, 5, day("2026-12-01"), 0)
        assertEquals(TxType.EXPENSE, e.type); assertEquals("Bazaar", e.payee); assertEquals(5, e.accountId)
        assertEquals(10_001, e.splits.sumOf { it.amount }); assertEquals(listOf(11L, 30L, 31L), e.splits.map { it.categoryId })
        assertNull(e.categoryId)
    }

    @Test fun oneBucketNeedsNoSplit() {
        val e = Shopping.toExpense(list, listOf(item(1, "Rice", 3_000), item(2, "Salt", null)), 3_300, 5, day("2026-12-01"), 0)
        assertEquals(11, e.categoryId); assertTrue(e.splits.isEmpty()); assertEquals("Rice, Salt", e.note)
        val unpriced = Shopping.toExpense(list, listOf(item(1, "Rice", null), item(2, "Soap", null, category = 30)), 1_001, 5, day("2026-12-01"), 0)
        assertEquals(listOf(501L, 500L), unpriced.splits.map { it.amount })
        assertFailsWith<IllegalArgumentException> { Shopping.toExpense(list, emptyList(), 5, 5, day("2026-12-01"), 0) }
        assertEquals(1, Shopping.toLineExpenses(list, listOf(item(1, "Rice", 3_000), item(2, "Salt", null)), 5, day("2026-12-01"), 0).size)
    }

    @Test fun sortsAndRemembers() {
        val l = listOf(item(1, "Milk", 1, checked = true), item(2, "apples", 1, category = 2), item(3, "Bread", 1, urgent = true, category = 1))
        fun ids(s: ShoppingSort) = Shopping.sorted(l, s) { it?.toString().orEmpty() }.map { it.id }
        assertEquals(listOf(3L, 2L, 1L), ids(ShoppingSort.UNCHECKED_FIRST))
        assertEquals(listOf(2L, 3L, 1L), ids(ShoppingSort.NAME))
        assertEquals(listOf(1L, 3L, 2L), ids(ShoppingSort.CATEGORY))
        val f = Shopping.frequent(listOf(item(9, "Bread", null), item(8, "bread", 500), item(7, "Butter", 900), item(6, "Tea", 1, favorite = true)))
        assertEquals(listOf("Tea", "Bread", "Butter"), f.map { it.name }); assertEquals(500, f[1].price); assertEquals(2, f[1].times)
        assertEquals(listOf("Bread", "Butter"), Shopping.frequent(listOf(item(9, "Bread", 1), item(7, "Butter", 1), item(6, "Tea", 1)), "b").map { it.name })
    }

    @Test fun sharesReadableText() {
        assertEquals("Bazaar\n☑ Rice – 1.5 kg\n☐ Salt", Shopping.shareText(list, listOf(item(1, "Rice", 9, 1_500, checked = true), item(2, "Salt", 9).copy(unit = ShoppingUnit.PIECE)), { it.key }))
    }
}

class SavingsAnalyticsTest {
    private val cash = Account(1, "Cash", AccountType.CASH, "IQD")
    private val box = Account(2, "Savings", AccountType.SAVINGS, "IQD")
    private val today = day("2026-03-15")

    @Test fun goalInsideASavingsAccountCountsOnce() {
        val balances = listOf(AccountBalance(cash, 900, 900, 900), AccountBalance(box, 500, 500, 500))
        val goals = listOf(Goal(1, "Car", GoalKind.SAVINGS, 1_000, saved = 200, accountId = 2), Goal(2, "Trip", GoalKind.SAVINGS, 1_000, saved = 100))
        assertEquals(600, SavingsAnalytics.total(balances, goals))
        assertTrue(box.savings); assertFalse(cash.savings)
    }

    @Test fun monthlyHistoryCountsMovesAndIgnoresCorrections() {
        fun t(id: Long, type: TxType, account: Long, amount: Long, date: String) = Transaction(id, type, account, amount, "IQD", day(date), 0)
        val tx = listOf(t(1, TxType.TRANSFER, 2, 300, "2026-01-05"), t(2, TxType.TRANSFER, 1, -300, "2026-01-05"), t(3, TxType.TRANSFER, 2, -50, "2026-02-05"), t(4, TxType.ADJUSTMENT, 2, 999, "2026-02-06"), t(5, TxType.INCOME, 1, 1_000, "2026-02-01"), t(6, TxType.EXPENSE, 1, -400, "2026-02-02"))
        val accounts = listOf(cash, box)
        val a = Analytics(accounts, emptyList(), tx)
        val goals = listOf(Goal(1, "Car", GoalKind.SAVINGS, 1_000, accountId = 2), Goal(2, "Trip", GoalKind.SAVINGS, 1_000))
        val c = listOf(GoalContribution(1, 70, day("2026-02-07")), GoalContribution(2, 20, day("2026-02-07")))
        assertEquals(listOf(300L, -30L, 0L), SavingsAnalytics.months(SavingsBasis.MOVED, today, 3, a, accounts, tx, goals, c).map { it.saved })
        assertEquals(listOf(0L, 600L, 0L), SavingsAnalytics.months(SavingsBasis.KEPT, today, 3, a, accounts, tx, goals, c).map { it.saved })
    }
}

class FamilyTest {
    private val clocks = HashMap<String, Long>()
    private val log = ArrayList<FamilyEvent>()
    private var clock = 0L
    private val state get() = FamilyReducer.reduce(log, "mum")

    private fun event(author: String, op: FamilyOp, target: String, vararg f: Pair<String, String>, at: Long? = null): FamilyEvent {
        val seq = (clocks[author] ?: 0) + 1; clocks[author] = seq
        val fields = mapOf(*f)
        return FamilyEvent("$author-$seq", author, seq, at ?: ++clock, clock, op, target, FamilyPrivacy.audience(op, target, fields, author, state), fields)
    }
    private fun add(author: String, op: FamilyOp, target: String, vararg f: Pair<String, String>, at: Long? = null) { log += event(author, op, target, *f, at = at) }
    private fun entry(amount: Long, paidBy: String, kind: String = "EXPENSE", category: String = "Food", date: String = "2026-12-05", own: Boolean = false, child: String? = null) =
        listOfNotNull("kind" to kind, "amount" to "$amount", "date" to date, "category" to category, "subcategory" to "", "paidBy" to paidBy, "own" to if (own) "1" else "0", child?.let { "child" to it }).toTypedArray()

    private fun family() {
        add("mum", FamilyOp.FAMILY, "family", "name" to "Home", "currency" to "IQD")
        add("mum", FamilyOp.MEMBER, "mum", "name" to "Mum", "role" to "OWNER", "sign" to "s1", "box" to "b1")
        add("mum", FamilyOp.MEMBER, "dad", "name" to "Dad", "role" to "ADULT", "sign" to "s2", "box" to "b2")
        add("mum", FamilyOp.MEMBER, "kid", "name" to "Kid", "role" to "CHILD", "sign" to "s3", "box" to "b3", "allowance" to "20000")
    }

    @Test fun aChildEarnsAndSavesAndCannotChangeItsReward() {
        family()
        fun put(author: String, id: String, f: Map<String, String>) = add(author, FamilyOp.ITEM, id, *f.toList().toTypedArray())
        add("mum", FamilyOp.LIST, Kids.LIST, "name" to "Kids")
        put("mum", "d", Kids.chore("kid", "Dishes", 2_000)); put("kid", "d", Kids.chore("kid", "Dishes", 90_000)); add("kid", FamilyOp.TICK, "d", "checked" to "1")
        assertEquals(listOf(Chore("d", "kid", "Dishes", 2_000, true)), Kids.chores(state, "kid")); assertEquals(1, state.refused)
        val month = TimeRanges.monthOf(CalendarDate.of(2026, 12, 1))
        put("mum", "w", Kids.reward("kid", "Dishes", 2_000, CalendarDate.of(2026, 12, 4)))
        add("mum", FamilyOp.ENTRY, "e", *entry(3_000, "mum", child = "kid")); add("mum", FamilyOp.CONTRIBUTION, "c", "amount" to "5000", "date" to "2026-12-06", "paidBy" to "kid"); assertEquals(1, FamilyPrivacy.viewFor(state, "kid").contributions.size)
        assertEquals(Pocket(20_000, 2_000, 3_000, 5_000), Kids.pocket(state, "kid", month, CalendarDate.of(2026, 12, 6))); assertEquals(14_000, Kids.pocket(state, "kid", month, CalendarDate.of(2026, 12, 6)).left)
        Kids.rules("kid", KidRules(true, 5_000)).let { (id, f) -> put("mum", id, f) }
        assertEquals(KidRules(true, 5_000), Kids.rules(state, "kid"))
        // December has five weeks that begin in it.
        assertEquals(listOf(4_000L, 8_000L, 20_000L), listOf(1, 8, 31).map { Kids.pocket(state, "kid", month, CalendarDate.of(2026, 12, it)).credited })
        assertEquals(2_500, Kids.match(state, "kid", month))
        add("mum", FamilyOp.CONTRIBUTION, "m", "amount" to "2500", "date" to "2026-12-07", "note" to Kids.matched("kid")); assertEquals(0, Kids.match(state, "kid", month))
        add("kid", FamilyOp.ITEM_DELETE, "d"); assertEquals(1, Kids.chores(state, "kid").size)
    }

    @Test fun everyOrderGivesTheSameFamily() {
        family()
        add("dad", FamilyOp.ENTRY, "e1", *entry(5_000, "dad"))
        add("mum", FamilyOp.ENTRY, "e1", *entry(6_000, "dad"))
        add("dad", FamilyOp.CONTRIBUTION, "c1", "amount" to "100000", "date" to "2026-12-01")
        add("mum", FamilyOp.BUDGET, "b1", "name" to "Food", "category" to "Food", "limit" to "10000", "warn" to "7500")
        val expected = state
        assertEquals(6_000, expected.entries.single().amount); assertEquals("dad", expected.entries.single().author); assertEquals(0, expected.refused)
        repeat(20) { assertEquals(expected, FamilyReducer.reduce((log + log.take(3)).shuffled(Random(it)), "mum")) }
    }

    @Test fun rolesAreEnforcedOnEveryPhone() {
        family()
        add("mum", FamilyOp.BUDGET, "b1", "name" to "Food", "category" to "Food", "limit" to "10000")
        add("mum", FamilyOp.ENTRY, "e1", *entry(1_000, "mum"))
        val before = state
        add("dad", FamilyOp.BUDGET, "b1", "name" to "Food", "category" to "Food", "limit" to "99999999")
        add("dad", FamilyOp.BUDGET_DELETE, "b1")
        add("dad", FamilyOp.ENTRY_DELETE, "e1")
        add("dad", FamilyOp.MEMBER, "dad", "name" to "Dad", "role" to "OWNER")
        add("dad", FamilyOp.REMOVE, "mum", "last" to "0")
        add("dad", FamilyOp.TARGETS, "split", "split" to "dad:0,mum:10000")
        add("kid", FamilyOp.ENTRY, "k1", *entry(1_000, "kid", kind = "INCOME"))
        add("kid", FamilyOp.ENTRY, "k2", *entry(1_000, "mum"))
        add("kid", FamilyOp.ENTRY, "e1", *entry(1, "kid"))
        add("kid", FamilyOp.CONTRIBUTION, "k3", "amount" to "5", "date" to "2026-12-01")
        add("kid", FamilyOp.GOAL, "k4", "name" to "Bike", "target" to "5")
        add("stranger", FamilyOp.ENTRY, "x", *entry(5, "mum"))
        assertEquals(before.copy(refused = 12), state)
        add("dad", FamilyOp.ENTRY, "e2", *entry(500, "dad")); add("dad", FamilyOp.ENTRY_DELETE, "e2")
        add("kid", FamilyOp.ENTRY, "k5", *entry(700, "kid"))
        assertEquals(listOf("k5", "e1"), state.entries.map { it.id }.sortedDescending())
    }

    @Test fun removedOrDemotedMembersCannotBackdate() {
        family()
        add("dad", FamilyOp.ENTRY, "e1", *entry(1_000, "dad"))
        add("mum", FamilyOp.REMOVE, "dad", "last" to "1")
        add("dad", FamilyOp.ENTRY, "e2", *entry(9_000, "dad"), at = 5)
        assertEquals(listOf("e1"), state.entries.map { it.id })
        assertFalse(state.members.getValue("dad").active)
        assertTrue(FamilyPrivacy.viewFor(state, "dad").entries.isEmpty())
    }

    @Test fun deletedStaysDeletedAndNonsenseIsIgnored() {
        family()
        add("dad", FamilyOp.ENTRY, "e1", *entry(1_000, "dad")); add("mum", FamilyOp.ENTRY_DELETE, "e1"); add("dad", FamilyOp.ENTRY, "e1", *entry(2_000, "dad"))
        assertTrue(state.entries.isEmpty()); assertEquals(0, state.refused)
        add("dad", FamilyOp.ENTRY, "e3", *entry(-5, "dad")); add("dad", FamilyOp.ENTRY, "e4", *entry(5, "dad", date = "2026-99-01")); add("dad", FamilyOp.ENTRY, "e5", *entry(5, "dad"), "account" to "Salary account")
        assertTrue(state.entries.isEmpty()); assertEquals(3, state.refused)
    }

    @Test fun childSeesOnlyItsOwnPart() {
        family()
        add("mum", FamilyOp.ENTRY, "salary", *entry(2_000_000, "mum", kind = "INCOME")); add("dad", FamilyOp.ENTRY, "rent", *entry(500_000, "dad", category = "Rent"))
        add("mum", FamilyOp.ENTRY, "shoes", *entry(30_000, "mum", category = "Clothes", child = "kid")); add("kid", FamilyOp.ENTRY, "sweets", *entry(1_000, "kid"))
        add("mum", FamilyOp.BUDGET, "b1", "name" to "All", "category" to "", "limit" to "900000"); add("mum", FamilyOp.BUDGET, "b2", "name" to "Fun", "category" to "Fun", "limit" to "50000", "children" to "1")
        add("mum", FamilyOp.GOAL, "g1", "name" to "House", "target" to "900000000"); add("mum", FamilyOp.GOAL, "g2", "name" to "Trip", "target" to "900000", "children" to "1")
        add("dad", FamilyOp.CONTRIBUTION, "c1", "amount" to "400", "date" to "2026-12-01", "goal" to "g1"); add("dad", FamilyOp.CONTRIBUTION, "c2", "amount" to "300", "date" to "2026-12-01", "goal" to "g2")
        val v = FamilyPrivacy.viewFor(state, "kid")
        assertEquals(setOf("shoes", "sweets"), v.entries.map { it.id }.toSet()); assertEquals(listOf("b2"), v.budgets.map { it.id }); assertEquals(listOf("g2"), v.goals.map { it.id }); assertEquals(listOf("c2"), v.contributions.map { it.id })
        assertEquals(0, FamilyReport(v, TimeRanges.monthOf(day("2026-12-05"))).income)
        // The encryption key follows the same line: a child is never handed an event it may not see.
        val readable = log.filter { Audience.includes(it.audience, "kid", FamilyRole.CHILD) }
        assertTrue(readable.none { it.target in setOf("salary", "rent", "b1", "g1", "c1") })
        val onKidsPhone = FamilyReducer.reduce(readable, "mum")
        assertEquals(v.entries, onKidsPhone.entries); assertEquals(v.goals, onKidsPhone.goals); assertEquals(v.contributions, onKidsPhone.contributions)
    }

    @Test fun sharingCarriesNothingPrivate() {
        val f = FamilyPrivacy.share(12_000, FamilyKind.EXPENSE, day("2026-12-05"), "Food", "Groceries", null, "mum", true)
        assertEquals(setOf("kind", "amount", "date", "category", "subcategory", "paidBy", "own"), f.keys)
        assertTrue(FamilyOp.entries.none { op -> op.fields.any { it in setOf("account", "accountId", "balance", "tags", "receipt", "rate", "networth") } })
        assertEquals("Shop", FamilyPrivacy.share(1, FamilyKind.EXPENSE, day("2026-12-05"), "", "", " Shop ", "mum", false)["title"])
    }

    @Test fun reportAddsUp() {
        family()
        add("mum", FamilyOp.CONTRIBUTION, "c1", "amount" to "300", "date" to "2026-12-01"); add("dad", FamilyOp.CONTRIBUTION, "c2", "amount" to "100", "date" to "2026-12-02"); add("dad", FamilyOp.CONTRIBUTION, "c3", "amount" to "50", "date" to "2026-11-02")
        add("dad", FamilyOp.ENTRY, "e1", *entry(200, "dad", own = true)); add("mum", FamilyOp.ENTRY, "e2", *entry(150, "mum", category = "Rent"))
        add("mum", FamilyOp.TARGETS, "split", "split" to "dad:5000,mum:5000"); add("mum", FamilyOp.BUDGET, "b", "name" to "Food", "category" to "food", "limit" to "250", "warn" to "7500")
        val r = FamilyReport(state, TimeRanges.monthOf(day("2026-12-05")))
        assertEquals(350, r.expenses); assertEquals(mapOf("mum" to 300L, "dad" to 300L), r.contributed); assertEquals(listOf(5_000L, 5_000L), r.shares.map { it.shareBps }); assertEquals(0, r.shares[0].difference)
        assertEquals(300, r.pool); assertEquals(AlertLevel.WARNING, r.budgets.single().level); assertEquals(50, r.budgets.single().remaining)
        assertEquals(350, r.contributedIn(null).getValue("dad"))
    }

    @Test fun codecSurvivesAnyText() {
        family()
        add("dad", FamilyOp.LIST, "l=1", "name" to "a=b\\n\nline\r two=\\")
        for (e in log) assertEquals(e, FamilyCodec.decode(FamilyCodec.encode(e)))
        assertNull(FamilyCodec.decode("hello")); assertNull(FamilyCodec.decode(FamilyCodec.encode(log[0]).replace("op=FAMILY", "op=ROOT")))
        assertNotNull(state.lists.single())
    }

    @Test fun listsAreSharedAndChildrenOnlyTick() {
        family()
        add("dad", FamilyOp.LIST, "l1", "name" to "Bazaar"); add("dad", FamilyOp.ITEM, "i1", "list" to "l1", "name" to "Rice", "quantity" to "2000", "unit" to "KG")
        add("kid", FamilyOp.TICK, "i1", "checked" to "1"); add("kid", FamilyOp.ITEM_DELETE, "i1")
        assertTrue(state.items.single().item.checked); assertEquals(ShoppingUnit.KG, state.items.single().item.unit); assertEquals(1, state.refused)
        add("mum", FamilyOp.LIST_DELETE, "l1")
        assertTrue(state.items.isEmpty() && state.lists.isEmpty())
    }
}
