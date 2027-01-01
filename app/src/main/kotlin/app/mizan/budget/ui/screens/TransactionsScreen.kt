package app.mizan.budget.ui.screens

import androidx.compose.foundation.verticalScroll
import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import androidx.paging.filter
import androidx.paging.insertSeparators
import androidx.paging.map
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SavedFilter
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.TransactionFilter
import app.mizan.budget.data.toDomain
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.LocalDensityMode
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.MonthGrid
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenPadding
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwipeRow
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.fullName
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.shared
import app.mizan.budget.ui.swipePeriods
import app.mizan.budget.ui.t
import app.mizan.core.data.BulkEdit
import app.mizan.core.domain.ScheduleBuilder
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import app.mizan.core.math.TimeRanges
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface LedgerRow {
    data class Heading(val date: CalendarDate) : LedgerRow
    data class Entry(val transaction: Transaction) : LedgerRow
}

class TransactionsViewModel(
    private val ledger: RoomLedgerRepository,
    private val planning: RoomPlanningRepository,
    private val store: FinanceStore,
    private val backup: app.mizan.budget.backup.BackupManager,
    private val scanner: app.mizan.budget.scan.ReceiptScannerManager,
) : MizanViewModel() {
    private val current = MutableStateFlow(TransactionFilter())
    val filter: StateFlow<TransactionFilter> = current.asStateFlow()
    private val picked = MutableStateFlow<Set<Long>>(emptySet())
    val selection: StateFlow<Set<Long>> = picked.asStateFlow()

    val rows: Flow<PagingData<LedgerRow>> = current.debounce { if (it.text.isEmpty()) 0L else 220L }.distinctUntilChanged().flatMapLatest { f ->
        val more = if (f.text.isBlank()) emptyList<Long>() to false else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ledger.search(f.text, store.current(), names) }
        Pager(PagingConfig(pageSize = 40, prefetchDistance = 40, enablePlaceholders = false)) { ledger.page(f, more.first, more.second) }.flow.map { page ->
            // Without an account in mind, a transfer is one thing that happened, not two.
            page.filter { f.accountId != null || it.tx.type != TxType.TRANSFER || it.tx.amount < 0 }.map { LedgerRow.Entry(it.toDomain()) as LedgerRow }.insertSeparators { a, b ->
                val before = (a as? LedgerRow.Entry)?.transaction?.date
                val after = (b as? LedgerRow.Entry)?.transaction?.date
                if (after != null && after != before) LedgerRow.Heading(after) else null
            }
        }
    }.cachedIn(viewModelScope)

    /** Category names as they are shown, so that they are found in Arabic and in English. */
    var names: (String) -> String = { it }

    fun setFilter(change: (TransactionFilter) -> TransactionFilter) = current.update(change)
    fun toggle(id: Long) = picked.update { if (id in it) it - id else it + id }
    fun clearSelection() { picked.value = emptySet() }

    fun delete(ids: Set<Long>) = work {
        if (ids.size > SNAPSHOT_FROM) backup.snapshot("bulk-delete")
        val gone = ledger.trashTransactions(ids)
        picked.value = emptySet()
        Messages.show("Moved to the trash: %1", "${ids.size}", undo = { ledger.restoreTransactions(gone) })
    }

    fun edit(ids: Set<Long>, change: BulkEdit, done: () -> Unit = {}) = work(done) {
        if (ids.size > SNAPSHOT_FROM) backup.snapshot("bulk-edit")
        val before = ledger.bulkEdit(ids, change)
        picked.value = emptySet()
        Messages.show("Changed: %1", "${ids.size}", undo = { ledger.restoreState(before) })
    }

    fun history(id: Long) = ledger.history(id)
    fun note(x: Transaction, note: String) = work { ledger.setNote(x.id, note); Messages.show("Note saved", undo = { ledger.setNote(x.id, x.note) }) }
    fun splitNote(id: Long, before: String, note: String) = work { ledger.setSplitNote(id, note); Messages.show("Note saved", undo = { ledger.setSplitNote(id, before) }) }
    fun receipts(id: Long) = planning.receipts(id)
    /** One warranty for the whole receipt, however many pages it has. */
    fun setWarranty(l: List<app.mizan.core.domain.Receipt>, until: CalendarDate?) = work { planning.saveReceipts(l.map { it.copy(warrantyUntil = until) }) }
    private val busy = MutableStateFlow(false)
    val attaching: StateFlow<Boolean> = busy
    fun attach(id: Long, pages: List<app.mizan.budget.scan.ScanPage>) = work {
        busy.value = true
        try {
            val now = app.mizan.budget.data.Clock.now()
            planning.saveReceipts(scanner.keep(pages).mapIndexed { i, n -> app.mizan.core.domain.Receipt(transactionId = id, fileName = n, createdAt = now, page = i) })
            scanner.forget(pages)
            Messages.show("Receipt added")
        } catch (e: java.io.IOException) { throw app.mizan.core.data.LedgerException("That picture could not be opened.") } finally { busy.value = false }
    }
    fun deletePhoto(r: app.mizan.core.domain.Receipt) = work { planning.deleteReceipt(r.id); Messages.show("Photo deleted", undo = { planning.saveReceipt(r) }) }
    fun toggleStatus(t: Transaction) = edit(setOf(t.id), BulkEdit(status = if (t.status == TxStatus.PENDING) TxStatus.CLEARED else TxStatus.PENDING))

    private companion object { const val SNAPSHOT_FROM = 1 }
}

