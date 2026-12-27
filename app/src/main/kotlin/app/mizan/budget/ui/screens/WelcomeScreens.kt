package app.mizan.budget.ui.screens

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.ui.AppLock
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.CurrencyPicker
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.domain.Starter
import app.mizan.core.domain.StarterTemplate
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.Currencies
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(settings: AppSettings, app: AppViewModel, onRestore: () -> Unit) {
    val f = fmt
    var template by rememberSaveable { mutableStateOf(StarterTemplate.FIFTY_THIRTY_TWENTY) }
    var currency by rememberSaveable { mutableStateOf(settings.baseCurrency) }
    var cycle by remember { mutableStateOf<BudgetCycle>(BudgetCycle.Monthly(1)) }
    // Names in English for the template's own categories; the ones typed here are kept as typed.
    var skipped by rememberSaveable { mutableStateOf(Starter.setup(template).optional.toList()) }
    var added by rememberSaveable { mutableStateOf(listOf<String>()) }
    var typed by rememberSaveable { mutableStateOf("") }
    fun add() {
        val name = typed.trim()
        if (name.isNotEmpty() && added.none { it.equals(name, true) } && Starter.setup(template).categories.none { f.t(it.name).equals(name, true) }) added = added + name
        typed = ""
    }
    var starting by rememberSaveable { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(t("Know what you can spend"), style = MaterialTheme.typography.headlineLarge)
                    Text(t("No account, no ads, no limits. Your entries stay encrypted on this phone."), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (Strings.LANGUAGES.size > 1) ChoiceChips(Strings.LANGUAGES, Strings.LANGUAGES.first { it.first == f.strings.language }, { it.second }) { (code, _) -> app.update { it.copy(language = code) } }
                    // Someone who moves to a new phone should not have to read any further.
                    OutlinedButton(onRestore, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t("I have a backup")) }
                    CurrencyPicker(t("Main currency"), Currencies.of(currency)) { currency = it.code }
                    Text(t("Start with"), style = MaterialTheme.typography.titleMedium)
                    StarterTemplate.entries.forEach { x ->
                        Surface(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).selectable(x == template, role = Role.RadioButton) { template = x; skipped = Starter.setup(x).optional.toList() }, shape = MaterialTheme.shapes.medium, color = if (x == template) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(x == template, null)
                                Column(Modifier.padding(start = 12.dp)) { Text(f.t(x.title), style = MaterialTheme.typography.titleSmall); Hint(f.t(x.summary)) }
                            }
                        }
                    }
                    Text(t("Categories"), style = MaterialTheme.typography.titleMedium)
                    Hint(t("The number shows how many ready subcategories come with it. Tap one to leave it out or take it in, or add your own. You can change all of this later."))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Starter.setup(template).categories.forEach { c -> Chip(f.t(c.name) + if (c.children.isEmpty()) "" else " · " + f.digits("${c.children.size}"), c.name !in skipped) { skipped = if (c.name in skipped) skipped - c.name else skipped + c.name } }
                        added.forEach { name -> Chip(name, true) { added = added - name } }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextBox(typed, { typed = it.take(40) }, t("New category"), Modifier.weight(1f).testTag("onboarding_category"))
                        TextButton({ add() }, enabled = typed.isNotBlank()) { Text(t("Add")) }
                    }
                    Text(t("When do you get paid?"), style = MaterialTheme.typography.titleMedium)
                    CycleEditor(cycle, Clock.today()) { cycle = it }
                }
                Button({ add(); starting = true; app.finishOnboarding(template, currency, cycle, settings.language, f.strings, skipped.toSet(), added) { starting = false } }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).heightIn(min = 54.dp).testTag("onboarding_start"), enabled = !starting) { Text(t("Start")) }
            }
        }
    }
}

