package app.mizan.budget.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import app.mizan.budget.ai.ReceiptScanner
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomTogetherRepository
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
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
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Commitments
import app.mizan.core.domain.FamilyKind
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.FamilyPrivacy
import app.mizan.core.domain.Installment
import app.mizan.core.domain.Outing
import app.mizan.core.domain.OutingPerson
import app.mizan.core.domain.SavingsCircle
import app.mizan.core.domain.TxType
import app.mizan.core.math.BillItem
import app.mizan.core.math.BillMath
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.TimeRanges
import app.mizan.core.parsing.Numerals
import app.mizan.core.parsing.ReceiptParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Bills shared with others, things paid in parts, and savings circles. */
class TogetherViewModel(private val together: RoomTogetherRepository, private val store: FinanceStore, private val scanner: ReceiptScanner, private val vault: ReceiptVault, private val family: FamilyRepository) : MizanViewModel() {
    private val reading = MutableStateFlow(false)
    /** True while a receipt is being read. */
    val scanning: StateFlow<Boolean> = reading.asStateFlow()

    fun save(x: Installment, done: () -> Unit) = work(done) { together.saveInstallment(x) }
    fun delete(x: Installment, done: () -> Unit) = work(done) { together.deleteInstallment(x.id); Messages.show("Deleted", undo = { together.saveInstallment(x) }) }
    fun pay(x: Installment) = work { val e = together.payInstallment(x.id, Clock.today(), Clock.now()); Messages.show("Payment saved", undo = { together.unpayInstallment(x.id, e) }) }

    fun save(x: SavingsCircle, done: () -> Unit) = work(done) { together.saveCircle(x) }
    fun delete(x: SavingsCircle, done: () -> Unit) = work(done) { together.deleteCircle(x.id); Messages.show("Deleted", undo = { together.saveCircle(x) }) }
    fun pay(x: SavingsCircle) = work { val e = together.payCircle(x.id, Clock.today(), Clock.now()); Messages.show("Payment saved", undo = { together.undoCircle(x.id, e, payout = false) }) }
    fun receive(x: SavingsCircle) = work { val e = together.receiveCircle(x.id, Clock.today(), Clock.now()); Messages.show("The payout is in your account", undo = { together.undoCircle(x.id, e, payout = true) }) }

    fun save(x: Outing, done: (Long) -> Unit) = work { val id = together.saveOuting(x); withContext(Dispatchers.Main) { done(id) } }
    fun delete(x: Outing, done: () -> Unit) = work(done) { together.deleteOuting(x.id); Messages.show("Deleted", undo = { together.saveOuting(x) }) }
    fun paid(x: Outing, place: Int, paid: Boolean) = work { together.paidBack(x, place, paid, Clock.now()) }

    /** Writes the bill into the ledger, and one's own share into the family budget if that was chosen. */
    fun book(x: Outing, accountId: Long, categoryId: Long?, share: Boolean) = work {
        val entry = together.book(x, accountId, categoryId, Clock.now())
        val s = store.current()
        val c = s.category(categoryId)
        val top = s.category(c?.parentId) ?: c
        val space = if (share) family.space.first() else null
        val event = if (space != null && space.state.currency == x.currency && x.mine > 0) family.add(FamilyOp.ENTRY, FamilyPrivacy.share(x.mine, FamilyKind.EXPENSE, x.date, top?.name.orEmpty(), if (c != top) c?.name.orEmpty() else "", x.name, space.myId, true)) else null
        Messages.show("Your share is in your entries", undo = { together.unbook(x, entry); event?.let { family.record(FamilyOp.ENTRY_DELETE, it, emptyMap()) } })
    }

