package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Sync
import app.mizan.budget.ui.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.Clock
import app.mizan.budget.data.Letter
import app.mizan.budget.data.PeopleRepository
import app.mizan.budget.data.Seat
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.ShareRepository
import app.mizan.budget.data.SharedSpace
import app.mizan.budget.family.Announcements
import app.mizan.budget.family.FamilySetupException
import app.mizan.budget.family.QrCode
import app.mizan.budget.family.QrReader
import app.mizan.budget.family.QrScanScreen
import app.mizan.budget.family.SyncStatus
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HSpace
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.t
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.FamilyLink
import com.google.mlkit.vision.common.InputImage
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The invitation page of one bill or group, or why there is none. */
data class Inviting(val kind: String, val localId: Long, val link: FamilyLink? = null, val problem: String? = null)
/** An invitation was good. Who of the people on the list is this? */
data class Joining(val spaceId: String, val seats: List<Seat>)

/** Bills and groups that several phones work on. Every wallet stays private. */
class ShareViewModel(private val context: Context, private val share: ShareRepository, private val people: PeopleRepository, private val settings: SettingsStore, private val connect: Announcements = Announcements()) : MizanViewModel() {
    val spaces: StateFlow<List<SharedSpace>> = share.spaces.keep(emptyList())
    val arrived: StateFlow<String?> = share.arrived
    val letters: StateFlow<List<Letter>> = people.letters
    private val invited = MutableStateFlow<Inviting?>(null)
    val inviting: StateFlow<Inviting?> = invited
    private val seated = MutableStateFlow<Joining?>(null)
    val joining: StateFlow<Joining?> = seated
    private val working = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = working
    private val state = MutableStateFlow<SyncStatus>(SyncStatus.Unknown)
    val status: StateFlow<SyncStatus> = state

    private fun online(after: () -> Unit = {}, block: suspend () -> Unit) = work(after) {
        working.value = true
        try { block() } catch (e: IOException) { throw LedgerException("This needs an internet connection. Connect and try again.") } finally { working.value = false }
    }

    fun invite(kind: String, localId: Long) {
        invited.value = Inviting(kind, localId)
        work {
            val r = try { Inviting(kind, localId, share.invite(kind, localId)) } catch (e: LedgerException) { Inviting(kind, localId, problem = e.key) } catch (e: IOException) { Inviting(kind, localId, problem = "This needs an internet connection. Connect and try again.") }
            if (invited.value != null) invited.value = r
        }
    }
    fun hideInvite() { invited.value = null }
    fun send(who: String, me: String, what: String, link: FamilyLink, done: () -> Unit) = online(done) { people.invite(who, me, what, link.text); Messages.show("The invitation is on its way") }

    fun forgetArrived() { share.arrived.value = null }
    fun join(text: String) = online { val (id, seats) = share.join(text); seated.value = Joining(id, seats) }
    fun sit(x: Joining, seat: Seat?, name: String, go: (String) -> Unit) = work { val route = share.sit(x.spaceId, seat?.uid, name); seated.value = null; withContext(Dispatchers.Main) { go(route) } }
    fun cancelJoin() { seated.value = null }
    fun readQr(uri: Uri, found: (String) -> Unit) = work {
        val text = withContext(Dispatchers.IO) { runCatching { QrReader.read(InputImage.fromFilePath(context, uri)) }.getOrNull() } ?: throw LedgerException("No QR code found in that picture.")
        withContext(Dispatchers.Main) { found(text) }
    }
    fun checkLetters() = work { try { people.check() } catch (_: LedgerException) { } catch (_: IOException) { } }
    fun open(x: Letter) = online { val (id, seats) = share.join(x.link); people.done(x); seated.value = Joining(id, seats) }
    fun dismiss(x: Letter) = work { people.done(x) }
    fun stop(id: String, done: () -> Unit) = online(done) { share.stop(id); Messages.show("No longer shared. Your copy stays here.") }

