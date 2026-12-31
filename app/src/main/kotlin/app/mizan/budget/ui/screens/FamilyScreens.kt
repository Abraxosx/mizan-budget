package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.foundation.selection.selectable
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.FinanceState
import app.mizan.budget.family.FamilySync
import app.mizan.budget.family.QrCode
import app.mizan.budget.family.QrReader
import app.mizan.budget.family.QrScanScreen
import app.mizan.budget.family.SyncStatus
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BarColumn
import app.mizan.budget.ui.BarSegment
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.CurrencyPicker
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
import app.mizan.core.data.FamilyAccess
import app.mizan.core.data.FamilyHead
import app.mizan.core.data.FamilySpace
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Chore
import app.mizan.core.domain.Kids
import app.mizan.core.domain.KidRules
import app.mizan.core.domain.FamilyBudget
import app.mizan.core.domain.FamilyContribution
import app.mizan.core.domain.FamilyEntry
import app.mizan.core.domain.FamilyGoal
import app.mizan.core.domain.FamilyKind
import app.mizan.core.domain.FamilyLink
import app.mizan.core.domain.FamilyMember
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.FamilyReport
import app.mizan.core.math.AlertLevel
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.ContributionMath
import app.mizan.core.math.Currencies
import app.mizan.core.math.FamilyAction
import app.mizan.core.math.FamilyRole
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.TimeRanges
import com.google.mlkit.vision.common.InputImage
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The page with the code: it is being made, it is there, or a sentence says why not. */
data class InvitePage(val role: FamilyRole = FamilyRole.ADULT, val link: FamilyLink? = null, val problem: String? = null, val joined: String? = null)

class FamilyViewModel(private val context: Context, private val family: FamilyRepository, private val sync: FamilySync) : MizanViewModel() {
    val families: StateFlow<List<FamilyHead>> = family.families.keep(emptyList())
    /** What the line of the open family says. */
    val status: StateFlow<SyncStatus> = kotlinx.coroutines.flow.combine(sync.statuses, family.families) { m, l -> l.firstOrNull { it.open }?.let { m[it.id] } ?: SyncStatus.Unknown }.keep(SyncStatus.Unknown)
    fun open(id: String) = work { hideInvite(); family.open(id); sync.now() }
    fun look(name: String, currency: String, color: Int, icon: String, done: () -> Unit) = work(done) { family.record(FamilyOp.FAMILY, "family", mapOf("name" to name.trim(), "currency" to currency)); family.record(FamilyOp.FAMILY, "family", mapOf("color" to "$color", "icon" to icon)) }
    /** An invitation that was tapped in another app and waits for an answer. */
    val arrived: StateFlow<String?> = family.arrived.asStateFlow()
    fun forgetArrived() { family.arrived.value = null }
    val space: StateFlow<FamilySpace?> = family.space.keep(null)
    private val busyState = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = busyState.asStateFlow()
    private val shown = MutableStateFlow<InvitePage?>(null)
    val invite: StateFlow<InvitePage?> = shown.asStateFlow()

    private fun busyWork(after: () -> Unit = {}, block: suspend () -> Unit) = work(after) {
        busyState.value = true
        try { block() } catch (e: java.io.IOException) { throw LedgerException("This needs an internet connection. Connect and try again.") } finally { busyState.value = false }
    }

    /** One tap: the family is there, and the code for the next member opens by itself. */
    fun create(name: String, me: String, currency: String, color: Int, icon: String, done: () -> Unit) = busyWork(done) { family.create(name, me, currency, color, icon); invite(FamilyRole.ADULT) }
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
    fun leave(done: () -> Unit) = busyWork(done) { family.leave(); Messages.show("You left the family space") }

