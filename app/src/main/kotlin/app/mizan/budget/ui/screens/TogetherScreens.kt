package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import app.mizan.core.parsing.ParsedReceipt
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.SharedOuting
import app.mizan.core.domain.OutingPayment
import app.mizan.budget.data.ShareRepository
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
import app.mizan.budget.ui.Button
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
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.RoomTogetherRepository
import app.mizan.budget.scan.ReceiptScannerManager
import app.mizan.budget.scan.ScanPage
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
import app.mizan.core.domain.Receipt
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Bills shared with others, things paid in parts, and savings circles. */
class TogetherViewModel(private val together: RoomTogetherRepository, private val store: FinanceStore, private val scanner: ReceiptScannerManager, private val planning: RoomPlanningRepository, private val family: FamilyRepository, private val share: ShareRepository) : MizanViewModel() {
    private val reading = MutableStateFlow(false)
    /** True while a receipt is being read. */
    val scanning: StateFlow<Boolean> = reading.asStateFlow()

    fun save(x: Installment, done: () -> Unit) = work(done) { together.saveInstallment(x) }
    fun delete(x: Installment, done: () -> Unit) = work(done) { together.deleteInstallment(x.id); Messages.show("Deleted", undo = { together.saveInstallment(x) }) }
    suspend fun rate(from: String, to: String): app.mizan.core.math.CrossRate? = together.rate(from, to)
    fun pay(x: Installment, from: Long? = null, rate: app.mizan.core.math.CrossRate? = null) = work { val e = together.payInstallment(x.id, Clock.today(), Clock.now(), from, rate); Messages.show("Payment saved", undo = { together.unpayInstallment(x.id, e) }) }

    fun save(x: SavingsCircle, done: () -> Unit) = work(done) { together.saveCircle(x) }
    fun delete(x: SavingsCircle, done: () -> Unit) = work(done) { together.deleteCircle(x.id); Messages.show("Deleted", undo = { together.saveCircle(x) }) }
    fun pay(x: SavingsCircle) = work { val e = together.payCircle(x.id, Clock.today(), Clock.now()); Messages.show("Payment saved", undo = { together.undoCircle(x.id, e, payout = false) }) }
    fun receive(x: SavingsCircle) = work { val e = together.receiveCircle(x.id, Clock.today(), Clock.now()); Messages.show("The payout is in your account", undo = { together.undoCircle(x.id, e, payout = true) }) }

    /** [before] is what the form or the page showed. What others changed meanwhile stays. */
    fun save(x: Outing, before: Outing = x, done: (Long) -> Unit = {}) = work { val id = share.save(before, x); withContext(Dispatchers.Main) { done(id) } }
    fun delete(x: Outing, done: () -> Unit) = work(done) {
        if (x.spaceId != null) share.forget(SharedOuting.KIND, x.id)
        val photos = together.deleteOuting(x.id); Messages.show("Deleted", undo = { together.restoreOuting(x.copy(spaceId = null), photos) })
    }
    /** A new bill for [people], with the lines of the receipt that was scanned last. The names are filled in afterwards. */
    fun start(people: Int, fromReceipt: Boolean, f: Formatter, done: (Long) -> Unit) = work {
        val last = if (fromReceipt) planning.receiptTexts().first().filter { it.text.isNotBlank() }.maxByOrNull { it.createdAt } else null
        if (fromReceipt && last == null) Messages.show("No scanned receipt was found. Photograph the bill on this page.")
        val s = store.current()
        val names = listOf(f.t("Me")) + List(maxOf(1, people - 1)) { f.t("Person %1", f.digits("${it + 2}")) }
        val empty = Outing(name = last?.merchant?.ifBlank { null } ?: f.t("Shared bill"), date = last?.date ?: s.today, currency = last?.currency ?: s.settings.baseCurrency, people = names.map { OutingPerson(it, uid = app.mizan.budget.data.Uid.new()) }, createdAt = Clock.now())
        val id = together.saveOuting(if (last == null) empty else empty.with(app.mizan.core.parsing.ReceiptParser.parse(last.text.lines(), last.currency, s.today)))
        withContext(Dispatchers.Main) { done(id) }
    }
    fun remove(x: Outing, person: Int) = work {
        val open = x.onlyBy(person)
        share.save(x, x.without(person))
        if (open.isEmpty()) Messages.show("%1 was removed", x.people[person].name, undo = { together.outingNow(x.id)?.let { share.save(it, x) } })
        else Messages.show("%1 was removed. Nobody has these now: %2", x.people[person].name, open.joinToString { x.items[it].name }, undo = { together.outingNow(x.id)?.let { share.save(it, x) } })
    }
    fun pay(x: Outing, p: OutingPayment) = work { together.pay(x, p, Clock.now()); Messages.show("Payment saved", undo = { together.outingNow(x.id)?.let { now -> now.payments.firstOrNull { q -> x.payments.none { it.uid == q.uid } }?.let { together.unpay(now, it) } } }) }
    fun unpay(x: Outing, p: OutingPayment) = work { together.unpay(x, p) }
    fun unpaid(x: Outing, place: Int) = work { together.unpaid(x, place) }

