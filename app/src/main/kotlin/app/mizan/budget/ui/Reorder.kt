package app.mizan.budget.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback

/** The list after [from] was dragged onto the place of [to]. */
fun <T> List<T>.moved(from: T, to: T): List<T> {
    val target = indexOf(to)
    if (from == to || target < 0 || from !in this) return this
    return toMutableList().apply { remove(from); add(target, from) }
}

/** Puts [shown] in its new order while the entries that are not shown keep their places. */
fun <T> List<T>.withShownOrder(shown: List<T>): List<T> {
    val next = shown.iterator()
    val known = shown.toSet()
    return map { if (it in known) next.next() else it }
}

/** Press and hold an item of a lazy list, then drag it. [dragged] is the key of the item in hand. */
@Stable
class ReorderState(val list: LazyListState) {
    internal var onMove: (Any, Any) -> Unit = { _, _ -> }
    internal var onDrop: () -> Unit = {}
    /** Held and let go without moving it. */
    var onHold: ((Any) -> Unit)? = null
    internal var travelled = 0f
    internal var canMove: (Any) -> Boolean = { true }

    var dragged by mutableStateOf<Any?>(null)
        internal set
    /** Where the top edge of the item in hand is drawn, inside the list. */
    internal var top by mutableFloatStateOf(0f)
    private fun item(key: Any?): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    /** How far the item in hand is drawn from its own place. */
    val shift: Float get() = item(dragged)?.let { top - it.offset } ?: 0f

    /** A finger is on a handle. The item around it then leaves the gesture alone. */
    internal var handled = false

    internal fun pick(key: Any): Boolean {
        top = (item(key) ?: return false).offset.toFloat()
        dragged = key
        return true
    }

    internal fun drop() { if (dragged != null) { dragged = null; onDrop() } }

    /** Swaps places once the item in hand has passed the middle of another one. */
    internal fun settle() {
        val target = over() ?: return
        val mine = dragged ?: return
        if (!canMove(target.key)) return
        // The list follows its first item by key, so without this it would jump along with the item.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        onMove(mine, target.key)
    }

    /** The item whose middle has been passed. Tall and short items do not flicker back and forth this way. */
    internal fun over(): LazyListItemInfo? {
        val mine = item(dragged) ?: return null
        val bottom = top + mine.size
        return list.layoutInfo.visibleItemsInfo.firstOrNull { o ->
            val middle = o.offset + o.size / 2f
            o.key != mine.key && if (o.index > mine.index) bottom > middle else top < middle
        }?.let { first -> if (first.index > mine.index) list.layoutInfo.visibleItemsInfo.last { it.index > mine.index && top + mine.size > it.offset + it.size / 2f } else first }
    }

    /** Pixels to scroll in the next frame when the item is held against an edge. */
    internal fun edge(): Float {
        val mine = item(dragged) ?: return 0f
        val room = list.layoutInfo
        val above = room.viewportStartOffset + room.beforeContentPadding - top
        val below = top + mine.size - (room.viewportEndOffset - room.afterContentPadding)
        return when {
            above > 0 && list.canScrollBackward -> -minOf(above / 6f, 24f)
            below > 0 && list.canScrollForward -> minOf(below / 6f, 24f)
            else -> 0f
        }
    }
}

/** [canMove] says which keys may be passed, [onMove] is called while dragging and [onDrop] once at the end. */
@Composable
fun rememberReorderState(list: LazyListState, canMove: (Any) -> Boolean, onMove: (Any, Any) -> Unit, onDrop: () -> Unit): ReorderState {
    val state = remember(list) { ReorderState(list) }
    val haptics = LocalHapticFeedback.current
    // Every place that is passed can be felt.
    SideEffect { state.canMove = canMove; state.onMove = { a, b -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); onMove(a, b) }; state.onDrop = onDrop }
    // Frames are only asked for while the item is held against an edge.
    val atEdge by remember(state) { derivedStateOf { state.dragged != null && state.edge() != 0f } }
    LaunchedEffect(atEdge) {
        while (atEdge) {
            withFrameNanos { }
            state.list.scrollBy(state.edge())
            state.settle()
        }
    }
    return state
}

/** Goes on each item, not on the list: the list would take the movement for scrolling first. */
@Composable
fun Modifier.reorderItem(state: ReorderState, key: Any): Modifier {
    val haptics = LocalHapticFeedback.current
    return pointerInput(state, key) {
        var mine = false
        detectDragGesturesAfterLongPress(
            onDragStart = { mine = !state.handled && state.pick(key); state.travelled = 0f; if (mine) haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
            onDragEnd = { if (mine) { val still = state.travelled < 24f; state.drop(); if (still) state.onHold?.invoke(key) } },
            onDragCancel = { if (mine) state.drop() },
        ) { change, amount ->
            if (mine && state.dragged == key) { change.consume(); state.travelled += kotlin.math.abs(amount.y) + kotlin.math.abs(amount.x); state.top += amount.y; state.settle() }
        }
    }
}

/** For a handle: the drag begins at once, without holding first. */
@Composable
fun Modifier.reorderHandle(state: ReorderState, key: Any): Modifier {
    val haptics = LocalHapticFeedback.current
    return pointerInput(state, key) {
        awaitEachGesture {
            val finger = awaitFirstDown(requireUnconsumed = false)
            state.handled = true
            try {
                val first = awaitVerticalTouchSlopOrCancellation(finger.id) { change, over ->
                    change.consume()
                    if (state.pick(key)) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); state.top += over }
                } ?: return@awaitEachGesture
                verticalDrag(first.id) { change -> if (state.dragged == key) { val by = change.positionChange().y; change.consume(); state.top += by; state.settle() } }
            } finally {
                state.handled = false
                state.drop()
            }
        }
    }
}
