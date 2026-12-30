package app.mizan.budget.ui.screens

import org.koin.androidx.compose.koinViewModel
import app.mizan.core.domain.ReadyCategories
import app.mizan.budget.ui.UnsavedDialog
import app.mizan.budget.ui.HSpace
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.BackHandler
import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Sell
import app.mizan.budget.ui.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.ReceiptTextEntity
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.ChartPalette
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ColorChoice
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.CurrencyPicker
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.TrendChart
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Debt
import app.mizan.core.domain.Invoice
import app.mizan.core.domain.Iou
import app.mizan.core.domain.MileageTrip
import app.mizan.core.domain.PlannedStatus
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Rule
import app.mizan.core.domain.Starter
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxType
import app.mizan.core.math.Bucket
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.DebtInput
import app.mizan.core.math.DebtMath
import app.mizan.core.math.Frequency
import app.mizan.core.math.PayoffStrategy
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.parsing.AmountParser
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

val AccountColors = ChartPalette.map { it.toArgb() }

fun accountTypeName(x: AccountType) = when (x) {
    AccountType.CASH -> "Cash"; AccountType.BANK -> "Bank account"; AccountType.CARD -> "Card"; AccountType.EWALLET -> "E-wallet"; AccountType.SAVINGS -> "Savings account"; AccountType.LOAN -> "Loan or mortgage"
    AccountType.INVESTMENT -> "Investments"; AccountType.RETIREMENT -> "Retirement"; AccountType.CRYPTO -> "Crypto"; AccountType.PROPERTY -> "Property"
}

fun bucketName(b: Bucket) = when (b) { Bucket.NEEDS -> "Needs"; Bucket.WANTS -> "Wants"; Bucket.SAVINGS -> "Savings and debt" }

