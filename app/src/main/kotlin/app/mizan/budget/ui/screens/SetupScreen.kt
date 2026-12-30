package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Savings
import app.mizan.budget.ui.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.domain.StarterTemplate

/** The choice of the first start, used there and again under Settings. */
@Composable
fun TemplateChoice(selected: StarterTemplate?, onPick: (StarterTemplate) -> Unit) {
    val f = fmt
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StarterTemplate.entries.forEach { x ->
            Surface(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).selectable(x == selected, role = Role.RadioButton) { onPick(x) }.testTag("start_${x.name.lowercase()}"),
                shape = MaterialTheme.shapes.medium, color = if (x == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(x == selected, null)
                    Column(Modifier.padding(start = 12.dp)) { Text(f.t(x.title), style = MaterialTheme.typography.titleSmall); Hint(f.t(x.summary)) }
                }
            }
        }
    }
}

/** Changes the choice of the first start. It adds and hides categories and never touches an entry. */
@Composable
fun SetupScreen(s: FinanceState, app: AppViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val now = StarterTemplate.entries.firstOrNull { it.name == s.settings.template }
    var picked by rememberSaveable { mutableStateOf(now) }
    // Nothing disappears unless the person asks for it.
    var hide by rememberSaveable { mutableStateOf(false) }
    Screen(t("Starting setup"), onBack, help = HelpPage.SETTINGS) { inner ->
        ScreenList(inner) {
            item(key = "hint") { Hint(t("What you chose at the start. Change it whenever you like: your entries, budgets and own categories stay as they are.")) }
            item(key = "choice") { TemplateChoice(picked) { picked = it } }
            picked?.let { x ->
                item(key = "effect") {
                    val effect = remember(x, hide, s.categories, s.transactions) { app.setupEffect(s, x, hide) }
                    SectionCard {
                        CardTitle(t("What changes"))
                        Text(t("Categories added: %1", f.digits("${effect.added}")), style = MaterialTheme.typography.bodyMedium)
                        if (hide) Text(t("Unused categories hidden: %1", f.digits("${effect.hidden.size}")), style = MaterialTheme.typography.bodyMedium)
                        if (effect.dollars) Text(t("A dollar account is added."), style = MaterialTheme.typography.bodyMedium)
                        SwitchRow(t("Hide categories I have never used"), hide, t("Only ready-made ones that are not part of the new setup.")) { hide = it }
                        VSpace(8.dp)
                        Button({ app.changeSetup(s, x, hide, f.strings, onBack) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("setup_apply")) { Text(t("Use this setup")) }
                    }
                }
            }
            item(key = "more") {
                SectionCard {
                    CardTitle(t("Also from the start"))
                    NavRow(t("Savings goal"), Icons.Rounded.Savings, s.limitOf(s.savingsCategory?.id)?.shareBps?.let { t("%1 of income", f.percent(it)) } ?: t("A part of your income or an amount"), 0xFF2563A8) { go("savings") }
                    NavRow(t("Currency, payday and language"), Icons.Rounded.Palette, color = 0xFFAD5389) { go("appearance") }
                    NavRow(t("Categories"), Icons.Rounded.Category) { go("categories") }
                }
            }
        }
    }
}