    /** Runs while the page of a shared bill is open: what others tap appears by itself, and what is tapped here goes out at once. */
    suspend fun watch(id: String) = coroutineScope {
        val wanted = Channel<Unit>(Channel.CONFLATED).also { it.trySend(Unit) }
        var live = false
        launch(Dispatchers.IO) { for (x in wanted) once(id) }
        launch { share.spaces.map { l -> l.firstOrNull { it.id == id }?.waiting ?: 0 }.distinctUntilChanged().collect { if (it > 0) wanted.trySend(Unit) } }
        launch { while (true) { delay(20_000); if (!live) wanted.trySend(Unit) } }
        launch(Dispatchers.IO) {
            var pause = 2_000L
            while (true) {
                val began = Clock.now()
                try { share.liveLine(id)?.let { connect.hold(it, { live = true; wanted.trySend(Unit) }) { wanted.trySend(Unit) } } } catch (e: CancellationException) { throw e } catch (_: Exception) { } finally { live = false }
                if (Clock.now() - began > 60_000) pause = 2_000L
                delay(pause); pause = minOf(pause * 2, 60_000L)
            }
        }
    }

    private suspend fun once(id: String) {
        state.value = SyncStatus.Syncing
        state.value = try { share.sync(id); SyncStatus.Synced(Clock.now()) } catch (e: CancellationException) { throw e } catch (e: FamilySetupException) { SyncStatus.Problem(e.key, true) } catch (e: LedgerException) { SyncStatus.Problem(e.key, false) } catch (_: IOException) { SyncStatus.Offline } catch (_: Exception) { SyncStatus.Offline }
    }
}

/** One line that says whether the others see what is on this page. */
@Composable
internal fun ShareLine(x: SharedSpace, vm: ShareViewModel) {
    val f = fmt
    val status by vm.status.collectAsStateWithLifecycle()
    LaunchedEffect(x.id) { vm.watch(x.id) }
    Row(Modifier.fillMaxWidth().testTag("share_line"), verticalAlignment = Alignment.CenterVertically) {
        val s = status
        Icon(when (s) { is SyncStatus.Synced -> Icons.Rounded.CloudDone; SyncStatus.Offline, is SyncStatus.Problem -> Icons.Rounded.CloudOff; else -> Icons.Rounded.Sync }, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        HSpace(8.dp)
        Hint(when (s) { is SyncStatus.Synced -> t("Shared. Everybody sees this live."); SyncStatus.Offline -> if (x.waiting > 0) t("Offline, changes queued: %1", f.digits("${x.waiting}")) else t("Offline"); is SyncStatus.Problem -> t(s.key); else -> t("Syncing…") })
    }
}

/** The code for the whole table, and two ways to send it. */
@Composable
internal fun InviteToShare(p: Inviting, name: String, me: String, space: SharedSpace?, vm: ShareViewModel, known: String? = null, rename: (String) -> Unit) {
    val context = LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    var mine by rememberSaveable { mutableStateOf(known.orEmpty()) }
    var who by rememberSaveable { mutableStateOf("") }
    var stopping by rememberSaveable { mutableStateOf(false) }
    val link = p.link
    val message = link?.let { t("Join \"%1\" in Mizan and tap what you had. Copy this whole message, then open Mizan, My outings, Paste invite code.", name) + "\n\n" + it.text }
    FormSheet(t("Share live"), vm::hideInvite, t("Share"), message != null, { runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message), name)) } }) {
        Hint(t("Everybody scans the same code, then taps their own dishes on their own phone. Nobody sees anything else of your wallet."))
        // "Me" says nothing on the phone of somebody else.
        if (me == t("Me")) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextBox(mine, { mine = it.take(40) }, t("Your name for the others"), Modifier.weight(1f).testTag("invite_me"))
            OutlinedButton({ rename(mine.trim()) }, Modifier.testTag("invite_me_save"), enabled = mine.isNotBlank()) { Text(t("Save")) }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(260.dp).clip(MaterialTheme.shapes.medium).background(if (link != null) Color.White else MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                val image by produceState<ImageBitmap?>(null, link) { value = link?.let { withContext(Dispatchers.Default) { QrCode.draw(it.text, 840).asImageBitmap() } } }
                val shown = image
                when {
                    p.problem != null -> Text(t(p.problem), Modifier.padding(20.dp).testTag("invite_problem"), textAlign = TextAlign.Center)
                    shown == null -> CircularProgressIndicator()
                    else -> Image(shown, t("QR code of the invitation"), Modifier.fillMaxSize().padding(8.dp).testTag("invite_qr"), filterQuality = FilterQuality.None)
                }
            }
        }
        if (p.problem != null) OutlinedButton({ vm.invite(p.kind, p.localId) }, Modifier.fillMaxWidth()) { Text(t("Try again")) }
        if (link != null) {
            OutlinedButton({ copySecret(context, link.text); Messages.show("Invite code copied") }, Modifier.testTag("invite_copy")) { Icon(Icons.Rounded.ContentCopy, null, Modifier.padding(end = 8.dp).size(18.dp)); Text(t("Copy code")) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextBox(who, { who = it.take(120) }, t("Email or username of a friend"), Modifier.weight(1f).testTag("invite_who"))
                OutlinedButton({ vm.send(who, me, name, link) { who = "" } }, Modifier.testTag("invite_send"), enabled = who.isNotBlank() && !busy) { Text(t("Send")) }
            }
        }
        if (space != null) LinkButton({ stopping = true }) { Text(if (space.owner) t("Stop sharing for everybody") else t("Stop taking part")) }
    }
    if (stopping && space != null) ConfirmDialog(t("Stop sharing?"), t("Your copy stays on this phone. Changes no longer travel."), t("Stop sharing"), { stopping = false }) { vm.stop(space.id) { vm.hideInvite() } }
}

