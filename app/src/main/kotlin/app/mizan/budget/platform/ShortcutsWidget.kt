package app.mizan.budget.platform

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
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
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.mizan.budget.AppActivity
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.StartupGate
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.Shortcuts
import app.mizan.core.domain.TelemetryEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Writes down a shortcut from the launcher, without the app being opened, and can take the last one back. */
class OneTap(private val store: FinanceStore, private val planning: RoomPlanningRepository, private val now: () -> Long = Clock::now) {
    class Done(val name: String, val at: Long, internal val tapped: RoomPlanningRepository.Tapped)

    private val done = MutableStateFlow<Done?>(null)
    /** The last entry written this way. It lives only in memory, because a name is nobody's business outside the ledger. */
    val last: StateFlow<Done?> = done.asStateFlow()
    private val lock = Mutex()

    /** True when a tap can write [x] as it stands. Otherwise the widget opens the form. */
    fun ready(x: QuickShortcut, s: FinanceState): Boolean = Shortcuts.draft(x, s.activeAccounts, s.activeCategories, s.today, now())?.let { s.context.toBase(it.accountId, it.amount) > 0 } == true

    /** Null when nothing was written: the shortcut is gone, incomplete, or was tapped twice by accident. */
    suspend fun log(key: String): Done? = lock.withLock {
        val s = store.current()
        val at = now()
        val x = (s.shortcuts + withContext(Dispatchers.Default) { s.habits(at) }).firstOrNull { Shortcuts.key(it) == key } ?: return null
        done.value?.let { if (it.name == x.name && at - it.at < TWICE) return null }
        val draft = Shortcuts.draft(x, s.activeAccounts, s.activeCategories, s.today, at) ?: return null
        val inBase = s.context.toBase(draft.accountId, draft.amount).takeIf { it > 0 } ?: return null
        Done(x.name, at, planning.tap(x, draft, inBase).also { w -> if (s.settings.roundUp > 0) w.transactionId?.let { planning.roundUp(it, s.settings.roundUpGoal, s.settings.roundUp) } }).also { done.value = it; Diagnostics.event(TelemetryEvent.WIDGET_LOGGED) }
    }

    suspend fun undo(): String? = lock.withLock {
        val d = done.value ?: return null
        planning.undoTap(d.tapped)
        done.value = null
        d.name
    }

    companion object {
        /** The launcher sometimes reports one touch as two. */
        const val TWICE = 1_200L
        /** For this long the widget offers to take it back. */
        const val UNDO = 10 * 60_000L
    }
}

class ShortcutsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ShortcutsWidget()
}

