package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ColorChoice
import app.mizan.budget.ui.CurrencyPicker
import app.mizan.budget.ui.DeltaChip
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroButton
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.LegendDot
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.ShareBar
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.TrendChart
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.TrashKind
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountBalance
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.TxType
import app.mizan.core.domain.Wealth
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.TimeRanges
import kotlinx.collections.immutable.toImmutableList

private fun groupName(g: Wealth.Group) = when (g) { Wealth.Group.MONEY -> "Cash, bank and cards"; Wealth.Group.SAVINGS -> "Savings"; Wealth.Group.INVESTMENTS -> "Investments and crypto"; Wealth.Group.PROPERTY -> "Property"; Wealth.Group.LOANS -> "Loans" }
private fun groupColor(g: Wealth.Group) = Color(when (g) { Wealth.Group.MONEY -> 0xFF3F7CAC; Wealth.Group.SAVINGS -> 0xFF2F8F5B; Wealth.Group.INVESTMENTS -> 0xFF7A6BC4; Wealth.Group.PROPERTY -> 0xFFB0892F; Wealth.Group.LOANS -> 0xFFB5483A })

/** Everything you own and owe, sorted the way people think of it. */
@Composable
fun AccountsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    var editing by remember { mutableStateOf<Account?>(null) }
    var old by rememberSaveable { mutableStateOf(false) }
    val fresh = Account(name = "", type = AccountType.CASH, currency = s.settings.baseCurrency, color = AccountColors[s.accounts.size % AccountColors.size], sortOrder = s.accounts.size)
    val history = remember(s) { s.worthHistory(13).toImmutableList() }
    Screen(t("Accounts"), onBack, help = HelpPage.ACCOUNTS, add = AddAction("Add account", "add_account") { editing = fresh }) { inner ->
        ScreenList(inner) {
            val (archived, active) = s.balances.partition { it.account.archived }
            val groups = Wealth.Group.entries.map { g -> g to active.filter { Wealth.group(it.account) == g } }.filter { it.second.isNotEmpty() }
            item(key = "worth") {
                val counted = active.filter { it.account.includeInNetWorth }
                HeroCard {
                    HeroText(t("Net worth"), style = MaterialTheme.typography.titleMedium)
                    BigMoney(s.context.netWorth, Modifier.testTag("net_worth"), color = LocalContentColor.current)
                    HeroText(t("You own %1 and owe %2.", f.money(counted.filter { it.base > 0 }.sumOf { it.base }), f.money(-counted.filter { it.base < 0 }.sumOf { it.base })))
                    if (history.size > 2) TrendChart(history, f.month(s.today.withDayClamped(1).plusMonths(1 - history.size)), t("Now"), Modifier.padding(top = 12.dp), 80.dp, color = LocalContentColor.current)
                }
            }
            if (groups.count { (_, l) -> l.sumOf { it.base } > 0 } > 1) item(key = "shares") {
                SectionCard {
                    val own = groups.map { (g, l) -> g to l.sumOf { it.base } }.filter { it.second > 0 }
                    val all = own.sumOf { it.second }
                    ShareBar(own.map { (g, v) -> groupColor(g) to v }.toImmutableList())
                    VSpace(10.dp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        own.forEach { (g, v) -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { LegendDot(groupColor(g)); Hint(f.t(groupName(g)) + " " + f.percent(MoneyMath.ratioBps(v, all) ?: 0)) } }
                    }
                }
            }
            groups.forEach { (g, l) ->
                item(key = g.name) {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) { CardTitle(t(groupName(g)), Modifier.weight(1f)); Text(f.money(l.sumOf { it.base }), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        l.forEach { b -> AccountRow(b, s) { go("accountpage/${b.account.id}") } }
                    }
                }
            }
            if (cashCheckDue(s)) item(key = "cash") { SectionCard { NavRow(t("Cash check"), Icons.Rounded.Payments, t("Count your wallet and find the gap")) { go("cash") } } }
            if (archived.isNotEmpty()) item(key = "archived") {
                TextButton({ old = !old }) { Text(t("Archived accounts: %1", f.digits("${archived.size}"))) }
                if (old) SectionCard { archived.forEach { b -> AccountRow(b, s) { go("accountpage/${b.account.id}") } } }
            }
        }
    }
    editing?.let { a -> AccountForm(a, plan) { editing = null } }
}