    /** The bill changed after it was written into the ledger. */
    fun rebook(x: Outing, entry: Transaction) = work {
        together.unbook(x, entry.id)
        together.outingNow(x.id)?.let { together.book(it, entry.accountId, entry.splits.firstOrNull { p -> !p.excluded }?.categoryId ?: entry.categoryId, Clock.now()) }
        Messages.show("Your entry matches the bill again")
    }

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

    fun photos(id: Long) = planning.receiptsOfOuting(id)
    fun deletePhoto(r: Receipt) = work { planning.deleteReceipt(r.id); Messages.show("Photo deleted", undo = { planning.saveReceipt(r) }) }

    /** The lines of a paper bill. Reading happens on this phone. The photo stays with the bill, encrypted. */
    fun scan(pages: List<ScanPage>, id: Long, currency: String, found: (ParsedReceipt) -> Unit) = work {
        reading.value = true
        try {
            val r = scanner.read(pages, currency, Clock.today())
            val now = Clock.now()
            planning.saveReceipts(scanner.keep(pages).mapIndexed { i, n -> Receipt(transactionId = null, fileName = n, createdAt = now, page = i, outingId = id) })
            scanner.forget(pages)
            if (r.lines.isEmpty()) throw LedgerException("No items could be read. Take the photo from straight above, or type them.")
            withContext(Dispatchers.Main) { found(r) }
        } catch (e: java.io.IOException) { throw LedgerException("That picture could not be opened.") } finally { reading.value = false }
    }
}

// ---- installments and savings circles

