package app.mizan.budget.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.family.FamilyInvite
import app.mizan.budget.family.QrCode
import app.mizan.budget.family.SupabaseTransport
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BarColumn
import app.mizan.budget.ui.BarSegment
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.RankedBar
import app.mizan.budget.ui.RingChart
import app.mizan.budget.ui.RingSlice
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.StackedBars
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.FamilySpace
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.FamilyBudget
import app.mizan.core.domain.FamilyContribution
import app.mizan.core.domain.FamilyEntry
import app.mizan.core.domain.FamilyGoal
import app.mizan.core.domain.FamilyKind
import app.mizan.core.domain.FamilyMember
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.FamilyReport
import app.mizan.core.math.AlertLevel
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.ContributionMath
import app.mizan.core.math.FamilyAction
import app.mizan.core.math.FamilyRole
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.TimeRanges
import java.io.File
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class FamilyViewModel(private val context: Context, private val family: FamilyRepository, private val vault: ReceiptVault) : MizanViewModel() {
    val space: StateFlow<FamilySpace?> = family.space.keep(null)
    private val busyState = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = busyState.asStateFlow()
    private val shown = MutableStateFlow<FamilyInvite?>(null)
    val invite: StateFlow<FamilyInvite?> = shown.asStateFlow()

    private fun busyWork(after: () -> Unit = {}, block: suspend () -> Unit) = work(after) {
        busyState.value = true
        try { block() } catch (e: java.io.IOException) { throw LedgerException("The sync service could not be reached.") } finally { busyState.value = false }
    }

    fun create(name: String, me: String, currency: String, done: () -> Unit) = busyWork(done) { family.create(name, me, currency) }
    fun demo(f: Formatter, currency: String) = busyWork {
        family.createDemo(f.t("Demo family"), listOf(f.t("Parent one"), f.t("Parent two"), f.t("Child")), currency)
        val today = Clock.today()
        fun entry(kind: FamilyKind, amount: Long, category: String, days: Int, own: Boolean) = mapOf("kind" to kind.name, "amount" to "$amount", "date" to maxOf(today.plusDays(-days), today.withDayClamped(1)).toString(), "category" to f.t(category), "own" to if (own) "1" else "0")
        family.add(FamilyOp.ENTRY, entry(FamilyKind.INCOME, 1_500_000, "Salary", 20, false))
        family.add(FamilyOp.ENTRY, entry(FamilyKind.EXPENSE, 420_000, "Food", 3, true))
        family.add(FamilyOp.ENTRY, entry(FamilyKind.EXPENSE, 90_000, "Transport", 1, false))
        family.add(FamilyOp.BUDGET, mapOf("name" to f.t("Food"), "category" to f.t("Food"), "limit" to "500000", "warn" to "8000", "children" to "1"))
        family.add(FamilyOp.GOAL, mapOf("name" to f.t("Vacation"), "target" to "2000000", "children" to "1"))
    }
    fun actAs(id: String) = work { family.actAs(id) }
    fun leave(done: () -> Unit) = work(done) { family.leave(); Messages.show("You left the family space") }

    fun record(op: FamilyOp, target: String?, fields: Map<String, String>, done: () -> Unit = {}) = work(done) { if (target == null) family.add(op, fields) else family.record(op, target, fields) }
    fun deleteEntry(e: FamilyEntry) = work { family.record(FamilyOp.ENTRY_DELETE, e.id); Messages.show("Deleted") }
    fun deleteContribution(c: FamilyContribution) = work { family.record(FamilyOp.CONTRIBUTION_DELETE, c.id); Messages.show("Deleted") }

    fun invite(role: FamilyRole) = busyWork { shown.value = family.invite(role) }
    fun hideInvite() { shown.value = null }
    fun join(code: String, name: String, done: () -> Unit) = busyWork(done) {
        family.join(FamilyInvite.decode(code) ?: throw LedgerException("This is not a Mizan invitation."), name)
        Messages.show("Request sent. The family opens as soon as the owner's phone has seen it.")
    }
    /** A photo of the QR code on the other phone. */
    fun readQr(uri: Uri, onCode: (String) -> Unit) { var code = ""; work({ onCode(code) }) { code = withContext(Dispatchers.IO) { QrCode.read(vault.load(uri)) } ?: throw LedgerException("No QR code found in that picture.") } }

    fun changeMember(m: FamilyMember, name: String, role: FamilyRole, allowance: Long?, done: () -> Unit) = busyWork(done) { family.changeMember(m.id, name, role, allowance) }
    fun remove(m: FamilyMember) = busyWork { family.removeMember(m.id); Messages.show("%1 no longer has access", m.name) }

    fun sync(quiet: Boolean = false) = busyWork { val ok = family.sync(); if (!quiet) Messages.show(if (ok) "Family is up to date" else "Send a family update file, or connect a sync service.") }
    fun setService(address: String, done: () -> Unit) = busyWork(done) { family.setService(address); if (address.isNotEmpty()) family.sync() }

    /** Writes the encrypted update into the cache and hands it to any app the person picks. */
    fun sendUpdate(title: String) = busyWork {
        val file = withContext(Dispatchers.IO) { File(File(context.cacheDir, "capture").apply { mkdirs() }, "family.mizan").also { f -> f.outputStream().use { family.exportTo(it) } } }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    fun openUpdate(uri: Uri) = busyWork {
        val n = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { family.importFrom(it) } } ?: throw LedgerException("That file could not be read. Try again, or choose another file.")
        Messages.show("New from the family: %1", "$n")
    }
}

