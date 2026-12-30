package app.mizan.budget.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.AppSettings
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.barOf
import app.mizan.budget.ui.barPlaces
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.style
import app.mizan.budget.ui.t
import app.mizan.budget.ui.upTo
import app.mizan.core.domain.BottomTabs

/** Which four pages or tools stand around the +. Tap a place, then what should be there. It is kept at once. */
@Composable
fun BottomBarScreen(settings: AppSettings, app: AppViewModel, onBack: () -> Unit) {
    val f = fmt
    val now = remember(settings.bottomTabs) { barOf(settings) }
    var slot by rememberSaveable { mutableIntStateOf(0) }
    val all = remember { barPlaces.map { (title, l) -> title to l.distinctBy { it.route } } }
    val places = remember { all.flatMap { it.second }.associateBy { it.route } }
    // Worked out from what is stored, not from what is drawn, so two quick taps do not undo each other.
    fun set(next: (List<String>) -> List<String>) = app.update { it.copy(bottomTabs = BottomTabs.write(next(barOf(it)))) }
    Screen(t("Customize bottom bar"), onBack, help = HelpPage.EDIT_HOME) { inner ->
        ScreenList(inner) {
            item(key = "hint") { Hint(t("Tap a place, then choose what stands there. The + stays in the middle, with two places on each side.")) }
            item(key = "bar") {
                Surface(Modifier.fillMaxWidth().testTag("bar_preview"), shape = MaterialTheme.shapes.large, color = Color(style.tokens.navBar), border = style.border ?: BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Box(contentAlignment = Alignment.Center) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            now.forEachIndexed { i, route ->
                                // The same distance on both sides, so that the + is in the exact middle here as well.
                                if (i == BottomTabs.SIZE / 2) Box(Modifier.size(64.dp))
                                val p = places.getValue(route)
                                val on = i == slot
                                val where = t("Place %1 of %2", f.digits("${i + 1}"), f.digits("${BottomTabs.SIZE}"))
                                Surface(
                                    { slot = i }, Modifier.weight(1f).padding(2.dp).testTag("slot_$i").semantics { selected = on; contentDescription = where }, shape = MaterialTheme.shapes.medium,
                                    color = if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, border = if (on) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                                ) {
                                    Column(Modifier.heightIn(min = 64.dp).padding(horizontal = 2.dp, vertical = 8.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                                        Icon(p.icon, null, Modifier.size(24.dp), tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(t(p.name), style = MaterialTheme.typography.labelSmall.upTo(1.1f), maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        Surface(Modifier.size(48.dp), shape = MaterialTheme.shapes.large, color = Color(style.tokens.fab), contentColor = Color(style.tokens.onFab)) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null) } }
                    }
                }
            }
            item(key = "reset") {
                OutlinedButton({
                    val before = settings.bottomTabs
                    set { BottomTabs.DEFAULT }
                    Messages.show("The bottom bar is back to the default", undo = { app.update { it.copy(bottomTabs = before) } })
                }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reset_bar"), enabled = now != BottomTabs.DEFAULT) { Icon(Icons.Rounded.RestartAlt, null, Modifier.padding(end = 8.dp).size(20.dp)); Text(t("Reset to default")) }
            }
            all.forEach { (title, list) ->
                item(key = title, contentType = "label") { SectionLabel(t(title)) }
                list.chunked(2).forEach { pair ->
                    item(key = pair[0].route, contentType = "row") {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { p -> Choice(p, now.indexOf(p.route), Modifier.weight(1f)) { val at = slot; set { BottomTabs.put(it, at, p.route) } } }
                            if (pair.size == 1) Box(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Choice(p: Place, at: Int, modifier: Modifier, onClick: () -> Unit) = Surface(
    onClick, modifier.testTag("bar_${p.route}").semantics { selected = at >= 0 }, shape = MaterialTheme.shapes.large, color = if (at >= 0) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow, border = style.border,
) {
    Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IconTile(p.icon, p.color)
        Text(t(p.name), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge.upTo(1.2f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (at >= 0) Icon(Icons.Rounded.CheckCircle, t("On the bar"), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}
