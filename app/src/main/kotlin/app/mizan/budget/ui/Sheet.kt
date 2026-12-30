package app.mizan.budget.ui

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A sheet from below. The one of Material works out its place again with every step of the keyboard, and sometimes ended behind it
 * or closed by itself. This one simply stands on the keyboard. A finger pulls it down, by the handle or from the top of what it holds;
 * nothing else moves it. [hold] keeps it open, for example while something is being saved.
 */
@Composable
fun BottomSheet(onDismiss: () -> Unit, hold: () -> Boolean = { false }, content: @Composable ColumnScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    val shown = remember { Animatable(0f) }
    var pulled by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(0) }
    val dismiss by rememberUpdatedState(onDismiss)
    val held by rememberUpdatedState(hold)
    val far = with(LocalDensity.current) { 110.dp.toPx() }
    val fast = with(LocalDensity.current) { 900.dp.toPx() }

    suspend fun back() { val from = pulled; Animatable(from).animateTo(0f, tween(180)) { pulled = value } }
    fun leave() {
        if (held()) return
        scope.launch {
            shown.animateTo(0f, tween(180)); dismiss()
            // Whoever does not close it after all gets it back.
            delay(200); pulled = 0f; shown.animateTo(1f, tween(180))
        }
    }
    fun drop(speed: Float) { if (pulled > far || pulled > 0 && speed > fast) leave() else scope.launch { back() } }

    Dialog(::leave, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        SideEffect {
            window?.run {
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                setDimAmount(0f); setWindowAnimations(0)
                // A window of its own starts with black bars. What is behind them shows here as well.
                addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                WindowCompat.setDecorFitsSystemWindows(this, false)
                @Suppress("DEPRECATION") run { statusBarColor = 0; navigationBarColor = 0 }
                if (Build.VERSION.SDK_INT >= 29) { isNavigationBarContrastEnforced = false; isStatusBarContrastEnforced = false }
                @Suppress("DEPRECATION")
                setSoftInputMode(if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                WindowCompat.getInsetsController(this, decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
            }
        }
        LaunchedEffect(Unit) { shown.animateTo(1f, tween(260)) }
        val ime = WindowInsets.ime; val density = LocalDensity.current
        val pull = remember {
            object : NestedScrollConnection {
                var touching = false
                /** Bringing a box into sight scrolls as well, but only a finger pulls. While somebody types, the sheet stays. */
                val free: Boolean get() = touching && ime.getBottom(density) == 0
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y >= 0 || pulled <= 0) return Offset.Zero
                    val used = maxOf(available.y, -pulled); pulled += used; return Offset(0f, used)
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y <= 0 || !free) return Offset.Zero
                    pulled += available.y; return Offset(0f, available.y)
                }
                override suspend fun onPreFling(available: Velocity): Velocity { if (pulled <= 0) return Velocity.Zero; drop(available.y); return available }
            }
        }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.4f * shown.value) }.pointerInput(Unit) { detectTapGestures { leave() } })
            Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 8.dp).imePadding(), contentAlignment = Alignment.BottomCenter) {
                Surface(
                    Modifier.widthIn(max = 640.dp).fillMaxWidth().onSizeChanged { height = it.height }
                        .graphicsLayer { translationY = (1f - shown.value) * (if (height == 0) 4_000 else height) + pulled }
                        // A tap on the sheet itself is not one beside it.
                        .pointerInput(Unit) { detectTapGestures { } },
                    shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = androidx.compose.foundation.shape.CornerSize(0), bottomEnd = androidx.compose.foundation.shape.CornerSize(0)),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column(
                        Modifier.fillMaxWidth().pointerInput(pull) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); pull.touching = true
                                try { do { val e = awaitPointerEvent(PointerEventPass.Final) } while (e.changes.any { it.pressed }) } finally { pull.touching = false }
                            }
                        }.nestedScroll(pull),
                    ) {
                        val name = t("Close")
                        Box(
                            Modifier.fillMaxWidth().draggable(rememberDraggableState { pulled = maxOf(0f, pulled + it) }, Orientation.Vertical, onDragStopped = { drop(it) })
                                .semantics { contentDescription = name; onClick { leave(); true } }.padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) { Box(Modifier.size(32.dp, 4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant, RectangleShape)) }
                        content()
                    }
                }
            }
        }
    }
}
