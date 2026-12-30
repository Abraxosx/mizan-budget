package app.mizan.budget

import app.mizan.budget.ui.rememberTokens
import app.mizan.budget.data.LooksRepository
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.metrics.performance.JankStats
import app.mizan.budget.account.AccountRepository
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.StartupGate
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.platform.FrameWatch
import app.mizan.budget.ui.AppLock
import app.mizan.budget.ui.AppUi
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.LocalMessages
import app.mizan.budget.ui.MessageBar
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanNavigation
import app.mizan.budget.ui.MizanTheme
import app.mizan.budget.ui.PageOutline
import app.mizan.budget.ui.TwoChoices
import app.mizan.budget.ui.screens.CrashQuestion
import app.mizan.budget.ui.screens.LockScreen
import app.mizan.budget.ui.screens.QuickAddHost
import app.mizan.budget.ui.screens.QuickAddUi
import app.mizan.budget.ui.screens.QuickAddViewModel
import app.mizan.budget.ui.screens.RecoveryScreen
import app.mizan.budget.ui.setGuardedContent
import app.mizan.core.domain.TxType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/** Asks for the fastest refresh rate the panel offers. */
private fun FragmentActivity.requestSmoothest() {
    val display = if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
    val current = display?.mode ?: return
    val best = display.supportedModes.filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
    window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId; preferredRefreshRate = best.refreshRate }
}

/** Shared by both windows: knows when the app itself sent the person to a picker or the camera. */
abstract class MizanActivity : FragmentActivity() {
    protected val lock: AppLock by inject()
    protected val gate: StartupGate by inject()

    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        lock.expectReturn()
        super.startActivityForResult(intent, requestCode, options)
    }

    /** Nothing that needs the ledger is even created before it is open. */
    @Composable
    protected fun WhenReady(content: @Composable () -> Unit) {
        val state by gate.state.collectAsStateWithLifecycle()
        when (state) {
            StartupGate.State.OPENING -> Unit
            StartupGate.State.READY -> content()
            else -> RecoveryScreen(state == StartupGate.State.KEY_LOST) {
                gate.startFresh()
                startActivity(Intent.makeRestartActivityTask(ComponentName(this, AppActivity::class.java)))
                Runtime.getRuntime().exit(0)
            }
        }
    }
}

/** Theme, language, lock and window flags shared by both windows. */
@Composable
internal fun FragmentActivity.Shell(app: AppViewModel, lock: AppLock, floating: Boolean, content: @Composable (AppUi) -> Unit) {
    val ui by app.ui.collectAsStateWithLifecycle()
    val state = ui ?: return
    val kept = rememberSaveableStateHolder()
    val unlocked by lock.unlocked.collectAsStateWithLifecycle()
    val s: AppSettings = state.settings
    val dark = rememberTokens(s).dark
    LaunchedEffect(dark, floating) {
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(style, style)
    }
    LaunchedEffect(s.secureScreen, s.locked, unlocked) {
        // Android 13 can leave the preview in Recents blank without blocking screenshots.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!s.locked)
        val secure = s.secureScreen || (s.locked && !unlocked)
        if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    // Older phones take the picture for Recents right after the pause, so the window is protected just before it.
    if (Build.VERSION.SDK_INT < 33) {
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { if (s.locked) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (s.locked && unlocked && !s.secureScreen) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    val styles by org.koin.compose.koinInject<LooksRepository>().styles.collectAsStateWithLifecycle()
    MizanTheme(s, state.formatter, styles) {
        Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
            // The holder keeps the open screen and its half-filled forms while the lock covers them.
            if (s.locked && !unlocked) LockScreen(s, lock) else kept.SaveableStateProvider("app") { content(state) }
        }
    }
}

@Composable
internal fun MessageHost(host: SnackbarHostState, f: Formatter, app: AppViewModel) {
    val formatter by rememberUpdatedState(f)
    val accessibility = LocalAccessibilityManager.current ?: return
    LaunchedEffect(Unit) {
        // The newest message replaces the one on screen instead of waiting behind it.
        Messages.all.collectLatest { m ->
            val text = formatter.t(m.key, *m.args.map(formatter::digits).toTypedArray())
            // Long enough to read and to reach Undo. Longer when the phone is set to give more time.
            val wait = accessibility.calculateRecommendedTimeoutMillis(if (m.edit != null) 4_000L else if (m.undo != null) 5_000L else 2_500L, containsIcons = false, containsText = true, containsControls = m.undo != null)
            val result = withTimeoutOrNull(wait) { host.showSnackbar(TwoChoices(text, if (m.undo != null) formatter.t("Undo") else null, if (m.edit != null) formatter.t("Edit") else null, m.edit ?: {})) }
            if (result == SnackbarResult.ActionPerformed) app.undoable(m)
        }
    }
}

class AppActivity : MizanActivity() {
    private val app: AppViewModel by viewModel()
    private val quick: QuickAddViewModel by viewModel()
    private val account: AccountRepository by inject()
    private val family: FamilyRepository by inject()
    private val share: app.mizan.budget.data.ShareRepository by inject()
    private val route = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestSmoothest()
        if (savedInstanceState == null) open(intent)
        // Only a start from nothing says how long the app takes; a process that was already there would look slow.
        val cold = savedInstanceState == null && SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime() < 3_000
        setGuardedContent {
            WhenReady { Shell(app, lock, floating = false) { ui ->
                val host = remember { SnackbarHostState() }
                var finishedBadly by rememberSaveable { mutableStateOf(Diagnostics.crashedBefore) }
                CompositionLocalProvider(LocalMessages provides host) {
                val target by route.collectAsStateWithLifecycle()
                MessageHost(host, ui.formatter, app)
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val finance = ui.finance
                    if (finance != null) LaunchedEffect(Unit) { if (cold) Diagnostics.started(SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()) }
                    if (ui.settings.onboarded && finance == null) PageOutline()
                    else MizanNavigation(ui, app, quick, maxWidth, target) { route.value = null }
                    MessageBar(host, Modifier.align(Alignment.BottomCenter).then(MizanNavigation.snackbarPadding(maxWidth)))
                }
                Jank()
                if (finishedBadly && !ui.settings.crashAsked && !ui.settings.crashReports) CrashQuestion { yes -> finishedBadly = false; app.update { it.copy(crashAsked = true, crashReports = yes) } }
                }
            } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Only known screens can be opened from outside.
        open(intent)
    }

    private fun open(intent: Intent) {
        val link = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.scheme == "mizan" && (it.host == "login" || it.host == "auth") }
        val invite = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.scheme == "mizan" && it.host == "family" }
        val bill = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.scheme == "mizan" && it.host == "share" }
        if (bill != null) { share.arrived.value = bill.toString(); route.value = "outings" }
        else if (invite != null) { family.arrived.value = invite.toString(); route.value = "family" }
        else if (link != null) { account.arrived.value = link; route.value = "account" }
        else route.value = intent.getStringExtra(ROUTE)?.takeIf(::known)
    }

    @Composable
    private fun Jank() {
        val view = LocalView.current
        DisposableEffect(view) {
            val stats = JankStats.createAndTrack(window, FrameWatch)
            onDispose { stats.isTrackingEnabled = false }
        }
    }

    companion object {
        const val ROUTE = "route"
        private val ROUTES = setOf("home", "review", "planned", "backup", "family", "lists", "budgets", "insights", "accounts", "recurring", "settings", "cash", "account", "export", "shortcuts", "commitments", "subscriptions", "vault", "copilot?voice=1", "cards", "groups", "outings", "reports", "reports/THIS_MONTH")
        private val ENTRY = Regex("(tx|outing|group)/[0-9]{1,18}")
        private fun known(route: String) = route in ROUTES || ENTRY.matches(route)
    }
}