@Composable
fun RecurringScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit, payday: Boolean = false) {
    val f = fmt
    var editing by remember { mutableStateOf<RecurringItem?>(null) }
    var generator by rememberSaveable { mutableStateOf(false) }
    var pricing by remember { mutableStateOf<RecurringItem?>(null) }
    pricing?.let { r -> NumberSheet(r.name, r.amount, s.account(r.accountId)?.currency ?: s.settings.baseCurrency, { pricing = null }) { v -> plan.saveRecurring(r.copy(amount = v)) {} } }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var paying by rememberSaveable { mutableStateOf(payday) }
    val account = s.activeAccounts.firstOrNull()
    fun fresh() = account?.let { RecurringItem(name = "", type = TxType.EXPENSE, amount = 0, accountId = it.id, recurrence = Recurrence(Frequency.MONTHLY, 1, s.today), nextDate = s.today) }
    fun pick(x: app.mizan.core.domain.BillPreset?) {
        choosing = false
        if (x?.key == "generator") generator = true
        else editing = fresh()?.let { r -> if (x == null) r else r.copy(name = f.t(x.name), categoryId = app.mizan.core.domain.BillPresets.categoryFor(x, s.activeCategories), recurrence = Recurrence(x.frequency, x.every, s.today)) }
    }
    // Installments, circles and subscriptions have pages of their own.
    val bills = s.context.recurring.filter { it.id > 0 && !it.subscription }
    val active = bills.filter { it.active }
    val monthly = active.filter { it.type == TxType.EXPENSE }.sumOf { s.context.toBase(it.accountId, it.recurrence.monthlyEquivalent(it.amount)) }
    Screen(t("Bills and income"), onBack, help = HelpPage.BILLS, add = AddAction("Add bill") { choosing = true }) { inner ->
        ScreenList(inner) {
            if (bills.isEmpty()) item { EmptyState(Icons.Rounded.EventRepeat, t("No bills yet"), t("Tap what you pay regularly. It counts in Safe to spend before it is due.")) }
            else item { SectionCard { Hint(t("Bills cost about")); app.mizan.budget.ui.BigMoney(monthly, style = MaterialTheme.typography.headlineMedium); Hint(t("a month · %1 a year", f.money(monthly * 12))) } }
            if (bills.isEmpty()) item(key = "presets") { PresetPicker(app.mizan.core.domain.BillPresets.bills, onOwn = { pick(null) }) { pick(it) } }
            item(key = "payday") { SectionCard { androidx.compose.foundation.layout.Box(Modifier.testTag("open_payday")) { app.mizan.budget.ui.NavRow(t("Payday"), Icons.Rounded.Payments, t("Salary, bills, installments and savings in one go")) { paying = true } } } }
            if (account != null && bills.isNotEmpty() && bills.none { it.id == s.settings.generatorItem }) item(key = "generator") { SectionCard { app.mizan.budget.ui.NavRow(t("Generator bill"), Icons.Rounded.Bolt, t("Amperes times the price of one")) { generator = true } } }
            bills.forEach { r ->
                item(key = r.id) {
                    SectionCard(onClick = { if (r.id == s.settings.generatorItem) generator = true else editing = r }) {
                        ListRow(r.name, subtitle = listOfNotNull(f.t(frequencyName(r.recurrence.frequency, r.recurrence.interval), f.digits("${r.recurrence.interval}")), if (r.active) t("next %1", f.date(r.nextDate)) else t("Paused"), if (r.autoPost) t("added automatically") else t("asks first")).joinToString(" · "), trailing = { MoneyText(if (r.type == TxType.INCOME) r.amount else -r.amount, Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = f.t("Change the amount")) { pricing = r }.padding(6.dp).testTag("bill_amount_${r.name}"), currency = s.account(r.accountId)?.currency ?: s.settings.baseCurrency, signed = true) })
                        HikeText(s, r.id, s.account(r.accountId)?.currency ?: s.settings.baseCurrency)
                    }
                }
            }
        }
    }
    if (paying) PaydaySheet(s, plan) { paying = false }
    if (choosing) FormSheet(t("Add bill"), { choosing = false }) { PresetPicker(app.mizan.core.domain.BillPresets.bills, onOwn = { pick(null) }) { pick(it) } }
    if (generator) GeneratorForm(s, plan) { generator = false }
    editing?.let { r ->
        var name by rememberSaveable { mutableStateOf(r.name) }
        var type by rememberSaveable { mutableStateOf(r.type) }
        var amount by rememberSaveable { mutableStateOf<Long?>(r.amount) }
        var accountId by rememberSaveable { mutableStateOf(r.accountId) }
        var toId by rememberSaveable { mutableStateOf(r.toAccountId) }
        var categoryId by rememberSaveable { mutableStateOf(r.categoryId) }
        var frequency by rememberSaveable { mutableStateOf(r.recurrence.frequency) }
        var interval by rememberSaveable { mutableStateOf(r.recurrence.interval) }
        var next by remember { mutableStateOf(r.nextDate) }
        var until by remember { mutableStateOf(r.recurrence.until) }
        var auto by rememberSaveable { mutableStateOf(r.autoPost) }
        var subscription by rememberSaveable { mutableStateOf(r.subscription) }
        var on by rememberSaveable { mutableStateOf(r.active) }
        var average by rememberSaveable { mutableStateOf(r.averaging) }
        var note by rememberSaveable { mutableStateOf(r.note) }
        FormSheet(
            if (r.id == 0L) t("Add bill") else t("Edit bill"), { editing = null }, t("Save"), name.isNotBlank() && (amount ?: 0) > 0 && (type != TxType.TRANSFER || (toId != null && toId != accountId)),
            {
                // Moving the next date re-anchors the schedule; otherwise the original day of the month is kept.
                val anchor = if (next == r.nextDate && r.id != 0L && frequency == r.recurrence.frequency && interval == r.recurrence.interval) r.recurrence.anchor else next
                plan.saveRecurring(r.copy(averaging = if (type == TxType.EXPENSE) average else app.mizan.core.domain.Averaging.FIXED, name = name.trim(), type = type, amount = amount ?: 0, accountId = accountId, toAccountId = toId.takeIf { type == TxType.TRANSFER }, categoryId = categoryId, recurrence = Recurrence(frequency, interval, anchor, until), nextDate = next, autoPost = auto, subscription = subscription, active = on, note = note)) { editing = null }
            },
            if (r.id == 0L) null else ({ plan.deleteRecurring(r); editing = null }),
        ) {
            ChoiceChips(listOf(TxType.EXPENSE, TxType.INCOME, TxType.TRANSFER), type, { f.t(f.typeName(it)) }) { type = it; categoryId = null }
            TextBox(name, { name = it }, t("Name"))
            AmountBox(amount, { amount = it }, t("Amount"), s.account(accountId)?.currency ?: s.settings.baseCurrency)
            if (type == TxType.EXPENSE) {
                Text(t("Does it cost the same every time?"), style = MaterialTheme.typography.titleSmall)
                ChoiceChips(app.mizan.core.domain.Averaging.entries.toList(), average, { x -> f.t(when (x) { app.mizan.core.domain.Averaging.FIXED -> "Always the same"; app.mizan.core.domain.Averaging.LAST_THREE -> "Average of the last 3"; else -> "Like a year ago" }) }) { average = it }
                if (average != app.mizan.core.domain.Averaging.FIXED) Hint(t("Safe to spend sets aside what it usually costs, such as for the generator in summer. The amount above counts until there are payments to compare."))
            }
            Picker(t("Account"), s.activeAccounts, s.account(accountId), { it.name }) { a -> a?.let { accountId = it.id } }
            if (type == TxType.TRANSFER) Picker(t("To"), s.activeAccounts.filter { it.id != accountId }, s.account(toId), { it.name }) { toId = it?.id }
            else CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, type), s.category(categoryId), none = t("Uncategorized")) { categoryId = it?.id }
            TextBox(note, { note = it.take(500) }, t("Note for every entry (optional)"), singleLine = false)
            Text(t("Repeats"), style = MaterialTheme.typography.titleSmall)
            val presets = listOf(Frequency.WEEKLY to 1, Frequency.WEEKLY to 2, Frequency.MONTHLY to 1, Frequency.MONTHLY to 3, Frequency.MONTHLY to 6, Frequency.YEARLY to 1)
            ChoiceChips(presets, frequency to interval, { (x, n) -> f.t(frequencyName(x, n), f.digits("$n")) }) { (x, n) -> frequency = x; interval = n }
            DateBox(t("Next date"), next) { d -> d?.let { next = it } }
            DateBox(t("Ends on (optional)"), until, clearable = true) { until = it }
            SwitchRow(t("Add it automatically"), auto, t("Otherwise it appears as pending and you confirm it")) { auto = it }
            SwitchRow(t("This is a subscription"), subscription) { subscription = it }
            if (r.id != 0L) SwitchRow(t("Active"), on) { on = it }
        }
    }
}

fun frequencyName(x: Frequency, n: Int) = when (x) {
    Frequency.DAILY -> if (n == 1) "Every day" else "Every %1 days"
    Frequency.WEEKLY -> if (n == 1) "Every week" else "Every %1 weeks"
    Frequency.MONTHLY -> if (n == 1) "Every month" else "Every %1 months"
    Frequency.YEARLY -> if (n == 1) "Every year" else "Every %1 years"
}

