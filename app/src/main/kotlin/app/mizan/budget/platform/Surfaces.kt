package app.mizan.budget.platform

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.service.quicksettings.TileService
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.mizan.budget.AppActivity
import app.mizan.budget.QuickAddActivity
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomShoppingRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.StartupGate
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.ScheduleBuilder
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.Period
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

fun quickAddIntent(context: Context, query: String = ""): Intent =
    Intent(QuickAddActivity.ADD, Uri.parse("mizan://add$query"), context, QuickAddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

class QuickAddTileService : TileService() {
    override fun onClick() {
        super.onClick()
        val intent = quickAddIntent(this, "?type=expense")
        unlockAndRun {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(intent)
        }
    }
}

class SafeToSpendWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SafeToSpendWidget()
}

class SafeToSpendWidget : GlanceAppWidget(), KoinComponent {
    private val store: FinanceStore by inject()
    private val oneTap: OneTap by inject()
    private val gate: StartupGate by inject()

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        if (!gate.isReady()) return provideContent { Text("Mizan") }
        val first = store.current()
        val strings = Strings.load(context, first.settings.language)
        provideContent {
            // Collected here, so an open widget session redraws with the newest figures.
            val state = store.state.collectAsState().value ?: first
            val shortcuts = ShortcutsWidget.shown(state, 3)
            val s = state.settings
            val f = Formatter(strings, s)
            // With an app lock on, the home screen must not show what the lock protects.
            val hidden = s.locked || s.hideBalances
            Themed(context, s) { Content(
                f, if (hidden) "••••" else f.money(state.context.safe.total), if (hidden) "" else f.t("Left today: %1", f.money(state.context.safe.leftToday)),
                !hidden && state.context.safe.total < 0, shortcuts.map { it to ShortcutsWidget.tapAction(context, it, oneTap.ready(it, state)) },
            ) }
        }
    }

    @Composable
    private fun Content(f: Formatter, amount: String, today: String, negative: Boolean, shortcuts: List<Pair<QuickShortcut, androidx.glance.action.Action>>) {
        val context = LocalContext.current
        val chip = tone.heroChip; val strong = tone.heroInk; val soft = tone.heroInk; val accent = tone.heroInk; val alert = tone.heroInk
        Column(GlanceModifier.fillMaxSize().background(androidx.glance.ImageProvider(tone.heroPicture), androidx.glance.layout.ContentScale.FillBounds).cornerRadius(22.dp).padding(14.dp).clickable(actionStartActivity(Intent(context, AppActivity::class.java)))) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    Text(f.t("Safe to spend"), style = TextStyle(color = soft, fontSize = 12.sp))
                    Text(amount, maxLines = 1, style = TextStyle(color = if (negative) alert else strong, fontSize = 22.sp, fontWeight = FontWeight.Bold))
                    if (today.isNotEmpty()) Text(today, maxLines = 1, style = TextStyle(color = soft, fontSize = 12.sp))
                }
                Box(GlanceModifier.width(48.dp).height(48.dp).cornerRadius(16.dp).background(tone.button).clickable(actionStartActivity(quickAddIntent(context))), contentAlignment = Alignment.Center) {
                    Text("+", style = TextStyle(color = tone.onButton, fontSize = 24.sp, fontWeight = FontWeight.Bold))
                }
            }
            if (shortcuts.isNotEmpty()) {
                Spacer(GlanceModifier.height(10.dp))
                Row(GlanceModifier.fillMaxWidth()) {
                    shortcuts.forEach { (t, tap) ->
                        Box(GlanceModifier.height(48.dp).padding(end = 6.dp).clickable(tap), contentAlignment = Alignment.Center) {
                            Text(t.name, maxLines = 1, style = TextStyle(color = accent, fontSize = 13.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.background(chip).cornerRadius(12.dp).padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun refresh(context: Context) { runCatching { SafeToSpendWidget().updateAll(context) } }
    }
}

/** The colours of the theme for the widgets, by day and by night. */
internal class Tone(private val day: app.mizan.core.theme.ThemeTokens, private val night: app.mizan.core.theme.ThemeTokens, dark: Boolean, intensity: Int) {
    private fun pair(get: (app.mizan.core.theme.ThemeTokens) -> Int) = ColorProvider(Color(get(day)), Color(get(night)))
    val chip = pair { it.selected }
    val surface = pair { if (it.amoled) it.background else it.card }
    val strong = pair { it.text }
    val soft = pair { it.muted }
    val track = pair { it.track }
    val good = pair { it.income }
    val warning = pair { it.warning }
    val over = pair { it.over }
    val button = pair { it.button }
    val onButton = pair { it.onButton }
    private val now = if (dark) night else day
    private val hero = now.heroFor(intensity)
    val heroInk = ColorProvider(Color(hero.second), Color(hero.second))
    val heroChip = Color(hero.second).copy(alpha = 0.18f).let { ColorProvider(it, it) }

    /** Widgets cannot draw gradients, so it comes as a small picture that is stretched. */
    val heroPicture: android.graphics.Bitmap by lazy {
        val w = 160; val h = 80
        android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
            val g = hero.first
            val brush = app.mizan.budget.ui.AngleBrush(g.colors.map { Color(it) }, g.angle, g.type, g.stops.map { it / 100f })
            android.graphics.Canvas(b).drawRect(0f, 0f, w.toFloat(), h.toFloat(), android.graphics.Paint().apply { shader = brush.createShader(androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat())) })
        }
    }

    companion object {
        fun of(context: Context, s: app.mizan.budget.data.AppSettings): Tone {
            val dark = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
            val c = java.util.Calendar.getInstance(); val timed = s.look.timedAt(c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE))
            return Tone(app.mizan.budget.ui.tokensFor(context, s, false, timed), app.mizan.budget.ui.tokensFor(context, s, true, timed), dark, s.look.gradients)
        }
    }
}

internal val LocalTone = androidx.compose.runtime.staticCompositionLocalOf<Tone> { error("no theme") }
internal val tone: Tone @Composable get() = LocalTone.current

@Composable
internal fun Themed(context: Context, s: app.mizan.budget.data.AppSettings, content: @Composable () -> Unit) =
    androidx.compose.runtime.CompositionLocalProvider(LocalTone provides androidx.compose.runtime.remember(s.look, s.theme, s.accent, s.ownThemes) { Tone.of(context, s) }, content = content)

/** Title, then either rows or one line that says why there are none. */
@Composable
private fun MoneyWidget(title: String, route: String, empty: String?, rows: @Composable () -> Unit) {
    val context = LocalContext.current
    val open = Intent(context, AppActivity::class.java).putExtra(AppActivity.ROUTE, route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    Column(GlanceModifier.fillMaxSize().background(tone.surface).cornerRadius(22.dp).padding(14.dp).clickable(actionStartActivity(open))) {
        Text(title, maxLines = 1, style = TextStyle(color = tone.soft, fontSize = 13.sp, fontWeight = FontWeight.Medium))
        Spacer(GlanceModifier.height(6.dp))
        if (empty != null) Text(empty, style = TextStyle(color = tone.soft, fontSize = 13.sp)) else rows()
    }
}

class BudgetsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BudgetsWidget()
}

/** What is left in the budgets that need attention first. */
class BudgetsWidget : GlanceAppWidget(), KoinComponent {
    private val store: FinanceStore by inject()
    private val gate: StartupGate by inject()

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        if (!gate.isReady()) return provideContent { Text("Mizan") }
        val first = store.current()
        val strings = Strings.load(context, first.settings.language)
        provideContent {
            val s = store.state.collectAsState().value ?: first
            val f = Formatter(strings, s.settings)
            val views = s.context.budgets.take(4)
            Themed(context, s.settings) { MoneyWidget(f.t("Budgets"), "budgets", if (s.settings.locked) f.t("Hidden while the app lock is on") else if (views.isEmpty()) f.t("No budgets yet") else null) {
                views.forEach { v ->
                    val st = v.status
                    val color = when (st.level) { BudgetLevel.OVER -> tone.over; BudgetLevel.WARNING -> tone.warning; BudgetLevel.OK -> tone.good }
                    Column(GlanceModifier.fillMaxWidth().padding(bottom = 7.dp)) {
                        Row(GlanceModifier.fillMaxWidth()) {
                            Text(f.t(v.budget.name), maxLines = 1, modifier = GlanceModifier.defaultWeight(), style = TextStyle(color = tone.strong, fontSize = 13.sp))
                            Text(if (st.remaining >= 0) f.t("%1 left", f.money(st.remaining)) else f.t("%1 over", f.money(-st.remaining)), maxLines = 1, style = TextStyle(color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium))
                        }
                        Spacer(GlanceModifier.height(3.dp))
                        LinearProgressIndicator((st.usedBps / 10_000f).coerceIn(0f, 1f), GlanceModifier.fillMaxWidth().height(6.dp), color = color, backgroundColor = tone.track)
                    }
                }
            } }
        }
    }
}

class BillsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BillsWidget()
}

/** The next bills and what they cost, for the coming 30 days. */
class BillsWidget : GlanceAppWidget(), KoinComponent {
    private val store: FinanceStore by inject()
    private val gate: StartupGate by inject()

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        if (!gate.isReady()) return provideContent { Text("Mizan") }
        val first = store.current()
        val strings = Strings.load(context, first.settings.language)
        provideContent {
            val s = store.state.collectAsState().value ?: first
            val f = Formatter(strings, s.settings)
            val next = ScheduleBuilder.upcoming(s.context.recurring, Period(s.today, s.today.plusDays(30)), s.context.toBase).filter { it.amount < 0 }.take(5)
            Themed(context, s.settings) { MoneyWidget(f.t("Coming bills"), "recurring", if (s.settings.locked) f.t("Hidden while the app lock is on") else if (next.isEmpty()) f.t("No bills in the next 30 days") else null) {
                next.forEach { b ->
                    Row(GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
                        Column(GlanceModifier.defaultWeight()) {
                            Text(b.label, maxLines = 1, style = TextStyle(color = tone.strong, fontSize = 13.sp))
                            Text(if (b.date == s.today) f.t("Today") else f.date(b.date), maxLines = 1, style = TextStyle(color = tone.soft, fontSize = 11.sp))
                        }
                        Text(f.money(-b.amount), maxLines = 1, style = TextStyle(color = tone.strong, fontSize = 13.sp, fontWeight = FontWeight.Medium))
                    }
                }
            } }
        }
    }
}

