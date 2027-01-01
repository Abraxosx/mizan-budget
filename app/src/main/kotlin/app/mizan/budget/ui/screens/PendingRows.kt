package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.Button
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.LinkButton
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.BillPresets
import app.mizan.core.domain.DueBill

private const val NEAR = 7
// The same day of the next month is in it too.
internal const val PENDING_DAYS = 32

/** What waits to be paid, on top of the entries: subscriptions, bills, installments, mortgages and debts. One tap pays a row. */
@Composable
fun PendingCard(s: FinanceState, plan: PlanViewModel, go: (String) -> Unit) {
    val f = fmt
    var all by rememberSaveable { mutableStateOf(false) }
    var open by remember { mutableStateOf<DueBill?>(null) }
    val month = remember(s) { s.pending(PENDING_DAYS) }
    if (month.isEmpty()) return
    val near = remember(month) { month.filter { it.on <= s.today.plusDays(NEAR - 1) } }
    // At least the next one, so that nobody wonders where it is.
    val shown = if (all) month else near.ifEmpty { month.take(1) }
    SectionCard(Modifier.padding(vertical = 8.dp).testTag("pending_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("Waiting to be paid"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(f.money(-shown.sumOf { s.context.toBase(it.accountId, it.amount) }), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        shown.forEach { b -> androidx.compose.runtime.key(b.key) { PendingRow(b, s, { open = b }) { if (s.plan(b)?.let { s.currencyOf(it) != s.account(b.accountId)?.currency } == true) open = b else plan.payPending(b) } } }
        if (month.size > shown.size || all) LinkButton({ all = !all }, Modifier.testTag("pending_all")) { Text(if (all) t("Show less") else t("Show the whole month (%1)", f.digits("${month.size}"))) }
    }
    open?.let { b -> s.plan(b)?.let { InstallmentPaySheet(it, s, org.koin.androidx.compose.koinViewModel()) { open = null } } ?: PendingSheet(b, s, { open = null; go(b.route) }, { open = null }) { account, amount -> plan.payPending(b, account, amount); open = null } }
}

@Composable
private fun PendingRow(b: DueBill, s: FinanceState, onOpen: () -> Unit, onPay: () -> Unit) {
    val f = fmt
    val currency = s.account(b.accountId)?.currency ?: s.settings.baseCurrency
    val look = BillPresets.guess(b.name)
    ListRow(
        b.name, Modifier.testTag("pending_${b.name}"), onClick = onOpen, subtitle = f.dayHeading(b.on, s.today) + " · " + f.money(b.amount, currency),
        leading = { when { look != null -> CategoryDot(look.icon, look.color); b.key[0] == 'i' -> IconTile(Icons.Rounded.CreditScore, 0xFF4B6FA5); b.key[0] == 'c' -> IconTile(Icons.Rounded.Groups, 0xFF2A9D8F); b.key[0] == 'd' -> IconTile(Icons.Rounded.MoneyOff, 0xFFB5545C); else -> IconTile(Icons.Rounded.EventRepeat, 0xFF577590) } },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = MaterialTheme.shapes.small, color = moneyColors.warning.copy(alpha = 0.16f)) { Text(t("Pending"), Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, color = moneyColors.warning) }
                Button(onPay, Modifier.heightIn(min = 40.dp).testTag("pay_now_${b.name}")) { Text(t("Pay")) }
            }
        },
    )
}

private fun FinanceState.plan(b: DueBill) = if (b.key[0] == 'i') installments.firstOrNull { "i${it.id}" == b.key } else null

/** The same payment with another account or another amount. */
@Composable
private fun PendingSheet(b: DueBill, s: FinanceState, onMore: () -> Unit, onDismiss: () -> Unit, onPay: (Long, Long?) -> Unit) {
    val f = fmt
    var account by rememberSaveable { mutableStateOf(b.accountId) }
    val from = s.account(b.accountId)?.currency ?: s.settings.baseCurrency
    val to = s.account(account)?.currency ?: from
    val worth = if (to == from) b.amount else s.convert(b.amount, from, to)
    var amount by rememberSaveable(to) { mutableStateOf(worth) }
    // The size of a part is fixed by its plan. A bill can cost something else this time.
    val free = b.key[0] == 'r' || b.key[0] == 'p'
    FormSheet(b.name, onDismiss, t("Pay"), if (free) (amount ?: 0) > 0 else worth != null, { onPay(account, amount.takeIf { free && it != worth }) }) {
        Text(f.dayHeading(b.on, s.today), style = MaterialTheme.typography.titleSmall)
        if (free) AmountBox(amount, { amount = it }, t("Amount"), to, Modifier.testTag("pending_amount")) else Text(f.money(worth ?: b.amount, if (worth == null) from else to), style = MaterialTheme.typography.headlineMedium)
        Picker(t("Paid from"), s.activeAccounts.filter { it.type.liquid }, s.account(account), { it.name + " · " + it.currency }) { a -> a?.let { account = it.id } }
        if (worth == null) Hint(t("Add an exchange rate for this currency first."))
        Column { LinkButton(onMore, Modifier.testTag("pending_more")) { Text(t("Open details")) } }
    }
}
