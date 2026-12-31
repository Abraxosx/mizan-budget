package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FormDrafts
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CurrencyChips
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.DaySaver
import app.mizan.budget.ui.Draft
import app.mizan.budget.ui.DraftCard
import app.mizan.budget.ui.DraftForm
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.LinkButton
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.TrendChart
import app.mizan.budget.ui.ViewCurrency
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.sectionMoney
import app.mizan.budget.ui.t
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Debt
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.DebtInput
import app.mizan.core.math.DebtMath
import app.mizan.core.math.PayoffStrategy
import app.mizan.core.parsing.AmountParser
import kotlinx.collections.immutable.toImmutableList
import org.koin.compose.koinInject

private enum class DebtTab(val title: String, val tag: String) { OWE("I owe", "debts_owe"), LENT("Owed to me", "debts_lent"), PLAN("Calculator", "debts_plan") }

/** The currency a debt is kept in. */
private fun FinanceState.currencyOf(d: Debt) = d.currency.ifEmpty { settings.baseCurrency }

/** What is owed, what was lent, and what it would take to be free of it. */
@Composable
fun DebtsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit = {}) {
    var tab by rememberSaveable { mutableStateOf(DebtTab.OWE) }
    var editing by remember { mutableStateOf<Debt?>(null) }
    var opened by remember { mutableStateOf<Long?>(null) }
    var paying by remember { mutableStateOf<Debt?>(null) }
    val drafts = koinInject<FormDrafts>()
    val owe = s.debts.filter { !it.lent }
    val lent = s.debts.filter { it.lent }
    fun fresh(give: Boolean) = Debt(name = "", balance = 0, aprBps = 0, minimum = 0, lent = give, openedOn = s.today)
    Screen(t("Debts and loans"), onBack, help = HelpPage.DEBTS, add = if (tab == DebtTab.PLAN) null else AddAction(if (tab == DebtTab.LENT) "Add money lent" else "Add debt", "add_debt") { editing = fresh(tab == DebtTab.LENT) }) { inner ->
        ScreenList(inner) {
            item(key = "tabs") { Segments(DebtTab.entries.toList(), tab, { t(it.title) }, { it.tag }) { tab = it } }
            when (tab) {
                DebtTab.OWE -> {
                    if (editing == null) item(key = "draft") { DraftCard("debt:0") { editing = fresh(false) } }
                    if (owe.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.MoneyOff, t("No debts recorded"), t("Write down a loan or a debt, with what is paid each month. It then counts in Safe to spend and waits in Entries on its day.")) }
                    else {
                        item(key = "sum") { Total(s, t("Owed in all"), owe, go) }
                        owe.sortedBy { it.balance == 0L }.forEach { d -> item(key = d.id) { DebtCard(d, s, { opened = d.id }) { paying = d } } }
                    }
                    ious(s, false, go)
                }
                DebtTab.LENT -> {
                    if (editing == null) item(key = "draft") { DraftCard("lent:0") { editing = fresh(true) } }
                    if (lent.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Handshake, t("Nobody owes you anything"), t("Write down what you lend, to whom, and when it should be back. One tap marks it as repaid.")) }
                    else {
                        item(key = "sum") { Total(s, t("Owed to you in all"), lent, go) }
                        lent.sortedBy { it.balance == 0L }.forEach { d -> item(key = d.id) { DebtCard(d, s, { opened = d.id }) { paying = d } } }
                    }
                    ious(s, true, go)
                }
                DebtTab.PLAN -> item(key = "plan") { PayoffPlans(s) }
            }
        }
    }
    opened?.let { id -> s.debts.firstOrNull { it.id == id }?.let { d -> DebtSheet(d, s, plan, { opened = null; editing = d }, { opened = null; paying = d }) { opened = null } } }
    paying?.let { d ->
        val c = s.currencyOf(d)
        MoneyMoveSheet(s, if (d.lent) t("Money back from %1", d.name) else t("Pay %1", d.name), d.installment, c, into = d.lent, max = d.balance, anyCurrency = true, first = d.payAccountId, onDismiss = { paying = null }) { amount, account -> plan.payLoan(d, amount, account); paying = null }
    }
    editing?.let { d -> DraftForm((if (d.lent) "lent:" else "debt:") + d.id) { draft -> DebtForm(d, s, plan, draft) { editing = null } } }
}

