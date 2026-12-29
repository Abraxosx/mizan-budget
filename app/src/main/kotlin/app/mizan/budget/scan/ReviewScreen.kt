package app.mizan.budget.scan

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.LocalFormatter
import app.mizan.budget.ui.t
import app.mizan.core.scan.Point
import app.mizan.core.scan.Quad
import app.mizan.core.scan.ScanFilter
import kotlin.math.roundToInt

/** The scanned pages before they are used: move the corners, choose a look, add, sort and remove pages. */
@Composable
fun ReviewScreen(ui: ScanUi, vm: ScanViewModel, onCamera: () -> Unit, onGallery: () -> Unit, onClose: () -> Unit, onDone: () -> Unit) {
    val f = LocalFormatter.current
    val page = ui.page
    Scaffold(
        topBar = {
            TopAppBar(
                { Text(if (ui.pages.size > 1) t("Page %1 of %2", f.digits("${ui.current + 1}"), f.digits("${ui.pages.size}")) else t("Scan"), style = MaterialTheme.typography.titleLarge, maxLines = 1) },
                navigationIcon = { IconButton(onClose) { Icon(Icons.Rounded.Close, t("Close")) } },
                actions = { Button(onDone, Modifier.padding(end = 12.dp).testTag("scan_done"), enabled = ui.pages.isNotEmpty() && ui.busy == 0) { Text(t("Use the scan")) } },
            )
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    page == null && ui.busy == 0 -> Text(t("No pages left. Take a photo or choose one."), Modifier.padding(32.dp))
                    page == null -> CircularProgressIndicator()
                    ui.corners -> CornerEditor(page, vm)
                    else -> {
                        val b by produceState<Bitmap?>(null, page) { value = vm.view(page) }
                        val shown = b
                        if (shown == null) CircularProgressIndicator() else Image(shown.asImageBitmap(), t("The finished page"), Modifier.fillMaxSize().padding(16.dp).testTag("scan_result"), contentScale = ContentScale.Fit)
                    }
                }
            }
            if (page != null) {
                SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    SegmentedButton(!ui.corners, { vm.corners(false) }, SegmentedButtonDefaults.itemShape(0, 2), icon = { Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(18.dp)) }, modifier = Modifier.testTag("scan_look")) { Text(t("Filters"), maxLines = 1) }
                    SegmentedButton(ui.corners, { vm.corners(true) }, SegmentedButtonDefaults.itemShape(1, 2), icon = { Icon(Icons.Rounded.Crop, null, Modifier.size(18.dp)) }, modifier = Modifier.testTag("scan_corners")) { Text(t("Corners"), maxLines = 1) }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    if (ui.corners) {
                        Chip(t("Find the paper"), icon = Icons.Rounded.AutoFixHigh, modifier = Modifier.testTag("scan_find")) { vm.find() }
                        Chip(t("Whole photo"), icon = Icons.Rounded.CropFree, modifier = Modifier.testTag("scan_whole")) { vm.whole() }
                    } else for (x in listOf(ScanFilter.ENHANCE, ScanFilter.ORIGINAL, ScanFilter.THERMAL, ScanFilter.GRAY, ScanFilter.BLACK_WHITE)) Chip(filterName(x), page.filter == x, modifier = Modifier.testTag("filter_$x")) { vm.filter(x) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    IconButton({ vm.turn() }, Modifier.testTag("scan_turn")) { Icon(Icons.AutoMirrored.Rounded.RotateRight, t("Turn the page")) }
                    if (ui.pages.size > 1) {
                        IconButton({ vm.shift(-1) }, enabled = ui.current > 0) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Move the page forward")) }
                        IconButton({ vm.shift(1) }, Modifier.testTag("scan_later"), enabled = ui.current < ui.pages.lastIndex) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, t("Move the page back")) }
                    }
                    IconButton({ vm.remove() }, Modifier.testTag("scan_remove")) { Icon(Icons.Rounded.Delete, t("Remove the page")) }
                }
            }
            Strip(ui, vm, onCamera, onGallery)
        }
    }
}