@Composable
fun DebtsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val debts = s.context.debts
    var editing by remember { mutableStateOf<Debt?>(null) }
    var paying by remember { mutableStateOf<Debt?>(null) }
    var chosen by rememberSaveable { mutableStateOf(false) }
    var extra by rememberSaveable { mutableStateOf<Long?>(0) }
    val fresh = Debt(name = "", balance = 0, aprBps = 0, minimum = 0)
    Screen(t("Debts"), onBack, help = HelpPage.DEBTS, add = AddAction("Add debt") { editing = fresh }) { inner ->
        ScreenList(inner) {
            if (debts.isNotEmpty()) item(key = "pay") { Button({ paying = debts.maxByOrNull { it.aprBps } }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("pay_debt")) { Text(t("Pay something off")) } }
            if (debts.isEmpty()) { item { EmptyState(Icons.Rounded.MoneyOff, t("No debts recorded"), t("Add what you owe to compare two ways to pay it off.")) }; item(key = "loan") { LoanCalculator(s) }; return@ScreenList }
            item(key = "owed") { app.mizan.budget.ui.HeroCard { app.mizan.budget.ui.HeroText(t("Owed in all"), style = MaterialTheme.typography.titleMedium); app.mizan.budget.ui.BigMoney(debts.sumOf { it.balance }, color = androidx.compose.material3.LocalContentColor.current); app.mizan.budget.ui.HeroText(t("%1 a month at least, %2 of it interest now", f.money(debts.sumOf { it.minimum }), f.money(debts.sumOf { DebtMath.monthlyInterest(it.balance, it.aprBps) }))) } }
            items(debts.size, key = { debts[it].id }) { i -> debts[i].let { d -> SectionCard(onClick = { editing = d }) { ListRow(d.name, subtitle = t("%1 interest a year · minimum %2", f.percent(d.aprBps), f.money(d.minimum)), trailing = { MoneyText(d.balance) }); DebtBar(d) } } }
            item { SectionCard { CardTitle(t("Extra payment each month")); AmountBox(extra, { extra = it }, t("Amount"), s.settings.baseCurrency) } }
            val input = debts.map { DebtInput(it.id, it.name, it.balance, it.aprBps, it.minimum) }
            val plans = PayoffStrategy.entries.associateWith { DebtMath.plan(input, extra ?: 0, it) }
            PayoffStrategy.entries.forEach { strategy ->
                item(key = strategy.name) {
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
            }
            val snow = plans[PayoffStrategy.SNOWBALL]
            val ava = plans[PayoffStrategy.AVALANCHE]
            if (snow != null && ava != null) item { Hint(if (snow.totalInterest > ava.totalInterest) t("Avalanche costs %1 less in interest. Snowball clears the first debt sooner, which some people find easier to stick with.", f.money(snow.totalInterest - ava.totalInterest)) else t("Both plans cost the same here, so pick the one you like."), Modifier.padding(8.dp)) }
            item(key = "loan") { LoanCalculator(s) }
        }
    }
    paying?.let { d ->
        if (debts.size > 1 && !chosen) FormSheet(t("Which debt?"), { paying = null }) { debts.forEach { x -> ListRow(x.name, onClick = { paying = x; chosen = true }, trailing = { MoneyText(x.balance) }) } }
        else MoneyMoveSheet(s, t("Pay %1", d.name), minOf(d.balance, d.minimum.takeIf { it > 0 } ?: d.balance), s.settings.baseCurrency, into = false, max = d.balance, onDismiss = { paying = null; chosen = false }) { amount, account -> plan.payDebt(d, amount, account); paying = null; chosen = false }
    }
    editing?.let { d ->
        var name by rememberSaveable { mutableStateOf(d.name) }
        var balance by rememberSaveable { mutableStateOf<Long?>(d.balance) }
        var rate by rememberSaveable { mutableStateOf(if (d.aprBps == 0L) "" else AmountParser.toPlain(d.aprBps, 2)) }
        var minimum by rememberSaveable { mutableStateOf<Long?>(d.minimum) }
        var account by rememberSaveable { mutableStateOf(d.accountId) }
        var original by rememberSaveable { mutableStateOf<Long?>(d.original) }
        val linked = s.balances.firstOrNull { it.account.id == account }
        FormSheet(if (d.id == 0L) t("Add debt") else t("Edit debt"), { editing = null }, t("Save"), name.isNotBlank() && (linked != null || (balance ?: 0) > 0), { plan.saveDebt(d.copy(name = name.trim(), accountId = account, original = original ?: 0, balance = linked?.let { maxOf(0, -it.base) } ?: balance ?: 0, aprBps = AmountParser.parse(rate, 2) ?: 0, minimum = minimum ?: 0)) { editing = null } }, if (d.id == 0L) null else ({ plan.deleteDebt(d); editing = null })) {
            TextBox(name, { name = it }, t("Name"))
            val loans = s.activeAccounts.filter { it.type.liability || it.type == AccountType.CARD }
            if (loans.isNotEmpty()) app.mizan.budget.ui.Picker(t("Follow the balance of an account"), loans, s.account(account), { it.name }, none = t("No, I enter it myself")) { account = it?.id }
            if (linked == null) AmountBox(balance, { balance = it }, t("Amount owed"), s.settings.baseCurrency) else Hint(t("Owed now: %1", f.money(maxOf(0, -linked.base))))
            AmountBox(original, { original = it }, t("Owed at the start (optional)"), s.settings.baseCurrency)
            TextBox(rate, { rate = it }, t("Interest per year, %"), keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal)
            AmountBox(minimum, { minimum = it }, t("Minimum monthly payment"), s.settings.baseCurrency)
        }
    }
}

/** How far a debt has come down. Without a payment yet there is nothing to show. */
@Composable
internal fun DebtBar(d: Debt) {
    if (d.paidBps <= 0) return
    VSpace(6.dp)
    app.mizan.budget.ui.BudgetBar(d.paidBps, null, app.mizan.core.math.BudgetLevel.OK, height = 8.dp)
    Hint(t("%1 paid off", fmt.percent(d.paidBps)))
}

/** What a loan would cost, before anybody signs it. */
@Composable
private fun LoanCalculator(s: FinanceState) {
    val f = fmt
    var amount by rememberSaveable { mutableStateOf<Long?>(null) }
    var rate by rememberSaveable { mutableStateOf("") }
    var months by rememberSaveable { mutableStateOf("24") }
    SectionCard {
        CardTitle(t("Loan calculator"))
        AmountBox(amount, { amount = it }, t("Amount of the loan"), s.settings.baseCurrency, Modifier.testTag("loan_amount"))
        TextBox(rate, { rate = it }, t("Interest per year, %"), Modifier.testTag("loan_rate"), keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal)
        TextBox(months, { months = it.filter(Char::isDigit).take(3) }, t("Months"), keyboard = androidx.compose.ui.text.input.KeyboardType.Number)
        val a = amount ?: 0
        val n = months.toIntOrNull() ?: 0
        val p = remember(a, rate, n) { if (a > 0 && n in 1..app.mizan.core.math.LoanMath.MAX_MONTHS) runCatching { app.mizan.core.math.LoanMath.payment(a, (AmountParser.parse(rate, 2) ?: 0).coerceIn(0, 100_000), n) }.getOrNull() else null }
        if (p != null) {
            ListRow(t("Every month"), trailing = { Text(f.money(p.payment), Modifier.testTag("loan_payment"), style = MaterialTheme.typography.titleMedium) })
            ListRow(t("Interest in all"), trailing = { Text(f.money(p.totalInterest), style = MaterialTheme.typography.titleSmall) })
            ListRow(t("Paid back in all"), trailing = { Text(f.money(p.totalPaid), style = MaterialTheme.typography.titleSmall) })
        }
    }
}

