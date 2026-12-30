package app.mizan.budget.ui.look

import app.mizan.budget.ui.LinkButton
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.ThemeMode
import app.mizan.budget.ui.AccentChoices
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.Button
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ColorChoice
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.PLAIN
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.ScreenPadding
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.brush
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.rememberTokens
import app.mizan.budget.ui.t
import app.mizan.budget.ui.toScreenEdges
import app.mizan.core.theme.AppIcon
import app.mizan.core.theme.Appearance
import app.mizan.core.theme.Argb
import app.mizan.core.theme.CardLook
import app.mizan.core.theme.Contrast
import app.mizan.core.theme.CurrencyStyle
import app.mizan.core.theme.FigureSize
import app.mizan.core.theme.Gradient
import app.mizan.core.theme.GradientType
import app.mizan.core.theme.HapticLevel
import app.mizan.core.theme.IconStyle
import app.mizan.core.theme.MoneyPreset
import app.mizan.core.theme.NavStyle
import app.mizan.core.theme.Pairing
import app.mizan.core.theme.RowDensity
import app.mizan.core.theme.ThemeField
import app.mizan.core.theme.ThemeGroup
import app.mizan.core.theme.ThemeTokens
import app.mizan.core.theme.Themes
import kotlin.math.roundToInt

internal fun lookName(x: CardLook) = when (x) { CardLook.TONAL -> "Flat"; CardLook.BORDERED -> "With a border"; CardLook.HAIRLINE -> "Hairline"; CardLook.TINT -> "Soft tint"; CardLook.ELEVATED -> "Raised" }
internal fun fontName(x: String) = when (x) { "inter" -> "Inter"; "jakarta" -> "Plus Jakarta Sans"; "dm" -> "DM Sans"; else -> "Font of the phone" }
private fun modeName(x: ThemeMode) = when (x) { ThemeMode.SYSTEM -> "System"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark"; ThemeMode.OLED -> "OLED"; ThemeMode.TIMED -> "Timed" }

/** Everything about how Mizan looks. The small Home on top changes with every tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceStudio(c: AppSettings, app: AppViewModel, vm: LooksViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt; val a = c.look; val now = rememberTokens(c)
    val own by vm.own.collectAsStateWithLifecycle()
    val every = remember(own) { Themes.all + own }
    fun named(id: String) = every.firstOrNull { it.id == id }
    Column(Modifier.fillMaxSize()) {
        Screen(t("Appearance"), onBack, help = HelpPage.LOOKS) { inner ->
            ScreenList(inner) {
                item(key = "preview") { MiniMizan(now, a) }
                item(key = "mode") { SectionCard {
                    CardTitle(t("Theme"), action = t("All themes"), onAction = { go("themes") })
                    Text(t(now.name), Modifier.padding(bottom = 8.dp).testTag("theme_now"), style = MaterialTheme.typography.bodyLarge)
                    ChoiceChips(ThemeMode.entries.toList(), c.theme, { f.t(modeName(it)) }) { vm.mode(it) }
                    if (c.theme == ThemeMode.SYSTEM) Hint(t("Light: %1. Dark: %2.", t(named(a.light)?.name.orEmpty()), t(named(a.dark)?.name.orEmpty())), Modifier.padding(top = 6.dp))
                    if (c.theme == ThemeMode.TIMED) {
                        VSpace(8.dp)
                        Picker(t("Theme at that time"), every, named(a.timed), { f.t(it.name) }, Modifier.testTag("timed_theme")) { x -> x?.let { vm.set { l -> l.copy(timed = it.id) } } }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val hours = (0..47).map { it * 30 }; fun clock(m: Int) = f.digits("${m / 60}".padStart(2, '0') + ":" + "${m % 60}".padStart(2, '0'))
                            Picker(t("From"), hours, a.from, { clock(it) }, Modifier.weight(1f)) { x -> x?.let { vm.set { l -> l.copy(from = it) } } }
                            Picker(t("Until"), hours, a.until, { clock(it) }, Modifier.weight(1f)) { x -> x?.let { vm.set { l -> l.copy(until = it) } } }
                        }
                    }
                    if (now.id in PLAIN) { VSpace(8.dp); Text(t("Accent"), style = MaterialTheme.typography.titleSmall); ColorChoice(AccentChoices, c.accent) { v -> app.update { it.copy(accent = v) } } }
                } }
                item(key = "studio") { SectionCard { Column(Modifier.testTag("make_theme")) { NavRow(t("Create your own theme"), Icons.Rounded.Palette, t("Every color, gradient and corner")) { go("theme/new") } } } }
                item(key = "cards") { SectionCard {
                    CardTitle(t("Cards and corners")); VSpace(8.dp)
                    ChoiceChips(listOf<CardLook?>(null) + CardLook.entries, a.look, { x -> f.t(if (x == null) "As in the theme" else lookName(x)) }) { v -> vm.set { it.copy(look = v) } }
                    VSpace(6.dp)
                    var r by remember(a.radius, now.radius) { mutableStateOf((if (a.radius > 0) a.radius else if (now.radius > 0) now.radius else 20).toFloat()) }
                    Strand(t("Corners"), r - 8, 20f, MaterialTheme.colorScheme.primary, "${r.roundToInt()}", "look_radius", { vm.set { it.copy(radius = r.roundToInt()) } }) { r = it + 8 }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { Appearance.RADII.forEach { x -> TextButton({ vm.set { it.copy(radius = x) } }, Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) { Text(t(when (x) { 8 -> "Sharp"; 16 -> "Balanced"; 20 -> "Rounded"; else -> "Soft" }), maxLines = 1) } } }
                } }
                item(key = "gradients") { SectionCard {
                    CardTitle(t("Gradients")); VSpace(8.dp)
                    ChoiceChips(listOf(0, 40, 70, 100), listOf(0, 40, 70, 100).minBy { kotlin.math.abs(it - a.gradients) }, { f.t(when (it) { 0 -> "Off"; 40 -> "Subtle"; 70 -> "Balanced"; else -> "Vibrant" }) }) { v -> vm.set { it.copy(gradients = v) } }
                    if (now.glow) SwitchRow(t("Glow behind the top"), a.glow) { v -> vm.set { it.copy(glow = v) } }
                    else if (now.amoled) Hint(t("This theme keeps its pixels off, so there is no glow."), Modifier.padding(top = 6.dp))
                } }
                item(key = "money") { SectionCard {
                    CardTitle(t("Colors of income and expenses")); VSpace(8.dp)
                    ChoiceChips(MoneyPreset.entries.toList(), a.money, { f.t(it.title) }) { v -> vm.set { it.copy(money = v) } }
                } }
                item(key = "type") { SectionCard {
                    CardTitle(t("Font and figures")); VSpace(8.dp)
                    Text(sample(), Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.displaySmall, maxLines = 1)
                    ChoiceChips(Appearance.FONTS, a.font, { f.t(fontName(it)) }) { v -> vm.set { it.copy(font = v) } }
                    VSpace(8.dp)
                    ChoiceChips(FigureSize.entries.toList(), a.figures, { f.t(when (it) { FigureSize.STANDARD -> "Standard"; FigureSize.BOLD -> "Bold"; FigureSize.EXTRA -> "Extra large" }) }) { v -> vm.set { it.copy(figures = v) } }
                    VSpace(8.dp)
                    ChoiceChips(CurrencyStyle.entries.toList(), a.currency, { f.t(when (it) { CurrencyStyle.SMALLER -> "Smaller currency"; CurrencyStyle.SAME -> "Same size"; CurrencyStyle.CODE -> "Code, such as USD" }) }) { v -> vm.set { it.copy(currency = v) } }
                } }
                item(key = "nav") { SectionCard {
                    CardTitle(t("Bottom bar and icons")); VSpace(4.dp)
                    Box(Modifier.testTag("open_bottombar")) { NavRow(t("Customize bottom bar"), Icons.Rounded.ViewWeek, t("Put any page or tool beside the +"), 0xFF4A6FA5) { go("bottombar") } }
                    VSpace(8.dp)
                    ChoiceChips(NavStyle.entries.toList(), a.nav, { f.t(when (it) { NavStyle.DOCKED -> "Solid"; NavStyle.PILL -> "Floating"; NavStyle.ICONS -> "Only icons" }) }) { v -> vm.set { it.copy(nav = v) } }
                    VSpace(8.dp)
                    ChoiceChips(IconStyle.entries.toList(), a.icons, { f.t(when (it) { IconStyle.FILLED -> "Filled"; IconStyle.OUTLINED -> "Outlined"; IconStyle.TWO_TONE -> "Two tones" }) }) { v -> vm.set { it.copy(icons = v) } }
                } }
                item(key = "density") { SectionCard {
                    CardTitle(t("Spacing")); VSpace(8.dp)
                    val dense = if (a.density != RowDensity.COMFORTABLE) a.density else if (c.compact) RowDensity.COMPACT else RowDensity.COMFORTABLE
                    ChoiceChips(RowDensity.entries.toList(), dense, { f.t(when (it) { RowDensity.COMFORTABLE -> "Comfortable"; RowDensity.COMPACT -> "Compact"; RowDensity.ULTRA -> "Very compact" }) }) { v -> app.update { it.copy(compact = v != RowDensity.COMFORTABLE, look = it.look.copy(density = v)) } }
                } }
                item(key = "motion") { SectionCard {
                    CardTitle(t("Movement and touch"))
                    SwitchRow(t("Animations"), a.motion, t("Off is a calm screen without movement")) { v -> vm.set { it.copy(motion = v) } }
                    SwitchRow(t("Rolling figures"), a.rolling && a.motion) { v -> vm.set { it.copy(rolling = v) } }
                    Text(t("Vibration"), Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.titleSmall)
                    ChoiceChips(HapticLevel.entries.toList(), a.haptics, { f.t(when (it) { HapticLevel.OFF -> "Off"; HapticLevel.LIGHT -> "Light touch"; HapticLevel.STRONG -> "Strong" }) }) { v -> vm.set { it.copy(haptics = v) } }
                    SwitchRow(t("Celebrate no-spend days"), c.streaks) { v -> app.update { it.copy(streaks = v) } }
                } }
                item(key = "icon") { SectionCard {
                    CardTitle(t("App icon")); VSpace(8.dp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), maxItemsInEachRow = 3) { AppIcon.entries.forEach { x -> IconChoice(x, x == a.icon) { vm.icon(x) } } }
                } }
            }
        }
    }
}

@Composable
private fun IconChoice(x: AppIcon, chosen: Boolean, onClick: () -> Unit) {
    val (g, ink, name) = remember(x) { iconLook(x) }
    Column(Modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.RadioButton, onClick = onClick).padding(6.dp).testTag("icon_${x.name}"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.medium).background(g), contentAlignment = Alignment.Center) { Icon(androidx.compose.ui.res.painterResource(app.mizan.budget.R.drawable.ic_launcher_foreground), null, Modifier.size(84.dp), tint = if (x == AppIcon.EMERALD) Color.Unspecified else ink) }
        Text(t(name), style = MaterialTheme.typography.labelMedium, color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

private fun iconLook(x: AppIcon) = when (x) {
    AppIcon.EMERALD -> Triple(Gradient(listOf(0xFF0F766E.toInt(), 0xFF0F766E.toInt())).brush(), Color.White, "Emerald")
    AppIcon.OLED_GOLD -> Triple(Gradient(listOf(0xFF000000.toInt(), 0xFF14110A.toInt())).brush(), Color(0xFFE6C17A), "OLED gold")
    AppIcon.PHANTOM -> Triple(Gradient(listOf(0xFF000000.toInt(), 0xFF000000.toInt())).brush(), Color(0xFFE6EAEE), "Phantom")
    AppIcon.AURORA -> Triple(Gradient(listOf(0xFF0B8F6B.toInt(), 0xFF0C7C9E.toInt(), 0xFF5B3FB8.toInt())).brush(), Color.White, "Aurora")
    AppIcon.LIGHT -> Triple(Gradient(listOf(0xFFF8F9FA.toInt(), 0xFFE9EFED.toInt())).brush(), Color(0xFF0F766E), "Light")
    AppIcon.ROSE -> Triple(Gradient(listOf(0xFF9C4B5E.toInt(), 0xFF86692F.toInt())).brush(), Color(0xFFFFF1EC), "Rose dusk")
}

/** All looks in their collections. A tap puts one on, holding nothing back: the page itself changes with it. */
@Composable
fun ThemesScreen(c: AppSettings, vm: LooksViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val own by vm.own.collectAsStateWithLifecycle()
    val now = rememberTokens(c); val system = isSystemInDarkTheme()
    var adding by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ThemeTokens?>(null) }
    val context = LocalContext.current
    Screen(t("Themes"), onBack, help = HelpPage.LOOKS, actions = { IconButton({ adding = true }, Modifier.testTag("import_theme")) { Icon(Icons.Rounded.ContentPaste, t("Add a theme by its code")) } }) { inner ->
        ScreenList(inner) {
            item(key = "now") { SectionCard {
                Text(t(now.name), style = MaterialTheme.typography.titleMedium)
                val mine = own.firstOrNull { it.id == now.id }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    LinkButton({ go("theme/${now.id}") }, Modifier.testTag("customize_theme")) { Icon(if (mine != null) Icons.Rounded.Edit else Icons.Rounded.ContentCopy, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(if (mine != null) t("Edit") else t("Duplicate and customize")) }
                    IconButton({ share(context, vm.code(now)) }, Modifier.testTag("share_theme")) { Icon(Icons.Rounded.Share, t("Share the theme")) }
                    if (mine != null) IconButton({ deleting = mine }, Modifier.testTag("delete_theme")) { Icon(Icons.Rounded.Delete, t("Delete")) }
                }
            } }
            item(key = "own") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(t(ThemeGroup.CUSTOM.title))
                    LazyRow(Modifier.toScreenEdges().fillMaxWidth(), contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        item(key = "new") {
                            Column(Modifier.size(132.dp, 104.dp).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(role = Role.Button) { go("theme/new") }.testTag("new_theme"), Arrangement.Center, Alignment.CenterHorizontally) { Icon(Icons.Rounded.Add, null); Text(t("Create"), style = MaterialTheme.typography.labelLarge) }
                        }
                        items(own, { it.id }) { x -> ThemeTile(x, x.id == now.id) { vm.use(x, system) } }
                    }
                }
            }
            ThemeGroup.entries.filter { it != ThemeGroup.CUSTOM }.forEach { g ->
                item(key = g.name, contentType = "group") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionLabel(t(g.title))
                        LazyRow(Modifier.toScreenEdges().fillMaxWidth().testTag("themes_${g.name}"), contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(Themes.all.filter { it.group == g }, { it.id }) { x -> ThemeTile(x, x.id == now.id) { vm.use(x, system) } }
                        }
                    }
                }
            }
        }
    }
    if (adding) ImportTheme(vm) { adding = false }
    deleting?.let { x -> ConfirmDialog(t("Delete this theme?"), x.name, t("Delete"), { deleting = null }, danger = true) { vm.delete(x) } }
}