@Composable
private fun AccountRow(b: AccountBalance, s: FinanceState, onClick: () -> Unit) {
    val f = fmt
    val day = s.assets[b.account.id]?.views?.let { l -> l.sumOf { v -> v.holding.changeBps?.let { c -> MoneyMath.mulDiv(v.value, c, MoneyMath.BPS + c) } ?: 0L } }?.takeIf { it != 0L }
    ListRow(
        b.account.name, onClick = onClick,
        subtitle = listOfNotNull(f.t(accountTypeName(b.account.type)), if (b.projected != b.current) f.t("After pending entries: %1", f.money(b.projected, b.account.currency)) else null, day?.let { f.t("today %1", f.money(it, b.account.currency, signed = true)) }).joinToString(" · "),
        leading = { Icon(CategoryIcons.account(b.account.type), null, tint = chartColor(b.account.color, 0)) },
        trailing = { Column(horizontalAlignment = Alignment.End) { MoneyText(b.current, currency = b.account.currency, color = if (b.current < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface); if (b.account.currency != s.settings.baseCurrency) Hint(f.money(b.base)) } },
    )
}

/** One account: how its balance moved, what is inside, and the newest entries. */
@Composable
fun AccountPage(id: Long, s: FinanceState, plan: PlanViewModel, wealth: WealthViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val b = s.balances.firstOrNull { it.account.id == id } ?: return
    val a = b.account
    var editing by remember { mutableStateOf(false) }
    var reconciling by rememberSaveable { mutableStateOf(false) }
    var days by rememberSaveable { mutableStateOf(90) }
    val curve = remember(s, id, days) { s.balanceDays(id, days).toImmutableList() }
    val month = TimeRanges.monthOf(s.today)
    val entries = remember(s.transactions, id) { s.transactions.filter { it.accountId == id } }
    val invests = a.type == AccountType.CRYPTO || a.type == AccountType.INVESTMENT || a.type == AccountType.RETIREMENT || s.assets[id] != null
    Screen(a.name, onBack, help = HelpPage.ACCOUNTS, actions = { IconButton({ editing = true }, Modifier.testTag("edit_account")) { Icon(Icons.Rounded.Edit, t("Edit account")) } }) { inner ->
        ScreenList(inner) {
            item(key = "balance") {
                HeroCard(alarm = b.current < 0 && !a.type.liability) {
                    HeroText(f.t(accountTypeName(a.type)))
                    BigMoney(b.current, currency = a.currency, color = LocalContentColor.current)
                    if (a.currency != s.settings.baseCurrency) HeroText(f.money(b.base))
                    if (b.projected != b.current) HeroText(t("After pending entries: %1", f.money(b.projected, a.currency)))
                    VSpace(12.dp)
                    HeroButton(t("Adjust balance"), Icons.Rounded.Tune) { reconciling = true }
                }
            }
            item(key = "curve") {
                SectionCard {
                    CardTitle(t("Balance over time"), delta = MoneyMath.deltaBps(curve.last(), curve.first()), goodWhenUp = true)
                    VSpace(8.dp)
                    ChoiceChips(listOf(30, 90, 365), days, { f.t(when (it) { 30 -> "30 days"; 90 -> "90 days"; else -> "1 year" }) }) { days = it }
                    VSpace(10.dp)
                    TrendChart(curve, f.date(s.today.plusDays(1 - days)), t("Now"))
                    val inside = entries.filter { it.date in month }
                    VSpace(8.dp)
                    ListRow(t("Money in this month"), trailing = { Text(f.money(inside.filter { it.amount > 0 }.sumOf { it.amount }, a.currency, signed = true), style = MaterialTheme.typography.titleSmall, color = moneyColors.income) })
                    ListRow(t("Money out this month"), trailing = { Text(f.money(inside.filter { it.amount < 0 }.sumOf { it.amount }, a.currency, signed = true), style = MaterialTheme.typography.titleSmall) })
                }
            }
            if (invests) item(key = "holdings") { HoldingsCard(s, a, wealth) }
            if (entries.isNotEmpty()) item(key = "entries") {
                SectionCard {
                    CardTitle(t("Recent"), action = t("See all"), onAction = { go("transactions?account=$id") })
                    entries.take(6).forEach { x ->
                        val c = s.category(x.categoryId)
                        ListRow(x.payee.ifBlank { c?.let { f.t(it.name) } ?: f.t(if (x.type == TxType.TRANSFER) "Transfer" else if (x.type == TxType.ADJUSTMENT) "Adjustment" else "Uncategorized") }, subtitle = f.date(x.date), onClick = { go("tx/${x.id}") }, trailing = { Text(f.money(x.amount, a.currency, signed = true), style = MaterialTheme.typography.titleSmall, color = if (x.amount > 0) moneyColors.income else MaterialTheme.colorScheme.onSurface) })
                    }
                }
            }
            item(key = "archive") { TextButton({ plan.archiveAccount(a); if (!a.archived) onBack() }) { Text(if (a.archived) t("Unarchive") else t("Archive this account")) } }
        }
    }
    if (reconciling) {
        var actual by rememberSaveable { mutableStateOf<Long?>(null) }
        // Prices move by themselves; only the money in the account can be counted.
        val inside = s.assets[id]?.extra ?: 0L
        var note by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Adjust %1", a.name), { reconciling = false }, t("Save"), actual != null, { plan.reconcile(a, actual ?: 0, note) { reconciling = false } }) {
            Text(t("Mizan says %1. What do you really have?", f.money(b.current - inside, a.currency, reveal = true)))
            if (inside != 0L) Hint(t("Coins, shares and gold are not part of this figure."))
            AmountBox(actual, { actual = it }, t("Real balance"), a.currency)
            actual?.let { Hint(t("This adds an adjustment of %1. It does not count as spending or income.", f.money(it - (b.current - inside), a.currency, signed = true, reveal = true))) }
            TextBox(note, { note = it }, t("Note (optional)"))
        }
    }
    if (editing) AccountForm(a, plan, onDeleted = onBack) { editing = false }
}

