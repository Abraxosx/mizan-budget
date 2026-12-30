package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Verified
import app.mizan.budget.ui.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.scan.ReceiptScannerManager
import app.mizan.budget.scan.ScanPage
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AppLock
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.budget.vault.IdDocument
import app.mizan.budget.vault.IdKind
import app.mizan.budget.vault.IdVault
import app.mizan.budget.vault.LockedPdf
import app.mizan.core.math.CalendarDate
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** Documents. Nothing is read from the database before [unlocked], and leaving the page locks it again. */
class VaultViewModel(private val context: Context, private val vault: IdVault, private val scanner: ReceiptScannerManager, private val lock: AppLock) : MizanViewModel() {
    val documents: StateFlow<List<IdDocument>?> = (vault.documents() as kotlinx.coroutines.flow.Flow<List<IdDocument>?>).keep(null)
    private val open = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = open
    private var errand = false
    private val working = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = working

    fun unlock() { open.value = true }
    fun close() { open.value = false }
    /** The scanner and the share sheet belong to the visit; anything else that covers the page ends it. */
    fun covered() { if (!errand) close() }
    fun back() { errand = false }
    fun onErrand() { errand = true; lock.expectReturn() }

    fun save(d: IdDocument, done: () -> Unit) = work(done) { vault.save(d) }
    fun delete(d: IdDocument, done: () -> Unit) = work(done) { vault.delete(d.id); Messages.show("Deleted", undo = { vault.save(d.copy(id = 0)) }) }

    /** A scanned side as a flat picture, locked twice. */
    fun side(pages: List<ScanPage>, done: (List<String>) -> Unit) = work {
        working.value = true
        try {
            val names = pages.take(2).map { vault.keep(scanner.render(it)) }
            scanner.forget(pages)
            withContext(Dispatchers.Main) { done(names) }
        } finally { working.value = false }
    }
    fun picture(name: String): Bitmap? = vault.picture(name)

    /** The chosen papers as one file that asks for [password]. The file goes away the next time the vault is opened. */
    fun pack(l: List<IdDocument>, password: String, title: (IdDocument) -> String, share: (File) -> Unit) = work {
        working.value = true
        try {
            val pages = l.flatMap { d -> listOfNotNull(d.front, d.back).mapNotNull { vault.picture(it, 2_400) }.ifEmpty { listOf(textPicture(listOf(title(d), d.name, d.number, d.authority, d.expires?.toString().orEmpty()).filter { it.isNotBlank() }.joinToString("\n"), false)) } }
            val file = File(File(context.cacheDir, "capture").apply { mkdirs() }, PACK)
            withContext(Dispatchers.IO) {
                file.writeBytes(LockedPdf.write(pages.map { b -> val out = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 85, out); LockedPdf.Page(out.toByteArray(), b.width, b.height) }, password))
            }
            withContext(Dispatchers.Main) { share(file) }
        } finally { working.value = false }
    }
    fun tidy() { File(context.cacheDir, "capture/$PACK").let { if (it.exists() && Clock.now() - it.lastModified() > 10 * 60_000L) it.delete() } }

    private companion object { const val PACK = "mizan-travel-pack.pdf" }
}

private fun look(k: IdKind): ImageVector = when (k) { IdKind.PASSPORT -> Icons.Rounded.Flight; IdKind.LICENSE, IdKind.VEHICLE -> Icons.Rounded.DirectionsCar; IdKind.INSURANCE -> Icons.Rounded.HealthAndSafety; IdKind.WARRANTY -> Icons.Rounded.Verified; IdKind.OTHER -> Icons.Rounded.Description; else -> Icons.Rounded.Badge }

/** "•••• 4821": enough to tell two papers apart, useless over a shoulder. */
internal fun masked(number: String): String = if (number.length <= 4) "••••" else "•••• " + number.takeLast(4)

@Composable
fun VaultScreen(settings: AppSettings, vm: VaultViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val open by vm.unlocked.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.covered() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.back() }
    DisposableEffect(Unit) { vm.tidy(); onDispose { vm.close() } }
    // No screenshots and no picture in the list of recent apps while documents can be on the page.
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val before = (window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE != 0
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!before) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    if (open) Documents(vm, onBack) else VaultGate(settings, onBack, go) { vm.unlock() }
}

