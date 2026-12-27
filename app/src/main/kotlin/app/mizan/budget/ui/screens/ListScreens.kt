package app.mizan.budget.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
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
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.ui.AccentChoices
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
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.fullName
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountBalance
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryTemplate
import app.mizan.core.domain.Invoice
import app.mizan.core.domain.Iou
import app.mizan.core.domain.MileageTrip
import app.mizan.core.domain.PlannedStatus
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

private val AccountColors = ChartPalette.map { it.toArgb() }

@Composable
private fun AddButton(label: String, onClick: () -> Unit) = IconButton(onClick) { Icon(Icons.Rounded.Add, label) }

@Composable
fun AccountsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    var editing by remember { mutableStateOf<Account?>(null) }
    var reconciling by remember { mutableStateOf<AccountBalance?>(null) }
    val fresh = Account(name = "", type = AccountType.CASH, currency = s.settings.baseCurrency, color = AccountColors[s.accounts.size % AccountColors.size], sortOrder = s.accounts.size)
    Screen(t("Accounts"), onBack, actions = { AddButton(t("Add account")) { editing = fresh } }) { inner ->
        ScreenList(inner) {
            val (archived, active) = s.balances.partition { it.account.archived }
            if (cashAccounts(s).isNotEmpty()) item(key = "cash") { SectionCard { app.mizan.budget.ui.NavRow(t("Cash check"), Icons.Rounded.Payments, t("Count your wallet and find the gap")) { go("cash") } } }
            (active + archived).forEach { b ->
                item(key = b.account.id) {
                    SectionCard {
                        ListRow(
                            b.account.name + if (b.account.archived) " · " + t("Archived") else "", onClick = { go("transactions?account=${b.account.id}") }, subtitle = f.t(accountTypeName(b.account.type)) + " · " + b.account.currency,
                            leading = { Icon(CategoryIcons.account(b.account.type), null, tint = chartColor(b.account.color, 0)) },
                            trailing = { Column(horizontalAlignment = Alignment.End) { MoneyText(b.current, currency = b.account.currency); if (b.account.currency != s.settings.baseCurrency) Hint(f.money(b.base)) } },
                        )
                        if (b.projected != b.current) Hint(t("After pending entries: %1", f.money(b.projected, b.account.currency)))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton({ reconciling = b }) { Text(t("Adjust balance")) }
                            TextButton({ editing = b.account }) { Text(t("Edit")) }
                            TextButton({ plan.archiveAccount(b.account) }) { Text(if (b.account.archived) t("Unarchive") else t("Archive")) }
                        }
                    }
                }
            }
        }
    }
    reconciling?.let { b ->
        var actual by rememberSaveable { mutableStateOf<Long?>(null) }
        FormSheet(t("Adjust %1", b.account.name), { reconciling = null }, t("Save"), actual != null, { plan.reconcile(b.account, actual ?: 0) { reconciling = null } }) {
            Text(t("Mizan says %1. What do you really have?", f.money(b.current, b.account.currency, reveal = true)))
            AmountBox(actual, { actual = it }, t("Real balance"), b.account.currency)
            actual?.let { Hint(t("This adds an adjustment of %1. It does not count as spending or income.", f.money(it - b.current, b.account.currency, signed = true, reveal = true))) }
        }
    }
    editing?.let { a ->
        var name by rememberSaveable { mutableStateOf(a.name) }
        var type by rememberSaveable { mutableStateOf(a.type) }
        var currency by rememberSaveable { mutableStateOf(a.currency) }
        var opening by rememberSaveable { mutableStateOf<Long?>(a.openingBalance) }
        var color by rememberSaveable { mutableStateOf(a.color) }
        var tail by rememberSaveable { mutableStateOf(a.cardTail.orEmpty()) }
        var worth by rememberSaveable { mutableStateOf(a.includeInNetWorth) }
        var safe by rememberSaveable { mutableStateOf(a.includeInSafeToSpend) }
        var savings by rememberSaveable { mutableStateOf(a.savings) }
        var stats by rememberSaveable { mutableStateOf(a.includeInStats) }
        var pinned by rememberSaveable { mutableStateOf(a.pinned) }
        FormSheet(
            if (a.id == 0L) t("Add account") else t("Edit account"), { editing = null }, t("Save"), name.isNotBlank(),
            { plan.saveAccount(a.copy(name = name.trim(), type = type, currency = currency, openingBalance = opening ?: 0, color = color, cardTail = tail.filter { it.isDigit() }.takeLast(4).ifEmpty { null }, includeInNetWorth = worth, includeInSafeToSpend = safe, includeInStats = stats, pinned = pinned, savings = savings)) { editing = null } },
            if (a.id == 0L) null else ({ plan.trash(TrashKind.ACCOUNT, a.id, a.name); editing = null }),
        ) {
            TextBox(name, { name = it }, t("Name"))
            ChoiceChips(AccountType.entries.toList(), type, { f.t(accountTypeName(it)) }) { if (it == AccountType.SAVINGS && type != it) savings = true; type = it }
            CurrencyPicker(t("Currency"), Currencies.of(currency)) { currency = it.code }
            AmountBox(opening, { opening = it }, t("Opening balance"), currency)
            if (type.liability) Hint(t("Enter what you owe as a negative number."))
            TextBox(tail, { tail = it }, t("Last 4 digits of the card (optional)"), keyboard = androidx.compose.ui.text.input.KeyboardType.Number)
            ColorChoice(AccountColors, color) { color = it }
            SwitchRow(t("Pin to the front"), pinned) { pinned = it }
            SwitchRow(t("Count in net worth"), worth) { worth = it }
            SwitchRow(t("This is a savings account"), savings, t("Counts in the savings total and history")) { savings = it }
            SwitchRow(t("Count in Safe to spend"), safe) { safe = it }
            SwitchRow(t("Count in statistics"), stats) { stats = it }
        }
    }
}