@Composable
fun IousScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val all by plan.ious.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Iou?>(null) }
    var settling by remember { mutableStateOf<Iou?>(null) }
    val fresh = Iou(person = "", amount = 0, currency = s.settings.baseCurrency, date = s.today)
    val open = all.filter { it.settledOn == null }
    Screen(t("Shared bills and IOUs"), onBack, help = HelpPage.IOUS, add = AddAction("Add IOU") { editing = fresh }) { inner ->
        ScreenList(inner) {
            if (all.isEmpty()) item { EmptyState(Icons.Rounded.Group, t("No shared bills or IOUs yet"), t("Share a bill in Quick Add, or add a loan between friends here.")) }
            open.groupBy { it.person to it.currency }.forEach { (key, list) ->
                item(key = "p${key.first}${key.second}") {
                    val sum = list.sumOf { it.amount }
                    SectionCard {
                        ListRow(key.first, subtitle = if (sum >= 0) t("owes you") else t("you owe"), trailing = { MoneyText(kotlin.math.abs(sum), currency = key.second, color = if (sum >= 0) moneyColors.income else moneyColors.expense) })
                        list.forEach { x -> ListRow(x.note.ifBlank { t("Loan") }, subtitle = f.date(x.date), onClick = { editing = x }, trailing = { Row(verticalAlignment = Alignment.CenterVertically) { Text(f.money(x.amount, x.currency, signed = true)); LinkButton({ settling = x }, Modifier.padding(start = 12.dp)) { Text(t("Settle")) } } }) }
                    }
                }
            }
            val done = all.filter { it.settledOn != null }
            if (done.isNotEmpty()) item { SectionCard { CardTitle(t("Settled")); Growing(done, 20) { x -> ListRow(x.person, subtitle = x.settledOn?.let(f::date), trailing = { Text(f.money(x.amount, x.currency, signed = true)) }) } } }
        }
    }
    settling?.let { x ->
        val accounts = s.activeAccounts.filter { it.currency == x.currency }
        var into by remember { mutableStateOf(accounts.firstOrNull()) }
        FormSheet(t("Settle with %1", x.person), { settling = null }, t("Mark as settled"), onSave = { plan.settle(x, into?.id); settling = null }) {
            Picker(if (x.amount >= 0) t("Money goes into") else t("Money comes from"), accounts, into, { it.name }, none = t("Do not change a balance")) { into = it }
            Hint(t("Repayments change your balance but never count as income or spending."))
        }
    }
    editing?.let { x ->
        var person by rememberSaveable { mutableStateOf(x.person) }
        var amount by rememberSaveable { mutableStateOf<Long?>(kotlin.math.abs(x.amount)) }
        var owed by rememberSaveable { mutableStateOf(x.amount >= 0) }
        var currency by rememberSaveable { mutableStateOf(x.currency) }
        var note by rememberSaveable { mutableStateOf(x.note) }
        var date by remember { mutableStateOf(x.date) }
        FormSheet(if (x.id == 0L) t("Add IOU") else t("Edit IOU"), { editing = null }, t("Save"), person.isNotBlank() && (amount ?: 0) > 0, { plan.saveIou(x.copy(person = person.trim(), amount = if (owed) amount!! else -amount!!, currency = currency, note = note, date = date)) { editing = null } }, if (x.id == 0L) null else ({ plan.deleteIou(x); editing = null })) {
            ChoiceChips(listOf(true, false), owed, { f.t(if (it) "They owe me" else "I owe them") }) { owed = it }
            TextBox(person, { person = it }, t("Person"))
            AmountBox(amount, { amount = it }, t("Amount"), currency)
            CurrencyPicker(t("Currency"), Currencies.of(currency)) { currency = it.code }
            TextBox(note, { note = it }, t("Note"))
            DateBox(t("Date"), date) { d -> d?.let { date = it } }
        }
    }
}

