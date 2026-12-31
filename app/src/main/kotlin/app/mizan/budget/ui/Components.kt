package app.mizan.budget.ui

import app.mizan.budget.ui.screens.placeHint
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mizan.core.domain.KnowledgeBase
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Currency
import app.mizan.core.parsing.AmountParser
import app.mizan.core.parsing.Calculator
import kotlinx.coroutines.launch

val ScreenPadding: Dp = 16.dp

@Composable
fun SectionCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color = MaterialTheme.colorScheme.surfaceContainerLow, content: @Composable ColumnScope.() -> Unit) {
    val padding = LocalDensityMode.current.cardPadding
    val s = LocalStyle.current
    val tint = s.tint?.takeIf { color == MaterialTheme.colorScheme.surfaceContainerLow }
    val inner: @Composable () -> Unit = { Column(Modifier.fillMaxWidth().let { if (tint != null) it.background(tint) else it }.padding(padding), content = content) }
    if (onClick == null) Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = color, border = s.border, shadowElevation = s.elevation, content = inner)
    else Surface(onClick, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = color, border = s.border, shadowElevation = s.elevation, content = inner)
}

/** On Home the titles step back behind the figures. */
val LocalQuietTitles = androidx.compose.runtime.staticCompositionLocalOf { false }

/** [delta] is the change of the figure the card is about, against the period before. */
@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier, action: String? = null, delta: Long? = null, goodWhenUp: Boolean = false, leads: Boolean = true, opens: Boolean = false, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val quiet = LocalQuietTitles.current
        Text(text, Modifier.weight(1f).semantics { heading() }, style = if (quiet) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, color = if (quiet) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
        DeltaChip(delta, goodWhenUp)
        // The whole card opens a page, and this is how one can tell.
        if (opens) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        // The button keeps its full touch height but takes no more room than the title, so all cards start at the same line.
        if (action != null) LinkButton(onAction, Modifier.padding(start = 12.dp), cut = 12.dp) {
            Text(action)
            // The arrow has empty room around it, which would keep it away from the edge.
            if (quiet && leads) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.offset(x = 5.dp).size(18.dp))
        }
    }
}

/**
 * A text to tap, whose letters stand exactly where other text would: at the edge of the card and not a few steps inside. The area that
 * takes the tap and shows it is larger than what the page counts, on all sides. Several in a row need a gap of their own.
 */
@Composable
fun LinkButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, cut: Dp = 6.dp, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    TextButton(
        onClick,
        modifier.layout { m, c ->
            val side = 12.dp.roundToPx(); val rim = cut.roundToPx()
            val p = m.measure(c.copy(minWidth = if (c.minWidth > 0) c.minWidth + 2 * side else 1, maxWidth = if (c.hasBoundedWidth) c.maxWidth + 2 * side else c.maxWidth, minHeight = if (c.minHeight > 0) c.minHeight + 2 * rim else 0))
            layout(maxOf(p.width - 2 * side, 0), maxOf(p.height - 2 * rim, 0)) { p.place(-side, -rim) }
        },
        enabled, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), content = content,
    )

/** Lets a row that scrolls sideways run to the edges of the screen, although the page around it has a margin. */
fun Modifier.toScreenEdges(): Modifier = layout { m, c ->
    val side = ScreenPadding.roundToPx()
    val p = m.measure(c.copy(minWidth = c.minWidth + 2 * side, maxWidth = c.maxWidth + 2 * side))
    layout(p.width - 2 * side, p.height) { p.place(-side, 0) }
}

/** Separates rows inside one card, instead of a box around each. */
@Composable
fun Hairline(modifier: Modifier = Modifier) = androidx.compose.material3.HorizontalDivider(modifier, 1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

/** True when the phone shows text so large that two things no longer fit next to each other. */
val largeText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.3f

/** Short labels in narrow columns stop growing at [cap], because a word broken in two is harder to read than a smaller one. */
@Composable
fun TextStyle.upTo(cap: Float): TextStyle { val scale = LocalDensity.current.fontScale; return if (scale <= cap) this else copy(fontSize = fontSize * (cap / scale), lineHeight = lineHeight * (cap / scale)) }

/** An amount that shrinks before it would be cut off. For cards, not for long lists. */
@Composable
fun FitMoney(minor: Long, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.titleSmall, color: Color = MaterialTheme.colorScheme.onSurface) =
    BasicText(fmt.styledMoney(minor, fmt.baseCurrency), modifier, style = style.copy(color = color), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp))

/** The outline of a page while its figures are being read, so that nothing jumps when they arrive. */
@Composable
fun PageOutline() {
    var shown by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(160); shown = true }
    if (!shown) return
    val tone = MaterialTheme.colorScheme.surfaceContainerHigh
    // Breathes slowly on the draw layer only, so it costs no layout while the database opens.
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "outline").animateFloat(0.55f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "pulse")
    Column(Modifier.fillMaxSize().padding(horizontal = ScreenPadding).padding(top = 112.dp).semantics { contentDescription = "…" }.graphicsLayer { alpha = pulse }, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        // The same shapes as Home: the figure, the buttons, the month, a row of accounts, a list.
        listOf(150, 76, 132, 72, 240).forEach { h -> Box(Modifier.fillMaxWidth().height(h.dp).clip(MaterialTheme.shapes.large).background(tone)) }
    }
}

/** Names a group of cards. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** An icon on a soft square of its own color. */
@Composable
fun IconTile(icon: ImageVector, color: Long, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val tint = if (color == 0L) MaterialTheme.colorScheme.primary else Color(color).let { c -> if (moneyColors.dark) androidx.compose.ui.graphics.lerp(c, Color.White, 0.45f) else c }
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(size * 0.54f), tint = tint) }
}