@Composable
private fun Total(s: FinanceState, title: String, l: List<Debt>, go: (String) -> Unit) {
    Column {
        HeroCard {
            HeroText(title, style = MaterialTheme.typography.titleMedium)
            val base = l.sumOf { s.counted(it).balance }
            s.shown("debts", base, s.settings.baseCurrency).let { (v, c) -> BigMoney(v, Modifier.testTag("debts_total"), currency = c, color = LocalContentColor.current) }
            val monthly = l.sumOf { d -> s.counted(d).let { if (it.balance > 0) minOf(it.minimum, it.balance) else 0 } }
            if (monthly > 0) HeroText(t("%1 of it each month", sectionMoney(s, "debts", monthly, s.settings.baseCurrency)))
        }
        Row(Modifier.padding(top = 10.dp)) { ViewCurrency("debts", s, go) }
    }
}

@Composable
private fun DebtCard(d: Debt, s: FinanceState, onOpen: () -> Unit, onPay: () -> Unit) {
    val f = fmt
    val c = s.currencyOf(d)
    val late = d.balance > 0 && d.nextDue?.let { it < s.today } == true
    SectionCard(Modifier.testTag("debt_${d.name}"), onClick = onOpen) {
        ListRow(
            d.name, subtitle = when {
                d.balance == 0L -> t("All paid")
                d.nextDue != null && d.minimum > 0 -> t("Next: %1 on %2", sectionMoney(s, "debts", d.installment, c), f.date(d.nextDue!!))
                d.nextDue != null -> if (d.lent) t("Expected back on %1", f.date(d.nextDue!!)) else t("Due on %1", f.date(d.nextDue!!))
                d.minimum > 0 -> t("%1 a month", sectionMoney(s, "debts", d.minimum, c))
                else -> d.openedOn?.let { t("Since %1", f.date(it)) }
            }, leading = { IconTile(if (d.lent) Icons.Rounded.Person else Icons.Rounded.MoneyOff, if (d.lent) 0xFF2E7D6B else 0xFFB5545C) },
            trailing = { Text(sectionMoney(s, "debts", d.balance, c), Modifier.testTag("debt_left_${d.name}"), style = MaterialTheme.typography.titleSmall) },
        )
        if (late) Text(t("late"), color = moneyColors.expense, style = MaterialTheme.typography.bodyMedium)
        if (d.paidBps > 0) { BudgetBar(d.paidBps, null, BudgetLevel.OK); Hint(t("%1 of %2 paid", sectionMoney(s, "debts", d.original - d.balance, c), sectionMoney(s, "debts", d.original, c))) }
        if (d.balance > 0) Row(Modifier.padding(top = 6.dp)) { Button(onPay, Modifier.heightIn(min = 48.dp).testTag((if (d.lent) "repaid_" else "pay_") + d.name)) { Text(if (d.lent) t("Mark repaid") else t("Pay")) } }
    }
}

/** What friends owe from shared bills lives on its own page. It is named here, so that no money is overlooked. */
private fun androidx.compose.foundation.lazy.LazyListScope.ious(s: FinanceState, mine: Boolean, go: (String) -> Unit) {
    val l = s.context.ious.filter { (it.amount > 0) == mine }
    if (l.isEmpty()) return
    item(key = "ious$mine") {
        SectionCard(Modifier.testTag("debts_ious"), onClick = { go("ious") }) {
            CardTitle(t("From shared bills"), opens = true)
            l.groupBy { it.person to it.currency }.forEach { (k, x) -> ListRow(k.first, trailing = { Text(fmt.money(kotlin.math.abs(x.sumOf { it.amount }), k.second), style = MaterialTheme.typography.titleSmall) }) }
        }
    }
}

