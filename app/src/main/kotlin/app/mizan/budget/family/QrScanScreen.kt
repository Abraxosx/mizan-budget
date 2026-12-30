package app.mizan.budget.family

import app.mizan.budget.ui.LinkButton
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.mizan.budget.ui.t
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import kotlinx.coroutines.tasks.await

/** ML Kit reads codes that are tilted, small or badly lit. The model is part of the app and needs no Google services. */
object QrReader {
    fun client() = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
    suspend fun read(image: InputImage): String? = runCatching { client().use { it.process(image).await().firstNotNullOfOrNull { b -> b.rawValue } } }.getOrNull()
}

/** Reads the invitation from the other phone, live or from a picture. */
@Composable
fun QrScanScreen(onClose: () -> Unit, onPicture: (Uri, (String) -> Unit) -> Unit, onCode: (String) -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; asked = true }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { onPicture(it, onCode) } }
    fun pick() = gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(Color.Black).testTag("qr_screen")) {
        if (allowed) Viewfinder(onCode)
        else if (asked) Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("Camera access is off. You can choose a photo of the code instead, paste the code, or turn the camera on in the phone's settings."), color = Color.White, textAlign = TextAlign.Center)
            Button(::pick) { Text(t("Scan from gallery")) }
            LinkButton({ runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) } }) { Text(t("Open settings")) }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClose, Modifier.background(Shade, CircleShape)) { Icon(Icons.Rounded.Close, t("Close"), tint = Color.White) }
            if (allowed) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(t("Point the camera at the code on the other phone."), Modifier.background(Shade, MaterialTheme.shapes.medium).padding(horizontal = 14.dp, vertical = 8.dp), color = Color.White, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Button(::pick, Modifier.testTag("qr_gallery")) { Icon(Icons.Rounded.PhotoLibrary, null, Modifier.padding(end = 8.dp)); Text(t("Scan from gallery")) }
            }
        }
    }
}

/** Behind white signs, because the picture of the camera can be white too. */
private val Shade = Color.Black.copy(alpha = 0.55f)

@Composable
private fun Viewfinder(onCode: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val worker = remember { Executors.newSingleThreadExecutor() }
    val camera = remember { LifecycleCameraController(context) }
    val reader = remember { QrReader.client() }
    val done by rememberUpdatedState(onCode)
    var works by remember { mutableStateOf<Boolean?>(null) }
    var lit by remember { mutableStateOf(false) }
    DisposableEffect(owner) {
        val main = ContextCompat.getMainExecutor(context)
        var last = ""; var lastAt = 0L
        /** The same wrong code is mentioned once every few seconds and not thirty times. */
        fun found(text: String) { val now = System.currentTimeMillis(); if (text == last && now - lastAt < 4_000) return; last = text; lastAt = now; done(text) }
        camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        camera.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        camera.imageAnalysisResolutionSelector = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(android.util.Size(1_280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
        camera.setImageAnalysisAnalyzer(worker) { image -> look(image, reader) { text -> main.execute { found(text) } } }
        val starting = camera.initializationFuture
        starting.addListener({
            works = runCatching {
                starting.get()
                if (!camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) && camera.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) camera.cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
                camera.hasCamera(camera.cameraSelector)
            }.getOrDefault(false)
        }, main)
        runCatching { camera.bindToLifecycle(owner) }.onFailure { works = false }
        onDispose { camera.clearImageAnalysisAnalyzer(); camera.unbind(); worker.shutdown(); reader.close() }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView({ PreviewView(it).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE; controller = camera } }, Modifier.fillMaxSize())
        when (works) {
            null -> CircularProgressIndicator(color = Color.White)
            false -> Text(t("The camera did not open. Choose a photo instead."), Modifier.padding(32.dp), color = Color.White, textAlign = TextAlign.Center)
            true -> Box(Modifier.size(250.dp).border(3.dp, Color.White, MaterialTheme.shapes.large))
        }
        if (works == true) Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp)) { IconButton({ lit = !lit; camera.enableTorch(lit) }, Modifier.background(Shade, CircleShape)) { Icon(if (lit) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, if (lit) t("Turn the light off") else t("Turn the light on"), tint = Color.White) } }
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun look(image: ImageProxy, reader: com.google.mlkit.vision.barcode.BarcodeScanner, found: (String) -> Unit) {
    val picture = image.image ?: return image.close()
    reader.process(InputImage.fromMediaImage(picture, image.imageInfo.rotationDegrees)).addOnSuccessListener { l -> l.firstNotNullOfOrNull { it.rawValue }?.let(found) }.addOnCompleteListener { image.close() }
}