    /** The lines of a paper bill. Reading happens on this phone, and the photo is not kept. */
    fun scan(uri: Uri, currency: String, found: (List<BillItem>, Long, String?) -> Unit) = work {
        reading.value = true
        try {
            val r = ReceiptParser.parse(scanner.lines(withContext(Dispatchers.IO) { vault.load(uri) }), currency, Clock.today())
            if (r.lines.isEmpty()) throw LedgerException("No items could be read. Take the photo from straight above, or type them.")
            // What the lines do not explain is tax or service.
            withContext(Dispatchers.Main) { found(r.lines.map { BillItem(it.name.take(60), 1, it.amount, emptySet()) }, maxOf(0L, r.unallocated ?: 0L), r.merchant) }
        } finally {
            reading.value = false
            withContext(NonCancellable + Dispatchers.IO) { vault.forgetCapture(uri) }
        }
    }
}

// ---- shared bills

@Composable
fun OutingsScreen(s: FinanceState, vm: TogetherViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    var adding by rememberSaveable { mutableStateOf(false) }
    val owed = s.outings.filter { it.payer == 0 }.groupBy { it.currency }.mapValues { (_, l) -> l.sumOf { it.open } }.filterValues { it > 0 }
    Screen(t("My outings"), onBack, help = HelpPage.OUTINGS, add = AddAction("Split a bill", "add_outing") { adding = true }) { inner ->
        ScreenList(inner) {
            if (s.outings.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Restaurant, t("No shared bills yet"), t("After a meal with friends: photograph the bill, say who had what, and send everyone their part. Tax and service are divided fairly.")) }
            if (owed.isNotEmpty()) item(key = "sum") { HeroCard { HeroText(t("Friends still owe you")); owed.forEach { (c, v) -> BigMoney(v, currency = c, color = LocalContentColor.current) } } }
            s.outings.forEach { x ->
                item(key = x.id) {
                    SectionCard(onClick = { go("outing/${x.id}") }) {
                        ListRow(x.name, Modifier.testTag("outing_${x.name}"), subtitle = f.date(x.date) + " · " + x.people.drop(1).joinToString { it.name }, leading = { IconTile(Icons.Rounded.Restaurant, 0xFFC4683C) }, trailing = {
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
fun OutingScreen(id: Long, s: FinanceState, vm: TogetherViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val x = s.outings.firstOrNull { it.id == id } ?: return
    val bill = x.bill
    var editing by rememberSaveable { mutableStateOf(false) }
    var line by remember { mutableStateOf<Int?>(null) }
    var booking by rememberSaveable { mutableStateOf(false) }
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val entry = s.transactions.firstOrNull { it.id == x.transactionId }
    fun change(y: Outing) { if (entry != null) Messages.show("This bill is in your entries already. Delete that entry to change it.") else vm.save(y) {} }
    fun read(uri: Uri) = vm.scan(uri, x.currency) { items, rest, _ -> change(x.copy(items = x.items + items, tax = if (x.tax == 0L) rest else x.tax)) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(::read)
    }
    var picture by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) picture?.let(::read) }
    Screen(x.name, onBack, help = HelpPage.OUTINGS, add = AddAction("Add an item", "add_item") { line = -1 }, actions = {
        if (x.items.isNotEmpty()) IconButton({ send(context, x.name, outingText(x, f)) }, Modifier.testTag("share_outing")) { Icon(Icons.Rounded.Share, t("Send everyone their part")) }
        IconButton({ editing = true }) { Icon(Icons.Rounded.Edit, t("Edit")) }
    }) { inner ->
        ScreenList(inner) {
            item(key = "sum") {
                HeroCard {
                    HeroText(t("The whole bill"))
                    BigMoney(bill.total, currency = x.currency, color = LocalContentColor.current)
                    HeroText(t("Your share: %1", f.money(x.mine, x.currency)))
                    HeroText(if (x.payer == 0) t("You paid at the till") else t("Paid at the till by %1", x.people[x.payer].name))
                }
            }
            item(key = "scan") {
                if (entry == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({
                        val file = java.io.File(java.io.File(context.cacheDir, "capture").apply { mkdirs() }, "bill-${System.currentTimeMillis()}.jpg")
                        picture = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file).also { uri -> runCatching { camera.launch(uri) }.onFailure { Messages.show("No camera app was found. Choose a photo from the gallery instead.") } }
                    }, Modifier.weight(1f), enabled = !scanning) {
                        if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.DocumentScanner, null, Modifier.size(18.dp))
                        Text(t("Photograph the bill"), Modifier.padding(start = 8.dp))
                    }
                    OutlinedButton({ photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !scanning) { Text(t("Gallery")) }
                }
            }
            item(key = "items") {
                SectionCard {
                    CardTitle(t("Who had what"))
                    if (x.items.isEmpty()) Hint(t("Add what is on the bill, then tap the names of those who had it."))
                    x.items.forEachIndexed { i, b ->
                        ListRow((if (b.quantity > 1) f.digits("${b.quantity} × ") else "") + b.name, onClick = { line = i }, trailing = { Text(f.money(b.total, x.currency), style = MaterialTheme.typography.titleSmall) })
                        FlowRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            x.people.forEachIndexed { p, who -> Chip(who.name, p in b.eaters, modifier = Modifier.testTag("eats_${i}_$p")) { change(x.copy(items = x.items.mapIndexed { k, y -> if (k == i) y.copy(eaters = if (p in y.eaters) y.eaters - p else y.eaters + p) else y })) } }
                            Chip(t("All"), modifier = Modifier.testTag("eats_${i}_all")) { change(x.copy(items = x.items.mapIndexed { k, y -> if (k == i) y.copy(eaters = x.people.indices.toSet()) else y })) }
                        }
                    }
                    if (bill.open > 0) Text(t("Nobody has taken %1 yet.", f.money(bill.open, x.currency)), color = moneyColors.warning, style = MaterialTheme.typography.bodyMedium)
                }
            }
            item(key = "people") {
                SectionCard {
                    CardTitle(t("Who pays what"))
                    if (x.tax + x.service > 0) Hint(t("With tax and service in proportion"))
                    x.people.forEachIndexed { i, p ->
                        val part = bill.shares[i]
                        ListRow(p.name, subtitle = if (i == x.payer) t("paid at the till") else if (p.paid) t("has paid") else if (part.total == 0L) null else if (x.payer == 0) t("still owes you") else t("still owes %1", x.people[x.payer].name), trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(f.money(part.total, x.currency), Modifier.testTag("share_$i"), style = MaterialTheme.typography.titleSmall)
                                if (i != x.payer && part.total > 0) IconButton({ vm.paid(x, i, !p.paid) }, Modifier.testTag("paid_$i")) { Icon(Icons.Rounded.CheckCircle, if (p.paid) t("Not paid after all") else t("Has paid"), tint = if (p.paid) moneyColors.income else MaterialTheme.colorScheme.outlineVariant) }
                            }
                        })
                    }
                }
            }
            item(key = "book") {
                if (entry != null) SectionCard { ListRow(t("In your entries"), subtitle = t("Only your share counts as spending."), leading = { Icon(Icons.Rounded.CheckCircle, null, tint = moneyColors.income) }, onClick = { go("tx/${entry.id}") }) }
                else if (x.items.isNotEmpty()) Button({ booking = true }, Modifier.fillMaxWidth().testTag("book_outing"), enabled = bill.open == 0L && (x.payer == 0 || x.mine > 0)) { Text(t("Add my share to my entries")) }
            }
        }
    }
    if (editing) OutingForm(x, s, vm, { editing = false }, onBack) { editing = false }
    line?.let { i -> ItemForm(x, x.items.getOrNull(i), { line = null }, if (i < 0) null else ({ change(x.copy(items = x.items.filterIndexed { k, _ -> k != i })); line = null })) { b -> change(x.copy(items = if (i < 0) x.items + b else x.items.mapIndexed { k, y -> if (k == i) b else y })); line = null } }
    if (booking) BookForm(x, s, vm) { booking = false }
}

@Composable
private fun ItemForm(x: Outing, old: BillItem?, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (BillItem) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var count by rememberSaveable { mutableStateOf("${old?.quantity ?: 1}") }
    var price by rememberSaveable { mutableStateOf(old?.price) }
    val n = count.toIntOrNull() ?: 0
    FormSheet(if (old == null) t("Add an item") else t("Edit"), onDismiss, t("Save"), name.isNotBlank() && n in 1..999 && (price ?: 0) > 0, { onSave(BillItem(name.trim(), n, price ?: 0, old?.eaters ?: emptySet())) }, onDelete) {
        TextBox(name, { name = it.take(60) }, t("What it was"), Modifier.testTag("item_name"))
        AmountBox(price, { price = it }, t("Price of one"), x.currency, Modifier.testTag("item_price"))
        TextBox(count, { count = Numerals.normalize(it).filter(Char::isDigit).take(3) }, t("How many"), Modifier.testTag("item_count"), keyboard = KeyboardType.Number)
    }
}

@Composable
private fun OutingForm(old: Outing?, s: FinanceState, vm: TogetherViewModel, onDismiss: () -> Unit, onDeleted: () -> Unit = {}, onSaved: (Long) -> Unit) {
    val f = fmt
    val me = t("Me")
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var day by remember { mutableStateOf(old?.date ?: s.today) }
    var tax by rememberSaveable { mutableStateOf(old?.tax?.takeIf { it > 0 }) }
    var service by rememberSaveable { mutableStateOf(old?.service?.takeIf { it > 0 }) }
    var payer by rememberSaveable { mutableStateOf(old?.payer ?: 0) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var tapped by rememberSaveable { mutableStateOf(0) }
    var person by rememberSaveable { mutableStateOf("") }
    val people = remember { mutableStateListOf<OutingPerson>().apply { addAll(old?.people ?: listOf(OutingPerson(me))) } }
    // Friends from earlier bills are one tap away.
    val known = remember(s) { s.outings.flatMap { it.people.drop(1).map { p -> p.name } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(12) }
    fun add(n: String) { val x = n.trim().take(40); if (x.isNotEmpty() && people.none { it.name.equals(x, true) }) { people += OutingPerson(x); person = "" } }
    val currency = old?.currency ?: s.settings.baseCurrency
    val extra = person.isNotBlank()
    FormSheet(if (old == null) t("Split a bill") else t("Edit"), onDismiss, t("Save"), name.isNotBlank() && people.size + (if (extra) 1 else 0) > 1, {
        add(person)
        vm.save((old ?: Outing(name = "", date = day, currency = currency, people = emptyList())).copy(name = name, date = day, tax = tax ?: 0, service = service ?: 0, payer = payer, note = note, people = people.toList()), onSaved)
    }, old?.let { x -> { vm.delete(x) { onDismiss(); onDeleted() } } }) {
        TextBox(name, { name = it.take(60) }, t("Where or what, such as Dinner at Noori"), Modifier.testTag("outing_name"))
        Text(t("Who was there"), style = MaterialTheme.typography.titleSmall)
        people.forEachIndexed { i, p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextBox(p.name, { people[i] = p.copy(name = it.take(40)) }, if (i == 0) t("You") else t("Person %1", f.digits("${i + 1}")), Modifier.weight(1f))
                // Places on the bill point at people, so nobody in the middle can vanish once there are items.
                if (i > 0 && (old == null || old.items.isEmpty())) IconButton({ people.removeAt(i); if (payer >= people.size) payer = 0 }) { Icon(Icons.Rounded.Close, t("Remove")) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextBox(person, { person = it.take(40) }, t("Add a person"), Modifier.weight(1f).testTag("outing_person"))
            OutlinedButton({ add(person) }, Modifier.testTag("outing_add_person"), enabled = extra) { Text(t("Add")) }
        }
        known.filter { k -> people.none { it.name.equals(k, true) } }.takeIf { it.isNotEmpty() }?.let { l -> ChoiceChips(l, null, { it }) { add(it) } }
        if (people.size > 1) { Text(t("Who paid at the till"), style = MaterialTheme.typography.titleSmall); ChoiceChips(people.indices.toList(), payer, { people.getOrNull(it)?.name.orEmpty() }) { payer = it } }
        AmountBox(tax, { tax = it }, t("Tax (optional)"), currency)
        // A tapped percentage has to appear in the box, which otherwise keeps what was typed.
        androidx.compose.runtime.key(tapped) { AmountBox(service, { service = it }, t("Service (optional)"), currency, Modifier.testTag("outing_service")) }
        if (old != null && old.items.isNotEmpty()) ChoiceChips(listOf(500L, 1_000L, 1_200L, 1_500L), null, { f.t("Service %1", f.percent(it)) }) { service = BillMath.fee(old.items, it); tapped++ }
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
    FormSheet(t("Add my share to my entries"), onDismiss, t("Save"), account != null, { vm.book(x, account!!, category, share); onDismiss() }) {
        Text(if (x.payer == 0) t("You paid %1. Of that, %2 is your spending; the rest comes back.", f.money(x.bill.total, x.currency), f.money(x.mine, x.currency)) else t("Your share of %1 leaves your account.", f.money(x.mine, x.currency)), style = MaterialTheme.typography.bodyMedium)
        if (wallets.isEmpty()) Hint(t("You need an account in %1 first.", x.currency))
        Picker(t("Account"), wallets, s.account(account), { it.name }) { account = it?.id }
        CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(category), none = t("Uncategorized")) { category = it?.id }
        SwitchRow(t("Share with family"), share, t("Your share also appears in the family budget, if you have one.")) { share = it }
    }
}

/** What goes to the group chat: each name with a figure, and how it came about. */
internal fun outingText(x: Outing, f: Formatter): String = buildString {
    fun money(v: Long) = f.money(v, x.currency, reveal = true)
    appendLine("🍽 " + x.name + " · " + f.date(x.date))
    val bill = x.bill
    x.people.forEachIndexed { i, p ->
        val part = bill.shares[i]
        if (part.total == 0L) return@forEachIndexed
        appendLine()
        appendLine(p.name + ": " + money(part.total) + if (i == x.payer) " (" + f.t("paid at the till") + ")" else if (p.paid) " ✓" else "")
        x.items.filter { i in it.eaters }.forEach { b -> appendLine("  • " + (if (b.quantity > 1) "${b.quantity} × " else "") + b.name + if (b.eaters.size > 1) " (" + f.t("shared by %1", f.digits("${b.eaters.size}")) + ")" else "") }
        if (part.tax + part.service > 0) appendLine("  • " + f.t("Tax and service") + ": " + money(part.tax + part.service))
    }
    appendLine()
    append(f.t("The whole bill") + ": " + money(bill.total))
    if (x.open > 0) { appendLine(); append(f.t("Please pay %1.", x.people[x.payer].name)) }
}

private fun send(context: android.content.Context, title: String, text: String) {
    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title)) }.onFailure { Messages.show("No app was found that can take this file.") }
}

// ---- installments and savings circles

@Composable
fun CommitmentsScreen(s: FinanceState, vm: TogetherViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    var part by remember { mutableStateOf<Installment?>(null) }
    var circle by remember { mutableStateOf<SavingsCircle?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val account = s.activeAccounts.firstOrNull { !it.savings }?.id
    val month = TimeRanges.monthOf(s.today)
    val due = remember(s) { Commitments.dueIn(s.installments, s.circles, Period(CalendarDate.of(2000, 1, 1), month.end), s.context.toBase) }
    val rest = s.installments.sumOf { s.context.toBase(it.accountId, it.plan.remaining) }
    Screen(t("Installments and circles"), onBack, help = HelpPage.COMMITMENTS, add = AddAction("Add", "add_commitment") { choosing = true }) { inner ->
        ScreenList(inner) {
            if (s.installments.isEmpty() && s.circles.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.CreditScore, t("Nothing here yet"), t("Add what you pay in parts, such as a phone or a car, or a savings circle with friends. Mizan keeps the money aside and reminds you.")) }
            else item(key = "sum") {
                HeroCard {
                    HeroText(t("To pay by the end of this month")); BigMoney(due, Modifier.testTag("commitments_due"), color = LocalContentColor.current)
                    if (rest > 0) HeroText(t("Left on all installments: %1", f.money(rest)))
                }
            }
            if (s.installments.isNotEmpty()) item(key = "l1") { SectionLabel(t("Installments")) }
            s.installments.forEach { x ->
                item(key = "i${x.id}") {
                    val p = x.plan
                    val currency = s.account(x.accountId)?.currency ?: s.settings.baseCurrency
                    SectionCard(onClick = { part = x }) {
                        ListRow(x.name, subtitle = if (p.done) t("All paid") else t("Next: %1 on %2", f.money(p.nextAmount!!, currency), f.date(p.nextDue!!)), leading = { IconTile(Icons.Rounded.CreditScore, 0xFF4B6FA5) }, trailing = {
                            Column(horizontalAlignment = Alignment.End) { Text(f.money(p.remaining, currency), Modifier.testTag("left_${x.name}"), style = MaterialTheme.typography.titleSmall); Hint(t("left")) }
                        })
                        BudgetBar(p.paid * 10_000L / p.count, null, BudgetLevel.OK)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Hint(t("%1 of %2 paid", f.digits("${p.paid}"), f.digits("${p.count}")) + if (p.overdue(s.today)) " · " + t("late") else "", Modifier.weight(1f))
                            if (!p.done) TextButton({ vm.pay(x) }, Modifier.testTag("pay_${x.name}")) { Text(t("Paid")) }
                        }
                    }
                }
            }
            if (s.circles.isNotEmpty()) item(key = "l2") { SectionLabel(t("Savings circles")) }
            s.circles.forEach { x ->
                item(key = "c${x.id}") {
                    val p = x.plan
                    val currency = s.account(x.accountId)?.currency ?: s.settings.baseCurrency
                    SectionCard(onClick = { circle = x }) {
                        ListRow(x.name, subtitle = if (p.done) t("Finished") else p.nextDue?.let { t("Next: %1 on %2", f.money(x.share, currency), f.date(it)) } ?: t("Everything is paid in"), leading = { IconTile(Icons.Rounded.Groups, 0xFF7A6BC4) }, trailing = {
                            Column(horizontalAlignment = Alignment.End) { Text(f.money(p.payout, currency), style = MaterialTheme.typography.titleSmall); Hint(if (x.received) t("received") else f.date(p.payoutDate)) }
                        })
                        BudgetBar(p.paid * 10_000L / p.members, null, BudgetLevel.OK)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Hint(t("Round %1 of %2 paid · your turn is %3", f.digits("${p.paid}"), f.digits("${p.members}"), f.digits("${p.turn}")), Modifier.weight(1f))
                            if (!x.received && p.payoutDate <= s.today.plusDays(7)) TextButton({ vm.receive(x) }, Modifier.testTag("receive_${x.name}")) { Text(t("Received")) }
                            if (p.nextDue != null) TextButton({ vm.pay(x) }, Modifier.testTag("pay_${x.name}")) { Text(t("Paid")) }
                        }
                    }
                }
            }
            item(key = "bills") { SectionCard { app.mizan.budget.ui.NavRow(t("Bills and subscriptions"), Icons.Rounded.CreditScore, t("What comes back every month without an end")) { go("recurring") } } }
        }
    }
    if (choosing) FormSheet(t("What do you want to add?"), { choosing = false }) {
        app.mizan.budget.ui.NavRow(t("An installment plan"), Icons.Rounded.CreditScore, t("A total paid in a fixed number of parts")) { choosing = false; account?.let { part = Installment(name = "", total = 0, count = 12, paid = 0, every = Recurrence(Frequency.MONTHLY, 1, s.today), accountId = it) } ?: go("accounts") }
        app.mizan.budget.ui.NavRow(t("A savings circle"), Icons.Rounded.Groups, t("Everybody pays in each month, and one after the other gets the pot")) { choosing = false; account?.let { circle = SavingsCircle(name = "", share = 0, members = 10, turn = 1, every = Recurrence(Frequency.MONTHLY, 1, s.today), accountId = it) } ?: go("accounts") }
    }
    part?.let { x -> InstallmentForm(x, s, vm) { part = null } }
    circle?.let { x -> CircleForm(x, s, vm) { circle = null } }
}

