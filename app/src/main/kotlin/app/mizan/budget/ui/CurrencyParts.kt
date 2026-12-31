package app.mizan.budget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.SettingsStore
import app.mizan.core.math.Currencies
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** The currencies somebody is likely to want: the main one, those of the accounts, and the usual ones. */
fun FinanceState.usualCurrencies(also: String? = null): List<String> = (listOf(settings.baseCurrency) + activeAccounts.map { it.currency } + listOf("USD", "IQD", "EUR", "TRY") + listOfNotNull(also)).distinct()

/**
 * Which currency an amount is in. It belongs to this one amount and changes nothing else. [account] is the currency of the account
 * that pays; another one is converted on the day of each payment.
 */
@Composable
fun CurrencyChips(selected: String, s: FinanceState, account: String? = null, tag: String = "currency", onPick: (String) -> Unit) {
    val f = fmt
    var other by remember { mutableStateOf(false) }
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            s.usualCurrencies(selected).forEach { c -> Chip(c, c == selected, modifier = Modifier.testTag("${tag}_$c")) { onPick(c) } }
            Chip(t("Other"), icon = Icons.Rounded.Add, modifier = Modifier.testTag("${tag}_other")) { other = true }
        }
        if (account != null && account != selected) Hint(if (s.convert(1_000_000, selected, account) != null) t("Kept in %1. Your account pays in %2 at the rate of that day.", selected, account) else t("There is no live rate for %1 yet, so an approximate one is used until you add yours.", selected))
    }
    if (other) CurrencyDialog({ other = false }) { onPick(it); other = false }
}

@Composable
internal fun CurrencyDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val f = fmt
    var search by remember { mutableStateOf("") }
    FormSheet(t("Currency"), onDismiss) {
        TextBox(search, { search = it }, t("Search"), Modifier.testTag("currency_search"))
        Currencies.all.filter { it.code.contains(search.trim(), true) || it.name.contains(search.trim(), true) || f.currencyName(it).contains(search.trim(), true) }.take(30).forEach { c -> ListRow("${c.code} · ${f.currencyName(c)}", onClick = { onPick(c.code) }) }
    }
}

/**
 * How a page shows its amounts: each as it is kept, or all of them in one currency at the rate in use. It is a view of this page
 * only; no account and no other page changes.
 */
@Composable
fun ViewCurrency(section: String, s: FinanceState, go: ((String) -> Unit)? = null) {
    val settings = koinInject<SettingsStore>()
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf(false) }
    val now = s.viewIn(section)
    fun set(c: String?) { open = false; scope.launch { settings.update { x -> x.copy(viewCurrencies = (x.viewCurrencies.split(';').filter { it.isNotEmpty() && it.substringBefore('=') != section } + listOfNotNull(c?.let { "$section=$it" })).joinToString(";")) } } }
    Box {
        Chip(if (now == null) t("Shown in: own currency") else t("Shown in: %1", now), selected = now != null, icon = Icons.Rounded.CurrencyExchange, modifier = Modifier.testTag("view_$section")) { open = true }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(t("Each in its own currency")) }, { set(null) }, Modifier.testTag("view_own"))
            s.usualCurrencies(now).forEach { c -> DropdownMenuItem({ Text(c) }, { set(c) }, Modifier.testTag("view_$c")) }
            DropdownMenuItem({ Text(t("Other")) }, { open = false; other = true })
            if (go != null) DropdownMenuItem({ Text(t("Live or own rate")) }, { open = false; go("rates") })
        }
    }
    if (other) CurrencyDialog({ other = false }) { set(it); other = false }
}

/** An amount in the currency the page [section] is shown in. */
@Composable
fun sectionMoney(s: FinanceState, section: String, amount: Long, currency: String): String = s.shown(section, amount, currency).let { (v, c) -> fmt.money(v, c) }
