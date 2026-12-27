package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.fullName
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.FxQuote
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.ActionProposal
import app.mizan.core.domain.BudgetIdeas
import app.mizan.core.domain.Msg
import app.mizan.core.domain.RateView
import app.mizan.core.domain.TxType
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.GeneratorBill
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.SmallNotes
import app.mizan.core.parsing.AmountParser

private const val DOLLAR = "USD"
const val CASH_CHECK_DAYS = 7
private const val DAY = 86_400_000L

/** Both dollar rates, the way they are quoted in Iraq: the price of 100 dollars in the main currency. */
class DollarRates(quotes: List<FxQuote>, private val base: String) {
    /** The rate the person typed in. It is used for everything. */
    val own: FxQuote? = quotes.filter { it.manual }.firstOrNull { (it.base == DOLLAR && it.quote == base) || (it.base == base && it.quote == DOLLAR) }
    val downloaded: FxQuote? = quotes.filter { !it.manual && it.base == DOLLAR && it.quote == base }.maxByOrNull { it.date }

    fun hundred(q: FxQuote): Long = Fx.convert(100_00, Currencies.of(DOLLAR), Currencies.of(base), if (q.base == DOLLAR) q.rateNanos else Fx.inverse(q.rateNanos))
}

/** Shown where the street and the official rate differ, or where dollars are kept next to another main currency. */
fun wantsDollarRate(s: FinanceState): Boolean = s.settings.baseCurrency != DOLLAR && (SmallNotes.thousands(1, s.settings.baseCurrency) != null || s.activeAccounts.any { it.currency == DOLLAR })

@Composable
fun DollarCard(s: FinanceState, plan: PlanViewModel) {
    val f = fmt
    val base = s.settings.baseCurrency
    var editing by rememberSaveable { mutableStateOf(false) }
    val rates = remember(s.quotes, base) { DollarRates(s.quotes, base) }
    val shown = rates.own ?: rates.downloaded
    SectionCard {
        CardTitle(t("Price of 100 dollars"), action = t("Today's rate"), onAction = { editing = true })
        if (shown == null) Hint(t("Enter the market rate you see today. It is used for your dollars."))
        else {
            BigMoney(rates.hundred(shown), Modifier.testTag("dollar_rate"), style = MaterialTheme.typography.headlineMedium)
            Hint(if (rates.own != null) t("Your market rate from %1", f.date(shown.date)) else t("International rate from %1", f.date(shown.date)))
        }
        val own = rates.own
        val official = rates.downloaded
        if (own != null && official != null) {
            val (mine, theirs) = rates.hundred(own) to rates.hundred(official)
            ListRow(t("International rate"), trailing = { Text(f.money(theirs), style = MaterialTheme.typography.titleSmall) })
            MoneyMath.deltaBps(mine, theirs)?.takeIf { it != 0L }?.let { Hint(if (it > 0) t("The market is %1 higher.", f.percent(it)) else t("The market is %1 lower.", f.percent(-it))) }
            val other = remember(s, rates) { RateView.netWorth(s.balances, base) { c -> if (c == DOLLAR) official.rateNanos else s.quotes.filter { q -> !q.manual && q.base == DOLLAR && q.quote == c }.maxByOrNull { it.date }?.let { Fx.cross(it.rateNanos, official.rateNanos) } } }
            if (other != null && other != s.context.netWorth) { ListRow(t("Net worth at your rate"), trailing = { Text(f.money(s.context.netWorth), style = MaterialTheme.typography.titleSmall) }); ListRow(t("Net worth at the international rate"), trailing = { Text(f.money(other), style = MaterialTheme.typography.titleSmall) }) }
        }
    }
    if (editing) {
        var price by rememberSaveable { mutableStateOf(rates.own?.let(rates::hundred)) }
        FormSheet(t("Price of 100 dollars"), { editing = false }, t("Save"), (price ?: 0) > 0, { plan.saveDollarPrice(price ?: 0) { editing = false } }) {
            Hint(t("Entries you already saved keep their own rate."))
            AmountBox(price, { price = it }, t("100 dollars cost"), base, Modifier.testTag("dollar_price"))
            price?.let { SmallNotes.thousands(it, base) }?.let { v -> TextButton({ plan.saveDollarPrice(v) { editing = false } }) { Text(t("Use %1", f.money(v, reveal = true))) } }
        }
    }
}

fun cashAccounts(s: FinanceState) = s.balances.filter { it.account.type == AccountType.CASH && !it.account.archived }
fun cashCheckDue(s: FinanceState, now: Long = Clock.now()): Boolean = s.settings.cashCheck && cashAccounts(s).isNotEmpty() && now - s.settings.lastCashCheckAt >= CASH_CHECK_DAYS * DAY

@Composable
fun CashCard(go: (String) -> Unit) {
    SectionCard {
        CardTitle(t("Time to count your cash"))
        Hint(t("Compare your wallet with Mizan and find what was forgotten."))
        Button({ go("cash") }, Modifier.padding(top = 10.dp)) { Text(t("Count now")) }
    }
}