/** The one card of a page that carries its most important figure. Bars and text inside take their colors from it. */
@Composable
fun HeroCard(modifier: Modifier = Modifier, alarm: Boolean = false, tint: Color? = null, own: app.mizan.core.theme.ItemStyle? = null, content: @Composable ColumnScope.() -> Unit) {
    if (tint != null && !alarm) return ColorCard(tint, modifier.fillMaxWidth(), own = own, content = content)
    val st = LocalStyle.current
    val paint = if (alarm) st.alarm else st.hero
    Painted(paint) {
        Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(paint.brush).let { m -> st.border?.let { m.border(it, MaterialTheme.shapes.large) } ?: m }.padding(LocalDensityMode.current.cardPadding + 2.dp), content = content)
    }
}

/** Text, bars and amounts inside take colours that can be read on [paint]. */
@Composable
fun Painted(paint: Paint, content: @Composable () -> Unit) {
    val light = paint.ink.luminance() > 0.5f
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides paint.ink,
        LocalMoneyColors provides moneyColors.copy(
            income = paint.ink, warning = if (light) Color(0xFFFFD58A) else Color(0xFF5A3300), expense = if (light) Color(0xFFFFC9BF) else Color(0xFF7A1407), over = if (light) Color(0xFFFFC9BF) else Color(0xFF7A1407), track = paint.ink.copy(alpha = 0.24f), marker = paint.ink,
        ),
        content = content,
    )
}

/** The main button. A theme may paint it with a gradient. */
@Composable
fun Button(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, shape: androidx.compose.ui.graphics.Shape = androidx.compose.material3.ButtonDefaults.shape, colors: androidx.compose.material3.ButtonColors? = null,
    contentPadding: PaddingValues = androidx.compose.material3.ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit,
) {
    val t = LocalStyle.current
    val paint = t.action?.takeIf { colors == null && enabled }
    // Not ready yet is a shade of the theme and not a grey plate.
    val off = Color(app.mizan.core.theme.Argb.mix(t.tokens.card, t.tokens.primary, 0.16)); val offInk = MaterialTheme.colorScheme.onSurfaceVariant
    val own = colors ?: if (paint != null) androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = paint.ink)
    else androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(t.tokens.button), contentColor = Color(t.tokens.onButton), disabledContainerColor = off, disabledContentColor = offInk)
    androidx.compose.material3.Button(onClick, if (paint != null) modifier.background(paint.brush, shape) else modifier, enabled, shape, own, contentPadding = contentPadding, content = content)
}

/** Second-rank text on a [HeroCard]. */
@Composable
fun HeroText(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium) = Text(text, modifier, style = style, color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.86f))

@Composable
fun HeroButton(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ink = androidx.compose.material3.LocalContentColor.current
    Button(onClick, modifier.heightIn(min = 44.dp), colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = ink.copy(alpha = 0.16f), contentColor = ink), contentPadding = PaddingValues(horizontal = 14.dp)) {
        Icon(icon, null, Modifier.padding(end = 8.dp).size(18.dp)); Text(label, maxLines = 1)
    }
}

/** Two or three views of one page. */
@Composable
fun <T> Segments(options: List<T>, selected: T, label: @Composable (T) -> String, tag: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val st = LocalStyle.current
    // On a black page the track is black too, with a hairline around it.
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (st.tokens.amoled) st.background else MaterialTheme.colorScheme.surfaceContainerHigh).hairline(MaterialTheme.shapes.medium).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier.weight(1f).clip(MaterialTheme.shapes.small).let { if (on) it.background(st.chosen).border(st.chosenEdge, MaterialTheme.shapes.small) else it }
                    .selectable(on, role = Role.Tab) { onSelect(o) }.testTag(tag(o)).heightIn(min = 48.dp).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label(o), style = MaterialTheme.typography.labelLarge.upTo(if (options.size > 3) 1.1f else 1.35f), color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Shrinks instead of clipping when the number or the system font size gets large. */
@Composable
fun BigMoney(minor: Long, modifier: Modifier = Modifier, currency: String = fmt.baseCurrency, style: TextStyle = MaterialTheme.typography.displayMedium, color: Color = MaterialTheme.colorScheme.onSurface) {
    val f = fmt
    val spoken = if (f.hidden) f.t("Hidden") else f.money(minor, currency)
    if (!LocalStyle.current.look.rolling || Motion.reduced) return BasicText(
        f.styledMoney(minor, currency), modifier.clearAndSetSemantics { contentDescription = spoken }, style = style.copy(color = color), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = style.fontSize, stepSize = 1.sp),
    )
    AnimatedContent(
        targetState = minor, modifier = modifier.clearAndSetSemantics { contentDescription = spoken }, label = "money",
        transitionSpec = {
            val up = targetState > initialState
            (slideInVertically(Motion.settle()) { if (up) it / 3 else -it / 3 } + fadeIn(Motion.settle())) togetherWith
                (slideOutVertically(Motion.settle()) { if (up) -it / 3 else it / 3 } + fadeOut(Motion.settle())) using SizeTransform(clip = false)
        },
    ) { value ->
        BasicText(
            f.styledMoney(value, currency), style = style.copy(color = color), maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = style.fontSize, stepSize = 1.sp),
        )
    }
}