fun accountTypeName(x: AccountType) = when (x) {
    AccountType.CASH -> "Cash"; AccountType.BANK -> "Bank account"; AccountType.CARD -> "Card"; AccountType.EWALLET -> "E-wallet"; AccountType.SAVINGS -> "Savings account"; AccountType.LOAN -> "Loan or mortgage"
    AccountType.INVESTMENT -> "Investments"; AccountType.RETIREMENT -> "Retirement"; AccountType.CRYPTO -> "Crypto"; AccountType.PROPERTY -> "Property"
}

@Composable
fun CategoriesScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    var library by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf(listOf<Long>()) }
    if (library) { androidx.activity.compose.BackHandler { library = false }; CategoryLibraryScreen(s, plan) { library = false }; return }
    var kind by rememberSaveable { mutableStateOf(CategoryKind.EXPENSE) }
    var editing by remember { mutableStateOf<Category?>(null) }
    val fresh = Category(name = "", kind = kind, color = AccountColors[s.categories.size % AccountColors.size], sortOrder = s.categories.size)
    Screen(t("Categories"), onBack, actions = { AddButton(t("Add category")) { editing = fresh } }) { inner ->
        ScreenList(inner) {
            item { ChoiceChips(CategoryKind.entries.toList(), kind, { f.t(if (it == CategoryKind.EXPENSE) "Expense" else "Income") }) { kind = it } }
            item(key = "library") { SectionCard { app.mizan.budget.ui.NavRow(t("Ready categories"), Icons.Rounded.LibraryAdd, t("Many options for vehicle, home, health and more. Pick what you need.")) { library = true } } }
            s.categories.filter { it.kind == kind && it.parentId == null }.forEach { c ->
                item(key = c.id) {
                    SectionCard {
                        val inside = s.categories.filter { it.parentId == c.id }
                        val unfolded = c.id in opened
                        ListRow(
                            f.t(c.name) + if (c.archived) " · " + t("Archived") else "", onClick = { editing = c }, leading = { CategoryDot(c.icon, c.color) },
                            subtitle = listOfNotNull(if (kind == CategoryKind.EXPENSE) f.t(bucketName(c.bucket)) else null, if (inside.isEmpty()) null else t("%1 subcategories", f.digits("${inside.size}"))).joinToString(" · ").ifEmpty { null },
                            trailing = {
                                if (c.pinned) Icon(Icons.Rounded.PushPin, t("Pinned"), tint = MaterialTheme.colorScheme.primary)
                                IconButton({ opened = if (unfolded) opened - c.id else opened + c.id }, Modifier.testTag("open_${c.name}")) { Icon(if (unfolded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, t("Subcategories of %1", f.t(c.name))) }
                            },
                        )
                        if (unfolded) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            inside.forEach { x -> Chip(f.t(x.name), icon = CategoryIcons.of(x.icon)) { editing = x } }
                            Chip(t("Add subcategory"), icon = Icons.Rounded.Add) { editing = fresh.copy(parentId = c.id, icon = c.icon, color = c.color, bucket = c.bucket) }
                        }
                    }
                }
            }
        }
    }
    editing?.let { c ->
        val shownName = f.t(c.name)
        var name by rememberSaveable { mutableStateOf(shownName) }
        var bucket by rememberSaveable { mutableStateOf(c.bucket) }
        var icon by rememberSaveable { mutableStateOf(c.icon) }
        var color by rememberSaveable { mutableStateOf(c.color) }
        var stats by rememberSaveable { mutableStateOf(c.includeInStats) }
        var safe by rememberSaveable { mutableStateOf(c.includeInSafeToSpend) }
        var pinned by rememberSaveable { mutableStateOf(c.pinned) }
        FormSheet(
            if (c.id == 0L) t("Add category") else t("Edit category"), { editing = null }, t("Save"), name.isNotBlank(),
            { plan.saveCategory(c.copy(name = if (name.trim() == shownName) c.name else name.trim(), bucket = bucket, icon = icon, color = color, includeInStats = stats, includeInSafeToSpend = safe, pinned = pinned)) { editing = null } },
            if (c.id == 0L) null else ({ plan.trash(TrashKind.CATEGORY, c.id, f.t(c.name)); editing = null }),
        ) {
            TextBox(name, { name = it }, t("Name"))
            // Ready names for this category, so most subcategories need no typing.
            val parentName = s.category(c.parentId)?.name
            val taken = s.categories.filter { it.parentId == c.parentId }.map { it.name.lowercase() }.toSet()
            if (c.id == 0L && parentName != null) Starter.library.firstOrNull { it.name.equals(parentName, true) }?.children?.filter { it.name.lowercase() !in taken }?.takeIf { it.isNotEmpty() }?.let { l ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { l.forEach { x -> Chip(f.t(x.name), name == f.t(x.name), CategoryIcons.of(x.icon)) { name = f.t(x.name); icon = x.icon } } }
            }
            if (c.kind == CategoryKind.EXPENSE) ChoiceChips(Bucket.entries.toList(), bucket, { f.t(bucketName(it)) }) { bucket = it }
            ColorChoice(AccountColors, color) { color = it }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CategoryIcons.all.forEach { (key, image) -> IconButton({ icon = key }) { Icon(image, key, tint = if (icon == key) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) } }
            }
            SwitchRow(t("Pin to the front"), pinned) { pinned = it }
            SwitchRow(t("Count in statistics"), stats) { stats = it }
            SwitchRow(t("Count in Safe to spend"), safe) { safe = it }
            if (c.id != 0L) TextButton({ plan.archiveCategory(c); editing = null }) { Text(if (c.archived) t("Unarchive") else t("Archive")) }
        }
    }
}