@Composable
fun RulesScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val rules by plan.rules.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Rule?>(null) }
    Screen(t("Automatic rules"), onBack, help = HelpPage.RULES, add = AddAction("Add rule") { editing = Rule(name = "") }) { inner ->
        ScreenList(inner) {
            item { Hint(t("Rules choose a category for imports, bank alerts, voice entries and receipts. When you correct a category, Mizan learns a new rule.")) }
            if (rules.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.AutoFixHigh, t("No rules yet"), t("Correct the category of an imported entry, and Mizan learns from it. Or make a rule yourself.")) }
            rules.forEach { r ->
                item(key = r.id) {
                    SectionCard(onClick = { editing = r }) {
                        ListRow(r.name, subtitle = listOfNotNull(if (r.learned) t("Learned") else null, r.payeeContains.takeIf { it.isNotBlank() }?.let { t("contains \"%1\"", it) }, r.setCategoryId?.let { id -> "→ " + f.t(s.category(id)?.name.orEmpty()) }).joinToString(" · "), trailing = { androidx.compose.material3.Switch(r.enabled, { on -> plan.saveRule(r.copy(enabled = on)) {} }) })
                    }
                }
            }
        }
    }
    editing?.let { r ->
        val base = s.settings.baseCurrency
        var text by rememberSaveable { mutableStateOf(r.payeeContains) }
        var min by rememberSaveable { mutableStateOf(r.minAmount) }
        var max by rememberSaveable { mutableStateOf(r.maxAmount) }
        var account by rememberSaveable { mutableStateOf(r.accountId) }
        var type by rememberSaveable { mutableStateOf(r.type) }
        var category by rememberSaveable { mutableStateOf(r.setCategoryId) }
        var tag by rememberSaveable { mutableStateOf(r.setTagId) }
        var payee by rememberSaveable { mutableStateOf(r.setPayee.orEmpty()) }
        var second by rememberSaveable { mutableStateOf(r.splitCategoryId) }
        var share by rememberSaveable { mutableStateOf(r.splitBps ?: 5_000L) }
        var priority by rememberSaveable { mutableStateOf(r.priority) }
        val conditions = text.isNotBlank() || min != null || max != null || account != null || type != null
        FormSheet(
            if (r.id == 0L) t("Add rule") else t("Edit rule"), { editing = null }, t("Save"), conditions && (category != null || tag != null || payee.isNotBlank()),
            { plan.saveRule(r.copy(name = text.ifBlank { r.name.ifBlank { f.t("Rule") } }, payeeContains = text.trim(), minAmount = min, maxAmount = max, accountId = account, type = type, setCategoryId = category, setTagId = tag, setPayee = payee.trim().ifEmpty { null }, splitCategoryId = second, splitBps = if (second == null) null else share, priority = priority, learned = false)) { editing = null } },
            if (r.id == 0L) null else ({ plan.deleteRule(r); editing = null }),
        ) {
            Text(t("When"), style = MaterialTheme.typography.titleSmall)
            TextBox(text, { text = it }, t("Payee or note contains"))
            AmountBox(min, { min = it }, t("Amount at least"), base)
            AmountBox(max, { max = it }, t("Amount at most"), base)
            Picker(t("Account"), s.accounts, s.account(account), { it.name }, none = t("Any account")) { account = it?.id }
            ChoiceChips(listOf(null, TxType.EXPENSE, TxType.INCOME), type, { v -> if (v == null) f.t("Any type") else f.t(f.typeName(v)) }) { type = it }
            Text(t("Then"), style = MaterialTheme.typography.titleSmall)
            CategoryBox(s, QuickAddViewModel.grouped(s.activeCategories), s.category(category), label = t("Set category"), none = t("No change")) { category = it?.id }
            if (s.tags.isNotEmpty()) Picker(t("Add tag"), s.tags, s.tags.firstOrNull { it.id == tag }, { it.name }, none = t("None")) { tag = it?.id }
            TextBox(payee, { payee = it }, t("Rename payee to (optional)"))
            CategoryBox(s, QuickAddViewModel.grouped(s.activeCategories).filter { it.id != category }, s.category(second), label = t("Split part into"), none = t("No split")) { second = it?.id }
            if (second != null) ChoiceChips(listOf(2_500L, 3_333L, 5_000L, 6_667L, 7_500L), share, { f.percent(it) }) { share = it }
            val tried = r.copy(learned = false, payeeContains = text.trim(), minAmount = min, maxAmount = max, accountId = account, type = type, setCategoryId = category, setTagId = tag, setPayee = payee.trim().ifBlank { null }, splitCategoryId = second, splitBps = if (second == null) null else share)
            if (conditions && (category != null || tag != null || payee.isNotBlank())) RuleTrialRow(tried, s, plan) { plan.saveRule(tried.copy(name = text.ifBlank { r.name.ifBlank { f.t("Rule") } }, priority = priority)) { editing = null } }
            ChoiceChips(listOf(0, 5, 10), priority, { f.t(when (it) { 0 -> "Normal"; 5 -> "Before others"; else -> "Always first" }) }) { priority = it }
        }
    }
}

@Composable
fun PlannedScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val all by plan.planned.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    val now = app.mizan.budget.data.Clock.now()
    Screen(t("Wait-first list"), onBack, help = HelpPage.WAIT, add = AddAction("Add purchase") { adding = true }) { inner ->
        ScreenList(inner) {
            item { Hint(t("Add something you want but do not need, then decide after %1 hours.", f.digits("${s.settings.coolingHours}"))) }
            if (all.isEmpty()) item { EmptyState(Icons.Rounded.HourglassTop, t("Nothing waiting"), t("Add something you are tempted to buy.")) }
            all.forEach { p ->
                item(key = p.id) {
                    SectionCard {
                        ListRow(p.name, trailing = { MoneyText(p.amount) }, subtitle = when (p.status) { PlannedStatus.BOUGHT -> t("Bought"); PlannedStatus.SKIPPED -> t("Skipped"); PlannedStatus.WAITING -> if (p.decideAt <= now) t("Ready to decide") else t("%1 hours to go", f.digits("${(p.decideAt - now + 3_599_999) / 3_600_000}")) })
                        if (p.status == PlannedStatus.WAITING) {
                            val after = s.context.safe.total - p.amount
                            Hint(if (after >= 0) t("Buying it leaves %1 safe to spend.", f.money(after)) else t("Buying it puts you %1 over.", f.money(-after)))
                            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton({ plan.decide(p, PlannedStatus.SKIPPED) }) { Text(t("Skip it")) }; Button({ plan.decide(p, PlannedStatus.BOUGHT) }) { Text(t("Bought it")) } }
                        }
                    }
                }
            }
            val saved = all.filter { it.status == PlannedStatus.SKIPPED }.sumOf { it.amount }
            if (saved > 0) item { SectionCard { Hint(t("Not spent thanks to waiting")); app.mizan.budget.ui.BigMoney(saved, style = MaterialTheme.typography.headlineMedium, color = moneyColors.income) } }
        }
    }
    if (adding) {
        var name by rememberSaveable { mutableStateOf("") }
        var amount by rememberSaveable { mutableStateOf<Long?>(null) }
        FormSheet(t("Add purchase"), { adding = false }, t("Start waiting"), name.isNotBlank() && (amount ?: 0) > 0, { plan.queuePurchase(name.trim(), amount ?: 0) { adding = false } }) { TextBox(name, { name = it }, t("What is it?")); AmountBox(amount, { amount = it }, t("Price"), s.settings.baseCurrency) }
    }
}