@Composable
fun MoneyText(minor: Long, modifier: Modifier = Modifier, currency: String = fmt.baseCurrency, signed: Boolean = false, style: TextStyle = MaterialTheme.typography.titleMedium, color: Color = Color.Unspecified) {
    Text(fmt.styledMoney(minor, currency, signed), modifier, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** "+12%" versus the previous period. Rising spending is bad, rising income is good. */
@Composable
fun DeltaChip(bps: Long?, goodWhenUp: Boolean, modifier: Modifier = Modifier) {
    if (bps == null) return
    val colors = moneyColors
    val color = when { bps == 0L -> MaterialTheme.colorScheme.onSurfaceVariant; (bps > 0) == goodWhenUp -> colors.income; else -> colors.expense }
    Text(
        fmt.percent(bps, signed = true), modifier.clip(CircleShape).background(color.copy(alpha = 0.13f)).padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1,
    )
}

/** White letters stay readable on it: a colour that is too light for them is darkened until they do. */
internal fun inkSafe(c: Color): Color { var x = c; while (x.luminance() > 0.16f) x = androidx.compose.ui.graphics.lerp(x, Color.Black, 0.06f); return x }

/** A colour that belongs to one thing, with a second one and a finish if somebody chose them. */
@Composable
fun itemPaint(color: Color, own: app.mizan.core.theme.ItemStyle? = null): Paint {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(color, own, rtl) {
        val first = color.toArgb()
        val two = own?.second?.takeIf { it != 0 }
        val g = if (two != null) app.mizan.core.theme.Gradient(listOf(first, two), own.angle) else app.mizan.core.theme.Gradient(inkSafe(color).toArgb().let { listOf(it, app.mizan.core.theme.Argb.mix(it, app.mizan.core.theme.Argb.BLACK, 0.30)) })
        val metal = if (own?.finish == app.mizan.core.theme.Finish.METAL) g.colors.let { l -> app.mizan.core.theme.Gradient(listOf(l[0], app.mizan.core.theme.Argb.mix(l[0], app.mizan.core.theme.Argb.WHITE, 0.22), l[1]), 160, stops = listOf(0, 38, 100)) } else g
        val ink = app.mizan.core.theme.Contrast.ink(metal.colors)
        val shown = metal.copy(colors = app.mizan.core.theme.Contrast.under(ink, metal.colors))
        Paint(shown.brush(rtl), Color(ink), shown.colors.map { Color(it) })
    }
}

/** Fine lines across a card, drawn once with it. */
private fun Modifier.woven(ink: Color): Modifier = drawWithContent {
    val step = 7.dp.toPx(); var x = -size.height
    while (x < size.width) { drawLine(ink.copy(alpha = 0.07f), Offset(x, size.height), Offset(x + size.height, 0f), 1.dp.toPx()); x += step }
    drawContent()
}

/** A card in a colour of its own, such as that of an account. Everything on it can be read. */
@Composable
fun ColorCard(color: Color, modifier: Modifier = Modifier, padding: Dp = LocalDensityMode.current.cardPadding + 2.dp, onClick: (() -> Unit)? = null, own: app.mizan.core.theme.ItemStyle? = null, shape: androidx.compose.ui.graphics.Shape = MaterialTheme.shapes.large, content: @Composable ColumnScope.() -> Unit) {
    val paint = itemPaint(color, own)
    Painted(paint) {
        Column(modifier.clip(shape).background(paint.brush).let { if (own?.finish == app.mizan.core.theme.Finish.TEXTURE) it.woven(paint.ink) else it }.let { if (onClick != null) it.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick) else it }.padding(padding), content = content)
    }
}

/** The first letter of a shop in a colour that always belongs to that shop. Nothing is loaded from the internet for it. */
@Composable
fun Monogram(name: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val clean = app.mizan.core.parsing.Search.fold(name.trim())
    val c = ChartPalette[(clean.hashCode() and Int.MAX_VALUE) % ChartPalette.size].let { if (moneyColors.dark) androidx.compose.ui.graphics.lerp(it, Color.White, 0.4f) else it }
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(c.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) { Text(name.trim().take(1).uppercase(), Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleMedium.upTo(1f), color = inkOf(c)) }
}

/** The colour itself when it can be read on a card, or a stronger one. */
@Composable
private fun inkOf(c: Color): Color = if (moneyColors.dark) c else androidx.compose.ui.graphics.lerp(c, Color.Black, 0.35f)

@Composable
fun CategoryDot(icon: String?, color: Int, modifier: Modifier = Modifier, size: Dp = 40.dp, id: Long? = null) {
    val own = itemStyle(app.mizan.budget.data.Styled.CATEGORY, id)
    if (own != null && own.second != 0 && color != 0) {
        val paint = itemPaint(Color(color), own)
        return Box(modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(paint.brush), contentAlignment = Alignment.Center) { Icon(CategoryIcons.of(icon), null, Modifier.size(size * 0.52f), tint = paint.ink) }
    }
    val tint = if (color == 0) MaterialTheme.colorScheme.onSurfaceVariant else Color(color).let { c -> if (moneyColors.dark) androidx.compose.ui.graphics.lerp(c, Color.White, 0.4f) else c }
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
        Icon(CategoryIcons.of(icon), null, Modifier.size(size * 0.52f), tint = tint)
    }
}

