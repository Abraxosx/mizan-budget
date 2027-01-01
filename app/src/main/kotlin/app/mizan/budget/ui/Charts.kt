package app.mizan.budget.ui

import app.mizan.core.math.MoneyMath
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mizan.core.domain.Sankey
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import app.mizan.core.math.StatsMath
import app.mizan.core.math.TimeRanges
import app.mizan.core.math.Weekday
import kotlin.math.atan2
import kotlin.math.hypot
import kotlinx.collections.immutable.ImmutableList

/*
 * All charts are drawn on Canvas from finished numbers. Pixel positions use Float, money never does:
 * amounts arrive as Long and are only turned into a ratio at the moment of drawing.
 */

private fun ratio(value: Long, max: Long): Float = if (max <= 0) 0f else (value.toDouble() / max).toFloat().coerceIn(0f, 1f)

/** Fixed palette for entries without their own colour; readable on light and dark. */
val ChartPalette = listOf(0xFF2A9D8F, 0xFFC4683C, 0xFF4B6FA5, 0xFFB0892F, 0xFF7A6BC4, 0xFFB5545C, 0xFF5B8A72, 0xFFAD5389, 0xFF577590).map { Color(it) }

@Composable
fun chartColor(argb: Int, index: Int): Color {
    // The theme's own palette is already made for its cards.
    val own = LocalStyle.current.chart
    if (argb == 0) return own[index % own.size]
    val c = Color(argb)
    return if (moneyColors.dark) lerp(c, Color.White, 0.25f) else c
}

@Composable
private fun reveal(key: Any?): State<Float> {
    val p = remember { Animatable(0f) }
    LaunchedEffect(key) { p.snapTo(0f); p.animateTo(1f, Motion.settle()) }
    return p.asState()
}

/** Actual cumulative spending against a straight line to the planned total. */
@Composable
fun PaceChart(actual: ImmutableList<Long>, days: Int, target: Long, modifier: Modifier = Modifier, height: Dp = 170.dp, onDay: ((Int) -> Unit)? = null) {
    val shown = reveal(actual)
    val colors = moneyColors
    val spent = actual.lastOrNull() ?: 0L
    val over = target > 0 && actual.isNotEmpty() && spent.toDouble() / target > actual.size.toDouble() / days
    val line = if (over) colors.expense else colors.income
    val guide = MaterialTheme.colorScheme.outline
    val max = maxOf(spent, target, 1L)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val f = fmt
    val spoken = f.t("Spent %1 of a planned %2", f.money(spent), f.money(target))
    Column(modifier) {
        val tap = if (onDay == null) Modifier else Modifier.pointerInput(actual, rtl) {
            detectTapGestures { at -> if (actual.isNotEmpty()) onDay((((if (rtl) size.width - at.x else at.x) * days / size.width).toInt()).coerceIn(0, actual.size - 1)) }
        }
        Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = spoken }.then(tap)) {
            fun x(day: Int) = (size.width * day / days.coerceAtLeast(1)).let { if (rtl) size.width - it else it }
            fun y(v: Long) = size.height - 4.dp.toPx() - (size.height - 10.dp.toPx()) * ratio(v, max)
            for (i in 0..3) drawLine(colors.track, Offset(0f, size.height * i / 3.02f + 2), Offset(size.width, size.height * i / 3.02f + 2), 1.dp.toPx())
            if (target > 0) drawLine(guide, Offset(x(0), y(0)), Offset(x(days), y(target)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx())))
            if (actual.isEmpty()) return@Canvas
            val path = Path().apply { moveTo(x(0), y(0)); actual.forEachIndexed { i, v -> lineTo(x(i + 1), y(v)) } }
            val fill = Path().apply { addPath(path); lineTo(x(actual.size), size.height); lineTo(x(0), size.height); close() }
            val w = size.width * shown.value
            clipRect(left = if (rtl) size.width - w else 0f, right = if (rtl) size.width else w) {
                drawPath(fill, line.copy(alpha = 0.12f))
                drawPath(path, line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            if (shown.value > 0.95f) drawCircle(line, 5.dp.toPx(), Offset(x(actual.size), y(spent)))
        }
        AxisLabels(f.digits("1"), f.digits("$days"))
    }
}