@Composable
fun TransactionsScreen(s: FinanceState, vm: TransactionsViewModel, quick: QuickAddViewModel, padding: PaddingValues, wide: Boolean, onBack: (() -> Unit)?, plan: PlanViewModel? = null, go: (String) -> Unit) {
    val filter by vm.filter.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    var calendar by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    androidx.activity.compose.BackHandler(selection.isNotEmpty()) { vm.clearSelection() }

    Screen(
        if (selection.isEmpty()) t("Entries") else t("%1 selected", fmt.digits("${selection.size}")), onBack, help = if (selection.isEmpty()) HelpPage.TRANSACTIONS else null,
        actions = {
            if (selection.isEmpty()) {
                IconButton({ searching = !searching; if (!searching) vm.setFilter { it.copy(text = "") } }) { Icon(Icons.Rounded.Search, t("Search")) }
                IconButton({ filtering = true }) { Icon(Icons.Rounded.FilterList, t("Filter"), tint = if (filter.activeCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton({ calendar = !calendar }, Modifier.testTag("toggle_calendar")) { Icon(if (calendar) Icons.AutoMirrored.Rounded.List else Icons.Rounded.CalendarMonth, if (calendar) t("Show list") else t("Show calendar")) }
            } else {
                IconButton({ editing = true }) { Icon(Icons.Rounded.Edit, t("Edit selected")) }
                IconButton({ vm.delete(selection) }) { Icon(Icons.Rounded.Delete, t("Delete selected")) }
                IconButton({ vm.clearSelection() }) { Icon(Icons.Rounded.Close, t("Clear selection")) }
            }
        },
    ) { inner ->
        val body = PaddingValues(top = inner.calculateTopPadding(), bottom = padding.calculateBottomPadding())
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(top = body.calculateTopPadding()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (searching) OutlinedTextField(
                    filter.text, { x -> vm.setFilter { it.copy(text = x) } }, Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 4.dp).testTag("search"),
                    placeholder = { Text(t("Shop, person or note")) }, singleLine = true, shape = MaterialTheme.shapes.medium, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                )
                if (!calendar && selection.isEmpty()) MonthBar(filter, s, vm)
                ActiveFilters(filter, s, vm)
                if (!calendar && selection.isEmpty()) PeriodSums(filter, s)
                if (calendar) CalendarView(s, body.calculateBottomPadding()) { id -> if (wide) open = id else go("tx/$id") }
                else LedgerList(s, vm, selection, body.calculateBottomPadding(), plan, go, onOpen = { id -> if (wide) open = id else go("tx/$id") }, onEdit = { quick.openExisting(it, asNew = false) }, onClone = { quick.openExisting(it, asNew = true) }, onAdd = { quick.openNew() })
            }
            if (wide) Surface(Modifier.weight(1f).fillMaxHeight().padding(top = body.calculateTopPadding(), end = 16.dp, bottom = 16.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                val shown = s.transactions.firstOrNull { it.id == open }
                if (shown == null) EmptyState(Icons.AutoMirrored.Rounded.List, t("Nothing selected"), t("Choose an entry to see its details here."))
                else TransactionDetail(shown, s, vm, PaddingValues(16.dp), onEdit = { quick.openExisting(shown.id, false) }, onClone = { quick.openExisting(shown.id, true) }, onDelete = { vm.delete(setOf(shown.id)); open = null })
            }
        }
    }
    if (filtering) FilterSheet(filter, s, vm) { filtering = false }
    if (editing) BulkEditSheet(selection, s, vm) { editing = false }
}

fun scopeName(v: TxScope) = when (v) { TxScope.PERSONAL -> "Personal"; TxScope.BUSINESS -> "Business" }

private fun wholeMonth(p: Period?): Period? = p?.takeIf { it == TimeRanges.monthOf(it.start) }

/** Swipe it, or use the arrows, to step through the months. A tap on the name goes back to everything. */
@Composable
private fun MonthBar(f: TransactionFilter, s: FinanceState, vm: TransactionsViewModel) {
    val x = fmt
    val now = TimeRanges.monthOf(s.today)
    val month = wholeMonth(f.period)
    val first = s.analytics.earliest ?: s.today
    fun show(p: Period) = vm.setFilter { it.copy(period = p) }
    // Coming from "all", the first step back is the running month.
    val earlier = { show(if (month == null) now else TimeRanges.monthOf(month.start.plusDays(-1))) }
    val later = { if (month != null) { if (month.end < s.today) show(TimeRanges.monthOf(month.end.plusDays(1))) else vm.setFilter { it.copy(period = null) } } }
    Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().swipePeriods({ if (month == null || month.start > first) earlier() }, later).padding(horizontal = 8.dp).testTag("month_bar"), verticalAlignment = Alignment.CenterVertically) {
        IconButton(earlier, enabled = month == null || month.start > first) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, t("Previous month")) }
        TextButton({ vm.setFilter { it.copy(period = if (it.period == null) now else null) } }, Modifier.weight(1f)) { Text(if (month != null) x.month(month.start) else if (f.period != null) t("Chosen dates") else t("All months"), style = MaterialTheme.typography.titleSmall) }
        IconButton(later, enabled = month != null) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, t("Next month")) }
    }
}