/** Thick bar with a tick where an even pace would be today. */
@Composable
fun BudgetBar(usedBps: Long, paceBps: Long?, level: BudgetLevel, modifier: Modifier = Modifier, height: Dp = 14.dp, own: Paint? = null) {
    val colors = moneyColors
    val fill = when (level) { BudgetLevel.OK -> colors.income; BudgetLevel.WARNING -> colors.warning; BudgetLevel.OVER -> colors.over }
    // A gradient only while all is well: a warning has to be seen at once.
    val flow = own?.brush?.takeIf { level == BudgetLevel.OK } ?: LocalStyle.current.progress.takeIf { level == BudgetLevel.OK && androidx.compose.material3.LocalContentColor.current == MaterialTheme.colorScheme.onSurface }
    val progress by animateFloatAsState((usedBps.coerceIn(0, 10_000) / 10_000f), Motion.settle(), label = "budget")
    val marker = colors.marker.takeOrElse { MaterialTheme.colorScheme.onSurface }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val spoken = fmt.t("%1 used", fmt.percent(usedBps))
    Canvas(modifier.fillMaxWidth().height(height + 6.dp).clearAndSetSemantics { contentDescription = spoken }) {
        val bar = height.toPx()
        val top = (size.height - bar) / 2
        val radius = CornerRadius(bar / 2)
        drawRoundRect(colors.track, Offset(0f, top), Size(size.width, bar), radius)
        val w = size.width * progress
        val at = Offset(if (rtl) size.width - maxOf(w, bar) else 0f, top); val filled = Size(maxOf(w, bar), bar)
        if (w > 0) if (flow != null) drawRoundRect(flow, at, filled, radius) else drawRoundRect(fill, at, filled, radius)
        if (paceBps != null) {
            val at = size.width * (paceBps.coerceIn(0, 10_000) / 10_000f)
            val x = (if (rtl) size.width - at else at).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
            drawRoundRect(marker, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height), CornerRadius(1.dp.toPx()))
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 340.dp))
        if (action != null) { Spacer(Modifier.height(18.dp)); Button(onAction) { Text(action) } }
    }
}

@Composable
fun Screen(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}, help: HelpPage? = null, add: AddAction? = null, titleContent: (@Composable () -> Unit)? = null, content: @Composable (PaddingValues) -> Unit) {
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    val button = rememberHideOnScroll()
    Scaffold(
        modifier = (if (add != null) Modifier.nestedScroll(button) else Modifier).then(LocalStyle.current.let { remember(it) { it.backdrop() } }),
        topBar = {
            TopAppBar(
                title = titleContent ?: {
                    // A page that was opened from Tools says in a few words what it is for.
                    val hint = if (onBack == null) null else (androidx.lifecycle.compose.LocalLifecycleOwner.current as? androidx.navigation.NavBackStackEntry)?.destination?.route?.let { placeHint(it) }
                    Column {
                        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (hint != null) Text(t(hint), style = MaterialTheme.typography.bodySmall.upTo(1.2f), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Back")) } },
                actions = { if (help != null) HelpButton(help); actions(); AskMizanButton() }, scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = topBarColor(), scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        floatingActionButton = {
            if (add != null) androidx.compose.animation.AnimatedVisibility(button.visible, enter = androidx.compose.animation.scaleIn() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.scaleOut() + androidx.compose.animation.fadeOut()) { ExtendedFloatingActionButton(
                add.onClick, Modifier.semantics { testTagsAsResourceId = true }.testTag(add.tag), containerColor = Color(LocalStyle.current.tokens.fab), contentColor = Color(LocalStyle.current.tokens.onFab), shape = MaterialTheme.shapes.large,
            ) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(t(add.label)) } }
        },
        containerColor = if (LocalStyle.current.plain) MaterialTheme.colorScheme.background else Color.Transparent,
    ) { inner ->
        // The end of the list stays clear of the button.
        val direction = LocalLayoutDirection.current
        content(if (add == null) inner else PaddingValues(inner.calculateStartPadding(direction), inner.calculateTopPadding(), inner.calculateEndPadding(direction), inner.calculateBottomPadding() + 72.dp))
    }
}

/** Downwards the button gets out of the way of the last row; any move back up brings it again. */
class HideOnScroll : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    var visible by mutableStateOf(true)
        internal set
    override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
        if (consumed.y < -3f) visible = false else if (consumed.y > 3f || available.y > 3f) visible = true
        return androidx.compose.ui.geometry.Offset.Zero
    }
}

@Composable
fun rememberHideOnScroll(key: Any? = Unit): HideOnScroll = remember(key) { HideOnScroll() }

/** The bar lets a glow behind it through, unless it was given a colour of its own. */
@Composable
fun topBarColor(): Color = LocalStyle.current.let { if (!it.plain && it.tokens.topBar == it.tokens.background) Color.Transparent else Color(it.tokens.topBar) }

/** The main thing to do on a page that holds a list. It always stands at the lower edge, within reach of a thumb. */
class AddAction(val label: String, val tag: String = "page_add", val onClick: () -> Unit)

/** Scrollable screen body that stays readable on tablets. */
@Composable
fun ScreenList(padding: PaddingValues, modifier: Modifier = Modifier, bottom: Dp = 32.dp, state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(), listModifier: Modifier = Modifier, gap: Dp = LocalDensityMode.current.gap, content: LazyListScope.() -> Unit) {
    // Above the keyboard, or a box low on the page is typed into without being seen.
    Box(modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            listModifier.widthIn(max = 720.dp).fillMaxHeight(), state,
            contentPadding = PaddingValues(ScreenPadding, padding.calculateTopPadding() + 4.dp, ScreenPadding, padding.calculateBottomPadding() + bottom),
            verticalArrangement = Arrangement.spacedBy(gap), content = content,
        )
    }
}

@Composable
fun ListRow(
    title: String, modifier: Modifier = Modifier, subtitle: String? = null, onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, titleColor: Color = Color.Unspecified,
) {
    Row(
        modifier.fillMaxWidth().let { if (onClick != null) it.clip(MaterialTheme.shapes.small).clickable(onClick = onClick) else it }.heightIn(min = 52.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, color = titleColor)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

@Composable
fun NavRow(title: String, icon: ImageVector, subtitle: String? = null, color: Long = 0, onClick: () -> Unit) = ListRow(
    title, subtitle = subtitle, onClick = onClick,
    leading = { IconTile(icon, color, size = 38.dp) },
    trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
)

@Composable
fun SwitchRow(title: String, checked: Boolean, subtitle: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = { haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); onChange(it) }).heightIn(min = 52.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, null, enabled = enabled)
    }
}