private fun roleName(r: FamilyRole) = when (r) { FamilyRole.OWNER -> "Owner"; FamilyRole.ADULT -> "Adult"; FamilyRole.CHILD -> "Child" }
private fun AlertLevel.bar() = when (this) { AlertLevel.NONE -> BudgetLevel.OK; AlertLevel.WARNING -> BudgetLevel.WARNING; AlertLevel.OVER -> BudgetLevel.OVER }

@Composable
fun FamilyScreen(s: FinanceState, vm: FamilyViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val space by vm.space.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val x = space
    if (x == null) return Welcome(s, vm, busy, onBack)
    LaunchedEffect(x.id, x.online) { if (x.online) vm.sync(quiet = true) }
    Dashboard(x, s, vm, busy, onBack, go)
}

@Composable
private fun Welcome(s: FinanceState, vm: FamilyViewModel, busy: Boolean, onBack: () -> Unit) {
    val f = fmt
    var creating by rememberSaveable { mutableStateOf(false) }
    var joining by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    /** What was copied from a chat. Android only lets the app in front read it, and here somebody tapped for it. */
    fun paste() {
        val copied = context.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
        if (FamilyInvite.decode(copied) == null) Messages.show("There is no invitation in what you copied. Copy the whole text and try again.") else { code = copied; joining = true }
    }
    Screen(t("Family budget"), onBack, help = HelpPage.FAMILY) { inner ->
        ScreenList(inner) {
            item { EmptyState(Icons.Rounded.Groups, t("One household, private wallets"), t("Share only what you choose. Your own accounts, budgets and entries stay on this phone and are never part of the family space.")) }
            item { SectionCard { Button({ creating = true }, Modifier.fillMaxWidth().testTag("family_create"), enabled = !busy) { Text(t("Start a family")) }; VSpace(8.dp); OutlinedButton({ paste() }, Modifier.fillMaxWidth().testTag("paste_invite_first"), enabled = !busy) { Icon(Icons.Rounded.ContentPaste, null, Modifier.padding(end = 8.dp)); Text(t("Paste invite code")) }; VSpace(8.dp); OutlinedButton({ joining = true }, Modifier.fillMaxWidth(), enabled = !busy) { Text(t("Join with an invitation")) } } }
            item { SectionCard { CardTitle(t("Try it first")); Hint(t("Opens a pretend family with two parents and a child on this phone. You can look at it through everyone's eyes.")); VSpace(8.dp); OutlinedButton({ vm.demo(f, s.settings.baseCurrency) }, Modifier.testTag("family_demo"), enabled = !busy) { Text(t("Open the demo family")) } } }
        }
    }
    if (creating) {
        var name by rememberSaveable { mutableStateOf("") }
        var me by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Start a family"), { creating = false }, t("Start"), name.isNotBlank() && me.isNotBlank() && !busy, { vm.create(name, me, s.settings.baseCurrency) { creating = false } }) {
            TextBox(name, { name = it }, t("Family name"))
            TextBox(me, { me = it }, t("Your name in the family"))
            Hint(t("You become the owner. The shared currency is %1.", s.settings.baseCurrency))
        }
    }
    if (joining) {
        var me by rememberSaveable { mutableStateOf("") }
        val photo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { vm.readQr(it) { c -> code = c } } }
        FormSheet(t("Join with an invitation"), { joining = false }, t("Join"), code.isNotBlank() && me.isNotBlank() && !busy, { vm.join(code, me) { joining = false } }) {
            TextBox(code, { code = it }, t("Invitation text"), singleLine = false)
            OutlinedButton({ paste() }, Modifier.testTag("paste_invite")) { Text(t("Paste invite code")) }
            OutlinedButton({ photo.launch("image/*") }) { Text(t("Read a QR code from a picture")) }
            FamilyInvite.decode(code)?.let { Hint(t("Invitation to %1", it.name)) }
            TextBox(me, { me = it }, t("Your name in the family"))
        }
    }
}

