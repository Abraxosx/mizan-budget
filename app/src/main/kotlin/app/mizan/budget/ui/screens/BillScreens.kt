package app.mizan.budget.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.FinanceState
import app.mizan.budget.scan.ScanPage
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HSpace
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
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
import app.mizan.core.domain.BillInsight
import app.mizan.core.domain.BillPreset
import app.mizan.core.domain.BillPresets
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.RenewalReminders
import app.mizan.core.domain.Renewals
import app.mizan.core.domain.SalaryDates
import app.mizan.core.domain.SubscriptionInfo
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.TimeRanges
import org.koin.androidx.compose.koinViewModel

/** Pick instead of type. The last chip leads to an empty form. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PresetPicker(l: List<BillPreset>, taken: Set<String> = emptySet(), onOwn: () -> Unit, onPick: (BillPreset) -> Unit) {
    val f = fmt
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        l.filter { it.key !in taken }.forEach { x -> Chip(f.t(x.name), icon = CategoryIcons.of(x.icon), modifier = Modifier.testTag("preset_${x.key}")) { onPick(x) } }
        Chip(t("Something else"), icon = Icons.Rounded.Add, modifier = Modifier.testTag("preset_own"), onClick = onOwn)
    }
}

private fun FinanceState.freshBill(x: BillPreset?, name: String, subscription: Boolean): RecurringItem? = (activeAccounts.firstOrNull { it.type.liquid && !it.savings } ?: activeAccounts.firstOrNull())?.let { a ->
    RecurringItem(name = name, type = TxType.EXPENSE, amount = 0, accountId = a.id, categoryId = x?.let { BillPresets.categoryFor(it, activeCategories) }, recurrence = Recurrence(x?.frequency ?: Frequency.MONTHLY, x?.every ?: 1, today), nextDate = today, subscription = subscription)
}

/** Everything that renews by itself: what it costs, when it renews, and what became dearer. */
@Composable
fun SubscriptionsScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    var editing by remember { mutableStateOf<Pair<RecurringItem, SubscriptionInfo>?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var renewing by remember { mutableStateOf<RecurringItem?>(null) }
    val all = remember(s) { s.context.recurring.filter { it.id > 0 && it.subscription && it.type == TxType.EXPENSE } }
    val on = all.filter { it.active }.sortedBy { it.nextDate }
    val off = all.filter { !it.active }
    val yearly = on.sumOf { s.context.toBase(it.accountId, BillInsight.yearly(it.amount, it.recurrence)) }
    val drafts = org.koin.compose.koinInject<app.mizan.budget.data.FormDrafts>()
    fun add() { if (drafts.read("subscription:0") != null) s.freshBill(null, "", true)?.let { editing = it to SubscriptionInfo(0) } else choosing = true }
    fun open(x: BillPreset?) { choosing = false; val r = s.freshBill(x, x?.let { f.t(it.name) }.orEmpty(), true); if (r == null) go("accounts") else editing = r to SubscriptionInfo(0, x?.key.orEmpty()) }
    Screen(t("Subscriptions"), onBack, help = HelpPage.SUBSCRIPTIONS, add = AddAction("Add a subscription", "add_subscription") { add() }) { inner ->
        ScreenList(inner) {
            if (editing == null) item(key = "draft") { app.mizan.budget.ui.DraftCard("subscription:0") { add() } }
            if (all.isEmpty()) {
                item(key = "none") { EmptyState(Icons.Rounded.Subscriptions, t("No subscriptions yet"), t("Tap what you pay for. You only add the price and the day.")) }
                item(key = "presets") { PresetPicker(BillPresets.subscriptions, onOwn = { open(null) }) { open(it) } }
                return@ScreenList
            }
            item(key = "sum") {
                HeroCard {
                    HeroText(t("Each month"))
                    s.shown("subscriptions", yearly / 12, s.settings.baseCurrency).let { (v, c) -> BigMoney(v, Modifier.testTag("subscriptions_month"), currency = c, color = LocalContentColor.current) }
                    HeroText(t("This costs you %1 per year.", app.mizan.budget.ui.sectionMoney(s, "subscriptions", yearly, s.settings.baseCurrency)), Modifier.testTag("subscriptions_year"))
                }
                Row(Modifier.padding(top = 10.dp)) { app.mizan.budget.ui.ViewCurrency("subscriptions", s, go) }
            }
            if (app.mizan.core.domain.SubscriptionAudit.idle(all, s.subscriptions, s.today).isNotEmpty()) item(key = "audit") { AuditCard(s, plan) }
            // What is over asks first, one tap away from being paid again.
            off.filter { Renewals.over(it, s.subscriptions[it.id], s.today) }.forEach { r ->
                item(key = "over${r.id}") {
                    SectionCard(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.testTag("over_${r.name}")) {
                        Text(t("%1 has ended", r.name), style = MaterialTheme.typography.titleSmall)
                        Text(t("It was paid until %1.", f.date(s.subscriptions.getValue(r.id).endsOn!!)), style = MaterialTheme.typography.bodyMedium)
                        Button({ renewing = r }, Modifier.padding(top = 8.dp).heightIn(min = 48.dp).testTag("renew_${r.name}")) { Text(t("Reactivate")) }
                    }
                }
            }
            item(key = "calendar") { RenewalCalendar(s, on) { d -> on.firstOrNull { d in renewalDays(it, s.subscriptions[it.id], d) }?.let { editing = it to (s.subscriptions[it.id] ?: SubscriptionInfo(it.id)) } } }
            on.forEach { r -> item(key = r.id) { SubscriptionRow(r, s, plan, { renewing = r }) { editing = r to (s.subscriptions[r.id] ?: SubscriptionInfo(r.id)) } } }
            if (off.isNotEmpty()) item(key = "paused") { SectionLabel(t("Paused or ended")) }
            off.forEach { r -> item(key = r.id) { SubscriptionRow(r, s, plan, { renewing = r }) { editing = r to (s.subscriptions[r.id] ?: SubscriptionInfo(r.id)) } } }
        }
    }
    renewing?.let { r -> RenewDialog(r, s, plan) { renewing = null } }
    if (choosing) FormSheet(t("Add a subscription"), { choosing = false }) { PresetPicker(BillPresets.subscriptions, all.mapNotNull { s.subscriptions[it.id]?.preset?.ifEmpty { null } }.toSet(), { open(null) }) { open(it) } }
    editing?.let { (r, info) -> app.mizan.budget.ui.DraftForm("subscription:${r.id}") { d -> SubscriptionForm(r, info, s, plan, { d.done { editing = null } }) { d.leave { editing = null } } } }
}

