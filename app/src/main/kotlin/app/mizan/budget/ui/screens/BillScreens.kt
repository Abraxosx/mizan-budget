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
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import app.mizan.budget.data.FinanceState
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
import app.mizan.core.domain.SubscriptionInfo
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Period
import app.mizan.core.math.Recurrence
import app.mizan.core.math.TimeRanges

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
    val all = remember(s) { s.context.recurring.filter { it.id > 0 && it.subscription && it.type == TxType.EXPENSE } }
    val on = all.filter { it.active }.sortedBy { it.nextDate }
    val off = all.filter { !it.active }
    val yearly = on.sumOf { s.context.toBase(it.accountId, BillInsight.yearly(it.amount, it.recurrence)) }
    fun open(x: BillPreset?) { choosing = false; val r = s.freshBill(x, x?.let { f.t(it.name) }.orEmpty(), true); if (r == null) go("accounts") else editing = r to SubscriptionInfo(0, x?.key.orEmpty()) }
    Screen(t("Subscriptions"), onBack, help = HelpPage.SUBSCRIPTIONS, add = AddAction("Add a subscription", "add_subscription") { choosing = true }) { inner ->
        ScreenList(inner) {
            if (all.isEmpty()) {
                item(key = "none") { EmptyState(Icons.Rounded.Subscriptions, t("No subscriptions yet"), t("Tap what you pay for. You only add the price and the day.")) }
                item(key = "presets") { PresetPicker(BillPresets.subscriptions, onOwn = { open(null) }) { open(it) } }
                return@ScreenList
            }
            item(key = "sum") {
                HeroCard {
                    HeroText(t("Each month"))
                    BigMoney(yearly / 12, Modifier.testTag("subscriptions_month"), color = LocalContentColor.current)
                    HeroText(t("This costs you %1 per year.", f.money(yearly)), Modifier.testTag("subscriptions_year"))
                }
            }
            if (app.mizan.core.domain.SubscriptionAudit.idle(all, s.subscriptions, s.today).isNotEmpty()) item(key = "audit") { AuditCard(s, plan) }
            item(key = "calendar") { RenewalCalendar(s, on) { d -> on.firstOrNull { it.recurrence.nextOnOrAfter(d) == d }?.let { editing = it to (s.subscriptions[it.id] ?: SubscriptionInfo(it.id)) } } }
            on.forEach { r -> item(key = r.id) { SubscriptionRow(r, s, plan) { editing = r to (s.subscriptions[r.id] ?: SubscriptionInfo(r.id)) } } }
            if (off.isNotEmpty()) item(key = "paused") { SectionLabel(t("Paused")) }
            off.forEach { r -> item(key = r.id) { SubscriptionRow(r, s, plan) { editing = r to (s.subscriptions[r.id] ?: SubscriptionInfo(r.id)) } } }
        }
    }
    if (choosing) FormSheet(t("Add a subscription"), { choosing = false }) { PresetPicker(BillPresets.subscriptions, all.mapNotNull { s.subscriptions[it.id]?.preset?.ifEmpty { null } }.toSet(), { open(null) }) { open(it) } }
    editing?.let { (r, info) -> SubscriptionForm(r, info, s, plan) { editing = null } }
}

@Composable
private fun SubscriptionRow(r: RecurringItem, s: FinanceState, plan: PlanViewModel, onOpen: () -> Unit) {
    val f = fmt
    val info = s.subscriptions[r.id]
    val currency = s.account(r.accountId)?.currency ?: s.settings.baseCurrency
    val look = BillPresets.of(info?.preset.orEmpty()) ?: BillPresets.guess(r.name)
    SectionCard(onClick = onOpen) {
        ListRow(r.name, Modifier.testTag("sub_${r.name}"), subtitle = f.t(frequencyName(r.recurrence.frequency, r.recurrence.interval), f.digits("${r.recurrence.interval}")) + " · " + (if (!r.active) f.t("Paused") else f.t("next %1", f.dayHeading(r.nextDate, s.today))), leading = { CategoryDot(look?.icon ?: s.category(r.categoryId)?.icon, look?.color ?: s.category(r.categoryId)?.color ?: 0xFF577590.toInt()) }, trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.End) { Text(f.money(r.amount, currency), style = MaterialTheme.typography.titleSmall); Hint(t("%1 a year", f.money(BillInsight.yearly(r.amount, r.recurrence), currency))) }
                IconButton({ plan.pause(r, r.active) }, Modifier.testTag("pause_${r.name}")) { Icon(if (r.active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (r.active) t("Pause") else t("Resume")) }
            }
        })
        if (info?.inTrial(s.today) == true) Text(t("Free until %1. Then %2.", f.date(info.trialEnds!!), f.money(r.amount, currency)), color = moneyColors.warning, style = MaterialTheme.typography.bodyMedium)
        HikeText(s, r.id, currency)
    }
}

/** "Up from 5,000 to 7,000 since 1 Dec", or nothing. */
@Composable
internal fun HikeText(s: FinanceState, id: Long, currency: String) {
    val f = fmt
    s.hikes[id]?.let { h -> Text(t("Dearer by %1: %2 before, %3 now", f.percent(h.bps), f.money(h.before, currency), f.money(h.now, currency)), Modifier.testTag("hike_$id"), color = moneyColors.warning, style = MaterialTheme.typography.bodyMedium) }
}

