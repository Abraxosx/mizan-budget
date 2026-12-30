package app.mizan.budget.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.HomeCard
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moved
import app.mizan.budget.ui.rememberReorderState
import app.mizan.budget.ui.reorderHandle
import app.mizan.budget.ui.reorderItem
import app.mizan.budget.ui.t
import app.mizan.budget.ui.withShownOrder

/** The layout a new person gets. */
fun AppSettings.withDefaultHome() = copy(homeCards = HomeCard.entries.toList(), hiddenCards = HomeCard.HIDDEN, compactCards = HomeCard.COMPACT, moreCards = emptySet(), moreOpen = false)

/**
 * Home as a list of its widgets: hold and drag, or move with the buttons, choose a size, take away, add. Every change is
 * kept at once, and one button brings the default back.
 */
@Composable
fun EditHomeScreen(settings: AppSettings, app: AppViewModel, go: (String) -> Unit = {}, onBack: () -> Unit) {
    val f = fmt
    val shown = settings.homeCards.filter { it !in settings.hiddenCards }
    // While a row is in hand its new place is only known here; it is saved when it is dropped.
    var draft by remember { mutableStateOf<List<HomeCard>?>(null) }
    LaunchedEffect(shown) { draft = null }
    val order = draft ?: shown
    var chosen by rememberSaveable { mutableStateOf<HomeCard?>(null) }
    val reorder = rememberReorderState(
        rememberLazyListState(), canMove = { key -> order.any { it.name == key } },
        onMove = { from, to -> draft = order.moved(HomeCard.valueOf(from as String), HomeCard.valueOf(to as String)) },
        onDrop = { draft?.let { next -> if (next != shown) app.update { it.copy(homeCards = it.homeCards.withShownOrder(next)) } } },
    )
    fun move(card: HomeCard, by: Int): Boolean {
        val to = order.indexOf(card) + by
        if (to !in order.indices) return false
        app.update { s -> s.copy(homeCards = s.homeCards.withShownOrder(order.moved(card, order[to]))) }
        return true
    }
    // A widget that comes in goes to the end, where it is seen, and not to the place it once had.
    fun add(card: HomeCard) = app.update { it.copy(hiddenCards = it.hiddenCards - card, homeCards = it.homeCards - card + card) }
    fun remove(card: HomeCard) = app.update { it.copy(hiddenCards = it.hiddenCards + card) }

    Screen(t("Edit Home"), onBack, help = HelpPage.EDIT_HOME) { inner ->
        ScreenList(inner, state = reorder.list, listModifier = Modifier.testTag("edit_list")) {
            item(key = "density", contentType = "density") {
                Segments(listOf(false, true), settings.compact, { if (it) t("Compact") else t("Comfortable") }, { if (it) "density_compact" else "density_comfortable" }) { on -> app.update { it.copy(compact = on) } }
            }
            item(key = "bar", contentType = "bar") { SectionCard(Modifier.testTag("open_bottombar"), onClick = { go("bottombar") }) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(Icons.Rounded.ViewWeek, 0xFF4A6FA5)
                Column(Modifier.weight(1f)) { Text(t("Customize bottom bar"), style = MaterialTheme.typography.titleSmall); Hint(t("Put any page or tool beside the +")) }
            } } }
            item(key = "how", contentType = "text") { Hint(t("Hold and drag a row to move it, or tap it for more. Changes are saved right away.")) }
            order.forEach { card ->
                item(key = card.name, contentType = "row") {
                    val w = homeWidgets.first { it.card == card }
                    val held = reorder.dragged == card.name
                    val place = if (held) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.shift; scaleX = 1.02f; scaleY = 1.02f } else Modifier.animateItem()
                    val open = chosen == card
                    val up = t("Move up")
                    val down = t("Move down")
                    Surface(
                        Modifier.reorderItem(reorder, card.name).then(place).fillMaxWidth().testTag("widget_${card.name}")
                            .semantics { customActions = listOf(CustomAccessibilityAction(up) { move(card, -1) }, CustomAccessibilityAction(down) { move(card, 1) }) },
                        shape = MaterialTheme.shapes.large, color = if (held) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = if (held) 8.dp else 0.dp,
                    ) {
                        Column {
                            Row(Modifier.clickable { chosen = if (open) null else card }.heightIn(min = 64.dp).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.DragHandle, null, Modifier.reorderHandle(reorder, card.name).size(48.dp).padding(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                IconTile(w.icon, w.color)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(t(w.name), style = MaterialTheme.typography.titleSmall)
                                    listOfNotNull(if (w.sizes && !settings.compact) (if (card in settings.compactCards) t("Compact") else t("Full size")) else null, if (card in settings.moreCards) t("Under More on Home") else null).takeIf { it.isNotEmpty() }?.let { Hint(it.joinToString(" · ")) }
                                }
                                IconButton({ remove(card) }, Modifier.testTag("remove_${card.name}")) { Icon(Icons.Rounded.Close, t("Remove %1", t(w.name))) }
                            }
                            AnimatedVisibility(open) {
                                FlowRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (order.first() != card) Chip(up, icon = Icons.Rounded.KeyboardArrowUp, modifier = Modifier.testTag("up_${card.name}")) { move(card, -1) }
                                    if (order.last() != card) Chip(down, icon = Icons.Rounded.KeyboardArrowDown, modifier = Modifier.testTag("down_${card.name}")) { move(card, 1) }
                                    val folded = card in settings.moreCards
                                    Chip(if (folded) t("Show directly") else t("Move under More"), icon = if (folded) Icons.Rounded.VerticalAlignTop else Icons.Rounded.MoreHoriz, modifier = Modifier.testTag("more_${card.name}")) {
                                        app.update { it.copy(moreCards = if (folded) it.moreCards - card else it.moreCards + card) }
                                    }
                                    if (w.sizes && !settings.compact) {
                                        val small = card in settings.compactCards
                                        Chip(if (small) t("Show full size") else t("Show compact"), icon = if (small) Icons.Rounded.UnfoldMore else Icons.Rounded.UnfoldLess, modifier = Modifier.testTag("size_${card.name}")) {
                                            app.update { it.copy(compactCards = if (small) it.compactCards - card else it.compactCards + card) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val waiting = homeWidgets.filter { it.card in settings.hiddenCards }
            if (waiting.isNotEmpty()) item(key = "catalog", contentType = "label") { Text(t("Add widgets"), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleLarge) }
            waiting.groupBy { it.group }.forEach { (group, list) ->
                item(key = group, contentType = "label") { SectionLabel(t(group)) }
                list.forEach { w ->
                    item(key = "add_${w.card.name}", contentType = "add") {
                        SectionCard(Modifier.animateItem(), onClick = { add(w.card) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconTile(w.icon, w.color)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(t(w.name), style = MaterialTheme.typography.titleSmall); Hint(t(w.about)) }
                                FilledTonalIconButton({ add(w.card) }, Modifier.testTag("add_${w.card.name}")) { Icon(Icons.Rounded.Add, t("Add %1", t(w.name))) }
                            }
                        }
                    }
                }
            }
            item(key = "reset", contentType = "button") {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                    OutlinedButton({
                        val before = settings
                        app.update { it.withDefaultHome() }
                        chosen = null
                        Messages.show("Home is back to the default", undo = { app.update { it.copy(homeCards = before.homeCards, hiddenCards = before.hiddenCards, compactCards = before.compactCards, moreCards = before.moreCards, moreOpen = before.moreOpen) } })
                    }, Modifier.heightIn(min = 48.dp).testTag("reset_home")) { Icon(Icons.Rounded.RestartAlt, null, Modifier.padding(end = 8.dp).size(20.dp)); Text(t("Reset to default")) }
                }
            }
        }
    }
}