/** Fingerprint, face or PIN on every single visit. Without any of them the vault stays shut until a PIN is set. */
@Composable
private fun VaultGate(settings: AppSettings, onBack: () -> Unit, go: (String) -> Unit, onOpen: () -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val lock = koinInject<AppLock>()
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val hasPin = settings.pinHash.isNotEmpty()
    // The lock of the phone itself is as good as a PIN of the app.
    val allowed = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    val phone = remember { BiometricManager.from(context).canAuthenticate(if (hasPin) BiometricManager.Authenticators.BIOMETRIC_STRONG else allowed) == BiometricManager.BIOMETRIC_SUCCESS }
    fun ask() {
        val activity = context as? FragmentActivity ?: return
        BiometricPrompt(activity, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOpen()
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(f.t("Open the IDs Vault")).run { if (hasPin) setNegativeButtonText(f.t("Use PIN")).setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG) else setAllowedAuthenticators(allowed) }.build())
    }
    LaunchedEffect(Unit) { if (phone) ask() }
    Screen(t("IDs Vault"), onBack, help = HelpPage.VAULT) { inner ->
        ScreenList(inner) {
            item(key = "gate") {
                Column(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Rounded.Lock, null, Modifier.heightIn(min = 40.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(t("Your documents are locked"), style = MaterialTheme.typography.titleLarge)
                    Hint(t("Encrypted on this phone before anything is saved. It asks every time."))
                    if (hasPin) {
                        TextBoxHidden(pin, { pin = it.filter(Char::isDigit).take(12); wrong = false }, t("PIN of the app"), wrong)
                        Button({ scope.launch { if (lock.check(pin)) onOpen() else wrong = true; pin = "" } }, Modifier.testTag("vault_open"), enabled = pin.length >= 4) { Text(t("Unlock")) }
                    }
                    if (phone) OutlinedButton({ ask() }, Modifier.testTag("vault_biometric")) { Icon(Icons.Rounded.Fingerprint, null, Modifier.padding(end = 8.dp)); Text(if (hasPin) t("Unlock with fingerprint or face") else t("Unlock with the lock of the phone")) }
                    if (!hasPin && !phone) { Text(t("Set a PIN first. Without one anybody holding the phone could read your documents."), style = MaterialTheme.typography.bodyMedium); Button({ go("security") }, Modifier.testTag("vault_set_pin")) { Text(t("Set a PIN")) } }
                }
            }
        }
    }
}

@Composable
private fun TextBoxHidden(value: String, onChange: (String) -> Unit, label: String, wrong: Boolean) = androidx.compose.material3.OutlinedTextField(
    value, onChange, Modifier.testTag("vault_pin"), label = { Text(label) }, singleLine = true, isError = wrong, supportingText = if (wrong) ({ Text(t("Wrong PIN")) }) else null, visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
)

@Composable
private fun Documents(vm: VaultViewModel, onBack: () -> Unit) {
    val f = fmt
    val context = LocalContext.current
    val all by vm.documents.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<IdDocument?>(null) }
    var shown by rememberSaveable { mutableStateOf<Long?>(null) }
    var packing by rememberSaveable { mutableStateOf(false) }
    val chosen = remember { mutableStateListOf<Long>() }
    val today = Clock.today()
    fun title(d: IdDocument) = d.title.ifBlank { f.t(d.kind.title) }
    Screen(t("IDs Vault"), onBack, help = HelpPage.VAULT, add = AddAction("Add a document", "add_document") { editing = IdDocument(kind = IdKind.PASSPORT) }, actions = {
        if (all.orEmpty().isNotEmpty()) IconButton({ packing = true }, Modifier.testTag("travel_pack")) { Icon(Icons.Rounded.Luggage, t("Travel pack")) }
    }) { inner ->
        ScreenList(inner) {
            val l = all ?: return@ScreenList
            if (l.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Badge, t("No documents yet"), t("Passport, ID card, license, insurance: scan both sides, and be reminded before they run out.")) }
            l.forEach { d ->
                item(key = d.id) {
                    SectionCard(onClick = { shown = d.id }) {
                        ListRow(title(d), Modifier.testTag("doc_${d.kind.name}"), subtitle = listOf(d.name, if (d.number.isBlank()) "" else masked(d.number)).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { null }, leading = { IconTile(look(d.kind), 0xFF7A6BC4) })
                        ExpiryText(d.expires, today)
                    }
                }
            }
        }
    }
    all?.firstOrNull { it.id == shown }?.let { d -> DocumentSheet(d, title(d), vm, { shown = null }) { shown = null; editing = d } }
    editing?.let { d -> androidx.compose.runtime.key(d.id) { DocumentForm(d, vm, busy) { editing = null } } }
    if (packing) {
        var password by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Travel pack"), { packing = false }, t("Make the PDF"), chosen.isNotEmpty() && password.length >= 6 && !busy, {
            vm.pack(all.orEmpty().filter { it.id in chosen }, password, ::title) { file ->
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                vm.onErrand()
                runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), f.t("Travel pack"))) }.onFailure { Messages.show("No app was found that can take this file.") }
                packing = false
            }
        }) {
            Hint(t("The papers you choose go into one PDF that only opens with your password. Give the password in another message than the file."))
            all.orEmpty().forEach { d ->
                Row(Modifier.fillMaxWidth().clickable { if (!chosen.remove(d.id)) chosen += d.id }.heightIn(min = 48.dp).testTag("pack_${d.kind.name}"), verticalAlignment = Alignment.CenterVertically) { Checkbox(d.id in chosen, { if (!chosen.remove(d.id)) chosen += d.id }); Text(title(d), style = MaterialTheme.typography.bodyLarge) }
            }
            TextBox(password, { password = it.take(60) }, t("Password for the file, at least 6 characters"), Modifier.testTag("pack_password"))
        }
    }
}