/** Any color of the wheel, kept dark enough for white text on it. */
@Composable
fun HueSlider(selected: Int, onSelect: (Int) -> Unit) {
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(selected, it) }[0] }
    var hue by remember { mutableFloatStateOf(start) }
    val label = t("Color of your own")
    Text(label, style = MaterialTheme.typography.bodyMedium)
    val color = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.78f, 0.46f))
    Slider(hue, { hue = it }, Modifier.semantics { contentDescription = label }, onValueChangeFinished = { onSelect(color) }, valueRange = 0f..359f, colors = SliderDefaults.colors(thumbColor = Color(color), activeTrackColor = Color(color)))
}

/** Fades the side of a row where more is waiting, so that a cut-off chip looks like something to scroll to. */
@Composable
fun Modifier.fadingEdge(more: () -> Boolean, before: () -> Boolean = { false }): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val w = 36.dp.toPx()
        fun fade(left: Boolean) = drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(if (left) listOf(Color.Transparent, Color.Black) else listOf(Color.Black, Color.Transparent), if (left) 0f else size.width - w, if (left) w else size.width), androidx.compose.ui.geometry.Offset(if (left) 0f else size.width - w, 0f), androidx.compose.ui.geometry.Size(w, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        if (more()) fade(rtl)
        if (before()) fade(!rtl)
    }
}

/** A row that scrolls to the side and fades out where there is more. */
@Composable
fun Modifier.sideScroll(state: androidx.compose.foundation.ScrollState = rememberScrollState()): Modifier = fadingEdge({ state.canScrollForward }, { state.canScrollBackward }).horizontalScroll(state)

/** Horizontally scrolling single choice. */
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T?, label: @Composable (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val scroll = rememberScrollState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Where the chosen one stands, counted from the side one starts reading. A choice far down the row is in sight from the start.
    var at by remember { mutableStateOf<Int?>(null) }
    androidx.compose.runtime.LaunchedEffect(at != null, scroll.maxValue) { at?.let { if (it > scroll.viewportSize && scroll.value == 0) scroll.scrollTo((it - scroll.viewportSize).coerceIn(0, scroll.maxValue)) } }
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp).fadingEdge({ scroll.canScrollForward }, { scroll.canScrollBackward }).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = o == selected
            Chip(label(o), on, modifier = if (on) Modifier.onPlaced { c -> if (at == null) at = c.parentLayoutCoordinates?.size?.width?.let { w -> val x = c.positionInParent().x.toInt(); (if (rtl) w - x else x + c.size.width) + 48 } } else Modifier) { onSelect(o) }
        }
    }
}

@Composable
fun Chip(label: String, selected: Boolean = false, icon: ImageVector? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val st = LocalStyle.current
    FilterChip(
        selected, onClick, { Text(label, maxLines = 1) }, modifier.heightIn(min = 48.dp).let { if (selected) it.background(st.chosen, MaterialTheme.shapes.small) else it }, shape = MaterialTheme.shapes.small,
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(containerColor = Color.Transparent, selectedContainerColor = Color.Transparent, labelColor = MaterialTheme.colorScheme.onSurfaceVariant, iconColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onSurface, selectedLeadingIconColor = MaterialTheme.colorScheme.primary),
        border = if (selected) st.chosenEdge else st.hair ?: BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        leadingIcon = when {
            icon != null -> ({ Icon(icon, null, Modifier.size(18.dp)) })
            selected -> ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) })
            else -> null
        },
    )
}

@Composable
fun TextBox(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, error: String? = null) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine, shape = MaterialTheme.shapes.medium,
        isError = error != null, supportingText = error?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(LocalStyle.current.tokens.focus)),
    )
}

/** Amount entry that accepts any numeral system and simple sums. Reports minor units, or null while incomplete. */
@Composable
fun AmountBox(value: Long?, onChange: (Long?) -> Unit, label: String, currency: String, modifier: Modifier = Modifier) {
    val decimals = Currencies.of(currency).decimals
    var text by rememberSaveable(currency) { mutableStateOf(value?.takeIf { it != 0L }?.let { AmountParser.toPlain(it, decimals) }.orEmpty()) }
    OutlinedTextField(
        text, { new -> text = new; onChange(if (Calculator.isExpression(new)) Calculator.evaluate(new, decimals) else AmountParser.parse(new, decimals)) },
        modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.medium,
        suffix = { Text(currency, color = MaterialTheme.colorScheme.onSurfaceVariant) }, visualTransformation = rememberGrouping(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

/** Shows 1500000 as 1,500,000 while it is typed. The text itself stays as it was, and a sum such as 12+5 is left alone. */
class Grouping(private val separator: String) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val whole = raw.takeWhile { it.isDigit() }.length
        if (whole < 4 || separator.length != 1 || raw.drop(whole).let { it.isNotEmpty() && !(it[0] in ".٫" && it.drop(1).all(Char::isDigit)) }) return TransformedText(text, OffsetMapping.Identity)
        /** Separators in front of the character at [i]. */
        fun before(i: Int) = (whole - 1) / 3 - (whole - minOf(i, whole)).let { if (it == 0) 0 else (it - 1) / 3 }
        val out = buildString { raw.forEachIndexed { i, ch -> if (i in 1 until whole && (whole - i) % 3 == 0) append(separator); append(ch) } }
        return TransformedText(AnnotatedString(out), object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = offset + if (offset == 0) 0 else before(offset)
            override fun transformedToOriginal(offset: Int): Int = (0..raw.length).last { originalToTransformed(it) <= offset }
        })
    }
}