object MoneyWidgets {
    suspend fun refresh(context: Context) {
        SafeToSpendWidget.refresh(context)
        ShortcutsWidget.refresh(context)
        runCatching { BudgetsWidget().updateAll(context) }
        runCatching { BillsWidget().updateAll(context) }
        ShoppingWidget.refresh(context)
    }
}

class ShoppingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ShoppingWidget()
}

/** The first shopping list with its open items. A tap ticks one off without opening the app. */
class ShoppingWidget : GlanceAppWidget(), KoinComponent {
    private val shopping: RoomShoppingRepository by inject()
    private val settings: SettingsStore by inject()
    private val gate: StartupGate by inject()

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        if (!gate.isReady()) return provideContent { Text("Mizan") }
        val s = settings.now()
        val f = Formatter(Strings.load(context, s.language), s)
        val firstLists = shopping.lists().first()
        val firstItems = shopping.items().first()
        provideContent {
            val lists = shopping.lists().collectAsState(firstLists).value
            val all = shopping.items().collectAsState(firstItems).value
            // The list with the most to buy is the one that matters now.
            val list = lists.maxByOrNull { l -> all.count { it.listId == l.id && !it.checked } }
            val items = all.filter { it.listId == list?.id && !it.checked }
            Themed(context, s) {
            val surface = tone.surface; val strong = tone.strong; val soft = tone.soft
            val open = Intent(context, AppActivity::class.java).putExtra(AppActivity.ROUTE, "lists").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            Column(GlanceModifier.fillMaxSize().background(surface).cornerRadius(22.dp).padding(14.dp)) {
                Text(if (s.locked || list == null) f.t("Shopping lists") else list.name, maxLines = 1, modifier = GlanceModifier.fillMaxWidth().height(32.dp).clickable(actionStartActivity(open)), style = TextStyle(color = strong, fontSize = 15.sp, fontWeight = FontWeight.Bold))
                if (s.locked) Text(f.t("Hidden while the app lock is on"), style = TextStyle(color = soft, fontSize = 13.sp))
                else if (items.isEmpty()) Text(f.t("Nothing to buy"), style = TextStyle(color = soft, fontSize = 13.sp))
                else LazyColumn { items(items, { it.id }) { i ->
                    CheckBox(false, actionRunCallback<TickItem>(actionParametersOf(TickItem.ITEM to i.id)), GlanceModifier.fillMaxWidth().padding(vertical = 6.dp), i.name, style = TextStyle(color = strong, fontSize = 14.sp), maxLines = 1)
                } }
            }
            }
        }
    }

    companion object {
        suspend fun refresh(context: Context) { runCatching { ShoppingWidget().updateAll(context) } }
    }
}

class TickItem : ActionCallback, KoinComponent {
    private val shopping: RoomShoppingRepository by inject()

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val item = shopping.items().first().firstOrNull { it.id == parameters[ITEM] } ?: return
        runCatching { shopping.saveItem(item.copy(checked = true)) }
        ShoppingWidget.refresh(context)
    }

    companion object { val ITEM = ActionParameters.Key<Long>("item") }
}