/** Counts every wallet in one go. Missing money can be booked as spending, because that is what it nearly always is. */
@Composable
fun CashCheckScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val wallets = cashAccounts(s)
    var counted by remember { mutableStateOf(mapOf<Long, Long?>()) }
    var spending by rememberSaveable { mutableStateOf(true) }
    Screen(t("Cash check"), onBack) { inner ->
        ScreenList(inner) {
            if (wallets.isEmpty()) { item { EmptyState(Icons.Rounded.Payments, t("No cash account"), t("Add an account of the type Cash first.")) }; return@ScreenList }
            item { Hint(t("Count the money and type what is really there.")) }
            wallets.forEach { b ->
                item(key = b.account.id) {
                    SectionCard {
                        ListRow(b.account.name, trailing = { Text(t("Mizan says %1", f.money(b.current, b.account.currency)), style = MaterialTheme.typography.bodyMedium) })
                        AmountBox(counted[b.account.id], { v -> counted = counted + (b.account.id to v) }, t("Counted"), b.account.currency, Modifier.testTag("counted_${b.account.id}"))
                        counted[b.account.id]?.let { v ->
                            val gap = v - b.current
                            VSpace(6.dp)
                            Text(
                                when { gap == 0L -> t("It matches."); gap < 0 -> t("%1 is missing", f.money(-gap, b.account.currency)); else -> t("%1 more than expected", f.money(gap, b.account.currency)) },
                                Modifier.testTag("gap"), color = when { gap == 0L -> moneyColors.income; gap < 0 -> moneyColors.expense; else -> MaterialTheme.colorScheme.onSurface }, style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }
                }
            }
            val known = counted.filterValues { it != null }.mapValues { it.value!! }
            if (wallets.any { b -> (known[b.account.id] ?: b.current) < b.current }) item {
                SectionCard { SwitchRow(t("Count missing money as spending"), spending, t("Off keeps it out of your spending, as a plain correction.")) { spending = it } }
            }
            item { Button({ plan.cashCheck(known, spending, f.t("Not written down"), onBack) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("cash_done"), enabled = known.isNotEmpty()) { Text(t("Save the count")) } }
        }
    }
}

/** Amperes times the price of one. In Iraq the price is announced anew every month, so changing it takes one field. */
@Composable
fun GeneratorForm(s: FinanceState, plan: PlanViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val saved = s.context.recurring.firstOrNull { it.id != 0L && it.id == s.settings.generatorItem }
    var amps by rememberSaveable { mutableStateOf(if (s.settings.generatorAmps > 0) AmountParser.toPlain(s.settings.generatorAmps, 3).trimEnd('0').trimEnd('.') else "") }
    var price by rememberSaveable { mutableStateOf(s.settings.generatorPrice.takeIf { it > 0 }) }
    var accountId by rememberSaveable { mutableStateOf(saved?.accountId ?: s.activeAccounts.firstOrNull { it.type == AccountType.CASH }?.id ?: s.activeAccounts.firstOrNull()?.id) }
    val guess = s.activeCategories.let { l -> listOf("Generator", "Electricity", "Utilities").firstNotNullOfOrNull { n -> l.firstOrNull { it.name == n } } }
    var categoryId by rememberSaveable { mutableStateOf(if (saved != null) saved.categoryId else guess?.id) }
    var next by remember { mutableStateOf(saved?.nextDate ?: s.today.withDayClamped(1).plusMonths(1)) }
    val milli = AmountParser.parse(amps, 3)?.takeIf { it > 0 }
    val currency = s.account(accountId)?.currency ?: s.settings.baseCurrency
    val total = if (milli != null && (price ?: 0) > 0) GeneratorBill.total(milli, price!!) else null
    FormSheet(t("Generator bill"), onDismiss, t("Save"), total != null && accountId != null, { plan.saveGenerator(milli!!, price!!, accountId!!, categoryId, next, f.t("Generator"), onDismiss) }) {
        Hint(t("Your amperes times this month's price. Come back when the price changes."))
        TextBox(amps, { amps = it }, t("Amperes"), Modifier.testTag("amps"), keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal)
        AmountBox(price, { price = it }, t("Price of 1 ampere"), currency, Modifier.testTag("amp_price"))
        price?.let { SmallNotes.thousands(it, currency) }?.let { v -> Hint(t("Did you mean %1?", f.money(v, currency, reveal = true))) }
        total?.let { Text(t("%1 a month", f.money(it, currency)), Modifier.testTag("generator_total"), style = MaterialTheme.typography.titleLarge) }
        Picker(t("Account"), s.activeAccounts, s.account(accountId), { it.name }) { a -> a?.let { accountId = it.id } }
        Picker(t("Category"), QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(categoryId), { s.fullName(it, f) }, none = t("Uncategorized")) { categoryId = it?.id }
        DateBox(t("Next date"), next) { d -> d?.let { next = it } }
    }
}

/** Limits taken from real spending, for a Budgets screen that is still empty. */
@Composable
fun BudgetIdeasCard(s: FinanceState, plan: PlanViewModel, f: Formatter) {
    val ideas = remember(s) { BudgetIdeas.suggest(s.analytics, s.context.budgets.map { it.budget }, s.context.period, s.today) }
    if (ideas.isEmpty()) return
    fun create(limits: Map<Long, Long>) = plan.accept(ActionProposal.CreateBudgets(Msg("Create all"), limits)) {}
    SectionCard(Modifier.testTag("budget_ideas")) {
        CardTitle(t("Suggested from your spending"))
        ideas.forEach { (id, limit) ->
            val c = s.category(id)
            ListRow(
                c?.name?.let(f::t).orEmpty(), subtitle = t("%1 for each period", f.money(limit)), leading = { CategoryDot(c?.icon, c?.color ?: 0) },
                trailing = { OutlinedButton({ create(mapOf(id to limit)) }) { Text(t("Add")) } },
            )
        }
        if (ideas.size > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { Button({ create(ideas) }, Modifier.testTag("accept_ideas")) { Text(t("Create all")) } }
    }
}