/** True while the list shows everything of a time span, so sums of the span describe exactly what is on the page. */
private fun unfiltered(f: TransactionFilter) = f.text.isBlank() && (f.activeCount == 0 || (f.activeCount == 1 && f.period != null))

@Composable
private fun PeriodSums(f: TransactionFilter, s: FinanceState) {
    if (!unfiltered(f)) return
    val x = fmt
    val first = s.analytics.earliest ?: return
    val span = f.period ?: Period(first, maxOf(s.today, first))
    val (income, spend, saved) = remember(s.analytics, span) { Triple(s.analytics.income(span), s.analytics.expenses(span), s.saved(span)) }
    val left = income - spend - saved
    if (income == 0L && spend == 0L && saved == 0L) return
    Row(
        Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 4.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 14.dp, vertical = 10.dp).testTag("sums"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        listOfNotNull(Triple("Income", income, moneyColors.income), Triple("Spent", spend, MaterialTheme.colorScheme.onSurface), if (saved != 0L) Triple("Saved", saved, moneyColors.savings) else null, Triple("Left over", left, if (left < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)).forEach { (label, value, color) ->
            Column(Modifier.weight(1f)) {
                Hint(x.t(label))
                androidx.compose.foundation.text.BasicText(x.money(value, signed = label == "Left over"), style = MaterialTheme.typography.titleSmall.copy(color = color), maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(9.sp, 14.sp, 0.5.sp))
            }
        }
    }
}

@Composable
private fun ActiveFilters(f: TransactionFilter, s: FinanceState, vm: TransactionsViewModel) {
    // A whole month is already named in the bar above.
    if (f.activeCount == 0 || (f.activeCount == 1 && wholeMonth(f.period) != null)) return
    val x = fmt
    Row(Modifier.fillMaxWidth().sideScroll().padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun chip(label: String, clear: (TransactionFilter) -> TransactionFilter) = Chip(label, true, Icons.Rounded.Close) { vm.setFilter(clear) }
        f.period?.takeIf { wholeMonth(it) == null }?.let { p -> chip("${x.date(p.start)} – ${x.date(p.end)}") { it.copy(period = null) } }
        f.accountId?.let { id -> chip(s.account(id)?.name.orEmpty()) { it.copy(accountId = null) } }
        f.categoryId?.let { id -> chip(x.t(s.category(id)?.name.orEmpty())) { it.copy(categoryId = null) } }
        if (f.categoryIds.isNotEmpty()) chip(f.categoryIds.mapNotNull { s.category(it)?.name?.let(x::t) }.let { l -> l.take(2).joinToString() + if (l.size > 2) " +" + x.digits("${l.size - 2}") else "" }) { it.copy(categoryIds = emptySet()) }
        f.payee?.let { p -> chip(p) { it.copy(payee = null) } }
        f.type?.let { v -> chip(x.t(x.typeName(v))) { it.copy(type = null) } }
        f.status?.let { v -> chip(x.t(if (v == TxStatus.PENDING) "Pending" else "Cleared")) { it.copy(status = null) } }
        f.tagId?.let { id -> chip(s.tags.firstOrNull { it.id == id }?.name.orEmpty()) { it.copy(tagId = null) } }
        if (f.taxOnly) chip(x.t("Tax-deductible")) { it.copy(taxOnly = false) }
        f.scope?.let { v -> chip(x.t(scopeName(v))) { it.copy(scope = null) } }
        if (f.spent) chip(x.t("Without savings")) { it.copy(spent = false) }
        if (f.billsOnly) chip(x.t("Bills")) { it.copy(billsOnly = false) }
        f.weekday?.let { d -> chip(x.t(x.weekdayName(d))) { it.copy(weekday = null) } }
        f.hours?.let { h -> chip(x.digits("${h * 3}:00 – ${h * 3 + 3}:00")) { it.copy(hours = null) } }
        f.bucket?.let { b -> chip(x.t(bucketName(b))) { it.copy(bucket = null) } }
        if (f.uncategorized) chip(x.t("Uncategorized")) { it.copy(uncategorized = false) }
    }
}

@Composable
private fun LedgerList(s: FinanceState, vm: TransactionsViewModel, selection: Set<Long>, bottom: androidx.compose.ui.unit.Dp, plan: PlanViewModel?, go: (String) -> Unit, onOpen: (Long) -> Unit, onEdit: (Long) -> Unit, onClone: (Long) -> Unit, onAdd: () -> Unit) {
    val rows = vm.rows.collectAsLazyPagingItems()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val far by remember { derivedStateOf { list.firstVisibleItemIndex > 12 } }
    val f = fmt
    val selecting = selection.isNotEmpty()
    val shownFilter by vm.filter.collectAsStateWithLifecycle()
    val whole = unfiltered(shownFilter)
    androidx.compose.runtime.SideEffect { vm.names = { f.t(it) } }
    // What waits belongs to the present, so a month that is over and a search leave it out.
    val waiting = plan != null && whole && !selecting && shownFilter.period?.let { s.today in it } != false && s.pending(PENDING_DAYS).isNotEmpty()
    val perDay = remember(s.analytics) { s.analytics.earliest?.let { s.analytics.perDay(Period(it, maxOf(it, s.today))) }.orEmpty() }
    if (rows.itemCount == 0 && rows.loadState.refresh is androidx.paging.LoadState.NotLoading) {
        if (waiting) Column(Modifier.widthIn(max = 720.dp).verticalScroll(rememberScrollState()).padding(ScreenPadding, 4.dp, ScreenPadding, bottom + 96.dp)) { PendingCard(s, plan!!, go) }
        else EmptyState(Icons.AutoMirrored.Rounded.List, t("No entries here"), if (s.transactions.isEmpty()) t("Tap + to add your first expense.") + " " + keptWhere(s) else t("No entry matches these filters."), action = if (s.transactions.isEmpty()) t("Add your first expense") else t("Clear filters"), onAction = { if (s.transactions.isEmpty()) onAdd() else vm.setFilter { TransactionFilter() } })
        return
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize().testTag("ledger"), list, PaddingValues(ScreenPadding, 4.dp, ScreenPadding, bottom + 96.dp)) {
            if (waiting) item(key = "pending", contentType = "pending") { PendingCard(s, plan!!, go) }
            items(
                rows.itemCount,
                key = rows.itemKey { r -> when (r) { is LedgerRow.Heading -> "h${r.date.epochDay}"; is LedgerRow.Entry -> r.transaction.id } },
                contentType = rows.itemContentType { r -> if (r is LedgerRow.Heading) "heading" else "entry" },
            ) { i ->
                when (val r = rows[i]) {
                    is LedgerRow.Heading -> Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(f.dayHeading(r.date, s.today), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (whole) perDay[r.date]?.takeIf { it > 0 }?.let { Text(f.money(-it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    is LedgerRow.Entry -> {
                        val x = r.transaction
                        // The entries of one day form one card.
                        val top = i == 0 || rows.peek(i - 1) !is LedgerRow.Entry
                        val end = i == rows.itemCount - 1 || rows.peek(i + 1) is LedgerRow.Heading
                        val card = RoundedCornerShape(if (top) 20.dp else 0.dp, if (top) 20.dp else 0.dp, if (end) 20.dp else 0.dp, if (end) 20.dp else 0.dp)
                        SwipeRow(Icons.Rounded.Edit, Icons.Rounded.Delete, { onEdit(x.id) }, { vm.delete(setOf(x.id)) }, enabled = !selecting, farIcon = Icons.Rounded.ContentCopy, onFar = { onClone(x.id) }, modifier = Modifier.clip(card)) {
                            TransactionLine(
                                x, s, f, merged = shownFilter.accountId == null, modifier = Modifier.background(if (x.id in selection) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 10.dp),
                                onClick = { if (selecting) vm.toggle(x.id) else onOpen(x.id) }, onLongClick = { vm.toggle(x.id) }, selected = x.id in selection,
                            )
                        }
                    }
                    null -> Unit
                }
            }
        }
        if (far) SmallFloatingActionButton({ scope.launch { list.animateScrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottom + 88.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) { Icon(Icons.Rounded.KeyboardArrowUp, t("Back to top")) }
    }
}

/** The half of a transfer that arrives. Lists over all accounts show the other half only. */
val Transaction.arrives: Boolean get() = type == TxType.TRANSFER && amount > 0

/** What a transfer means to the person who made it. */
fun transferName(x: Transaction, s: FinanceState): String = s.route(x).let { r -> val into = r?.second?.savings == true; val out = r?.first?.savings == true; if (into && !out) "Put in savings" else if (out && !into) "Taken from savings" else "Between your accounts" }

/** [merged] is a transfer shown once, so it has no sign. */
@Composable
fun TransactionLine(x: Transaction, s: FinanceState, f: Formatter, modifier: Modifier = Modifier, merged: Boolean = false, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, selected: Boolean = false) {
    val category = s.category(x.categoryId)
    // What a transfer did comes first; what was written about it stands below.
    val title = if (x.type == TxType.TRANSFER) f.t(transferName(x, s)) else x.payee.ifBlank { x.note }.ifBlank { category?.let { f.t(it.name) } ?: f.t(f.typeName(x.type)) }
    val detail = buildList {
        if (x.type == TxType.TRANSFER) s.route(x)?.let { (from, to) -> add((from?.name ?: "?") + (if (f.strings.rtl) " ← " else " → ") + (to?.name ?: "?")); x.payee.ifBlank { x.note }.takeIf { it.isNotBlank() }?.let(::add) }
        else if (x.type == TxType.ADJUSTMENT) add(f.t("Balance adjustment"))
        else add(if (x.splits.size > 1) f.t("Split in %1", f.digits("${x.splits.size}")) else category?.let { c -> if (title == f.t(c.name)) s.category(c.parentId)?.let { f.t(it.name) } else f.t(c.name) } ?: if (category == null) f.t("Uncategorized") else "")
        if (x.type != TxType.TRANSFER) s.account(x.accountId)?.let { add(it.name) }
        if (x.status == TxStatus.PENDING) add(f.t("Pending"))
    }.filter { it.isNotEmpty() }.joinToString(" · ")
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).combinedClickable(onLongClick = onLongClick, onLongClickLabel = if (onLongClick != null) f.t("Select") else null, onClick = onClick)
            .heightIn(min = LocalDensityMode.current.rowHeight).padding(vertical = 6.dp, horizontal = 4.dp).semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = selected },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (x.type == TxType.TRANSFER) s.route(x).let { r -> app.mizan.budget.ui.IconTile(if (r?.second?.savings == true || r?.first?.savings == true) Icons.Rounded.Savings else Icons.Rounded.SwapHoriz, if (r?.second?.savings == true || r?.first?.savings == true) 0xFF7A6BC4 else 0xFF5F6F79) } else if (category == null && x.payee.isNotBlank() && x.splits.isEmpty()) app.mizan.budget.ui.Monogram(x.payee, Modifier.shared("entry-${x.id}")) else CategoryDot(category?.icon, category?.color ?: 0, Modifier.shared("entry-${x.id}"), id = category?.id)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (x.hasReceipt) Icon(Icons.Rounded.AttachFile, f.t("Has a receipt"), Modifier.padding(start = 4.dp).heightIn(max = 15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MoneyText(
            if (merged && x.type == TxType.TRANSFER) kotlin.math.abs(x.amount) else x.amount, currency = x.currency, signed = x.amount > 0 && !(merged && x.type == TxType.TRANSFER),
            color = when { x.status == TxStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant; x.type == TxType.INCOME -> moneyColors.income; else -> MaterialTheme.colorScheme.onSurface },
        )
    }
}

@Composable
private fun CalendarView(s: FinanceState, bottom: androidx.compose.ui.unit.Dp, onOpen: (Long) -> Unit) {
    var anchor by rememberSaveable { mutableStateOf(s.today.epochDay) }
    var day by rememberSaveable { mutableStateOf<Long?>(s.today.epochDay) }
    val month = TimeRanges.monthOf(CalendarDate(anchor))
    val f = fmt
    val bills = remember(s, month) { if (month.end < s.today) emptyMap() else ScheduleBuilder.upcoming(s.context.recurring, Period(maxOf(month.start, s.today), month.end), s.context.toBase).groupBy { it.date }.mapValues { (_, v) -> v.sumOf { it.amount } } }
    val picked = day?.let(::CalendarDate)?.takeIf { it in month }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(ScreenPadding, 4.dp, ScreenPadding, bottom + 96.dp)) {
        item {
            Column(Modifier.swipePeriods({ anchor = month.start.plusDays(-1).epochDay }, { anchor = month.end.plusDays(1).epochDay })) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ anchor = month.start.plusDays(-1).epochDay }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, t("Previous month")) }
                Text(f.month(month.start), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                IconButton({ anchor = month.end.plusDays(1).epochDay }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, t("Next month")) }
            }
            MonthGrid(month, s.settings.firstWeekday, s.today, s.analytics.perDay(month), income = s.analytics.incomePerDay(month), upcoming = bills, selected = picked, detailed = true) { day = it.epochDay }
            }
        }
        if (picked != null) {
            item { Text(f.dayHeading(picked, s.today), Modifier.padding(top = 18.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            val entries = s.transactions.filter { it.date == picked && !it.arrives }
            items(entries.size, key = { entries[it].id }, contentType = { "entry" }) { i -> TransactionLine(entries[i], s, f, merged = true, onClick = { onOpen(entries[i].id) }) }
            val due = if (picked >= s.today) ScheduleBuilder.upcoming(s.context.recurring, Period(picked, picked), s.context.toBase) else emptyList()
            items(due.size) { i -> app.mizan.budget.ui.ListRow(due[i].label, subtitle = f.t("Scheduled"), trailing = { MoneyText(due[i].amount, signed = true, color = moneyColors.warning) }) }
            if (entries.isEmpty() && due.isEmpty()) item { Hint(t("Nothing on this day."), Modifier.padding(vertical = 12.dp)) }
        }
    }
}

@Composable
private fun FilterSheet(f: TransactionFilter, s: FinanceState, vm: TransactionsViewModel, onDismiss: () -> Unit) {
    val x = fmt
    val settings = org.koin.compose.koinInject<SettingsStore>()
    FormSheet(t("Filter"), onDismiss) {
        ChoiceChips(listOf(null, TxType.EXPENSE, TxType.INCOME, TxType.TRANSFER), f.type, { v -> if (v == null) x.t("All types") else x.t(x.typeName(v)) }) { v -> vm.setFilter { it.copy(type = v) } }
        ChoiceChips(listOf(null, TxScope.PERSONAL, TxScope.BUSINESS), f.scope, { v -> x.t(if (v == null) "Personal and business" else scopeName(v)) }) { v -> vm.setFilter { it.copy(scope = v) } }
        ChoiceChips(listOf(null, TxStatus.CLEARED, TxStatus.PENDING), f.status, { v -> x.t(when (v) { null -> "Any status"; TxStatus.CLEARED -> "Cleared"; TxStatus.PENDING -> "Pending" }) }) { v -> vm.setFilter { it.copy(status = v) } }
        Picker(t("Account"), s.accounts, s.account(f.accountId), { it.name }, none = t("All accounts")) { v -> vm.setFilter { it.copy(accountId = v?.id) } }
        CategoryBox(s, QuickAddViewModel.grouped(s.categories), s.category(f.categoryId), none = t("All categories")) { v -> vm.setFilter { it.copy(categoryId = v?.id, categoryIds = emptySet()) } }
        if (s.tags.isNotEmpty()) Picker(t("Tag"), s.tags, s.tags.firstOrNull { it.id == f.tagId }, { it.name }, none = t("Any tag")) { v -> vm.setFilter { it.copy(tagId = v?.id) } }
        DateBox(t("From"), f.period?.start, clearable = true) { d -> vm.setFilter { it.copy(period = d?.let { a -> Period(a, maxOf(a, it.period?.end ?: s.today)) }) } }
        DateBox(t("To"), f.period?.end, clearable = true) { d -> vm.setFilter { it.copy(period = d?.let { b -> Period(minOf(b, it.period?.start ?: s.analytics.earliest ?: b), b) }) } }
        SwitchRow(t("Uncategorized"), f.uncategorized) { v -> vm.setFilter { it.copy(uncategorized = v) } }
        SwitchRow(t("Tax-deductible"), f.taxOnly) { v -> vm.setFilter { it.copy(taxOnly = v) } }
        SwitchRow(t("Scheduled bills and income"), f.billsOnly) { v -> vm.setFilter { it.copy(billsOnly = v) } }
        if (f.activeCount > 0) {
            var name by rememberSaveable { mutableStateOf("") }
            val scope = rememberCoroutineScope()
            val route = app.mizan.budget.ui.MizanNavigation.routeFor(f)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(30) }, Modifier.weight(1f), label = { Text(t("Name this filter")) }, singleLine = true, shape = MaterialTheme.shapes.medium)
                TextButton({ scope.launch { settings.update { it.copy(savedFilters = it.savedFilters.filter { x -> x.route != route } + SavedFilter(name.trim(), route)) }; onDismiss() } }, enabled = name.isNotBlank()) { Text(t("Pin to Home")) }
            }
        }
        s.settings.savedFilters.forEach { saved ->
            val scope = rememberCoroutineScope()
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ vm.setFilter { app.mizan.budget.ui.MizanNavigation.filterFrom(saved.route) }; onDismiss() }, Modifier.weight(1f)) { Text(saved.name, Modifier.fillMaxWidth()) }
                IconButton({ scope.launch { settings.update { it.copy(savedFilters = it.savedFilters - saved) } } }) { Icon(Icons.Rounded.Close, t("Remove %1", saved.name)) }
            }
        }
        LinkButton({ vm.setFilter { TransactionFilter(text = it.text) } }) { Text(t("Clear filters")) }
    }
}