@Composable
private fun ImportTheme(vm: LooksViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var code by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { clipboard(context)?.takeIf { "\"mizan\"" in it }?.let { code = it } }
    FormSheet(t("Add a theme by its code"), onDismiss, t("Add"), code.isNotBlank(), { vm.import(code, onDismiss) }) {
        TextBox(code, { code = it.take(8_000) }, t("Theme code"), Modifier.heightIn(max = 220.dp).testTag("theme_code"), singleLine = false)
        OutlinedButton({ clipboard(context)?.let { code = it.take(8_000) } }) { Icon(Icons.Rounded.ContentPaste, null, Modifier.padding(end = 8.dp).size(18.dp)); Text(t("Paste")) }
    }
}

private fun clipboard(c: Context): String? = c.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(c)?.toString()
private fun share(c: Context, code: String) { runCatching { c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code), null)) } }

/** Where a theme is made: the preview stays in sight on top, everything that can be changed scrolls below. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeStudio(id: String, c: AppSettings, vm: LooksViewModel, onBack: () -> Unit) {
    val f = fmt; val system = isSystemInDarkTheme(); val context = LocalContext.current
    val draft by vm.draft.collectAsStateWithLifecycle()
    val now = rememberTokens(c)
    LaunchedEffect(id) { if (vm.draft.value == null) if (id == "new") vm.open(Themes.blank(now.dark, now.amoled)) else if (id == now.id && Themes.of(id) != null) vm.open(now) else vm.openById(id) }
    var part by rememberSaveable { mutableStateOf(ThemeField.Part.CANVAS) }
    var field by rememberSaveable { mutableStateOf<ThemeField?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val d = draft ?: return
    val x = d.tokens
    fun leave() { if (d.changed) leaving = true else { vm.close(); onBack() } }
    BackHandler { leave() }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::fromPhoto) }
    Screen(
        t("Your theme"), ::leave, help = HelpPage.LOOKS,
        actions = {
            IconButton(vm::undo, Modifier.testTag("theme_undo"), enabled = d.undo) { Icon(Icons.AutoMirrored.Rounded.Undo, t("Undo")) }
            IconButton(vm::redo, Modifier.testTag("theme_redo"), enabled = d.redo) { Icon(Icons.AutoMirrored.Rounded.Redo, t("Redo")) }
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()).navigationBarsPadding()) {
            Box(Modifier.weight(0.45f).padding(horizontal = ScreenPadding).verticalScroll(rememberScrollState())) { MiniMizan(x, c.look) }
            // A warning stays in sight, wherever the list below was scrolled to.
            Box(Modifier.padding(horizontal = ScreenPadding).padding(vertical = 8.dp)) { Readable(x) { vm.change { it.readable() } } }
            LazyColumn(Modifier.weight(0.55f).testTag("studio_list"), contentPadding = PaddingValues(ScreenPadding, 10.dp, ScreenPadding, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "start") { SectionCard {
                    CardTitle(t("Start from")); VSpace(6.dp)
                    ChoiceChips(listOf(0, 1, 2), if (x.amoled) 2 else if (x.dark) 1 else 0, { f.t(when (it) { 0 -> "Light"; 1 -> "Dark"; else -> "OLED black" }) }) { k -> vm.change { Themes.blank(k > 0, k == 2).copy(id = it.id, name = it.name) } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Picker(t("Copy of a theme"), Themes.all, null, { f.t(it.name) }, Modifier.weight(1f)) { b -> b?.let { vm.change { o -> b.copy(id = o.id, name = o.name, group = ThemeGroup.CUSTOM, dynamic = false) } } }
                    }
                    OutlinedButton({ photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth().padding(top = 6.dp).testTag("theme_photo")) { Icon(Icons.Rounded.Wallpaper, null, Modifier.padding(end = 8.dp).size(18.dp)); Text(t("Colors from a photo")) }
                } }
                item(key = "parts") { ChoiceChips(ThemeField.Part.entries.toList(), part, { f.t(it.title) }) { part = it } }
                item(key = "colors") { SectionCard {
                    ThemeField.entries.filter { it.part == part }.forEach { y -> ListRow(t(y.title), Modifier.testTag("field_${y.key}"), subtitle = Argb.hex(y.get(x)), onClick = { field = y }, trailing = { Swatch(Color(y.get(x))) }) }
                    when (part) {
                        ThemeField.Part.CANVAS -> {
                            SwitchRow(t("Pure black, pixels off"), x.background == Argb.BLACK) { on -> vm.change { if (on) it.withPage(Argb.BLACK).copy(topBar = Argb.BLACK, navBar = Argb.BLACK, canvas = null, glow = false).readable() else Themes.blank(true).let { b -> it.copy(background = b.background, topBar = b.topBar, navBar = b.navBar) } } }
                            SwitchRow(t("Glow behind the top"), x.glow, enabled = !x.amoled) { on -> vm.change { it.copy(glow = on) } }
                        }
                        ThemeField.Part.CARDS -> {
                            Text(t("Kind of card"), style = MaterialTheme.typography.titleSmall); ChoiceChips(CardLook.entries.toList(), x.look, { f.t(lookName(it)) }) { v -> vm.change { it.copy(look = v) } }
                            Strand(t("Line width"), x.lineWidth.toFloat(), 20f, Color(x.primary), "${x.lineWidth / 10}.${x.lineWidth % 10}", "line_width", vm::release) { v -> vm.change("width") { it.copy(lineWidth = v.roundToInt()) } }
                            Strand(t("Line strength"), x.lineAlpha.toFloat(), 100f, Color(x.primary), "${x.lineAlpha}%", "line_alpha", vm::release) { v -> vm.change("alpha") { it.copy(lineAlpha = v.roundToInt()) } }
                            Strand(t("Corners"), (if (x.radius == 0) 20 else x.radius) - 8f, 20f, Color(x.primary), "${if (x.radius == 0) 20 else x.radius}", "studio_radius", vm::release) { v -> vm.change("radius") { it.copy(radius = v.roundToInt() + 8) } }
                            Strand(t("Space inside"), (if (x.padding == 0) 16 else x.padding) - 8f, 16f, Color(x.primary), "${if (x.padding == 0) 16 else x.padding}", "studio_padding", vm::release) { v -> vm.change("padding") { it.copy(padding = v.roundToInt() + 8) } }
                        }
                        ThemeField.Part.TEXT -> {
                            SwitchRow(t("Pick white or dark text on buttons by itself"), x.autoInk) { on -> vm.change { it.copy(autoInk = on) } }
                            Text(t("Font"), style = MaterialTheme.typography.titleSmall); ChoiceChips(listOf("") + Appearance.FONTS, x.font, { f.t(if (it.isEmpty()) "As in the settings" else fontName(it)) }) { v -> vm.change { it.copy(font = v) } }
                        }
                        ThemeField.Part.CHARTS -> ChartColors(x, vm)
                        else -> Unit
                    }
                } }
                if (part == ThemeField.Part.CANVAS) item(key = "g_canvas") { GradientEditor(t("Gradient of the page"), x.canvas, listOf(x.background, Argb.mix(x.background, x.primary, 0.2)), "canvas", vm, enabled = !x.amoled) { g -> { it.copy(canvas = g) } } }
                if (part == ThemeField.Part.ACCENTS) {
                    item(key = "g_hero") { GradientEditor(t("Gradient of the big card"), x.hero, x.hero.colors, "hero", vm, always = true) { g -> { it.copy(hero = g ?: it.hero) } } }
                    item(key = "g_action") { GradientEditor(t("Gradient of the buttons"), x.action, listOf(x.button, x.secondary), "action", vm) { g -> { it.copy(action = g) } } }
                    item(key = "g_progress") { GradientEditor(t("Gradient of the bars"), x.progress, listOf(x.primary, x.secondary), "progress", vm) { g -> { it.copy(progress = g) } } }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ share(context, vm.code(x)) }) { Icon(Icons.Rounded.Share, t("Share the theme")) }
                IconButton({ context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Mizan", vm.code(x))); Messages.show("Theme code copied") }, Modifier.testTag("copy_code")) { Icon(Icons.Rounded.ContentCopy, t("Copy the theme code")) }
                Button({ naming = true }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("save_theme")) { Text(t("Save and use")) }
            }
        }
    }
    field?.let { y -> ColorSheet(t(y.title), y.get(x), { field = null }, against = when (y) { ThemeField.TEXT, ThemeField.MUTED, ThemeField.PRIMARY, ThemeField.INCOME, ThemeField.EXPENSE, ThemeField.SAVINGS, ThemeField.WARNING, ThemeField.OVER, ThemeField.TRANSFER -> x.card; ThemeField.ON_BUTTON -> x.button; ThemeField.ON_FAB -> x.fab; ThemeField.BACKGROUND, ThemeField.CARD, ThemeField.RAISED, ThemeField.SHEET -> x.text; else -> null }) { v ->
        vm.change { val out = y.set(it, v); if (y == ThemeField.BUTTON && it.autoInk) out.copy(onButton = Contrast.ink(listOf(v))) else if (y == ThemeField.FAB && it.autoInk) out.copy(onFab = Contrast.ink(listOf(v))) else out }
    } }
    if (naming) {
        var name by rememberSaveable { mutableStateOf(if (Themes.of(x.id) == null) x.name else f.t(x.name) + " 2") }
        FormSheet(t("Name of the theme"), { naming = false }, t("Save and use"), name.isNotBlank(), { vm.change { it.copy(name = name.trim()) }; vm.save(system) { naming = false; vm.close(); onBack() } }) {
            TextBox(name, { name = it.take(40) }, t("Name"), Modifier.testTag("theme_name"))
            Readable(x) { vm.change { it.readable() } }
        }
    }
    if (leaving) ConfirmDialog(t("Leave without saving?"), t("The changes to this theme are lost."), t("Leave"), { leaving = false }, danger = true) { vm.close(); onBack() }
}

/** Says whether everything can be read, and repairs it with one tap. */
@Composable
private fun Readable(x: ThemeTokens, onFix: () -> Unit) {
    val hard = remember(x) { x.hardToRead() }
    if (hard.isEmpty()) return Hint(t("Everything on this theme is easy to read."), Modifier.testTag("readable"))
    SectionCard(color = MaterialTheme.colorScheme.errorContainer) {
        val worst = hard.minBy { it.ratio }
        Text(t("Hard to read: %1", names(hard).map { t(it) }.joinToString()), Modifier.testTag("hard_to_read"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        ContrastLine(worst.color, worst.paper, worst.needed)
        LinkButton(onFix, Modifier.testTag("fix_contrast")) { Icon(Icons.Rounded.AutoFixHigh, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(t("Fix the contrast")) }
    }
}

private fun names(l: List<Pairing>): List<String> = l.mapNotNull { p -> ThemeField.entries.firstOrNull { it.key == when (p.ink) { "navActive" -> "navOn"; else -> p.ink } }?.title }.distinct().take(4)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartColors(x: ThemeTokens, vm: LooksViewModel) {
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    Text(t("Colors of the charts"), Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { x.chart.forEachIndexed { i, c -> Box(Modifier.size(44.dp).clickable(role = Role.Button) { open = i }.testTag("chart_$i"), contentAlignment = Alignment.Center) { Swatch(Color(c)) } } }
    open?.let { i -> x.chart.getOrNull(i)?.let { c -> ColorSheet(t("Color %1", fmt.digits("${i + 1}")), c, { open = null }) { v -> vm.change { it.copy(chart = it.chart.toMutableList().also { l -> l[i] = v }) } } } }
}

/** Two or three colours, a direction, where each one stands, and how strong it is. */
@Composable
private fun GradientEditor(title: String, g: Gradient?, start: List<Int>, key: String, vm: LooksViewModel, always: Boolean = false, enabled: Boolean = true, put: (Gradient?) -> (ThemeTokens) -> ThemeTokens) {
    val f = fmt
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    fun set(grip: String? = null, x: Gradient?) = vm.change(grip?.let { key + it }, put(x))
    SectionCard {
        if (always) CardTitle(title) else SwitchRow(title, g != null, enabled = enabled) { on -> set(x = if (on) Gradient(start.take(3)) else null) }
        val x = g ?: return@SectionCard
        val shown = remember(x) { x.brush() }
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(MaterialTheme.shapes.medium).background(shown))
        Row(verticalAlignment = Alignment.CenterVertically) {
            x.colors.forEachIndexed { i, c -> Box(Modifier.size(48.dp).clickable(role = Role.Button) { open = i }.testTag("${key}_color_$i"), contentAlignment = Alignment.Center) { Swatch(Color(c)) } }
            if (x.colors.size < 3) LinkButton({ val l = listOf(x.colors[0], Argb.mix(x.colors[0], x.colors[1], 0.5), x.colors[1]); set(x = x.copy(colors = l, stops = Gradient.even(3))) }, Modifier.padding(start = 12.dp).testTag("${key}_third")) { Text(t("Third color")) }
            else LinkButton({ set(x = x.copy(colors = listOf(x.colors.first(), x.colors.last()), stops = Gradient.even(2))) }, Modifier.padding(start = 12.dp)) { Text(t("Only two")) }
        }
        ChoiceChips(GradientType.entries.toList(), x.type, { f.t(when (it) { GradientType.LINEAR -> "Straight"; GradientType.RADIAL -> "Round"; GradientType.SWEEP -> "Around" }) }) { v -> set(x = x.copy(type = v)) }
        if (x.type == GradientType.LINEAR) Strand(t("Angle"), x.angle.toFloat(), 360f, MaterialTheme.colorScheme.primary, "${x.angle}°", "${key}_angle", vm::release) { v -> set("angle", x.copy(angle = v.roundToInt())) }
        if (x.colors.size == 3) Strand(t("Middle"), x.stops[1].toFloat(), 100f, MaterialTheme.colorScheme.primary, "${x.stops[1]}%", "${key}_stop", vm::release) { v -> set("stop", x.copy(stops = listOf(0, v.roundToInt(), 100))) }
        Strand(t("Strength"), x.strength.toFloat(), 100f, MaterialTheme.colorScheme.primary, "${x.strength}%", "${key}_strength", vm::release) { v -> set("strength", x.copy(strength = v.roundToInt())) }
        open?.let { i -> x.colors.getOrNull(i)?.let { c -> ColorSheet(t("Color %1", f.digits("${i + 1}")), c, { open = null }) { v -> set(x = x.copy(colors = x.colors.toMutableList().also { l -> l[i] = v })) } } }
    }
}