@Composable
fun ReviewScreen(s: FinanceState, plan: PlanViewModel, quick: QuickAddViewModel, onBack: () -> Unit) {
    val f = fmt
    val waiting by plan.suggestions.collectAsStateWithLifecycle()
    Screen(t("Bank alerts"), onBack, help = HelpPage.ALERTS) { inner ->
        ScreenList(inner) {
            if (waiting.isEmpty()) item { EmptyState(Icons.Rounded.NotificationsActive, t("No alerts to review"), t("New bank alerts appear here for you to confirm.")) }
            waiting.forEach { x ->
                item(key = x.id) {
                    SectionCard(Modifier.animateItem()) {
                        ListRow(x.payee.ifBlank { f.t(f.typeName(x.type)) }, subtitle = listOfNotNull(f.date(x.date), x.categoryHint?.let(f::t), x.accountHint?.let { "•••• $it" }).joinToString(" · "), trailing = { MoneyText(if (x.type == TxType.INCOME) x.amount else -x.amount, currency = x.currency, signed = true, color = if (x.type == TxType.INCOME) moneyColors.income else MaterialTheme.colorScheme.onSurface) })
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) { Button({ quick.openSuggestion(x) }) { Text(t("Review and save")) }; LinkButton({ plan.dismissSuggestion(x) }) { Text(t("Dismiss")) } }
                    }
                }
            }
        }
    }
}

/** Everything Mizan knows a name for. A tick means that it is in the list; Save makes the list look exactly like the ticks. */
@Composable
fun CategoryLibraryScreen(s: FinanceState, onBack: () -> Unit) {
    val f = fmt
    val vm = koinViewModel<CategoryViewModel>()
    val now = remember(s.categories) { ReadyCategories.left(s.categories) }
    var left by rememberSaveable { mutableStateOf(now) }
    // Undo and "Add all" change the list from outside. Then the ticks follow, unless somebody is in the middle of changing them.
    var from by rememberSaveable { mutableStateOf(now) }
    LaunchedEffect(now) { if (now != from) { if (left.toSet() == from.toSet()) left = now; from = now } }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val changed = left.toSet() != now.toSet()
    fun save(then: () -> Unit) = vm.ready(s.categories, left, then)
    fun back() { if (changed) leaving = true else onBack() }
    BackHandler(changed) { leaving = true }
    val chosen = Starter.library.count { it.name !in left }
    Screen(t("Ready categories"), ::back, help = HelpPage.BUDGETS) { inner ->
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = 0.dp)) {
                    item(key = "hint") { Hint(t("A tick means that it is in your list. Untick to hide it; entries that use it stay.")) }
                    if (now.isNotEmpty()) item(key = "all") {
                        Button({ vm.addAll(s.categories) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("add_all_ready")) { Icon(Icons.Rounded.LibraryAdd, null, Modifier.size(20.dp)); HSpace(8.dp); Text(t("Add all ready categories")) }
                    }
                    item(key = "choice") {
                        SectionCard {
                            TickAll(chosen, Starter.library.size, { left = emptyList() }) { left = Starter.library.map { it.name } }
                            StarterChoice(Starter.library, left) { left = it }
                        }
                    }
                }
            }
            // Always in sight, however long the list is.
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column {
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Button({ if (changed) save(onBack) else onBack() }, Modifier.fillMaxWidth().padding(16.dp).padding(bottom = inner.calculateBottomPadding()).heightIn(min = 52.dp).testTag("save_ready")) { Text(t("Save %1 categories", f.digits("$chosen"))) }
                }
            }
        }
    }
    if (leaving) UnsavedDialog(t("Save your categories?"), t("You changed the ticks. Without saving, your list stays as it was."), { leaving = false }, { leaving = false; onBack() }) { leaving = false; save(onBack) }
}

/** The first [step] entries, and a button for more. Nothing is ever out of reach. */
@Composable
private fun <T> Growing(all: List<T>, step: Int, row: @Composable (T) -> Unit) {
    var shown by rememberSaveable { mutableStateOf(step) }
    all.take(shown).forEach { row(it) }
    if (all.size > shown) LinkButton({ shown += step * 2 }) { Text(t("Show more: %1", fmt.digits("${all.size - shown}"))) }
}

