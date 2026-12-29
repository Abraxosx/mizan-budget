package app.mizan.budget.ui.look

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.theme.Argb
import app.mizan.core.theme.Contrast
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A colour by wheel, by sliders, by its number, or taken out of a photo. */
@Composable
fun ColorSheet(title: String, first: Int, onDismiss: () -> Unit, against: Int? = null, onPick: (Int) -> Unit) {
    val f = fmt
    var color by rememberSaveable { mutableStateOf(Argb.solid(if (first == 0) 0xFF0F766E.toInt() else first)) }
    // Black and grey have no hue. The one that was chosen last is kept, or the wheel would jump to red.
    var hue by rememberSaveable { mutableStateOf(Argb.hsl(color).first) }
    var sat by rememberSaveable { mutableStateOf(Argb.hsl(color).second) }
    var light by rememberSaveable { mutableStateOf(Argb.hsl(color).third) }
    var hex by rememberSaveable { mutableStateOf(Argb.hex(color)) }
    var rgb by rememberSaveable { mutableStateOf(false) }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    fun hsl(h: Double, s: Double, l: Double) { hue = h; sat = s; light = l; color = Argb.ofHsl(h, s, l); hex = Argb.hex(color) }
    fun take(c: Int, typed: Boolean = false) { color = Argb.solid(c); Argb.hsl(color).let { (h, s, l) -> if (s > 0.01) hue = h; sat = s; light = l }; if (!typed) hex = Argb.hex(color) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { u -> photo = u } }
    FormSheet(title, onDismiss, t("Use this color"), Argb.parse(hex) != null, { onPick(color); onDismiss() }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.medium).background(Color(color)).testTag("color_now"), contentAlignment = Alignment.Center) { Text("Aa", color = Color(Contrast.ink(listOf(color))), style = MaterialTheme.typography.titleMedium) }
            TextBox(hex, { v -> hex = v.take(9); Argb.parse(v)?.let { take(it, typed = true) } }, t("Number of the color"), Modifier.weight(1f).testTag("color_hex"), error = if (Argb.parse(hex) == null) t("Like #0F766E") else null)
            OutlinedButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.testTag("color_photo")) { Icon(Icons.Rounded.Colorize, t("Take it from a photo")) }
        }
        photo?.let { u -> PhotoDropper(u) { take(it) } } ?: Wheel(hue, sat, light) { h, s -> hsl(h, s, light) }
        ChoiceChips(listOf(false, true), rgb, { f.t(if (it) "Red, green, blue" else "Hue, strength, light") }) { rgb = it }
        if (rgb) {
            Strand(t("Red"), Argb.red(color).toFloat(), 255f, Color(0xFFD14343), "${Argb.red(color)}") { take(Argb.rgb(it.roundToInt(), Argb.green(color), Argb.blue(color))) }
            Strand(t("Green"), Argb.green(color).toFloat(), 255f, Color(0xFF2E9E5B), "${Argb.green(color)}") { take(Argb.rgb(Argb.red(color), it.roundToInt(), Argb.blue(color))) }
            Strand(t("Blue"), Argb.blue(color).toFloat(), 255f, Color(0xFF3B74D6), "${Argb.blue(color)}") { take(Argb.rgb(Argb.red(color), Argb.green(color), it.roundToInt())) }
        } else {
            Strand(t("Hue"), hue.toFloat(), 360f, Color(Argb.ofHsl(hue, 0.8, 0.5)), "${hue.roundToInt()}°") { hsl(it.toDouble().coerceAtMost(359.9), sat, light) }
            Strand(t("Strength"), sat.toFloat() * 100, 100f, Color(color), "${(sat * 100).roundToInt()}%") { hsl(hue, it / 100.0, light) }
            Strand(t("Light"), light.toFloat() * 100, 100f, Color(color), "${(light * 100).roundToInt()}%", "color_light") { hsl(hue, sat, it / 100.0) }
        }
        if (against != null) ContrastLine(color, against)
    }
}

@Composable
internal fun ContrastLine(ink: Int, paper: Int, needed: Double = Contrast.AA) {
    val r = Argb.contrast(ink, paper)
    val text = fmt.digits("${(r * 10).toInt() / 10.0}")
    Hint(if (r >= needed) t("Easy to read: contrast %1 to 1", text) else t("Hard to read: contrast %1 to 1, at least %2 is good", text, fmt.digits("$needed")), Modifier.testTag("contrast"))
}