@Composable
fun filterName(f: ScanFilter): String = when (f) { ScanFilter.ENHANCE -> t("Crisp text"); ScanFilter.ORIGINAL -> t("Original"); ScanFilter.THERMAL -> t("Faded receipt"); ScanFilter.GRAY -> t("Grayscale"); ScanFilter.BLACK_WHITE -> t("Black and white") }

@Composable
private fun Strip(ui: ScanUi, vm: ScanViewModel, onCamera: () -> Unit, onGallery: () -> Unit) {
    val f = LocalFormatter.current
    val list = rememberLazyListState()
    LaunchedEffect(ui.current, ui.pages.size) { if (ui.pages.isNotEmpty()) list.animateScrollToItem(ui.current) }
    Row(Modifier.fillMaxWidth().navigationBarsPadding().background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), list, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(ui.pages, key = { _, p -> p.file }) { i, p ->
                val b by produceState<Bitmap?>(null, p) { value = vm.thumb(p) }
                val name = t("Page %1", f.digits("${i + 1}"))
                Box(
                    Modifier.animateItem().size(52.dp, 68.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(if (i == ui.current) 2.dp else 0.dp, if (i == ui.current) MaterialTheme.colorScheme.primary else Color.Transparent, MaterialTheme.shapes.small)
                        .clickable { vm.select(i) }.semantics { contentDescription = name; selected = i == ui.current }.testTag("page_$i"),
                    contentAlignment = Alignment.Center,
                ) {
                    b?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                    Text(f.digits("${i + 1}"), Modifier.align(Alignment.BottomEnd).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), MaterialTheme.shapes.extraSmall).padding(horizontal = 5.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (ui.busy > 0) item(key = "busy") { Box(Modifier.size(52.dp, 68.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) } }
        }
        IconButton(onCamera, Modifier.testTag("scan_add"), enabled = !ui.full) { Icon(Icons.Rounded.AddAPhoto, t("Add a page")) }
        IconButton(onGallery, Modifier.padding(end = 8.dp), enabled = !ui.full) { Icon(Icons.Rounded.PhotoLibrary, t("Add from the gallery")) }
    }
}

/** The photo with four corners to drag. While one moves, a magnifier shows what lies under the finger. */
@Composable
private fun CornerEditor(page: ScanPage, vm: ScanViewModel) {
    val loaded by produceState<Bitmap?>(null, page.file) { value = vm.photo(page) }
    val photo = loaded ?: return CircularProgressIndicator()
    CornerCanvas(photo, page.quad, page.quarters, vm::move)
}

/** [quad] is in the photo as it is stored, and [quarters] is how it is turned on the screen. */
@Composable
fun CornerCanvas(photo: Bitmap, quad: Quad, quarters: Int, onMove: (Quad) -> Unit) {
    val turnedQuad = quad.turned(quarters)
    var q by remember(quad, quarters) { mutableStateOf(turnedQuad) }
    var held by remember { mutableStateOf<Int?>(null) }
    val done by rememberUpdatedState(onMove)
    val color = MaterialTheme.colorScheme.primary
    val bad = MaterialTheme.colorScheme.error
    val names = listOf(t("Top left corner"), t("Top right corner"), t("Bottom right corner"), t("Bottom left corner"))
    val ways = listOf(t("Move up") to Point(0f, -0.01f), t("Move down") to Point(0f, 0.01f), t("Move left") to Point(-0.01f, 0f), t("Move right") to Point(0.01f, 0f))
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    // A photo has a left and a right side that do not follow the direction of the language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            val density = LocalDensity.current
            val pw = if (quarters % 2 == 0) photo.width else photo.height; val ph = if (quarters % 2 == 0) photo.height else photo.width
            val scale = minOf(constraints.maxWidth / pw.toFloat(), constraints.maxHeight / ph.toFloat())
            val w = pw * scale; val h = ph * scale
            val now by rememberUpdatedState(q)
            fun finish(x: Quad) { if (x.usable) done(x.turned(-quarters)) else q = turnedQuad }
            Box(Modifier.size(with(density) { w.toDp() }, with(density) { h.toDp() }).testTag("corner_editor")) {
                Canvas(Modifier.fillMaxSize().pointerInput(w, h, quad, quarters) {
                    val near = 56.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val at = now.corners.map { Offset(it.x * w, it.y * h) }
                        val i = at.indices.minBy { (at[it] - down.position).getDistance() }
                        if ((at[i] - down.position).getDistance() > near) return@awaitEachGesture
                        down.consume(); held = i
                        // The corner moves as far as the finger does and does not jump under it.
                        var p = at[i]
                        drag(down.id) { c -> p = Offset((p.x + c.positionChange().x).coerceIn(0f, w), (p.y + c.positionChange().y).coerceIn(0f, h)); c.consume(); q = now.with(i, Point(p.x / w, p.y / h)) }
                        held = null
                        finish(q)
                    }
                }) {
                    drawPhoto(photo, quarters, w, h, paint)
                    val c = q.corners.map { Offset(it.x * w, it.y * h) }
                    val path = Path().apply { moveTo(c[0].x, c[0].y); for (k in 1..3) lineTo(c[k].x, c[k].y); close() }
                    clipPath(path, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.5f)) }
                    val line = if (q.usable) color else bad
                    drawPath(path, line, style = Stroke(2.5.dp.toPx()))
                    c.forEachIndexed { i, p -> drawCircle(Color.White, 13.dp.toPx(), p); drawCircle(line, (if (held == i) 6 else 10).dp.toPx(), p) }
                    held?.let { i -> loupe(photo, quarters, w, h, paint, c, i, line) }
                }
                // For a screen reader every corner is a thing of its own that can be moved in four directions.
                q.corners.forEachIndexed { i, p ->
                    Box(Modifier.offset { IntOffset((p.x * w).roundToInt() - 24.dp.roundToPx(), (p.y * h).roundToInt() - 24.dp.roundToPx()) }.size(48.dp).testTag("corner_$i").semantics {
                        contentDescription = names[i]
                        customActions = ways.map { (name, by) -> CustomAccessibilityAction(name) { val x = now.with(i, now.corners[i] + by); q = x; finish(x); true } }
                    })
                }
            }
        }
    }
}