@Composable
fun BusinessScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val trips by plan.trips.collectAsStateWithLifecycle()
    val invoices by plan.invoices.collectAsStateWithLifecycle()
    var trip by remember { mutableStateOf<MileageTrip?>(null) }
    var invoice by remember { mutableStateOf<Invoice?>(null) }
    var received by remember { mutableStateOf<Invoice?>(null) }
    val year = Period(CalendarDate.of(s.today.year, 1, 1), CalendarDate.of(s.today.year, 12, 31))
    val mine = s.transactions.filter { it.date in year }
    val business = mine.filter { it.scope == TxScope.BUSINESS && it.type != TxType.TRANSFER }
    Screen(t("Business and tax"), onBack, help = HelpPage.BUSINESS) { inner ->
        ScreenList(inner) {
            item {
                SectionCard {
                    CardTitle(t("This year"))
                    ListRow(t("Business income"), onClick = { go("transactions?business=1&from=${year.start}&to=${year.end}") }, trailing = { MoneyText(business.filter { it.baseAmount > 0 }.sumOf { it.baseAmount }, color = moneyColors.income) })
                    ListRow(t("Business expenses"), onClick = { go("transactions?business=1&from=${year.start}&to=${year.end}") }, trailing = { MoneyText(-business.filter { it.baseAmount < 0 }.sumOf { it.baseAmount }) })
                    ListRow(t("Marked tax-deductible"), onClick = { go("transactions?tax=1&from=${year.start}&to=${year.end}") }, trailing = { MoneyText(-mine.filter { it.taxDeductible && it.baseAmount < 0 }.sumOf { it.baseAmount }) })
                    ListRow(t("Mileage value"), trailing = { MoneyText(trips.filter { it.date in year }.sumOf { it.value }) })
                    Hint(t("These are totals of what you marked, not tax advice. Check the rules where you live."))
                }
            }
            item {
                SectionCard {
                    CardTitle(t("Invoices"), action = t("Add"), onAction = { invoice = Invoice(number = "${s.today.year}-${(invoices.size + 1).toString().padStart(3, '0')}", client = "", amount = 0, currency = s.settings.baseCurrency, issued = s.today, due = s.today.plusDays(14)) })
                    if (invoices.isEmpty()) Hint(t("No invoices yet."))
                    invoices.forEach { x -> ListRow("${x.number} · ${x.client}", onClick = { invoice = x }, subtitle = when { x.paidOn != null -> t("Paid %1", f.date(x.paidOn!!)); x.due < s.today -> t("Overdue since %1", f.date(x.due)); else -> t("Due %1", f.date(x.due)) }, titleColor = if (x.paidOn == null && x.due < s.today) moneyColors.expense else androidx.compose.ui.graphics.Color.Unspecified, trailing = { MoneyText(x.amount, currency = x.currency) }) }
                }
            }
            item(key = "claim") { SectionCard { app.mizan.budget.ui.NavRow(t("Expense claim"), Icons.Rounded.RequestQuote, t("One PDF with the sum, your drives and the receipts")) { go("claims") } } }
            item {
                SectionCard {
                    CardTitle(t("Mileage"), action = t("Add"), onAction = { trip = MileageTrip(date = s.today, meters = 0, purpose = "", ratePerKm = trips.firstOrNull()?.ratePerKm ?: 0) })
                    if (trips.isEmpty()) Hint(t("No trips yet."))
                    Growing(trips, 30) { x -> ListRow(x.purpose.ifBlank { t("Trip") }, onClick = { trip = x }, subtitle = f.date(x.date) + " · " + f.digits(AmountParser.toPlain(x.meters, 3).trimEnd('0').trimEnd('.')) + " " + f.t("km"), trailing = { MoneyText(x.value) }) }
                }
            }
        }
    }
    trip?.let { x ->
        var km by rememberSaveable { mutableStateOf(if (x.meters == 0L) "" else AmountParser.toPlain(x.meters, 3)) }
        var purpose by rememberSaveable { mutableStateOf(x.purpose) }
        var rate by rememberSaveable { mutableStateOf<Long?>(x.ratePerKm) }
        var date by remember { mutableStateOf(x.date) }
        val meters = AmountParser.parse(km.replace(',', '.'), 3)
        FormSheet(if (x.id == 0L) t("Add trip") else t("Edit trip"), { trip = null }, t("Save"), (meters ?: 0) > 0, { plan.saveTrip(x.copy(meters = meters ?: 0, purpose = purpose.trim(), ratePerKm = rate ?: 0, date = date)) { trip = null } }, if (x.id == 0L) null else ({ plan.deleteTrip(x); trip = null })) {
            TextBox(km, { km = it }, t("Distance in km"), keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal); TextBox(purpose, { purpose = it }, t("Purpose")); AmountBox(rate, { rate = it }, t("Rate per km"), s.settings.baseCurrency); DateBox(t("Date"), date) { d -> d?.let { date = it } }
        }
    }
    received?.let { x -> MoneyMoveSheet(s, t("%1 has paid", x.client), x.amount, x.currency, into = true, fixed = true, onDismiss = { received = null }) { _, account -> plan.payInvoice(x, account); received = null } }
    invoice?.let { x ->
        var number by rememberSaveable { mutableStateOf(x.number) }
        var client by rememberSaveable { mutableStateOf(x.client) }
        var amount by rememberSaveable { mutableStateOf<Long?>(x.amount) }
        var currency by rememberSaveable { mutableStateOf(x.currency) }
        var issued by remember { mutableStateOf(x.issued) }
        var due by remember { mutableStateOf(x.due) }
        var paid by remember { mutableStateOf(x.paidOn) }
        FormSheet(if (x.id == 0L) t("Add invoice") else t("Edit invoice"), { invoice = null }, t("Save"), client.isNotBlank() && (amount ?: 0) > 0, { plan.saveInvoice(x.copy(number = number, client = client.trim(), amount = amount ?: 0, currency = currency, issued = issued, due = due, paidOn = paid)) { invoice = null } }, if (x.id == 0L) null else ({ plan.deleteInvoice(x); invoice = null })) {
            TextBox(number, { number = it }, t("Number")); TextBox(client, { client = it }, t("Client")); AmountBox(amount, { amount = it }, t("Amount"), currency)
            CurrencyPicker(t("Currency"), Currencies.of(currency)) { currency = it.code }
            if (x.id != 0L && x.paidOn == null) Button({ invoice = null; received = x }, Modifier.fillMaxWidth().testTag("invoice_paid")) { Text(t("The money has arrived")) }
            DateBox(t("Issued"), issued) { d -> d?.let { issued = it } }; DateBox(t("Due"), due) { d -> d?.let { due = it } }; DateBox(t("Paid on"), paid, clearable = true) { paid = it }
            if (x.id != 0L) Files(FileOf.INVOICE, x.id)
        }
    }
}

@Composable
fun TrashScreen(plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val items by plan.trash.collectAsStateWithLifecycle()
    var emptying by rememberSaveable { mutableStateOf(false) }
    Screen(t("Trash"), onBack, help = HelpPage.TRASH, actions = { if (items.isNotEmpty()) IconButton({ emptying = true }) { Icon(Icons.Rounded.Delete, t("Empty trash")) } }) { inner ->
        ScreenList(inner) {
            item { Hint(t("Deleted items stay here for 30 days.")) }
            if (items.isEmpty()) item { EmptyState(Icons.Rounded.Delete, t("The trash is empty"), t("Entries, accounts, budgets, goals and categories that you delete appear here, and you can restore them.")) }
            items.forEach { x ->
                item(key = "${x.kind}${x.id}") {
                    val left = 30 - ((System.currentTimeMillis() - x.deletedAt) / 86_400_000L).coerceIn(0, 30)
                    SectionCard { ListRow(x.title.ifBlank { t("Entry") }, subtitle = listOfNotNull(x.amount?.let { f.money(it, x.currency ?: f.baseCurrency) }, t("%1 days left", f.digits("$left"))).joinToString(" · "), trailing = { LinkButton({ plan.restore(x) }) { Text(t("Restore")) } }) }
                }
            }
        }
    }
    if (emptying) ConfirmDialog(t("Empty the trash?"), t("These items are deleted permanently. This cannot be undone."), t("Erase"), { emptying = false }, danger = true) { plan.emptyTrash() }
}