    fun record(op: FamilyOp, target: String?, fields: Map<String, String>, done: () -> Unit = {}) = work(done) { if (target == null) family.add(op, fields) else family.record(op, target, fields) }
    fun chore(child: String, name: String, reward: Long, done: () -> Unit) = busyWork(done) { family.forKid(app.mizan.budget.data.Uid.new(), Kids.chore(child, name, reward)) }
    fun tickChore(c: Chore) = work { family.record(FamilyOp.TICK, c.id, mapOf("checked" to if (c.done) "0" else "1")) }
    /** Paid, and ready for the next time. */
    fun payChore(c: Chore) = work { family.forKid(app.mizan.budget.data.Uid.new(), Kids.reward(c.childId, c.name, c.reward, app.mizan.budget.data.Clock.today())); family.forKid(c.id, Kids.chore(c.childId, c.name, c.reward)); Messages.show("Paid") }
    fun dropChore(c: Chore) = work { family.record(FamilyOp.ITEM_DELETE, c.id); Messages.show("Deleted", undo = { family.forKid(c.id, Kids.chore(c.childId, c.name, c.reward, c.done)) }) }
    fun kidRules(child: String, r: KidRules) = work { Kids.rules(child, r).let { (id, f) -> family.forKid(id, f) } }
    fun match(child: String, amount: Long, goal: String?) = work { family.add(FamilyOp.CONTRIBUTION, buildMap { put("amount", "$amount"); put("date", "${app.mizan.budget.data.Clock.today()}"); goal?.let { put("goal", it) }; put("note", Kids.matched(child)) }); Messages.show("Saved") }
    fun deleteEntry(e: FamilyEntry) = work { family.record(FamilyOp.ENTRY_DELETE, e.id); Messages.show("Deleted") }
    fun deleteContribution(c: FamilyContribution) = work { family.record(FamilyOp.CONTRIBUTION_DELETE, c.id); Messages.show("Deleted") }

    private var inviting: Job? = null
    fun invite(role: FamilyRole, fresh: Boolean = false) {
        inviting?.cancel()
        shown.value = InvitePage(role)
        inviting = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                try {
                    val link = family.invite(role, fresh)
                    shown.update { it?.copy(link = link, problem = null) }
                    watch(link, role); return@launch
                } catch (e: LedgerException) { shown.update { it?.copy(problem = e.key) }; return@launch
                } catch (_: java.io.IOException) {
                    // The code appears by itself as soon as the phone is online again.
                    shown.update { it?.copy(problem = OFFLINE) }; delay(5_000)
                }
            }
        }
    }

    /** Says who came in, because the two phones usually lie next to each other. */
    private suspend fun watch(link: FamilyLink, role: FamilyRole) {
        val before = family.space.first()?.state?.active.orEmpty().map { it.id }.toSet()
        val name = family.space.mapNotNull { x -> x?.state?.active?.firstOrNull { it.id !in before }?.name }.first()
        shown.update { it?.takeIf { p -> p.link == link && p.role == role }?.copy(joined = name, link = null) ?: it }
    }
    fun hideInvite() { inviting?.cancel(); shown.value = null }
    fun revoke() = busyWork { family.revokeInvites(); hideInvite(); Messages.show("Open invitations no longer work") }

    fun join(code: String, name: String, done: () -> Unit) = busyWork(done) { family.join(code, name); Messages.show("Welcome to the family") }

    /** A code in a photo or a screenshot. */
    fun readQr(uri: Uri, onCode: (String) -> Unit) = busyWork {
        val code = withContext(Dispatchers.Default) { runCatching { InputImage.fromFilePath(context, uri) }.getOrNull()?.let { QrReader.read(it) } ?: openPicture(uri)?.let(QrCode::read) } ?: throw LedgerException("No QR code found in that picture.")
        FamilyRepository.link(code)
        withContext(Dispatchers.Main) { onCode(code) }
    }
    private fun openPicture(uri: Uri): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        val next = BitmapFactory.Options().apply { inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 2_000) }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, next) }
    }.getOrNull()

    fun changeMember(m: FamilyMember, name: String, role: FamilyRole, allowance: Long?, done: () -> Unit) = busyWork(done) { family.changeMember(m.id, name, role, allowance) }
    fun remove(m: FamilyMember) = busyWork { family.removeMember(m.id); Messages.show("%1 no longer has access", m.name) }

    private val pulling = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = pulling.asStateFlow()
    /** Pulled down by hand, so it answers. */
    fun refresh() { viewModelScope.launch(Dispatchers.Default) { pulling.value = true; try { sync.once() } finally { pulling.value = false } } }
    fun syncSoon() = sync.now()

    companion object { const val OFFLINE = "You are offline. This goes on as soon as there is a connection." }
}

private fun roleName(r: FamilyRole) = when (r) { FamilyRole.OWNER -> "Owner"; FamilyRole.ADULT -> "Adult"; FamilyRole.CHILD -> "Child" }
private fun AlertLevel.bar() = when (this) { AlertLevel.NONE -> BudgetLevel.OK; AlertLevel.WARNING -> BudgetLevel.WARNING; AlertLevel.OVER -> BudgetLevel.OVER }