@Composable
fun rememberGrouping(): VisualTransformation { val mark = fmt.settings.thousandSeparator; return remember(mark) { Grouping(mark) } }

@Composable
fun <T> Picker(label: String, options: List<T>, selected: T?, text: @Composable (T) -> String, modifier: Modifier = Modifier, none: String? = null, onSelect: (T?) -> Unit) {
    if (options.size > 14) { SearchPicker(label, options, selected, text, modifier, none, onSelect); return }
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }, modifier.fillMaxWidth()) {
        OutlinedTextField(
            selected?.let { text(it) } ?: none.orEmpty(), {}, Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable), readOnly = true,
            label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.medium, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
        )
        ExposedDropdownMenu(open, { open = false }) {
            if (none != null) DropdownMenuItem({ Text(none) }, { onSelect(null); open = false })
            options.forEach { o -> DropdownMenuItem({ Text(text(o)) }, { onSelect(o); open = false }) }
        }
    }
}

/** The same choice for a long list, with a search field on top. */
@Composable
private fun <T> SearchPicker(label: String, options: List<T>, selected: T?, text: @Composable (T) -> String, modifier: Modifier, none: String?, onSelect: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(selected?.let { text(it) } ?: none.orEmpty(), {}, Modifier.fillMaxWidth(), readOnly = true, label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.medium, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
        Box(Modifier.matchParentSize().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClickLabel = label) { search = ""; open = true })
    }
    if (open) {
        val names = options.map { text(it) }
        val wanted = KnowledgeBase.fold(search.trim().lowercase())
        val shown = options.indices.filter { KnowledgeBase.fold(names[it].lowercase()).contains(wanted) }
        MizanDialog(
            { open = false }, title = { Text(label) }, confirmButton = {}, dismissButton = { TextButton({ open = false }) { Text(t("Cancel")) } },
            text = {
                Column {
                    TextBox(search, { search = it }, t("Search"))
                    LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        if (none != null && wanted.isEmpty()) item { ListRow(none, onClick = { open = false; onSelect(null) }) }
                        items(shown.size) { i -> ListRow(names[shown[i]], onClick = { open = false; onSelect(options[shown[i]]) }) }
                    }
                }
            },
        )
    }
}

/** "Vehicle · Fuel", so two subcategories with the same name can be told apart. */
fun app.mizan.budget.data.FinanceState.fullName(c: app.mizan.core.domain.Category, f: Formatter): String = (category(c.parentId)?.let { f.t(it.name) + " · " } ?: "") + f.t(c.name)

/** All currencies in use, with a search field, because 150 rows are too many to scroll through. */
@Composable
fun CurrencyPicker(label: String, selected: Currency?, modifier: Modifier = Modifier, without: String? = null, onSelect: (Currency) -> Unit) {
    val f = fmt
    var open by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(selected?.let { "${it.code} · ${f.currencyName(it)}" }.orEmpty(), {}, Modifier.fillMaxWidth(), readOnly = true, label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.medium, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
        // A read-only field swallows taps, so this layer takes them.
        Box(Modifier.matchParentSize().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClickLabel = label) { search = ""; open = true })
    }
    if (open) {
        val shown = remember(search, without) { Currencies.all.filter { it.code != without && (it.code.contains(search.trim(), true) || it.name.contains(search.trim(), true) || f.currencyName(it).contains(search.trim(), true)) } }
        MizanDialog(
            { open = false }, title = { Text(label) }, confirmButton = {}, dismissButton = { TextButton({ open = false }) { Text(t("Cancel")) } },
            text = {
                Column {
                    TextBox(search, { search = it }, t("Search"))
                    LazyColumn(Modifier.heightIn(max = 380.dp)) { items(shown.size, key = { shown[it].code }) { i -> ListRow(f.currencyName(shown[i]), subtitle = shown[i].code, onClick = { open = false; onSelect(shown[i]) }) } }
                }
            },
        )
    }
}

@Composable
fun DateBox(label: String, date: CalendarDate?, modifier: Modifier = Modifier, clearable: Boolean = false, onChange: (CalendarDate?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(
            date?.let { fmt.date(it) }.orEmpty(), {}, Modifier.fillMaxWidth(), readOnly = true, label = { Text(label) }, singleLine = true,
            shape = MaterialTheme.shapes.medium, trailingIcon = { Icon(Icons.Rounded.CalendarMonth, null) },
        )
        Box(Modifier.matchParentSize().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = label) { open = true })
    }
    if (open) DateDialog(date, { open = false }, if (clearable) ({ onChange(null) }) else null) { onChange(it) }
}

@Composable
fun DateDialog(initial: CalendarDate?, onDismiss: () -> Unit, onClear: (() -> Unit)? = null, onPick: (CalendarDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = (initial ?: app.mizan.budget.data.Clock.today()).epochDay * 86_400_000L)
    val calendar = androidx.compose.material3.DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surface)
    DatePickerDialog(
        onDismiss,
        confirmButton = { TextButton({ state.selectedDateMillis?.let { onPick(CalendarDate(it.floorDiv(86_400_000L))) }; onDismiss() }) { Text(t("OK")) } },
        dismissButton = {
            if (onClear != null) TextButton({ onClear(); onDismiss() }) { Text(t("Clear")) }
            TextButton(onDismiss) { Text(t("Cancel")) }
        },
        colors = calendar, tonalElevation = 0.dp,
    ) { DatePicker(state, colors = calendar) }
}

