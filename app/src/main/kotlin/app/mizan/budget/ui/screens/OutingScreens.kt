package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Warning
import app.mizan.budget.ui.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.Uid
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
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
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.Outing
import app.mizan.core.domain.OutingPayment
import app.mizan.core.domain.OutingPerson
import app.mizan.core.domain.PersonTag
import app.mizan.core.domain.Settlement
import app.mizan.core.domain.SharedOuting
import app.mizan.core.domain.TableGroup
import app.mizan.core.domain.TxType
import app.mizan.core.math.BillItem
import app.mizan.core.math.BillMath
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.SplitMode
import app.mizan.core.parsing.Numerals
import app.mizan.core.parsing.ParsedReceipt
import java.io.File

internal fun tagName(t: PersonTag) = when (t) { PersonTag.NO_ALCOHOL -> "No alcohol"; PersonTag.VEGETARIAN -> "Vegetarian"; PersonTag.DRIVER -> "Driver"; PersonTag.LATE -> "Came late"; PersonTag.EXEMPT -> "Guest, pays nothing shared" }
private fun groupName(g: TableGroup) = when (g) { TableGroup.ALL -> "All"; TableGroup.DRINKS -> "All who drink"; TableGroup.MEAT -> "All who eat meat"; TableGroup.EARLY -> "All from the start" }
private fun modeName(m: SplitMode) = when (m) { SplitMode.EQUAL -> "Evenly"; SplitMode.PIECES -> "Pieces"; SplitMode.WEIGHTS -> "Shares"; SplitMode.PERCENT -> "Percent"; SplitMode.AMOUNTS -> "Amounts" }

/** The steps a cash currency is rounded to. */
internal fun roundSteps(currency: String): List<Long> = when (currency) { "IQD" -> listOf(0, 250, 500, 1_000); "USD", "EUR", "GBP" -> listOf(0, 50, 100, 500); "TRY" -> listOf(0, 100, 500, 1_000); "IRR", "LBP", "SYP" -> listOf(0, 1_000, 5_000, 10_000); else -> listOf(0) }

