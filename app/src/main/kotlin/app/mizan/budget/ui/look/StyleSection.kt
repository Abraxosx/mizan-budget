package app.mizan.budget.ui.look

import app.mizan.budget.ui.LinkButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.Styled
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.AccentChoices
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ColorCard
import app.mizan.budget.ui.ColorChoice
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.itemStyle
import app.mizan.budget.ui.t
import app.mizan.core.theme.Argb
import app.mizan.core.theme.CardShape
import app.mizan.core.theme.Finish
import app.mizan.core.theme.ItemStyle
import kotlin.math.roundToInt
import org.koin.androidx.compose.koinViewModel

/** A second colour, a finish and a sign for one account, category, goal, card or bill. Every tap is kept at once. */
@Composable
fun StyleSection(kind: Styled, id: Long, color: Int, name: String, account: Boolean = false, ownColor: Boolean = false) {
    if (id == 0L) return
    val vm = koinViewModel<LooksViewModel>(); val f = fmt
    val s = itemStyle(kind, id) ?: ItemStyle()
    var open by rememberSaveable { mutableStateOf(false) }
    fun put(x: ItemStyle) = vm.style(kind, id, x)
    ListRow(t(if (ownColor) "Color of this card" else "Gradient and finish"), Modifier.testTag("style_section"), onClick = { open = !open }, trailing = { Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) })
    AnimatedVisibility(open) {
        val base = if (s.color != 0) s.color else color
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ColorCard(Color(if (base != 0) base else MaterialTheme.colorScheme.primary.toArgb()), Modifier.fillMaxWidth(), own = s) { Text(name, style = MaterialTheme.typography.titleMedium, color = LocalContentColor.current) }
            if (ownColor) ColorChoice(AccentChoices, s.color) { put(s.copy(color = it)) }
            SwitchRow(t("Two colors"), s.second != 0) { on -> put(s.copy(second = if (on) Argb.mix(if (base != 0) base else AccentChoices[0], AccentChoices[2], 0.75) else 0)) }
            if (s.second != 0) {
                ColorChoice(AccentChoices, s.second) { put(s.copy(second = it)) }
                var angle by rememberSaveable(s.angle) { mutableStateOf(s.angle.toFloat()) }
                Strand(t("Angle"), angle, 360f, MaterialTheme.colorScheme.primary, "${angle.roundToInt()}°", "style_angle", { put(s.copy(angle = angle.roundToInt())) }) { angle = it }
            }
            if (kind != Styled.CATEGORY) ChoiceChips(Finish.entries.toList(), s.finish, { f.t(when (it) { Finish.PLAIN -> "Plain"; Finish.METAL -> "Metal"; Finish.TEXTURE -> "Woven" }) }) { put(s.copy(finish = it)) }
            if (account) {
                Text(t("Card on Home"), style = MaterialTheme.typography.titleSmall)
                ChoiceChips(CardShape.entries.toList(), s.shape, { f.t(when (it) { CardShape.CARD -> "Card"; CardShape.PILL -> "Pill"; CardShape.ROW -> "Flat row" }) }) { put(s.copy(shape = it)) }
                SwitchRow(t("Show the last 4 digits"), s.tail) { put(s.copy(tail = it)) }
                Text(t("Sign"), style = MaterialTheme.typography.titleSmall)
                Row(Modifier.sideScroll(), verticalAlignment = Alignment.CenterVertically) {
                    listOf("", "bank", "payments", "savings", "add_card", "home", "work", "store", "car", "phone", "trend", "diamond", "gift", "shield", "key", "flight", "child", "leaf").filter { it.isEmpty() || CategoryIcons.has(it) }.forEach { k ->
                        IconButton({ put(s.copy(emblem = k)) }, Modifier.testTag("emblem_$k")) { if (k.isEmpty()) Text(t("Auto"), style = MaterialTheme.typography.labelMedium, color = if (s.emblem.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) else Icon(CategoryIcons.of(k), k, tint = if (s.emblem == k) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            if (!s.plain) LinkButton({ put(ItemStyle()) }, Modifier.padding(top = 2.dp).testTag("style_reset")) { Text(t("Back to plain")) }
        }
    }
}