/** A sheet is a window of its own and would cover the messages of the screen behind it, so it shows them too. */
val LocalMessages = staticCompositionLocalOf { SnackbarHostState() }

/** A message with Undo and, for what was written with one tap, Edit. */
class TwoChoices(override val message: String, override val actionLabel: String?, val second: String?, val onSecond: () -> Unit) : SnackbarVisuals {
    override val withDismissAction get() = false
    override val duration get() = SnackbarDuration.Indefinite
}

/** One line, only as wide as its text, so it hides as little as possible of the screen behind it. */
@Composable
fun MessageBar(host: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(host, modifier) { data ->
        Surface(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).widthIn(max = 480.dp), shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 3.dp) {
            Row(Modifier.padding(start = 18.dp, end = if (data.visuals.actionLabel == null) 18.dp else 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(data.visuals.message, Modifier.weight(1f, fill = false).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                (data.visuals as? TwoChoices)?.let { v -> v.second?.let { label -> TextButton({ data.dismiss(); v.onSecond() }, Modifier.heightIn(min = 48.dp).testTag("message_edit")) { Text(label, color = MaterialTheme.colorScheme.inversePrimary) } } }
                data.visuals.actionLabel?.let { label -> TextButton({ data.performAction() }, Modifier.heightIn(min = 48.dp)) { Text(label, color = MaterialTheme.colorScheme.inversePrimary) } }
            }
        }
    }
}

@Composable
fun SheetMessages() {
    val host = LocalMessages.current
    // What was said about the screen behind has nothing to do with this form.
    LaunchedEffect(host) { host.currentSnackbarData?.dismiss() }
    MessageBar(host)
}

@Composable
fun FormSheet(title: String, onDismiss: () -> Unit, save: String? = null, enabled: Boolean = true, onSave: () -> Unit = {}, onDelete: (() -> Unit)? = null, missing: String? = null, content: @Composable ColumnScope.() -> Unit) {
    BottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.navigationBarsPadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SheetMessages()
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                DraftNote()
                content()
                if (onDelete != null) TextButton(onDelete, Modifier.fillMaxWidth()) { Text(t("Delete"), color = MaterialTheme.colorScheme.error) }
            }
            // Outside the scrolling part, so it stays within reach above the keyboard.
            val haptics = LocalHapticFeedback.current
            if (save != null) Button({ haptics.performHapticFeedback(HapticFeedbackType.Confirm); onSave() }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 14.dp).heightIn(min = 52.dp).testTag("form_save"), enabled = enabled) { Text(if (enabled || missing == null) save else missing) }
        }
    }
}

/** Every small window of the app: the surface of the theme, its corners and a hairline around it. */
@Composable
fun MizanDialog(
    onDismiss: () -> Unit, title: @Composable (() -> Unit)?, text: @Composable (() -> Unit)?, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier, dismissButton: @Composable (() -> Unit)? = null,
) {
    val line = LocalStyle.current.border ?: androidx.compose.foundation.BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant)
    AlertDialog(
        onDismiss, confirmButton, modifier.semantics { testTagsAsResourceId = true }.border(line, MaterialTheme.shapes.extraLarge), dismissButton, title = title, text = text, shape = MaterialTheme.shapes.extraLarge, containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp,
        titleContentColor = MaterialTheme.colorScheme.onSurface, textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Going back with something unsaved never throws it away and never keeps it without being asked. */
@Composable
fun UnsavedDialog(title: String, body: String, onStay: () -> Unit, onDiscard: () -> Unit, onSave: () -> Unit) = MizanDialog(
    onStay, { Text(title) }, { Text(body) }, { Button(onSave, Modifier.testTag("unsaved_save")) { Text(t("Save")) } }, Modifier.testTag("unsaved"),
    dismissButton = { TextButton(onDiscard, Modifier.testTag("unsaved_discard")) { Text(t("Discard")) } },
)

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, danger: Boolean = false, onConfirm: () -> Unit) {
    MizanDialog(
        onDismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(confirm, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) } },
        dismissButton = { TextButton(onDismiss) { Text(t("Cancel")) } },
    )
}

data class MathLine(val label: String, val amount: String, val strong: Boolean = false)

/**
 * "Show the math": the formula with today's figures filled in. The result stands on the colours of the theme, the steps below it
 * on cards like everywhere else, with figures of one width so that they line up.
 */