@Composable
fun CommitmentsScreen(s: FinanceState, vm: TogetherViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    var part by remember { mutableStateOf<Installment?>(null) }
    var circle by remember { mutableStateOf<SavingsCircle?>(null) }
    var paying by rememberSaveable { mutableStateOf<Long?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val account = s.activeAccounts.firstOrNull { !it.savings }?.id
    val month = TimeRanges.monthOf(s.today)
    val due = remember(s) { Commitments.dueIn(s.installments, s.circles, Period(CalendarDate.of(2000, 1, 1), month.end), s.context.toBase) }
    val rest = s.installments.sumOf { s.context.toBase(it.accountId, it.plan.remaining) }
    fun pick(x: app.mizan.core.domain.BillPreset?) {
        choosing = false
        account?.let { a -> part = Installment(name = x?.let { f.t(it.name) }.orEmpty(), total = 0, count = 12, paid = 0, every = Recurrence(Frequency.MONTHLY, 1, s.today), accountId = a, categoryId = x?.let { app.mizan.core.domain.BillPresets.categoryFor(it, s.activeCategories) }) } ?: go("accounts")
    }
    val drafts = org.koin.compose.koinInject<app.mizan.budget.data.FormDrafts>()
    fun add() { if (drafts.read("installment:0") != null) pick(null) else choosing = true }
    Screen(t("Installments and circles"), onBack, help = HelpPage.COMMITMENTS, add = AddAction("Add", "add_commitment") { add() }) { inner ->
        ScreenList(inner) {
            if (part == null) item(key = "draft") { app.mizan.budget.ui.DraftCard("installment:0") { pick(null) } }
            if (s.installments.isEmpty() && s.circles.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.CreditScore, t("Nothing here yet"), t("Add what you pay in parts, such as a phone or a car, or a savings circle with friends. Mizan keeps the money aside and reminds you.")) }
            else item(key = "sum") {
                HeroCard {
                    HeroText(t("To pay by the end of this month")); s.shown("commitments", due, s.settings.baseCurrency).let { (v, c) -> BigMoney(v, Modifier.testTag("commitments_due"), currency = c, color = LocalContentColor.current) }
                    if (rest > 0) HeroText(t("Left on all installments: %1", app.mizan.budget.ui.sectionMoney(s, "commitments", rest, s.settings.baseCurrency)))
                }
                Row(Modifier.padding(top = 10.dp)) { app.mizan.budget.ui.ViewCurrency("commitments", s, go) }
            }
            if (s.installments.isNotEmpty()) item(key = "l1") { SectionLabel(t("Installments")) }
            s.installments.forEach { x ->
                item(key = "i${x.id}") {
                    val p = x.agreed
                    val currency = x.foreign?.currency ?: s.account(x.accountId)?.currency ?: s.settings.baseCurrency
                    fun money(v: Long) = s.shown("commitments", v, currency).let { (a, c) -> f.money(a, c) }
                    SectionCard(onClick = { part = x }) {
                        ListRow(x.name, subtitle = if (p.done) t("All paid") else t("Next: %1 on %2", money(p.nextAmount!!), f.date(p.nextDue!!)), leading = { IconTile(Icons.Rounded.CreditScore, 0xFF4B6FA5) }, trailing = {
                            Column(horizontalAlignment = Alignment.End) { Text(money(p.remaining), Modifier.testTag("left_${x.name}"), style = MaterialTheme.typography.titleSmall); Hint(t("left")) }
                        })
                        BudgetBar(p.paid * 10_000L / p.count, null, BudgetLevel.OK)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Hint(t("%1 of %2 paid", f.digits("${p.paid}"), f.digits("${p.count}")) + if (p.overdue(s.today)) " · " + t("late") else "", Modifier.weight(1f))
                            if (!p.done) LinkButton({ paying = x.id }, Modifier.padding(start = 12.dp).testTag("pay_${x.name}")) { Text(t("Pay")) }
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
                            if (!x.received && p.payoutDate <= s.today.plusDays(7)) LinkButton({ vm.receive(x) }, Modifier.padding(start = 12.dp).testTag("receive_${x.name}")) { Text(t("Received")) }
                            if (p.nextDue != null) LinkButton({ vm.pay(x) }, Modifier.padding(start = 12.dp).testTag("pay_${x.name}")) { Text(t("Paid")) }
                        }
                    }
                }
            }
            if (s.installments.isEmpty() && s.circles.isEmpty()) item(key = "presets") { PresetPicker(app.mizan.core.domain.BillPresets.installments, onOwn = { pick(null) }) { pick(it) } }
        }
    }
    if (choosing) FormSheet(t("What do you want to add?"), { choosing = false }) {
        Text(t("An installment plan"), style = MaterialTheme.typography.titleSmall)
        Hint(t("A total paid in a fixed number of parts"))
        PresetPicker(app.mizan.core.domain.BillPresets.installments, onOwn = { pick(null) }) { pick(it) }
        app.mizan.budget.ui.NavRow(t("A savings circle"), Icons.Rounded.Groups, t("Everybody pays in each month, and one after the other gets the pot")) { choosing = false; account?.let { circle = SavingsCircle(name = "", share = 0, members = 10, turn = 1, every = Recurrence(Frequency.MONTHLY, 1, s.today), accountId = it) } ?: go("accounts") }
    }
    paying?.let { id -> s.installments.firstOrNull { it.id == id }?.let { InstallmentPaySheet(it, s, vm) { paying = null } } }
    part?.let { x -> app.mizan.budget.ui.DraftForm("installment:${x.id}") { d -> InstallmentForm(x, s, vm, { d.done { part = null } }) { d.leave { part = null } } } }
    circle?.let { x -> app.mizan.budget.ui.DraftForm("circle:${x.id}") { d -> CircleForm(x, s, vm, { d.done { circle = null } }) { d.leave { circle = null } } } }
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
private fun InstallmentForm(x: Installment, s: FinanceState, vm: TogetherViewModel, onDone: () -> Unit, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable(key = "name") { mutableStateOf(x.name) }
    var total by rememberSaveable(key = "total") { mutableStateOf((x.foreign?.amount ?: x.total).takeIf { it > 0 }) }
    var own by rememberSaveable(key = "own") { mutableStateOf(x.foreign?.currency) }
    var count by rememberSaveable(key = "count") { mutableStateOf("${x.count}") }
    var paid by rememberSaveable(key = "paid") { mutableStateOf("${x.paid}") }
    var frequency by rememberSaveable(key = "frequency") { mutableStateOf(x.every.frequency) }
    var interval by rememberSaveable(key = "interval") { mutableStateOf(x.every.interval) }
    var first by rememberSaveable(stateSaver = app.mizan.budget.ui.DateSaver, key = "first") { mutableStateOf(x.every.anchor) }
    var account by rememberSaveable(key = "account") { mutableStateOf(x.accountId) }
    var category by rememberSaveable(key = "category") { mutableStateOf(x.categoryId) }
    var note by rememberSaveable(key = "note") { mutableStateOf(x.note) }
    var remind by rememberSaveable(key = "remind") { mutableStateOf(x.remind) }
    val n = count.toIntOrNull() ?: 0
    val done = paid.toIntOrNull() ?: 0
    val ok = name.isNotBlank() && (total ?: 0) > 0 && n in 1..600 && done in 0..n
    val here = s.account(account)?.currency ?: s.settings.baseCurrency
    val currency = own ?: here
    FormSheet(if (x.id == 0L) t("Add an installment plan") else t("Edit"), onDismiss, t("Save"), ok, {
        vm.save(x.copy(name = name.trim(), total = own?.let { s.convert(total ?: 0, it, here) } ?: total ?: 0, count = n, paid = done, every = Recurrence(frequency, interval, first), accountId = account, categoryId = category, note = note, remind = remind, foreign = own?.takeIf { it != here }?.let { app.mizan.core.domain.Foreign(total ?: 0, it) }), onDone)
    }, if (x.id == 0L) null else ({ vm.delete(x, onDone) })) {
        TextBox(name, { name = it.take(60) }, t("What you are paying off"), Modifier.testTag("plan_name"))
        AmountBox(total, { total = it }, t("Total price"), currency, Modifier.testTag("plan_total"))
        app.mizan.budget.ui.CurrencyChips(currency, s, here) { own = it.takeIf { c -> c != here } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { CountBox(count, t("Number of payments"), "plan_count", Modifier.weight(1f)) { count = it }; CountBox(paid, t("Already paid"), "plan_paid", Modifier.weight(1f)) { paid = it } }
        if (ok) x.copy(name = "x", total = total!!, count = n, paid = done, every = Recurrence(frequency, interval, first)).plan.let { p -> Hint(t("%1 each time. Left: %2, until %3.", f.money(p.parts.last(), currency), f.money(p.remaining, currency), f.date(p.lastDue))) }
        Rhythm(frequency, interval) { a, b -> frequency = a; interval = b }
        DateBox(t("First payment"), first) { it?.let { d -> first = d } }
        Picker(t("Account"), s.activeAccounts, s.account(account), { it.name }) { a -> a?.let { account = it.id } }
        CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(category), none = t("Uncategorized")) { category = it?.id }
        TextBox(note, { note = it.take(500) }, t("Note for every entry (optional)"), singleLine = false)
        SwitchRow(t("Remind me two days before"), remind) { remind = it }
        if (x.id != 0L) PartPayments(x, s)
        if (x.id != 0L) { Text(t("Contract and papers"), style = MaterialTheme.typography.titleSmall); Files(FileOf.INSTALLMENT, x.id) }
    }
}

