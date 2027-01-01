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
import kotlin.test.assertFalse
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
        SafeToSpendPlanner.compute(analytics, listOf(cash, bank, box), listOf(rent), listOf(trip), period, today), categories,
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
        assertEquals(listOf(Arg.Money(10_000), Arg.Money(120_000)), a.messages.single().args)
    }

    private fun debt(q: String) = assertIs<Debt>(assertIs<Change.Row>(one(q)).after)

    /** "Make me a debt of X and take X monthly for 9 months" was answered with an average of the spending. */
    @Test fun aDebtInPlainWordsBecomesADebt() {
        val next = today.plusMonths(1)
        for (q in listOf("make me a debt of 900,000 IQD and take 100,000 monthly for 9 months", "Make me a debt of 900,000 and take 100,000 a month for 9 months", "add a debt of 900,000 over 9 months", "create a loan 100,000 per month for 9 months", "make me a debt of 100,000 IQD and take 100,000 monthly for 9 months", "please set up a debt of 900,000, 100,000 every month"))
            debt(q).let { assertEquals(listOf<Any?>(900_000L, 100_000L, next, false, "Debt"), listOf(it.balance, it.minimum, it.nextDue, it.lent, it.name), q) }
        debt("I borrowed 500,000 from Ahmed and I pay 50,000 a month starting the 5th").let { assertEquals(listOf<Any?>("Ahmed", 500_000L, 50_000L, CalendarDate.parse("2027-01-05"), 5), listOf(it.name, it.balance, it.minimum, it.nextDue, it.dueDay)) }
        debt("add a car loan of 4,800,000 for 4 years").let { assertEquals(listOf<Any?>("Car loan", 4_800_000L, 100_000L), listOf(it.name, it.balance, it.minimum)) }
        debt("I lent Sara 200,000 until 5 March").let { assertEquals(listOf<Any?>("Sara", 200_000L, 0L, CalendarDate.parse("2027-03-05"), true), listOf(it.name, it.balance, it.minimum, it.nextDue, it.lent)) }
        assertEquals(today.plusMonths(2), debt("I lent Omar 60,000, back in 2 months").nextDue)
        debt("أضف دين 900,000 من أحمد 100,000 شهريا لمدة 9 أشهر").let { assertEquals(listOf<Any?>("أحمد", 900_000L, 100_000L), listOf(it.name, it.balance, it.minimum)) }
        // Named accounts move the money as well.
        assertIs<Change.Loan>(one("I lent Sara 200,000 from cash")).let { assertEquals(listOf<Any?>("Sara", 200_000L, 1L), listOf(it.debt.name, it.debt.balance, it.accountId)) }
        assertNull(ask("how much debt do I have?")); assertNull(ask("what is a loan?"))
    }

    @Test fun moneyComesBackAndDebtsArePaid() {
        val sara = Debt(31, "Sara", 200_000, 0, 0, lent = true)
        fun pay(q: String) = assertIs<Change.PayDebt>(assertNotNull(book.commands.read(q, context, records.copy(lent = listOf(sara)), null, ::figures), q).changes.single())
        assertEquals(listOf<Any>(31L, 50_000L, true, 1L), pay("Sara paid me back 50,000").let { listOf(it.id, it.amount, it.lent, it.accountId) })
        assertEquals(200_000L, pay("mark Sara as repaid").amount); assertEquals(200_000L, pay("Sara returned the money").amount); assertEquals(200_000L, pay("Sara paid me back 900,000").amount)
        assertEquals(listOf<Any>(6L, 300_000L, false, 2L), pay("pay 300,000 off my car loan from FIB bank").let { listOf(it.id, it.amount, it.lent, it.accountId) })
        assertEquals(200_000L, pay("pay my car loan").amount)
    }

    @Test fun installmentsSayTheirPartsStartAndCurrency() {
        fun new(q: String) = assertIs<Installment>(assertIs<Change.Row>(one(q)).after)
        new("make me an installment iPhone 100,000 a month for 12 months").let { assertEquals(listOf<Any>("iPhone", 1_200_000L, 12), listOf(it.name, it.total, it.count)) }
        new("create an installment for Fridge of 600,000 in 6 months starting the 10th").let { assertEquals(listOf<Any>("Fridge", 600_000L, 6, CalendarDate.parse("2027-01-10")), listOf(it.name, it.total, it.count, it.every.anchor)) }
        // 1,200 dollars at 1,300: kept in dollars, counted in dinars.
        val dollars = { s: String -> figures(s).map { Figure(it.amount * 1_300, it.start, it.end, Foreign(it.amount * 100, "USD")) } }
        val x = assertIs<Installment>(assertIs<Change.Row>(book.commands.read("add an installment Laptop 1,200 in 12 months", context, records, null, dollars)!!.changes.single()).after)
        assertEquals(Foreign(120_000, "USD"), x.foreign); assertEquals(1_560_000L, x.total); assertEquals(10_000L, x.agreed.nextAmount)
        val d = assertIs<Debt>(assertIs<Change.Row>(book.commands.read("make me a debt of 900 and take 100 monthly for 9 months", context, records, null, dollars)!!.changes.single()).after)
        assertEquals(listOf<Any>(90_000L, 10_000L, "USD"), listOf(d.balance, d.minimum, d.currency))
    }

    @Test fun rulesInPlainWords() {
        fun rule(q: String) = assertIs<Rule>(assertIs<Change.Row>(one(q)).after).let { it.payeeContains to it.setCategoryId }
        for (q in listOf("Whenever I pay at Careem, put it under Transport", "when I buy something from Careem categorize it as Transport", "categorize Careem as Transport from now on", "create a rule: Careem -> Transport", "make me a rule that Careem goes to Transport", "always put Careem under Transport", "every time the payee is Careem, file it in Transport")) assertEquals("Careem" to 12L as Long?, rule(q), q)
        fun repeated(q: String) = assertIs<RecurringItem>(assertIs<Change.Row>(one(q)).after)
        repeated("every month on the 5th move 100,000 to savings").let { assertEquals(listOf<Any?>(TxType.TRANSFER, 100_000L, 3L, CalendarDate.parse("2027-01-05"), true), listOf(it.type, it.amount, it.toAccountId, it.nextDate, it.autoPost)) }
        repeated("pay 25,000 internet every month").let { assertEquals(listOf<Any?>(TxType.EXPENSE, "Internet", 25_000L, Frequency.MONTHLY), listOf(it.type, it.name, it.amount, it.recurrence.frequency)) }
        repeated("transfer 20,000 to my savings every week").let { assertEquals(Frequency.WEEKLY, it.recurrence.frequency) }
    }

    /** What nobody understood stays a question back, with examples. It is never an average. */
    @Test fun anOrderIsNeverAnsweredWithAverages() {
        for (q in listOf("make me a debt", "set up monthly something for my bills", "deduct from my account monthly", "create an installment", "take some monthly for 9 months")) assertTrue(book.answer(q, context).open, q)
        for (q in listOf("make me a chart of my expenses", "how much do I spend monthly on average?", "how much debt do I have?", "make a plan for my limits")) assertFalse(book.ordered(q), q)
    }

    @Test fun theDailyFigureLeadsTheAnswer() {
        val a = book.answer("How much can I spend today?", context)
        val s = context.safe
        assertTrue(a.lead)
        if (s.total > 0) { assertEquals(Msg("%1 today", Arg.Money(s.dailyAllowance)), a.messages[0]); assertEquals(Arg.Money(s.total), a.messages[1].args[0]); assertEquals(Arg.Count(s.daysRemaining.toLong()), a.messages[1].args[2]) }
        else assertEquals("Nothing left for today", a.messages[0].key)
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
        for (q in listOf("show my balance", "show me my balances")) assertTrue(ask(q).let { it == null || it.changes.isEmpty() }, q)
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

    // ---- the tools for the app itself

    private val places = listOf("home" to "Home", "transactions" to "Entries", "budgets" to "Limits", "tools" to "Tools", "insights" to "Insights", "reports" to "Reports", "subscriptions" to "Subscriptions", "vault" to "IDs Vault", "scan" to "Scan a receipt", "copilot" to "Ask Mizan", "cards" to "Loyalty & gift cards", "accounts" to "Accounts").map { Named(it.first, it.second) }
    private val cards = listOf("ACCOUNTS" to "Accounts", "SAFE" to "Safe to spend", "ACTIONS" to "Quick buttons", "LOOKS" to "Insights and reports", "PILLS" to "This month in four figures", "RECENT" to "Recent entries", "START" to "Get started", "BUDGETS" to "Budgets", "SUBSCRIPTIONS" to "Subscriptions", "GOALS" to "Goals").map { Named(it.first, it.second) }
    private val homeNow = HomeState(listOf("SAFE", "ACTIONS", "PILLS", "START", "ACCOUNTS", "RECENT", "BUDGETS", "SUBSCRIPTIONS", "GOALS", "LOOKS"), setOf("SUBSCRIPTIONS", "GOALS"))
    private val state = AppState(places, BottomTabs.DEFAULT, cards, homeNow, HomeState(cards.map { it.id }, setOf("SUBSCRIPTIONS", "GOALS")), listOf("emerald_obsidian" to "Emerald Obsidian", "pure_oled_midnight" to "Pure AMOLED", "aurora_borealis" to "Aurora Borealis", "slate_carbon" to "Slate Carbon").map { Named(it.first, it.second) }, "emerald_obsidian")
    private val full = records.copy(app = state, groups = listOf(SplitGroup(1, "Trip", "IQD", listOf("Me", "Ali", "Sara"))), installments = listOf(Installment(1, "iPhone", 1_200_000, 12, 3, Recurrence(Frequency.MONTHLY, 1, today), 1)))
    /** Stands in for the reader of sentences, which lives in another module. */
    private fun entry(text: String): Change.Entry? = figures(text).firstOrNull()?.let { f -> Change.Entry(EntryDraft(type = if ("income" in text || "received" in text) TxType.INCOME else TxType.EXPENSE, accountId = 1, amount = f.amount, date = today, utcMillis = 0, payee = Regex("(?:for|at) ([A-Z]\\w+(?: [A-Z]\\w+)*)").find(text)?.groupValues?.get(1).orEmpty()), "IQD") }
    private fun tool(q: String, from: FinanceContext = context) = book.commands.read(q, from, full, null, ::figures, ::entry)
    private fun run(q: String, from: FinanceContext = context): List<Change> = assertNotNull(tool(q, from), q).also { assertEquals(emptyList(), it.problems, q); assertTrue(it.changes.isNotEmpty(), q) }.changes
    private inline fun <reified T : Change> done(q: String, from: FinanceContext = context): T = assertIs<T>(run(q, from).also { assertEquals(1, it.size, "$q -> $it") }[0]).also { assertTrue(book.commands.direct(tool(q, from)!!), "$q is done at once") }

    @Test fun addAllCategories() {
        for (q in listOf("add all categories", "Add all the ready categories", "restore all default categories", "restore default categories", "show all hidden categories", "bring back all categories", "please add every category", "أضف كل الفئات", "add all categories and subcategories")) {
            val p = done<Change.Ready>(q).plan
            assertTrue(p.add.size > 20, q); assertEquals(emptySet(), p.hide)
            assertTrue(Changes.diff(Change.Ready(p), context).isNotEmpty())
        }
        var id = 1_000L
        val everything = Starter.library.flatMap { x -> val top = ++id; listOf(Category(id = top, name = x.name, kind = x.kind)) + x.children.map { Category(id = ++id, parentId = top, name = it.name, kind = x.kind) } }
        assertEquals("All ready categories are in your list already.", tool("add all categories", context.copy(categories = everything))!!.problems.single().key)
    }

    @Test fun aCategoryWithItsKindAndLimit() {
        done<Change.NewCategory>("Add category Pets under Needs with limit 200,000 IQD").let { assertEquals(listOf<Any?>("Pets", app.mizan.core.math.Bucket.NEEDS, 200_000L), listOf(it.category.name, it.category.bucket, it.limit)) }
        done<Change.NewCategory>("create a category called Car wash with a limit of 10%").let { assertEquals(listOf<Any?>("Car wash", 150_000L, 1_000L), listOf(it.category.name, it.limit, it.shareBps)) }
        assertEquals("Pets", done<Change.NewCategory>("add a category \"Pets\" under wants").category.name)
        assertEquals("Pets" to 16L, (done<Change.Row>("add category Pets under Groceries").after as Category).let { it.name to it.parentId })
    }

    @Test fun removeCategory() {
        assertEquals(true, (done<Change.Row>("hide Groceries").after as Category).archived); assertEquals(true, (done<Change.Row>("hide the category Phone and internet").after as Category).archived)
        val hidden = context.copy(categories = categories.map { if (it.id == 16L) it.copy(archived = true) else it })
        assertEquals(false, (done<Change.Row>("show the Groceries category", hidden).after as Category).archived)
        // Taking one away for good is shown first.
        val p = tool("remove category Groceries")!!; assertEquals(16L, ((p.changes.single() as Change.Row).before as Category).id); assertEquals(null, (p.changes.single() as Change.Row).after); assertEquals(false, book.commands.direct(p))
        assertEquals(12L, (done<Change.Row>("move the subcategory Coffee to Transport").after as Category).parentId)
    }

    @Test fun addExpense() {
        done<Change.Entry>("Add expense 7,000 IQD for Noori Food from Cash").draft.let { assertEquals(listOf<Any?>(TxType.EXPENSE, 7_000L, "Noori Food", 10L), listOf(it.type, it.amount, it.payee, it.categoryId), "its category is the one from last time") }
        done<Change.Entry>("add 7,000 IQD expense", context.copy(transactions = listOf(buy(99, 0, "", 1_000, 13)) + transactions)).draft.let { assertEquals(7_000L to null, it.amount to it.categoryId, "nothing was named, so nothing is guessed") }; assertEquals(5_000, done<Change.Entry>("add 5,000 coffee").draft.amount)
        assertEquals("team lunch", done<Change.Entry>("add an expense of 12,000 for lunch with note team lunch").draft.note); assertEquals("team lunch", done<Change.Entry>("spent 12,000 for lunch and add note 'team lunch'").draft.note)
        assertEquals(16L, done<Change.Entry>("add expense 30,000 under Groceries").draft.categoryId); assertEquals(30_000, done<Change.Entry>("add expense 30,000 phone bill").draft.amount)
        assertEquals(TxType.INCOME, done<Change.Entry>("add income 500,000").draft.type); assertEquals(20_000, done<Change.Entry>("I paid 20,000 for Bolt").draft.amount)
        assertEquals(listOf(5_000L, 20_000L), run("spent 5,000 on coffee and paid 20,000 for a taxi").map { (it as Change.Entry).draft.amount })
        done<Change.Entry>("split 60,000 at Carrefour into 40,000 groceries and 20,000 dining").draft.let { d -> assertEquals(60_000, d.amount); assertEquals(listOf(16L to 40_000L, 10L to 20_000L), d.splits.map { it.categoryId to it.amount }) }
        assertEquals(3L, done<Change.Move>("add 20,000 to savings").to?.id); assertEquals(4L, done<Change.Move>("add 20,000 to my vacation goal").goal?.id)
        // A limit, a shortcut and a bill stay what they are.
        assertIs<Change.Limit>(run("add a limit of 250,000 for groceries").single()); assertTrue((run("add a monthly bill Netflix 15,000").single() as Change.Row).after is RecurringItem)
    }

    @Test fun aQuestionWithAPageOpensIt() {
        val all = places + listOf("settings" to "Settings", "budgets" to "Limits", "categories" to "Categories").map { Named(it.first, it.second) }
        fun go(q: String) = AppTasks.read(q, context, all)?.go
        for (q in listOf("how much is gold today?", "Gold price", "what does silver cost now", "what is the price of 21 karat gold", "كم سعر الذهب اليوم؟", "بكم مثقال الذهب")) assertEquals("assets?focus=gold", go(q), q)
        assertEquals("rates", go("how much is the dollar today")); assertEquals("rates", go("سعر الدولار اليوم")); assertEquals("assets", go("bitcoin price"))
        assertEquals("subscriptions", go("show my subscriptions")); assertEquals("settings", go("open my settings")); assertEquals("budgets", go("show my limits")); assertEquals("divide", go("open divide money"))
        // These are about the person's own money, advice or something to change. They stay in the conversation.
        for (q in listOf("should i buy gold", "how much did i spend on gold", "how much is my gold worth", "what is an asset", "change the color to gold", "how much can i spend today")) assertNull(go(q), q)
    }

    @Test fun updateBottomToolbar() {
        assertEquals(listOf("home", "reports", "insights", "tools"), done<Change.Bar>("Put Reports and Insights on my bottom toolbar").after)
        assertEquals(listOf("home", "transactions", "reports", "tools"), done<Change.Bar>("put Reports on the bottom toolbar").after); assertEquals(listOf("home", "transactions", "vault", "tools"), done<Change.Bar>("add IDs vault to the bottom bar").after)
        assertEquals(listOf("home", "transactions", "budgets", "tools"), done<Change.Bar>("replace Insights with Limits on the bottom bar").after); assertEquals(listOf("copilot", "transactions", "insights", "tools"), done<Change.Bar>("put Ask Mizan first on the bottom bar").after)
        assertEquals(4, done<Change.Bar>("remove Insights from the bottom bar").after.toSet().size); assertEquals("The bottom bar is like that already.", tool("reset the bottom bar")!!.problems.single().key)
        assertEquals(listOf("Third place"), Changes.diff(run("put Reports on the bottom toolbar").single(), context, places.associate { it.id to it.name }).map { it.field })
        assertEquals(1, tool("put unicorns on the bottom bar")!!.problems.size)
    }

    @Test fun reorderHomeWidgets() {
        assertEquals("ACCOUNTS", done<Change.Home>("Move Accounts to the top of Home").after.shown.first())
        done<Change.Home>("Add Subscriptions widget to Home").after.shown.let { assertTrue("SUBSCRIPTIONS" in it); assertEquals("SUBSCRIPTIONS", it.last()) }
        assertTrue("START" !in done<Change.Home>("Hide Get Started").after.shown); assertTrue("BUDGETS" !in done<Change.Home>("remove Budgets from home").after.shown)
        done<Change.Home>("move recent entries below the summary on home").after.shown.let { assertEquals(it.indexOf("PILLS") + 1, it.indexOf("RECENT")) }
        done<Change.Home>("put Goals above Budgets on my home screen").after.shown.let { assertEquals(it.indexOf("BUDGETS") - 1, it.indexOf("GOALS")) }
        assertEquals(state.homeDefault.shown, done<Change.Home>("reset home").after.shown)
        assertEquals(listOf(Arg.Term("Accounts")), Changes.diff(run("Move Accounts to the top of Home").single(), context).map { it.title })
    }

    @Test fun changeTheme() {
        for (q in listOf("Switch to Pure AMOLED", "use pure amoled", "change the theme to AMOLED", "make the theme pure black", "turn on amoled mode")) assertEquals("pure_oled_midnight", done<Change.Theme>(q).after.id, q)
        assertEquals("aurora_borealis", done<Change.Theme>("Change my theme to Aurora Borealis").after.id); assertEquals("slate_carbon", done<Change.Theme>("switch to the slate carbon theme").after.id)
        assertEquals(Change.Setting(AppSetting.THEME, "SYSTEM", "DARK"), run("switch to dark mode").single())
        done<Change.Paint>("Change Cash account color to emerald").let { assertEquals(1L to "Emerald", (it.any as Account).id to it.name) }
        assertEquals("Red", done<Change.Paint>("make the color of Groceries red").name); assertEquals(4L, (done<Change.Paint>("color my vacation goal gold").any as Goal).id)
        assertEquals(1, tool("change my theme to Unicorn Dust")!!.problems.size)
    }

    @Test fun everythingElseTheAppCanDo() {
        fun new(q: String) = done<Change.Row>(q).after
        assertEquals(Installment(name = "Samsung TV", total = 900_000, count = 6, paid = 0, every = Recurrence(Frequency.MONTHLY, 1, today.plusMonths(1)), accountId = 1), new("add an installment Samsung TV 900,000 in 6 months"))
        (new("add a savings circle 100,000 with 10 people, my turn is 4") as SavingsCircle).let { assertEquals(listOf<Any>(100_000L, 10, 4), listOf<Any>(it.share, it.members, it.turn)) }
        assertEquals(listOf("Me", "Ali", "Omar"), (new("create a group Erbil trip with Ali and Omar") as SplitGroup).members); (new("add 30,000 dinner to the group Trip") as SplitCost).let { assertEquals(listOf<Any>(1L, "dinner", 30_000L, 3), listOf(it.groupId, it.title, it.amount, it.shares.size)) }
        assertEquals("Party", (new("create a shopping list called Party") as ShoppingList).name); assertEquals(CardIdea("Carrefour", "1234567890"), new("add a loyalty card Carrefour 1234567890"))
        assertEquals("PS5" to 700_000L, (new("add PS5 700,000 to my wait list") as PlannedPurchase).let { it.name to it.amount }); assertEquals("Bolt" to 12L, (new("always put Bolt under Transport") as Rule).let { it.payeeContains to it.setCategoryId })
        assertEquals("Ahmed" to 20_000L, (new("Ahmed owes me 20,000 for lunch") as Iou).let { it.person to it.amount }); assertEquals("Sara" to -5_000L, (new("I owe Sara 5,000") as Iou).let { it.person to it.amount }); assertNull(tool("how much does Ahmed owe me?"))
        assertEquals(150_000, done<Change.Rate>("set the dollar to 150,000").hundred); assertEquals(150_000, done<Change.Rate>("change the dollar rate to 1,500").hundred)
        assertEquals(45_000, done<Change.Balance>("I counted 45,000 in my cash").after); assertEquals("installment", done<Change.Pay>("pay my iPhone installment").kind)
        assertEquals(app.mizan.core.math.PlanKind.FIFTY, done<Change.Plan>("divide my income 50/30/20").after.kind); assertEquals(6_000, done<Change.Plan>("use a 60/20/20 plan").after.needs)
        assertEquals("true", (run("turn on simple mode").single() as Change.Setting).after)
        assertEquals("cards", (AppTasks.read("open loyalty cards", context, places)!!.proposals.single() as ActionProposal.Open).destination); assertEquals("reports", (AppTasks.read("open reports", context, places)!!.proposals.single() as ActionProposal.Open).destination)
        assertNull(AppTasks.read("show my spending by shop", context, places))
    }

    @Test fun severalToolsInOneSentence() {
        val l = run("add all categories, switch to Pure AMOLED and put Reports on the bottom toolbar and add expense 7,000 for Noori Food")
        assertEquals(listOf("Ready", "Theme", "Bar", "Entry"), l.map { it::class.simpleName })
        for (x in l) assertTrue(Changes.diff(x, context).isNotEmpty(), "$x")
    }

    @Test fun questionsStayQuestionsWithTheTools() {
        for (q in listOf("How much did I spend on coffee?", "show my spending by shop", "show me a chart of groceries", "where does my money go", "can I afford 300,000", "count my expenses this month", "what is on my home", "use case of buckets", "give me a joke", "how do I change the theme", "show insights for december", "show goals", "show my budgets"))
            assertTrue(tool(q).let { it == null || it.changes.isEmpty() && it.problems.isEmpty() }, "$q -> ${tool(q)?.changes} ${tool(q)?.problems}")
    }

    @Test fun theToolsKnowArabic() {
        assertTrue(done<Change.Ready>("أضف كل الفئات").plan.add.isNotEmpty()); assertEquals("reports", done<Change.Bar>("ضع التقارير على الشريط السفلي").after[2]); assertEquals("ACCOUNTS", done<Change.Home>("انقل الحسابات إلى أعلى الرئيسية").after.shown.first())
        assertEquals("pure_oled_midnight", done<Change.Theme>("غيّر المظهر إلى أسود").after.id); assertEquals(7_000, done<Change.Entry>("أضف مصروف 7,000 غداء").draft.amount); assertEquals(true, (done<Change.Row>("أخف Groceries").after as Category).archived)
    }
}
