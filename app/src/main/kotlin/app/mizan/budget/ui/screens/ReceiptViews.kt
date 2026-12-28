package app.mizan.budget.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.scan.ReceiptScannerManager
import app.mizan.budget.scan.ScanContract
import app.mizan.budget.scan.ScanPage
import app.mizan.budget.scan.ScanRequest
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.LocalFormatter
import app.mizan.budget.ui.t
import app.mizan.core.domain.Receipt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** The two ways to a scan. Both end in the same straightened, cleaned pages. */
class ScanLauncher(val camera: () -> Unit, val gallery: () -> Unit, val edit: (List<ScanPage>, Int) -> Unit)

@Composable
fun rememberScanner(onPages: (List<ScanPage>) -> Unit): ScanLauncher {
    val done by rememberUpdatedState(onPages)
    val scan = rememberLauncherForActivityResult(ScanContract()) { l -> if (!l.isNullOrEmpty()) done(l) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ScanPage.MAX)) { l -> if (l.isNotEmpty()) scan.launch(ScanRequest(pictures = l)) }
    return remember(scan, gallery) { ScanLauncher({ scan.launch(ScanRequest()) }, { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, { pages, at -> scan.launch(ScanRequest(pages = pages, at = at)) }) }
}

@Composable
fun ScanButtons(scanner: ScanLauncher, label: String, busy: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(scanner.camera, Modifier.weight(1f).testTag("scan_button"), enabled = !busy) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.DocumentScanner, null, Modifier.size(18.dp))
            Text(label, Modifier.padding(start = 8.dp))
        }
        OutlinedButton(scanner.gallery, enabled = !busy) { Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp)); Text(t("Gallery"), Modifier.padding(start = 8.dp)) }
    }
}

/** Pages that belong to an entry that is not saved yet. A tap opens the corners and filters again. */
@Composable
fun ScanStrip(pages: List<ScanPage>, onOpen: (Int) -> Unit, onRemove: () -> Unit) {
    val scanner = koinInject<ReceiptScannerManager>()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(pages, key = { _, p -> p.file }) { i, p ->
                val b by produceState<Bitmap?>(null, p) { value = scanner.thumb(p) }
                Thumb(b, i, pages.size, Modifier.testTag("scan_page_$i")) { onOpen(i) }
            }
        }
        IconButton({ onOpen(0) }, Modifier.testTag("scan_edit")) { Icon(Icons.Rounded.Edit, t("Change the pages")) }
        IconButton(onRemove) { Icon(Icons.Rounded.Close, t("Remove photo")) }
    }
}

@Composable
private fun Thumb(b: Bitmap?, i: Int, of: Int, modifier: Modifier, onClick: () -> Unit) {
    val name = if (of > 1) t("Receipt photo") + " " + LocalFormatter.current.digits("${i + 1}") else t("Receipt photo")
    // As wide as the paper, so that the prices at its edge are not cut off.
    val wide = (128f * (b?.let { it.width / it.height.toFloat() } ?: 0.6f)).coerceIn(56f, 150f)
    Box(modifier.size(wide.dp, 128.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small).clickable(onClick = onClick).semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
        if (b == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
    }
}

/** Stored receipt pages in a row. A tap shows them large. */
@Composable
fun ReceiptPages(receipts: List<Receipt>, onDelete: ((Receipt) -> Unit)? = null) {
    val vault = koinInject<ReceiptVault>()
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(receipts, key = { _, r -> r.id }) { i, r ->
            val b by produceState(vault.thumbNow(r.fileName), r.fileName) { if (value == null) value = withContext(Dispatchers.IO) { vault.thumb(r.fileName) } }
            Thumb(b, i, receipts.size, Modifier.testTag("receipt_$i")) { open = i }
        }
    }
    open?.let { at -> if (receipts.isEmpty()) open = null else ReceiptViewer(receipts, minOf(at, receipts.lastIndex), onDelete) { open = null } }
}

/** One receipt after the other on the whole screen, to zoom into. */
@Composable
private fun ReceiptViewer(receipts: List<Receipt>, start: Int, onDelete: ((Receipt) -> Unit)?, onClose: () -> Unit) {
    val vault = koinInject<ReceiptVault>()
    val f = LocalFormatter.current
    var deleting by remember { mutableStateOf<Receipt?>(null) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("receipt_viewer")) {
            val pager = rememberPagerState(start) { receipts.size }
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { receipts.getOrNull(it)?.id ?: it }) { i ->
                val r = receipts.getOrNull(i) ?: return@HorizontalPager
                val b by produceState<Bitmap?>(null, r.fileName) { value = withContext(Dispatchers.IO) { vault.bitmap(r.fileName, LARGE) } }
                b?.let { Zoomable(it, i == pager.currentPage) } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
            }
            Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose, Modifier.background(Color.Black.copy(alpha = 0.5f), MaterialTheme.shapes.small)) { Icon(Icons.Rounded.Close, t("Close"), tint = Color.White) }
                Text(if (receipts.size > 1) t("Page %1 of %2", f.digits("${pager.currentPage + 1}"), f.digits("${receipts.size}")) else "", Modifier.weight(1f).padding(horizontal = 12.dp), color = Color.White)
                if (onDelete != null) IconButton({ deleting = receipts.getOrNull(pager.currentPage) }, Modifier.background(Color.Black.copy(alpha = 0.5f), MaterialTheme.shapes.small)) { Icon(Icons.Rounded.Delete, t("Delete photo"), tint = Color.White) }
            }
        }
        deleting?.let { r -> ConfirmDialog(t("Delete this photo?"), t("The entry itself stays."), t("Delete photo"), { deleting = null }, danger = true) { if (receipts.size == 1) onClose(); onDelete?.invoke(r) } }
    }
}

@Composable
private fun Zoomable(b: Bitmap, current: Boolean) {
    var scale by remember { mutableStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(current) { if (!current) { scale = 1f; move = Offset.Zero } }
    Image(
        b.asImageBitmap(), t("Receipt photo"), contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { at -> if (scale > 1f) { scale = 1f; move = Offset.Zero } else { scale = 3f; move = (Offset(size.width / 2f, size.height / 2f) - at) * 2f } }) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val e = awaitPointerEvent()
                        // One finger on a page that is not enlarged turns the pages.
                        if (e.changes.size < 2 && scale <= 1f) continue
                        val zoom = e.calculateZoom(); val next = (scale * zoom).coerceIn(1f, 8f)
                        val center = e.calculateCentroid(useCurrent = false).let { if (it == Offset.Unspecified) Offset.Zero else it - Offset(size.width / 2f, size.height / 2f) }
                        val limit = Offset(size.width * (next - 1) / 2, size.height * (next - 1) / 2)
                        val m = (move - center) * (next / scale) + center + e.calculatePan()
                        move = Offset(m.x.coerceIn(-limit.x, limit.x), m.y.coerceIn(-limit.y, limit.y)); scale = next
                        e.changes.forEach { if (it.positionChanged()) it.consume() }
                    } while (e.changes.any { it.pressed })
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = move.x; translationY = move.y },
    )
}

private const val LARGE = 4_200
