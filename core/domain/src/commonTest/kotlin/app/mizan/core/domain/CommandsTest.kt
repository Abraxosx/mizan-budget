package app.mizan.core.domain

import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.RolloverMode
import app.mizan.core.math.SafeToSpend
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommandsTest {
    private val today = CalendarDate.parse("2026-12-28")
    private val period = Period(CalendarDate.parse("2026-12-01"), CalendarDate.parse("2026-12-31"))
    private val book = Copilot(KnowledgeBase(emptyList()))
    private val cash = Account(1, "Cash", AccountType.CASH, "IQD")
    private val bank = Account(2, "FIB bank", AccountType.BANK, "IQD")
    private val box = Account(3, "Savings box", AccountType.SAVINGS, "IQD")
    private fun category(id: Long, name: String, parent: Long? = null, kind: CategoryKind = CategoryKind.EXPENSE) = Category(id, parent, name, kind)
    private val categories = listOf(
        category(10, "Dining"), category(11, "Coffee", 10), category(12, "Transport"), category(13, "Fuel", 12), category(14, "Entertainment"), category(15, "Phone and internet"), category(16, "Groceries"), category(17, "Rent"),
        category(18, "Savings"), category(20, "Salary", kind = CategoryKind.INCOME),
    )
    private fun buy(id: Long, ago: Int, payee: String, amount: Long, category: Long?, note: String = "", type: TxType = TxType.EXPENSE) =
        Transaction(id, type, 1, if (type == TxType.INCOME) amount else -amount, "IQD", today.plusDays(-ago), today.plusDays(-ago).epochDay * 86_400_000 + 36_000_000, category, payee, note)
    private val transactions = listOf(
        buy(9, 0, "Noori Food", 7_000, 10), buy(8, 1, "Corner Cafe", 3_500, 11), buy(7, 1, "Market", 42_000, 16, "weekly shopping"), buy(6, 2, "Corner Cafe", 3_500, 11), buy(5, 3, "Total station", 30_000, 13),
        buy(4, 3, "Bolt", 5_000, 12), buy(3, 3, "Bolt", 6_000, 12), buy(1, 20, "Company", 1_500_000, 20, type = TxType.INCOME),
    )
    private fun limit(id: Long, category: Long, name: String, amount: Long) = BudgetPlanner.view(Budget(id, name, listOf(category), amount, RolloverMode.NONE, period.start), analytics, BudgetCycle.Monthly(1), period, today)
    private val analytics = Analytics(listOf(cash, bank, box), categories, transactions)
    private val rent = RecurringItem(5, "Rent", TxType.EXPENSE, 400_000, 1, categoryId = 17, recurrence = Recurrence(Frequency.MONTHLY, 1, CalendarDate.parse("2026-12-05")), nextDate = CalendarDate.parse("2027-01-05"))
    private val trip = Goal(4, "Vacation", GoalKind.SAVINGS, 2_000_000)
    private val context = FinanceContext(
        today, period, BudgetCycle.Monthly(1), "IQD", analytics, transactions, listOf(cash, bank, box).map { AccountBalance(it, 500_000, 500_000, 500_000) },
        listOf(limit(1, 12, "Transport", 200_000), limit(2, 14, "Entertainment", 150_000), limit(3, 18, "Savings", 300_000), limit(4, 10, "Dining", 100_000)),
        listOf(trip), listOf(Debt(6, "Car loan", 4_000_000, 0, 200_000)), listOf(rent),
        SafeToSpendPlanner.compute(analytics, listOf(cash, bank, box), listOf(rent), listOf(trip), period, today, 0, 0) { _, a -> a }, categories,
    )
    private val lunch = QuickShortcut(7, "Noori Food", TxType.EXPENSE, 7_000, 1, 10, "Noori Food", currency = "IQD")
    private val tea = QuickShortcut(8, "Tea house", TxType.EXPENSE, 1_000, 1, 11, "Tea house", currency = "IQD")
    private val list = ShoppingList(1, "Bazaar")
    private val records = Records(
        listOf(lunch, tea), listOf(list), listOf(ShoppingItem(1, 1, "Tomatoes"), ShoppingItem(2, 1, "Onions"), ShoppingItem(3, 1, "Rice", checked = true)),
        mapOf(AppSetting.THEME to "SYSTEM", AppSetting.HIDE_BALANCES to "false", AppSetting.LANGUAGE to "en", AppSetting.SUMMARY to "WEEKLY"),
    )

    private inline fun <reified T> assertIs(x: Any?): T { assertTrue(x is T, "$x"); return x as T }

    /** Stands in for the money finder of the parsing module: plain figures with thousands separators. */
    private fun figures(s: String) = Regex("""(?<![\p{L}\d-])\d{1,3}(?:,\d{3})+|(?<![\p{L}\d-])\d+(?![\d%\p{L}-]|\s*%)""").findAll(s).map { Figure(it.value.replace(",", "").toLong(), it.range.first, it.range.last + 1) }.toList()
    private fun ask(s: String, last: Any? = null) = book.commands.read(s, context, records, last, ::figures)
    private fun plan(s: String, last: Any? = null) = assertNotNull(ask(s, last), s).also { assertEquals(emptyList(), it.problems, s) }
    private fun one(s: String) = plan(s).changes.also { assertEquals(1, it.size, "$s -> $it") }[0]
    private inline fun <reified T : Any> row(s: String): Pair<T?, T?> = assertIs<Change.Row>(one(s)).let { it.before as T? to it.after as T? }
    private fun limits(s: String) = plan(s).changes.map { assertIs<Change.Limit>(it) }.associate { it.name to (it.before to it.after) }

    @Test fun tasksOpenTheRightPlace() {
        val c = context
        fun route(q: String) = (AppTasks.read(q, c)?.proposals?.single() as? ActionProposal.Open)?.destination
        assertEquals("outings?people=12&receipt=1", route("Create a 12-person outing from my last receipt"))
        assertEquals("outings?people=12&receipt=1", route("make a twelve person outing from the last receipt"))
        assertEquals("outings?people=5&receipt=0", route("start an outing for 5 people")); assertEquals("outings?people=4&receipt=1", route("سوي طلعة ٤ اشخاص من آخر فاتورة"))
        assertEquals("vault", route("open my ids vault")); assertEquals("cards", route("show my loyalty cards")); assertEquals("subscriptions", route("Open subscriptions"))
        assertNull(AppTasks.read("How much did I spend on food this week?", c)); assertNull(AppTasks.read("change my Noori Food shortcut to 8,000 IQD", c)); assertNull(AppTasks.read("show my spending by shop", c)); assertNull(AppTasks.read("open an account at the bank", c))
    }

    /** The four sentences of the specification, each through the same doors as in the app. */
    @Test fun spokenQuestionsReachTheirTools() {
        val c = context
        fun answer(q: String) = AppTasks.read(q, c) ?: book.answer(q, c)
        assertTrue(answer("How much did I spend on food this week?").let { !it.open && it.messages.isNotEmpty() })
        val ahead = answer("What are my projected spendings for the next 7 months?"); assertTrue(!ahead.open && "look ahead" in ahead.messages[0].key, "a forecast, which needs a finished month")
        assertEquals(lunch.copy(amount = 8_000), row<QuickShortcut>("Change my Noori Food shortcut to 8,000 IQD").second)
        // Subscriptions are added up for the year.
        val tv = rent.copy(id = 9, name = "Netflix", amount = 10_000, subscription = true)
        val a = AppTasks.read("how much do my subscriptions cost me", c.copy(recurring = listOf(rent, tv)))!!
        assertEquals(listOf(Arg.Count(1), Arg.Money(10_000), Arg.Money(120_000)), a.messages.single().args)
    }

    @Test fun theExamplesOfTheOwner() {
        assertEquals(lunch to lunch.copy(amount = 8_000, note = "lunch meal"), row<QuickShortcut>("Change my Noori Food shortcut to 8,000 IQD and add note 'lunch meal'"))
        val coffee = transactions.first { it.id == 8L }
        assertEquals(coffee to coffee.copy(note = "with friends", categoryId = 10), row<Transaction>("Edit yesterday's coffee expense note to 'with friends' and move it to Dining Out"))
        // 18% of 1,500,000.
        assertEquals(mapOf("Transport" to (200_000L to 270_000L), "Entertainment" to (150_000L to 100_000L), "Savings" to (300_000L to 350_000L)), limits("Raise my Transportation limit to 18% and move 50,000 IQD from Entertainment to Savings"))
        val three = plan("Update my recurring rent bill to 450,000, rename category Entertainment to Fun, or check off tomatoes on my Bazaar list").changes
        assertEquals(listOf<Any?>(rent.copy(amount = 450_000), categories.first { it.id == 14L }.copy(name = "Fun"), records.items[0].copy(checked = true)), three.map { (it as Change.Row).after })
    }

    @Test fun percentagesStayPercentages() {
        fun share(s: String) = assertIs<Change.Limit>(one(s)).let { Triple(it.name, it.after, it.shareBps) }
        for (q in listOf("Set my savings goal to 15%", "set my monthly savings to 15%", "save 15% of my income every month", "set savings limit to 15%", "put 15% of my salary into savings every month")) assertEquals(Triple("Savings", 225_000L, 1_500L as Long?), share(q), q)
        assertEquals(Triple("Transport", 150_000L, 1_000L as Long?), share("make my transport limit 10% of my income"))
        // A change by a percentage is an amount, not a share of the income.
        assertEquals(Triple("Transport", 220_000L, null), share("raise my transport limit by 10%"))
    }

    @Test fun entriesAreFoundByDayPlaceAndPrice() {
        fun after(s: String) = row<Transaction>(s).second!!
        assertEquals(4_000L * -1, after("change yesterday's coffee to 4,000").amount)
        assertEquals(8, after("change the last coffee to 4,000").id)
        assertEquals(12, after("move the 42,000 expense to Transport").categoryId)
        assertEquals("Corner Shop", after("change the shop of yesterday's coffee to \"Corner Shop\"").payee)
        assertEquals(CalendarDate.parse("2026-12-25"), after("change the date of my last coffee to 2026-12-25").date)
        assertEquals(2, after("move yesterday's coffee to FIB bank").accountId)
        assertEquals("", after("remove the note from the market entry").note)
        assertEquals("bus was late", after("add note bus was late to my last bolt").note)
        assertEquals("ran out of cash", after("add a note 'ran out of cash'").note)
        // The figures of the entry follow in the main currency too.
        assertEquals(-4_000, after("change yesterday's coffee to 4,000").baseAmount)
        assertEquals(transactions.first { it.id == 7L } to null, row<Transaction>("delete yesterday's market expense"))
    }

    @Test fun severalThatFitAreAskedAbout() {
        val p = assertNotNull(ask("delete the bolt payment on this month"))
        assertEquals(listOf(4L, 3L), p.choices.map { ((it as Change.Row).before as Transaction).id }); assertEquals(emptyList(), p.changes)
        assertEquals(listOf(12L to 10L, 12L to 10L), plan("move all bolt expenses to Dining").changes.map { (it as Change.Row).let { r -> (r.before as Transaction).categoryId!! to (r.after as Transaction).categoryId!! } })
        val a = book.commands.answer(p, context)
        assertEquals(2, a.proposals.size); assertIs<ActionProposal.Apply>(a.proposals[0])
    }

    @Test fun limitsGoUpAndDown() {
        assertEquals(mapOf("Dining" to (100_000L to 120_000L)), limits("set the dining limit to 120,000"))
        assertEquals(mapOf("Dining" to (100_000L to 125_000L)), limits("raise my dining budget by 25,000"))
        assertEquals(mapOf("Dining" to (100_000L to 90_000L)), limits("lower my dining budget by 10%"))
        assertEquals(mapOf("Groceries" to (0L to 250_000L)), limits("add a limit of 250,000 for groceries"))
        assertEquals(mapOf("Dining" to (100_000L to 0L)), limits("remove the dining limit"))
        assertEquals(mapOf("Savings" to (300_000L to 400_000L)), limits("set my savings limit to 400,000"))
        assertEquals(mapOf("Dining" to (100_000L to 187_500L)), limits("set dining to 12.5%"))
        // Two steps on one limit count one after the other.
        assertEquals(mapOf("Dining" to (100_000L to 130_000L)), limits("set the dining limit to 120,000 and raise it by 10,000"))
        assertTrue(ask("move 500,000 from entertainment to dining")!!.let { it.changes.isEmpty() && it.problems.size == 1 }, "more than there is")
        assertTrue(ask("move 5,000 from groceries to dining")!!.problems.single().key.contains("no monthly limit"))
    }

    @Test fun moneyMovesBetweenAccounts() {
        val m = assertIs<Change.Move>(one("transfer 50,000 from Cash to FIB bank")); assertEquals(Triple(1L, 2L, 50_000L), Triple(m.from.id, m.to?.id, m.amount))
        val s = assertIs<Change.Move>(one("put 25,000 in savings")); assertEquals(listOf(1L, 3L), listOf(s.from.id, s.to?.id))
        val g = assertIs<Change.Move>(one("save 30,000 to my vacation goal")); assertEquals(4, g.goal?.id); assertNull(g.to)
        val b = assertIs<Change.Balance>(one("set my cash account balance to 480,000")); assertEquals(500_000L to 480_000L, b.before to b.after)
    }

    @Test fun otherRecords() {
        assertEquals(CalendarDate.parse("2026-12-30"), row<RecurringItem>("change the date of my rent bill to 2026-12-30").second!!.nextDate)
        assertEquals(false, row<RecurringItem>("pause my rent bill").second!!.active)
        assertEquals("Holiday", row<Goal>("rename my vacation goal to Holiday").second!!.name)
        assertEquals(2_500_000, row<Goal>("raise my vacation goal to 2,500,000").second!!.target)
        assertEquals(3_800_000, row<Debt>("change my car loan to 3,800,000").second!!.balance)
        assertEquals(tea to null, row<QuickShortcut>("delete the tea house shortcut"))
        assertEquals(10, row<QuickShortcut>("move the tea house shortcut to Dining").second!!.categoryId)
        assertEquals(listOf(true, true), plan("tick off tomatoes and onions").changes.map { ((it as Change.Row).after as ShoppingItem).checked })
        assertEquals(false, row<ShoppingItem>("untick rice").second!!.checked)
        assertEquals(listOf("milk", "Eggs"), plan("add milk and Eggs to my bazaar list").changes.map { ((it as Change.Row).after as ShoppingItem).name })
    }

    @Test fun newRecords() {
        val s = row<QuickShortcut>("add a shortcut Falafel 2,500 for Dining").second!!; assertEquals(listOf<Any?>("Falafel", 2_500L, 10L, 1L), listOf(s.name, s.amount, s.categoryId, s.accountId))
        val c = row<Category>("create a category called Pets under Groceries").second!!; assertEquals("Pets" to 16L, c.name to c.parentId)
        val b = row<RecurringItem>("add a monthly bill Netflix 15,000 on the 5th").second!!; assertEquals(listOf<Any?>("Netflix", 15_000L, CalendarDate.parse("2027-01-05")), listOf(b.name, b.amount, b.nextDate))
        val g = row<Goal>("add a goal New laptop 900,000 by june").second!!; assertEquals(listOf<Any?>("New laptop", 900_000L, CalendarDate.parse("2027-06-01")), listOf(g.name, g.target, g.due))
        assertEquals("Ahmed" to 60_000L, row<Debt>("add a debt called Ahmed 60,000").second!!.let { it.name to it.balance })
    }

    @Test fun settingsButNoLocks() {
        assertEquals(Change.Setting(AppSetting.THEME, "SYSTEM", "DARK"), one("switch to dark mode")); assertEquals(Change.Setting(AppSetting.HIDE_BALANCES, "false", "true"), one("hide my balances"))
        assertEquals(Change.Setting(AppSetting.LANGUAGE, "en", "ar"), one("change the language to Arabic")); assertEquals(Change.Setting(AppSetting.SUMMARY, "WEEKLY", "OFF"), one("turn off the summary"))
        val p = ask("turn off the app lock")!!; assertEquals(emptyList(), p.changes); assertTrue(p.problems.single().key.startsWith("For your safety"))
        assertIs<ActionProposal.Open>(book.commands.answer(p, context).proposals.single())
    }

    @Test fun itStandsForWhatWasSaidBefore() {
        val first = plan("change my Noori Food shortcut to 8,000")
        assertEquals(9_000, ((plan("make it 9,000", first.subject).changes.single() as Change.Row).after as QuickShortcut).amount)
    }

    @Test fun arabicWorksToo() {
        assertEquals(8_000, row<QuickShortcut>("غيّر اختصار Noori Food إلى 8,000").second!!.amount)
        assertEquals(mapOf("Dining" to (100_000L to 120_000L)), limits("ارفع حد Dining إلى 120,000"))
        assertEquals("مع الأصدقاء", row<Transaction>("أضف ملاحظة \"مع الأصدقاء\" إلى آخر Coffee").second!!.note)
        assertEquals(listOf(8_000L, "وجبة"), row<QuickShortcut>("غيّر اختصار Noori Food إلى 8,000 وأضف ملاحظة \"وجبة\"").second!!.let { listOf(it.amount, it.note) })
    }

    @Test fun questionsAreLeftToTheRest() {
        for (q in listOf("How much did I spend on coffee?", "how do I change my password", "Chart of my spending by weekday", "can I afford 300,000", "paid 7,000 at Noori Food", "add 5,000 coffee", "move my data to a new phone", "show my cash flow", "delete my account forever and everything", "what is my dining limit", "set up a new phone", "make it yellow", "change my mind"))
            assertTrue(ask(q).let { it == null || it.changes.isEmpty() || q.startsWith("delete my account") }, "$q -> ${ask(q)?.changes}")
    }

    @Test fun everyStepCanBeShown() {
        val p = plan("Change my Noori Food shortcut to 8,000 and add note 'lunch meal' and raise my dining limit to 18%")
        val lines = p.changes.flatMap { Changes.diff(it, context) }
        assertEquals(listOf("Amount", "Note", "Monthly limit", "Share of income"), lines.map { it.field })
        assertEquals(listOf<Arg?>(Arg.Money(7_000, "IQD"), null, Arg.Money(100_000), null), lines.map { it.before })
        assertEquals(listOf<Arg?>(Arg.Money(8_000, "IQD"), Arg.Text("lunch meal"), Arg.Money(270_000), Arg.Percent(1_800)), lines.map { it.after })
        assertEquals(1, book.commands.answer(p, context).proposals.size)
    }
}