/** The pinned shortcuts and what fits this hour. A tap saves the entry without opening the app. */
class ShortcutsWidget : GlanceAppWidget(), KoinComponent {
    private val store: FinanceStore by inject()
    private val gate: StartupGate by inject()
    private val oneTap: OneTap by inject()

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        if (!gate.isReady()) return provideContent { Text("Mizan") }
        val first = store.current()
        val strings = Strings.load(context, first.settings.language)
        provideContent {
            val s = store.state.collectAsState().value ?: first
            val done = oneTap.last.collectAsState().value?.takeIf { Clock.now() - it.at < OneTap.UNDO }
            Themed(context, s.settings) { Content(s, Formatter(strings, s.settings), shown(s, ROOM), done) }
        }
    }

    @Composable
    private fun Content(s: FinanceState, f: Formatter, all: List<QuickShortcut>, done: OneTap.Done?) {
        val context = LocalContext.current
        val open = actionStartActivity(Intent(context, AppActivity::class.java).putExtra(AppActivity.ROUTE, "shortcuts").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Column(GlanceModifier.fillMaxSize().background(tone.surface).cornerRadius(22.dp).padding(12.dp)) {
            if (done == null) Text(f.t("1-tap shortcuts"), maxLines = 1, modifier = GlanceModifier.fillMaxWidth().height(30.dp).clickable(open), style = TextStyle(color = tone.soft, fontSize = 13.sp, fontWeight = FontWeight.Medium))
            else Row(GlanceModifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("✓ " + f.t("Saved: %1", done.name), maxLines = 1, modifier = GlanceModifier.defaultWeight(), style = TextStyle(color = tone.good, fontSize = 13.sp, fontWeight = FontWeight.Medium))
                Text(f.t("Undo"), modifier = GlanceModifier.clickable(actionRunCallback<UndoShortcut>()).padding(horizontal = 10.dp, vertical = 8.dp), style = TextStyle(color = tone.good, fontSize = 13.sp, fontWeight = FontWeight.Bold))
            }
            if (all.isEmpty()) Text(f.t("Add a shortcut in Mizan, or keep writing down what you buy. Shortcuts then come from your habits."), modifier = GlanceModifier.clickable(open), style = TextStyle(color = tone.soft, fontSize = 13.sp))
            else LazyColumn {
                items(all.chunked(2)) { row ->
                    Row(GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
                        row.forEachIndexed { i, x ->
                            if (i > 0) Spacer(GlanceModifier.width(6.dp))
                            Tile(x, s, f, tapAction(context, x, oneTap.ready(x, s)), GlanceModifier.defaultWeight())
                        }
                        if (row.size == 1) { Spacer(GlanceModifier.width(6.dp)); Spacer(GlanceModifier.defaultWeight()) }
                    }
                }
            }
        }
    }

    @Composable
    private fun Tile(x: QuickShortcut, s: FinanceState, f: Formatter, tap: Action, modifier: GlanceModifier) {
        val amount = amountShown(x, s, f)
        Column(modifier.height(54.dp).background(tone.chip).cornerRadius(14.dp).clickable(tap).padding(horizontal = 10.dp, vertical = 6.dp).semantics { contentDescription = listOfNotNull(amount, x.name).joinToString(" · ") }, verticalAlignment = Alignment.CenterVertically) {
            if (amount != null) Text(amount, maxLines = 1, style = TextStyle(color = tone.strong, fontSize = 14.sp, fontWeight = FontWeight.Bold))
            Text(x.name, maxLines = 1, style = TextStyle(color = if (amount == null) tone.strong else tone.soft, fontSize = if (amount == null) 14.sp else 12.sp))
        }
    }

    companion object {
        private const val ROOM = 10

        suspend fun refresh(context: Context) { runCatching { ShortcutsWidget().updateAll(context) } }

        /** Pinned ones first. What a person keeps off Home stays off the launcher as well. */
        fun shown(s: FinanceState, room: Int): List<QuickShortcut> = Shortcuts.shown(s.allShortcuts.filter { it.pinned }, s.habits(), room)

        /** With an app lock or hidden balances the launcher shows names only. */
        fun amountShown(x: QuickShortcut, s: FinanceState, f: Formatter): String? =
            if (s.settings.locked || s.settings.hideBalances) null else x.amount?.let { f.money(it, x.currency.ifEmpty { s.account(x.accountId)?.currency ?: s.settings.baseCurrency }) }

        fun tapAction(context: Context, x: QuickShortcut, ready: Boolean): Action =
            if (ready) actionRunCallback<LogShortcut>(actionParametersOf(LogShortcut.KEY to Shortcuts.key(x))) else actionStartActivity(quickAddIntent(context, "?template=${x.id}"))
    }
}

/** Runs in the background after a tap on a shortcut. */
class LogShortcut : ActionCallback, KoinComponent {
    private val oneTap: OneTap by inject()

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val done = runCatching { oneTap.log(parameters[KEY] ?: return) }.getOrNull()
        ShortcutsWidget.refresh(context)
        if (done != null) say(context) { it.t("Saved: %1", done.name) }
    }

    companion object { val KEY = ActionParameters.Key<String>("shortcut") }
}

class UndoShortcut : ActionCallback, KoinComponent {
    private val oneTap: OneTap by inject()

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val name = runCatching { oneTap.undo() }.getOrNull()
        ShortcutsWidget.refresh(context)
        say(context) { if (name != null) it.t("%1 moved to the trash", name) else it.t("Open Mizan to delete the entry.") }
    }
}

private suspend fun KoinComponent.say(context: Context, text: (Formatter) -> String) {
    val s = getKoin().get<FinanceStore>().current().settings
    val line = text(Formatter(Strings.load(context, s.language), s))
    withContext(Dispatchers.Main) { Toast.makeText(context.applicationContext, line, Toast.LENGTH_SHORT).show() }
}
