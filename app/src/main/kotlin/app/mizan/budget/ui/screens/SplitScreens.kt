package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import app.mizan.core.domain.SharedGroup
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PersonAdd
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventRepeat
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.CurrencyPicker
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.RankedBar
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.Settlement
import app.mizan.core.domain.SplitCost
import app.mizan.core.domain.SplitGroup
import app.mizan.core.domain.SplitMath
import app.mizan.core.domain.TxType
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyMath
import app.mizan.core.parsing.Numerals

/** Trips, flats and dinners that several people pay for. */
@Composable
fun SplitGroupsScreen(s: FinanceState, vm: WealthViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val groups by vm.groups.collectAsStateWithLifecycle()
    val costs by vm.costs.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    Screen(t("Group costs"), onBack, help = HelpPage.GROUPS, add = AddAction("New group", "add_group") { adding = true }) { inner ->
        ScreenList(inner) {
            val l = groups ?: return@ScreenList
            if (l.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Group, t("No groups yet"), t("For a trip, a shared flat or a dinner. Everybody's costs go in, and Mizan says who pays whom.")) }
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
fun SplitGroupScreen(id: Long, s: FinanceState, vm: WealthViewModel, share: ShareViewModel, onBack: () -> Unit, go: (String) -> Unit) {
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
    var part by remember { mutableStateOf<Settlement?>(null) }
    var proof by rememberSaveable { mutableStateOf<Int?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    val spaces by share.spaces.collectAsStateWithLifecycle()
    val inviting by share.inviting.collectAsStateWithLifecycle()
    val space = spaces.firstOrNull { it.id == g.spaceId }
    var moving by remember { mutableStateOf<Pair<Settlement, Long>?>(null) }
    fun note(x: Settlement, amount: Long, account: Long?) = vm.settle(SplitCost(groupId = id, title = "", amount = amount, paidBy = x.from, shares = List(g.members.size) { if (it == x.to) 1L else 0L }, date = s.today, settlement = true), g, account)
    // Only money that comes to or from the owner of this phone can move in an account here.
    fun settle(x: Settlement, amount: Long) { if (x.from == 0 || x.to == 0) moving = x to amount else note(x, amount, null) }
    val fresh = SplitCost(groupId = id, title = "", amount = 0, paidBy = 0, shares = g.usual, date = s.today)
    Screen(g.name, onBack, help = HelpPage.GROUPS, add = AddAction("Add a cost", "add_cost") { editing = fresh }, actions = {
        IconButton({ share.invite(SharedGroup.KIND, id) }, Modifier.testTag("invite_group")) { Icon(Icons.Rounded.PersonAdd, t("Share live")) }
        if (costs.isNotEmpty()) IconButton({ sendPicture(context, g.name, summary(g, costs, balances, plan, f), f.strings.rtl) }) { Icon(Icons.Rounded.Image, t("As a picture")) }
        if (costs.isNotEmpty()) IconButton({ send(context, g.name, summary(g, costs, balances, plan, f)) }) { Icon(Icons.Rounded.Share, t("Share the summary")) }
        IconButton({ changing = true }) { Icon(Icons.Rounded.Edit, t("Edit")) }
    }) { inner ->
        ScreenList(inner) {
            item(key = "sum") {
                val own = app.mizan.budget.ui.itemStyle(app.mizan.budget.data.Styled.GROUP, id)
                HeroCard(tint = own?.color?.takeIf { it != 0 }?.let { androidx.compose.ui.graphics.Color(it) }, own = own) {
                    HeroText(t("Spent together"), style = MaterialTheme.typography.titleMedium)
                    BigMoney(SplitMath.spent(costs), currency = g.currency, color = LocalContentColor.current)
                    HeroText(when { balances[0] > 0 -> t("You get back %1.", f.money(balances[0], g.currency)); balances[0] < 0 -> t("You owe %1.", f.money(-balances[0], g.currency)); else -> t("You are even.") })
                    if (g.cap > 0) SplitMath.spent(costs).let { spent -> HeroText(if (spent > g.cap) t("Over the limit of %1", f.money(g.cap, g.currency)) else t("%1 of the limit of %2", f.percent(MoneyMath.ratioBps(spent, g.cap) ?: 0), f.money(g.cap, g.currency)), Modifier.testTag("group_cap")) }
                }
            }
            if (space != null) item(key = "live") { ShareLine(space, share) }
            if (costs.isEmpty()) { item(key = "none") { EmptyState(Icons.Rounded.Group, t("No costs yet"), t("Add what somebody paid for the group.")) }; return@ScreenList }
            if (plan.isNotEmpty()) item(key = "settle") {
                SectionCard {
                    CardTitle(t("Who pays whom"))
                    Hint(t("As few payments as possible"))
                    plan.forEach { x ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(g.members[x.from], Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(g.members[x.to], Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                            Text(f.money(x.amount, g.currency), style = MaterialTheme.typography.titleSmall)
                            LinkButton({ part = x }) { Text(t("Part")) }
                            LinkButton({ settle(x, x.amount) }, Modifier.testTag("settle_${x.from}")) { Text(t("Paid")) }
                        }
                    }
                }
            }
            if (plan.any { it.to == 0 }) item(key = "remind") {
                SectionCard {
                    CardTitle(t("Ask for your money"))
                    Hint(t("Opens your messages with a friendly text. You choose who gets it."))
                    Row(Modifier.fillMaxWidth().sideScroll().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        plan.filter { it.to == 0 }.forEach { x ->
                            Chip(g.members[x.from] + " · " + f.money(x.amount, g.currency), icon = Icons.AutoMirrored.Rounded.Send, modifier = Modifier.testTag("remind_${x.from}")) {
                                val text = f.t("Hi %1! For %2 there is still %3 open between us. Whenever it suits you.", g.members[x.from], g.name, f.money(x.amount, g.currency, reveal = true))
                                runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), g.name)) }.onFailure { Messages.show("No app was found that can take this file.") }
                            }
                        }
                    }
                }
            }
            item(key = "shares") {
                SectionCard {
                    CardTitle(t("Who paid and who used"))
                    val part = remember(costs, g) { SplitMath.shares(g.members.size, costs) }
                    val max = part.maxOf { maxOf(it.paid, it.used) }
                    part.withIndex().sortedByDescending { it.value.paid }.forEach { (i, x) -> RankedBar(g.members[i], f.money(x.paid, g.currency), t("used %1 · paid %2×", f.money(x.used, g.currency), f.digits("${x.times}")), x.paid, max, chartColor(0, i)) }
                }
            }
            item(key = "people") {
                SectionCard {
                    CardTitle(t("Balances"))
                    g.members.forEachIndexed { i, name -> ListRow(name, Modifier.testTag("member_$i"), onClick = { proof = i }, trailing = { Text(f.money(balances[i], g.currency, signed = true), style = MaterialTheme.typography.titleSmall, color = if (balances[i] > 0) moneyColors.income else if (balances[i] < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface) }) }
                    LinkButton({ naming = true }, Modifier.testTag("add_member")) { Text(t("Add a person")) }
                }
            }
            item(key = "costs") {
                SectionCard {
                    CardTitle(t("Costs"), action = t("Add"), onAction = { editing = fresh })
                    costs.forEach { c ->
                        ListRow(if (c.settlement) t("%1 paid %2", g.members[c.paidBy], g.members[c.shares.indexOfFirst { it > 0 }.coerceAtLeast(0)]) else c.title, subtitle = f.date(c.date) + if (c.settlement) "" else " · " + t("paid by %1", g.members[c.paidBy]) + (c.foreign?.let { " · " + f.money(it, c.foreignCurrency) } ?: ""), onClick = { editing = c }, trailing = { Text(f.money(c.amount, g.currency), style = MaterialTheme.typography.titleSmall) })
                    }
                }
            }
        }
    }
    moving?.let { (x, amount) -> MoneyMoveSheet(s, t("%1 pays %2", g.members[x.from], g.members[x.to]), amount, g.currency, into = x.to == 0, fixed = true, onDismiss = { moving = null }) { v, account -> note(x, v, account); moving = null } }
    part?.let { x ->
        var amount by rememberSaveable { mutableStateOf<Long?>(null) }
        FormSheet(t("%1 pays %2", g.members[x.from], g.members[x.to]), { part = null }, t("Save"), (amount ?: 0) in 1..x.amount, { settle(x, amount!!); part = null }) { AmountBox(amount, { amount = it }, t("How much was paid now"), g.currency, Modifier.testTag("part_amount")); Hint(t("Of %1", f.money(x.amount, g.currency))) }
    }
    if (naming) {
        var name by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Add a person"), { naming = false }, t("Save"), name.isNotBlank() && g.members.none { it.equals(name.trim(), true) }, { vm.saveGroup(g.copy(members = g.members + name.trim(), ratios = if (g.ratios.isEmpty()) g.ratios else g.ratios + 1L)) {}; naming = false }) { TextBox(name, { name = it.take(40) }, t("Name"), Modifier.testTag("new_member")); Hint(t("Takes part in new costs. Older ones stay as they were divided.")) }
    }
    proof?.takeIf { it in g.members.indices }?.let { i ->
        FormSheet(g.members[i], { proof = null }, onDelete = if (i == 0 || g.members.size < 3) null else ({ vm.leave(g, i); proof = null })) {
            costs.forEach { c ->
                val used = if (c.settlement) 0L else SplitMath.parts(c).getOrElse(i) { 0L }
                val gave = if (c.paidBy == i) c.amount else 0L
                val got = if (c.settlement && c.shares.getOrElse(i) { 0L } > 0) c.amount else 0L
                if (used + gave + got > 0) ListRow(if (c.settlement) t("%1 paid %2", g.members[c.paidBy], g.members[c.shares.indexOfFirst { it > 0 }.coerceAtLeast(0)]) else c.title, subtitle = listOfNotNull(if (gave > 0) t("paid %1", f.money(gave, g.currency)) else null, if (used > 0) t("part of %1: %2", f.money(c.amount, g.currency), f.money(used, g.currency)) else null).joinToString(" · ").ifEmpty { null }, trailing = { Text(f.money(gave - used - got, g.currency, signed = true), style = MaterialTheme.typography.titleSmall) })
            }
            ListRow(t("Balance"), trailing = { Text(f.money(balances[i], g.currency, signed = true), Modifier.testTag("proof_total"), style = MaterialTheme.typography.titleMedium) })
        }
    }
    inviting?.takeIf { it.kind == SharedGroup.KIND && it.localId == id }?.let { InviteToShare(it, g.name, g.members[0], space, share) { n -> vm.saveGroup(g.copy(members = listOf(n) + g.members.drop(1))) { } } }
    if (changing) GroupForm(g, s, vm, { changing = false }, onDeleted = onBack) { changing = false }
    editing?.let { c -> if (c.settlement) SettlementSheet(c, g, vm) { editing = null } else androidx.compose.runtime.key(c.id, c.title) { CostForm(c, g, s, vm, { editing = it }) { editing = null } } }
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
    var cap by rememberSaveable { mutableStateOf(old?.cap?.takeIf { it > 0 }) }
    var uneven by rememberSaveable { mutableStateOf(!old?.ratios.isNullOrEmpty()) }
    val people = remember { mutableStateListOf<String>().apply { addAll(old?.members ?: listOf(me)) } }
    val ratios = remember { mutableStateListOf<Long>().apply { addAll(old?.usual ?: listOf(1L)) } }
    fun add() { val n = person.trim(); if (n.isNotEmpty() && people.none { it.equals(n, true) }) { people += n; ratios += 1L; person = "" } }
    val extra = person.isNotBlank()
    FormSheet(if (old == null) t("New group") else t("Edit group"), onDismiss, t("Save"), name.isNotBlank() && people.size + (if (extra) 1 else 0) > 1, { add(); vm.saveGroup((old ?: SplitGroup(name = "", currency = currency, members = emptyList())).copy(name = name, currency = currency, members = people.toList(), archived = archived, cap = cap ?: 0, ratios = if (uneven) ratios.toList() else emptyList()), onSaved) }, if (old == null) null else ({ vm.deleteGroup(old); onDismiss(); onDeleted() })) {
        TextBox(name, { name = it }, t("Name, such as Trip to Erbil"), Modifier.testTag("group_name"))
        app.mizan.budget.ui.look.StyleSection(app.mizan.budget.data.Styled.GROUP, old?.id ?: 0, 0, name, ownColor = true)
        if (old == null) CurrencyPicker(t("Currency"), Currencies.of(currency)) { currency = it.code }
        Text(t("Who takes part"), style = MaterialTheme.typography.titleSmall)
        people.forEachIndexed { i, p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextBox(p, { people[i] = it.take(40) }, if (i == 0) t("You") else t("Person %1", fmt.digits("${i + 1}")), Modifier.weight(1f))
                // Somebody with costs in the group cannot simply vanish.
                if (i > 0 && old == null) IconButton({ people.removeAt(i); ratios.removeAt(i) }) { Icon(Icons.Rounded.Close, t("Remove")) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextBox(person, { person = it.take(40) }, t("Add a person"), Modifier.weight(1f).testTag("group_person"))
            OutlinedButton({ add() }, Modifier.testTag("group_add_person"), enabled = extra) { Text(t("Add")) }
        }
        SwitchRow(t("Usual shares"), uneven, t("For a flat or a crew: new costs start with these shares instead of evenly.")) { uneven = it }
        if (uneven) people.forEachIndexed { i, p -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            TextButton({ if (ratios[i] > 0) ratios[i]-- }) { Text("−") }
            Text(fmt.digits("${ratios[i]}"), Modifier.testTag("ratio_$i"), style = MaterialTheme.typography.titleMedium)
            TextButton({ if (ratios[i] < 100) ratios[i]++ }, Modifier.testTag("ratio_more_$i")) { Text("+") }
        } }
        AmountBox(cap, { cap = it }, t("Budget for the whole group (optional)"), currency, Modifier.testTag("group_limit"))
        if (cap != null) Hint(t("You are told when 80% of it is used."))
        if (old != null) SwitchRow(t("Archived"), archived, t("Finished groups move to the end of the list")) { archived = it }
    }
}

private enum class Way { EVEN, SHARES, PERCENT, AMOUNTS }

@Composable
private fun CostForm(c: SplitCost, g: SplitGroup, s: FinanceState, vm: WealthViewModel, onAgain: (SplitCost) -> Unit, onDismiss: () -> Unit) {
    val f = fmt
    val n = g.members.size
    var title by rememberSaveable { mutableStateOf(c.title) }
    var amount by rememberSaveable { mutableStateOf(c.amount.takeIf { it > 0 }) }
    var payer by rememberSaveable { mutableStateOf(c.paidBy) }
    var way by rememberSaveable { mutableStateOf(if (c.exact) Way.AMOUNTS else if (c.shares.sum() == SplitMath.WHOLE) Way.PERCENT else if (c.shares.any { it > 1 }) Way.SHARES else Way.EVEN) }
    val shares = remember { mutableStateListOf<Long>().apply { addAll(c.shares) } }
    var foreign by rememberSaveable { mutableStateOf(c.foreign != null) }
    var other by rememberSaveable { mutableStateOf(c.foreignCurrency.ifEmpty { null }) }
    var paidThere by rememberSaveable { mutableStateOf(c.foreign) }
    var converted by rememberSaveable { mutableStateOf(0L) }
    var day by remember { mutableStateOf(c.date) }
    var book by rememberSaveable { mutableStateOf(c.id == 0L || c.transactionId != null) }
    val wallets = s.activeAccounts.filter { it.currency == g.currency && it.type.liquid }
    var account by rememberSaveable { mutableStateOf<Long?>(c.transactionId?.let { id -> s.transactions.firstOrNull { it.id == id }?.accountId } ?: wallets.firstOrNull()?.id) }
    var category by rememberSaveable { mutableStateOf(c.transactionId?.let { id -> s.transactions.firstOrNull { it.id == id }?.categoryId }) }
    val cost = c.copy(title = title, amount = amount ?: 0, paidBy = payer, shares = when (way) { Way.EVEN -> shares.map { minOf(it, 1L) }; else -> shares.toList() }, exact = way == Way.AMOUNTS, date = day, foreign = paidThere?.takeIf { foreign && other != null }, foreignCurrency = other?.takeIf { foreign && paidThere != null }.orEmpty())
    val ok = SplitMath.valid(cost, n) && (way != Way.PERCENT || shares.sum() == SplitMath.WHOLE)
    val parts = if (ok) SplitMath.parts(cost) else null
    val left = (amount ?: 0) - shares.sum()
    FormSheet(if (c.id == 0L) t("Add a cost") else t("Edit"), onDismiss, t("Save"), title.isNotBlank() && ok, {
        vm.saveCost(cost, g, if (book && wallets.isNotEmpty()) account?.let { WealthViewModel.Mine(it, parts!![0], category) } else null, onDismiss)
    }, if (c.id == 0L) null else ({ vm.deleteCost(c); onDismiss() })) {
        if (c.id != 0L) OutlinedButton({ onAgain(c.copy(id = 0, date = s.today, transactionId = null)) }, Modifier.testTag("cost_again")) { Icon(Icons.Rounded.EventRepeat, null, Modifier.padding(end = 8.dp)); Text(t("Add it again today")) }
        TextBox(title, { title = it.take(60) }, t("What for"), Modifier.testTag("cost_title"))
        // A converted amount has to appear in the box, which otherwise keeps what was typed.
        androidx.compose.runtime.key(converted) { AmountBox(amount, { amount = it }, t("Amount"), g.currency, Modifier.testTag("cost_amount")) }
        // Paid in another currency: the group keeps its own, so the amount is converted once, at today's rate.
        if (!foreign) LinkButton({ foreign = true }, Modifier.testTag("cost_foreign")) { Text(t("Paid in another currency")) }
        else {
            CurrencyPicker(t("Currency"), other?.let(Currencies::of), without = g.currency) { other = it.code }
            other?.let { o -> androidx.compose.runtime.key(o) {
                AmountBox(paidThere, { v -> paidThere = v; if (v != null) vm.convert(v, o, g.currency) { amount = it; converted = it } }, t("Amount in %1", o), o, Modifier.testTag("cost_paid"))
                Hint(t("The rate of today is kept for this cost. It does not change later."))
            } }
        }
        Text(t("Who paid"), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { g.members.forEachIndexed { i, p -> Chip(p, payer == i, modifier = Modifier.testTag("payer_$i")) { payer = i } } }
        Text(t("Who shares it"), style = MaterialTheme.typography.titleSmall)
        Segments(Way.entries.toList(), way, { f.t(when (it) { Way.EVEN -> "Evenly"; Way.SHARES -> "By shares"; Way.PERCENT -> "Percent"; Way.AMOUNTS -> "Amounts" }) }, { "way_" + it.name.lowercase() }) { w ->
            if (w == Way.AMOUNTS && way != w) { val even = parts ?: List(n) { 0L }; even.forEachIndexed { i, v -> shares[i] = v } } else if (w == Way.PERCENT && way != w) { MoneyMath.splitEvenly(SplitMath.WHOLE / 100, n).forEachIndexed { i, v -> shares[i] = v * 100 } } else if ((way == Way.AMOUNTS || way == Way.PERCENT) && w != way) for (i in 0 until n) shares[i] = 1L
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
            Way.PERCENT -> {
                g.members.forEachIndexed { i, p -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextBox((shares[i] / 100).takeIf { it > 0 }?.toString().orEmpty(), { shares[i] = (Numerals.normalize(it).filter(Char::isDigit).take(3).toLongOrNull() ?: 0L).coerceAtMost(100L) * 100 }, "$p, %", Modifier.weight(1f).testTag("percent_$i"), keyboard = KeyboardType.Number)
                    Hint(parts?.let { f.money(it[i], g.currency) } ?: "")
                } }
                val rest = (SplitMath.WHOLE - shares.sum()) / 100
                if (rest != 0L) Text(if (rest > 0) t("Left to divide: %1", f.digits("$rest%")) else t("Too much by %1", f.digits("${-rest}%")), color = moneyColors.expense, style = MaterialTheme.typography.bodyMedium)
            }
            Way.AMOUNTS -> {
                g.members.forEachIndexed { i, p -> AmountBox(shares[i], { shares[i] = it ?: 0 }, p, g.currency) }
                if (left != 0L) Text(if (left > 0) t("Left to divide: %1", f.money(left, g.currency)) else t("Too much by %1", f.money(-left, g.currency)), color = moneyColors.expense, style = MaterialTheme.typography.bodyMedium)
            }
        }
        DateBox(t("Date"), day) { day = it ?: s.today }
        if (wallets.isNotEmpty()) {
            SwitchRow(t("Count my part as my spending"), book, parts?.let { t("%1 is added to your entries. The rest is not your spending.", f.money(it[0], g.currency)) }) { book = it }
            if (book) {
                if (wallets.size > 1) Picker(t("Account"), wallets, s.account(account), { it.name }) { account = it?.id }
                CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(category), none = t("Uncategorized")) { category = it?.id }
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