@Composable
private fun AxisLabels(start: String, end: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        val style = MaterialTheme.typography.labelSmall
        Text(start, style = style, color = color)
        Text(end, style = style, color = color)
    }
}

/** Line for balances or net worth; draws a zero line when values cross it. */
@Composable
fun TrendChart(values: ImmutableList<Long>, startLabel: String, endLabel: String, modifier: Modifier = Modifier, height: Dp = 150.dp, mark: Int? = null, plannedFrom: Int? = null, color: Color? = null) {
    if (values.size < 2) return
    val shown = reveal(values)
    val colors = moneyColors
    val accent = color ?: MaterialTheme.colorScheme.primary
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val high = maxOf(values.max(), 0L)
    val low = minOf(values.min(), 0L).let { if (values.min() > 0 && values.min() > high / 2) values.min() - (high - values.min()) / 4 - 1 else it }
    val f = fmt
    val spoken = f.t("From %1 to %2", f.money(values.first()), f.money(values.last()))
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = spoken }) {
            val span = (high - low).coerceAtLeast(1)
            val pad = 8.dp.toPx()
            fun x(i: Int) = (size.width * i / (values.size - 1)).let { if (rtl) size.width - it else it }
            fun y(v: Long) = size.height - pad - (size.height - 2 * pad) * ratio(v - low, span)
            if (low < 0) drawLine(colors.expense.copy(alpha = 0.6f), Offset(0f, y(0)), Offset(size.width, y(0)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            val path = Path().apply { values.forEachIndexed { i, v -> if (i == 0) moveTo(x(0), y(v)) else lineTo(x(i), y(v)) } }
            val fill = Path().apply { addPath(path); lineTo(x(values.size - 1), size.height); lineTo(x(0), size.height); close() }
            val w = size.width * shown.value
            clipRect(left = if (rtl) size.width - w else 0f, right = if (rtl) size.width else w) {
                drawPath(fill, accent.copy(alpha = 0.10f))
                // What lies ahead is a guess, so it is dashed.
                val known = if (plannedFrom == null) path else Path().apply { for (i in 0..plannedFrom.coerceIn(0, values.lastIndex)) if (i == 0) moveTo(x(0), y(values[0])) else lineTo(x(i), y(values[i])) }
                drawPath(known, accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (plannedFrom != null) drawPath(Path().apply { for (i in plannedFrom.coerceIn(0, values.lastIndex)..values.lastIndex) if (i == plannedFrom) moveTo(x(i), y(values[i])) else lineTo(x(i), y(values[i])) }, accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 12f))))
                if (mark != null && mark in values.indices) { val c = if (values[mark] < 0) colors.expense else colors.warning; drawCircle(c.copy(alpha = 0.25f), 9.dp.toPx(), Offset(x(mark), y(values[mark]))); drawCircle(c, 4.5.dp.toPx(), Offset(x(mark), y(values[mark]))) }
            }
        }
        AxisLabels(startLabel, endLabel, color?.copy(alpha = 0.8f) ?: MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Immutable
data class BarSegment(val key: Long?, val amount: Long, val color: Color)

@Immutable
data class BarColumn(val label: String, val segments: List<BarSegment>, val spoken: String) { val total: Long get() = segments.sumOf { it.amount } }

/** The future as a line inside a band that opens up: how low and how high it may go. */
@Composable
fun BandChart(middle: ImmutableList<Long>, low: ImmutableList<Long>, high: ImmutableList<Long>, startLabel: String, endLabel: String, spoken: String, modifier: Modifier = Modifier, height: Dp = 170.dp, picked: Int = -1, onPick: (Int) -> Unit = {}) {
    if (middle.size < 2) return
    val shown = reveal(middle)
    val accent = MaterialTheme.colorScheme.primary
    val colors = moneyColors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val top = maxOf(high.max(), 0L)
    val bottom = minOf(low.min(), 0L).let { if (low.min() > top / 2) low.min() - (top - low.min()) / 4 - 1 else it }
    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(height).semantics { contentDescription = spoken }.pointerInput(middle, rtl) {
                detectTapGestures { at -> onPick((((if (rtl) size.width - at.x else at.x) / size.width * (middle.size - 1)) + 0.5f).toInt().coerceIn(0, middle.lastIndex)) }
            },
        ) {
            val span = (top - bottom).coerceAtLeast(1)
            val pad = 8.dp.toPx()
            fun x(i: Int) = (size.width * i / (middle.size - 1)).let { if (rtl) size.width - it else it }
            fun y(v: Long) = size.height - pad - (size.height - 2 * pad) * ratio(v - bottom, span)
            fun line(l: List<Long>) = Path().apply { l.forEachIndexed { i, v -> if (i == 0) moveTo(x(0), y(v)) else lineTo(x(i), y(v)) } }
            drawLine((if (bottom < 0) colors.expense else colors.track).copy(alpha = 0.6f), Offset(0f, y(maxOf(0L, bottom))), Offset(size.width, y(maxOf(0L, bottom))), 1.dp.toPx())
            val band = line(high).apply { for (i in low.indices.reversed()) lineTo(x(i), y(low[i])); close() }
            val w = size.width * shown.value
            clipRect(left = if (rtl) size.width - w else 0f, right = if (rtl) size.width else w) {
                drawPath(band, accent.copy(alpha = 0.16f))
                for (l in listOf(low, high)) drawPath(line(l), accent.copy(alpha = 0.55f), style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
                drawPath(line(middle), accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            if (picked in middle.indices) {
                drawLine(accent.copy(alpha = 0.4f), Offset(x(picked), y(high[picked])), Offset(x(picked), y(low[picked])), 1.5.dp.toPx())
                drawCircle(accent, 5.dp.toPx(), Offset(x(picked), y(middle[picked])))
            }
        }
        AxisLabels(startLabel, endLabel)
    }
}

/** One thing at two times: a strong bar for now and a pale one for before. */
@Composable
fun CompareBar(label: String, now: String, before: String, a: Long, b: Long, max: Long, color: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(modifier.fillMaxWidth().let { if (onClick != null) it.clip(MaterialTheme.shapes.small).clickable(onClick = onClick) else it }.heightIn(min = 48.dp).padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        for ((value, text, tone) in listOf(Triple(a, now, color), Triple(b, before, color.copy(alpha = 0.38f)))) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The same room for every bar, whatever stands behind it. Otherwise equal amounts would look different.
            Canvas(Modifier.weight(0.64f).height(10.dp).padding(vertical = 1.dp)) {
                val w = maxOf(size.width * ratio(value, max), if (value > 0) 3.dp.toPx() else 0f)
                if (w > 0) drawRoundRect(tone, Offset(if (rtl) size.width - w else 0f, 0f), Size(w, size.height), CornerRadius(size.height / 2))
            }
            Text(text, Modifier.weight(0.36f), textAlign = androidx.compose.ui.text.style.TextAlign.End, style = if (tone == color) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

/** Stacked columns; tapping a segment reports its column and key. */
@Composable
fun StackedBars(columns: ImmutableList<BarColumn>, modifier: Modifier = Modifier, height: Dp = 170.dp, onTap: (Int, Long?) -> Unit = { _, _ -> }) {
    val shown = reveal(columns)
    val max = columns.maxOfOrNull { it.total } ?: 0L
    val track = moneyColors.track
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        columns.forEachIndexed { index, c ->
            Column(Modifier.weight(1f).semantics { contentDescription = c.spoken }, horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(
                    Modifier.fillMaxWidth().height(height).pointerInput(columns) {
                        detectTapGestures { at ->
                            var top = size.height - size.height * ratio(c.total, max)
                            if (at.y < top) { onTap(index, null); return@detectTapGestures }
                            for (s in c.segments.asReversed()) {
                                top += size.height * ratio(s.amount, max)
                                if (at.y <= top) { onTap(index, s.key); return@detectTapGestures }
                            }
                        }
                    },
                ) {
                    val w = minOf(size.width, 34.dp.toPx())
                    val left = (size.width - w) / 2
                    drawRoundRect(track.copy(alpha = 0.5f), Offset(left, size.height - 3.dp.toPx()), Size(w, 3.dp.toPx()), CornerRadius(2.dp.toPx()))
                    var bottom = size.height
                    val full = size.height * ratio(c.total, max) * shown.value
                    val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(left, size.height - full, left + w, size.height), CornerRadius(7.dp.toPx()))) }
                    drawContext.canvas.save()
                    drawContext.canvas.clipPath(clip)
                    c.segments.forEach { s ->
                        val h = size.height * ratio(s.amount, max) * shown.value
                        drawRect(s.color, Offset(left, bottom - h), Size(w, h))
                        bottom -= h
                    }
                    drawContext.canvas.restore()
                }
                Text(c.label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Clip)
            }
        }
    }
}

@Immutable
data class RingSlice(val key: Long?, val label: String, val amount: Long, val color: Color)

/** What a tap on a ring means when slices are looked at before they are opened. */
object RingPick {
    /** Which slice lies at [dx], [dy] from the middle of a ring that is [size] wide. Null in the hole and beside the ring. */
    fun at(dx: Float, dy: Float, size: Float, amounts: List<Long>): Int? {
        val total = amounts.sum().takeIf { it > 0 } ?: return null
        if (hypot(dx, dy) < size * 0.28f || hypot(dx, dy) > size * 0.54f) return null
        var angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() + 90f
        if (angle < 0) angle += 360f
        for ((i, a) in amounts.withIndex()) { val sweep = 360f * ratio(a, total); if (angle <= sweep) return i; angle -= sweep }
        return null
    }

    /** The first tap picks a slice, the second one on the same slice opens it, another slice takes its place, and beside the ring nothing stays picked. */
    fun tap(picked: Int?, at: Int?): Pair<Int?, Boolean> = if (at == null) null to false else at to (at == picked)
}

/** Ring with tappable slices and free space in the middle. [picked] stands out and the others step back. */
@Composable
fun RingChart(slices: ImmutableList<RingSlice>, modifier: Modifier = Modifier, size: Dp = 190.dp, onTap: (RingSlice) -> Unit = {}, picked: Int? = null, onBeside: () -> Unit = {}, center: @Composable () -> Unit) {
    val shown = reveal(slices)
    val total = slices.sumOf { it.amount }
    val track = moneyColors.track
    val f = fmt
    val spoken = slices.joinToString { "${it.label} ${f.percent(app.mizan.core.math.MoneyMath.ratioBps(it.amount, total) ?: 0)}" }
    // The gesture lives as long as the slices do, so it has to see the newest answer.
    val tapped = androidx.compose.runtime.rememberUpdatedState(onTap); val beside = androidx.compose.runtime.rememberUpdatedState(onBeside)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.size(size).semantics { contentDescription = spoken }.pointerInput(slices) {
                detectTapGestures { at ->
                    val dx = at.x - this.size.width / 2f
                    val dy = at.y - this.size.height / 2f
                    RingPick.at(dx, dy, this.size.width.toFloat(), slices.map { it.amount }).let { if (it == null) beside.value() else tapped.value(slices[it]) }
                }
            },
        ) {
            val stroke = 24.dp.toPx()
            val inset = stroke / 2
            val area = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), area, style = Stroke(stroke))
            var start = -90f
            slices.forEachIndexed { i, s ->
                val sweep = 360f * ratio(s.amount, total) * shown.value
                val gap = if (slices.size > 1 && sweep > 4f) 1.6f else 0f
                val own = if (i == picked) stroke else if (picked != null) stroke * 0.72f else stroke
                if (sweep > 0) drawArc(if (picked == null || i == picked) s.color else s.color.copy(alpha = 0.32f), start + gap / 2, sweep - gap, false, Offset(inset, inset), area, style = Stroke(own))
                start += sweep
            }
        }
        Column(Modifier.widthIn(max = size - 64.dp), horizontalAlignment = Alignment.CenterHorizontally) { center() }
    }
}