@Composable
private fun SubscriptionRow(r: RecurringItem, s: FinanceState, plan: PlanViewModel, onRenew: () -> Unit, onOpen: () -> Unit) {
    val f = fmt
    val info = s.subscriptions[r.id]
    val currency = r.foreign?.currency ?: s.account(r.accountId)?.currency ?: s.settings.baseCurrency
    val price = r.foreign?.amount ?: r.amount
    fun money(v: Long) = s.shown("subscriptions", v, currency).let { (a, c) -> f.money(a, c) }
    val look = BillPresets.of(info?.preset.orEmpty()) ?: BillPresets.guess(r.name)
    SectionCard(Modifier.testTag("sub_${r.name}"), onClick = onOpen) {
        ListRow(r.name, subtitle = f.t(frequencyName(r.recurrence.frequency, r.recurrence.interval), f.digits("${r.recurrence.interval}")) + " · " + (if (!r.active) (info?.endsOn?.takeIf { info.pausedOn == null }?.let { d -> if (d > s.today) f.t("Paid until %1", f.date(d)) else f.t("Ended on %1", f.date(d)) } ?: f.t("Paused")) + " · " + f.t("next %1", f.dayHeading(r.nextDate, s.today)) else if (Renewals.pays(r)) f.t("next %1", f.dayHeading(r.nextDate, s.today)) else f.t("no payment before it ends")), leading = { CategoryDot(look?.icon ?: s.category(r.categoryId)?.icon, look?.color ?: s.category(r.categoryId)?.color ?: 0xFF577590.toInt()) }, trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.End) { Text(money(price), style = MaterialTheme.typography.titleSmall); Hint(t("%1 a year", money(BillInsight.yearly(price, r.recurrence)))) }
                IconButton({ if (r.active) plan.pause(r, true) else onRenew() }, Modifier.testTag("pause_${r.name}")) { Icon(if (r.active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (r.active) t("Pause") else t("Resume")) }
            }
        })
        if (info?.inTrial(s.today) == true) Text(t("Free until %1. Then %2.", f.date(info.trialEnds!!), money(price)), color = moneyColors.warning, style = MaterialTheme.typography.bodyMedium)
        if (r.active && info?.endsOn != null) Hint(t("Ends on %1", f.date(info.endsOn!!)))
        HikeText(s, r.id, currency)
    }
}