@Composable
fun OutingsScreen(s: FinanceState, vm: TogetherViewModel, share: ShareViewModel, onBack: () -> Unit, go: (String) -> Unit, people: Int? = null, fromReceipt: Boolean = false) {
    val f = fmt
    // Asked for in a sentence: "a 12-person outing from my last receipt".
    var made by rememberSaveable { mutableStateOf(people == null) }
    androidx.compose.runtime.LaunchedEffect(made) { if (!made) { made = true; vm.start(people!!, fromReceipt, f) { go("outing/$it") } } }
    var adding by rememberSaveable { mutableStateOf(false) }
    val mine = s.outings.groupBy { it.currency }.mapValues { (_, l) -> l.sumOf { it.toMe } }.filterValues { it > 0 }
    val theirs = s.outings.groupBy { it.currency }.mapValues { (_, l) -> l.sumOf { it.owed[0] } }.filterValues { it > 0 }
    Screen(t("My outings"), onBack, help = HelpPage.OUTINGS, add = AddAction("Split a bill", "add_outing") { adding = true }) { inner ->
        ScreenList(inner) {
            item(key = "join") { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { JoinShared(share, go) } }
            if (s.outings.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Restaurant, t("No shared bills yet"), t("After a meal with friends: photograph the bill, say who had what, and send everyone their part. Tax and service are divided fairly.")) }
            if (mine.isNotEmpty() || theirs.isNotEmpty()) item(key = "sum") {
                HeroCard {
                    if (mine.isNotEmpty()) { HeroText(t("Friends still owe you")); mine.forEach { (c, v) -> BigMoney(v, currency = c, color = LocalContentColor.current) } }
                    theirs.forEach { (c, v) -> HeroText(t("You still owe %1", f.money(v, c))) }
                }
            }
            s.outings.forEach { x ->
                item(key = x.id) {
                    SectionCard(onClick = { go("outing/${x.id}") }) {
                        ListRow(x.name, Modifier.testTag("outing_${x.name}"), subtitle = f.date(x.date) + " · " + x.people.drop(1).joinToString { it.name }, leading = { IconTile(if (x.spaceId != null) Icons.Rounded.Groups else Icons.Rounded.Restaurant, 0xFFC4683C) }, trailing = {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(f.money(x.bill.total, x.currency), style = MaterialTheme.typography.titleSmall)
                                Hint(if (x.settled) f.t("settled") else f.t("%1 open", f.money(x.open + x.bill.open, x.currency)))
                            }
                        })
                    }
                }
            }
        }
    }
    if (adding) OutingForm(null, s, vm, { adding = false }) { adding = false; go("outing/$it") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OutingScreen(id: Long, s: FinanceState, vm: TogetherViewModel, share: ShareViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val x = s.outings.firstOrNull { it.id == id } ?: return
    val bill = x.bill
    val check = remember(x) { x.check() }
    var editing by rememberSaveable { mutableStateOf(false) }
    var extras by rememberSaveable { mutableStateOf(false) }
    var line by rememberSaveable { mutableStateOf<Int?>(null) }
    var person by rememberSaveable { mutableStateOf<Int?>(null) }
    var paying by remember { mutableStateOf<Settlement?>(null) }
    var booking by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var sending by rememberSaveable { mutableStateOf(false) }
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val spaces by share.spaces.collectAsStateWithLifecycle()
    val inviting by share.inviting.collectAsStateWithLifecycle()
    val space = spaces.firstOrNull { it.id == x.spaceId }
    val entry = s.transactions.firstOrNull { it.id == x.transactionId }
    val latest by rememberUpdatedState(x)
    fun change(y: Outing) = vm.save(y, latest)
    fun remove(i: Int) { val b = latest; vm.save(b.copy(items = b.items.filterIndexed { k, _ -> k != i }), b); line = null; Messages.show("Deleted", undo = null) }
    val scanner = rememberScanner { pages -> vm.scan(pages, id, x.currency) { r -> change(latest.with(r)) } }
    val photos by remember(id) { vm.photos(id) }.collectAsStateWithLifecycle(emptyList())
    Screen(x.name, onBack, help = HelpPage.OUTINGS, add = AddAction("Add an item", "add_item") { line = -1 }, actions = {
        IconButton({ share.invite(SharedOuting.KIND, id) }, Modifier.testTag("invite_outing")) { Icon(Icons.Rounded.PersonAdd, t("Share live")) }
        if (x.items.isNotEmpty()) IconButton({ sending = true }, Modifier.testTag("share_outing")) { Icon(Icons.Rounded.Share, t("Send everyone their part")) }
        IconButton({ editing = true }, Modifier.testTag("edit_outing")) { Icon(Icons.Rounded.Edit, t("Edit")) }
    }) { inner ->
        ScreenList(inner) {
            item(key = "sum") {
                val own = app.mizan.budget.ui.itemStyle(app.mizan.budget.data.Styled.OUTING, id)
                HeroCard(tint = own?.color?.takeIf { it != 0 }?.let { androidx.compose.ui.graphics.Color(it) }, own = own) {
                    HeroText(t("The whole bill"))
                    BigMoney(bill.total, Modifier.testTag("outing_total"), currency = x.currency, color = LocalContentColor.current)
                    HeroText(t("Your share: %1", f.money(x.mine, x.currency)))
                    HeroText(if (x.puts.count { it > 0 } > 1) t("Paid at the till by %1", x.people.indices.filter { x.puts[it] > 0 }.joinToString { x.people[it].name + " " + f.money(x.puts[it], x.currency) }) else if (x.payer == 0) t("You paid at the till") else t("Paid at the till by %1", x.people[x.payer].name))
                    x.capUsed?.let { HeroText(if (it >= 10_000) t("Over the limit of %1", f.money(x.cap, x.currency)) else t("%1 of the limit of %2", f.percent(it), f.money(x.cap, x.currency))) }
                }
            }
            if (space != null) item(key = "live") { ShareLine(space, share) }
            item(key = "scan") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ScanButtons(scanner, t("Photograph the bill"), scanning)
                    if (photos.isNotEmpty()) ReceiptPages(photos, vm::deletePhoto)
                }
            }
            if (x.items.isNotEmpty() && (!check.fine || check.doubles.isNotEmpty())) item(key = "check") {
                SectionCard(modifier = Modifier.testTag("bill_check"), color = moneyColors.warning.copy(alpha = 0.14f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(Icons.Rounded.Warning, null, tint = moneyColors.warning); Text(t("Check before anybody pays"), style = MaterialTheme.typography.titleSmall) }
                    if (check.untaken.isNotEmpty()) Text(t("Nobody has these yet: %1", check.untaken.joinToString { x.items[it].name }), style = MaterialTheme.typography.bodyMedium)
                    if (check.overdrawn.isNotEmpty()) Text(t("More was taken than there is: %1", check.overdrawn.joinToString { x.items[it].name }), style = MaterialTheme.typography.bodyMedium)
                    if (check.doubles.isNotEmpty()) Text(t("On the bill twice: %1", check.doubles.joinToString { x.items[it].name }), style = MaterialTheme.typography.bodyMedium)
                    if (check.missing != 0L) {
                        Text(if (check.missing > 0) t("The paper says %1. %2 is missing here.", f.money(x.printed!!, x.currency), f.money(check.missing, x.currency)) else t("The paper says %1. Here it is %2 more.", f.money(x.printed!!, x.currency), f.money(-check.missing, x.currency)), Modifier.testTag("bill_missing"), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            if (check.missing > 0) LinkButton({ change(x.copy(items = x.items + BillItem(f.t("Not readable"), 1, check.missing, emptySet()))) }) { Text(t("Add as an item")) }
                            LinkButton({ change(x.copy(printed = null)) }) { Text(t("It is right as it is")) }
                        }
                    }
                }
            }
            item(key = "head") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CardTitle(t("Who had what"))
                    if (x.items.isEmpty()) Hint(t("Add what is on the bill, then tap the names of those who had it."))
                    else if (check.untaken.isNotEmpty()) Chip(t("Divide all that is left evenly"), modifier = Modifier.testTag("rest_even")) { var y = x; check.untaken.filter { x.items[it].who.isEmpty() }.forEach { i -> y = y.give(i, TableGroup.ALL) }; change(y) }
                }
            }
            x.items.forEachIndexed { i, b -> item(key = "i" + b.uid.ifEmpty { "$i" }, contentType = "item") { ItemCard(x, i, b, i in check.untaken || i in check.overdrawn, { change(it) }) { line = i } } }
            item(key = "extras") {
                SectionCard(onClick = { extras = true }, modifier = Modifier.testTag("extras")) {
                    CardTitle(t("Tax, service, tip and discount"))
                    Hint(t("Divided in proportion to what each one had"))
                    listOf("Tax" to x.tax, "Service" to x.service, "Tip" to x.tip, "Delivery and fees" to x.fees, "Discount" to -x.discount).filter { it.second != 0L }.forEach { (n, v) -> Row { Text(t(n), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(f.money(v, x.currency), style = MaterialTheme.typography.bodyMedium) } }
                }
            }
            item(key = "people") {
                SectionCard {
                    CardTitle(t("Who pays what"))
                    x.people.forEachIndexed { i, p ->
                        val left = x.balances[i]
                        val tags = p.tags.sorted().joinToString("") { " · " + f.t(tagName(it)) } + if (p.fixed != null) " · " + f.t("set by hand") else ""
                        ListRow(p.name, Modifier.testTag("person_$i"), subtitle = (if (left < 0) t("still owes %1", f.money(-left, x.currency)) else if (left > 0) t("gets back %1", f.money(left, x.currency)) else if (bill.shares[i].total == 0L) t("nothing yet") else t("settled")) + tags, onClick = { person = i }, trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(f.money(bill.shares[i].total, x.currency), Modifier.testTag("share_$i"), style = MaterialTheme.typography.titleSmall)
                                if (left >= 0 && i != x.payer && bill.shares[i].total > 0) Icon(Icons.Rounded.CheckCircle, t("has paid"), Modifier.padding(start = 6.dp), tint = moneyColors.income)
                            }
                        })
                    }
                    LinkButton({ naming = true }, Modifier.testTag("add_person")) { Icon(Icons.Rounded.PersonAdd, null, Modifier.padding(end = 8.dp)); Text(t("Add a person")) }
                }
            }
            if (x.items.isNotEmpty()) item(key = "pay") {
                SectionCard {
                    CardTitle(t("Who pays whom"))
                    if (x.plan.isEmpty()) Hint(if (bill.open > 0) t("Nobody has taken %1 yet.", f.money(bill.open, x.currency)) else t("Everything is settled."))
                    else Hint(t("As few payments as possible"))
                    x.plan.forEach { p ->
                        ListRow(t("%1 pays %2", x.people[p.from].name, x.people[p.to].name), subtitle = f.money(p.amount, x.currency), trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { LinkButton({ paying = p }, Modifier.testTag("part_${p.from}")) { Text(t("Part")) }; LinkButton({ vm.pay(x, OutingPayment(p.from, p.to, p.amount, s.today)) }, Modifier.testTag("paid_${p.from}")) { Text(t("Mark paid")) } }
                        })
                    }
                    x.payments.forEach { p ->
                        ListRow(t("%1 paid %2", x.people[p.from].name, x.people[p.to].name), subtitle = f.date(p.date), leading = { Icon(Icons.Rounded.CheckCircle, null, tint = moneyColors.income) }, trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) { Text(f.money(p.amount, x.currency), style = MaterialTheme.typography.titleSmall); IconButton({ vm.unpay(x, p) }) { Icon(Icons.Rounded.Close, t("Undo")) } }
                        })
                    }
                    x.people.forEachIndexed { i, p -> if (p.paid && i != x.payer) ListRow(t("%1 has paid everything", p.name), leading = { Icon(Icons.Rounded.CheckCircle, null, tint = moneyColors.income) }, trailing = { IconButton({ vm.unpaid(x, i) }) { Icon(Icons.Rounded.Close, t("Undo")) } }) }
                }
            }
            item(key = "book") {
                if (entry != null) SectionCard {
                    ListRow(t("In your entries"), subtitle = t("Only your share counts as spending."), leading = { Icon(Icons.Rounded.CheckCircle, null, tint = moneyColors.income) }, onClick = { go("tx/${entry.id}") })
                    val spent = if (entry.splits.isEmpty()) entry.amount else entry.splits.filter { !it.excluded }.sumOf { it.amount }
                    if (spent != x.mine) { Text(t("The bill has changed. Your entry still says %1.", f.money(spent, x.currency)), color = moneyColors.warning, style = MaterialTheme.typography.bodyMedium); LinkButton({ vm.rebook(x, entry) }, Modifier.testTag("rebook")) { Text(t("Update my entry")) } }
                }
                else if (x.items.isNotEmpty()) Button({ booking = true }, Modifier.fillMaxWidth().testTag("book_outing"), enabled = bill.open == 0L && (x.puts[0] > 0 || x.mine > 0)) { Text(t("Add my share to my entries")) }
            }
        }
    }
    if (editing) OutingForm(x, s, vm, { editing = false }, onBack) { editing = false }
    if (extras) ExtrasForm(x, { extras = false }) { change(it); extras = false }
    line?.let { i -> if (i < 0 || i in x.items.indices) key(i) { ItemForm(x, i, { line = null }, { remove(i) }) { y -> change(y); line = null } } }
    person?.let { i -> if (i in x.people.indices) PersonSheet(x, i, { person = null }, { vm.remove(x, i); person = null }) { change(it); person = null } }
    paying?.let { p -> PartSheet(x, p, { paying = null }) { vm.pay(x, OutingPayment(p.from, p.to, it, s.today)); paying = null } }
    if (naming) NameSheet(x, s, { naming = false }) { change(x.copy(people = x.people + it)); naming = false }
    if (booking) BookForm(x, s, vm) { booking = false }
    inviting?.takeIf { it.kind == SharedOuting.KIND && it.localId == id }?.let { InviteToShare(it, x.name, x.people[0].name, space, share, s.outings.map { o -> o.people[0].name }.firstOrNull { n -> n != t("Me") }) { n -> change(x.copy(people = listOf(x.people[0].copy(name = n)) + x.people.drop(1))) } }
    if (sending) FormSheet(t("Send everyone their part"), { sending = false }) {
        app.mizan.budget.ui.NavRow(t("As text"), Icons.Rounded.Share, t("For a group chat, with every dish")) { sending = false; send(context, x.name, outingText(x, f)) }
        app.mizan.budget.ui.NavRow(t("As a picture"), Icons.Rounded.Image, t("One page with all names and figures")) { sending = false; sendPicture(context, x.name, outingText(x, f), f.strings.rtl) }
    }
}