@Composable
fun FamilyScreen(s: FinanceState, vm: FamilyViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val space by vm.space.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val x = space
    val arrived by vm.arrived.collectAsStateWithLifecycle()
    // "create" and "join" open the first page again, beside the families that are there already. So does an invitation.
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(arrived) { if (arrived != null) adding = "join" }
    if (x == null || adding != null) return Welcome(s, vm, busy, if (x == null) onBack else ({ adding = null }), adding == "create") { adding = null }
    LaunchedEffect(x.id) { vm.syncSoon() }
    androidx.compose.runtime.key(x.id) { Dashboard(x, s, vm, busy, onBack, go) { adding = it } }
}

@Composable
private fun Welcome(s: FinanceState, vm: FamilyViewModel, busy: Boolean, onBack: () -> Unit, create: Boolean, onDone: () -> Unit) {
    val f = fmt
    val arrived by vm.arrived.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(create) }
    val families by vm.families.collectAsStateWithLifecycle()
    if (families.isNotEmpty()) androidx.activity.compose.BackHandler(onBack = onBack)
    var scanning by rememberSaveable { mutableStateOf(false) }
    var typing by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    fun take(text: String) { try { FamilyRepository.link(text); code = text; typing = false; scanning = false } catch (e: LedgerException) { Messages.show(e.key) } }
    LaunchedEffect(arrived) { arrived?.let { take(it); vm.forgetArrived() } }
    /** What was copied from a chat. Android only lets the app in front read it, and here somebody tapped for it. */
    fun paste() {
        val copied = context.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
        if (copied.isEmpty()) typing = true else take(copied)
    }
    if (scanning) return QrScanScreen({ scanning = false }, vm::readQr) { take(it) }
    Screen(t("Family budget"), onBack, help = HelpPage.FAMILY) { inner ->
        ScreenList(inner) {
            item { EmptyState(Icons.Rounded.Groups, t("One household, private wallets"), t("Share only what you choose. Your own accounts, budgets and entries stay on this phone and are never part of the family space.")) }
            item { SectionCard { CardTitle(t("Start a family")); Hint(t("You get a code that lets the others in with one scan. From then on every phone is kept up to date by itself.")); VSpace(10.dp); Button({ creating = true }, Modifier.fillMaxWidth().testTag("family_create"), enabled = !busy) { Text(t("Create family")) } } }
            item {
                SectionCard {
                    CardTitle(t("Join a family")); VSpace(8.dp)
                    Button({ scanning = true }, Modifier.fillMaxWidth().testTag("family_scan"), enabled = !busy) { Icon(Icons.Rounded.QrCodeScanner, null, Modifier.padding(end = 8.dp)); Text(t("Scan QR code")) }
                    VSpace(8.dp)
                    OutlinedButton({ paste() }, Modifier.fillMaxWidth().testTag("paste_invite"), enabled = !busy) { Icon(Icons.Rounded.ContentPaste, null, Modifier.padding(end = 8.dp)); Text(t("Paste invite code")) }
                }
            }
            if (families.isNotEmpty()) item { Hint(t("Every family is separate: its own members, keys, budgets and lists. Nobody in one sees anything of another.")) }
            if (families.isEmpty()) item { LinkButton({ vm.demo(f, s.settings.baseCurrency) }, Modifier.testTag("family_demo"), enabled = !busy) { Text(t("Look at an example family first")) } }
        }
    }
    if (creating) {
        var name by rememberSaveable { mutableStateOf("") }
        var me by rememberSaveable { mutableStateOf("") }
        var currency by rememberSaveable { mutableStateOf(s.settings.baseCurrency) }
        var color by rememberSaveable { mutableStateOf(FAMILY_COLORS[families.size % FAMILY_COLORS.size]) }
        var icon by rememberSaveable { mutableStateOf(FAMILY_ICONS[families.size % FAMILY_ICONS.size]) }
        val myself = t("Owner"); val ours = t("Our family")
        FormSheet(t("Create family"), { creating = false }, t("Create family"), !busy, { vm.create(name.ifBlank { ours }, me.ifBlank { myself }, currency, color, icon) { creating = false; onDone() } }) {
            TextBox(name, { name = it }, t("Family name"), Modifier.testTag("family_name"))
            TextBox(me, { me = it }, t("Your name in the family"), Modifier.testTag("family_me"))
            CurrencyPicker(t("Shared currency"), Currencies.of(currency)) { currency = it.code }
            LookChoice(color, icon, { color = it }) { icon = it }
        }
    }
    if (typing) {
        var text by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Paste invite code"), { typing = false }, t("Next"), text.isNotBlank(), { take(text) }) {
            Hint(t("Copy the whole message with the invitation first, or type the code here."))
            TextBox(text, { text = it }, t("Invite code"), Modifier.testTag("invite_text"), singleLine = false)
        }
    }
    if (code.isNotEmpty()) {
        val newcomer = t("New member")
        var me by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Join a family"), { code = "" }, t("Join"), !busy, { vm.join(code, me.ifBlank { newcomer }) { code = ""; onDone() } }) {
            Hint(t("One tap and you are in. The name is what the others see."))
            TextBox(me, { me = it }, t("Your name in the family"), Modifier.testTag("join_name"))
            if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text(t("Fetching everything the family has…")) }
        }
    }
}

