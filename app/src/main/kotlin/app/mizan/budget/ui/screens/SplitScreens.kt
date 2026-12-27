package app.mizan.budget.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.CurrencyPicker
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Settlement
import app.mizan.core.domain.SplitCost
import app.mizan.core.domain.SplitGroup
import app.mizan.core.domain.SplitMath
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyMath

/** Trips, flats and dinners that several people pay for. */
@Composable
fun SplitGroupsScreen(s: FinanceState, vm: WealthViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val groups by vm.groups.collectAsStateWithLifecycle()
    val costs by vm.costs.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    Screen(t("Group costs"), onBack, actions = { IconButton({ adding = true }, Modifier.testTag("add_group")) { Icon(Icons.Rounded.Add, t("New group")) } }) { inner ->
        ScreenList(inner) {
            val l = groups ?: return@ScreenList
            if (l.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Group, t("No groups yet"), t("For a trip, a shared flat or a dinner. Everybody's costs go in, and Mizan says who pays whom."), action = t("New group"), onAction = { adding = true }) }
            l.forEach { g ->
                item(key = g.id) {
                    val mine = SplitMath.balances(g.members.size, costs.orEmpty().filter { it.groupId == g.id })[0]
                    SectionCard(onClick = { go("group/${g.id}") }) {
                        ListRow(g.name + if (g.archived) " · " + f.t("Archived") else "", subtitle = g.members.joinToString(), leading = { IconTile(Icons.Rounded.Group, 0xFF577590) }, trailing = {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(if (mine == 0L) f.t("even") else f.money(mine, g.currency, signed = true), style = MaterialTheme.typography.titleSmall, color = if (mine > 0) moneyColors.income else if (mine < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
                                if (mine != 0L) Hint(if (mine > 0) f.t("you get back") else f.t("you owe"))
                            }
                        })
                    }
                }
            }
        }
    }
    if (adding) GroupForm(null, s, vm, { adding = false }) { adding = false; go("group/$it") }
}