@Composable
private fun Dashboard(x: FamilySpace, s: FinanceState, vm: FamilyViewModel, busy: Boolean, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val context = LocalContext.current
    var month by rememberSaveable { mutableStateOf(s.today.withDayClamped(1).epochDay) }
    val period = TimeRanges.monthOf(CalendarDate(month))
    val r = remember(x.state, month) { FamilyReport(x.state, period) }
    val currency = x.state.currency
    fun can(a: FamilyAction, own: Boolean = false) = FamilyRepository.can(x.role, a, own)
    fun name(id: String) = x.state.members[id]?.name ?: "?"
    var adding by remember { mutableStateOf<FamilyKind?>(null) }
    var contributing by remember { mutableStateOf<FamilyGoal?>(null) }
    var pooling by rememberSaveable { mutableStateOf(false) }
    var budget by remember { mutableStateOf<FamilyBudget?>(null) }
    var goal by remember { mutableStateOf<FamilyGoal?>(null) }
    var split by rememberSaveable { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::openUpdate) }

    Screen(
        x.state.name.ifEmpty { t("Family budget") }, onBack, help = HelpPage.FAMILY,
        actions = {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else if (x.online) IconButton({ vm.sync() }) { Icon(Icons.Rounded.Sync, t("Sync now")) }
            IconButton({ go("family/entries") }) { Icon(Icons.Rounded.List, t("Family entries")) }
            IconButton({ go("family/members") }, Modifier.testTag("family_members")) { Icon(Icons.Rounded.Groups, t("Members")) }
        },
    ) { inner ->
        ScreenList(inner) {
            if (x.demo) item(key = "demo") { SectionCard { CardTitle(t("Demo family")); Hint(t("Look at it as:")); ChoiceChips(x.state.active, x.state.members[x.myId], { "${it.name} · ${f.t(roleName(it.role))}" }) { vm.actAs(it.id) } } }
            if (x.role == null) { item { SectionCard { CardTitle(t("Waiting for the owner")); Hint(if (x.online) t("Your request is on its way. The owner's phone lets you in the next time it syncs.") else t("Send the family update file to the owner, then open the one you get back.")); FileButtons(vm, busy) { open.launch(arrayOf("*/*")) } } }; return@ScreenList }
            item(key = "month") { ChoiceChips((0..11).map { TimeRanges.monthOf(s.today.withDayClamped(1).plusMonths(-it)).start.epochDay }, month, { f.month(CalendarDate(it)) }) { month = it } }
            item(key = "totals") {
                SectionCard {
                    if (can(FamilyAction.VIEW_REPORTS)) {
                        Text(t("In the family pot"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BigMoney(r.pool, currency = currency, color = if (r.pool < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
                        ListRow(t("Family income"), trailing = { Text(f.money(r.income, currency), color = moneyColors.income) })
                        ListRow(t("Family expenses"), trailing = { Text(f.money(r.expenses, currency)) })
                        ListRow(t("Contributed"), trailing = { Text(f.money(r.contributed.values.sum(), currency)) })
                    } else {
                        val allowance = x.state.members[x.myId]?.allowance
                        Text(if (allowance != null) t("Left of your allowance") else t("Your spending"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BigMoney(if (allowance != null) allowance - r.expenses else r.expenses, currency = currency, color = if (allowance != null && r.expenses > allowance) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
                        if (allowance != null) Hint(t("%1 of %2", f.money(r.expenses, currency), f.money(allowance, currency)))
                    }
                    VSpace(8.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (can(FamilyAction.ADD_EXPENSE)) Button({ adding = FamilyKind.EXPENSE }, Modifier.testTag("family_expense")) { Text(t("Expense")) }
                        if (can(FamilyAction.ADD_INCOME)) OutlinedButton({ adding = FamilyKind.INCOME }) { Text(t("Income")) }
                        if (can(FamilyAction.CONTRIBUTE)) OutlinedButton({ pooling = true }) { Text(t("Contribute")) }
                    }
                }
            }
            if (r.budgets.isNotEmpty() || can(FamilyAction.EDIT_BUDGET)) item(key = "budgets") {
                SectionCard {
                    CardTitle(t("Monthly budgets"), action = if (can(FamilyAction.EDIT_BUDGET)) t("Add") else null) { budget = FamilyBudget("", "", "", 0, 8_000) }
                    r.budgets.forEach { b ->
                        ListRow(b.budget.name, subtitle = (if (b.budget.category.isEmpty()) t("All family spending") else f.t(b.budget.category)).takeIf { it != b.budget.name }, onClick = if (can(FamilyAction.EDIT_BUDGET)) ({ budget = b.budget }) else null, trailing = {
                            Text(if (b.remaining >= 0) t("%1 left", f.money(b.remaining, currency)) else t("%1 over", f.money(-b.remaining, currency)), style = MaterialTheme.typography.titleSmall, color = when (b.level) { AlertLevel.OVER -> moneyColors.expense; AlertLevel.WARNING -> moneyColors.warning; AlertLevel.NONE -> MaterialTheme.colorScheme.onSurface })
                        })
                        BudgetBar(MoneyMath.ratioBps(b.spent, b.budget.limit) ?: 0, null, b.level.bar())
                    }
                    if (r.budgets.isEmpty()) Hint(t("A budget here warns everyone who may see it."))
                }
            }
            if (can(FamilyAction.VIEW_REPORTS)) item(key = "contributions") {
                SectionCard {
                    CardTitle(t("Who contributed"), action = if (can(FamilyAction.SET_TARGETS)) t("Agree on shares") else null) { split = true }
                    val max = r.shares.maxOfOrNull { maxOf(it.amount, it.target ?: 0) } ?: 0
                    val ever = r.contributedIn(null)
                    r.shares.forEachIndexed { i, c ->
                        val difference = c.difference
                        RankedBar(name(c.memberId), f.money(c.amount, currency), f.percent(c.shareBps) + " · " + t("all time %1", f.money(ever[c.memberId] ?: 0, currency)), c.amount, max, chartColor(0, i)) {}
                        if (difference != null && c.target != 0L) Hint(if (difference >= 0) t("Agreed %1, %2 more than that", f.money(c.target!!, currency), f.money(difference, currency)) else t("Agreed %1, %2 to go", f.money(c.target!!, currency), f.money(-difference, currency)))
                    }
                    if (r.contributed.values.all { it == 0L }) Hint(t("Nothing was contributed in this month."))
                }
            }
            if (r.goals.isNotEmpty() || can(FamilyAction.EDIT_GOAL)) item(key = "goals") {
                SectionCard {
                    CardTitle(t("Shared goals"), action = if (can(FamilyAction.EDIT_GOAL)) t("Add") else null) { goal = FamilyGoal("", "", 0) }
                    r.goals.forEach { g ->
                        ListRow(g.goal.name, subtitle = t("%1 of %2", f.money(g.saved, currency), f.money(g.goal.target, currency)) + (g.goal.due?.let { " · " + f.date(it) } ?: ""), onClick = if (can(FamilyAction.EDIT_GOAL)) ({ goal = g.goal }) else null, trailing = { if (can(FamilyAction.CONTRIBUTE)) TextButton({ contributing = g.goal }) { Text(t("Add money")) } })
                        BudgetBar(MoneyMath.ratioBps(g.saved, g.goal.target) ?: 0, null, BudgetLevel.OK)
                        if (g.byMember.isNotEmpty()) Hint(g.byMember.entries.sortedByDescending { it.value }.joinToString(" · ") { (m, v) -> name(m) + " " + f.money(v, currency) })
                    }
                }
            }
            if (can(FamilyAction.VIEW_REPORTS) && r.expenses > 0) {
                item(key = "where") {
                    SectionCard {
                        CardTitle(t("Where the family's money goes"))
                        var chosen by rememberSaveable { mutableStateOf<String?>(null) }
                        val other = t("Uncategorized")
                        val slices = r.byCategory.mapIndexed { i, (c, v) -> RingSlice(i.toLong(), if (c.isEmpty()) other else f.t(c), v, chartColor(0, i)) }.toImmutableList()
                        Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) { RingChart(slices, onTap = { slice -> chosen = r.byCategory[slice.key!!.toInt()].first }) { Text(f.compact(r.expenses, currency), style = MaterialTheme.typography.titleMedium) } }
                        val max = r.byCategory.first().second
                        r.byCategory.forEachIndexed { i, (c, v) ->
                            RankedBar(if (c.isEmpty()) other else f.t(c), f.money(v, currency), f.percent(MoneyMath.ratioBps(v, r.expenses) ?: 0), v, max, chartColor(0, i)) { chosen = if (chosen == c) null else c }
                            if (chosen == c) r.bySubcategory(c).forEach { (sub, amount) -> ListRow(if (sub.isEmpty()) t("Without subcategory") else f.t(sub), trailing = { Text(f.money(amount, currency)) }) }
                        }
                        VSpace(8.dp)
                        Text(t("Paid by"), style = MaterialTheme.typography.titleSmall)
                        r.byMember.forEachIndexed { i, (m, v) -> RankedBar(name(m), f.money(v, currency), null, v, r.byMember.first().second, chartColor(0, i)) {} }
                    }
                }
                item(key = "trend") {
                    SectionCard {
                        CardTitle(t("Last 6 months"))
                        val months = (5 downTo 0).map { TimeRanges.monthOf(CalendarDate(month).plusMonths(-it)) }
                        val color = MaterialTheme.colorScheme.primary
                        StackedBars(months.map { p -> val spent = FamilyReport(x.state, p).expenses; BarColumn(f.monthShort(p.start.month), listOf(BarSegment(p.start.epochDay, spent, color)), f.t("%1: %2", f.month(p.start), f.money(spent, currency))) }.toImmutableList(), onTap = { i, _ -> month = months[i].start.epochDay })
                    }
                }
            }
            if (!x.demo) item(key = "sync") {
                SectionCard {
                    CardTitle(t("Keeping phones in step"))
                    Hint(if (x.online) t("Encrypted sync is on. The service only sees scrambled packets.") else t("Send an update file through any messenger. It is encrypted, so only your family can read it."))
                    if (x.lastSync > 0) Hint(t("Last exchange: %1", java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(x.lastSync))))
                    if (x.waiting > 0) Hint(t("Not sent yet: %1", f.digits("${x.waiting}")))
                    if (!x.online) FileButtons(vm, busy) { open.launch(arrayOf("*/*")) }
                }
            }
        }
    }
    adding?.let { EntryForm(x, s, vm, it, null) { adding = null } }
    if (pooling) ContributionForm(x, vm, null) { pooling = false }
    contributing?.let { g -> ContributionForm(x, vm, g) { contributing = null } }
    budget?.let { b -> FamilyBudgetForm(b, x, s, vm) { budget = null } }
    goal?.let { g -> FamilyGoalForm(g, x, vm) { goal = null } }
    if (split) SplitForm(x, vm) { split = false }
}

@Composable
private fun FileButtons(vm: FamilyViewModel, busy: Boolean, onOpen: () -> Unit) {
    val title = t("Family update")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ vm.sendUpdate(title) }, enabled = !busy) { Text(t("Send update")) }
        OutlinedButton(onOpen, enabled = !busy) { Text(t("Open update")) }
    }
}

@Composable
private fun EntryForm(x: FamilySpace, s: FinanceState, vm: FamilyViewModel, kind: FamilyKind, old: FamilyEntry?, onDismiss: () -> Unit) {
    val f = fmt
    var amount by rememberSaveable { mutableStateOf(old?.amount) }
    var category by rememberSaveable { mutableStateOf(old?.category.orEmpty()) }
    var sub by rememberSaveable { mutableStateOf(old?.subcategory.orEmpty()) }
    var title by rememberSaveable { mutableStateOf(old?.title.orEmpty()) }
    var date by remember { mutableStateOf(old?.date ?: s.today) }
    var paidBy by rememberSaveable { mutableStateOf(old?.paidBy ?: x.myId) }
    var own by rememberSaveable { mutableStateOf(old?.ownMoney ?: false) }
    var child by rememberSaveable { mutableStateOf(old?.childId) }
    val categories = s.activeCategories.filter { it.kind == if (kind == FamilyKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE }
    val isChild = x.role == FamilyRole.CHILD
    val children = x.state.active.filter { it.role == FamilyRole.CHILD }
    val done = {
        vm.record(
            FamilyOp.ENTRY, old?.id,
            buildMap { put("kind", kind.name); put("amount", "${amount ?: 0}"); put("date", date.toString()); put("category", category); put("subcategory", sub); put("title", title); put("paidBy", if (isChild) x.myId else paidBy); put("own", if (own) "1" else "0"); child?.takeIf { !isChild }?.let { put("child", it) } },
            onDismiss,
        )
    }
    FormSheet(if (kind == FamilyKind.INCOME) t("Family income") else t("Family expense"), onDismiss, t("Save"), (amount ?: 0) > 0, done) {
        AmountBox(amount, { amount = it }, t("Amount"), x.state.currency, Modifier.testTag("family_amount"))
        Picker(t("Category"), categories.filter { it.parentId == null }, categories.firstOrNull { it.parentId == null && it.name == category }, { f.t(it.name) }, none = category.ifEmpty { t("Uncategorized") }) { category = it?.name.orEmpty(); sub = "" }
        val parent = categories.firstOrNull { it.parentId == null && it.name == category }?.id
        val subs = categories.filter { it.parentId != null && it.parentId == parent }
        if (subs.isNotEmpty()) Picker(t("Subcategory"), subs, subs.firstOrNull { it.name == sub }, { f.t(it.name) }, none = sub.ifEmpty { t("None") }) { sub = it?.name.orEmpty() }
        TextBox(title, { title = it }, t("What was it?"))
        DateBox(t("Date"), date) { it?.let { d -> date = d } }
        if (!isChild) {
            Picker(if (kind == FamilyKind.INCOME) t("Earned by") else t("Paid by"), x.state.active, x.state.members[paidBy], { it.name }) { it?.let { m -> paidBy = m.id } }
            if (kind == FamilyKind.EXPENSE) {
                SwitchRow(t("Paid with own money"), own, t("Counts as a contribution. Otherwise it comes out of the family pot.")) { own = it }
                if (children.isNotEmpty()) Picker(t("From a child's allowance"), children, x.state.members[child], { it.name }, none = t("No")) { child = it?.id }
            }
        }
    }
}

@Composable
private fun ContributionForm(x: FamilySpace, vm: FamilyViewModel, goal: FamilyGoal?, onDismiss: () -> Unit) {
    var amount by rememberSaveable { mutableStateOf<Long?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var by by rememberSaveable { mutableStateOf(x.myId) }
    FormSheet(if (goal != null) t("Add to %1", goal.name) else t("Contribute to the pot"), onDismiss, t("Save"), (amount ?: 0) > 0, { vm.record(FamilyOp.CONTRIBUTION, null, buildMap { put("amount", "${amount ?: 0}"); put("date", Clock.today().toString()); put("note", note); put("paidBy", by); goal?.let { put("goal", it.id) } }, onDismiss) }) {
        AmountBox(amount, { amount = it }, t("Amount"), x.state.currency)
        Picker(t("From"), x.state.active.filter { it.role != FamilyRole.CHILD }, x.state.members[by], { it.name }) { it?.let { m -> by = m.id } }
        TextBox(note, { note = it }, t("Note"))
        Hint(t("This is noted in the family space only. Your own accounts do not change."))
    }
}

@Composable
private fun FamilyBudgetForm(b: FamilyBudget, x: FamilySpace, s: FinanceState, vm: FamilyViewModel, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable { mutableStateOf(b.name) }
    var category by rememberSaveable { mutableStateOf(b.category) }
    var limit by rememberSaveable { mutableStateOf<Long?>(b.limit) }
    var warn by rememberSaveable { mutableStateOf(b.warnBps) }
    var children by rememberSaveable { mutableStateOf(b.childVisible) }
    val auto = if (category.isEmpty()) t("All family spending") else f.t(category)
    val names = (s.activeCategories.filter { it.kind == CategoryKind.EXPENSE }.map { it.name } + x.state.entries.map { it.category }).filter { it.isNotEmpty() }.distinct()
    FormSheet(if (b.id.isEmpty()) t("Add budget") else t("Edit budget"), onDismiss, t("Save"), (limit ?: 0) > 0, { vm.record(FamilyOp.BUDGET, b.id.ifEmpty { null }, mapOf("name" to name.ifBlank { auto }, "category" to category, "limit" to "${limit ?: 0}", "warn" to "$warn", "children" to if (children) "1" else "0"), onDismiss) }, if (b.id.isEmpty()) null else ({ vm.record(FamilyOp.BUDGET_DELETE, b.id, emptyMap(), onDismiss) })) {
        AmountBox(limit, { limit = it }, t("Limit per month"), x.state.currency)
        Picker(t("Category"), names, category.ifEmpty { null }, { f.t(it) }, none = t("All family spending")) { category = it.orEmpty() }
        TextBox(name, { name = it }, t("Name (optional)"))
        Text(t("Warn the family at"), style = MaterialTheme.typography.titleSmall)
        ChoiceChips(listOf(7_500L, 8_000L, 9_000L), warn, { f.percent(it) }) { warn = it }
        SwitchRow(t("Children may see it"), children) { children = it }
    }
}

@Composable
private fun FamilyGoalForm(g: FamilyGoal, x: FamilySpace, vm: FamilyViewModel, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(g.name) }
    var target by rememberSaveable { mutableStateOf<Long?>(g.target) }
    var due by remember { mutableStateOf(g.due) }
    var children by rememberSaveable { mutableStateOf(g.childVisible) }
    FormSheet(if (g.id.isEmpty()) t("Add goal") else t("Edit goal"), onDismiss, t("Save"), name.isNotBlank() && (target ?: 0) > 0, { vm.record(FamilyOp.GOAL, g.id.ifEmpty { null }, buildMap { put("name", name); put("target", "${target ?: 0}"); put("due", due?.toString().orEmpty()); put("children", if (children) "1" else "0") }, onDismiss) }, if (g.id.isEmpty()) null else ({ vm.record(FamilyOp.GOAL_DELETE, g.id, emptyMap(), onDismiss) })) {
        TextBox(name, { name = it }, t("Name"))
        AmountBox(target, { target = it }, t("Target"), x.state.currency)
        DateBox(t("Due date (optional)"), due, clearable = true) { due = it }
        SwitchRow(t("Children may see it"), children, t("They also see who put money into it")) { children = it }
    }
}

@Composable
private fun SplitForm(x: FamilySpace, vm: FamilyViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val adults = x.state.active.filter { it.role != FamilyRole.CHILD }
    var way by rememberSaveable { mutableStateOf(if (x.state.split.isEmpty()) 0 else 1) }
    val incomes = remember { androidx.compose.runtime.mutableStateMapOf<String, Long>() }
    val split = when (way) { 1 -> ContributionMath.equal(adults.map { it.id }); 2 -> ContributionMath.byIncome(adults.associate { it.id to (incomes[it.id] ?: 0) }); else -> emptyMap() }
    FormSheet(t("Agree on shares"), onDismiss, t("Save"), true, { vm.record(FamilyOp.TARGETS, "split", mapOf("split" to split.entries.joinToString(",") { "${it.key}:${it.value}" }), onDismiss) }) {
        ChoiceChips(listOf(0, 1, 2), way, { f.t(when (it) { 0 -> "No agreement"; 1 -> "Equal parts"; else -> "By income" }) }) { way = it }
        if (way == 2) { Hint(t("The incomes are used for this calculation only. The family sees the percentages, not the amounts.")); adults.forEach { m -> AmountBox(incomes[m.id], { incomes[m.id] = maxOf(0, it ?: 0) }, m.name, x.state.currency) } }
        split.forEach { (id, bps) -> ListRow(x.state.members[id]?.name.orEmpty(), trailing = { Text(f.percent(bps), style = MaterialTheme.typography.titleSmall) }) }
    }
}

@Composable
fun FamilyMembersScreen(vm: FamilyViewModel, onBack: () -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val space by vm.space.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val invite by vm.invite.collectAsStateWithLifecycle()
    val x = space
    var editing by remember { mutableStateOf<FamilyMember?>(null) }
    var removing by remember { mutableStateOf<FamilyMember?>(null) }
    var service by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var role by rememberSaveable { mutableStateOf(FamilyRole.ADULT) }
    val owner = x?.role == FamilyRole.OWNER
    Screen(t("Members"), onBack, help = HelpPage.FAMILY) { inner ->
        if (x != null) ScreenList(inner) {
            item { SectionCard { x.state.active.forEach { m -> ListRow(m.name + if (m.id == x.myId) " (" + t("you") + ")" else "", subtitle = f.t(roleName(m.role)) + (m.allowance?.let { " · " + f.t("allowance %1", f.money(it, x.state.currency)) } ?: ""), onClick = if (owner && m.role != FamilyRole.OWNER) ({ editing = m }) else null) } } }
            item { SectionCard { CardTitle(t("Who may do what")); Hint(t("Owner: everything, including members, budgets and goals.")); Hint(t("Adult: shared entries, contributions, reports and shopping lists.")); Hint(t("Child: own allowance spending, ticking shopping lists, and only the budgets and goals opened to children.")) } }
            if (owner && !x.demo) {
                item {
                    SectionCard {
                        CardTitle(t("Invite someone"))
                        VSpace(8.dp)
                        ChoiceChips(listOf(FamilyRole.ADULT, FamilyRole.CHILD), role, { f.t(roleName(it)) }) { role = it }
                        VSpace(8.dp)
                        Button({ vm.invite(role) }, enabled = !busy) { Text(t("Create invitation")) }
                        Hint(t("It works once and runs out after 3 days."))
                    }
                }
                item { SectionCard(onClick = { service = true }) { CardTitle(t("Automatic sync")); Hint(if (x.online) t("Connected to your own Supabase project.") else t("Optional and free: connect a Supabase project of your own. Everything is encrypted before it leaves the phone.")) } }
            }
            item { TextButton({ leaving = true }) { Text(if (x.demo) t("Close the demo family") else t("Leave the family"), color = MaterialTheme.colorScheme.error) } }
        }
    }
    invite?.let { i ->
        val code = remember(i) { i.encode() }
        val image by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, code) { value = withContext(Dispatchers.Default) { QrCode.draw(code).asImageBitmap() } }
        FormSheet(t("Invitation"), vm::hideInvite, t("Share as text"), true, { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code), null)) }) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { image?.let { Image(it, t("QR code of the invitation"), Modifier.size(260.dp)) } ?: VSpace(260.dp) }
            Hint(t("Only give this to the person you are inviting. Whoever has it can join."))
        }
    }
    editing?.let { m ->
        var name by rememberSaveable { mutableStateOf(m.name) }
        var next by rememberSaveable { mutableStateOf(m.role) }
        var allowance by rememberSaveable { mutableStateOf(m.allowance) }
        FormSheet(m.name, { editing = null }, t("Save"), name.isNotBlank() && !busy, { vm.changeMember(m, name, next, if (next == FamilyRole.CHILD) allowance?.takeIf { it > 0 } else null) { editing = null } }, { removing = m; editing = null }) {
            TextBox(name, { name = it }, t("Name"))
            ChoiceChips(listOf(FamilyRole.ADULT, FamilyRole.CHILD), next, { f.t(roleName(it)) }) { next = it }
            if (next == FamilyRole.CHILD && x != null) AmountBox(allowance, { allowance = it }, t("Monthly allowance"), x.state.currency)
        }
    }
    removing?.let { m -> ConfirmDialog(t("Remove %1?", m.name), t("What was shared before stays on their phone. The family gets new keys, so nothing written from now on can be read there."), t("Remove"), { removing = null }, danger = true) { vm.remove(m) } }
    if (leaving) ConfirmDialog(t("Leave the family?"), t("The family space is removed from this phone. Your own entries stay."), t("Leave"), { leaving = false }, danger = true) { vm.leave(onBack) }
    if (service && x != null) {
        var url by rememberSaveable { mutableStateOf("") }
        var key by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Automatic sync"), { service = false }, t("Connect"), url.isNotBlank() && key.isNotBlank() && !busy, { vm.setService(SupabaseTransport.address(url, key)) { service = false } }, if (x.online) ({ vm.setService("") { service = false } }) else null) {
            Hint(t("Create a free project at supabase.com, run the file supabase.sql from Mizan's page there once, turn on anonymous sign-ins, and copy the project address and the public key here."))
            TextBox(url, { url = it }, t("Project address (https://…)"), keyboard = androidx.compose.ui.text.input.KeyboardType.Uri)
            TextBox(key, { key = it }, t("Public (anon) key"))
            Hint(t("Invitations made from now on carry this address, so nobody else has to set it up."))
        }
    }
}