/** Quick-Add on its own, floating over whatever app is open. */
class QuickAddActivity : MizanActivity() {
    private val app: AppViewModel by viewModel()
    private val quick: QuickAddViewModel by viewModel()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestSmoothest()
        // After the process was ended in the background, the empty form starts over from what opened it.
        if (savedInstanceState == null || !quick.started) handle(intent)
        setGuardedContent {
            WhenReady { Shell(app, lock, floating = true) { ui ->
                val finance = ui.finance
                val host = remember { SnackbarHostState() }
                MessageHost(host, ui.formatter, app)
                CompositionLocalProvider(LocalMessages provides host) { Box(Modifier.fillMaxSize()) {
                    if (!ui.settings.onboarded) LaunchedEffect(Unit) { startActivity(Intent(this@QuickAddActivity, AppActivity::class.java)); finish() }
                    else if (finance != null) {
                        val saved = ui.formatter.t("Saved")
                        QuickAddHost(quick, finance, { finish() }, onOuting = { id -> startActivity(Intent(this@QuickAddActivity, AppActivity::class.java).putExtra(AppActivity.ROUTE, "outing/$id")) }, onSaved = { Toast.makeText(this@QuickAddActivity, saved, Toast.LENGTH_SHORT).show() })
                    }
                    MessageBar(host, Modifier.align(Alignment.TopCenter))
                    // There is no form to close after a sentence for the shopping list, only a message with its undo.
                    val listed by quick.listed.collectAsStateWithLifecycle()
                    LaunchedEffect(listed) { if (listed) { kotlinx.coroutines.delay(4_000); finish() } }
                } }
            } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        quick.listed.value = false
        handle(intent)
    }

    /** A foreign app must not be able to point us at our own private files. */
    private fun foreign(u: Uri) = u.scheme == "content" && u.authority?.startsWith(packageName) != true

    private fun handle(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            val streams = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)).orEmpty().filter(::foreign)
            if (streams.isNotEmpty()) quick.share(streams) else quick.openNew()
            return
        }
        if (intent.action == Intent.ACTION_SEND) {
            val stream = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            when {
                stream != null && foreign(stream) -> quick.share(listOf(stream))
                !text.isNullOrBlank() -> quick.openText(text)
                else -> quick.openNew()
            }
            return
        }
        val data = intent.data
        if (data != null && data.scheme == "mizan") quick.openFrom(data, trusted = intent.action == ADD) else quick.openNew(TxType.EXPENSE, ask = QuickAddUi.AskFor.NOTHING)
    }

    companion object {
        /** Used by the app's own tile, widget and shortcuts. Links from outside arrive as VIEW and are trusted less. */
        const val ADD = "app.mizan.budget.ADD"
    }
}