@Composable
private fun CountBox(value: String, label: String, tag: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) =
    TextBox(value, { onChange(Numerals.normalize(it).filter(Char::isDigit).take(3)) }, label, modifier.testTag(tag), keyboard = KeyboardType.Number)

@Composable
private fun Rhythm(frequency: Frequency, interval: Int, onChange: (Frequency, Int) -> Unit) {
    val f = fmt
    ChoiceChips(listOf(Frequency.MONTHLY to 1, Frequency.WEEKLY to 1, Frequency.WEEKLY to 2, Frequency.MONTHLY to 3), frequency to interval, { (x, n) -> f.t(frequencyName(x, n), f.digits("$n")) }) { (x, n) -> onChange(x, n) }
}

@Composable
private fun InstallmentForm(x: Installment, s: FinanceState, vm: TogetherViewModel, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable { mutableStateOf(x.name) }
    var total by rememberSaveable { mutableStateOf(x.total.takeIf { it > 0 }) }
    var count by rememberSaveable { mutableStateOf("${x.count}") }
    var paid by rememberSaveable { mutableStateOf("${x.paid}") }
    var frequency by rememberSaveable { mutableStateOf(x.every.frequency) }
    var interval by rememberSaveable { mutableStateOf(x.every.interval) }
    var first by remember { mutableStateOf(x.every.anchor) }
    var account by rememberSaveable { mutableStateOf(x.accountId) }
    var category by rememberSaveable { mutableStateOf(x.categoryId) }
    var note by rememberSaveable { mutableStateOf(x.note) }
    var remind by rememberSaveable { mutableStateOf(x.remind) }
    val n = count.toIntOrNull() ?: 0
    val done = paid.toIntOrNull() ?: 0
    val ok = name.isNotBlank() && (total ?: 0) > 0 && n in 1..600 && done in 0..n
    FormSheet(if (x.id == 0L) t("Add an installment plan") else t("Edit"), onDismiss, t("Save"), ok, {
        vm.save(x.copy(name = name.trim(), total = total ?: 0, count = n, paid = done, every = Recurrence(frequency, interval, first), accountId = account, categoryId = category, note = note, remind = remind), onDismiss)
    }, if (x.id == 0L) null else ({ vm.delete(x, onDismiss) })) {
        val currency = s.account(account)?.currency ?: s.settings.baseCurrency
        TextBox(name, { name = it.take(60) }, t("What you are paying off"), Modifier.testTag("plan_name"))
        AmountBox(total, { total = it }, t("Total price"), currency, Modifier.testTag("plan_total"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { CountBox(count, t("Number of payments"), "plan_count", Modifier.weight(1f)) { count = it }; CountBox(paid, t("Already paid"), "plan_paid", Modifier.weight(1f)) { paid = it } }
        if (ok) x.copy(name = "x", total = total!!, count = n, paid = done, every = Recurrence(frequency, interval, first)).plan.let { p -> Hint(t("%1 each time. Left: %2, until %3.", f.money(p.parts.last(), currency), f.money(p.remaining, currency), f.date(p.lastDue))) }
        Rhythm(frequency, interval) { a, b -> frequency = a; interval = b }
        DateBox(t("First payment"), first) { it?.let { d -> first = d } }
        Picker(t("Account"), s.activeAccounts, s.account(account), { it.name }) { a -> a?.let { account = it.id } }
        CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(category), none = t("Uncategorized")) { category = it?.id }
        TextBox(note, { note = it.take(500) }, t("Note for every entry (optional)"), singleLine = false)
        SwitchRow(t("Remind me two days before"), remind) { remind = it }
    }
}

@Composable
private fun CircleForm(x: SavingsCircle, s: FinanceState, vm: TogetherViewModel, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable { mutableStateOf(x.name) }
    var share by rememberSaveable { mutableStateOf(x.share.takeIf { it > 0 }) }
    var members by rememberSaveable { mutableStateOf("${x.members}") }
    var turn by rememberSaveable { mutableStateOf("${x.turn}") }
    var paid by rememberSaveable { mutableStateOf("${x.paid}") }
    var received by rememberSaveable { mutableStateOf(x.received) }
    var frequency by rememberSaveable { mutableStateOf(x.every.frequency) }
    var interval by rememberSaveable { mutableStateOf(x.every.interval) }
    var first by remember { mutableStateOf(x.every.anchor) }
    var account by rememberSaveable { mutableStateOf(x.accountId) }
    var note by rememberSaveable { mutableStateOf(x.note) }
    var remind by rememberSaveable { mutableStateOf(x.remind) }
    val m = members.toIntOrNull() ?: 0
    val mine = turn.toIntOrNull() ?: 0
    val done = paid.toIntOrNull() ?: 0
    val ok = name.isNotBlank() && (share ?: 0) > 0 && m in 2..200 && mine in 1..m && done in 0..m
    FormSheet(if (x.id == 0L) t("Add a savings circle") else t("Edit"), onDismiss, t("Save"), ok, {
        vm.save(x.copy(name = name.trim(), share = share ?: 0, members = m, turn = mine, paid = done, received = received, every = Recurrence(frequency, interval, first), accountId = account, note = note, remind = remind), onDismiss)
    }, if (x.id == 0L) null else ({ vm.delete(x, onDismiss) })) {
        val currency = s.account(account)?.currency ?: s.settings.baseCurrency
        TextBox(name, { name = it.take(60) }, t("Name, such as Circle at work"), Modifier.testTag("circle_name"))
        AmountBox(share, { share = it }, t("What each person pays every time"), currency, Modifier.testTag("circle_share"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { CountBox(members, t("People"), "circle_members", Modifier.weight(1f)) { members = it }; CountBox(turn, t("Your turn"), "circle_turn", Modifier.weight(1f)) { turn = it }; CountBox(paid, t("Paid"), "circle_paid", Modifier.weight(1f)) { paid = it } }
        if (ok) x.copy(name = "x", share = share!!, members = m, turn = mine, paid = done, every = Recurrence(frequency, interval, first)).plan.let { p -> Hint(t("You get %1 on %2. The last payment is on %3.", f.money(p.payout, currency), f.date(p.payoutDate), f.date(p.lastDue))) }
        Rhythm(frequency, interval) { a, b -> frequency = a; interval = b }
        DateBox(t("First payment"), first) { it?.let { d -> first = d } }
        Picker(t("Account"), s.activeAccounts, s.account(account), { it.name }) { a -> a?.let { account = it.id } }
        SwitchRow(t("I have had my turn already"), received) { received = it }
        TextBox(note, { note = it.take(500) }, t("Note for every entry (optional)"), singleLine = false)
        SwitchRow(t("Remind me before payments and my turn"), remind) { remind = it }
    }
}