/** Half-circle gauge for the savings rate and the runway. */
@Composable
fun Gauge(fraction: Float, color: Color, spoken: String, modifier: Modifier = Modifier, center: @Composable () -> Unit) {
    val shown = reveal(fraction)
    val track = moneyColors.track
    Box(modifier.aspectRatio(1.7f), contentAlignment = Alignment.BottomCenter) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.7f).semantics { contentDescription = spoken }) {
            val stroke = 14.dp.toPx()
            val d = minOf(size.width - stroke, (size.height - stroke) * 2)
            val at = Offset((size.width - d) / 2, stroke / 2)
            drawArc(track, 180f, 180f, false, at, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
            val sweep = 180f * fraction.coerceIn(0f, 1f) * shown.value
            if (sweep > 0.5f) drawArc(color, 180f, sweep, false, at, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(Modifier.padding(bottom = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) { center() }
    }
}

/** Middles for a column of labels: as close to [wanted] as possible, at least [pitch] apart, and inside [height]. */
internal fun spreadLabels(wanted: List<Float>, pitch: Float, height: Float): List<Float> {
    if (wanted.isEmpty()) return wanted
    val step = minOf(pitch, height / wanted.size)
    val out = wanted.toMutableList()
    for (i in out.indices) out[i] = maxOf(out[i], if (i == 0) step / 2 else out[i - 1] + step)
    for (i in out.indices.reversed()) out[i] = minOf(out[i], if (i == out.lastIndex) height - step / 2 else out[i + 1] - step)
    return out
}

/** Income on the start side, destinations on the end side; ribbon widths are proportional. */
@Composable
fun SankeyChart(data: Sankey, modifier: Modifier = Modifier, height: Dp = 300.dp, onTap: (app.mizan.core.domain.Flow) -> Unit = {}) {
    if (data.total <= 0) return
    val shown = reveal(data)
    val f = fmt
    val measurer = rememberTextMeasurer()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val label = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface)
    val small = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val hub = MaterialTheme.colorScheme.onSurfaceVariant
    val green = moneyColors.income; val savings = moneyColors.savings; val left = moneyColors.left
    val sources = data.sources.map { Triple(f.t(it.from), it.amount, green) }
    val targets = data.targets.mapIndexed { i, t -> Triple(f.t(t.to), t.amount, when (t.to) { app.mizan.core.domain.Analytics.SAVED -> savings; app.mizan.core.domain.Analytics.LEFT -> left; else -> chartColor(t.color, i) }) }
    val spoken = targets.joinToString { "${it.first} ${f.money(it.second)}" }
    Canvas(
        modifier.fillMaxWidth().height(height).semantics { contentDescription = spoken }.pointerInput(data) {
            detectTapGestures { at ->
                val gap = 8.dp.toPx()
                val room = size.height - gap * (data.targets.size - 1)
                var y = 0f
                val middles = data.targets.map { t -> val h = room * ratio(t.amount, data.total); (y + h / 2).also { y += h + gap } }
                // The labels are what one aims at, so they decide, and small flows are as easy to hit as large ones.
                val rows = spreadLabels(middles, 17.sp.toPx(), size.height.toFloat())
                var top = 0f
                val inBar = data.targets.indexOfFirst { t -> val h = room * ratio(t.amount, data.total); (at.y >= top && at.y <= top + h && h > 48.dp.toPx()).also { top += h + gap } }
                val hit = if (inBar >= 0) inBar else rows.indices.minByOrNull { kotlin.math.abs(rows[it] - at.y) } ?: return@detectTapGestures
                onTap(data.targets[hit])
            }
        },
    ) {
        val node = 9.dp.toPx()
        val gap = 8.dp.toPx()
        val textWidth = size.width * 0.27f
        fun mx(x: Float) = if (rtl) size.width - x else x
        fun box(x: Float, y: Float, h: Float, c: Color) = drawRoundRect(c, Offset(if (rtl) size.width - x - node else x, y), Size(node, maxOf(h, 2f)), CornerRadius(3.dp.toPx()))
        fun text(name: String, amount: Long, x: Float, middle: Float, h: Float, alignEnd: Boolean) {
            val box = Constraints(maxWidth = textWidth.toInt())
            val a = measurer.measure(name, label, TextOverflow.Ellipsis, maxLines = 1, constraints = box)
            val b = measurer.measure(f.compact(amount), small, TextOverflow.Ellipsis, maxLines = 1, constraints = box)
            val both = h >= (a.size.height + b.size.height) * 0.8f
            val total = a.size.height + if (both) b.size.height else 0
            val top = (middle - total / 2f).coerceIn(0f, size.height - total)
            fun left(w: Int) = if (alignEnd != rtl) mx(x) - w else mx(x)
            drawText(a, topLeft = Offset(left(a.size.width), top))
            if (both) drawText(b, topLeft = Offset(left(b.size.width), top + a.size.height))
        }
        val hubX = size.width * 0.46f
        val rightX = size.width - textWidth - node - 6.dp.toPx()
        val leftX = textWidth + 6.dp.toPx()
        val hubHeight = size.height - gap * (targets.size - 1).coerceAtLeast(0)
        val hubTop = (size.height - hubHeight) / 2

        fun ribbon(x1: Float, y1: Float, x2: Float, y2: Float, h: Float, c: Color) {
            val m = (x1 + x2) / 2
            val p = Path().apply {
                moveTo(mx(x1), y1)
                cubicTo(mx(m), y1, mx(m), y2, mx(x2), y2)
                lineTo(mx(x2), y2 + h)
                cubicTo(mx(m), y2 + h, mx(m), y1 + h, mx(x1), y1 + h)
                close()
            }
            drawPath(p, c.copy(alpha = 0.30f * shown.value))
        }

        val sourceRoom = size.height - gap * (sources.size - 1).coerceAtLeast(0)
        val unit = minOf(sourceRoom, hubHeight)
        var y = (size.height - unit - gap * (sources.size - 1).coerceAtLeast(0)) / 2
        var hy = hubTop
        val pitch = 17.sp.toPx()
        fun middles(from: Float, amounts: List<Long>): List<Float> {
            var at = from
            return spreadLabels(amounts.map { a -> val h = unit * ratio(a, data.total); (at + h / 2).also { at += h + gap } }, pitch, size.height)
        }
        val sourceLabels = middles(y, sources.map { it.second })
        sources.forEachIndexed { i, (name, amount, c) ->
            val h = unit * ratio(amount, data.total)
            ribbon(leftX + node, y, hubX, hy, h, c)
            box(leftX, y, h, c)
            text(name, amount, leftX - 6.dp.toPx(), sourceLabels[i], h, alignEnd = true)
            y += h + gap
            hy += h
        }
        box(hubX, hubTop, hubHeight, hub)
        y = 0f
        hy = hubTop
        var from = 0f
        val targetLabels = spreadLabels(targets.map { x -> val h = hubHeight * ratio(x.second, data.total); (from + h / 2).also { from += h + gap } }, pitch, size.height)
        targets.forEachIndexed { i, (name, amount, c) ->
            val h = hubHeight * ratio(amount, data.total)
            ribbon(hubX + node, hy, rightX, y, h, c)
            box(rightX, y, h, c)
            text(name, amount, rightX + node + 6.dp.toPx(), targetLabels[i], h, alignEnd = false)
            y += h + gap
            hy += h
        }
    }
}

/** Month grid shaded by spending. Also used as the calendar, with income and upcoming bills. */
@Composable
fun MonthGrid(
    month: Period, first: Weekday, today: CalendarDate, spend: Map<CalendarDate, Long>, modifier: Modifier = Modifier,
    income: Map<CalendarDate, Long> = emptyMap(), upcoming: Map<CalendarDate, Long> = emptyMap(), selected: CalendarDate? = null, detailed: Boolean = false, onDay: (CalendarDate) -> Unit,
) {
    val f = fmt
    val colors = moneyColors
    val max = spend.values.maxOrNull() ?: 0L
    val start = TimeRanges.weekOf(month.start, first).start
    val weeks = (start.daysUntil(month.end) + 7) / 7
    val scheme = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            repeat(7) { i -> Text(f.weekdayShort(start.plusDays(i).weekday), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1) }
        }
        repeat(weeks) { w ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(7) { i ->
                    val d = start.plusDays(w * 7 + i)
                    if (d !in month) { Spacer(Modifier.weight(1f)); return@repeat }
                    val out = spend[d] ?: 0L
                    val level = StatsMath.heatLevel(out, max)
                    val into = income[d] ?: 0L
                    val bill = upcoming[d] ?: 0L
                    val spoken = buildString {
                        append(f.dayHeading(d, today))
                        append(", ").append(if (out == 0L) f.t("No spending") else f.t("Spent %1", f.money(out)))
                        if (into > 0) append(", ").append(f.t("Received %1", f.money(into)))
                        if (bill != 0L) append(", ").append(f.t("Due %1", f.money(bill)))
                    }
                    Column(
                        Modifier.weight(1f).heightIn(min = if (detailed) 64.dp else 48.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (level == 0) scheme.surfaceContainer else colors.expense.copy(alpha = 0.10f + 0.13f * level))
                            .let { if (d == selected) it.border(2.dp, scheme.primary, RoundedCornerShape(10.dp)) else if (d == today) it.border(1.dp, scheme.outline, RoundedCornerShape(10.dp)) else it }
                            .clickable { onDay(d) }.semantics(mergeDescendants = true) { contentDescription = spoken }.padding(vertical = 5.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
                    ) {
                        Text(f.digits("${d.day}"), style = MaterialTheme.typography.labelMedium, color = scheme.onSurface)
                        if (detailed) {
                            if (into > 0) DayFigure("+" + f.compact(into), colors.income)
                            if (out > 0) DayFigure("−" + f.compact(out), colors.expense)
                            if (bill != 0L) DayFigure("◷ " + f.compact(kotlin.math.abs(bill)), colors.warning)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayFigure(text: String, color: Color) = Text(text, style = MaterialTheme.typography.labelSmall.merge(TextStyle(letterSpacing = MaterialTheme.typography.bodySmall.letterSpacing)), color = color, maxLines = 1, overflow = TextOverflow.Clip)

/** Ranked horizontal bars. */
@Composable
fun RankedBar(label: String, value: String, detail: String?, amount: Long, max: Long, color: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val track = moneyColors.track
    Column(modifier.fillMaxWidth().let { if (onClick != null) it.clip(MaterialTheme.shapes.small).clickable(onClick = onClick) else it }.heightIn(min = 48.dp).padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
        Canvas(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(8.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            val w = size.width * ratio(amount, max)
            if (w > 0) drawRoundRect(color, Offset(if (rtl) size.width - w else 0f, 0f), Size(w, size.height), r)
        }
        if (detail != null) Hint(detail)
    }
}

@Immutable
data class FlowColumn(val label: String, val income: Long, val spend: Long, val planned: Boolean, val spoken: String)

/** Money in beside money out, month by month. What lies ahead is paler. */
@Composable
fun FlowChart(columns: ImmutableList<FlowColumn>, modifier: Modifier = Modifier, height: Dp = 150.dp, onTap: (Int) -> Unit = {}) {
    val shown = reveal(columns)
    val colors = moneyColors
    val max = columns.maxOfOrNull { maxOf(it.income, it.spend) }?.coerceAtLeast(1) ?: return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            columns.forEachIndexed { i, c ->
                Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = c.spoken) { onTap(i) }.semantics(mergeDescendants = true) { contentDescription = c.spoken }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.fillMaxWidth().height(height)) {
                        val w = minOf(size.width / 2 - 1.dp.toPx(), 15.dp.toPx())
                        val alpha = if (c.planned) 0.4f else 1f
                        fun bar(v: Long, color: Color, left: Boolean) {
                            val h = maxOf(3.dp.toPx(), size.height * ratio(v, max) * shown.value)
                            drawRoundRect(color.copy(alpha = alpha), Offset(if (left != rtl) size.width / 2 - w - 1.dp.toPx() else size.width / 2 + 1.dp.toPx(), size.height - h), Size(w, h), CornerRadius(4.dp.toPx()))
                        }
                        bar(c.income, colors.income, true)
                        bar(c.spend, colors.expense, false)
                    }
                    Text(c.label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Clip)
                }
            }
        }
    }
}

/** How a whole divides, as one bar. */
@Composable
fun ShareBar(parts: ImmutableList<Pair<Color, Long>>, modifier: Modifier = Modifier, height: Dp = 12.dp) {
    val whole = parts.sumOf { it.second }
    if (whole <= 0) return
    Row(modifier.fillMaxWidth().height(height).clip(androidx.compose.foundation.shape.CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        parts.filter { it.second > 0 }.forEach { (color, v) -> Box(Modifier.weight(ratio(v, whole).coerceAtLeast(0.01f)).fillMaxSize().background(color)) }
    }
}

/** Several things beside each other for every month, each in its own color. */
@Composable
fun GroupedBars(columns: ImmutableList<BarColumn>, modifier: Modifier = Modifier, height: Dp = 150.dp, onTap: (Int) -> Unit = {}) {
    val shown = reveal(columns)
    val max = columns.maxOfOrNull { c -> c.segments.maxOfOrNull { MoneyMath.abs(it.amount) } ?: 0L } ?: 0L
    val track = moneyColors.track
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        columns.forEachIndexed { index, c ->
            Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable { onTap(index) }.semantics { contentDescription = c.spoken }, horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.fillMaxWidth().height(height)) {
                    val n = c.segments.size
                    val gap = 2.dp.toPx()
                    val w = minOf((size.width - gap * (n - 1)) / n, 22.dp.toPx())
                    val left = (size.width - (w * n + gap * (n - 1))) / 2
                    c.segments.forEachIndexed { i, s ->
                        val x = left + i * (w + gap)
                        drawRoundRect(track.copy(alpha = 0.5f), Offset(x, size.height - 3.dp.toPx()), Size(w, 3.dp.toPx()), CornerRadius(2.dp.toPx()))
                        val h = size.height * ratio(MoneyMath.abs(s.amount), max) * shown.value
                        // What was taken out instead of put in is there, but pale.
                        drawRoundRect(if (s.amount < 0) s.color.copy(alpha = 0.35f) else s.color, Offset(x, size.height - h), Size(w, h), CornerRadius(minOf(5.dp.toPx(), w / 2)))
                    }
                }
                Text(c.label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Clip)
            }
        }
    }
}