/** The month as a grid. A day with a renewal is marked, and a tap opens it. */
@Composable
private fun RenewalCalendar(s: FinanceState, l: List<RecurringItem>, onDay: (CalendarDate) -> Unit) {
    val f = fmt
    var ahead by rememberSaveable { mutableStateOf(0) }
    val month = TimeRanges.monthOf(s.today.withDayClamped(1).plusMonths(ahead))
    val due = remember(l, month) { (0 until month.days).map { month.start.plusDays(it) }.associateWith { d -> if (d < s.today) emptyList() else l.filter { r -> r.nextDate <= d && (if (d == r.nextDate) true else r.recurrence.nextOnOrAfter(d) == d) } } }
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
        val sum = due.values.flatten().sumOf { s.context.toBase(it.accountId, it.amount) }
        Hint(if (sum == 0L) t("Nothing renews in the rest of this month.") else t("Still to come this month: %1", f.money(sum)))
    }
}

@Composable
private fun SubscriptionForm(r: RecurringItem, info: SubscriptionInfo, s: FinanceState, plan: PlanViewModel, onDismiss: () -> Unit) {
    val f = fmt
    var name by rememberSaveable { mutableStateOf(r.name) }
    var amount by rememberSaveable { mutableStateOf(r.amount.takeIf { it > 0 }) }
    var accountId by rememberSaveable { mutableStateOf(r.accountId) }
    var categoryId by rememberSaveable { mutableStateOf(r.categoryId) }
    var frequency by rememberSaveable { mutableStateOf(r.recurrence.frequency) }
    var interval by rememberSaveable { mutableStateOf(r.recurrence.interval) }
    var next by remember { mutableStateOf(r.nextDate) }
    var trial by rememberSaveable { mutableStateOf(info.trialEnds != null) }
    var ends by remember { mutableStateOf(info.trialEnds ?: s.today.plusDays(30)) }
    var remind by rememberSaveable { mutableStateOf(info.remindDays) }
    var auto by rememberSaveable { mutableStateOf(r.autoPost) }
    var note by rememberSaveable { mutableStateOf(r.note) }
    val currency = s.account(accountId)?.currency ?: s.settings.baseCurrency
    // The first payment is on the day on which the free time ends.
    val first = if (trial) ends else next
    val anchor = if (first == r.nextDate && r.id != 0L && frequency == r.recurrence.frequency && interval == r.recurrence.interval) r.recurrence.anchor else first
    val rhythm = Recurrence(frequency, interval, anchor, r.recurrence.until)
    FormSheet(if (r.id == 0L) t("Add a subscription") else t("Edit"), onDismiss, t("Save"), name.isNotBlank() && (amount ?: 0) > 0, {
        plan.saveSubscription(r.copy(name = name.trim(), amount = amount ?: 0, accountId = accountId, categoryId = categoryId, recurrence = rhythm, nextDate = first, autoPost = auto, subscription = true, note = note), info.copy(preset = info.preset.ifEmpty { BillPresets.guess(name)?.key.orEmpty() }, trialEnds = if (trial) ends else null, remindDays = remind), onDismiss)
    }, if (r.id == 0L) null else ({ plan.deleteSubscription(r, info); onDismiss() })) {
        TextBox(name, { name = it.take(60) }, t("Name"), Modifier.testTag("sub_name"))
        AmountBox(amount, { amount = it }, t("Price"), currency, Modifier.testTag("sub_amount"))
        (amount ?: 0).takeIf { it > 0 }?.let { Hint(t("This costs you %1 per year.", f.money(BillInsight.yearly(it, rhythm), currency)), Modifier.testTag("sub_year")) }
        ChoiceChips(listOf(Frequency.MONTHLY to 1, Frequency.YEARLY to 1, Frequency.MONTHLY to 3, Frequency.MONTHLY to 6, Frequency.WEEKLY to 1), frequency to interval, { (x, n) -> f.t(frequencyName(x, n), f.digits("$n")) }) { (x, n) -> frequency = x; interval = n }
        SwitchRow(t("Free trial"), trial, t("You are told two days and one day before it starts to cost money.")) { trial = it }
        if (trial) DateBox(t("The free time ends on"), ends) { d -> d?.let { ends = it } } else DateBox(t("Next payment"), next) { d -> d?.let { next = it } }
        Picker(t("Account"), s.activeAccounts, s.account(accountId), { it.name }) { a -> a?.let { accountId = it.id } }
        CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(categoryId), none = t("Uncategorized")) { categoryId = it?.id }
        Text(t("Remind me before it renews"), style = MaterialTheme.typography.titleSmall)
        ChoiceChips(listOf(0, 1, 2, 3, 7), remind, { if (it == 0) f.t("Never") else if (it == 1) f.t("1 day before") else f.t("%1 days before", f.digits("$it")) }) { remind = it }
        SwitchRow(t("Add it automatically"), auto, t("Otherwise it appears as pending and you confirm it")) { auto = it }
        TextBox(note, { note = it.take(500) }, t("Note for every entry (optional)"), singleLine = false)
        val old = s.prices[r.id].orEmpty().sortedByDescending { it.date }
        if (old.size > 1) SectionCard { CardTitle(t("Price until now")); old.take(6).forEach { p -> ListRow(f.date(p.date), trailing = { Text(f.money(p.amount, currency)) }) } }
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
