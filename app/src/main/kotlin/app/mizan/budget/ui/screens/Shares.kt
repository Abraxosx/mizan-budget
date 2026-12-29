package app.mizan.budget.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.SavingsMath
import app.mizan.core.parsing.AmountParser

/** The smallest amount worth rounding a share to: a quarter of a thousand dinars, or one whole unit elsewhere. */
fun shareStep(currency: String): Long = if (currency == "IQD") 250 else { var unit = 1L; repeat(Currencies.of(currency).decimals) { unit *= 10 }; unit }

/** A typed percentage in hundredths, or null when it is none. */
fun parseShare(text: String): Long? = AmountParser.parse(text.trim().trimEnd('%', '٪').trim(), 2)?.takeIf { it in 1..MoneyMath.BPS }

fun plainShare(bps: Long): String = if (bps % 100 == 0L) "${bps / 100}" else "${bps / 100}." + "${bps % 100}".padStart(2, '0').trimEnd('0')

/** An amount as a share of the income, to the nearest whole percent, for when somebody changes over from one to the other. */
fun shareOf(amount: Long, income: Long): Long? = if (income <= 0 || amount <= 0) null else MoneyMath.ratioBps(amount, income)?.let { ((it + 50) / 100 * 100).coerceIn(100, MoneyMath.BPS) }

/** A percentage of the income: one tap for the usual ones, a field for any other. */
@Composable
fun ShareBox(share: Long?, income: Long, currency: String, tag: String, choices: List<Long> = SavingsMath.SHARES, onChange: (Long?) -> Unit) {
    val f = fmt
    var text by rememberSaveable { mutableStateOf(share?.let(::plainShare).orEmpty()) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { x -> Chip(f.percent(x), share == x, modifier = Modifier.testTag("${tag}_${x / 100}")) { text = plainShare(x); onChange(x) } }
        }
        OutlinedTextField(
            text, { text = it.take(6); onChange(parseShare(it)) }, Modifier.fillMaxWidth().testTag(tag), label = { Text(t("Share of your income")) }, singleLine = true, shape = MaterialTheme.shapes.medium,
            isError = text.isNotBlank() && parseShare(text) == null, suffix = { Text("%", color = MaterialTheme.colorScheme.onSurfaceVariant) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        if (income <= 0) Hint(t("Add your salary, and this becomes an amount."))
        else if (share != null) Hint(t("%1 of %2. It follows your income.", f.money(MoneyMath.percentOf(income, share), currency), f.money(income, currency)))
    }
}

/** A monthly limit as an amount or as a percentage of the income. A percentage comes with what it is worth today. */
@Composable
fun LimitBox(limit: Long?, share: Long?, s: FinanceState, label: String, tag: String, onChange: (limit: Long?, share: Long?) -> Unit) {
    val income = s.planIncome
    val currency = s.settings.baseCurrency
    var percent by rememberSaveable { mutableStateOf(share != null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Segments(listOf(false, true), percent, { if (it) t("% of income") else t("Amount") }, { if (it) "${tag}_percent" else "${tag}_amount" }) { on ->
            if (on != percent) {
                percent = on
                if (on) { val part = shareOf(limit ?: 0, income); onChange(part?.let { MoneyMath.percentOf(income, it) } ?: limit, part) } else onChange(limit, null)
            }
        }
        if (percent) ShareBox(share, income, currency, "${tag}_share", listOf(500L, 1_000L, 1_500L, 2_000L, 3_000L, 5_000L)) { x -> onChange(if (x == null) null else if (income > 0) MoneyMath.percentOf(income, x) else limit ?: 0, x) }
        else AmountBox(limit, { onChange(it, null) }, label, currency, Modifier.testTag(tag))
    }
}
