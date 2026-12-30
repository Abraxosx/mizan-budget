package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.draw.alpha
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
import app.mizan.budget.data.FinanceState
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
import app.mizan.budget.ui.fmt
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

/** Draws and reads the codes on loyalty and gift cards. */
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

/** Loyalty and gift cards without the plastic. */
@Composable
fun CardsScreen(finance: FinanceState, vm: WealthViewModel, open: Long? = null, onBack: () -> Unit) {
    val f = fmt
    val cards by vm.cards.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<LoyaltyCardEntity?>(null) }
    var shown by rememberSaveable { mutableStateOf(open) }
    val today = finance.today
    val fresh = LoyaltyCardEntity(name = "", code = "", format = "CODE_128", color = ChartPalette[(cards?.size ?: 0) % ChartPalette.size].toArgb(), note = "", createdAt = 0, currency = finance.settings.baseCurrency)
    Screen(t("Loyalty & gift cards"), onBack, help = HelpPage.CARDS, add = AddAction("Add a card", "add_card") { editing = fresh }) { inner ->
        ScreenList(inner) {
            val l = cards ?: return@ScreenList
            if (l.isEmpty()) { item(key = "none") { EmptyState(Icons.Rounded.CreditCard, t("No cards yet"), t("Keep the barcodes of your loyalty cards here and show them at the till.")) }; return@ScreenList }
            val (old, live) = l.partition { it.archived }
            @Composable fun Tile(c: LoyaltyCardEntity, modifier: Modifier) = app.mizan.budget.ui.ColorCard(Color(c.color), modifier.testTag("card_${c.name}").let { m -> if (c.archived) m.alpha(0.55f) else m }, 0.dp, { shown = c.id }, app.mizan.budget.ui.itemStyle(app.mizan.budget.data.Styled.CARD, c.id)) {
                Column(Modifier.heightIn(min = 112.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    if (c.gift || c.balance != null) Text(f.money(c.balance ?: 0, c.currency.ifEmpty { f.baseCurrency }), style = MaterialTheme.typography.titleSmall)
                    c.points?.let { Text(t("%1 points", f.digits("$it")), style = MaterialTheme.typography.labelLarge) }
                    c.expires?.let { Text(if (it < today) t("Expired on %1", f.date(it)) else t("Until %1", f.date(it)), style = MaterialTheme.typography.labelMedium) } ?: Text(c.code, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
            for ((title, part) in listOf("Loyalty cards" to live.filter { !it.gift }, "Gift cards" to live.filter { it.gift }, "Used up" to old)) {
                if (part.isEmpty()) continue
                item(key = title) { app.mizan.budget.ui.SectionLabel(t(title)) }
                part.chunked(2).forEach { row -> item(key = row[0].id) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { Tile(it, Modifier.weight(1f)) }; if (row.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) } } }
            }
        }
    }
    cards?.firstOrNull { it.id == shown }?.let { c -> CodeSheet(c, vm, today, { shown = null }) { shown = null; editing = c } }
    editing?.let { c -> CardForm(c, vm) { editing = null } }
}

/** White paper and a bright screen, as scanners want it. */
@Composable
internal fun CodeSheet(c: LoyaltyCardEntity, vm: WealthViewModel, today: app.mizan.core.math.CalendarDate, onDismiss: () -> Unit, onEdit: () -> Unit) {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val before = window?.attributes?.screenBrightness
        window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        onDispose { if (before != null) window.attributes = window.attributes.apply { screenBrightness = before } }
    }
    val f = fmt
    val uses by vm.giftUses.collectAsStateWithLifecycle()
    var spent by rememberSaveable { mutableStateOf<Long?>(null) }
    var round by rememberSaveable { mutableStateOf(0) }
    val currency = c.currency.ifEmpty { f.baseCurrency }
    val picture = remember(c) { CardCode.draw(c.code, c.format)?.asImageBitmap() }
    FormSheet(c.name, onDismiss) {
        if (picture != null) Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Color.White).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(picture, c.code, if (CardCode.square(c.format)) Modifier.size(240.dp) else Modifier.fillMaxWidth().height(130.dp), contentScale = if (CardCode.square(c.format)) ContentScale.Fit else ContentScale.FillBounds, filterQuality = FilterQuality.None)
            Text(c.code, Modifier.padding(top = 10.dp).testTag("card_code"), color = Color.Black, style = MaterialTheme.typography.titleMedium)
        } else Text(c.code, style = MaterialTheme.typography.headlineMedium)
        c.points?.let { app.mizan.budget.ui.ListRow(t("%1 points", f.digits("$it"))) }
        c.expires?.let { Hint(if (it < today) t("Expired on %1", f.date(it)) else t("Until %1", f.date(it))) }
        if (c.gift) {
            app.mizan.budget.ui.ListRow(t("Left on the card"), trailing = { Text(f.money(c.balance ?: 0, currency, reveal = true), Modifier.testTag("gift_left"), style = MaterialTheme.typography.titleMedium) })
            if ((c.balance ?: 0) > 0) {
                androidx.compose.runtime.key(round) { app.mizan.budget.ui.AmountBox(spent, { spent = it }, t("Paid with it now"), currency, Modifier.testTag("gift_spend")) }
                OutlinedButton({ vm.spendGift(c, spent!!); spent = null; round++ }, Modifier.fillMaxWidth().testTag("gift_take"), enabled = (spent ?: 0) in 1..(c.balance ?: 0)) { Text(t("Take it off the card")) }
            }
            uses.filter { it.cardId == c.id }.take(12).forEach { u -> app.mizan.budget.ui.ListRow(f.date(u.date), subtitle = u.note.ifBlank { null }, trailing = { Text(f.money(-u.amount, currency)) }) }
        }
        val sides = listOfNotNull(c.front, c.back)
        if (sides.isNotEmpty()) ReceiptPages(sides.mapIndexed { i, n -> app.mizan.core.domain.Receipt(id = i.toLong(), transactionId = null, fileName = n, createdAt = c.createdAt, page = i) })
        if (c.note.isNotBlank()) Hint(c.note)
        LinkButton(onEdit) { Text(t("Edit")) }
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
    var gift by rememberSaveable { mutableStateOf(c.gift) }
    var balance by rememberSaveable { mutableStateOf(c.balance) }
    var points by rememberSaveable { mutableStateOf(c.points?.toString().orEmpty()) }
    var expires by remember { mutableStateOf(c.expires) }
    var front by rememberSaveable { mutableStateOf(c.front) }
    var back by rememberSaveable { mutableStateOf(c.back) }
    val sides = rememberScanner { pages -> vm.cardPhotos(pages) { l -> front = l.getOrNull(0) ?: front; back = l.getOrNull(1) ?: back } }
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
    FormSheet(if (c.id == 0L) t("Add a card") else t("Edit"), onDismiss, t("Save"), name.isNotBlank() && (code.isNotBlank() || front != null) && fits, { vm.saveCard(c.copy(name = name, code = code, format = format, note = note.trim(), color = color, gift = gift, balance = if (gift) balance ?: 0 else null, points = points.toLongOrNull(), expires = expires, front = front, back = back, archived = c.archived && (balance ?: 0) == 0L), onDismiss) }, if (c.id == 0L) null else ({ vm.deleteCard(c.id); onDismiss() })) {
        app.mizan.budget.ui.Segments(listOf(false, true), gift, { if (it) t("Gift card") else t("Loyalty card") }, { if (it) "card_gift" else "card_loyalty" }) { gift = it }
        TextBox(name, { name = it.take(40) }, t("Shop"), Modifier.testTag("card_name"))
        TextBox(code, { code = it.trim().take(200); format = CardCode.guess(code) }, t("Number on the card"), Modifier.testTag("card_number"), error = if (fits) null else t("This cannot be drawn as a barcode."))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) snap() else allow.launch(android.Manifest.permission.CAMERA) }) { Text(t("Scan with the camera")) }
            OutlinedButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(t("From a photo")) }
        }
        if (gift) app.mizan.budget.ui.AmountBox(balance, { balance = it }, t("Left on the card"), c.currency.ifEmpty { fmt.baseCurrency }, Modifier.testTag("card_balance"))
        else TextBox(points, { points = app.mizan.core.parsing.Numerals.normalize(it).filter(Char::isDigit).take(9) }, t("Points (optional)"), Modifier.testTag("card_points"), keyboard = androidx.compose.ui.text.input.KeyboardType.Number)
        app.mizan.budget.ui.DateBox(t("Valid until (optional)"), expires, clearable = true) { expires = it }
        if (expires != null) Hint(t("You are reminded two weeks before."))
        OutlinedButton(sides.camera, Modifier.testTag("card_sides")) { Text(if (front == null) t("Photograph front and back") else if (back == null) t("Front ✓") else t("Front and back ✓")) }
        TextBox(note, { note = it.take(200) }, t("Note (optional)"))
        ColorChoice(ChartPalette.map { it.toArgb() }, color) { color = it }
        app.mizan.budget.ui.look.StyleSection(app.mizan.budget.data.Styled.CARD, c.id, color, name)
    }
}