fun bucketName(b: Bucket) = when (b) { Bucket.NEEDS -> "Needs"; Bucket.WANTS -> "Wants"; Bucket.SAVINGS -> "Savings and debt" }

@Composable
fun RecurringScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    var editing by remember { mutableStateOf<RecurringItem?>(null) }
    var generator by rememberSaveable { mutableStateOf(false) }
    val account = s.activeAccounts.firstOrNull()
    fun fresh() = account?.let { RecurringItem(name = "", type = TxType.EXPENSE, amount = 0, accountId = it.id, recurrence = Recurrence(Frequency.MONTHLY, 1, s.today), nextDate = s.today) }
    val active = s.context.recurring.filter { it.active }
    val monthly = active.filter { it.type == TxType.EXPENSE }.sumOf { s.context.toBase(it.accountId, it.recurrence.monthlyEquivalent(it.amount)) }
    Screen(t("Bills and subscriptions"), onBack, actions = { AddButton(t("Add bill")) { editing = fresh() } }) { inner ->
        ScreenList(inner) {
            if (s.context.recurring.isEmpty()) item { EmptyState(Icons.Rounded.Inbox, t("No bills yet"), t("Add rent, subscriptions or your salary. They count in Safe to spend before they are due."), action = t("Add bill"), onAction = { editing = fresh() }) }
            else item { SectionCard { Hint(t("Bills cost about")); app.mizan.budget.ui.BigMoney(monthly, style = MaterialTheme.typography.headlineMedium); Hint(t("a month · %1 a year", f.money(monthly * 12))) } }
            if (account != null && s.context.recurring.none { it.id == s.settings.generatorItem }) item(key = "generator") { SectionCard { app.mizan.budget.ui.NavRow(t("Generator bill"), Icons.Rounded.Bolt, t("Amperes times the price of one")) { generator = true } } }
            s.context.recurring.forEach { r ->
                item(key = r.id) {
                    SectionCard(onClick = { if (r.id == s.settings.generatorItem) generator = true else editing = r }) {
                        ListRow(r.name, subtitle = listOfNotNull(f.t(frequencyName(r.recurrence.frequency, r.recurrence.interval), f.digits("${r.recurrence.interval}")), if (r.active) t("next %1", f.date(r.nextDate)) else t("Paused"), if (r.autoPost) t("added automatically") else t("asks first")).joinToString(" · "), trailing = { MoneyText(if (r.type == TxType.INCOME) r.amount else -r.amount, currency = s.account(r.accountId)?.currency ?: s.settings.baseCurrency, signed = true) })
                    }
                }
            }
        }
    }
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
        FormSheet(
            if (r.id == 0L) t("Add bill") else t("Edit bill"), { editing = null }, t("Save"), name.isNotBlank() && (amount ?: 0) > 0 && (type != TxType.TRANSFER || (toId != null && toId != accountId)),
            {
                // Moving the next date re-anchors the schedule; otherwise the original day of the month is kept.
                val anchor = if (next == r.nextDate && r.id != 0L && frequency == r.recurrence.frequency && interval == r.recurrence.interval) r.recurrence.anchor else next
                plan.saveRecurring(r.copy(name = name.trim(), type = type, amount = amount ?: 0, accountId = accountId, toAccountId = toId.takeIf { type == TxType.TRANSFER }, categoryId = categoryId, recurrence = Recurrence(frequency, interval, anchor, until), nextDate = next, autoPost = auto, subscription = subscription, active = on)) { editing = null }
            },
            if (r.id == 0L) null else ({ plan.deleteRecurring(r); editing = null }),
        ) {
            ChoiceChips(listOf(TxType.EXPENSE, TxType.INCOME, TxType.TRANSFER), type, { f.t(f.typeName(it)) }) { type = it; categoryId = null }
            TextBox(name, { name = it }, t("Name"))
            AmountBox(amount, { amount = it }, t("Amount"), s.account(accountId)?.currency ?: s.settings.baseCurrency)
            Picker(t("Account"), s.activeAccounts, s.account(accountId), { it.name }) { a -> a?.let { accountId = it.id } }
            if (type == TxType.TRANSFER) Picker(t("To"), s.activeAccounts.filter { it.id != accountId }, s.account(toId), { it.name }) { toId = it?.id }
            else Picker(t("Category"), QuickAddViewModel.categoriesFor(s.activeCategories, type), s.category(categoryId), { s.fullName(it, f) }, none = t("Uncategorized")) { categoryId = it?.id }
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
    var extra by rememberSaveable { mutableStateOf<Long?>(0) }
    val fresh = Debt(name = "", balance = 0, aprBps = 0, minimum = 0)
    Screen(t("Debts"), onBack, actions = { AddButton(t("Add debt")) { editing = fresh } }) { inner ->
        ScreenList(inner) {
            if (debts.isEmpty()) { item { EmptyState(Icons.Rounded.Inbox, t("No debts recorded"), t("Add what you owe to compare two ways to pay it off."), action = t("Add debt"), onAction = { editing = fresh }) }; return@ScreenList }
            items(debts.size, key = { debts[it].id }) { i -> debts[i].let { d -> SectionCard(onClick = { editing = d }) { ListRow(d.name, subtitle = t("%1 interest a year · minimum %2", f.percent(d.aprBps), f.money(d.minimum)), trailing = { MoneyText(d.balance) }) } } }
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
        }
    }
    editing?.let { d ->
        var name by rememberSaveable { mutableStateOf(d.name) }
        var balance by rememberSaveable { mutableStateOf<Long?>(d.balance) }
        var rate by rememberSaveable { mutableStateOf(if (d.aprBps == 0L) "" else AmountParser.toPlain(d.aprBps, 2)) }
        var minimum by rememberSaveable { mutableStateOf<Long?>(d.minimum) }
        var account by rememberSaveable { mutableStateOf(d.accountId) }
        val linked = s.balances.firstOrNull { it.account.id == account }
        FormSheet(if (d.id == 0L) t("Add debt") else t("Edit debt"), { editing = null }, t("Save"), name.isNotBlank() && (linked != null || (balance ?: 0) > 0), { plan.saveDebt(d.copy(name = name.trim(), accountId = account, balance = linked?.let { maxOf(0, -it.base) } ?: balance ?: 0, aprBps = AmountParser.parse(rate, 2) ?: 0, minimum = minimum ?: 0)) { editing = null } }, if (d.id == 0L) null else ({ plan.deleteDebt(d); editing = null })) {
            TextBox(name, { name = it }, t("Name"))
            val loans = s.activeAccounts.filter { it.type.liability || it.type == AccountType.CARD }
            if (loans.isNotEmpty()) app.mizan.budget.ui.Picker(t("Follow the balance of an account"), loans, s.account(account), { it.name }, none = t("No, I enter it myself")) { account = it?.id }
            if (linked == null) AmountBox(balance, { balance = it }, t("Amount owed"), s.settings.baseCurrency) else Hint(t("Owed now: %1", f.money(maxOf(0, -linked.base))))
            TextBox(rate, { rate = it }, t("Interest per year, %"), keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal)
            AmountBox(minimum, { minimum = it }, t("Minimum monthly payment"), s.settings.baseCurrency)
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
    Screen(t("Shared bills and IOUs"), onBack, actions = { AddButton(t("Add IOU")) { editing = fresh } }) { inner ->
        ScreenList(inner) {
            if (all.isEmpty()) item { EmptyState(Icons.Rounded.Inbox, t("No shared bills or IOUs yet"), t("Share a bill in Quick Add, or add a loan between friends here."), action = t("Add IOU"), onAction = { editing = fresh }) }
            open.groupBy { it.person to it.currency }.forEach { (key, list) ->
                item(key = "p${key.first}${key.second}") {
                    val sum = list.sumOf { it.amount }
                    SectionCard {
                        ListRow(key.first, subtitle = if (sum >= 0) t("owes you") else t("you owe"), trailing = { MoneyText(kotlin.math.abs(sum), currency = key.second, color = if (sum >= 0) moneyColors.income else moneyColors.expense) })
                        list.forEach { x -> ListRow(x.note.ifBlank { t("Loan") }, subtitle = f.date(x.date), onClick = { editing = x }, trailing = { Row(verticalAlignment = Alignment.CenterVertically) { Text(f.money(x.amount, x.currency, signed = true)); TextButton({ settling = x }) { Text(t("Settle")) } } }) }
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
    Screen(t("Automatic rules"), onBack, actions = { AddButton(t("Add rule")) { editing = Rule(name = "") } }) { inner ->
        ScreenList(inner) {
            item { Hint(t("Rules choose a category for imports, bank alerts, voice entries and receipts. When you correct a category, Mizan learns a new rule.")) }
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
            Picker(t("Set category"), QuickAddViewModel.grouped(s.activeCategories), s.category(category), { s.fullName(it, f) }, none = t("No change")) { category = it?.id }
            if (s.tags.isNotEmpty()) Picker(t("Add tag"), s.tags, s.tags.firstOrNull { it.id == tag }, { it.name }, none = t("None")) { tag = it?.id }
            TextBox(payee, { payee = it }, t("Rename payee to (optional)"))
            Picker(t("Split part into"), QuickAddViewModel.grouped(s.activeCategories).filter { it.id != category }, s.category(second), { s.fullName(it, f) }, none = t("No split")) { second = it?.id }
            if (second != null) ChoiceChips(listOf(2_500L, 3_333L, 5_000L, 6_667L, 7_500L), share, { f.percent(it) }) { share = it }
            ChoiceChips(listOf(0, 5, 10), priority, { f.t(when (it) { 0 -> "Normal"; 5 -> "Before others"; else -> "Always first" }) }) { priority = it }
        }
    }
}

@Composable
fun TemplatesScreen(s: FinanceState, plan: PlanViewModel, quick: QuickAddViewModel, onBack: () -> Unit) {
    val f = fmt
    val all by plan.templates.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<EntryTemplate?>(null) }
    val fresh = EntryTemplate(name = "", type = TxType.EXPENSE, amount = null, accountId = null, categoryId = null)
    Screen(t("Templates"), onBack, actions = { AddButton(t("Add template")) { editing = fresh } }) { inner ->
        ScreenList(inner) {
            if (all.isEmpty()) item { EmptyState(Icons.Rounded.Inbox, t("No templates yet"), t("Save things you buy often, like coffee or fuel, and add them with one tap."), action = t("Add template"), onAction = { editing = fresh }) }
            all.forEach { x -> item(key = x.id) { SectionCard { ListRow(x.name, subtitle = x.categoryId?.let { id -> s.category(id)?.name }?.let(f::t), onClick = { editing = x }, trailing = { Row(verticalAlignment = Alignment.CenterVertically) { x.amount?.let { Text(f.money(it, s.account(x.accountId)?.currency ?: s.settings.baseCurrency)) }; TextButton({ quick.openTemplate(x) }) { Text(t("Use")) } } }) } } }
        }
    }
    editing?.let { x ->
        var name by rememberSaveable { mutableStateOf(x.name) }
        var type by rememberSaveable { mutableStateOf(x.type) }
        var amount by rememberSaveable { mutableStateOf(x.amount) }
        var account by rememberSaveable { mutableStateOf(x.accountId) }
        var category by rememberSaveable { mutableStateOf(x.categoryId) }
        var pinned by rememberSaveable { mutableStateOf(x.pinned) }
        FormSheet(if (x.id == 0L) t("Add template") else t("Edit template"), { editing = null }, t("Save"), name.isNotBlank(), { plan.saveTemplate(x.copy(name = name.trim(), type = type, amount = amount?.takeIf { it > 0 }, accountId = account, categoryId = category, pinned = pinned)) { editing = null } }, if (x.id == 0L) null else ({ plan.deleteTemplate(x); editing = null })) {
            TextBox(name, { name = it }, t("Name"))
            ChoiceChips(listOf(TxType.EXPENSE, TxType.INCOME), type, { f.t(f.typeName(it)) }) { type = it; category = null }
            Picker(t("Account"), s.activeAccounts, s.account(account), { it.name }, none = t("Last used")) { account = it?.id }
            AmountBox(amount, { amount = it }, t("Amount (optional)"), s.account(account)?.currency ?: s.settings.baseCurrency)
            Picker(t("Category"), QuickAddViewModel.categoriesFor(s.activeCategories, type), s.category(category), { s.fullName(it, f) }, none = t("Uncategorized")) { category = it?.id }
            SwitchRow(t("Show on Home and in the widget"), pinned) { pinned = it }
        }
    }
}

@Composable
fun PlannedScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val all by plan.planned.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    val now = app.mizan.budget.data.Clock.now()
    Screen(t("Cooling-off list"), onBack, actions = { AddButton(t("Add purchase")) { adding = true } }) { inner ->
        ScreenList(inner) {
            item { Hint(t("Add something you want but do not need, then decide after %1 hours.", f.digits("${s.settings.coolingHours}"))) }
            if (all.isEmpty()) item { EmptyState(Icons.Rounded.Inbox, t("Nothing waiting"), t("Add something you are tempted to buy."), action = t("Add purchase"), onAction = { adding = true }) }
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
    Screen(t("Bank alerts"), onBack) { inner ->
        ScreenList(inner) {
            if (waiting.isEmpty()) item { EmptyState(Icons.Rounded.Inbox, t("No alerts to review"), t("New bank alerts appear here for you to confirm.")) }
            waiting.forEach { x ->
                item(key = x.id) {
                    SectionCard(Modifier.animateItem()) {
                        ListRow(x.payee.ifBlank { f.t(f.typeName(x.type)) }, subtitle = listOfNotNull(f.date(x.date), x.categoryHint?.let(f::t), x.accountHint?.let { "•••• $it" }).joinToString(" · "), trailing = { MoneyText(if (x.type == TxType.INCOME) x.amount else -x.amount, currency = x.currency, signed = true, color = if (x.type == TxType.INCOME) moneyColors.income else MaterialTheme.colorScheme.onSurface) })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button({ quick.openSuggestion(x) }) { Text(t("Review and save")) }; TextButton({ plan.dismissSuggestion(x) }) { Text(t("Dismiss")) } }
                    }
                }
            }
        }
    }
}

/** Everything Mizan knows a name for. What is already there is ticked and stays as it is. */
@Composable
private fun CategoryLibraryScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    var chosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    Screen(t("Ready categories"), onBack) { inner ->
        ScreenList(inner) {
            item { Hint(t("Tap what you need, then add it all at once. What you already have is ticked.")) }
            // What still has something to add comes first.
            val owned = Starter.library.filter { it.children.isNotEmpty() }.associateWith { c ->
                val mine = s.categories.firstOrNull { it.parentId == null && it.kind == c.kind && it.name.equals(c.name, true) }
                s.categories.filter { mine != null && it.parentId == mine.id }.map { it.name.lowercase() }.toSet()
            }
            owned.entries.sortedBy { (c, have) -> c.children.all { it.name.lowercase() in have } }.forEach { (c, have) ->
                item(key = c.name) {
                    val open = c.children.filter { it.name.lowercase() !in have }
                    val keys = open.map { c.name + "/" + it.name }
                    val all = keys.isNotEmpty() && keys.all { it in chosen }
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CategoryDot(c.icon, c.color)
                            Text(f.t(c.name), Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.titleMedium)
                            if (keys.isNotEmpty()) TextButton({ chosen = if (all) chosen - keys.toSet() else (chosen + keys).distinct() }) { Text(if (all) t("None") else t("Choose all")) }
                        }
                        VSpace(6.dp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            c.children.forEach { x ->
                                val key = c.name + "/" + x.name
                                val there = x.name.lowercase() in have
                                androidx.compose.material3.FilterChip(there || key in chosen, { chosen = if (key in chosen) chosen - key else chosen + key }, { Text(f.t(x.name)) }, Modifier.heightIn(min = 48.dp), enabled = !there, leadingIcon = { Icon(if (there || key in chosen) Icons.Rounded.Check else CategoryIcons.of(x.icon), null, Modifier.size(18.dp)) }, shape = MaterialTheme.shapes.small)
                            }
                        }
                    }
                }
            }
            if (chosen.isNotEmpty()) item(key = "add") {
                Button({
                    val wanted = Starter.library.mapNotNull { c -> c.children.filter { c.name + "/" + it.name in chosen }.takeIf { it.isNotEmpty() }?.let { c.copy(children = it) } }
                    plan.addCategories(wanted, onBack)
                }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("add_library")) { Text(t("Add %1 subcategories", f.digits("${chosen.size}"))) }
            }
        }
    }
}

/** The first [step] entries, and a button for more. Nothing is ever out of reach. */
@Composable
private fun <T> Growing(all: List<T>, step: Int, row: @Composable (T) -> Unit) {
    var shown by rememberSaveable { mutableStateOf(step) }
    all.take(shown).forEach { row(it) }
    if (all.size > shown) TextButton({ shown += step * 2 }) { Text(t("Show more: %1", fmt.digits("${all.size - shown}"))) }
}

@Composable
fun BusinessScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val trips by plan.trips.collectAsStateWithLifecycle()
    val invoices by plan.invoices.collectAsStateWithLifecycle()
    var trip by remember { mutableStateOf<MileageTrip?>(null) }
    var invoice by remember { mutableStateOf<Invoice?>(null) }
    val year = Period(CalendarDate.of(s.today.year, 1, 1), CalendarDate.of(s.today.year, 12, 31))
    val mine = s.transactions.filter { it.date in year }
    val business = mine.filter { it.scope == TxScope.BUSINESS && it.type != TxType.TRANSFER }
    Screen(t("Business and tax"), onBack) { inner ->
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
            DateBox(t("Issued"), issued) { d -> d?.let { issued = it } }; DateBox(t("Due"), due) { d -> d?.let { due = it } }; DateBox(t("Paid on"), paid, clearable = true) { paid = it }
        }
    }
}

@Composable
fun TrashScreen(plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val items by plan.trash.collectAsStateWithLifecycle()
    var emptying by rememberSaveable { mutableStateOf(false) }
    Screen(t("Trash"), onBack, actions = { if (items.isNotEmpty()) IconButton({ emptying = true }) { Icon(Icons.Rounded.Delete, t("Empty trash")) } }) { inner ->
        ScreenList(inner) {
            item { Hint(t("Deleted items stay here for 30 days.")) }
            if (items.isEmpty()) item { EmptyState(Icons.Rounded.Delete, t("The trash is empty"), t("Entries, accounts, budgets, goals and categories that you delete appear here, and you can restore them.")) }
            items.forEach { x ->
                item(key = "${x.kind}${x.id}") {
                    val left = 30 - ((System.currentTimeMillis() - x.deletedAt) / 86_400_000L).coerceIn(0, 30)
                    SectionCard { ListRow(x.title.ifBlank { t("Entry") }, subtitle = listOfNotNull(x.amount?.let { f.money(it, x.currency ?: f.baseCurrency) }, t("%1 days left", f.digits("$left"))).joinToString(" · "), trailing = { TextButton({ plan.restore(x) }) { Text(t("Restore")) } }) }
                }
            }
        }
    }
    if (emptying) ConfirmDialog(t("Empty the trash?"), t("These items are deleted permanently. This cannot be undone."), t("Erase"), { emptying = false }, danger = true) { plan.emptyTrash() }
}

@Composable
fun ReceiptsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val all by plan.receipts.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<Receipt?>(null) }
    val f = fmt
    Screen(t("Receipts and warranties"), onBack) { inner ->
        ScreenList(inner) {
            if (all.isEmpty()) item { EmptyState(Icons.Rounded.Inbox, t("No receipts yet"), t("Scan one from Quick Add. Photos are encrypted on this phone.")) }
            items(all.size, key = { all[it].id }) { i ->
                val r = all[i]
                val x = s.transactions.firstOrNull { it.id == r.transactionId }
                SectionCard(onClick = x?.let { { go("tx/${it.id}") } }) {
                    ReceiptImage(r)
                    TextButton({ deleting = r }) { Text(t("Delete photo")) }
                    ListRow(x?.payee?.ifBlank { null } ?: t("Receipt"), subtitle = listOfNotNull(x?.date?.let(f::date), r.warrantyUntil?.let { t("Warranty until %1", f.date(it)) }).joinToString(" · "), trailing = { x?.let { MoneyText(it.amount, currency = it.currency) } })
                }
            }
        }
    }
    deleting?.let { r -> app.mizan.budget.ui.ConfirmDialog(t("Delete this photo?"), t("The entry itself stays."), t("Delete photo"), { deleting = null }, danger = true) { plan.deleteReceipt(r) } }
}

