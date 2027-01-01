package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.EntryLinkEntity
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.LinkButton
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.domain.Installment
import app.mizan.core.math.CrossRate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath

/** The currency the price of a plan was agreed on. */
internal fun FinanceState.currencyOf(x: Installment): String = x.foreign?.currency ?: account(x.accountId)?.currency ?: settings.baseCurrency

private sealed interface Live { data object Looking : Live; data class Found(val rate: CrossRate?) : Live }

/**
 * Pays the next part, in the currency of the plan or in any other there is an account for. The rate of today stands in the field and can be
 * typed over; it belongs to this payment alone. What leaves the account is exactly what the sheet says before the tap.
 */
@Composable
fun InstallmentPaySheet(x: Installment, s: FinanceState, vm: TogetherViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val part = x.agreed.nextAmount ?: return
    val own = s.currencyOf(x)
    val accounts = remember(s) { s.activeAccounts.filter { it.type.liquid } }
    val currencies = remember(accounts, own) { (listOf(own) + accounts.map { it.currency }).distinct() }
    var pays by rememberSaveable { mutableStateOf(accounts.firstOrNull { it.id == x.accountId }?.currency ?: own) }
    var account by rememberSaveable { mutableStateOf<Long?>(x.accountId) }
    val here = accounts.filter { it.currency == pays }
    val from = here.firstOrNull { it.id == account } ?: here.firstOrNull { it.id == s.usualAccount } ?: here.firstOrNull { !it.savings } ?: here.firstOrNull()
    val live by produceState<Live>(Live.Looking, own, pays) { value = Live.Looking; value = Live.Found(vm.rate(own, pays)) }
    val today = (live as? Live.Found)?.rate
    // Null as long as nobody typed: then the rate of today counts, to its last digit.
    var typed by rememberSaveable(pays) { mutableStateOf<String?>(null) }
    val unit = today?.unit ?: Currencies.of(own)
    val quote = today?.quote ?: Currencies.of(pays)
    val rate = if (own == pays) null else typed?.let { Fx.parseRate(it)?.takeIf { n -> n > 0 }?.let { n -> CrossRate(unit, quote, n) } } ?: today.takeIf { typed == null }
    val paid = if (own == pays) part else rate?.let { r -> runCatching { r.convert(part, Currencies.of(pays)) }.getOrNull() }?.takeIf { it > 0 }
    FormSheet(x.name, onDismiss, t("Pay"), from != null && paid != null, { vm.pay(x, from!!.id, rate); onDismiss() }) {
        Text(t("Payment %1 of %2", f.digits("${x.paid + 1}"), f.digits("${x.count}")) + " · " + f.money(part, own), style = MaterialTheme.typography.titleSmall)
        if (currencies.size > 1) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("Pay in"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { currencies.forEach { c -> Chip(c, c == pays, modifier = Modifier.testTag("pay_in_$c")) { pays = c } } }
        }
        if (here.isEmpty()) Hint(t("Add an account in %1 to pay from it.", pays))
        else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("Paid from"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { here.forEach { a -> Chip(a.name, a.id == from?.id, CategoryIcons.account(a.type), Modifier.testTag("pay_from_${a.id}")) { account = a.id } } }
        }
        if (own != pays) {
            TextBox(typed ?: today?.let { Fx.formatRate(it.nanos) }.orEmpty(), { typed = it }, t("1 %1 in %2", unit.code, quote.code), Modifier.testTag("pay_rate"), keyboard = KeyboardType.Decimal)
            if (live is Live.Found && today == null && typed.isNullOrBlank()) Hint(t("There is no live rate yet. Enter the one you paid at."))
            else if (typed != null && today != null) LinkButton({ typed = null }, Modifier.testTag("pay_live")) { Text(t("Use today's rate, %1", f.digits(Fx.formatRate(today.nanos)))) }
            Hint(t("Only for this payment. Other payments and your rates stay as they are."))
        }
        if (paid != null) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (rate == null) t("Paying %1", f.money(paid, pays)) else t("Paying %1 ≈ %2 at rate %3", f.money(paid, pays), f.money(part, own), f.digits(Fx.formatRate(rate.nanos))),
                Modifier.testTag("pay_line"), style = MaterialTheme.typography.titleMedium,
            )
            Hint(t("Left on the plan after this: %1", f.money(MoneyMath.sub(x.agreed.remaining, part), own)))
        }
    }
}

/** What was paid so far: the part of the price, what left the account for it, and the rate of that day. */
@Composable
internal fun PartPayments(x: Installment, s: FinanceState) {
    val f = fmt
    val l = remember(s, x.id) { val byId = s.transactions.associateBy { it.id }; s.partPayments.filter { it.refId == x.id }.mapNotNull { p -> byId[p.transactionId]?.let { p to it } } }
    if (l.isEmpty()) return
    Text(t("Payments so far"), style = MaterialTheme.typography.titleSmall)
    l.take(SHOWN).forEach { (p, e) ->
        val out = f.money(MoneyMath.abs(e.amount), e.currency)
        ListRow(if (p.currency.isEmpty() || p.currency == e.currency) out else f.money(p.amount, p.currency), Modifier.testTag("part_payment"), subtitle = listOfNotNull(f.date(e.date), out.takeIf { p.currency.isNotEmpty() && p.currency != e.currency }, rateLine(p, e.currency, f)).joinToString(" · "))
    }
}

private fun rateLine(p: EntryLinkEntity, paid: String, f: Formatter): String? = p.rateNanos?.let { f.t("1 %1 = %2 %3", p.rateUnit, f.digits(Fx.formatRate(it)), if (p.rateUnit == paid) p.currency else paid) }

private const val SHOWN = 12
