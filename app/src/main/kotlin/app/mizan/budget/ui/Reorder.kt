package app.mizan.budget.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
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
    var dragged by mutableStateOf<Any?>(null)
        internal set
    /** Where the top edge of the item in hand is drawn, inside the list. */
    internal var top by mutableFloatStateOf(0f)
    private fun item(key: Any?): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    /** How far the item in hand is drawn from its own place. */
    val shift: Float get() = item(dragged)?.let { top - it.offset } ?: 0f

    internal fun at(y: Float): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }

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

/**
 * [canMove] says which keys may be picked up or passed, [onMove] is called while dragging and [onDrop] once at the end.
 * Goes on the lazy list itself.
 */
@Composable
fun Modifier.reorderable(state: ReorderState, canMove: (Any) -> Boolean, onMove: (Any, Any) -> Unit, onDrop: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val allowed by rememberUpdatedState(canMove)
    val move by rememberUpdatedState(onMove)
    val drop by rememberUpdatedState(onDrop)
    fun settle() {
        val target = state.over() ?: return
        val mine = state.dragged ?: return
        if (!allowed(target.key)) return
        // The list follows its first item by key, so without this it would jump along with the item.
        state.list.requestScrollToItem(state.list.firstVisibleItemIndex, state.list.firstVisibleItemScrollOffset)
        move(mine, target.key)
    }
    LaunchedEffect(state.dragged) {
        while (state.dragged != null) {
            withFrameNanos { }
            val by = state.edge()
            if (by != 0f) { state.list.scrollBy(by); settle() }
        }
    }
    return pointerInput(state) {
        detectDragGesturesAfterLongPress(
            onDragStart = { at ->
                // Pointer positions start at the edge of the list, item offsets after its padding.
                val found = state.at(at.y + state.list.layoutInfo.viewportStartOffset)
                if (found != null && allowed(found.key)) {
                    state.top = found.offset.toFloat()
                    state.dragged = found.key
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
            onDragEnd = { if (state.dragged != null) { state.dragged = null; drop() } },
            onDragCancel = { if (state.dragged != null) { state.dragged = null; drop() } },
        ) { change, amount ->
            if (state.dragged != null) { change.consume(); state.top += amount.y; settle() }
        }
    }
}

@Composable
fun rememberReorderState(list: LazyListState): ReorderState = remember(list) { ReorderState(list) }
