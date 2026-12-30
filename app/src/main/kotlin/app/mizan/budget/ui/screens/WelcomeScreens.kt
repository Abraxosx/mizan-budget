package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import app.mizan.budget.ui.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.mizan.budget.data.AppSettings
import app.mizan.budget.ui.AppLock
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
            LinkButton({ forgotten = 1 }) { Text(t("Forgot your PIN?")) }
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