@Composable
fun ReceiptImage(r: Receipt) {
    val vault = koinInject<ReceiptVault>()
    var full by rememberSaveable(r.id) { mutableStateOf(false) }
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, r.fileName) { value = withContext(Dispatchers.IO) { vault.bitmap(r.fileName)?.asImageBitmap() } }
    image?.let { Image(it, t("Receipt photo"), Modifier.fillMaxWidth().heightIn(max = if (full) 1_200.dp else 200.dp).clip(MaterialTheme.shapes.medium).clickable { full = !full }, contentScale = if (full) ContentScale.FillWidth else ContentScale.Crop) }
}

@Composable
fun TagsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    var editing by remember { mutableStateOf<app.mizan.core.domain.Tag?>(null) }
    val uses = remember(s.transactions) { s.transactions.flatMap { it.tagIds }.groupingBy { it }.eachCount() }
    Screen(t("Tags"), onBack, actions = { AddButton(t("Add tag")) { editing = app.mizan.core.domain.Tag(name = "") } }) { inner ->
        ScreenList(inner) {
            if (s.tags.isEmpty()) item { EmptyState(Icons.Rounded.Inbox, t("No tags yet"), t("Tags group entries across categories, such as a trip or a project.")) }
            items(s.tags.size, key = { s.tags[it].id }) { i -> val x = s.tags[i]; ListRow(x.name, subtitle = t("Entries: %1", f.digits("${uses[x.id] ?: 0}")), onClick = { editing = x }) }
        }
    }
    editing?.let { x ->
        var name by rememberSaveable { mutableStateOf(x.name) }
        FormSheet(if (x.id == 0L) t("Add tag") else t("Edit tag"), { editing = null }, t("Save"), name.isNotBlank(), { plan.saveTag(x.copy(name = name)) { editing = null } }, if (x.id == 0L) null else ({ plan.deleteTag(x); editing = null })) { TextBox(name, { name = it }, t("Name")) }
    }
}