@Composable
private fun BulkEditSheet(ids: Set<Long>, s: FinanceState, vm: TransactionsViewModel, onDismiss: () -> Unit) {
    var edit by remember { mutableStateOf(BulkEdit()) }
    val f = fmt
    FormSheet(t("Edit %1 entries", f.digits("${ids.size}")), onDismiss, t("Apply"), edit != BulkEdit(), { vm.edit(ids, edit, onDismiss) }) {
        Hint(t("Only the fields you fill in are changed. You can undo this right afterward."))
        CategoryBox(s, QuickAddViewModel.grouped(s.activeCategories), s.category(edit.categoryId), none = t("No change")) { edit = edit.copy(categoryId = it?.id) }
        Picker(t("Account"), s.activeAccounts, s.account(edit.accountId), { it.name }, none = t("No change")) { edit = edit.copy(accountId = it?.id) }
        if (s.tags.isNotEmpty()) Picker(t("Add tag"), s.tags, s.tags.firstOrNull { it.id == edit.addTagId }, { it.name }, none = t("No change")) { edit = edit.copy(addTagId = it?.id) }
        DateBox(t("Date"), edit.date, clearable = true) { edit = edit.copy(date = it) }
        ChoiceChips(listOf(null, TxStatus.CLEARED, TxStatus.PENDING), edit.status, { v -> f.t(when (v) { null -> "Keep status"; TxStatus.CLEARED -> "Cleared"; TxStatus.PENDING -> "Pending" }) }) { edit = edit.copy(status = it) }
    }
}

