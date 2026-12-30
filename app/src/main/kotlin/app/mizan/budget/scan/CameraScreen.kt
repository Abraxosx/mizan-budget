package app.mizan.budget.scan

import app.mizan.budget.ui.LinkButton
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.TorchState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import app.mizan.budget.ui.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.LocalFormatter
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.t
import app.mizan.core.scan.AutoSnap
import app.mizan.core.scan.Gray
import app.mizan.core.scan.PaperFinder
import app.mizan.core.scan.Quad
import java.util.concurrent.Executors

/** The app's own scanner camera: draws the outline of the paper and takes the picture once it is still. */
@Composable
fun CameraScreen(ui: ScanUi, auto: Boolean, vm: ScanViewModel, onGallery: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; asked = true }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (allowed) Viewfinder(ui, auto, vm, onGallery, onClose)
        else if (asked) Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("Camera access is off. You can choose a photo instead, or turn the camera on in the phone's settings."), color = Color.White, textAlign = TextAlign.Center)
            Button(onGallery) { Text(t("Choose photos")) }
            LinkButton({ runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) } }) { Text(t("Open settings")) }
            TextButton(onClose) { Text(t("Close")) }
        }
    }
}

@Composable
private fun Viewfinder(ui: ScanUi, auto: Boolean, vm: ScanViewModel, onGallery: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val f = LocalFormatter.current
    val worker = remember { Executors.newSingleThreadExecutor() }
    val camera = remember { LifecycleCameraController(context) }
    val snap = remember { AutoSnap() }
    var look by remember { mutableStateOf(AutoSnap.Look(null, 0f, false)) }
    var taking by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var lit by remember { mutableStateOf(false) }
    /** Null while the camera starts, and false when there is none or it does not open. */
    var works by remember { mutableStateOf<Boolean?>(null) }

    fun take() {
        if (taking || ui.full || works != true) return
        taking = true
        val seen = look.quad
        val file = vm.newFile()
        runCatching { camera.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) { taking = false; vm.snapped(file, seen) }
            override fun onError(e: ImageCaptureException) { taking = false; file.delete(); Messages.show("The camera did not take a picture. Try again.") }
        }) }.onFailure { taking = false; Messages.show("The camera did not take a picture. Try again.") }
    }
    val automatic by rememberUpdatedState(auto && !taking && !ui.full)
    val shoot by rememberUpdatedState(::take)

    DisposableEffect(owner) {
        val shape = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        camera.cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
        camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
        camera.previewResolutionSelector = shape.build()
        camera.imageCaptureResolutionSelector = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).setResolutionStrategy(ResolutionStrategy(android.util.Size(4_000, 3_000), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()
        camera.imageAnalysisResolutionSelector = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).setResolutionStrategy(ResolutionStrategy(android.util.Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
        camera.imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        camera.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        val main = ContextCompat.getMainExecutor(context)
        camera.setImageAnalysisAnalyzer(worker) { image ->
            val found = image.use { i -> runCatching { PaperFinder.find(i.luma())?.let { it.copy(quad = it.quad.turned(i.imageInfo.rotationDegrees / 90)) } }.getOrNull() }
            val now = SystemClock.elapsedRealtime()
            main.execute { val l = snap.see(found, now, automatic); look = l; ready = true; if (l.snap) shoot() }
        }
        val starting = camera.initializationFuture
        starting.addListener({
            works = runCatching {
                starting.get()
                val back = camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                if (!back && camera.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) { camera.cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA; true } else back
            }.getOrDefault(false)
        }, main)
        camera.torchState.observe(owner) { lit = it == TorchState.ON }
        runCatching { camera.bindToLifecycle(owner) }.onFailure { works = false }
        onDispose { camera.clearImageAnalysisAnalyzer(); camera.unbind(); worker.shutdown() }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClose) { Icon(Icons.Rounded.Close, t("Close"), tint = Color.White) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(t("Automatic"), auto, modifier = Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small).testTag("scan_auto")) { vm.auto(!auto) }
                Chip(t("Several pages"), ui.many, modifier = Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small).testTag("scan_many")) { vm.many(!ui.many) }
            }
            IconButton({ if (works == true) camera.enableTorch(!lit) }) { Icon(if (lit) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, if (lit) t("Turn the light off") else t("Turn the light on"), tint = Color.White) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val upright = maxHeight > maxWidth
            Box(Modifier.aspectRatio(if (upright) 3f / 4 else 4f / 3, matchHeightConstraintsFirst = maxHeight * (if (upright) 0.75f else 1.333f) < maxWidth).clip(MaterialTheme.shapes.medium)) {
                AndroidView({ PreviewView(it).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE; controller = camera } }, Modifier.fillMaxSize())
                Outline(look)
                if (works != false && (!ready || taking)) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            }
        }
        val hint = when {
            works == false -> t("The camera did not open. Choose a photo instead.")
            ui.full -> t("That is as many pages as fit into one scan.")
            look.quad == null -> t("Lay the receipt on something darker and hold the phone above it.")
            auto -> t("Hold still…")
            else -> t("Tap the button to take the picture.")
        }
        Text(hint, Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onGallery, Modifier.size(56.dp)) { Icon(Icons.Rounded.PhotoLibrary, t("Choose photos"), tint = Color.White) }
            val shutter = t("Take the picture")
            Box(
                Modifier.size(76.dp).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape).background(if (taking || ui.full || works != true) Color.Gray else Color.White)
                    .clickable(enabled = !taking && !ui.full && works == true, role = Role.Button) { snap.took(); take() }.semantics { contentDescription = shutter }.testTag("scan_shutter"),
            )
            val n = ui.pages.size + ui.busy
            Box(Modifier.size(width = 88.dp, height = 56.dp), contentAlignment = Alignment.Center) { if (n > 0) Button(vm::review, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), modifier = Modifier.testTag("scan_next")) { Text(t("Next") + " " + f.digits("$n"), maxLines = 1) } }
        }
    }
}

/** The edges of the paper, and how close the picture is to being taken. */
@Composable
private fun Outline(look: AutoSnap.Look) {
    val color = MaterialTheme.colorScheme.primary
    val progress by animateFloatAsState(look.progress, label = "still")
    val q = look.quad ?: return
    Canvas(Modifier.fillMaxSize()) {
        val c = q.corners.map { Offset(it.x * size.width, it.y * size.height) }
        val path = Path().apply { moveTo(c[0].x, c[0].y); for (k in 1..3) lineTo(c[k].x, c[k].y); close() }
        drawPath(path, color.copy(alpha = 0.18f + 0.25f * progress))
        drawPath(path, Color.White, style = Stroke(5.dp.toPx(), join = StrokeJoin.Round))
        drawPath(path, color, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
        for (p in c) { drawCircle(Color.White, 7.dp.toPx(), p); drawCircle(color, 5.dp.toPx(), p) }
    }
}

/** The brightness of a camera picture, made smaller while it is copied. */
private fun ImageProxy.luma(): Gray {
    val p = planes[0]; val step = maxOf(1, maxOf(width, height) / 640)
    val w = width / step; val h = height / step
    val out = IntArray(w * h); val row = ByteArray(p.rowStride)
    val b = p.buffer
    for (y in 0 until h) {
        b.position(y * step * p.rowStride)
        b.get(row, 0, minOf(p.rowStride, b.remaining()))
        for (x in 0 until w) out[y * w + x] = row[x * step * p.pixelStride].toInt() and 255
    }
    return Gray(w, h, out)
}
