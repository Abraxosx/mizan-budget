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
import app.mizan.budget.MainActivity
import app.mizan.budget.QuickAddActivity
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.RoomShoppingRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.StartupGate
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.core.domain.EntryTemplate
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
    private val planning: RoomPlanningRepository by inject()
    private val gate: StartupGate by inject()

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        if (!gate.isReady()) return provideContent { Text("Mizan") }
        val first = store.current()
        val pinned = planning.templates().first()
        val strings = Strings.load(context, first.settings.language)
        provideContent {
            // Collected here, so an open widget session redraws with the newest figures.
            val state = store.state.collectAsState().value ?: first
            val templates = planning.templates().collectAsState(pinned).value.filter { it.pinned }.take(3)
            val s = state.settings
            val f = Formatter(strings, s)
            // With an app lock on, the home screen must not show what the lock protects.
            val hidden = s.locked || s.hideBalances
            Content(
                f, if (hidden) "••••" else f.money(state.context.safe.total), if (hidden) "" else f.t("Left today: %1", f.money(state.context.safe.leftToday)),
                !hidden && state.context.safe.total < 0, templates,
            )
        }
    }

    @Composable
    private fun Content(f: Formatter, amount: String, today: String, negative: Boolean, templates: List<EntryTemplate>) {
        val context = LocalContext.current
        val surface = ColorProvider(Color(0xFFFFFFFF), Color(0xFF1B1D1C))
        val chip = ColorProvider(Color(0xFFE3F1EE), Color(0xFF243330))
        val strong = ColorProvider(Color(0xFF17201D), Color(0xFFEFF3F1))
        val soft = ColorProvider(Color(0xFF5F6B67), Color(0xFFA3AEAA))
        val accent = ColorProvider(Color(0xFF0F766E), Color(0xFF6FD3C6))
        val alert = ColorProvider(Color(0xFFB5483A), Color(0xFFF2A093))
        Column(GlanceModifier.fillMaxSize().background(surface).cornerRadius(22.dp).padding(14.dp).clickable(actionStartActivity(Intent(context, MainActivity::class.java)))) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    Text(f.t("Safe to spend"), style = TextStyle(color = soft, fontSize = 12.sp))
                    Text(amount, maxLines = 1, style = TextStyle(color = if (negative) alert else strong, fontSize = 22.sp, fontWeight = FontWeight.Bold))
                    if (today.isNotEmpty()) Text(today, maxLines = 1, style = TextStyle(color = soft, fontSize = 12.sp))
                }
                Box(GlanceModifier.width(48.dp).height(48.dp).cornerRadius(16.dp).background(accent).clickable(actionStartActivity(quickAddIntent(context))), contentAlignment = Alignment.Center) {
                    Text("+", style = TextStyle(color = surface, fontSize = 24.sp, fontWeight = FontWeight.Bold))
                }
            }
            if (templates.isNotEmpty()) {
                Spacer(GlanceModifier.height(10.dp))
                Row(GlanceModifier.fillMaxWidth()) {
                    templates.forEach { t ->
                        Box(GlanceModifier.height(48.dp).padding(end = 6.dp).clickable(actionStartActivity(quickAddIntent(context, "?template=${t.id}"))), contentAlignment = Alignment.Center) {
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
            val surface = ColorProvider(Color(0xFFFFFFFF), Color(0xFF1B1D1C))
            val strong = ColorProvider(Color(0xFF17201D), Color(0xFFEFF3F1))
            val soft = ColorProvider(Color(0xFF5F6B67), Color(0xFFA3AEAA))
            val open = Intent(context, MainActivity::class.java).putExtra(MainActivity.ROUTE, "lists").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