/** The kind first, then the name. Everything rarely needed is folded away. */
@Composable
fun AccountForm(a: Account, plan: PlanViewModel, onDeleted: () -> Unit = {}, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable { mutableStateOf(a.name) }
    var type by rememberSaveable { mutableStateOf(a.type) }
    var currency by rememberSaveable { mutableStateOf(a.currency) }
    var opening by rememberSaveable { mutableStateOf<Long?>(if (a.id == 0L) null else a.openingBalance) }
    var color by rememberSaveable { mutableStateOf(a.color) }
    var tail by rememberSaveable { mutableStateOf(a.cardTail.orEmpty()) }
    var worth by rememberSaveable { mutableStateOf(a.includeInNetWorth) }
    var safe by rememberSaveable { mutableStateOf(a.includeInSafeToSpend) }
    var savings by rememberSaveable { mutableStateOf(a.savings) }
    var stats by rememberSaveable { mutableStateOf(a.includeInStats) }
    var pinned by rememberSaveable { mutableStateOf(a.pinned) }
    var more by rememberSaveable { mutableStateOf(false) }
    val owed = type.liability
    // People know what they owe, not that a ledger calls it negative.
    fun signed(v: Long?): Long = (v ?: 0).let { if (owed && a.id == 0L) -MoneyMath.abs(it) else it }
    val fallback = t(accountTypeName(type))
    FormSheet(
        if (a.id == 0L) t("Add account") else t("Edit account"), onDismiss, t("Save"), true,
        { plan.saveAccount(a.copy(name = name.trim().ifEmpty { fallback }, type = type, currency = currency, openingBalance = signed(opening), color = color, cardTail = tail.filter { it.isDigit() }.takeLast(4).ifEmpty { null }, includeInNetWorth = worth, includeInSafeToSpend = safe, includeInStats = stats, pinned = pinned, savings = savings), onDismiss) },
        if (a.id == 0L) null else ({ plan.trash(TrashKind.ACCOUNT, a.id, a.name); onDismiss(); onDeleted() }),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AccountType.entries.forEach { x -> Chip(f.t(accountTypeName(x)), type == x, CategoryIcons.account(x), Modifier.testTag("type_${x.name.lowercase()}")) { if (x == AccountType.SAVINGS && type != x) savings = true; type = x } }
        }
        TextBox(name, { name = it }, t("Name, for example %1", fallback), Modifier.testTag("account_title"))
        CurrencyPicker(t("Currency"), Currencies.of(currency)) { currency = it.code }
        AmountBox(opening, { opening = it }, if (owed) t("What you owe now") else if (a.id == 0L) t("What is in it now") else t("Opening balance"), currency, Modifier.testTag("account_opening"))
        if (type == AccountType.CRYPTO || type == AccountType.INVESTMENT) Hint(t("Add your coins, shares or gold afterwards on the page of this account."))
        if (!more) TextButton({ more = true }) { Text(t("More options")) }
        else {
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