internal val FAMILY_ICONS = listOf("home", "group", "heart", "park", "child", "house", "star", "flower")
internal val FAMILY_COLORS = listOf(0xFF2E9E78.toInt(), 0xFF3F7CC4.toInt(), 0xFFC2653D.toInt(), 0xFF8A5CC2.toInt(), 0xFFB8860B.toInt(), 0xFFC2477F.toInt(), 0xFF2A8FA0.toInt())

/** An accent and a sign for one family. */
@Composable
private fun LookChoice(color: Int, icon: String, onColor: (Int) -> Unit, onIcon: (String) -> Unit) {
    Text(t("Color and icon"), style = MaterialTheme.typography.titleSmall)
    app.mizan.budget.ui.ColorChoice(FAMILY_COLORS, color, onColor)
    Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FAMILY_ICONS.forEach { i ->
            val on = i == icon
            Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.medium).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { onIcon(i) }.testTag("family_icon_$i"), contentAlignment = Alignment.Center) {
                Icon(app.mizan.budget.ui.CategoryIcons.of(i), i, tint = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun FamilyTile(x: FamilyHead) = app.mizan.budget.ui.CategoryDot(x.icon.ifEmpty { "home" }, if (x.color != 0) x.color else FAMILY_COLORS[0])

/** Which family is open, and the way to the others. */
@Composable
private fun FamilySwitcher(vm: FamilyViewModel, add: (String) -> Unit) {
    val f = fmt
    val families by vm.families.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf(false) }
    val now = families.firstOrNull { it.open } ?: return
    SectionCard(Modifier.testTag("family_switcher"), onClick = { choosing = true }) {
        ListRow(now.name.ifEmpty { t("Family budget") }, subtitle = if (families.size > 1) t("%1 families · tap to switch", f.digits("${families.size}")) else t("Tap to add another family"), leading = { FamilyTile(now) }, trailing = { Icon(Icons.Rounded.UnfoldMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
    }
    if (choosing) FormSheet(t("Your families"), { choosing = false }) {
        families.forEach { x ->
            ListRow(
                x.name.ifEmpty { t("Family budget") }, Modifier.testTag("family_open_${x.name}"),
                subtitle = listOfNotNull(if (x.demo) t("Example") else x.role?.let { f.t(roleName(it)) }, x.currency, t("Closed").takeIf { x.access != FamilyAccess.OPEN }).joinToString(" · "),
                leading = { FamilyTile(x) }, trailing = { if (x.open) Icon(Icons.Rounded.CheckCircle, t("Open now"), tint = MaterialTheme.colorScheme.primary) }, onClick = { choosing = false; if (!x.open) vm.open(x.id) },
            )
        }
        VSpace(4.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ choosing = false; add("create") }, Modifier.weight(1f).testTag("family_add")) { Icon(Icons.Rounded.Add, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(t("Create family")) }
            OutlinedButton({ choosing = false; add("join") }, Modifier.weight(1f).testTag("family_join")) { Text(t("Join family")) }
        }
        Hint(t("Every family is separate: its own members, keys, budgets and lists. Nobody in one sees anything of another."))
    }
}

/** What the connection to the others is doing, in one line that is always true. */
@Composable
private fun SyncLine(x: FamilySpace, vm: FamilyViewModel) {
    val f = fmt
    val status by vm.status.collectAsStateWithLifecycle()
    // "Just now" gets old while somebody looks at it.
    val now by androidx.compose.runtime.produceState(Clock.now(), status) { while (true) { value = Clock.now(); delay(20_000) } }
    val s = status
    val last = maxOf(x.lastSync, (s as? SyncStatus.Synced)?.at ?: 0)
    fun ago(): String = ((now - last) / 60_000).let { m -> when { last == 0L -> f.t("Not synced yet"); m < 1 -> f.t("Synced just now"); m < 60 -> f.t("Synced %1 min ago", f.digits("$m")); else -> f.t("Synced %1", java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(last))) } }
    val (icon, text) = when {
        s is SyncStatus.Offline -> Icons.Rounded.CloudOff to if (x.waiting > 0) t("Offline, changes queued: %1", f.digits("${x.waiting}")) else t("Offline")
        s is SyncStatus.Problem -> Icons.Rounded.ErrorOutline to t("Not synced")
        s is SyncStatus.Syncing || x.waiting > 0 -> Icons.Rounded.Sync to t("Syncing…")
        else -> Icons.Rounded.CloudDone to ago()
    }
    Row(Modifier.fillMaxWidth().testTag("sync_line").semantics(mergeDescendants = true) { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (s is SyncStatus.Problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Dashboard(x: FamilySpace, s: FinanceState, vm: FamilyViewModel, busy: Boolean, onBack: () -> Unit, go: (String) -> Unit, add: (String) -> Unit) {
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
    val status by vm.status.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val invite by vm.invite.collectAsStateWithLifecycle()
    var leaving by rememberSaveable { mutableStateOf(false) }

    Screen(
        x.state.name.ifEmpty { t("Family budget") }, onBack, help = HelpPage.FAMILY,
        actions = {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            if (x.role == FamilyRole.OWNER && !x.demo) IconButton({ vm.invite(FamilyRole.ADULT) }, Modifier.testTag("family_invite")) { Icon(Icons.Rounded.PersonAdd, t("Invite someone")) }
            IconButton({ go("family/entries") }) { Icon(Icons.Rounded.List, t("Family entries")) }
            IconButton({ go("family/members") }, Modifier.testTag("family_members")) { Icon(Icons.Rounded.Groups, t("Members")) }
        },
    ) { inner ->
        PullToRefreshBox(refreshing, vm::refresh, Modifier.fillMaxSize(), indicator = {}) {
        if (refreshing) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = inner.calculateTopPadding()).zIndex(1f))
        ScreenList(inner) {
            item(key = "switcher") { FamilySwitcher(vm, add) }
            if (!x.demo && x.access == FamilyAccess.OPEN) item(key = "sync") { SyncLine(x, vm) }
            (status as? SyncStatus.Problem)?.takeIf { !x.demo && x.access == FamilyAccess.OPEN }?.let { p -> item(key = "problem") { SectionCard(Modifier.testTag("family_problem"), color = MaterialTheme.colorScheme.errorContainer) { CardTitle(if (p.setup) t("Family sync is not set up") else t("Family sync stopped")); Text(t(p.key), style = MaterialTheme.typography.bodyMedium); if (!p.setup) LinkButton(vm::refresh) { Text(t("Try again")) } } } }
            if (x.access != FamilyAccess.OPEN) item(key = "access") {
                SectionCard(Modifier.testTag("family_access")) {
                    CardTitle(when (x.access) { FamilyAccess.REMOVED -> t("You were removed from this family"); FamilyAccess.GONE -> t("This family was closed by its owner"); else -> t("This family needs a new invitation") })
                    Hint(when (x.access) { FamilyAccess.OLD -> t("It was made before families synced by themselves. Close it here, then scan a new code from the owner."); else -> t("Nothing new arrives here any more. Your own accounts are not affected.") })
                    VSpace(8.dp); Button({ leaving = true }) { Text(t("Close it on this phone")) }
                }
            }
            if (x.demo) item(key = "demo") { SectionCard { CardTitle(t("Demo family")); Hint(t("Look at it as:")); ChoiceChips(x.state.active, x.state.members[x.myId], { "${it.name} · ${f.t(roleName(it.role))}" }) { vm.actAs(it.id) }; LinkButton({ leaving = true }) { Text(t("Close the example and start my own")) } } }
            if (x.role == null) { if (x.access == FamilyAccess.OPEN) item { SectionCard { CardTitle(t("Fetching the family")); Hint(t("You are in. The budgets, entries and lists appear here as soon as they have arrived.")) } }; return@ScreenList }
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
            val kids = if (x.role == FamilyRole.CHILD) listOfNotNull(x.state.members[x.myId]) else x.state.active.filter { it.role == FamilyRole.CHILD }
            kids.forEach { k -> item(key = "kid${k.id}") { KidCard(x, k, period, s.today, vm) } }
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
                        RankedBar(name(c.memberId), f.money(c.amount, currency), f.percent(c.shareBps) + " · " + t("all time %1", f.money(ever[c.memberId] ?: 0, currency)), c.amount, max, chartColor(0, i))
                        if (difference != null && c.target != 0L) Hint(if (difference >= 0) t("Agreed %1, %2 more than that", f.money(c.target!!, currency), f.money(difference, currency)) else t("Agreed %1, %2 to go", f.money(c.target!!, currency), f.money(-difference, currency)))
                    }
                    if (r.contributed.values.all { it == 0L }) Hint(t("Nothing was contributed in this month."))
                }
            }
            if (r.goals.isNotEmpty() || can(FamilyAction.EDIT_GOAL)) item(key = "goals") {
                SectionCard {
                    CardTitle(t("Shared goals"), action = if (can(FamilyAction.EDIT_GOAL)) t("Add") else null) { goal = FamilyGoal("", "", 0) }
                    r.goals.forEach { g ->
                        ListRow(g.goal.name, subtitle = t("%1 of %2", f.money(g.saved, currency), f.money(g.goal.target, currency)) + (g.goal.due?.let { " · " + f.date(it) } ?: ""), onClick = if (can(FamilyAction.EDIT_GOAL)) ({ goal = g.goal }) else null, trailing = { if (can(FamilyAction.CONTRIBUTE)) LinkButton({ contributing = g.goal }) { Text(t("Add money")) } })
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
                        r.byMember.forEachIndexed { i, (m, v) -> RankedBar(name(m), f.money(v, currency), null, v, r.byMember.first().second, chartColor(0, i)) }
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
        }
        }
    }
    if (leaving) LeaveDialog(x, vm, { leaving = false }) {}
    invite?.let { InviteSheet(x, it, vm) }
    adding?.let { EntryForm(x, s, vm, it, null) { adding = null } }
    if (pooling) ContributionForm(x, vm, null) { pooling = false }
    contributing?.let { g -> ContributionForm(x, vm, g) { contributing = null } }
    budget?.let { b -> FamilyBudgetForm(b, x, s, vm) { budget = null } }
    goal?.let { g -> FamilyGoalForm(g, x, vm) { goal = null } }
    if (split) SplitForm(x, vm) { split = false }
}

/** The pocket money of one child: what is left, what can be earned, and what the parents add to savings. */
@Composable
private fun KidCard(x: FamilySpace, k: FamilyMember, month: app.mizan.core.math.Period, today: CalendarDate, vm: FamilyViewModel) {
    val f = fmt; val currency = x.state.currency
    val adult = x.role != FamilyRole.CHILD
    val p = remember(x.state, month, today) { Kids.pocket(x.state, k.id, month, today) }
    val rules = Kids.rules(x.state, k.id)
    var adding by rememberSaveable { mutableStateOf(false) }
    var ruling by rememberSaveable { mutableStateOf(false) }
    SectionCard(Modifier.testTag("kid_${k.name}")) {
        CardTitle(if (adult) t("Pocket money of %1", k.name) else t("Your pocket money"), action = if (adult) t("Rules") else null) { ruling = true }
        BigMoney(p.left, currency = currency, style = MaterialTheme.typography.headlineMedium)
        Hint(listOfNotNull(t("Allowance %1", f.money(p.credited, currency)), p.earned.takeIf { it > 0 }?.let { t("earned %1", f.money(it, currency)) }, p.spent.takeIf { it > 0 }?.let { t("spent %1", f.money(it, currency)) }, p.saved.takeIf { it > 0 }?.let { t("saved %1", f.money(it, currency)) }).joinToString(" · "))
        val chores = Kids.chores(x.state, k.id)
        if (chores.isNotEmpty() || adult) Text(t("Chores"), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
        chores.forEach { c ->
            ListRow(c.name, subtitle = if (c.done) t("Done, waits for a parent") else null, leading = { androidx.compose.material3.Checkbox(c.done, { vm.tickChore(c) }) }, trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.money(c.reward, currency), style = MaterialTheme.typography.titleSmall)
                    if (adult) { if (c.done) LinkButton({ vm.payChore(c) }, Modifier.padding(start = 12.dp).testTag("pay_chore")) { Text(t("Pay")) } else IconButton({ vm.dropChore(c) }) { Icon(Icons.Rounded.Close, t("Delete")) } }
                }
            })
        }
        if (adult) LinkButton({ adding = true }, Modifier.testTag("add_chore")) { Text(t("Add a chore")) }
        val due = if (adult) Kids.match(x.state, k.id, month) else 0L
        if (due > 0) ListRow(t("Your part of the savings"), subtitle = t("%1 saved %2", k.name, f.money(p.saved, currency)), trailing = { LinkButton({ vm.match(k.id, due, x.state.contributions.firstOrNull { it.memberId == k.id && it.date in month }?.goalId) }, Modifier.testTag("match")) { Text(t("Add %1", f.money(due, currency))) } })
        else if (rules.matchBps > 0) Hint(t("The parents add %1 to everything that is saved.", f.percent(rules.matchBps)))
    }
    if (adding) {
        var name by rememberSaveable { mutableStateOf("") }; var reward by rememberSaveable { mutableStateOf<Long?>(null) }
        FormSheet(t("Add a chore"), { adding = false }, t("Save"), name.isNotBlank() && (reward ?: 0) > 0, { vm.chore(k.id, name, reward ?: 0) { adding = false } }) {
            Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Wash the dishes", "Tidy the room", "Take out the trash", "Homework").forEach { n -> val w = t(n); app.mizan.budget.ui.Chip(w) { name = w } } }
            TextBox(name, { name = it.take(60) }, t("Name"), Modifier.testTag("chore_name")); AmountBox(reward, { reward = it }, t("Reward"), currency, Modifier.testTag("chore_reward"))
        }
    }
    if (ruling) FormSheet(t("Pocket money of %1", k.name), { ruling = false }) {
        Hint(t("The amount of the allowance is under Members."))
        app.mizan.budget.ui.SwitchRow(t("Pay it out every week"), rules.weekly, t("A part each week instead of everything on the first day")) { v -> vm.kidRules(k.id, rules.copy(weekly = v)) }
        Text(t("Add to what is saved"), style = MaterialTheme.typography.titleSmall)
        ChoiceChips(listOf(0L, 2_500L, 5_000L, 10_000L), rules.matchBps, { if (it == 0L) f.t("Nothing") else f.percent(it) }) { v -> vm.kidRules(k.id, rules.copy(matchBps = v)) }
    }
}

@Composable
private fun LeaveDialog(x: FamilySpace, vm: FamilyViewModel, onDismiss: () -> Unit, onLeft: () -> Unit) = when {
    x.demo -> ConfirmDialog(t("Close the example?"), t("The pretend family and everything in it is thrown away."), t("Close"), onDismiss) { vm.leave(onLeft) }
    x.access != FamilyAccess.OPEN -> ConfirmDialog(t("Close it on this phone?"), t("The family space is removed from this phone. Your own entries stay."), t("Close"), onDismiss, danger = true) { vm.leave(onLeft) }
    x.role == FamilyRole.OWNER -> ConfirmDialog(t("Delete the family?"), t("You are the owner. The family and everything in it is deleted for every member. Everybody's own entries stay."), t("Delete for everybody"), onDismiss, danger = true) { vm.leave(onLeft) }
    else -> ConfirmDialog(t("Leave the family?"), t("The family space is removed from this phone. Your own entries stay."), t("Leave"), onDismiss, danger = true) { vm.leave(onLeft) }
}

/** The code for the next member: to scan, to copy and to send. */
@Composable
private fun InviteSheet(x: FamilySpace, p: InvitePage, vm: FamilyViewModel) {
    val f = fmt
    val context = LocalContext.current
    val link = p.link
    val message = link?.let { t("Join our family budget \"%1\" in Mizan. Copy this whole message, then open Mizan, Family budget, Paste invite code.", x.state.name) + "\n\n" + it.text }
    FormSheet(t("Invite someone"), vm::hideInvite, if (p.joined != null) t("Done") else t("Share"), message != null || p.joined != null, { if (p.joined != null) vm.hideInvite() else context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message), null)) }) {
        ChoiceChips(listOf(FamilyRole.ADULT, FamilyRole.CHILD), p.role, { f.t(roleName(it)) }) { vm.invite(it) }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            // White in every theme. A camera needs the light margin as much as the squares.
            Box(Modifier.size(280.dp).clip(MaterialTheme.shapes.medium).background(if (link != null) Color.White else MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                val image by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, link) { value = link?.let { withContext(Dispatchers.Default) { QrCode.draw(it.text, 840).asImageBitmap() } } }
                val shown = image
                when {
                    p.joined != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Rounded.CheckCircle, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary); Text(t("%1 has joined", p.joined), Modifier.padding(12.dp).testTag("invite_joined"), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                    p.problem != null && link == null -> Text(t(p.problem), Modifier.padding(20.dp).testTag("invite_problem"), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    shown == null -> CircularProgressIndicator()
                    else -> Image(shown, t("QR code of the invitation"), Modifier.fillMaxSize().padding(8.dp).testTag("invite_qr"), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                }
            }
        }
        if (p.joined != null) Button({ vm.invite(p.role, fresh = true) }, Modifier.fillMaxWidth()) { Text(t("Invite another person")) }
        if (link != null) {
            Hint(t("On the other phone: Mizan, Family budget, Scan QR code. Works once, until %1.", java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(link.expires))))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Mizan", link.text).apply { description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) } }); Messages.show("Invite code copied") }, Modifier.testTag("invite_copy")) { Icon(Icons.Rounded.ContentCopy, null, Modifier.padding(end = 8.dp).size(18.dp)); Text(t("Copy code")) }
                LinkButton({ vm.revoke() }) { Text(t("Cancel invitations")) }
            }
            Hint(t("Only give this to the person you are inviting. Whoever has it can join."))
        }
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
        Picker(t("From"), x.state.active.filter { goal != null || it.role != FamilyRole.CHILD }, x.state.members[by], { it.name }) { it?.let { m -> by = m.id } }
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
    var leaving by rememberSaveable { mutableStateOf(false) }
    var looking by rememberSaveable { mutableStateOf(false) }
    val owner = x?.role == FamilyRole.OWNER
    Screen(t("Members"), onBack, help = HelpPage.FAMILY) { inner ->
        if (x != null) ScreenList(inner) {
            item { SectionCard { x.state.active.forEach { m -> ListRow(m.name + if (m.id == x.myId) " (" + t("you") + ")" else "", subtitle = f.t(roleName(m.role)) + (m.allowance?.let { " · " + f.t("allowance %1", f.money(it, x.state.currency)) } ?: ""), onClick = if (owner && m.role != FamilyRole.OWNER) ({ editing = m }) else null) } } }
            item { SectionCard { CardTitle(t("Who may do what")); Hint(t("Owner: everything, including members, budgets and goals.")); Hint(t("Adult: shared entries, contributions, reports and shopping lists.")); Hint(t("Child: own allowance spending, ticking shopping lists, and only the budgets and goals opened to children.")) } }
            if (owner && !x.demo) {
                item { SectionCard { CardTitle(t("Invite someone")); Hint(t("Shows a code to scan or to send. Whoever uses it is in at once, also while your phone is off.")); VSpace(8.dp); Button({ vm.invite(FamilyRole.ADULT) }, Modifier.testTag("member_invite"), enabled = !busy) { Text(t("Show the code")) } } }
            }
            if (owner) item { SectionCard { app.mizan.budget.ui.NavRow(t("Name, currency and look"), Icons.Rounded.Groups, t("Everybody in this family sees it")) { looking = true } } }
            item { LinkButton({ leaving = true }) { Text(if (x.demo) t("Close the example family") else if (owner) t("Delete the family") else t("Leave the family"), color = MaterialTheme.colorScheme.error) } }
        }
    }
    if (x != null) invite?.let { InviteSheet(x, it, vm) }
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
    if (looking && x != null) {
        var name by rememberSaveable { mutableStateOf(x.state.name) }; var currency by rememberSaveable { mutableStateOf(x.state.currency) }
        var color by rememberSaveable { mutableStateOf(x.state.color) }; var icon by rememberSaveable { mutableStateOf(x.state.icon) }
        FormSheet(t("Name, currency and look"), { looking = false }, t("Save"), name.isNotBlank(), { vm.look(name, currency, color, icon) { looking = false } }) {
            TextBox(name, { name = it.take(60) }, t("Family name"))
            CurrencyPicker(t("Shared currency"), Currencies.of(currency)) { currency = it.code }
            Hint(t("Another currency changes the sign only. Amounts that were written down stay as they are."))
            LookChoice(color, icon, { color = it }) { icon = it }
        }
    }
    if (leaving && x != null) LeaveDialog(x, vm, { leaving = false }, onBack)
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
                        if (FamilyRepository.can(x.role, FamilyAction.DELETE_ENTRY, e.author == x.myId)) LinkButton({ vm.deleteEntry(e) }, Modifier.padding(start = 12.dp)) { Text(t("Delete")) }
                    }
                })
            }
            items(x.state.contributions.size, key = { "c" + x.state.contributions[it].id }) { i ->
                val c = x.state.contributions[i]
                ListRow(t("Contribution from %1", x.state.members[c.memberId]?.name.orEmpty()), subtitle = listOfNotNull(f.date(c.date), x.state.goals.firstOrNull { it.id == c.goalId }?.name, c.note.ifBlank { null }).joinToString(" · "), trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.money(c.amount, x.state.currency))
                        if (FamilyRepository.can(x.role, FamilyAction.DELETE_CONTRIBUTION, c.author == x.myId)) LinkButton({ vm.deleteContribution(c) }, Modifier.padding(start = 12.dp)) { Text(t("Delete")) }
                    }
                })
            }
        }
    }
}