@Composable
fun TransactionScreen(id: Long, s: FinanceState, vm: TransactionsViewModel, quick: QuickAddViewModel, onBack: () -> Unit) {
    val x = s.transactions.firstOrNull { it.id == id }
    LaunchedEffect(x == null) { if (x == null) onBack() }
    Screen(t("Details"), onBack, help = HelpPage.DETAILS) { inner ->
        if (x != null) TransactionDetail(x, s, vm, PaddingValues(ScreenPadding, inner.calculateTopPadding(), ScreenPadding, inner.calculateBottomPadding() + 24.dp), { quick.openExisting(id, false) }, { quick.openExisting(id, true) }, { vm.delete(setOf(id)) })
    }
}

@Composable
private fun TransactionDetail(x: Transaction, s: FinanceState, vm: TransactionsViewModel, padding: PaddingValues, onEdit: () -> Unit, onClone: () -> Unit, onDelete: () -> Unit) {
    val f = fmt
    val history by remember(x.id) { vm.history(x.id) }.collectAsStateWithLifecycle(emptyList())
    val receipts by remember(x.id) { vm.receipts(x.id) }.collectAsStateWithLifecycle(emptyList())
    val attaching by vm.attaching.collectAsStateWithLifecycle()
    val scanner = rememberScanner { vm.attach(x.id, it) }
    val other = x.transferGroup?.let { g -> s.transactions.firstOrNull { it.transferGroup == g && it.id != x.id } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (x.type != TxType.TRANSFER) s.category(x.categoryId).let { c -> CategoryDot(c?.icon, c?.color ?: 0, Modifier.shared("entry-${x.id}"), size = 64.dp, id = c?.id); app.mizan.budget.ui.VSpace(10.dp) }
                val context = androidx.compose.ui.platform.LocalContext.current
                app.mizan.budget.ui.BigMoney(x.amount, Modifier.clickable(onClickLabel = t("Copy amount")) { copyAmount(context, x) }, currency = x.currency, color = if (x.type == TxType.INCOME) moneyColors.income else MaterialTheme.colorScheme.onSurface)
                Text(x.payee.ifBlank { f.t(s.category(x.categoryId)?.name ?: if (x.type == TxType.TRANSFER) transferName(x, s) else f.typeName(x.type)) }, style = MaterialTheme.typography.titleLarge)
                app.mizan.budget.ui.VSpace(14.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (x.type != TxType.ADJUSTMENT) {
                        FilledTonalButton(onEdit, contentPadding = PaddingValues(horizontal = 16.dp)) { Icon(Icons.Rounded.Edit, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(t("Edit")) }
                        FilledTonalButton(onClone, contentPadding = PaddingValues(horizontal = 16.dp)) { Icon(Icons.Rounded.ContentCopy, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(t("Add again")) }
                    }
                    FilledTonalButton(onDelete, contentPadding = PaddingValues(horizontal = 16.dp), colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Icon(Icons.Rounded.Delete, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(t("Delete")) }
                }
            }
        }
        item {
            SectionCard(Modifier.widthIn(max = 720.dp)) {
                Fact(t("Date"), f.dayHeading(x.date, s.today))
                Fact(t("Account"), s.account(x.accountId)?.name.orEmpty())
                if (other != null) Fact(if (x.amount < 0) t("To") else t("From"), s.account(other.accountId)?.name.orEmpty() + " (" + f.money(other.amount, other.currency, signed = true) + ")")
                if (x.type != TxType.TRANSFER && x.type != TxType.ADJUSTMENT) Fact(t("Category"), s.category(x.categoryId)?.let { s.fullName(it, f) } ?: t("Uncategorized"))
                if (x.currency != x.baseCurrency) Fact(t("Rate used"), t("1 %1 = %2 %3", x.currency, f.digits(app.mizan.core.math.Fx.formatRate(x.fxRateNanos)), x.baseCurrency) + "\n" + f.money(x.baseAmount, x.baseCurrency))
                if (x.tagIds.isNotEmpty()) Fact(t("Tags"), x.tagIds.mapNotNull { id -> s.tags.firstOrNull { it.id == id }?.name }.joinToString())
                if (x.taxDeductible) Fact(t("Tax"), t("Tax-deductible"))
                if (x.scope == app.mizan.core.domain.TxScope.BUSINESS) Fact(t("Used for"), t("Business or freelance"))
                SwitchRow(t("Pending"), x.status == TxStatus.PENDING) { vm.toggleStatus(x) }
            }
        }
        item(key = "note") { SectionCard(Modifier.widthIn(max = 720.dp)) { NoteEditor(x.note, "note") { vm.note(x, it) } } }
        if (x.splits.isNotEmpty()) item {
            SectionCard(Modifier.widthIn(max = 720.dp)) {
                CardTitle(t("Split"))
                x.splits.forEach { p ->
                    app.mizan.budget.ui.ListRow(if (p.excluded) t("Paid for others") else f.t(s.category(p.categoryId)?.name ?: "Uncategorized"), subtitle = listOfNotNull(if (p.excluded) s.category(p.categoryId)?.let { f.t(it.name) } else null, s.tags.firstOrNull { it.id == p.tagId }?.let { "#" + it.name }).joinToString(" · ").ifEmpty { null }, trailing = { MoneyText(p.amount, currency = x.currency) })
                    NoteEditor(p.note, "split_note_${p.id}", small = true) { vm.splitNote(p.id, p.note, it) }
                }
            }
        }
        if (x.type != TxType.ADJUSTMENT) item(key = "receipts") {
            SectionCard(Modifier.widthIn(max = 720.dp)) {
                CardTitle(t("Receipts"))
                // One scan after the other, each with its pages and its own warranty.
                receipts.groupBy { it.createdAt }.values.forEach { l -> ReceiptPages(l, vm::deletePhoto); DateBox(t("Warranty until"), l.firstNotNullOfOrNull { it.warrantyUntil }, Modifier.padding(vertical = 8.dp), clearable = true) { d -> vm.setWarranty(l, d) } }
                ScanButtons(scanner, t("Scan receipt"), attaching)
            }
        }
        if (x.type != TxType.ADJUSTMENT) item(key = "files") {
            SectionCard(Modifier.widthIn(max = 720.dp)) { CardTitle(t("Files and voice notes")); Files(FileOf.ENTRY, x.id) }
        }
        if (history.isNotEmpty()) item {
            SectionCard(Modifier.widthIn(max = 720.dp)) {
                CardTitle(t("Edit history"))
                history.forEach { h ->
                    fun show(v: String) = when (h.field) { "category" -> f.t(s.category(v.toLongOrNull())?.name ?: "Uncategorized"); "account" -> s.account(v.toLongOrNull())?.name ?: v; "status" -> f.t(if (v == "PENDING") "Pending" else "Cleared"); else -> v.ifBlank { "–" } }
                    val at = CalendarDate.fromUtcMillis(h.atUtcMillis, app.mizan.budget.data.Clock.offset(h.atUtcMillis))
                    Fact(f.t(h.field.replaceFirstChar { it.uppercase() }) + " · " + f.date(at), show(h.before) + " → " + show(h.after))
                }
            }
        }
    }
}

/** A note that is read and changed in the same place. Every kind of entry has one. */
@Composable
internal fun NoteEditor(note: String, tag: String, small: Boolean = false, onSave: (String) -> Unit) {
    var typing by rememberSaveable(note) { mutableStateOf<String?>(null) }
    val text = typing
    if (text == null) {
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = t("Edit")) { typing = note }.testTag(tag).heightIn(min = if (small) 40.dp else 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.EditNote, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Text(note.ifBlank { t("Add a note") }, Modifier.weight(1f), style = if (small) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, color = if (note.isBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
        return
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    OutlinedTextField(text, { typing = it.take(RoomLedgerRepository.NOTE) }, Modifier.fillMaxWidth().focusRequester(focus).testTag("${tag}_field"), label = { Text(t("Note")) }, shape = MaterialTheme.shapes.medium, minLines = 1, maxLines = 6)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton({ typing = null }) { Text(t("Cancel")) }
        TextButton({ typing = null; if (text.trim() != note) onSave(text.trim()) }, Modifier.testTag("${tag}_save")) { Text(t("Save")) }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, Modifier.weight(0.4f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(0.6f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

/** Marked as sensitive, so the keyboard and the clipboard preview do not show it. */
private fun copyAmount(context: android.content.Context, x: Transaction) {
    val clip = android.content.ClipData.newPlainText("", app.mizan.core.parsing.AmountParser.toPlain(app.mizan.core.math.MoneyMath.abs(x.amount), app.mizan.core.math.Currencies.of(x.currency).decimals))
    clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
    if (android.os.Build.VERSION.SDK_INT < 33) app.mizan.budget.ui.Messages.show("Amount copied")
}
