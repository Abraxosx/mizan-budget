package app.mizan.budget.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.mizan.budget.data.AppSettings
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.platform.ReportCenter
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.LinkButton
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.domain.BugCategory
import app.mizan.core.domain.BugReport
import app.mizan.core.domain.ErrorKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class ReportViewModel(private val center: ReportCenter) : ViewModel() {
    val waiting = center.waiting
    val configured get() = center.configured
    /** The picture as it would be sent, small and without place and time. */
    val picture = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)

    fun take(uri: Uri) = viewModelScope.launch { picture.value = center.picture(uri).also { if (it == null) Messages.show("This picture could not be read.") } }
    fun preview(): BugReport = center.draft(BugCategory.OTHER, "")
    fun log(category: BugCategory, message: String): String = center.log(message.takeIf { it.isNotBlank() }?.let { center.draft(category, it) })

    fun send(category: BugCategory, message: String, named: Boolean, done: () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                val sent = center.report(center.draft(category, message, picture.value.orEmpty()), named)
                picture.value = null
                Messages.show(if (sent) "Thank you. The report was sent." else "Thank you. The report is saved and leaves by itself when there is a connection.")
                done()
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Diagnostics.error(ErrorKind.OTHER, e)
                Messages.show("The report could not be saved. Copy the debug log instead.")
            } finally { busy.value = false }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportScreen(settings: AppSettings, vm: ReportViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val context = LocalContext.current
    val waiting by vm.waiting.collectAsStateWithLifecycle(0)
    val picture by vm.picture.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var message by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(BugCategory.OTHER) }
    var attach by rememberSaveable { mutableStateOf(false) }
    var named by rememberSaveable { mutableStateOf(settings.betaShare) }
    var details by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::take) }
    fun choose() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    Screen(t("Report a bug"), onBack) { inner ->
        ScreenList(inner) {
            item(key = "note") { SectionCard(Modifier.testTag("report_note"), color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Info, null, Modifier.size(22.dp))
                    Text(t(NOTE), style = MaterialTheme.typography.bodyMedium)
                }
            } }
            if (!vm.configured) item(key = "none") { SectionCard { Hint(t("This version was built without a server for reports. Copy the debug log and send it to the developer yourself.")) } }
            if (waiting > 0) item(key = "waiting") { SectionCard(Modifier.testTag("report_waiting")) { Hint(t("Reports waiting for a connection: %1", fmt.digits("$waiting"))) } }
            item(key = "what") { SectionCard {
                CardTitle(t("What went wrong?"))
                OutlinedTextField(message, { message = it.take(BugReport.MOST) }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("report_text"), minLines = 4, placeholder = { Text(t("What did you do, and what happened then?")) })
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BugCategory.entries.forEach { c -> Chip(t(c.title), category == c, modifier = Modifier.testTag("report_${c.name.lowercase()}")) { category = c } }
                }
            } }
            item(key = "with") { SectionCard {
                Box(Modifier.testTag("report_picture")) { SwitchRow(t("Attach a screenshot"), attach, t("Look at it first: it can show amounts and names.")) { on -> attach = on; if (on) choose() else vm.picture.value = null } }
                picture?.let { p ->
                    val image = remember(p) { android.util.Base64.decode(p, 0).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() }
                    image?.let { Image(it, t("The attached screenshot"), Modifier.padding(vertical = 8.dp).heightIn(max = 240.dp).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Fit) }
                }
                if (attach) LinkButton({ choose() }) { Text(t(if (picture == null) "Choose a picture" else "Choose another picture")) }
                if (settings.accountEmail.isNotEmpty()) SwitchRow(t("Add my login, so the developer can answer"), named, settings.accountEmail) { named = it }
                LinkButton({ details = !details }, Modifier.testTag("report_details")) { Text(t("What is sent along")) }
                if (details) {
                    val b = remember { vm.preview() }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf("Mizan ${b.version} (${b.build})", "${b.device}, Android ${b.android}", "${t("Last page")}: ${b.screen}", "${t("Theme")}: ${b.theme}", "${b.locale}, ${t(if (b.online) "online" else "offline")}").forEach { Hint(it) }
                        if (b.trace.isNotBlank()) Hint(b.trace.take(1_200))
                        Hint(t("Never your entries, amounts, names, notes, documents, passwords or keys, unless you write them above or show them in the picture."))
                    }
                }
            } }
            item(key = "send") { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ vm.send(category, message, named && settings.accountEmail.isNotEmpty()) { message = ""; attach = false } }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("report_send"), enabled = message.isNotBlank() && !busy && vm.configured) { Text(t("Send report")) }
                OutlinedButton({
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Mizan", vm.log(category, message)))
                    Messages.show("The debug log is copied")
                }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("report_copy")) { Icon(Icons.Rounded.ContentCopy, null, Modifier.padding(end = 8.dp).size(18.dp)); Text(t("Copy debug log")) }
                LinkButton({ go("security") }) { Text(t("Choose what Mizan may send by itself")) }
            } }
        }
    }
}

const val NOTE = "Crash data, diagnostic logs and similar bug reports are sent to the developer, to fix bugs and to improve the app."
private const val ASKED = "With your permission, crash data, diagnostic logs and similar bug reports are sent to the developer, to fix bugs and to improve the app."

/** The two choices about sharing, the same on the first start and under Security and privacy. Both are off until somebody switches them on. */
@Composable
fun ShareChoices(settings: AppSettings, crash: (Boolean) -> Unit, beta: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Hint(t(ASKED), Modifier.testTag("share_note"))
        Box(Modifier.testTag("diagnostics")) { SwitchRow(t("Send crash and error reports"), settings.crashReports, t("The type of error, the lines of code, the last pages, the theme, and the model and language of the phone. Never amounts, names or notes.")) { crash(it) } }
        Box(Modifier.testTag("beta_share")) { SwitchRow(t("Share my figures for the beta"), settings.betaShare, t("Once a day, under the email or phone number of your account: accounts, categories, limits, entries, subscriptions, installments and goals, with their amounts and dates, and your settings. Without an account nothing is sent.")) { beta(it) } }
        Hint(t("Never shared: the IDs Vault, document numbers, photos, files, names, shops, notes, passwords and keys. When you switch this off, what was shared is deleted."))
    }
}
