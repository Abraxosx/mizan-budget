package app.mizan.budget.data

import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Budget
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.FamilyKind
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.Installment
import app.mizan.core.domain.Outing
import app.mizan.core.domain.OutingPerson
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.SavingsCircle
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.Starter
import app.mizan.core.domain.StarterTemplate
import app.mizan.core.domain.TxType
import app.mizan.core.math.BillItem
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Frequency
import app.mizan.core.math.Recurrence
import app.mizan.core.math.SmallNotes
import app.mizan.core.math.TimeRanges
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A pretend household to look around in: five months of entries, bills, limits, a goal, an installment plan, a savings circle and a
 * small family. It only ever lives in a ledger that was empty, starts fresh with every start of the app and is wiped before the real setup.
 */
class DemoHousehold(
    private val db: MizanDatabase, private val ledger: RoomLedgerRepository, private val planning: RoomPlanningRepository, private val shopping: RoomShoppingRepository,
    private val together: RoomTogetherRepository, private val family: FamilyRepository, private val settings: SettingsStore,
) {
    private val lock = Mutex()

    /** Never over somebody's own entries. */
    suspend fun start(text: (String) -> String, currency: String): Boolean = lock.withLock {
        val s = settings.now()
        if (s.onboarded && !s.demo || !s.demo && ledger.accounts().first().isNotEmpty()) return@withLock false
        // Marked first: whatever is cut short from here on is demo data and gets wiped again.
        settings.update { it.copy(demo = true, baseCurrency = currency, tourSeen = true, startHidden = true, seenVersion = app.mizan.budget.BuildConfig.VERSION_CODE, template = StarterTemplate.FIFTY_THIRTY_TWENTY.name) }
        fill(text, currency)
        settings.update { it.copy(onboarded = true) }
        true
    }

    /** Back to how it was. What somebody changed in the demo is not kept. */
    suspend fun again(text: (String) -> String) = lock.withLock { if (settings.now().demo) fill(text, settings.now().baseCurrency) }

    /** Everything pretended is gone, and the first start begins for real. */
    suspend fun leave() = lock.withLock {
        val s = settings.now()
        if (!s.demo) return@withLock
        settings.update { it.copy(onboarded = false) }
        wipe()
        settings.update { old -> AppSettings().copy(language = old.language, theme = old.theme, baseCurrency = old.baseCurrency, easternDigits = old.easternDigits, homeLayout = old.homeLayout, homeTidied = old.homeTidied,
            accountEmail = old.accountEmail, accountReady = old.accountReady, accountSeparate = old.accountSeparate, accountProblem = old.accountProblem, accountBackup = old.accountBackup, accountServer = old.accountServer, accountLater = old.accountLater, accountKeyHere = old.accountKeyHere, accountLoading = old.accountLoading) }
    }

    private suspend fun wipe() = withContext(Dispatchers.IO) { db.clearAllTables() }

    private suspend fun fill(text: (String) -> String, currency: String) {
        wipe()
        var unit = 1L
        repeat(Currencies.of(currency).decimals) { unit *= 10 }
        if (SmallNotes.thousands(unit, currency) != null) unit *= 1_000
        val today = Clock.today()
        val now = Clock.now()
        fun at(d: CalendarDate, hour: Int) = now - now.mod(86_400_000L) - d.daysUntil(today) * 86_400_000L + (hour - 3).coerceIn(0, 23) * 3_600_000L
        val month = TimeRanges.monthOf(today).start
        val first = month.plusMonths(-4)

        ledger.addCategories(Starter.setup(StarterTemplate.FIFTY_THIRTY_TWENTY).categories)
        val all = ledger.categories().first()
        fun c(name: String) = all.firstOrNull { it.name == name }?.id
        suspend fun account(name: String, type: AccountType, opening: Long, color: Long, savings: Boolean = false) = ledger.saveAccount(Account(name = text(name), type = type, currency = currency, openingBalance = opening * unit, color = color.toInt(), savings = savings))
        val cash = account("Cash", AccountType.CASH, 300, 0xFF2E7D6B)
        val bank = account("Bank", AccountType.BANK, 1_200, 0xFF3F7CAC)
        val card = account("Credit card", AccountType.CARD, 0, 0xFF7A6BC4)
        val saved = account("Savings", AccountType.SAVINGS, 900, 0xFF2A9D8F, savings = true)

        val drafts = ArrayList<EntryDraft>()
        fun add(type: TxType, account: Long, amount: Long, day: CalendarDate, category: String?, payee: String, hour: Int = 12, note: String = "", to: Long? = null) {
            if (day <= today && amount > 0) drafts += EntryDraft(type = type, accountId = account, amount = amount * unit, date = day, utcMillis = at(day, hour), categoryId = category?.let(::c), payee = if (payee.isEmpty()) "" else text(payee), note = if (note.isEmpty()) "" else text(note), toAccountId = to)
        }
        // The same figures every time, so that nothing surprises whoever shows it to somebody.
        val dice = Random(7)
        var m = first
        while (m <= today) {
            add(TxType.INCOME, bank, 2_400, m, "Base pay", "Salary", 9)
            add(TxType.TRANSFER, bank, 250, m.plusDays(1), null, "", 10, to = saved)
            add(TxType.TRANSFER, bank, 400, m.plusDays(1), null, "", 11, to = cash)
            add(TxType.EXPENSE, bank, 650, m.plusDays(1), "Rent", "Rent", 9)
            add(TxType.EXPENSE, bank, 45, m.plusDays(4), "Internet", "Internet", 9)
            add(TxType.EXPENSE, bank, 60L + dice.nextInt(30), m.plusDays(6), "Electricity", "Electricity", 9)
            add(TxType.EXPENSE, card, 12, m.plusDays(8), "Video streaming", "Video streaming", 9)
            add(TxType.EXPENSE, card, 35, m.plusDays(2), "Gym", "Gym", 18)
            repeat(TimeRanges.monthOf(m).days) { i ->
                val d = m.plusDays(i)
                if (i % 3 == 0) add(TxType.EXPENSE, if (i % 2 == 0) card else cash, 28L + dice.nextInt(40), d, "Groceries", "Supermarket", 17)
                if (dice.nextInt(3) == 0) add(TxType.EXPENSE, cash, 3L + dice.nextInt(4), d, "Coffee", "Coffee shop", 8)
                if (i % 7 == 5) add(TxType.EXPENSE, card, 25L + dice.nextInt(35), d, "Restaurants", "Family restaurant", 20)
                if (i % 9 == 4) add(TxType.EXPENSE, card, 40L + dice.nextInt(10), d, "Fuel", "Fuel station", 16)
                if (i == 12) add(TxType.EXPENSE, card, 45L + dice.nextInt(80), d, "Clothes", "Clothes shop", 18)
                if (i == 19) add(TxType.EXPENSE, cash, 20L + dice.nextInt(20), d, "Medicine", "Pharmacy", 11)
                if (i == 15) add(TxType.EXPENSE, cash, 15, d, "Donations", "Charity box", 13)
            }
            add(TxType.TRANSFER, bank, 420, m.plusDays(24), null, "", 10, to = card)
            m = m.plusMonths(1)
        }
        drafts.lastOrNull { it.payee == text("Supermarket") }?.let { x -> drafts[drafts.indexOf(x)] = x.copy(note = text("Food for the weekend with my parents")) }
        ledger.saveAll(drafts)

        suspend fun bill(name: String, amount: Long, account: Long, category: String, day: Int, subscription: Boolean = false) {
            val start = first.plusDays(day)
            val recurrence = Recurrence(Frequency.MONTHLY, 1, start)
            recurrence.nextOnOrAfter(today.plusDays(1))?.let { next -> planning.saveRecurring(RecurringItem(name = text(name), type = TxType.EXPENSE, amount = amount * unit, accountId = account, categoryId = c(category), recurrence = recurrence, nextDate = next, subscription = subscription)) }
        }
        bill("Rent", 650, bank, "Rent", 1); bill("Internet", 45, bank, "Internet", 4); bill("Electricity", 75, bank, "Electricity", 6); bill("Video streaming", 12, card, "Video streaming", 8, true); bill("Gym", 35, card, "Gym", 2, true)
        listOf("Groceries" to 520L, "Dining" to 260L, "Vehicle" to 200L, "Shopping" to 150L).forEach { (name, limit) -> c(name)?.let { planning.saveBudget(Budget(name = name, categoryIds = listOf(it), limit = limit * unit, startDate = first)) } }
        val goal = planning.saveGoal(Goal(name = text("Vacation"), kind = GoalKind.SAVINGS, target = 1_800 * unit, monthly = 150 * unit, due = today.plusMonths(8), color = 0xFF3B8EA5.toInt()))
        for (i in 0..3) planning.contribute(goal, 160 * unit, first.plusMonths(i).plusDays(3))
        planning.saveShortcut(QuickShortcut(name = text("Coffee"), type = TxType.EXPENSE, amount = 4 * unit, accountId = cash, categoryId = c("Coffee")))
        planning.saveShortcut(QuickShortcut(name = text("Fuel"), type = TxType.EXPENSE, amount = 45 * unit, accountId = card, categoryId = c("Fuel")))

        // Everything due so far is paid, whatever day the demo is opened on.
        fun rounds(from: CalendarDate) = generateSequence(from) { it.plusMonths(1) }.takeWhile { it <= today }.count()
        together.saveInstallment(Installment(name = text("Phone"), total = 960 * unit, count = 12, paid = rounds(first.plusDays(14)), every = Recurrence(Frequency.MONTHLY, 1, first.plusDays(14)), accountId = bank, categoryId = c("Phones and gadgets")))
        together.saveCircle(SavingsCircle(name = text("Circle at work"), share = 100 * unit, members = 10, turn = 7, paid = rounds(first.plusDays(9)), every = Recurrence(Frequency.MONTHLY, 1, first.plusDays(9)), accountId = bank))
        val friends = listOf("Me", "Sara", "Omar").map { OutingPerson(text(it)) }
        together.saveOuting(Outing(name = text("Dinner with friends"), date = today.plusDays(-2), currency = currency, people = friends, tax = 0, service = 6 * unit, createdAt = now, items = listOf(
            BillItem(text("Grilled chicken"), 2, 12 * unit, setOf(0, 1)), BillItem(text("Pizza"), 1, 15 * unit, setOf(2)), BillItem(text("Salad"), 1, 6 * unit, setOf(0, 1, 2)), BillItem(text("Juice"), 3, 5 * unit, setOf(0, 1, 2)),
        )))
        val list = shopping.saveList(ShoppingList(name = text("Weekly shopping"), categoryId = c("Groceries"), createdAt = now))
        listOf("Tomatoes" to 3L, "Bread" to 2L, "Rice" to 14L, "Milk" to 3L).forEachIndexed { i, (name, price) -> shopping.saveItem(ShoppingItem(listId = list, name = text(name), price = price * unit, checked = i == 1)) }

        family.createDemo(text("Demo family"), listOf(text("Parent one"), text("Parent two"), text("Child")), currency)
        suspend fun shared(kind: FamilyKind, amount: Long, category: String, days: Int, own: Boolean) = family.add(FamilyOp.ENTRY, mapOf("kind" to kind.name, "amount" to "${amount * unit}", "date" to maxOf(today.plusDays(-days), month).toString(), "category" to text(category), "own" to if (own) "1" else "0"))
        shared(FamilyKind.INCOME, 2_400, "Salary", 20, false); shared(FamilyKind.EXPENSE, 340, "Groceries", 3, true); shared(FamilyKind.EXPENSE, 90, "Transport", 1, false)
        family.add(FamilyOp.BUDGET, mapOf("name" to text("Groceries"), "category" to text("Groceries"), "limit" to "${520 * unit}", "warn" to "8000", "children" to "1"))
        family.add(FamilyOp.GOAL, mapOf("name" to text("Vacation"), "target" to "${1_800 * unit}", "children" to "1"))
    }
}