@Composable
internal fun Strand(name: String, value: Float, most: Float, color: Color, shown: String, tag: String = "", onStop: () -> Unit = {}, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(name, Modifier.widthIn(min = 64.dp), style = MaterialTheme.typography.bodyMedium)
        Slider(value.coerceIn(0f, most), onChange, Modifier.weight(1f).semantics { contentDescription = name }.testTag(tag), valueRange = 0f..most, onValueChangeFinished = onStop, colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color))
        Text(fmt.digits(shown), Modifier.widthIn(min = 40.dp), style = MaterialTheme.typography.labelMedium)
    }
}

/** All hues around the edge, fading to grey in the middle. The picture is made once for each size. */
@Composable
private fun Wheel(hue: Double, sat: Double, light: Double, onChange: (Double, Double) -> Unit) {
    val name = t("Color wheel"); val change by rememberUpdatedState(onChange)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.widthIn(max = 220.dp).fillMaxWidth(0.6f).aspectRatio(1f).semantics { contentDescription = name }.testTag("color_wheel")
                .pointerInput(Unit) {
                    fun at(p: Offset) {
                        val c = Offset(size.width / 2f, size.height / 2f); val r = min(size.width, size.height) / 2f
                        change((atan2(p.y - c.y, p.x - c.x) * 180 / PI).mod(360.0), (hypot(p.x - c.x, p.y - c.y) / r).toDouble().coerceIn(0.0, 1.0))
                    }
                    awaitEachGesture { val d = awaitFirstDown(); d.consume(); at(d.position); drag(d.id) { it.consume(); at(it.position) } }
                }
                .drawWithCache {
                    val hues = Brush.sweepGradient(List(25) { Color(Argb.ofHsl(it * 15.0, 1.0, 0.5)) }); val r = size.minDimension / 2
                    val grey = Brush.radialGradient(listOf(Color(0xFF808080), Color(0x00808080)), Offset(size.width / 2, size.height / 2), r)
                    val middle = Offset(size.width / 2, size.height / 2)
                    onDrawBehind {
                        drawCircle(hues, r); drawCircle(grey, r)
                        val a = hue * PI / 180; val p = Offset(center.x + (cos(a) * sat * r).toFloat(), center.y + (sin(a) * sat * r).toFloat())
                        drawCircle(Color.White, 11.dp.toPx(), p); drawCircle(Color(Argb.ofHsl(hue, sat, light)), 9.dp.toPx(), p); drawCircle(Color.Black.copy(alpha = 0.4f), 11.dp.toPx(), p, style = Stroke(1.dp.toPx()))
                    }
                },
        )
    }
}

/** A small copy is enough to find colours in, and it cannot fill the memory. */
internal fun smallPicture(context: android.content.Context, uri: Uri, most: Int): Bitmap? = runCatching {
    if (android.os.Build.VERSION.SDK_INT < 28) {
        val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, size) }
        val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = (maxOf(size.outWidth, size.outHeight) / most).coerceAtLeast(1) }
        return@runCatching context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
    }
    android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
        val part = min(1f, most.toFloat() / maxOf(info.size.width, info.size.height)); d.setTargetSize((info.size.width * part).toInt().coerceAtLeast(1), (info.size.height * part).toInt().coerceAtLeast(1)); d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
    }
}.getOrNull()

/** Whatever is touched on the photo is taken. */
@Composable
private fun PhotoDropper(uri: Uri, onPick: (Int) -> Unit) {
    val context = LocalContext.current; val change by rememberUpdatedState(onPick)
    val b by produceState<Bitmap?>(null, uri) { value = withContext(Dispatchers.IO) { smallPicture(context, uri, 720) } }
    val shown = b ?: return
    Image(
        remember(shown) { shown.asImageBitmap() }, t("Touch the color you want"),
        Modifier.fillMaxWidth().heightIn(max = 260.dp).aspectRatio(shown.width.toFloat() / shown.height, matchHeightConstraintsFirst = shown.height > shown.width).clip(MaterialTheme.shapes.medium).testTag("color_dropper").pointerInput(shown) {
            fun at(p: Offset) = change(shown.getPixel((p.x / size.width * shown.width).toInt().coerceIn(0, shown.width - 1), (p.y / size.height * shown.height).toInt().coerceIn(0, shown.height - 1)))
            awaitEachGesture { val d = awaitFirstDown(); d.consume(); at(d.position); drag(d.id) { it.consume(); at(it.position) } }
        },
        contentScale = ContentScale.FillBounds,
    )
    Hint(t("Touch the color you want"))
}

/** A colour as a round button, with its name. */
@Composable
internal fun Swatch(color: Color, modifier: Modifier = Modifier) = Box(modifier.size(30.dp).clip(CircleShape).background(color).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
