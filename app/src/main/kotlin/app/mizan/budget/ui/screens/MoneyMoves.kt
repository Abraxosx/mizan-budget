package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t

/**
 * The same question for every tool that moves money: how much, and from or into which account. Written down, it is an entry like
 * any other, tied to what it paid for. Whoever only keeps track switches that off.
 */
@Composable
fun MoneyMoveSheet(s: FinanceState, title: String, amount: Long, currency: String, into: Boolean, fixed: Boolean = false, max: Long? = null, /** The other side can convert it at the rate of the day. */ anyCurrency: Boolean = false, first: Long? = null, onDismiss: () -> Unit, onDone: (amount: Long, account: Long?) -> Unit) {
    val f = fmt
    // The same currency first, because there nothing has to be converted.
    val accounts = s.activeAccounts.filter { it.type.liquid }.sortedBy { it.currency != currency }.let { l -> if (anyCurrency) l else l.filter { it.currency == currency }.ifEmpty { l } }
    var value by rememberSaveable { mutableStateOf<Long?>(amount) }
    var account by rememberSaveable { mutableStateOf(accounts.firstOrNull { it.id == first }?.id ?: accounts.firstOrNull { it.id == s.usualAccount }?.id ?: accounts.firstOrNull()?.id) }
    var record by rememberSaveable { mutableStateOf(accounts.isNotEmpty()) }
    val chosen = accounts.firstOrNull { it.id == account }
    val converted = chosen?.takeIf { it.currency != currency && anyCurrency }?.let { s.convert(value ?: 0, currency, it.currency) }
    val fits = chosen != null && (chosen.currency == currency || converted != null)
    FormSheet(title, onDismiss, t("Save"), (value ?: 0) > 0 && (max == null || value!! <= max) && (!record || fits), { onDone(value!!, account.takeIf { record }) }) {
        if (fixed) Text(f.money(amount, currency), style = MaterialTheme.typography.headlineMedium)
        else AmountBox(value, { value = it }, t("Amount"), currency, Modifier.testTag("move_amount"))
        if (record) {
            Text(if (into) t("Money goes into") else t("Money comes from"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                accounts.forEach { a -> Chip(a.name + if (accounts.any { it.currency != currency }) " · " + a.currency else "", a.id == account, CategoryIcons.account(a.type), Modifier.testTag("move_account_${a.id}")) { account = a.id } }
            }
            if (converted != null) Hint(t("That is about %1 in %2.", f.money(converted, chosen!!.currency), chosen.name))
            if (!fits && anyCurrency) Hint(t("Add an exchange rate for this currency first."))
            else if (!fits) Hint(t("Add an account in %1 to write this down, or only keep track of it.", currency))
        }
        SwitchRow(t("Record in balance and transactions"), record, t("Off only keeps track here and changes no balance.")) { record = it && accounts.isNotEmpty() }
    }
}
