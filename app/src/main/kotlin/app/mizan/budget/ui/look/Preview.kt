package app.mizan.budget.ui.look

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.Button
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Look
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.brush
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.navItems
import app.mizan.budget.ui.style
import app.mizan.budget.ui.t
import app.mizan.core.math.BudgetLevel
import app.mizan.core.theme.Appearance
import app.mizan.core.theme.ThemeTokens

/** Home in small, made of the same parts as the real one. The figures are invented. */
@Composable
fun MiniMizan(tokens: ThemeTokens, look: Appearance, modifier: Modifier = Modifier) = Look(tokens, look) {
    val s = style; val label = t("Preview")
    val back = remember(s) { s.backdrop() }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(s.background).then(back).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)).padding(top = 12.dp).testTag("mini_mizan").clearAndSetSemantics { contentDescription = label },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroCard {
                HeroText(t("Safe to spend"), style = MaterialTheme.typography.labelLarge)
                MoneyText(1_087_000, currency = "IQD", style = MaterialTheme.typography.displaySmall, color = LocalContentColor.current)
                BudgetBar(3_200, 6_000, BudgetLevel.OK, height = 5.dp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button({}, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) { Text(t("Expense")) }
                Chip(t("Savings"), true, Icons.Rounded.Savings) {}
                Chip(t("Salary"), false) {}
            }
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CategoryDot("cart", 0xFF2A9D8F.toInt(), size = 32.dp)
                    Column(Modifier.weight(1f)) { Text(t("Groceries"), style = MaterialTheme.typography.bodyMedium, maxLines = 1); Text(t("Today"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    MoneyText(-25_000, currency = "IQD", style = MaterialTheme.typography.titleSmall)
                    MoneyText(400_000, currency = "IQD", signed = true, style = MaterialTheme.typography.titleSmall, color = moneyColors.income)
                }
                BudgetBar(6_400, 5_000, BudgetLevel.OK, height = 7.dp)
                BudgetBar(8_600, 5_000, BudgetLevel.WARNING, height = 7.dp)
                Canvas(Modifier.fillMaxWidth().height(34.dp).padding(top = 4.dp)) {
                    val l = listOf(0.45f, 0.8f, 0.6f, 1f, 0.35f, 0.7f, 0.55f, 0.9f); val w = size.width / l.size
                    l.forEachIndexed { i, h -> drawRoundRect(s.chart[i % s.chart.size], Offset(i * w + w * 0.18f, size.height * (1 - h)), Size(w * 0.64f, size.height * h), CornerRadius(3.dp.toPx())) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(tokens.navBar)).padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            navItems(look.icons).forEachIndexed { i, icon ->
                if (i == 2) Box(Modifier.size(34.dp).clip(MaterialTheme.shapes.small).background(Color(tokens.fab)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, Modifier.size(20.dp), tint = Color(tokens.onFab)) }
                Icon(icon, null, Modifier.size(20.dp), tint = if (i == 0) Color(tokens.navActive) else Color(tokens.muted))
            }
        }
    }
}

/** A theme as a small picture in the gallery. It is only painted, so that a page full of them scrolls well. */
@Composable
internal fun ThemeTile(x: ThemeTokens, chosen: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val hero = remember(x) { x.heroFor(100).first.brush() }
    val action = remember(x) { (x.action ?: x.progress)?.brush() }
    val name = t(x.name)
    Column(
        modifier.width(132.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.RadioButton, onClick = onClick).testTag("theme_${x.id}").clearAndSetSemantics { contentDescription = name; selected = chosen; role = Role.RadioButton; onClick { onClick(); true } },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(18.dp)).background(Color(x.background)).border(if (chosen) 2.5.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)).padding(9.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(10.dp)).background(hero))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(Color(x.card)).padding(7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(x.income, x.expense, x.savings).forEach { Box(Modifier.size(9.dp).clip(CircleShape).background(Color(it))) }
                    Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(Color(x.text).copy(alpha = 0.75f)))
                }
                Box(Modifier.fillMaxWidth(0.62f).height(9.dp).clip(CircleShape).let { m -> if (action != null) m.background(action) else m.background(Color(x.button)) })
            }
            if (chosen) Icon(Icons.Rounded.CheckCircle, null, Modifier.align(Alignment.BottomEnd).size(20.dp), tint = Color(x.primary))
        }
        Text(name, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Something wide enough for a figure in the current language. */
@Composable
internal fun sample(): String = fmt.money(1_250_000, "IQD", reveal = true)