/** Two ways to switch it on again: with a payment today, or exactly as it stands with the day that was chosen. */
@Composable
private fun RenewDialog(r: RecurringItem, s: FinanceState, plan: PlanViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val info = s.subscriptions[r.id] ?: SubscriptionInfo(r.id)
    val price = f.money(r.foreign?.amount ?: r.amount, r.foreign?.currency ?: s.account(r.accountId)?.currency ?: s.settings.baseCurrency, reveal = true)
    val (paid, fresh) = remember(r, info) { Renewals.renew(r, info, s.today) }
    var next by rememberSaveable(stateSaver = app.mizan.budget.ui.DateSaver) { mutableStateOf(Renewals.nextOf(r, s.today)) }
    FormSheet(t("Reactivate %1", r.name), onDismiss) {
        DateBox(t("Next payment"), next, Modifier.testTag("renew_next")) { d -> d?.let { next = it } }
        Button({ plan.renew(r, info, pay = false, on = next); onDismiss() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("renew_free")) { Text(t("Only reactivate")) }
        Hint(t("Nothing is written down. The next payment stays on %1.", f.date(next)))
        OutlinedButton({ plan.renew(r, info); onDismiss() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("renew_pay")) { Text(t("Reactivate and add %1", price)) }
        Hint(if (fresh.endsOn != null) t("It is then paid until %1.", f.date(fresh.endsOn!!)) else t("The next payment is then on %1.", f.date(paid.nextDate)))
    }
}

/** The days in the month of [day] on which something happens: the payments, and the end. */
private fun renewalDays(r: RecurringItem, info: SubscriptionInfo?, day: CalendarDate): Set<CalendarDate> {
    val month = TimeRanges.monthOf(day)
    val from = maxOf(month.start, r.nextDate)
    val paid = if (from > month.end) emptyList() else r.recurrence.occurrencesIn(Period(from, month.end)) + listOfNotNull(r.nextDate.takeIf { it in month && Renewals.pays(r) })
    return (paid + listOfNotNull(info?.endsOn?.takeIf { it in month })).toSet()
}

/** "Up from 5,000 to 7,000 since 1 Dec", or nothing. */
@Composable
internal fun HikeText(s: FinanceState, id: Long, currency: String) {
    val f = fmt
    s.hikes[id]?.let { h -> Text(t("Up by %1: %2 before, %3 now", f.percent(h.bps), f.money(h.before, currency), f.money(h.now, currency)), Modifier.testTag("hike_$id"), color = moneyColors.warning, style = MaterialTheme.typography.bodyMedium) }
}

/** The month as a grid. A day with a renewal is marked, and a tap opens it. */
@Composable
private fun RenewalCalendar(s: FinanceState, l: List<RecurringItem>, onDay: (CalendarDate) -> Unit) {
    val f = fmt
    var ahead by rememberSaveable { mutableStateOf(0) }
    val month = TimeRanges.monthOf(s.today.withDayClamped(1).plusMonths(ahead))
    val due = remember(l, month) { (0 until month.days).map { month.start.plusDays(it) }.let { days -> val on = l.associateWith { r -> renewalDays(r, s.subscriptions[r.id], month.start) }; days.associateWith { d -> if (d < s.today) emptyList() else l.filter { d in on.getValue(it) } } } }
    SectionCard(Modifier.testTag("renewal_calendar")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f.month(month.start), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (ahead > 0) Chip(t("Before")) { ahead-- }
            HSpace(6.dp)
            if (ahead < 11) Chip(t("Next month"), modifier = Modifier.testTag("calendar_next")) { ahead++ }
        }
        val first = (month.start.weekday.ordinal - s.settings.firstWeekday.ordinal + 7) % 7
        (0 until (first + month.days + 6) / 7).forEach { w ->
            Row(Modifier.fillMaxWidth()) {
                (0 until 7).forEach { i ->
                    val n = w * 7 + i - first
                    Box(Modifier.weight(1f).heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
                        if (n in 0 until month.days) {
                            val d = month.start.plusDays(n)
                            val has = due[d].orEmpty().isNotEmpty()
                            Box(Modifier.size(36.dp).clip(CircleShape).then(if (has) Modifier.background(MaterialTheme.colorScheme.primaryContainer).clickable(onClickLabel = due[d]!!.joinToString { it.name }) { onDay(d) } else Modifier), contentAlignment = Alignment.Center) {
                                Text(f.digits("${d.day}"), textAlign = TextAlign.Center, style = if (d == s.today) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall, color = if (has) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        val sum = due.entries.sumOf { (d, x) -> x.filter { Renewals.pays(it) && d != s.subscriptions[it.id]?.endsOn }.sumOf { s.context.toBase(it.accountId, it.amount) } }
        Hint(if (sum == 0L) t("Nothing renews in the rest of this month.") else t("Still to come this month: %1", f.money(sum)))
    }
}

@Composable
private fun SubscriptionForm(r: RecurringItem, info: SubscriptionInfo, s: FinanceState, plan: PlanViewModel, onDone: () -> Unit, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable(key = "name") { mutableStateOf(r.name) }
    var amount by rememberSaveable(key = "amount") { mutableStateOf((r.foreign?.amount ?: r.typed ?: r.amount).takeIf { it > 0 }) }
    var own by rememberSaveable(key = "own") { mutableStateOf(r.foreign?.currency) }
    var running by rememberSaveable(key = "running") { mutableStateOf(r.active || Renewals.over(r, info, s.today)) }
    var accountId by rememberSaveable(key = "accountId") { mutableStateOf(r.accountId) }
    var categoryId by rememberSaveable(key = "categoryId") { mutableStateOf(r.categoryId) }
    var frequency by rememberSaveable(key = "frequency") { mutableStateOf(r.recurrence.frequency) }
    var interval by rememberSaveable(key = "interval") { mutableStateOf(r.recurrence.interval) }
    var next by rememberSaveable(stateSaver = app.mizan.budget.ui.DateSaver, key = "next") { mutableStateOf(r.nextDate) }
    var trial by rememberSaveable(key = "trial") { mutableStateOf(info.inTrial(s.today)) }
    var ends by rememberSaveable(stateSaver = app.mizan.budget.ui.DateSaver, key = "ends") { mutableStateOf(info.trialEnds?.takeIf { it >= s.today } ?: s.today.plusDays(30)) }
    var length by rememberSaveable(key = "length") { mutableStateOf("") }
    var unit by rememberSaveable(key = "unit") { mutableStateOf(app.mizan.core.domain.TrialUnit.DAYS) }
    var custom by rememberSaveable(key = "custom") { mutableStateOf(false) }
    var remind by rememberSaveable(key = "remind") { mutableStateOf(info.reminders.toList()) }
    // A new one takes its payments out of the account by itself. Somebody who confirms by hand switches that off.
    var auto by rememberSaveable(key = "auto") { mutableStateOf(r.autoPost || r.id == 0L) }
    var limited by rememberSaveable(key = "limited") { mutableStateOf(info.endsOn != null) }
    var until by rememberSaveable(stateSaver = app.mizan.budget.ui.DateSaver, key = "until") { mutableStateOf(info.endsOn ?: r.recurrence.copy(anchor = r.nextDate, until = null).occurrence(1)) }
    val extras = koinViewModel<ExtrasViewModel>()
    val reading by extras.readingInvoice.collectAsStateWithLifecycle()
    var pages by remember { mutableStateOf<List<ScanPage>>(emptyList()) }
    var paid by remember { mutableStateOf<CalendarDate?>(null) }
    var book by rememberSaveable(key = "book") { mutableStateOf(true) }
    var days by rememberSaveable(key = "days") { mutableStateOf<String?>(null) }
    var note by rememberSaveable(key = "note") { mutableStateOf(r.note) }
    val here = s.account(accountId)?.currency ?: s.settings.baseCurrency
    val currency = own ?: here
    // The first payment is on the day on which the free time ends.
    val first = if (trial) ends else next
    val anchor = if (first == r.nextDate && r.id != 0L && frequency == r.recurrence.frequency && interval == r.recurrence.interval) r.recurrence.anchor else first
    val rhythm = Recurrence(frequency, interval, anchor)
    // Whatever the invoice says is filled in, and stays open to change.
    fun invoice(l: List<ScanPage>) {
        pages = l
        extras.readInvoice(l, currency) { x ->
            x.service?.let { if (name.isBlank() || r.id == 0L && info.preset.isEmpty()) name = it }
            // The invoice says in which currency it is paid, and that is kept.
            x.amount?.let { a -> amount = a; if (x.currency != currency) own = x.currency.takeIf { it != here } }
            if (x.yearly) { frequency = Frequency.YEARLY; interval = 1 }
            paid = x.paid?.takeIf { it <= s.today }
            val beat = Recurrence(if (x.yearly) Frequency.YEARLY else frequency, if (x.yearly) 1 else interval, x.paid ?: s.today)
            x.until?.let { until = it; limited = !x.renews }
            (x.until ?: x.paid?.let { beat.nextOnOrAfter(s.today.plusDays(1)) })?.let { next = it; trial = false }
            if (x.amount == null && x.service == null) Messages.show("Nothing could be read. Type what the invoice says.")
        }
    }
    val scan = rememberScanner(::invoice)
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) extras.bringInvoice(uri, ::invoice) }
    FormSheet(if (r.id == 0L) t("Add a subscription") else t("Edit"), onDismiss, t("Save"), name.isNotBlank() && (amount ?: 0) > 0, {
        val x = info.copy(preset = info.preset.ifEmpty { BillPresets.guess(name)?.key.orEmpty() }, trialEnds = if (trial) ends else null, endsOn = if (trial) info.endsOn else until.takeIf { limited }, remindDays = remind.maxOrNull() ?: 0, reminders = remind.toSet())
        val x2 = if (running) x.copy(pausedOn = null) else x.copy(pausedOn = info.pausedOn ?: s.today)
        plan.saveSubscription(
            r.copy(name = name.trim(), amount = own?.let { s.convert(amount ?: 0, it, here) } ?: amount ?: 0, typed = null, foreign = own?.takeIf { it != here }?.let { app.mizan.core.domain.Foreign(amount ?: 0, it) }, accountId = accountId, categoryId = categoryId, recurrence = rhythm, nextDate = first, autoPost = auto, subscription = true, note = note, active = running),
            if (r.id == 0L) x else x2, paid?.takeIf { book && pages.isNotEmpty() }, { id -> if (pages.isNotEmpty()) extras.keepInvoice(pages, id) }, onDone,
        )
    }, if (r.id == 0L) null else ({ plan.deleteSubscription(r, info); onDone() })) {
        Text(t("Have a receipt or an invoice? Mizan fills this in from it."), style = MaterialTheme.typography.bodyMedium)
        ScanButtons(scan, if (reading) t("Reading…") else t("Photo of the invoice"), reading)
        TextButton({ pick.launch(arrayOf("application/pdf", "image/*")) }, Modifier.testTag("sub_pdf"), enabled = !reading) { Icon(Icons.Rounded.AttachFile, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(t("Choose a PDF or a picture")) }
        if (pages.isNotEmpty()) ScanStrip(pages, { at -> scan.edit(pages, at) }) { pages = emptyList(); paid = null }
        paid?.takeIf { pages.isNotEmpty() && (amount ?: 0) > 0 }?.let { d -> SwitchRow(t("Write it down as paid"), book, t("%1 on %2, tied to this subscription", f.money(amount ?: 0, currency, reveal = true), f.date(d))) { book = it } }
        TextBox(name, { name = it.take(60) }, t("Name"), Modifier.testTag("sub_name"))
        AmountBox(amount, { amount = it }, t("Price"), currency, Modifier.testTag("sub_amount"))
        (amount ?: 0).takeIf { it > 0 }?.let { Hint(t("This costs you %1 per year.", f.money(BillInsight.yearly(it, rhythm), currency)), Modifier.testTag("sub_year")) }
        app.mizan.budget.ui.CurrencyChips(currency, s, here, "sub_currency") { own = it.takeIf { c -> c != here } }
        ChoiceChips(listOf(Frequency.MONTHLY to 1, Frequency.YEARLY to 1, Frequency.MONTHLY to 3, Frequency.MONTHLY to 6, Frequency.WEEKLY to 1), frequency to interval, { (x, n) -> f.t(frequencyName(x, n), f.digits("$n")) }) { (x, n) -> frequency = x; interval = n }
        SwitchRow(t("Free trial"), trial, t("You are told two days and one day before it starts to cost money.")) { trial = it }
        if (trial) {
            Text(t("How long is it free?"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                app.mizan.core.domain.TrialUnit.READY.forEach { (n, u) -> Chip(trialText(n, u), !custom && ends == u.end(s.today, n), modifier = Modifier.testTag("trial_$n")) { custom = false; ends = u.end(s.today, n) } }
                Chip(t("Other"), custom, Icons.Rounded.Add, Modifier.testTag("trial_own")) { custom = true }
            }
            if (custom) {
                fun set(n: String, u: app.mizan.core.domain.TrialUnit) { length = n; unit = u; n.toIntOrNull()?.takeIf { it > 0 }?.let { ends = u.end(s.today, it) } }
                TextBox(length, { set(it.filter(Char::isDigit).take(3), unit) }, t("How many"), Modifier.testTag("trial_length"), androidx.compose.ui.text.input.KeyboardType.Number)
                ChoiceChips(app.mizan.core.domain.TrialUnit.entries.toList(), unit, { f.t(when (it) { app.mizan.core.domain.TrialUnit.DAYS -> "days"; app.mizan.core.domain.TrialUnit.WEEKS -> "weeks"; app.mizan.core.domain.TrialUnit.MONTHS -> "months" }) }) { set(length, it) }
            }
            DateBox(t("The free time ends on"), ends, Modifier.testTag("trial_ends")) { d -> d?.let { ends = it; custom = false } }
        } else {
            DateBox(t("Next payment"), next, Modifier.testTag("sub_next")) { d -> d?.let { next = it } }
            SwitchRow(t("It has an end date"), limited, t("Mizan reminds you before it, and one tap renews it.")) { limited = it }
            if (limited) DateBox(t("It ends or has to be renewed on"), until, Modifier.testTag("sub_ends")) { d -> d?.let { until = it } }
        }
        if (r.id != 0L) SwitchRow(t("Active"), running, t("Switched off, it is paused: nothing is paid, and every day you set here stays.")) { running = it }
        Picker(t("Account"), s.activeAccounts, s.account(accountId), { it.name }) { a -> a?.let { accountId = it.id } }
        CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(categoryId), none = t("Uncategorized")) { categoryId = it?.id }
        Text(if (limited && !trial) t("Remind me before it ends") else t("Remind me before it renews"), style = MaterialTheme.typography.titleSmall)
        Hint(t("Choose as many as you like."))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (RenewalReminders.CHOICES + remind).distinct().sortedDescending().forEach { d ->
                Chip(if (d == 0) t("The same morning") else if (d == 1) t("1 day before") else t("%1 days before", f.digits("$d")), d in remind, modifier = Modifier.testTag("remind_$d")) { remind = if (d in remind) remind - d else remind + d }
            }
            Chip(t("Other"), icon = Icons.Rounded.Add, modifier = Modifier.testTag("remind_own")) { days = "" }
        }
        days?.let { v ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextBox(v, { days = it.filter(Char::isDigit).take(2) }, t("Days before"), Modifier.weight(1f), androidx.compose.ui.text.input.KeyboardType.Number)
                Button({ v.toIntOrNull()?.takeIf { it in 0..60 }?.let { remind = (remind + it).distinct() }; days = null }, Modifier.heightIn(min = 52.dp)) { Text(t("Add")) }
            }
        }
        SwitchRow(t("Take each payment out by itself"), auto, t("On the day it is due, it is an entry of your account. Otherwise it waits for you to confirm it.")) { auto = it }
        TextBox(note, { note = it.take(500) }, t("Note for every entry (optional)"), singleLine = false)
        if (r.id != 0L) { Text(t("Receipts and files"), style = MaterialTheme.typography.titleSmall); Files(FileOf.SUBSCRIPTION, r.id, extras) }
        val old = s.prices[r.id].orEmpty().sortedByDescending { it.date }
        if (old.size > 1) SectionCard { CardTitle(t("Price until now")); old.take(6).forEach { p -> ListRow(f.date(p.date), trailing = { Text(f.money(p.amount, currency)) }) } }
    }
}

@Composable
private fun trialText(n: Int, u: app.mizan.core.domain.TrialUnit): String = when (u) { app.mizan.core.domain.TrialUnit.DAYS -> t("%1 days", fmt.digits("$n")); app.mizan.core.domain.TrialUnit.WEEKS -> t("%1 weeks", fmt.digits("$n")); app.mizan.core.domain.TrialUnit.MONTHS -> t("%1 months", fmt.digits("$n")) }

/** "Is your salary in today, or when will it arrive?" Two buttons, and a day when it is late. */
@Composable
fun SalaryQuestion(s: FinanceState, app: app.mizan.budget.ui.AppViewModel, onDismiss: () -> Unit, onArrived: () -> Unit) {
    var other by rememberSaveable { mutableStateOf(false) }
    val f = fmt
    fun later(d: CalendarDate) {
        app.update { it.copy(nextSalaryPromptDate = d.epochDay, salaryAskedOn = s.today.epochDay) }
        Messages.show("Mizan asks again on that day"); onDismiss()
    }
    FormSheet(t("Is your salary in today, or when will it arrive?"), onDismiss) {
        if (!other) {
            Button(onArrived, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("salary_here")) { Text(t("Arrived today")) }
            OutlinedButton({ other = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("salary_other")) { Text(t("Different date")) }
        } else {
            Text(t("When will it arrive?"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..7).forEach { n -> val d = s.today.plusDays(n); Chip(if (n == 1) t("Tomorrow") else f.date(d), modifier = Modifier.testTag("salary_in_$n")) { later(d) } }
            }
            DayOfMonth(s.today) { later(it) }
            DateBox(t("Another day"), null, Modifier.testTag("salary_day")) { d -> if (d != null && d > s.today) later(d) }
        }
        Hint(t("Until then, the daily amount on Home lasts to the day you give."))
    }
}

/** "26" is enough: it is the next 26th. */
@Composable
private fun DayOfMonth(today: CalendarDate, onDay: (CalendarDate) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val day = remember(text) { SalaryDates.next(text, today) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextBox(text, { text = it.take(2) }, t("Day of the month, such as 26"), Modifier.weight(1f).testTag("salary_number"), androidx.compose.ui.text.input.KeyboardType.Number)
        Button({ day?.let(onDay) }, Modifier.heightIn(min = 52.dp).testTag("salary_number_ok"), enabled = day != null) { Text(day?.let { fmt.date(it) } ?: t("Save")) }
    }
}

/** The day the salary comes: one sheet, everything ticked that is due, one button. */
@Composable
fun PaydaySheet(s: FinanceState, plan: PlanViewModel, onDismiss: () -> Unit) {
    val f = fmt
    var amount by rememberSaveable { mutableStateOf(s.payday().amount.takeIf { it > 0 }) }
    val p = remember(s, amount) { s.payday(amount ?: 0) }
    var accountId by rememberSaveable { mutableStateOf(p.accountId) }
    val choice = remember { mutableStateMapOf<String, Boolean>() }
    fun on(key: String, first: Boolean) = choice[key] ?: first
    val steps = p.steps.filter { on(it.key, it.on) }
    val currency = s.account(accountId)?.currency ?: s.settings.baseCurrency
    val here = accountId?.let { s.context.toBase(it, amount ?: 0) } ?: 0L
    val gone = steps.sumOf { s.context.toBase(it.accountId, it.amount) }
    FormSheet(t("Payday"), onDismiss, t("Do all of it"), (amount ?: 0) > 0 && accountId != null, { plan.payday(amount!!, accountId!!, p.categoryId, p.payee, steps, f.t("Savings"), onDismiss) }) {
        AmountBox(amount, { amount = it }, t("Salary"), currency, Modifier.testTag("payday_amount"))
        Picker(t("Account"), s.activeAccounts.filter { it.type.liquid }, s.account(accountId), { it.name }) { a -> a?.let { accountId = it.id } }
        if (p.steps.isEmpty()) Hint(t("Nothing is due before the next payday."))
        else Text(t("Paid and put aside with it"), style = MaterialTheme.typography.titleSmall)
        p.steps.forEach { x ->
            Row(Modifier.fillMaxWidth().clickable { choice[x.key] = !on(x.key, x.on) }.heightIn(min = 48.dp).testTag("payday_${x.key}"), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(on(x.key, x.on), { choice[x.key] = it })
                Text(f.t(x.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(f.money(x.amount, s.account(x.accountId)?.currency ?: currency), style = MaterialTheme.typography.titleSmall)
            }
        }
        if (p.limits.isNotEmpty()) {
            Text(t("Limits that follow your income"), style = MaterialTheme.typography.titleSmall)
            p.limits.forEach { (n, v) -> Row { Text(f.t(n), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(f.money(v), style = MaterialTheme.typography.bodyMedium) } }
        }
        Row(Modifier.padding(top = 4.dp)) { Text(t("Left after that"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Text(f.money(here - gone), Modifier.testTag("payday_left"), style = MaterialTheme.typography.titleSmall, color = if (here < gone) moneyColors.expense else moneyColors.income) }
    }
}