@Composable
private fun ExpiryText(expires: CalendarDate?, today: CalendarDate) {
    val f = fmt
    val d = expires ?: return
    val left = today.daysUntil(d)
    Text(if (left < 0) t("Expired on %1", f.date(d)) else if (left <= 180) t("Valid until %1, %2 days left", f.date(d), f.digits("$left")) else t("Valid until %1", f.date(d)), style = MaterialTheme.typography.bodyMedium, color = if (left < 0) moneyColors.expense else if (left <= 180) moneyColors.warning else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DocumentSheet(d: IdDocument, title: String, vm: VaultViewModel, onDismiss: () -> Unit, onEdit: () -> Unit) {
    val f = fmt
    val context = LocalContext.current
    FormSheet(title, onDismiss) {
        listOfNotNull(d.front, d.back).forEach { VaultPicture(it, vm) }
        if (d.number.isNotBlank()) ListRow(d.number, Modifier.testTag("doc_number"), subtitle = t("Number"), trailing = { IconButton({ copySecret(context, d.number); Messages.show("Number copied") }, Modifier.testTag("copy_number")) { Icon(Icons.Rounded.ContentCopy, t("Copy the number")) } })
        listOf("Name" to d.name, "Issued by" to d.authority, "Issued on" to d.issued?.let(f::date).orEmpty(), "Notes" to d.notes).filter { it.second.isNotBlank() }.forEach { (n, v) -> ListRow(if (n == "Notes") t(v) else v, subtitle = t(n)) }
        ExpiryText(d.expires, Clock.today())
        LinkButton(onEdit, Modifier.testTag("doc_edit")) { Text(t("Edit")) }
    }
}

@Composable
private fun VaultPicture(name: String, vm: VaultViewModel) {
    val b by produceState<Bitmap?>(null, name) { value = withContext(Dispatchers.IO) { vm.picture(name) } }
    b?.let { Image(it.asImageBitmap(), t("Scan of the document"), Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(MaterialTheme.shapes.medium).testTag("doc_picture"), contentScale = ContentScale.Fit) } ?: CircularProgressIndicator()
}

@Composable
private fun DocumentForm(d: IdDocument, vm: VaultViewModel, busy: Boolean, onDismiss: () -> Unit) {
    val f = fmt
    var kind by rememberSaveable { mutableStateOf(d.kind) }
    var title by rememberSaveable { mutableStateOf(d.title) }
    var name by rememberSaveable { mutableStateOf(d.name) }
    var number by rememberSaveable { mutableStateOf(d.number) }
    var authority by rememberSaveable { mutableStateOf(d.authority) }
    var notes by rememberSaveable { mutableStateOf(d.notes) }
    var issued by remember { mutableStateOf(d.issued) }
    var expires by remember { mutableStateOf(d.expires) }
    var front by rememberSaveable { mutableStateOf(d.front) }
    var back by rememberSaveable { mutableStateOf(d.back) }
    var remind by rememberSaveable { mutableStateOf(d.remind) }
    var toBack by rememberSaveable { mutableStateOf(false) }
    val scanner = rememberScanner { pages -> vm.side(pages) { l -> if (toBack) back = l[0] else { front = l[0]; l.getOrNull(1)?.let { back = it } } } }
    FormSheet(if (d.id == 0L) t("Add a document") else t("Edit"), onDismiss, t("Save"), !busy && (number.isNotBlank() || name.isNotBlank() || title.isNotBlank() || front != null), {
        vm.save(d.copy(kind = kind, title = title, name = name, number = number, authority = authority, notes = notes, issued = issued, expires = expires, front = front, back = back, remind = remind), onDismiss)
    }, if (d.id == 0L) null else ({ vm.delete(d, onDismiss) })) {
        ChoiceChips(IdKind.entries, kind, { f.t(it.title) }) { kind = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ toBack = false; vm.onErrand(); scanner.camera() }, Modifier.weight(1f).testTag("scan_front"), enabled = !busy) { Text(if (front == null) t("Scan the front") else t("Front ✓")) }
            OutlinedButton({ toBack = true; vm.onErrand(); scanner.camera() }, Modifier.weight(1f).testTag("scan_back"), enabled = !busy) { Text(if (back == null) t("Scan the back") else t("Back ✓")) }
        }
        LinkButton({ toBack = front != null && back == null; vm.onErrand(); scanner.gallery() }, enabled = !busy) { Text(t("From a photo")) }
        if (busy) CircularProgressIndicator()
        TextBox(title, { title = it.take(60) }, t("Title (optional)"))
        TextBox(name, { name = it.take(80) }, t("Full name"), Modifier.testTag("doc_name"))
        TextBox(number, { number = it.take(60) }, t("Document number"), Modifier.testTag("doc_number_box"))
        DateBox(t("Issued on (optional)"), issued, clearable = true) { issued = it }
        DateBox(t("Valid until (optional)"), expires, clearable = true) { expires = it }
        TextBox(authority, { authority = it.take(80) }, t("Issued by (optional)"))
        if (expires != null) SwitchRow(t("Remind me before it runs out"), remind, t("6 months, 3 months and 30 days before")) { remind = it }
        TextBox(notes, { notes = it.take(500) }, t("Note (optional)"), singleLine = false)
    }
}