@Composable
fun MathDialog(title: String, lines: List<MathLine>, note: String, onDismiss: () -> Unit) = BottomSheet(onDismiss) {
    Column(Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp).testTag("math_sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val result = lines.lastOrNull { it.strong }
        HeroCard {
            HeroText(title, style = MaterialTheme.typography.titleMedium)
            result?.let { Text(it.amount, Modifier.padding(top = 4.dp).testTag("math_result"), style = MaterialTheme.typography.displaySmall, color = androidx.compose.material3.LocalContentColor.current, maxLines = 1, softWrap = false) }
        }
        SectionCard {
            lines.forEachIndexed { i, l ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = 44.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Text(l.label, Modifier.weight(1f), style = if (l.strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge, color = if (l.strong) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(l.amount, style = if (l.strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall, color = if (l.strong) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        if (note.isNotBlank()) Hint(note, Modifier.padding(horizontal = 4.dp))
        Button(onDismiss, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(t("Close")) }
    }
}

@Composable
fun InfoButton(onClick: () -> Unit, label: String) {
    IconButton(onClick) { Icon(Icons.Rounded.Info, label, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/**
 * Swipe actions. Only the draw layer moves while dragging, so a fling through a long list stays
 * inside the frame budget. Dragging towards the end runs [onStart], or [onFar] when dragged further,
 * and towards the start [onEnd]. The icon changes when the second action is reached.
 */
@Composable
fun SwipeRow(startIcon: ImageVector, endIcon: ImageVector, onStart: () -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, farIcon: ImageVector? = null, onFar: () -> Unit = {}, content: @Composable BoxScope.() -> Unit) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val start by rememberUpdatedState(onStart)
    val end by rememberUpdatedState(onEnd)
    val far by rememberUpdatedState(onFar)
    val farAt = with(androidx.compose.ui.platform.LocalDensity.current) { 150.dp.toPx() }
    val reached by remember(rtl, farAt) { androidx.compose.runtime.derivedStateOf { (if (rtl) -offset.value else offset.value) > farAt } }
    Box(modifier.fillMaxWidth()) {
        Row(Modifier.matchParentSize().padding(horizontal = 22.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Icon(if (farIcon != null && reached) farIcon else startIcon, null, Modifier.graphicsLayer { alpha = ((if (rtl) -offset.value else offset.value) / 160f).coerceIn(0f, 1f) }, tint = moneyColors.income)
            Icon(endIcon, null, Modifier.graphicsLayer { alpha = ((if (rtl) offset.value else -offset.value) / 160f).coerceIn(0f, 1f) }, tint = moneyColors.expense)
        }
        Box(
            Modifier.fillMaxWidth().graphicsLayer { translationX = offset.value }.pointerInput(enabled, rtl) {
                if (!enabled) return@pointerInput
                val trigger = 80.dp.toPx()
                val furthest = if (farIcon == null) trigger * 1.6f else farAt * 1.25f
                // 0: nothing yet, 1: first action, 2: the one further out.
                var armed = 0
                detectHorizontalDragGestures(
                    onDragStart = { armed = 0 },
                    onDragEnd = {
                        val v = if (rtl) -offset.value else offset.value
                        if (farIcon != null && v > farAt) far() else if (v > trigger) start() else if (v < -trigger) end()
                        scope.launch { offset.animateTo(0f, Motion.settle()) }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f, Motion.settle()) } },
                ) { change, amount ->
                    change.consume()
                    val next = (offset.value + amount).let { if (rtl) it.coerceIn(-furthest, trigger * 1.6f) else it.coerceIn(-trigger * 1.6f, furthest) }
                    val forward = if (rtl) -next else next
                    val stage = if (farIcon != null && forward > farAt) 2 else if (kotlin.math.abs(next) > trigger) 1 else 0
                    if (stage > armed) { armed = stage; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                    scope.launch { offset.snapTo(next) }
                }
            },
            content = content,
        )
    }
}

class SharedScope(val layout: SharedTransitionScope, val visibility: AnimatedVisibilityScope)

/** Set by the navigation graph for screens whose rows glide into the screen they open. */
val LocalSharedScope = compositionLocalOf<SharedScope?> { null }

@Composable
fun Modifier.shared(key: String): Modifier {
    val s = LocalSharedScope.current ?: return this
    return with(s.layout) { this@shared.sharedElement(rememberSharedContentState(key), s.visibility) }
}

/** A sideways swipe steps through periods, following the reading direction. */
@Composable
fun Modifier.swipePeriods(onEarlier: () -> Unit, onLater: () -> Unit): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val earlier by rememberUpdatedState(onEarlier)
    val later by rememberUpdatedState(onLater)
    return pointerInput(rtl) {
        var moved = 0f
        detectHorizontalDragGestures(
            onDragStart = { moved = 0f },
            onDragEnd = {
                val v = if (rtl) -moved else moved
                if (v > 56.dp.toPx()) earlier() else if (v < -56.dp.toPx()) later()
            },
        ) { change, amount -> change.consume(); moved += amount }
    }
}

@Composable
fun ColorChoice(colors: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    val f = fmt
    var own by rememberSaveable { mutableStateOf(false) }
    if (own) app.mizan.budget.ui.look.ColorSheet(t("Color of your own"), selected, { own = false }) { onSelect(it) }
    Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val mine = selected != 0 && selected !in colors
        Box(Modifier.size(48.dp).clip(CircleShape).selectable(mine, role = Role.Button) { own = true }.testTag("own_color"), contentAlignment = Alignment.Center) {
            val rainbow = remember { androidx.compose.ui.graphics.Brush.sweepGradient(listOf(0xFFE35D5D, 0xFFE8B04A, 0xFF4CB27A, 0xFF4A90D9, 0xFF9A6BD0, 0xFFE35D5D).map { Color(it) }) }
            Box(Modifier.size(34.dp).clip(CircleShape).let { if (mine) it.background(Color(selected)) else it.background(rainbow) }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Palette, t("Color of your own"), Modifier.size(18.dp), tint = Color.White) }
        }
        colors.forEachIndexed { i, c ->
            val name = f.t("Color %1", f.digits("${i + 1}"))
            Box(Modifier.size(48.dp).clip(CircleShape).selectable(c == selected, role = Role.RadioButton) { onSelect(c) }.semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(c)), contentAlignment = Alignment.Center) { if (c == selected) Icon(Icons.Rounded.Check, null, tint = Color.White) }
            }
        }
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun LegendDot(color: Color) = Box(Modifier.sizeIn(minWidth = 10.dp).size(10.dp).clip(CircleShape).background(color))

@Composable
fun HSpace(w: Dp) = Spacer(Modifier.width(w))

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))