/** One debt with everything that was paid of it. */
@Composable
private fun DebtSheet(d: Debt, s: FinanceState, plan: PlanViewModel, onEdit: () -> Unit, onPay: () -> Unit, onDismiss: () -> Unit) {
    val f = fmt
    val c = s.currencyOf(d)
    val paid = s.debtPayments.filter { it.debtId == d.id }
    FormSheet(d.name, onDismiss) {
        BigMoney(d.balance, Modifier.testTag("debt_balance"), currency = c, style = MaterialTheme.typography.displaySmall)
        Column {
            ListRow(if (d.lent) t("Lent") else t("Owed at the start"), trailing = { Text(f.money(d.original, c), style = MaterialTheme.typography.titleSmall) })
            d.openedOn?.let { ListRow(t("Since"), trailing = { Text(f.date(it)) }) }
            if (d.minimum > 0) ListRow(t("Each month"), trailing = { Text(f.money(d.minimum, c)) })
            if (d.balance > 0) d.nextDue?.let { ListRow(if (d.lent && d.minimum == 0L) t("Expected back") else t("Next payment"), trailing = { Text(f.date(it), Modifier.testTag("debt_next")) }) }
            if (d.aprBps > 0) ListRow(t("Interest per year, %"), trailing = { Text(f.percent(d.aprBps)) })
            s.account(d.payAccountId)?.let { ListRow(t("Account"), trailing = { Text(it.name) }) }
        }
        if (d.note.isNotBlank()) Text(d.note, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (d.balance > 0) Button(onPay, Modifier.heightIn(min = 48.dp).testTag("debt_pay")) { Text(if (d.lent) t("Mark repaid") else t("Pay")) }
            OutlinedButton(onEdit, Modifier.heightIn(min = 48.dp).testTag("debt_edit")) { Text(t("Edit")) }
        }
        SectionLabel(if (d.lent) t("What came back") else t("Payments"))
        if (paid.none { !it.opening }) Hint(t("Nothing yet."))
        paid.forEach { p ->
            ListRow(if (p.opening) (if (d.lent) t("Money lent") else t("Money received")) else f.money(p.amount, c), subtitle = f.date(p.date) + if (p.transactionId == null) " · " + t("only noted") else "", trailing = if (p.transactionId == null) ({ IconButton({ plan.unnote(p) }) { Icon(Icons.Rounded.Delete, t("Delete")) } }) else if (p.opening) ({ Text(f.money(p.amount, c)) }) else null)
        }
        Hint(t("Payments that are entries can be changed or deleted in Entries. The rest follows by itself."))
    }
}

@Composable
private fun DebtForm(d: Debt, s: FinanceState, plan: PlanViewModel, draft: Draft, onClose: () -> Unit) {
    var lent by rememberSaveable(key = "lent") { mutableStateOf(d.lent) }
    var name by rememberSaveable(key = "name") { mutableStateOf(d.name) }
    var currency by rememberSaveable(key = "currency") { mutableStateOf(s.currencyOf(d)) }
    var balance by rememberSaveable(key = "balance") { mutableStateOf<Long?>(d.balance.takeIf { it > 0 || d.id != 0L }) }
    var original by rememberSaveable(key = "original") { mutableStateOf<Long?>(d.original) }
    var minimum by rememberSaveable(key = "minimum") { mutableStateOf<Long?>(d.minimum.takeIf { it > 0 }) }
    var next by rememberSaveable(stateSaver = DaySaver, key = "next") { mutableStateOf(d.nextDue) }
    var since by rememberSaveable(stateSaver = DaySaver, key = "since") { mutableStateOf(d.openedOn) }
    var rate by rememberSaveable(key = "rate") { mutableStateOf(if (d.aprBps == 0L) "" else AmountParser.toPlain(d.aprBps, 2)) }
    var pay by rememberSaveable(key = "pay") { mutableStateOf(d.payAccountId) }
    var follow by rememberSaveable(key = "follow") { mutableStateOf(d.accountId) }
    var move by rememberSaveable(key = "move") { mutableStateOf(false) }
    var through by rememberSaveable(key = "through") { mutableStateOf(s.usualAccount ?: s.activeAccounts.firstOrNull { it.type.liquid }?.id) }
    var note by rememberSaveable(key = "note") { mutableStateOf(d.note) }
    val f = fmt
    val new = d.id == 0L
    val linked = if (lent) null else s.balances.firstOrNull { it.account.id == follow }
    val ok = name.isNotBlank() && (linked != null || (balance ?: 0) > 0 || !new && balance != null)
    FormSheet(if (new) (if (lent) t("Add money lent") else t("Add debt")) else t("Edit"), { draft.leave(onClose) }, t("Save"), ok, {
        val base = currency == s.settings.baseCurrency
        val x = d.copy(
            name = name.trim(), lent = lent, currency = if (linked != null || base) "" else currency, balance = linked?.let { maxOf(0, -it.base) } ?: balance ?: 0, original = if (new) balance ?: 0 else original ?: 0, minimum = minimum ?: 0, aprBps = if (lent) 0 else AmountParser.parse(rate, 2) ?: 0,
            accountId = if (lent) null else follow, openedOn = since, nextDue = next, dueDay = if (next == d.nextDue && d.dueDay > 0) d.dueDay else next?.day ?: 0, payAccountId = pay, note = note, own = null,
        )
        if (new) plan.openDebt(x, through.takeIf { move && linked == null }) { draft.done(onClose) } else plan.saveDebt(x) { draft.done(onClose) }
    }, if (new) null else ({ plan.deleteDebt(d); draft.done(onClose) })) {
        if (new) Segments(listOf(false, true), lent, { if (it) t("Owed to me") else t("I owe") }, { if (it) "debt_lent" else "debt_owe" }) { lent = it }
        TextBox(name, { name = it.take(60) }, if (lent) t("Who owes you") else t("Who or what you owe"), Modifier.testTag("debt_name"))
        if (linked == null) {
            AmountBox(balance, { balance = it }, if (new) t("Amount") else t("Still owed"), currency, Modifier.testTag("debt_amount"))
            CurrencyChips(currency, s, tag = "debt_currency") { currency = it }
        } else Hint(t("Owed now: %1", f.money(maxOf(0, -linked.base))))
        AmountBox(minimum, { minimum = it }, t("Paid each month (optional)"), if (linked == null) currency else s.settings.baseCurrency, Modifier.testTag("debt_monthly"))
        val b = balance ?: 0; val m = minimum ?: 0
        if (b > 0 && m in 1..b) Hint(t("That is %1 payments.", f.digits("${(b + m - 1) / m}")))
        DateBox(if (lent && m == 0L) t("Expected back on (optional)") else t("Next payment (optional)"), next, Modifier.testTag("debt_date"), clearable = true) { next = it }
        if (new && linked == null) {
            SwitchRow(if (lent) t("Take the money out of an account now") else t("Put the money into an account now"), move, t("Off only keeps track here and changes no balance.")) { move = it }
            if (move) Picker(t("Account"), s.activeAccounts.filter { it.type.liquid }, s.account(through), { it.name + " · " + it.currency }) { a -> a?.let { through = it.id } }
        }
        Picker(if (lent) t("Payments go into (optional)") else t("Payments come from (optional)"), s.activeAccounts.filter { it.type.liquid }, s.account(pay), { it.name + " · " + it.currency }, none = t("Ask each time")) { pay = it?.id }
        DateBox(t("Since"), since, clearable = true) { since = it }
        if (!new) AmountBox(original, { original = it }, t("Owed at the start (optional)"), currency)
        if (!lent) {
            TextBox(rate, { rate = it }, t("Interest per year, %"), keyboard = KeyboardType.Decimal)
            val loans = s.activeAccounts.filter { it.type.liability || it.type == AccountType.CARD }
            if (loans.isNotEmpty()) Picker(t("Follow the balance of an account"), loans, s.account(follow), { it.name }, none = t("No, I enter it myself")) { follow = it?.id }
        }
        TextBox(note, { note = it.take(500) }, t("Note"), singleLine = false)
    }
}