@Composable
fun LockScreen(settings: AppSettings, lock: AppLock) {
    val f = fmt
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(0L) }

    fun biometric() {
        val activity = context as? FragmentActivity ?: return
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = lock.unlock()
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle(f.t("Unlock Mizan")).setNegativeButtonText(f.t("Use PIN"))
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).setConfirmationRequired(false).build(),
        )
    }
    LaunchedEffect(Unit) { if (settings.biometric) biometric() }
    LaunchedEffect(wrong) { while (true) { wait = lock.waitMillis(); delay(1_000) } }

    fun submit() {
        if (pin.length < 4 || checking) return
        checking = true
        scope.launch { wrong = !lock.tryPin(pin); wait = lock.waitMillis(); pin = ""; checking = false }
    }

    var forgotten by remember { mutableStateOf(0) }
    if (forgotten == 1) app.mizan.budget.ui.ConfirmDialog(t("Forgot your PIN?"), t("Nobody can recover it, not even the developer. You can erase the app and restore an encrypted backup afterwards."), t("Erase the app"), { forgotten = 0 }, danger = true) { forgotten = 2 }
    if (forgotten == 2) app.mizan.budget.ui.ConfirmDialog(t("Delete everything?"), t("This cannot be undone. The app closes when it is done."), t("Delete everything"), { forgotten = 0 }, danger = true) { context.getSystemService(android.app.ActivityManager::class.java).clearApplicationUserData() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
            VSpace(14.dp)
            Text(t("Enter your PIN"), style = MaterialTheme.typography.headlineSmall)
            VSpace(18.dp)
            val typed = f.t("Digits entered: %1", "${pin.length}")
            Text(if (pin.isEmpty()) " " else "●".repeat(pin.length), Modifier.semantics { contentDescription = typed }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                when { wait > 0 -> t("Too many attempts. Try again in %1 seconds.", f.digits("${(wait + 999) / 1_000}")); wrong -> t("Wrong PIN"); else -> " " },
                Modifier.heightIn(min = 24.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            )
            VSpace(12.dp)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf("123", "456", "789").forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) { row.forEach { d -> Key(f.digits("$d"), wait == 0L) { if (pin.length < 12) { pin += d; wrong = false } } } } }
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        if (settings.biometric) IconButton({ biometric() }, Modifier.size(72.dp)) { Icon(Icons.Rounded.Fingerprint, t("Unlock with fingerprint or face")) } else Spacer(Modifier.size(72.dp))
                        Key(f.digits("0"), wait == 0L) { if (pin.length < 12) { pin += "0"; wrong = false } }
                        IconButton({ pin = pin.dropLast(1) }, Modifier.size(72.dp)) { Icon(Icons.AutoMirrored.Rounded.Backspace, t("Delete last digit")) }
                    }
                }
            }
            VSpace(18.dp)
            Button(::submit, enabled = pin.length >= 4 && wait == 0L && !checking) { Text(t("Unlock")) }
            TextButton({ forgotten = 1 }) { Text(t("Forgot your PIN?")) }
        }
    }
}

@Composable
private fun Key(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(72.dp).clip(CircleShape).clickable(enabled, onClick = onClick), contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.headlineMedium) }
}

/** Shown instead of the app when the encrypted ledger cannot be opened. It explains, and never deletes by itself. */
@Composable
fun RecoveryScreen(keyLost: Boolean, onStartFresh: () -> Unit) {
    val context = LocalContext.current
    val f = remember { app.mizan.budget.ui.Formatter(app.mizan.budget.ui.Strings.load(context, ""), AppSettings()) }
    var sure by remember { mutableStateOf(false) }
    app.mizan.budget.ui.MizanTheme(AppSettings(), f) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text(t("Your ledger cannot be opened"), style = MaterialTheme.typography.headlineSmall)
                VSpace(12.dp)
                Text(if (keyLost) t("This phone no longer has the key that protects your data. That happens when data is copied to another phone or the phone's lock storage was reset.") else t("The encrypted file did not open. Restart the phone and try again before you do anything else."), style = MaterialTheme.typography.bodyLarge)
                VSpace(12.dp)
                Text(t("If you start fresh, the unreadable data is removed. After that you can restore an encrypted backup."), style = MaterialTheme.typography.bodyMedium)
                VSpace(24.dp)
                Button({ if (sure) onStartFresh() else sure = true }, Modifier.fillMaxWidth()) { Text(if (sure) t("Tap again to remove the unreadable data") else t("Start fresh")) }
            }
        }
    }
}
