package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.HomeCard
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.t
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.DailyLine
import app.mizan.core.domain.uncategorized
import app.mizan.core.math.MoneyMath

/** "~18,500 IQD a day until your salary on 25 Jan", or plainly that nothing is left. Home, the widgets and the watch all say the same. */
@Composable
internal fun dailyAllowanceWords(s: FinanceState, left: Long = s.context.safe.total): String = allowanceText(s, fmt, left)

internal fun allowanceText(s: FinanceState, f: app.mizan.budget.ui.Formatter, left: Long = s.context.safe.total): String {
    val safe = s.context.safe
    val day = f.dayMonth(safe.nextSalary)
    return when {
        left == 0L && safe.input.atHand == 0L && safe.input.spent == 0L -> f.t("Add your salary to begin")
        left < 0 -> f.t("Over the limit by %1 until your salary on %2", f.money(-left), day)
        left == 0L -> f.t("Nothing left until your salary on %1", day)
        safe.nextSalary == s.today -> f.t("~%1 for today, your salary is due today", f.money(left))
        else -> f.t("~%1/day until salary on %2", f.money(left / safe.daysRemaining), day)
    }
}

/** "Nothing due today" or "Rent due in 2 days": one line, and never more than one. */
@Composable
internal fun dailyWords(s: FinanceState): String {
    val f = fmt; val safe = s.context.safe; val p = s.context.period
    val whole = MoneyMath.add(safe.input.spent, maxOf(0L, safe.total))
    val x = DailyLine.of(s.dueSoon, safe.total, maxOf(safe.input.income, safe.input.atHand), MoneyMath.ratioBps(safe.input.spent, whole) ?: 0, p.dayIndex(s.today) * 10_000L / p.days, s.today)
    return when (x.kind) {
        DailyLine.Kind.NO_INCOME -> t("Nothing due today")
        DailyLine.Kind.OVER -> if (safe.input.atHand <= 0L && safe.input.income == 0L) t("Add your salary to see what is safe to spend.") else t("Lower a limit or a savings goal to get back on track.")
        DailyLine.Kind.DUE_TODAY -> t("%1 is due today", f.t(x.name))
        DailyLine.Kind.SEVERAL_TODAY -> t("%1 bills are due today", f.digits("${x.days}"))
        DailyLine.Kind.DUE_SOON -> if (x.days == 1) t("%1 is due tomorrow", f.t(x.name)) else t("%1 is due in %2 days", f.t(x.name), f.digits("${x.days}"))
        DailyLine.Kind.AHEAD -> t("A little faster than planned. Nothing due today.")
        DailyLine.Kind.FINE -> t("You're on track. Nothing due today.")
    }
}

/** The sum behind the big figure, once, when the first income is there. */
@Composable
internal fun FormulaHint(s: FinanceState, onDone: () -> Unit) {
    val f = fmt; val x = s.context.safe.input
    val parts = listOfNotNull(f.money(x.atHand), x.upcomingBills.takeIf { it > 0 }?.let { "− " + f.money(it) + " " + t("bills") }, (x.savingsToGo + x.promised).takeIf { it > 0 }?.let { "− " + f.money(it) + " " + t("savings") }, x.fundsToGo.takeIf { it > 0 }?.let { "− " + f.money(it) + " " + t("for coming bills") })
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(MaterialTheme.shapes.medium).background(LocalContentColor.current.copy(alpha = 0.14f)).border(1.dp, LocalContentColor.current.copy(alpha = 0.35f), MaterialTheme.shapes.medium).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp).testTag("formula_hint")) {
        Text(t("How this is calculated"), style = MaterialTheme.typography.labelLarge)
        Text(parts.joinToString(" ") + " = " + f.money(s.context.safe.total), style = MaterialTheme.typography.bodyMedium)
        Text(t("Tap the big figure to see it again."), style = MaterialTheme.typography.bodySmall)
        Text(t("Got it"), Modifier.align(Alignment.End).offset(x = 12.dp).clip(MaterialTheme.shapes.small).clickable(onClick = onDone).testTag("formula_ok").padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
    }
}

/** A cloud with a green or an amber dot. Everything technical is one tap away. */
@Composable
internal fun BackupDot(c: AppSettings, onClick: () -> Unit) {
    val last = maxOf(c.lastAccountBackupAt, c.lastBackupAt, c.lastDriveBackupAt)
    val account = c.accountEmail.isNotEmpty()
    // Nobody who never wanted a backup is bothered with a sign.
    if (!account && last == 0L) return
    val good = if (account) c.accountReady && !c.accountProblem && !c.accountLoading && c.lastAccountBackupAt > 0 else Clock.now() - last < 35L * 86_400_000
    IconButton(onClick, Modifier.testTag("backup_dot")) {
        Box {
            Icon(Icons.Rounded.Cloud, if (good) t("Backed up") else t("Your backup needs you"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.align(Alignment.BottomEnd).offset(2.dp, 1.dp).size(10.dp).clip(CircleShape).background(if (good) moneyColors.income else moneyColors.warning).border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape))
        }
    }
}