/** What the paper says, put into the bill. Lines that were read before stay as they are. */
internal fun Outing.with(r: ParsedReceipt): Outing {
    val old = items.map { Triple(it.name, it.quantity, it.total) }.toMutableList()
    val new = r.lines.filter { !old.remove(Triple(it.name.take(60), it.quantity, it.amount)) }.map { l -> val even = l.amount % l.quantity == 0L; BillItem(l.name.take(60), if (even) l.quantity else 1, if (even) l.amount / l.quantity else l.amount, emptySet()) }
    fun one(a: Long, b: Long) = if (a == 0L) maxOf(0L, b) else a
    // A second page adds to the first one, but its total is the total of all.
    return copy(items = items + new, tax = one(tax, r.tax), service = one(service, r.service), tip = one(tip, r.tip), fees = one(fees, r.fees), discount = one(discount, r.discount), printed = listOfNotNull(printed, r.total).maxOrNull())
}

/** One dish: the names are the buttons. A line by pieces shows how many each one had, and one more tap is one more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemCard(x: Outing, i: Int, b: BillItem, open: Boolean, change: (Outing) -> Unit, edit: () -> Unit) {
    val f = fmt
    val tagged = remember(x.people) { x.people.flatMap { it.tags }.toSet() }
    SectionCard(color = if (open) moneyColors.warning.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceContainerLow) {
        ListRow((if (b.quantity > 1) f.digits("${b.quantity} × ") else "") + b.name, Modifier.testTag("item_$i"), subtitle = listOfNotNull(if (b.quantity > 1) t("%1 each", f.money(b.price, x.currency)) else null, if (b.mode != SplitMode.EQUAL) t(modeName(b.mode)) else null, if (b.mode == SplitMode.EQUAL && b.eaters.size > 1) t("%1 per person", f.money(b.total / b.eaters.size, x.currency)) else null).joinToString(" · ").ifEmpty { null }, onClick = edit, trailing = { Text(f.money(b.total, x.currency), style = MaterialTheme.typography.titleSmall) })
        FlowRow(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            x.people.forEachIndexed { p, who -> Chip(who.name + if (b.mode != SplitMode.EQUAL && p in b.who) " " + f.digits(partText(b, p, x.currency, f)) else "", p in b.who, modifier = Modifier.testTag("eats_${i}_$p")) { change(x.toggle(i, p)) } }
            TableGroup.entries.filter { g -> g == TableGroup.ALL || g.without.any { it != PersonTag.EXEMPT && it in tagged } }.forEach { g -> Chip(t(groupName(g)), icon = Icons.Rounded.Groups, modifier = Modifier.testTag(if (g == TableGroup.ALL) "eats_${i}_all" else "eats_${i}_${g.name}")) { change(x.give(i, g)) } }
        }
    }
}

private fun partText(b: BillItem, p: Int, currency: String, f: Formatter): String { val v = b.parts[p] ?: 0L; return when (b.mode) { SplitMode.PIECES -> "×" + pieces(v); SplitMode.WEIGHTS -> "×$v"; SplitMode.PERCENT -> f.percent(v); SplitMode.AMOUNTS -> f.money(v, currency); SplitMode.EQUAL -> "" } }

/** 90 sixtieths are one and a half plates. */
internal fun pieces(v: Long): String {
    val rest = when (v % BillItem.PIECE) { 0L -> ""; 30L -> "½"; 20L -> "⅓"; 40L -> "⅔"; 15L -> "¼"; 45L -> "¾"; else -> ".${v % BillItem.PIECE * 100 / BillItem.PIECE}".trimEnd('0') }
    val whole = v / BillItem.PIECE
    return if (whole == 0L && rest.isNotEmpty() && rest[0] != '.') rest else "$whole$rest"
}

