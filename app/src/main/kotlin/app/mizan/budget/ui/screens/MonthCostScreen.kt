package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.MonthCost
import app.mizan.core.math.BudgetLevel

/** What one month of ordinary life takes, whether the income carries it, and how far the next month is paid for already. */
@Composable
fun MonthCostScreen(s: FinanceState, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val m = remember(s) { MonthCost.of(s.context) }
    Screen(t("What a month costs"), onBack, help = HelpPage.MONTH) { inner ->
        ScreenList(inner) {
            if (m.total == 0L) { item(key = "none") { EmptyState(Icons.Rounded.EventRepeat, t("Nothing to add up yet"), t("Add your bills, or enter your spending for a month. Mizan then works out what a month costs you."), action = t("Bills and subscriptions"), onAction = { go("recurring") }) }; return@ScreenList }
            item(key = "sum") {
                HeroCard(Modifier.testTag("month_cost"), alarm = m.income > 0 && m.left < 0) {
                    HeroText(t("An ordinary month"))
                    BigMoney(m.total, color = LocalContentColor.current)
                    HeroText(if (m.income <= 0) t("Add your income to see whether it carries this.") else if (m.left >= 0) t("%1 of your income is left over.", f.money(m.left)) else t("That is %1 more than you earn.", f.money(-m.left)))
                }
            }
            item(key = "parts") {
                SectionCard {
                    CardTitle(t("What it is made of"))
                    ListRow(t("Bills and subscriptions"), subtitle = t("Everything regular, as a monthly amount"), onClick = { go("recurring") }, leading = { IconTile(Icons.Rounded.EventRepeat, 0xFF2B6CB0) }, trailing = { Text(f.money(m.bills)) })
                    ListRow(t("Everyday spending"), subtitle = t("Your average beside the bills"), onClick = { go("reports") }, leading = { IconTile(Icons.Rounded.ShoppingCart, 0xFFC4683C) }, trailing = { Text(f.money(m.everyday)) })
                    if (m.goals > 0) ListRow(t("Goals and saving for bills"), onClick = { go("goals") }, leading = { IconTile(Icons.Rounded.Flag, 0xFF0F766E) }, trailing = { Text(f.money(m.goals)) })
                    if (m.debts > 0) ListRow(t("Debts"), subtitle = t("Minimum payments that are not a bill yet"), onClick = { go("debts") }, leading = { IconTile(Icons.Rounded.MoneyOff, 0xFFB5483A) }, trailing = { Text(f.money(m.debts)) })
                    if (m.income > 0) ListRow(t("Average monthly income"), trailing = { Text(f.money(m.income), color = moneyColors.income) })
                }
            }
            item(key = "ahead") {
                SectionCard {
                    CardTitle(t("One month ahead"))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(t("Next month is paid for"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(f.percent(m.coveredBps), style = MaterialTheme.typography.titleMedium)
                    }
                    VSpace(6.dp)
                    BudgetBar(m.coveredBps, null, BudgetLevel.OK)
                    VSpace(8.dp)
                    Text(if (m.missing > 0) t("%1 more, and you live on last month's money instead of waiting for payday.", f.money(m.missing)) else t("Your money at hand lasts for about %1 months.", f.digits("${m.monthsTenths / 10}" + (m.monthsTenths % 10).let { if (it == 0L) "" else f.settings.decimalSeparator + it })), style = MaterialTheme.typography.bodyMedium)
                    Hint(t("Counts cash, bank and wallet accounts: %1.", f.money(m.atHand)))
                }
            }
        }
    }
}