@Composable
internal fun HideCardSheet(card: HomeCard, app: AppViewModel, s: FinanceState, onEdit: () -> Unit, onDismiss: () -> Unit) {
    val name = homeWidgets.firstOrNull { it.card == card } ?: return onDismiss()
    FormSheet(t(name.name), onDismiss) {
        Hint(t(name.about))
        NavRow(t("Hide"), Icons.Rounded.VisibilityOff, t("It waits under Edit Home")) {
            val before = s.settings.hiddenCards
            app.update { it.copy(hiddenCards = it.hiddenCards + card) }; onDismiss()
            Messages.show("Hidden", undo = { app.update { it.copy(hiddenCards = before) } })
        }
        NavRow(t("Edit Home"), Icons.Rounded.Edit) { onDismiss(); onEdit() }
    }
}

/** Once a week, and only if there is a ledger to look at. */
internal fun checkinDue(s: FinanceState): Boolean = s.transactions.size >= 5 && s.today.epochDay - s.settings.lastCheckin >= 7

/** Five seconds a week: what is still open, all in one place, instead of a notice for each. */
@Composable
internal fun CheckinCard(s: FinanceState, plan: PlanViewModel, app: AppViewModel, go: (String) -> Unit) {
    val f = fmt
    val waiting by plan.suggestions.collectAsStateWithLifecycle()
    val open = s.transactions.uncategorized().size
    val late = s.dueSoon.count { it.on < s.today }
    val nothing = open + waiting.size + late == 0
    SectionCard(Modifier.testTag("checkin")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (nothing) Icons.Rounded.CheckCircle else Icons.Rounded.Inbox, null, tint = if (nothing) moneyColors.income else MaterialTheme.colorScheme.primary)
            Text(if (nothing) t("All good this week") else t("Your week in five seconds"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            LinkButton({ app.update { it.copy(lastCheckin = s.today.epochDay.toLong()) } }, Modifier.testTag("checkin_done")) { Text(t("Done")) }
        }
        if (open > 0) ListRow(t("%1 entries without a category", f.digits("$open")), onClick = { go("inbox") }, trailing = { Text(t("Sort"), color = MaterialTheme.colorScheme.primary) })
        if (waiting.isNotEmpty()) ListRow(t("Bank alerts to review: %1", f.digits("${waiting.size}")), onClick = { go("review") })
        if (late > 0) ListRow(t("%1 bills are overdue", f.digits("$late")), onClick = { go("recurring") })
    }
}

/** Everything written down in a hurry. One tap on a category and the entry is done. */
@Composable
fun InboxScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val open = s.transactions.uncategorized()
    // The ones used most first, because most entries end up there.
    val used = androidx.compose.runtime.remember(s.transactions) { s.transactions.asSequence().take(400).mapNotNull { it.categoryId }.groupingBy { it }.eachCount() }
    val choices = s.activeCategories.filter { it.kind == CategoryKind.EXPENSE }.sortedByDescending { used[it.id] ?: 0 }.let { l -> l.filter { (used[it.id] ?: 0) > 0 } + l.filter { (used[it.id] ?: 0) == 0 && it.parentId == null } }.take(24)
    Screen(t("Without a category"), onBack) { inner ->
        ScreenList(inner) {
            if (open.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.CheckCircle, t("All sorted"), t("Save an expense without a category when you are busy. It waits here."), action = t("Back"), onAction = onBack) }
            else item(key = "hint") { Hint(t("%1 left. Tap where each one belongs.", f.digits("${open.size}"))) }
            items(open.size, key = { open[it].id }) { i ->
                val x = open[i]
                SectionCard(Modifier.animateItem().testTag("inbox_$i")) {
                    ListRow(x.payee.ifBlank { x.note }.ifBlank { t("Expense") }, subtitle = f.date(x.date), onClick = { go("tx/${x.id}") }, trailing = { MoneyText(x.amount, currency = x.currency) })
                    Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { choices.forEach { c -> app.mizan.budget.ui.Chip(f.t(c.name), icon = app.mizan.budget.ui.CategoryIcons.of(c.icon), modifier = Modifier.testTag("inbox_${i}_${c.name}")) { plan.sortEntry(x, c.id) } } }
                }
            }
        }
    }
}