internal fun copySecret(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Mizan", text).apply { description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) } })
}

/** Joining what others share: by scanning, by pasting, or by an invitation that came to the account. */
@Composable
internal fun JoinShared(vm: ShareViewModel, go: (String) -> Unit) {
    val context = LocalContext.current
    val letters by vm.letters.collectAsStateWithLifecycle()
    val arrived by vm.arrived.collectAsStateWithLifecycle()
    val joining by vm.joining.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var scanning by rememberSaveable { mutableStateOf(false) }
    var typing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.checkLetters() }
    LaunchedEffect(arrived) { arrived?.let { vm.forgetArrived(); vm.join(it) } }
    letters.forEach { x ->
        SectionCard(color = MaterialTheme.colorScheme.secondaryContainer) {
            ListRow(t("%1 shares \"%2\" with you", x.from, x.what), leading = { Icon(Icons.Rounded.Mail, null) })
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) { Button({ vm.open(x) }, enabled = !busy) { Text(t("Join")) }; LinkButton({ vm.dismiss(x) }) { Text(t("Dismiss")) } }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ scanning = true }, Modifier.weight(1f).testTag("share_scan"), enabled = !busy) { Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(18.dp)); Text(t("Scan QR code"), Modifier.padding(start = 8.dp)) }
        OutlinedButton({
            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            if (ShareRepository.link(clip)) vm.join(clip) else typing = true
        }, Modifier.weight(1f).testTag("share_paste"), enabled = !busy) { Icon(Icons.Rounded.ContentPaste, null, Modifier.size(18.dp)); Text(t("Paste invite code"), Modifier.padding(start = 8.dp)) }
    }
    if (typing) {
        var text by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Paste invite code"), { typing = false }, t("Join"), text.isNotBlank() && !busy, { vm.join(text); typing = false }) { TextBox(text, { text = it.take(600) }, t("Invite code"), Modifier.testTag("share_code"), singleLine = false); Hint(t("Copy the whole message with the invitation first, or type the code here.")) }
    }
    if (scanning) Dialog({ scanning = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { QrScanScreen({ scanning = false }, { uri, found -> vm.readQr(uri, found) }) { text -> scanning = false; vm.join(text) } }
    joining?.let { x ->
        var name by rememberSaveable { mutableStateOf("") }
        FormSheet(t("Who are you?"), vm::cancelJoin, t("Join"), name.isNotBlank(), { vm.sit(x, null, name, go) }) {
            if (x.seats.isNotEmpty()) { Hint(t("Tap your name, or add yourself below.")); x.seats.forEach { s -> Chip(s.name, modifier = Modifier.testTag("seat_${s.name}")) { vm.sit(x, s, "", go) } } }
            TextBox(name, { name = it.take(40) }, t("I am not on the list. My name is"), Modifier.testTag("seat_name"))
        }
    }
}