@Composable
private fun ItemForm(x: Outing, place: Int, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (Outing) -> Unit) {
    val f = fmt
    val old = x.items.getOrNull(place)
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var count by rememberSaveable { mutableStateOf("${old?.quantity ?: 1}") }
    var price by rememberSaveable { mutableStateOf(old?.price) }
    var mode by rememberSaveable { mutableStateOf(old?.mode ?: SplitMode.EQUAL) }
    var parts by remember { mutableStateOf(old?.parts.orEmpty()) }
    val n = count.toIntOrNull() ?: 0
    val ok = name.isNotBlank() && n in 1..999 && (price ?: 0) > 0
    FormSheet(if (old == null) t("Add an item") else t("Edit"), onDismiss, t("Save"), ok, {
        val eaters = if (mode == SplitMode.EQUAL) (if (old == null || old.mode == SplitMode.EQUAL) old?.eaters.orEmpty() else old.who) else emptySet()
        val b = BillItem(name.trim(), n, price ?: 0, eaters, mode, if (mode == SplitMode.EQUAL) emptyMap() else parts.filterValues { it > 0 }, old?.uid.orEmpty())
        onSave(x.copy(items = if (old == null) x.items + b else x.items.mapIndexed { k, y -> if (k == place) b else y }))
    }, if (old == null) null else onDelete) {
        TextBox(name, { name = it.take(60) }, t("What it was"), Modifier.testTag("item_name"))
        AmountBox(price, { price = it }, t("Price of one"), x.currency, Modifier.testTag("item_price"))
        TextBox(count, { count = Numerals.normalize(it).filter(Char::isDigit).take(3) }, t("How many"), Modifier.testTag("item_count"), keyboard = KeyboardType.Number)
        if (old != null && ok) {
            Text(t("How it is divided"), style = MaterialTheme.typography.titleSmall)
            ChoiceChips(SplitMode.entries, mode, { f.t(modeName(it)) }) { m ->
                if (m != mode) {
                    // Whoever had it before starts with an even part of the new way.
                    val who = (if (mode == SplitMode.EQUAL) old.eaters else parts.filterValues { it > 0 }.keys).sorted()
                    val whole = when (m) { SplitMode.PIECES -> n * BillItem.PIECE; SplitMode.PERCENT -> BillItem.WHOLE; SplitMode.AMOUNTS -> n * (price ?: 0); else -> who.size.toLong() }
                    parts = if (who.isEmpty() || m == SplitMode.EQUAL) emptyMap() else who.zip(MoneyMath.splitEvenly(whole, who.size)).toMap()
                    mode = m
                }
            }
            val b = BillItem("x", n, price ?: 0, emptySet(), mode, parts)
            if (mode == SplitMode.EQUAL) Hint(t("Tap the names on the bill. Whoever is marked shares it evenly."))
            else {
                x.people.forEachIndexed { i, p ->
                    val v = parts[i] ?: 0L
                    if (mode == SplitMode.AMOUNTS) AmountBox(v.takeIf { it > 0 }, { a -> parts = parts + (i to (a ?: 0L)) }, p.name, x.currency, Modifier.testTag("part_$i"))
                    else Stepper(p.name, partText(b, i, x.currency, f), "part_$i", { parts = parts + (i to maxOf(0L, v - step(mode))) }) { parts = parts + (i to v + step(mode)) }
                }
                val rest = BillMath.parts(b, x.people.size).second
                if (rest != 0L && parts.values.any { it > 0 }) Text(if (rest > 0) t("Nobody has taken %1 yet.", f.money(rest, x.currency)) else t("More was taken than there is."), color = moneyColors.warning, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun step(m: SplitMode): Long = when (m) { SplitMode.PIECES -> BillItem.PIECE / 2; SplitMode.PERCENT -> 500L; else -> 1L }

@Composable
private fun Stepper(name: String, value: String, tag: String, less: () -> Unit, more: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        IconButton(less, Modifier.testTag("${tag}_less")) { Icon(Icons.Rounded.Remove, t("Less")) }
        Text(fmt.digits(value), Modifier.testTag(tag), style = MaterialTheme.typography.titleSmall)
        IconButton(more, Modifier.testTag("${tag}_more")) { Icon(Icons.Rounded.Add, t("More")) }
    }
}

@Composable
private fun ExtrasForm(x: Outing, onDismiss: () -> Unit, onSave: (Outing) -> Unit) {
    val f = fmt
    val names = listOf("Tax", "Service", "Tip", "Delivery and fees", "Discount")
    var v by rememberSaveable { mutableStateOf(listOf(x.tax, x.service, x.tip, x.fees, x.discount)) }
    var tapped by rememberSaveable { mutableStateOf(0) }
    var round by rememberSaveable { mutableStateOf(x.roundTo) }
    fun put(i: Int, a: Long) { v = v.mapIndexed { k, y -> if (k == i) a else y } }
    FormSheet(t("Tax, service, tip and discount"), onDismiss, t("Save"), true, { onSave(x.copy(tax = v[0], service = v[1], tip = v[2], fees = v[3], discount = v[4], roundTo = round)) }) {
        // A tapped percentage has to appear in the box, which otherwise keeps what was typed.
        key(tapped) {
            names.forEachIndexed { i, n ->
                AmountBox(v[i].takeIf { it > 0 }, { put(i, it ?: 0L) }, t(n), x.currency, Modifier.testTag("extra_$i"))
                if (i != 3 && x.items.isNotEmpty()) ChoiceChips(listOf(500L, 1_000L, 1_200L, 1_500L), null, { f.percent(it) }) { put(i, BillMath.fee(x.items, it)); tapped++ }
            }
        }
        val steps = roundSteps(x.currency)
        if (steps.size > 1) {
            Text(t("Round every part to"), style = MaterialTheme.typography.titleSmall)
            ChoiceChips(steps, round, { if (it == 0L) f.t("Exact") else f.money(it, x.currency, reveal = true) }) { round = it }
            Hint(t("Whoever paid at the till takes the small difference."))
        }
    }
}

/** One person: name, what they do not take part in, and the proof of their part. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonSheet(x: Outing, i: Int, onDismiss: () -> Unit, onRemove: () -> Unit, onSave: (Outing) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val p = x.people[i]
    val part = x.bill.shares[i]
    var name by rememberSaveable { mutableStateOf(p.name) }
    var tags by remember { mutableStateOf(p.tags) }
    var fixed by rememberSaveable { mutableStateOf(p.fixed) }
    var set by rememberSaveable { mutableStateOf(p.fixed != null) }
    var put by rememberSaveable { mutableStateOf(p.put.takeIf { it > 0 }) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val only = x.onlyBy(i)
    FormSheet(p.name, onDismiss, t("Save"), name.isNotBlank() && (!set || fixed != null), {
        onSave(x.copy(people = x.people.mapIndexed { k, y -> if (k == i) y.copy(name = name.trim(), tags = tags, fixed = if (set) fixed else null, put = if (i == x.payer) 0 else put ?: 0) else y }))
    }, if (i == 0 || x.people.size < 3) null else ({ if (only.isEmpty()) onRemove() else asking = true })) {
        SectionCard {
            CardTitle(t("How this adds up"))
            x.proof(i).forEach { (b, v) -> Row { Text((if (b.quantity > 1) f.digits("${b.quantity} × ") else "") + b.name + if (b.who.size > 1) " " + t("(shared by %1)", f.digits("${b.who.size}")) else "", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(f.money(v, x.currency), style = MaterialTheme.typography.bodyMedium) } }
            listOf("Tax" to part.tax, "Service" to part.service, "Tip" to part.tip, "Delivery and fees" to part.fees, "Discount" to -part.discount, "Rounding and changes" to part.adjusted).filter { it.second != 0L }.forEach { (n, v) -> Row { Text(t(n), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(f.money(v, x.currency), style = MaterialTheme.typography.bodyMedium) } }
            Row { Text(t("Total"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Text(f.money(part.total, x.currency), Modifier.testTag("proof_total"), style = MaterialTheme.typography.titleSmall) }
            if (part.total > 0) LinkButton({ send(context, x.name, personText(x, i, f)) }) { Text(t("Send this part")) }
        }
        TextBox(name, { name = it.take(40) }, t("Name"), Modifier.testTag("person_name"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { PersonTag.entries.forEach { g -> Chip(t(tagName(g)), g in tags, modifier = Modifier.testTag("tag_${g.name}")) { tags = if (g in tags) tags - g else tags + g } } }
        if (i != x.payer) AmountBox(put, { put = it }, t("Paid at the till, as part of the bill"), x.currency, Modifier.testTag("person_put"))
        SwitchRow(t("Set the share by hand"), set, t("The others carry the difference.")) { set = it; if (it && fixed == null) fixed = part.total }
        if (set) AmountBox(fixed, { fixed = it }, t("Share"), x.currency, Modifier.testTag("person_fixed"))
    }
    if (asking) app.mizan.budget.ui.ConfirmDialog(t("Remove %1?", p.name), t("Only %1 had these: %2. Nobody pays for them until somebody else takes them.", p.name, only.joinToString { x.items[it].name }), t("Remove"), { asking = false }, danger = true) { onRemove() }
}

@Composable
private fun PartSheet(x: Outing, p: Settlement, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var amount by rememberSaveable { mutableStateOf<Long?>(null) }
    FormSheet(t("%1 pays %2", x.people[p.from].name, x.people[p.to].name), onDismiss, t("Save"), (amount ?: 0) in 1..p.amount, { onSave(amount!!) }) {
        AmountBox(amount, { amount = it }, t("How much was paid now"), x.currency, Modifier.testTag("part_amount"))
        Hint(t("Of %1", fmt.money(p.amount, x.currency)))
    }
}

/** Friends from earlier bills, the ones of the last time first. */
private fun known(s: FinanceState): List<String> = s.outings.flatMap { it.people.drop(1).map { p -> p.name } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(12)

@Composable
private fun NameSheet(x: Outing, s: FinanceState, onDismiss: () -> Unit, onSave: (OutingPerson) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val taken = x.people.any { it.name.equals(name.trim(), true) }
    FormSheet(t("Add a person"), onDismiss, t("Save"), name.isNotBlank() && !taken, { onSave(OutingPerson(name.trim(), uid = Uid.new())) }) {
        TextBox(name, { name = it.take(40) }, t("Name"), Modifier.testTag("new_person"), error = if (taken) t("This name is on the bill already.") else null)
        remember(s) { known(s) }.filter { k -> x.people.none { it.name.equals(k, true) } }.takeIf { it.isNotEmpty() }?.let { l -> ChoiceChips(l, null, { it }) { onSave(OutingPerson(it, uid = Uid.new())) } }
    }
}

@Composable
internal fun OutingForm(old: Outing?, s: FinanceState, vm: TogetherViewModel, onDismiss: () -> Unit, onDeleted: () -> Unit = {}, onSaved: (Long) -> Unit) {
    val f = fmt
    val me = t("Me")
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var day by remember { mutableStateOf(old?.date ?: s.today) }
    var payer by rememberSaveable { mutableStateOf(old?.payer ?: 0) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var cap by rememberSaveable { mutableStateOf(old?.cap?.takeIf { it > 0 }) }
    var currency by rememberSaveable { mutableStateOf(old?.currency ?: s.settings.baseCurrency) }
    var person by rememberSaveable { mutableStateOf("") }
    val people = remember { mutableStateListOf<OutingPerson>().apply { addAll(old?.people ?: listOf(OutingPerson(me, uid = Uid.new()))) } }
    // The table of the last few times, as one tap.
    val tables = remember(s) { s.outings.map { it.people.drop(1).map { p -> p.name } }.filter { it.size > 1 }.distinctBy { l -> l.map { it.lowercase() }.toSet() }.take(3) }
    fun add(n: String) { val x = n.trim().take(40); if (x.isNotEmpty() && people.none { it.name.equals(x, true) }) { people += OutingPerson(x, uid = Uid.new()); person = "" } }
    val extra = person.isNotBlank()
    FormSheet(if (old == null) t("Split a bill") else t("Edit"), onDismiss, t("Save"), name.isNotBlank() && people.size + (if (extra) 1 else 0) > 1, {
        add(person)
        val before = old ?: Outing(name = "", date = day, currency = currency, people = emptyList())
        val payerPut = people.mapIndexed { i, p -> if (i == payer) p.copy(put = 0) else p }
        vm.save(before.copy(name = name, date = day, currency = currency, payer = payer, note = note, cap = cap ?: 0, people = payerPut), old ?: before.copy(people = payerPut), onSaved)
    }, old?.let { x -> { vm.delete(x) { onDismiss(); onDeleted() } } }) {
        TextBox(name, { name = it.take(60) }, t("Where or what, such as Dinner at Noori"), Modifier.testTag("outing_name"))
        app.mizan.budget.ui.look.StyleSection(app.mizan.budget.data.Styled.OUTING, old?.id ?: 0, 0, name, ownColor = true)
        if (old == null) {
            Text(t("Who was there"), style = MaterialTheme.typography.titleSmall)
            tables.forEach { l -> if (l.any { n -> people.none { it.name.equals(n, true) } }) Chip(l.joinToString(), icon = Icons.Rounded.Groups) { l.forEach(::add) } }
            people.forEachIndexed { i, p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextBox(p.name, { people[i] = p.copy(name = it.take(40)) }, if (i == 0) t("You") else t("Person %1", f.digits("${i + 1}")), Modifier.weight(1f))
                    if (i > 0) IconButton({ people.removeAt(i); if (payer >= people.size) payer = 0 }) { Icon(Icons.Rounded.Close, t("Remove")) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextBox(person, { person = it.take(40) }, t("Add a person"), Modifier.weight(1f).testTag("outing_person"))
                OutlinedButton({ add(person) }, Modifier.testTag("outing_add_person"), enabled = extra) { Text(t("Add")) }
            }
            remember(s) { known(s) }.filter { k -> people.none { it.name.equals(k, true) } }.takeIf { it.isNotEmpty() }?.let { l -> ChoiceChips(l, null, { it }) { add(it) } }
            CurrencyPicker(t("Currency"), app.mizan.core.math.Currencies.of(currency)) { currency = it.code }
        }
        if (people.size > 1) { Text(t("Who paid at the till"), style = MaterialTheme.typography.titleSmall); ChoiceChips(people.indices.toList(), payer, { people.getOrNull(it)?.name.orEmpty() }) { payer = it }; Hint(t("If several paid, choose the one who paid most. Tap the others on the bill to say what they gave.")) }
        AmountBox(cap, { cap = it }, t("Limit for the whole bill (optional)"), currency, Modifier.testTag("outing_cap"))
        DateBox(t("Date"), day) { day = it ?: s.today }
        TextBox(note, { note = it.take(500) }, t("Note (optional)"), singleLine = false)
    }
}

@Composable
private fun BookForm(x: Outing, s: FinanceState, vm: TogetherViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val wallets = s.activeAccounts.filter { it.currency == x.currency && it.type.liquid }
    var account by rememberSaveable { mutableStateOf(wallets.firstOrNull()?.id) }
    var category by rememberSaveable { mutableStateOf(s.activeCategories.firstOrNull { it.name == "Dining" }?.id) }
    var share by rememberSaveable { mutableStateOf(false) }
    val put = x.puts[0]
    FormSheet(t("Add my share to my entries"), onDismiss, t("Save"), account != null, { vm.book(x, account!!, category, share); onDismiss() }) {
        Text(if (put > x.mine) t("You paid %1. Of that, %2 is your spending; the rest comes back.", f.money(put, x.currency), f.money(x.mine, x.currency)) else t("Your share of %1 leaves your account.", f.money(x.mine, x.currency)), style = MaterialTheme.typography.bodyMedium)
        if (wallets.isEmpty()) Hint(t("You need an account in %1 first.", x.currency))
        Picker(t("Account"), wallets, s.account(account), { it.name }) { account = it?.id }
        CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(category), none = t("Uncategorized")) { category = it?.id }
        SwitchRow(t("Share with family"), share, t("Your share also appears in the family budget, if you have one.")) { share = it }
    }
}

/** What goes to the group chat: each name with a figure, and how it came about. */
internal fun outingText(x: Outing, f: Formatter): String = buildString {
    appendLine("🍽 " + x.name + " · " + f.date(x.date))
    x.people.indices.filter { x.bill.shares[it].total != 0L }.forEach { i -> appendLine(); append(lines(x, i, f)) }
    appendLine()
    append(f.t("The whole bill") + ": " + f.money(x.bill.total, x.currency, reveal = true))
    x.plan.forEach { p -> appendLine(); append("➡ " + f.t("%1 pays %2", x.people[p.from].name, x.people[p.to].name) + ": " + f.money(p.amount, x.currency, reveal = true)) }
}

internal fun personText(x: Outing, i: Int, f: Formatter): String = "🍽 " + x.name + " · " + f.date(x.date) + "\n\n" + lines(x, i, f).trimEnd() + x.plan.filter { it.from == i }.joinToString("") { p -> "\n\n" + f.t("Please pay %1.", x.people[p.to].name + ": " + f.money(p.amount, x.currency, reveal = true)) }

private fun lines(x: Outing, i: Int, f: Formatter): String = buildString {
    fun money(v: Long) = f.money(v, x.currency, reveal = true)
    val part = x.bill.shares[i]
    appendLine(x.people[i].name + ": " + money(part.total) + if (x.balances[i] >= 0 && i != x.payer) " ✓" else "")
    x.proof(i).forEach { (b, v) -> appendLine("  • " + (if (b.quantity > 1) f.digits("${b.quantity}") + " × " else "") + b.name + (if (b.who.size > 1) " (" + f.t("shared by %1", f.digits("${b.who.size}")) + ")" else "") + ": " + money(v)) }
    val more = part.tax + part.service + part.tip + part.fees
    if (more > 0) appendLine("  • " + f.t("Tax, service and tip") + ": " + money(more))
    if (part.discount > 0) appendLine("  • " + f.t("Discount") + ": " + money(-part.discount))
}

internal fun send(context: Context, title: String, text: String) {
    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title)) }.onFailure { Messages.show("No app was found that can take this file.") }
}

/** The same text as a clean page, for chats in which long texts are folded away. */
internal fun textPicture(text: String, rtl: Boolean): Bitmap {
    val width = 1_080; val edge = 64
    val lines = text.trim().split("\n")
    val normal = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f; color = 0xFF3C4A47.toInt() }
    val strong = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = 0xFF10211E.toInt(); typeface = Typeface.DEFAULT_BOLD }
    val made = lines.map { l -> StaticLayout.Builder.obtain(l.ifEmpty { " " }, 0, maxOf(1, l.length), if (l.startsWith("  ") || l.isEmpty()) normal else strong, width - 2 * edge).setAlignment(Layout.Alignment.ALIGN_NORMAL).setTextDirection(if (rtl) android.text.TextDirectionHeuristics.RTL else android.text.TextDirectionHeuristics.LTR).setLineSpacing(8f, 1f).setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).build() }
    val out = Bitmap.createBitmap(width, minOf(12_000, made.sumOf { it.height } + 2 * edge), Bitmap.Config.ARGB_8888)
    val c = Canvas(out).apply { drawColor(0xFFFFFFFF.toInt()); drawRect(0f, 0f, width.toFloat(), 14f, Paint().apply { color = 0xFF0F766E.toInt() }); translate(edge.toFloat(), edge.toFloat()) }
    made.forEach { it.draw(c); c.translate(0f, it.height.toFloat()) }
    return out
}

internal fun sendPicture(context: Context, title: String, text: String, rtl: Boolean) {
    runCatching {
        val file = File(File(context.cacheDir, "capture").apply { mkdirs() }, "mizan-split.png")
        file.outputStream().use { textPicture(text, rtl).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), title))
    }.onFailure { Messages.show("No app was found that can take this file.") }
}