/** Two ways to pay everything off, next to each other, and what a new loan would cost. */
@Composable
private fun PayoffPlans(s: FinanceState) {
    val f = fmt
    val debts = s.context.debts.filter { it.balance > 0 }
    var extra by rememberSaveable { mutableStateOf<Long?>(0) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (debts.isNotEmpty()) {
            SectionCard { CardTitle(t("Extra payment each month")); AmountBox(extra, { extra = it }, t("Amount"), s.settings.baseCurrency) }
            val input = debts.map { DebtInput(it.id, it.name, it.balance, it.aprBps, it.minimum) }
            val plans = PayoffStrategy.entries.associateWith { DebtMath.plan(input, extra ?: 0, it) }
            PayoffStrategy.entries.forEach { strategy ->
                val p = plans.getValue(strategy)
                SectionCard {
                    CardTitle(if (strategy == PayoffStrategy.SNOWBALL) t("Snowball: smallest debt first") else t("Avalanche: highest rate first"))
                    if (p == null) Text(t("These payments are too small to pay off the debts. Raise the monthly amount."), color = moneyColors.expense)
                    else {
                        Text(t("Debt-free in %1", f.month(s.today.plusMonths(maxOf(0, p.months - 1)))), style = MaterialTheme.typography.headlineSmall)
                        Hint(t("%1 months · %2 interest", f.digits("${p.months}"), f.money(p.totalInterest)))
                        TrendChart(p.balances.toImmutableList(), t("Now"), f.month(s.today.plusMonths(maxOf(0, p.months - 1))), Modifier.padding(vertical = 10.dp), 110.dp)
                        p.payoffMonths.forEach { (id, month) -> ListRow(debts.first { it.id == id }.name, trailing = { Text(f.month(s.today.plusMonths(month - 1))) }) }
                    }
                }
            }
            val snow = plans[PayoffStrategy.SNOWBALL]
            val ava = plans[PayoffStrategy.AVALANCHE]
            if (snow != null && ava != null) Hint(if (snow.totalInterest > ava.totalInterest) t("Avalanche costs %1 less in interest. Snowball clears the first debt sooner, which some people find easier to stick with.", f.money(snow.totalInterest - ava.totalInterest)) else t("Both plans cost the same here, so pick the one you like."), Modifier.fillMaxWidth().padding(8.dp))
        }
        LoanCalculator(s)
    }
}
