package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.CardEnvelope
import app.mizan.core.domain.Rule
import app.mizan.core.domain.RuleTrial
import app.mizan.core.domain.SubscriptionAudit
import app.mizan.core.math.Currencies

/** One figure, changed where it stands. */
@Composable
internal fun NumberSheet(title: String, value: Long, currency: String, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var v by rememberSaveable { mutableStateOf<Long?>(value) }
    FormSheet(title, onDismiss, t("Save"), (v ?: 0) > 0, { onSave(v ?: 0); onDismiss() }) { AmountBox(v, { v = it }, t("Amount"), currency, Modifier.testTag("number_sheet")) }
}

/** What was spent with cards and is still to be paid to the bank. */
internal fun cardsOwed(s: FinanceState) = CardEnvelope.of(s.accounts, s.balances.associate { it.account.id to it.base }, s.transactions, s.context.period) { id -> id?.let { s.category(it)?.parentId ?: it } }

/** What the cards were used for is spent, but the bank has not been paid yet. This money is spoken for. */
@Composable
internal fun CardPaymentCard(s: FinanceState, onPay: (Long, Long) -> Unit) {
    val f = fmt
    val cards = remember(s) { cardsOwed(s) }
    if (cards.isEmpty()) return
    SectionCard(Modifier.testTag("card_payment")) {
        CardTitle(t("Credit card payment"))
        Hint(t("Spent with a card, and still to be paid to the bank. Mizan moves it here from the category, so you do not spend it twice."))
        cards.forEach { x ->
            ListRow(x.account.name, subtitle = if (x.covered) t("Your accounts can pay this") else t("Your accounts cannot pay all of this"), trailing = { MoneyText(x.owed, Modifier.testTag("card_owed_${x.account.name}"), color = if (x.covered) MaterialTheme.colorScheme.onSurface else moneyColors.expense) })
            if (x.from.isNotEmpty()) Hint(t("This period: %1", x.from.take(3).joinToString(" · ") { (id, v) -> (s.category(id)?.name?.let(f::t) ?: f.t("Uncategorized")) + " " + f.money(v) }))
            Row(Modifier.fillMaxWidth(), Arrangement.End) { TextButton({ onPay(x.account.id, x.owed) }, Modifier.testTag("pay_card")) { Text(t("Pay card")) } }
        }
    }
}

/** What was not used last period can go to a goal in one tap. */
@Composable
internal fun LeftOverCard(s: FinanceState, plan: PlanViewModel) {
    val f = fmt
    val x = remember(s) { plan.leftOver(s) } ?: return
    if (s.context.goals.isEmpty() || s.settings.sweepAuto) return
    val first = s.context.goals.firstOrNull { it.id == s.settings.roundUpGoal } ?: s.context.goals.first()
    var goal by remember(first.id) { mutableStateOf(first) }
    SectionCard(Modifier.testTag("left_over")) {
        CardTitle(t("Left over from last period"))
        Hint(t("Your limits had %1 left when the last period ended.", f.money(x.first)))
        if (s.context.goals.size > 1) Picker(t("Goal"), s.context.goals, goal, { it.name }) { g -> g?.let { goal = it } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp, Alignment.End)) {
            LinkButton({ plan.keepLeftOver(s) }) { Text(t("Keep it")) }
            LinkButton({ plan.sweep(s, goal, x.first) }, Modifier.testTag("sweep")) { Text(t("Move to %1", goal.name)) }
        }
    }
}

/** Small change that saves itself. */
@Composable
internal fun RoundUpCard(s: FinanceState, app: AppViewModel) {
    val f = fmt; val c = s.settings
    val goals = s.context.goals.filter { it.saved < it.target }
    if (goals.isEmpty() && c.roundUpGoal == 0L) return
    var unit = 1L; repeat(Currencies.of(c.baseCurrency).decimals) { unit *= 10 }
    val steps = if (unit == 1L) listOf(0L, 250L, 1_000L, 5_000L) else listOf(0L, unit, 5 * unit, 10 * unit)
    SectionCard(Modifier.testTag("round_up")) {
        CardTitle(t("Round up and save"))
        Hint(t("Every expense is rounded up, and the difference goes to a goal. The money stays in your account; Mizan only sets it aside."))
        ChoiceChips(steps, c.roundUp, { if (it == 0L) f.t("Off") else f.money(it) }) { v -> app.update { it.copy(roundUp = v, roundUpGoal = if (goals.any { g -> g.id == it.roundUpGoal }) it.roundUpGoal else goals.firstOrNull()?.id ?: 0) } }
        if (c.roundUp > 0 || c.sweepAuto) Picker(t("Goal"), goals, goals.firstOrNull { it.id == c.roundUpGoal }, { it.name }) { g -> g?.let { x -> app.update { it.copy(roundUpGoal = x.id) } } }
        SwitchRow(t("Also what a period leaves over"), c.sweepAuto, t("When a new period begins, what your limits have left goes to the same goal.")) { v -> app.update { it.copy(sweepAuto = v, roundUpGoal = if (goals.any { g -> g.id == it.roundUpGoal }) it.roundUpGoal else goals.firstOrNull()?.id ?: 0) } }
    }
}

/** Four times a year: what is still used? The rest can be cancelled, and here is what that saves. */
@Composable
internal fun AuditCard(s: FinanceState, plan: PlanViewModel) {
    val f = fmt
    val idle = remember(s) { SubscriptionAudit.idle(s.context.recurring, s.subscriptions, s.today, s.context.toBase) }
    if (idle.isEmpty()) return
    SectionCard(Modifier.testTag("audit")) {
        CardTitle(t("Do you still use these?"))
        Hint(t("Without them you would keep %1 a year.", f.money(idle.sumOf { it.yearly })), Modifier.testTag("audit_saving"))
        idle.take(5).forEach { x ->
            ListRow(x.item.name, subtitle = if (x.lastUsed == null) t("%1 a year", f.money(x.yearly)) else t("%1 a year · used %2", f.money(x.yearly), f.date(x.lastUsed!!)), trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { LinkButton({ plan.used(x.item, s) }, Modifier.testTag("audit_used_${x.item.name}")) { Text(t("I use it")) }; LinkButton({ plan.pause(x.item, true) }) { Text(t("Cancel it")) } }
            })
        }
        Hint(t("Cancel it here pauses it in Mizan. End the subscription itself with the provider."))
    }
}

/** What a rule would have done with everything that is written down already. */
@Composable
internal fun RuleTrialRow(rule: Rule, s: FinanceState, plan: PlanViewModel, onDone: () -> Unit) {
    val f = fmt
    val found = remember(rule, s.transactions) { RuleTrial.changes(rule, s.transactions) }
    if (found.isEmpty()) { Hint(t("No past entry would change.")); return }
    var asking by rememberSaveable { mutableStateOf(false) }
    ListRow(t("Matches %1 past entries", f.digits("${found.size}")), Modifier.testTag("rule_matches"), subtitle = found.take(3).joinToString(" · ") { it.first.payee.ifBlank { it.first.note }.ifBlank { f.date(it.first.date) } }, trailing = { LinkButton({ asking = true }, Modifier.testTag("rule_apply")) { Text(t("Update them all")) } })
    if (asking) LaunchedEffect(Unit) { plan.applyRule(rule, found) { onDone() }; asking = false }
}
