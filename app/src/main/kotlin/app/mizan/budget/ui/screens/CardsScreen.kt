package app.mizan.budget.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.LoyaltyCardEntity
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.ChartPalette
import app.mizan.budget.ui.ColorChoice
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.t
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Draws and reads the codes on shop cards. */
object CardCode {
    private val FORMATS = listOf(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.ITF, BarcodeFormat.CODABAR, BarcodeFormat.QR_CODE, BarcodeFormat.PDF_417, BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX)
    fun square(format: String) = format in setOf("QR_CODE", "AZTEC", "DATA_MATRIX")

    /** Null when the text does not suit the format, for example letters in an EAN code. */
    fun draw(code: String, format: String, width: Int = 900): Bitmap? = runCatching {
        val h = if (square(format)) width else width / 3
        val m = MultiFormatWriter().encode(code, BarcodeFormat.valueOf(format), width, h, mapOf(EncodeHintType.MARGIN to if (square(format) || format == "PDF_417") 2 else 12))
        Bitmap.createBitmap(IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }, m.width, m.height, Bitmap.Config.ARGB_8888)
    }.getOrNull()

    /** Thirteen digits with a right check digit are an EAN code. Everything else fits CODE 128. */
    fun guess(code: String): String = if (code.length == 13 && code.all { it in '0'..'9' } && draw(code, "EAN_13", 200) != null) "EAN_13" else "CODE_128"

    fun read(b: Bitmap): Pair<String, String>? {
        for (side in intArrayOf(1_400, 800, 2_200)) {
            val scale = minOf(1f, side.toFloat() / maxOf(b.width, b.height))
            var p = if (scale < 1f) Bitmap.createScaledBitmap(b, (b.width * scale).toInt(), (b.height * scale).toInt(), true) else b
            repeat(2) {
                val pixels = IntArray(p.width * p.height).also { p.getPixels(it, 0, p.width, 0, 0, p.width, p.height) }
                try {
                    val r = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(p.width, p.height, pixels))), mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.POSSIBLE_FORMATS to FORMATS))
                    return r.text to r.barcodeFormat.name
                } catch (_: ReaderException) { }
                p = Bitmap.createBitmap(p, 0, 0, p.width, p.height, android.graphics.Matrix().apply { postRotate(90f) }, true)
            }
            if (scale == 1f) break
        }
        return null
    }
}

/** Shop cards without the plastic. */
@Composable
fun CardsScreen(vm: WealthViewModel, onBack: () -> Unit) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<LoyaltyCardEntity?>(null) }
    var shown by remember { mutableStateOf<LoyaltyCardEntity?>(null) }
    val fresh = LoyaltyCardEntity(name = "", code = "", format = "CODE_128", color = ChartPalette[(cards?.size ?: 0) % ChartPalette.size].toArgb(), note = "", createdAt = 0)
    Screen(t("Shop cards"), onBack, help = HelpPage.CARDS, add = AddAction("Add a card", "add_card") { editing = fresh }) { inner ->
        ScreenList(inner) {
            val l = cards ?: return@ScreenList
            if (l.isEmpty()) { item(key = "none") { EmptyState(Icons.Rounded.CreditCard, t("No cards yet"), t("Keep the barcodes of your loyalty cards here and show them at the till.")) }; return@ScreenList }
            l.chunked(2).forEach { row ->
                item(key = row[0].id) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { c ->
                            Surface({ shown = c }, Modifier.weight(1f), shape = MaterialTheme.shapes.large, color = Color(c.color), contentColor = Color.White) {
                                Column(Modifier.height(112.dp).padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) { Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 2); Text(c.code, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                            }
                        }
                        if (row.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
    shown?.let { c -> CodeSheet(c, { shown = null }) { shown = null; editing = c } }
    editing?.let { c -> CardForm(c, vm) { editing = null } }
}

/** White paper and a bright screen, as scanners want it. */
@Composable
private fun CodeSheet(c: LoyaltyCardEntity, onDismiss: () -> Unit, onEdit: () -> Unit) {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val before = window?.attributes?.screenBrightness
        window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        onDispose { if (before != null) window.attributes = window.attributes.apply { screenBrightness = before } }
    }
    val picture = remember(c) { CardCode.draw(c.code, c.format)?.asImageBitmap() }
    FormSheet(c.name, onDismiss) {
        if (picture != null) Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Color.White).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(picture, c.code, if (CardCode.square(c.format)) Modifier.size(240.dp) else Modifier.fillMaxWidth().height(130.dp), contentScale = if (CardCode.square(c.format)) ContentScale.Fit else ContentScale.FillBounds, filterQuality = FilterQuality.None)
            Text(c.code, Modifier.padding(top = 10.dp).testTag("card_code"), color = Color.Black, style = MaterialTheme.typography.titleMedium)
        } else Text(c.code, style = MaterialTheme.typography.headlineMedium)
        if (c.note.isNotBlank()) Hint(c.note)
        TextButton(onEdit) { Text(t("Edit")) }
    }
}

@Composable
private fun CardForm(c: LoyaltyCardEntity, vm: WealthViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(c.name) }
    var code by rememberSaveable { mutableStateOf(c.code) }
    var format by rememberSaveable { mutableStateOf(c.format) }
    var note by rememberSaveable { mutableStateOf(c.note) }
    var color by rememberSaveable { mutableStateOf(c.color) }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    fun look(uri: Uri) = scope.launch {
        val found = withContext(Dispatchers.Default) { runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) }?.let(CardCode::read) }.getOrNull() }
        withContext(Dispatchers.IO) { File(context.cacheDir, "capture/card.jpg").delete() }
        if (found == null) Messages.show("No barcode was found. Try again closer, or type the number.") else { code = found.first; format = found.second }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) photo?.let(::look) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::look) }
    fun snap() {
        val file = File(File(context.cacheDir, "capture").apply { mkdirs() }, "card.jpg")
        photo = FileProvider.getUriForFile(context, "${context.packageName}.files", file).also { uri -> runCatching { camera.launch(uri) }.onFailure { Messages.show("No camera app was found. Choose a photo from the gallery instead.") } }
    }
    // Android asks for this because the app has a scanner of its own.
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) snap() else Messages.show("Camera access is off. You can choose a photo instead, or turn the camera on in the phone's settings.") }
    val fits = code.isBlank() || CardCode.draw(code.trim(), format, 200) != null
    FormSheet(if (c.id == 0L) t("Add a card") else t("Edit"), onDismiss, t("Save"), name.isNotBlank() && code.isNotBlank() && fits, { vm.saveCard(c.copy(name = name, code = code, format = format, note = note.trim(), color = color), onDismiss) }, if (c.id == 0L) null else ({ vm.deleteCard(c.id); onDismiss() })) {
        TextBox(name, { name = it.take(40) }, t("Shop"), Modifier.testTag("card_name"))
        TextBox(code, { code = it.trim().take(200); format = CardCode.guess(code) }, t("Number on the card"), Modifier.testTag("card_number"), error = if (fits) null else t("This cannot be drawn as a barcode."))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) snap() else allow.launch(android.Manifest.permission.CAMERA) }) { Text(t("Scan with the camera")) }
            OutlinedButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(t("From a photo")) }
        }
        TextBox(note, { note = it.take(200) }, t("Note (optional)"))
        ColorChoice(ChartPalette.map { it.toArgb() }, color) { color = it }
    }
}