@Composable
fun SplitGroupScreen(id: Long, s: FinanceState, vm: WealthViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val groups by vm.groups.collectAsStateWithLifecycle()
    val all by vm.costs.collectAsStateWithLifecycle()
    val g = groups?.firstOrNull { it.id == id } ?: return
    val costs = remember(all, id) { all.orEmpty().filter { it.groupId == id } }
    val balances = remember(costs, g) { SplitMath.balances(g.members.size, costs) }
    val plan = remember(balances) { SplitMath.settle(balances) }
    var editing by remember { mutableStateOf<SplitCost?>(null) }
    var changing by rememberSaveable { mutableStateOf(false) }
    val fresh = SplitCost(groupId = id, title = "", amount = 0, paidBy = 0, shares = g.members.map { 1L }, date = s.today)
    Screen(g.name, onBack, actions = {
        if (costs.isNotEmpty()) IconButton({ runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, summary(g, costs, balances, plan, f)), g.name)) }.onFailure { Messages.show("No app was found that can take this file.") } }) { Icon(Icons.Rounded.Share, t("Share the summary")) }
        IconButton({ changing = true }) { Icon(Icons.Rounded.Edit, t("Edit")) }
        IconButton({ editing = fresh }, Modifier.testTag("add_cost")) { Icon(Icons.Rounded.Add, t("Add a cost")) }
    }) { inner ->
        ScreenList(inner) {
            item(key = "sum") {
                HeroCard {
                    HeroText(t("Spent together"), style = MaterialTheme.typography.titleMedium)
                    BigMoney(SplitMath.spent(costs), currency = g.currency, color = LocalContentColor.current)
                    HeroText(when { balances[0] > 0 -> t("You get back %1.", f.money(balances[0], g.currency)); balances[0] < 0 -> t("You owe %1.", f.money(-balances[0], g.currency)); else -> t("You are even.") })
                }
            }
            if (costs.isEmpty()) { item(key = "none") { EmptyState(Icons.Rounded.Group, t("No costs yet"), t("Add what somebody paid for the group."), action = t("Add a cost"), onAction = { editing = fresh }) }; return@ScreenList }
            if (plan.isNotEmpty()) item(key = "settle") {
                SectionCard {
                    CardTitle(t("Who pays whom"))
                    Hint(t("As few payments as possible"))
                    plan.forEach { x ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(g.members[x.from], Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(g.members[x.to], Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                            Text(f.money(x.amount, g.currency), style = MaterialTheme.typography.titleSmall)
                            TextButton({ vm.saveCost(SplitCost(groupId = id, title = "", amount = x.amount, paidBy = x.from, shares = List(g.members.size) { if (it == x.to) 1L else 0L }, date = s.today, settlement = true), g, null) {} }, Modifier.testTag("settle_${x.from}")) { Text(t("Paid")) }
                        }
                    }
                }
            }
            item(key = "people") {
                SectionCard {
                    CardTitle(t("Balances"))
                    g.members.forEachIndexed { i, name -> ListRow(name, trailing = { Text(f.money(balances[i], g.currency, signed = true), style = MaterialTheme.typography.titleSmall, color = if (balances[i] > 0) moneyColors.income else if (balances[i] < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface) }) }
                }
            }
            item(key = "costs") {
                SectionCard {
                    CardTitle(t("Costs"), action = t("Add"), onAction = { editing = fresh })
                    costs.forEach { c ->
                        ListRow(if (c.settlement) t("%1 paid %2", g.members[c.paidBy], g.members[c.shares.indexOfFirst { it > 0 }.coerceAtLeast(0)]) else c.title, subtitle = f.date(c.date) + if (c.settlement) "" else " · " + t("paid by %1", g.members[c.paidBy]), onClick = { editing = c }, trailing = { Text(f.money(c.amount, g.currency), style = MaterialTheme.typography.titleSmall) })
                    }
                }
            }
        }
    }
    if (changing) GroupForm(g, s, vm, { changing = false }, onDeleted = onBack) { changing = false }
    editing?.let { c -> if (c.settlement) SettlementSheet(c, g, vm) { editing = null } else CostForm(c, g, s, vm) { editing = null } }
}

@Composable
private fun SettlementSheet(c: SplitCost, g: SplitGroup, vm: WealthViewModel, onDismiss: () -> Unit) {
    FormSheet(t("%1 paid %2", g.members[c.paidBy], g.members[c.shares.indexOfFirst { it > 0 }.coerceAtLeast(0)]), onDismiss, onDelete = { vm.deleteCost(c); onDismiss() }) { BigMoney(c.amount, currency = g.currency); Hint(fmt.date(c.date)) }
}

@Composable
private fun GroupForm(old: SplitGroup?, s: FinanceState, vm: WealthViewModel, onDismiss: () -> Unit, onDeleted: () -> Unit = {}, onSaved: (Long) -> Unit) {
    val me = t("Me")
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(old?.currency ?: s.settings.baseCurrency) }
    var archived by rememberSaveable { mutableStateOf(old?.archived ?: false) }
    var person by rememberSaveable { mutableStateOf("") }
    val people = remember { mutableStateListOf<String>().apply { addAll(old?.members ?: listOf(me)) } }
    fun add() { val n = person.trim(); if (n.isNotEmpty() && people.none { it.equals(n, true) }) { people += n; person = "" } }
    val extra = person.isNotBlank()
    FormSheet(if (old == null) t("New group") else t("Edit group"), onDismiss, t("Save"), name.isNotBlank() && people.size + (if (extra) 1 else 0) > 1, { add(); vm.saveGroup(SplitGroup(old?.id ?: 0, name, currency, people.toList(), archived), onSaved) }, if (old == null) null else ({ vm.deleteGroup(old.id); onDismiss(); onDeleted() })) {
        TextBox(name, { name = it }, t("Name, such as Trip to Erbil"), Modifier.testTag("group_name"))
        if (old == null) CurrencyPicker(t("Currency"), Currencies.of(currency)) { currency = it.code }
        Text(t("Who takes part"), style = MaterialTheme.typography.titleSmall)
        people.forEachIndexed { i, p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextBox(p, { people[i] = it.take(40) }, if (i == 0) t("You") else t("Person %1", fmt.digits("${i + 1}")), Modifier.weight(1f))
                // Somebody with costs in the group cannot simply vanish.
                if (i > 0 && old == null) IconButton({ people.removeAt(i) }) { Icon(Icons.Rounded.Close, t("Remove")) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextBox(person, { person = it.take(40) }, t("Add a person"), Modifier.weight(1f).testTag("group_person"))
            OutlinedButton({ add() }, Modifier.testTag("group_add_person"), enabled = extra) { Text(t("Add")) }
        }
        if (old != null) SwitchRow(t("Archived"), archived, t("Finished groups move to the end of the list")) { archived = it }
    }
}

private enum class Way { EVEN, SHARES, AMOUNTS }

@Composable
private fun CostForm(c: SplitCost, g: SplitGroup, s: FinanceState, vm: WealthViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val n = g.members.size
    var title by rememberSaveable { mutableStateOf(c.title) }
    var amount by rememberSaveable { mutableStateOf(c.amount.takeIf { it > 0 }) }
    var payer by rememberSaveable { mutableStateOf(c.paidBy) }
    var way by rememberSaveable { mutableStateOf(if (c.exact) Way.AMOUNTS else if (c.shares.any { it > 1 }) Way.SHARES else Way.EVEN) }
    val shares = remember { mutableStateListOf<Long>().apply { addAll(c.shares) } }
    var day by remember { mutableStateOf(c.date) }
    var book by rememberSaveable { mutableStateOf(c.id == 0L || c.transactionId != null) }
    val wallets = s.activeAccounts.filter { it.currency == g.currency && it.type.liquid }
    var account by rememberSaveable { mutableStateOf<Long?>(c.transactionId?.let { id -> s.transactions.firstOrNull { it.id == id }?.accountId } ?: wallets.firstOrNull()?.id) }
    var category by rememberSaveable { mutableStateOf(c.transactionId?.let { id -> s.transactions.firstOrNull { it.id == id }?.categoryId }) }
    val cost = c.copy(title = title, amount = amount ?: 0, paidBy = payer, shares = when (way) { Way.EVEN -> shares.map { minOf(it, 1L) }; else -> shares.toList() }, exact = way == Way.AMOUNTS, date = day)
    val ok = SplitMath.valid(cost, n)
    val parts = if (ok) SplitMath.parts(cost) else null
    val left = (amount ?: 0) - shares.sum()
    FormSheet(if (c.id == 0L) t("Add a cost") else t("Edit"), onDismiss, t("Save"), title.isNotBlank() && ok, {
        vm.saveCost(cost, g, if (book && wallets.isNotEmpty()) account?.let { WealthViewModel.Mine(it, parts!![0], category) } else null, onDismiss)
    }, if (c.id == 0L) null else ({ vm.deleteCost(c); onDismiss() })) {
        TextBox(title, { title = it.take(60) }, t("What for"), Modifier.testTag("cost_title"))
        AmountBox(amount, { amount = it }, t("Amount"), g.currency, Modifier.testTag("cost_amount"))
        Text(t("Who paid"), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { g.members.forEachIndexed { i, p -> Chip(p, payer == i, modifier = Modifier.testTag("payer_$i")) { payer = i } } }
        Text(t("Who shares it"), style = MaterialTheme.typography.titleSmall)
        Segments(Way.entries.toList(), way, { f.t(when (it) { Way.EVEN -> "Evenly"; Way.SHARES -> "By shares"; Way.AMOUNTS -> "Amounts" }) }, { "way_" + it.name.lowercase() }) { w ->
            if (w == Way.AMOUNTS && way != w) { val even = parts ?: List(n) { 0L }; even.forEachIndexed { i, v -> shares[i] = v } } else if (way == Way.AMOUNTS && w != way) for (i in 0 until n) shares[i] = 1L
            way = w
        }
        when (way) {
            Way.EVEN -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { g.members.forEachIndexed { i, p -> Chip(p + (parts?.let { " · " + f.money(it[i], g.currency) } ?: ""), shares[i] > 0) { shares[i] = if (shares[i] > 0) 0L else 1L } } }
            Way.SHARES -> g.members.forEachIndexed { i, p -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                TextButton({ if (shares[i] > 0) shares[i]-- }) { Text("−") }
                Text(f.digits("${shares[i]}"), style = MaterialTheme.typography.titleMedium)
                TextButton({ if (shares[i] < 20) shares[i]++ }) { Text("+") }
                Hint(parts?.let { f.money(it[i], g.currency) } ?: "")
            } }
            Way.AMOUNTS -> {
                g.members.forEachIndexed { i, p -> AmountBox(shares[i], { shares[i] = it ?: 0 }, p, g.currency) }
                if (left != 0L) Text(if (left > 0) t("Still to divide: %1", f.money(left, g.currency)) else t("Too much by %1", f.money(-left, g.currency)), color = moneyColors.expense, style = MaterialTheme.typography.bodyMedium)
            }
        }
        DateBox(t("Date"), day) { day = it ?: s.today }
        if (wallets.isNotEmpty()) {
            SwitchRow(t("Count my part as my spending"), book, parts?.let { t("%1 is added to your entries. The rest is not your spending.", f.money(it[0], g.currency)) }) { book = it }
            if (book) {
                if (wallets.size > 1) Picker(t("Account"), wallets, s.account(account), { it.name }) { account = it?.id }
                Picker(t("Category"), s.activeCategories.filter { it.kind == CategoryKind.EXPENSE && it.parentId == null }, s.category(category), { f.t(it.name) }, none = t("Uncategorized")) { category = it?.id }
            }
        }
    }
}

private fun summary(g: SplitGroup, costs: List<SplitCost>, balances: List<Long>, plan: List<Settlement>, f: Formatter): String = buildString {
    appendLine(g.name)
    appendLine(f.t("Spent together") + ": " + f.money(SplitMath.spent(costs), g.currency, reveal = true))
    costs.filter { !it.settlement }.forEach { appendLine("• " + it.title + ": " + f.money(it.amount, g.currency, reveal = true) + " (" + g.members[it.paidBy] + ")") }
    appendLine()
    if (plan.isEmpty()) append(f.t("Everybody is even.")) else plan.forEach { appendLine(g.members[it.from] + " → " + g.members[it.to] + ": " + f.money(it.amount, g.currency, reveal = true)) }
}