@Composable
private fun CircleForm(x: SavingsCircle, s: FinanceState, vm: TogetherViewModel, onDone: () -> Unit, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable(key = "name") { mutableStateOf(x.name) }
    var share by rememberSaveable(key = "share") { mutableStateOf((x.foreign?.amount ?: x.share).takeIf { it > 0 }) }
    var own by rememberSaveable(key = "own") { mutableStateOf(x.foreign?.currency) }
    var members by rememberSaveable(key = "members") { mutableStateOf("${x.members}") }
    var turn by rememberSaveable(key = "turn") { mutableStateOf("${x.turn}") }
    var paid by rememberSaveable(key = "paid") { mutableStateOf("${x.paid}") }
    var received by rememberSaveable(key = "received") { mutableStateOf(x.received) }
    var frequency by rememberSaveable(key = "frequency") { mutableStateOf(x.every.frequency) }
    var interval by rememberSaveable(key = "interval") { mutableStateOf(x.every.interval) }
    var first by rememberSaveable(stateSaver = app.mizan.budget.ui.DateSaver, key = "first") { mutableStateOf(x.every.anchor) }
    var account by rememberSaveable(key = "account") { mutableStateOf(x.accountId) }
    var note by rememberSaveable(key = "note") { mutableStateOf(x.note) }
    var remind by rememberSaveable(key = "remind") { mutableStateOf(x.remind) }
    val m = members.toIntOrNull() ?: 0
    val mine = turn.toIntOrNull() ?: 0
    val done = paid.toIntOrNull() ?: 0
    val ok = name.isNotBlank() && (share ?: 0) > 0 && m in 2..200 && mine in 1..m && done in 0..m
    val here = s.account(account)?.currency ?: s.settings.baseCurrency
    val currency = own ?: here
    FormSheet(if (x.id == 0L) t("Add a savings circle") else t("Edit"), onDismiss, t("Save"), ok, {
        vm.save(x.copy(name = name.trim(), share = own?.let { s.convert(share ?: 0, it, here) } ?: share ?: 0, members = m, turn = mine, paid = done, received = received, every = Recurrence(frequency, interval, first), accountId = account, note = note, remind = remind, foreign = own?.takeIf { it != here }?.let { app.mizan.core.domain.Foreign(share ?: 0, it) }), onDone)
    }, if (x.id == 0L) null else ({ vm.delete(x, onDone) })) {
        TextBox(name, { name = it.take(60) }, t("Name, such as Circle at work"), Modifier.testTag("circle_name"))
        AmountBox(share, { share = it }, t("What each person pays every time"), currency, Modifier.testTag("circle_share"))
        app.mizan.budget.ui.CurrencyChips(currency, s, here) { own = it.takeIf { c -> c != here } }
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