@Composable
fun FamilyEntriesScreen(vm: FamilyViewModel, onBack: () -> Unit) {
    val f = fmt
    val space by vm.space.collectAsStateWithLifecycle()
    val x = space
    Screen(t("Family entries"), onBack, help = HelpPage.FAMILY) { inner ->
        if (x != null) ScreenList(inner) {
            if (x.state.entries.isEmpty() && x.state.contributions.isEmpty()) item { EmptyState(Icons.Rounded.Add, t("Nothing here yet"), t("Shared expenses and contributions appear here.")) }
            items(x.state.entries.size, key = { x.state.entries[it].id }) { i ->
                val e = x.state.entries[i]
                ListRow(e.title.ifEmpty { f.t(e.category.ifEmpty { "Uncategorized" }) }, subtitle = listOfNotNull(f.date(e.date), x.state.members[e.paidBy]?.name, e.childId?.let { x.state.members[it]?.name }).distinct().joinToString(" · "), trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.money(if (e.kind == FamilyKind.INCOME) e.amount else -e.amount, x.state.currency, signed = true), color = if (e.kind == FamilyKind.INCOME) moneyColors.income else MaterialTheme.colorScheme.onSurface)
                        if (FamilyRepository.can(x.role, FamilyAction.DELETE_ENTRY, e.author == x.myId)) TextButton({ vm.deleteEntry(e) }) { Text(t("Delete")) }
                    }
                })
            }
            items(x.state.contributions.size, key = { "c" + x.state.contributions[it].id }) { i ->
                val c = x.state.contributions[i]
                ListRow(t("Contribution from %1", x.state.members[c.memberId]?.name.orEmpty()), subtitle = listOfNotNull(f.date(c.date), x.state.goals.firstOrNull { it.id == c.goalId }?.name, c.note.ifBlank { null }).joinToString(" · "), trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.money(c.amount, x.state.currency))
                        if (FamilyRepository.can(x.role, FamilyAction.DELETE_CONTRIBUTION, c.author == x.myId)) TextButton({ vm.deleteContribution(c) }) { Text(t("Delete")) }
                    }
                })
            }
        }
    }
}
