package app.mizan.budget.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.domain.TxType
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyMath
import app.mizan.core.parsing.Calculator

/** A calculator that knows the person's own figures: what a sum is of the income, and what it leaves to spend. */
@Composable
fun CalculatorScreen(s: FinanceState, quick: QuickAddViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val currency = s.settings.baseCurrency
    var line by rememberSaveable { mutableStateOf("") }
    val result = Calculator.evaluate(line, Currencies.of(currency).decimals)
    Screen(t("Calculator"), onBack, help = HelpPage.TOOLS) { inner ->
        Column(Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 560.dp).weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionCard {
                    Text(if (line.isEmpty()) f.digits("0") else if (Calculator.isExpression(line)) f.digits(line) else grouped(line, f.settings.easternDigits, f.settings.thousandSeparator, f.settings.decimalSeparator), Modifier.fillMaxWidth().testTag("calc_line"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BigMoney(result ?: 0, Modifier.testTag("calc_result"), currency)
                }
                Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("÷2", "÷3", "÷4", "+5%", "+10%", "+15%", "-10%", "-20%").forEach { c -> Chip("\u2066" + f.digits(c.replace("-", "−")) + "\u2069") { line = adjusted(line, c) } }
                }
                if (result != null && result > 0) SectionCard {
                    MoneyMath.ratioBps(result, s.planIncome)?.takeIf { s.planIncome > 0 }?.let { ListRow(t("Part of your income"), trailing = { Text(f.percent(it), style = MaterialTheme.typography.titleMedium) }) }
                    val left = s.context.safe.total
                    ListRow(t("Safe to spend afterwards"), trailing = { Text(f.money(left - result), style = MaterialTheme.typography.titleMedium) })
                    val days = s.context.safe.daysRemaining
                    if (days > 0) ListRow(t("Each day until your next payday"), trailing = { Text(f.money(MoneyMath.mulDiv(result, 1, days.toLong())), style = MaterialTheme.typography.titleMedium) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ quick.openAmount(TxType.EXPENSE, line) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("calc_expense"), enabled = result != null && result > 0) { Text(t("Add expense"), maxLines = 1) }
                    OutlinedButton({ go("whatif") }, Modifier.weight(1f).heightIn(min = 52.dp)) { Text(t("Can I buy it?"), maxLines = 1) }
                }
            }
            Column(Modifier.widthIn(max = 560.dp)) { Keypad { k -> line = pressed(line, k) } }
        }
    }
}