/** Draws the stored photo upright into [w] by [h]. */
private fun DrawScope.drawPhoto(photo: Bitmap, quarters: Int, w: Float, h: Float, paint: Paint) {
    val from = floatArrayOf(0f, 0f, photo.width.toFloat(), 0f, photo.width.toFloat(), photo.height.toFloat(), 0f, photo.height.toFloat())
    val rim = listOf(0f to 0f, w to 0f, w to h, 0f to h)
    val m = Matrix().apply { setPolyToPoly(from, 0, (0..3).flatMap { rim[(it + quarters) % 4].toList() }.toFloatArray(), 0, 4) }
    drawContext.canvas.nativeCanvas.drawBitmap(photo, m, paint)
}

private fun DrawScope.loupe(photo: Bitmap, quarters: Int, w: Float, h: Float, paint: Paint, c: List<Offset>, i: Int, line: Color) {
    val r = 58.dp.toPx(); val zoom = 2.6f; val p = c[i]
    // On the side where the finger is not.
    val at = Offset(if (p.x < w / 2) w - r else r, if (p.y < h / 2 && p.y < 2.6f * r) minOf(h - r, maxOf(r, 3.4f * r)) else r)
    val hole = Path().apply { addOval(Rect(at, r)) }
    clipPath(hole) {
        drawRect(Color.Black)
        val canvas = drawContext.canvas.nativeCanvas
        val saved = canvas.save()
        canvas.translate(at.x - p.x * zoom, at.y - p.y * zoom); canvas.scale(zoom, zoom)
        drawPhoto(photo, quarters, w, h, paint)
        canvas.restoreToCount(saved)
        for (o in listOf(c[(i + 1) % 4], c[(i + 3) % 4])) drawLine(line, at, at + (o - p) * zoom, 2.dp.toPx())
    }
    drawCircle(Color.White, r, at, style = Stroke(3.dp.toPx()))
    drawCircle(line, 3.dp.toPx(), at)
}