@Composable
fun ReceiptsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, onScan: () -> Unit = {}, go: (String) -> Unit) {
    val all by plan.receipts.collectAsStateWithLifecycle()
    val texts by plan.receiptTexts.collectAsStateWithLifecycle()
    var word by rememberSaveable { mutableStateOf("") }
    var kept by remember { mutableStateOf<ReceiptTextEntity?>(null) }
    val f = fmt
    val scans = remember(all) { all.groupBy { listOf(it.transactionId, it.outingId, it.textId, it.createdAt) }.values.sortedByDescending { it[0].createdAt } }
    val words = remember(texts) { texts.associateBy { it.id } to texts.filter { it.transactionId != null }.associateBy { it.transactionId } }
    fun textOf(r: Receipt): ReceiptTextEntity? = r.textId?.let { words.first[it] } ?: r.transactionId?.let { words.second[it] }
    val wanted = app.mizan.core.domain.KnowledgeBase.fold(word.trim().lowercase())
    val shown = remember(scans, words, wanted, s.transactions) {
        if (wanted.isEmpty()) scans else scans.filter { l ->
            val r = l[0]; val t = textOf(r); val x = s.transactions.firstOrNull { it.id == r.transactionId }
            app.mizan.core.domain.KnowledgeBase.fold(listOfNotNull(t?.merchant, t?.text, t?.note, x?.payee, x?.note, s.outings.firstOrNull { it.id == r.outingId }?.let { o -> o.name + " " + o.items.joinToString(" ") { it.name } }).joinToString(" ").lowercase()).contains(wanted)
        }
    }
    Screen(t("Receipts and warranties"), onBack, help = HelpPage.RECEIPTS, add = AddAction("Scan receipt", onClick = onScan)) { inner ->
        ScreenList(inner) {
            if (all.isEmpty()) item { EmptyState(Icons.Rounded.ReceiptLong, t("No receipts yet"), t("Photograph a receipt. Mizan reads the total, and the photo stays encrypted on this phone.")) }
            else item(key = "search") { TextBox(word, { word = it }, t("Search in the words on receipts"), Modifier.fillMaxWidth().testTag("receipt_search")) }
            if (all.isNotEmpty() && shown.isEmpty()) item(key = "none") { Hint(t("No receipt has this word on it.")) }
            items(shown.size, key = { shown[it][0].id }) { i ->
                val l = shown[i]; val r = l[0]
                val x = s.transactions.firstOrNull { it.id == r.transactionId }
                val bill = s.outings.firstOrNull { it.id == r.outingId }
                val text = textOf(r)
                val only = text?.takeIf { x == null && bill == null }
                val until = text?.warrantyUntil ?: l.firstNotNullOfOrNull { it.warrantyUntil }
                SectionCard(onClick = x?.let { { go("tx/${it.id}") } } ?: bill?.let { { go("outing/${it.id}") } } ?: only?.let { { kept = it } }) {
                    ReceiptPages(l) { plan.deleteReceipt(it) }
                    ListRow(x?.payee?.ifBlank { null } ?: bill?.name ?: text?.merchant?.ifBlank { null } ?: t("Receipt"), subtitle = listOfNotNull((x?.date ?: text?.date)?.let(f::date), if (only != null) t("kept only") else null, until?.let { if (it < s.today) t("Warranty ended %1", f.date(it)) else t("Warranty until %1", f.date(it)) }).joinToString(" · "), trailing = { if (x != null) MoneyText(x.amount, currency = x.currency) else only?.amount?.let { Text(f.money(it, only.currency), style = MaterialTheme.typography.titleSmall) } })
                    if (wanted.isNotEmpty() && text != null) text.text.lines().firstOrNull { app.mizan.core.domain.KnowledgeBase.fold(it.lowercase()).contains(wanted) }?.let { Hint("“${it.trim()}”", Modifier.testTag("receipt_match")) }
                }
            }
        }
    }
    kept?.let { x -> KeptForm(x, plan) { kept = null } }
}

/** A receipt that was only kept: its shop, note and warranty can change, and no balance is touched. */
@Composable
private fun KeptForm(x: ReceiptTextEntity, plan: PlanViewModel, onDismiss: () -> Unit) {
    var merchant by rememberSaveable { mutableStateOf(x.merchant) }
    var note by rememberSaveable { mutableStateOf(x.note) }
    var date by remember { mutableStateOf(x.date) }
    var until by remember { mutableStateOf(x.warrantyUntil) }
    FormSheet(t("Receipt"), onDismiss, t("Save"), true, { plan.changeKept(x.copy(merchant = merchant.trim(), note = note.trim(), date = date, warrantyUntil = until), onDismiss) }, { plan.dropKept(x); onDismiss() }) {
        TextBox(merchant, { merchant = it.take(60) }, t("Shop"), Modifier.testTag("kept_shop"))
        DateBox(t("Date"), date) { d -> d?.let { date = it } }
        WarrantyPicker(date, until) { until = it }
        TextBox(note, { note = it.take(500) }, t("Note (optional)"), singleLine = false)
        if (x.text.isNotBlank()) SectionCard { Hint(t("Words on the receipt")); Text(x.text.take(1_500), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
fun TagsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    var editing by remember { mutableStateOf<app.mizan.core.domain.Tag?>(null) }
    val uses = remember(s.transactions) { s.transactions.flatMap { it.tagIds }.groupingBy { it }.eachCount() }
    Screen(t("Tags"), onBack, help = HelpPage.TAGS, add = AddAction("Add tag") { editing = app.mizan.core.domain.Tag(name = "") }) { inner ->
        ScreenList(inner) {
            if (s.tags.isEmpty()) item { EmptyState(Icons.Rounded.Sell, t("No tags yet"), t("Tags group entries across categories, such as a trip or a project.")) }
            items(s.tags.size, key = { s.tags[it].id }) { i -> val x = s.tags[i]; ListRow(x.name, subtitle = t("Entries: %1", f.digits("${uses[x.id] ?: 0}")), onClick = { editing = x }) }
        }
    }
    editing?.let { x ->
        var name by rememberSaveable { mutableStateOf(x.name) }
        FormSheet(if (x.id == 0L) t("Add tag") else t("Edit tag"), { editing = null }, t("Save"), name.isNotBlank(), { plan.saveTag(x.copy(name = name)) { editing = null } }, if (x.id == 0L) null else ({ plan.deleteTag(x); editing = null })) { TextBox(name, { name = it }, t("Name")) }
    }
}
