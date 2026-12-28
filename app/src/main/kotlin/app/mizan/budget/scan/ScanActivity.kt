package app.mizan.budget.scan

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.mizan.budget.MessageHost
import app.mizan.budget.MizanActivity
import app.mizan.budget.Shell
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.LocalMessages
import app.mizan.budget.ui.MessageBar
import app.mizan.budget.ui.setGuardedContent
import app.mizan.budget.ui.t
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/** What the scanner is opened for: new photos, pictures from the gallery, or pages that were taken before. */
class ScanRequest(val pictures: List<Uri> = emptyList(), val pages: List<ScanPage> = emptyList(), val at: Int = 0)

/** Opens the scanner and gives back its pages, or null when it was left without any. */
class ScanContract : ActivityResultContract<ScanRequest, List<ScanPage>?>() {
    override fun createIntent(context: Context, input: ScanRequest): Intent = Intent(context, ScanActivity::class.java)
        .putStringArrayListExtra(ScanActivity.PICTURES, ArrayList(input.pictures.map(Uri::toString)))
        .putStringArrayListExtra(ScanActivity.PAGES, ArrayList(input.pages.map { it.encode() })).putExtra(ScanActivity.AT, input.at)

    override fun parseResult(resultCode: Int, intent: Intent?): List<ScanPage>? = if (resultCode != Activity.RESULT_OK) null else ScanPage.decodeAll(intent?.getStringArrayListExtra(ScanActivity.PAGES))
}

/** The document scanner: Google's where the phone has it, the app's own camera otherwise, and the pages to put right afterwards. */
class ScanActivity : MizanActivity() {
    private val app: AppViewModel by viewModel()
    private val vm: ScanViewModel by viewModel()
    private val scanner: ReceiptScannerManager by inject()
    private val settings: SettingsStore by inject()
    private var openedAt = 0L

    private val google = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        when {
            r.resultCode == RESULT_OK -> vm.fromGoogle(GmsDocumentScanningResult.fromActivityResultIntent(r.data)) { finishWith(it) }
            // It closed before anybody could have done anything, so it does not work on this phone.
            SystemClock.elapsedRealtime() - openedAt < 1_200 -> vm.camera()
            vm.ui.value.pages.isEmpty() -> finish()
            else -> vm.review()
        }
    }
    private val gallery = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ScanPage.MAX)) { l -> if (l.isNotEmpty()) vm.bring(l) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val pictures = intent.getStringArrayListExtra(PICTURES).orEmpty().map(Uri::parse)
            val pages = ScanPage.decodeAll(intent.getStringArrayListExtra(PAGES))
            when { pictures.isNotEmpty() -> vm.bring(pictures); pages.isNotEmpty() -> vm.edit(pages, intent.getIntExtra(AT, 0)); else -> takePhotos() }
        } else if (vm.ui.value.step == ScanUi.Step.OPENING && vm.ui.value.pages.isEmpty() && !savedInstanceState.getBoolean(WAITING)) takePhotos()
        setGuardedContent {
            WhenReady { Shell(app, lock, floating = false) { ui ->
                val host = remember { SnackbarHostState() }
                val scan by vm.ui.collectAsStateWithLifecycle()
                var leaving by rememberSaveable { mutableStateOf(false) }
                fun leave() { if (scan.step == ScanUi.Step.CAMERA && scan.pages.isNotEmpty()) vm.review() else if (scan.pages.isNotEmpty() && intent.getStringArrayListExtra(PAGES).isNullOrEmpty()) leaving = true else finish() }
                CompositionLocalProvider(LocalMessages provides host) {
                    MessageHost(host, ui.formatter, app)
                    BackHandler { leave() }
                    Surface(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) {
                        when (scan.step) {
                            ScanUi.Step.OPENING -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                            ScanUi.Step.CAMERA -> CameraScreen(scan, ui.settings.scanAuto, vm, ::pick, ::leave)
                            ScanUi.Step.REVIEW -> ReviewScreen(scan, vm, ::takePhotos, ::pick, ::leave) { finishWith(scan.pages) }
                        }
                        MessageBar(host, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
                    } }
                    if (leaving) ConfirmDialog(t("Leave without saving?"), t("The pages you scanned are thrown away."), t("Throw away"), { leaving = false }, danger = true) { vm.discard(); finish() }
                }
            } }
        }
    }

    private fun pick() = gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    private fun takePhotos() {
        lifecycleScope.launch {
            if (settings.now().ownScanner) return@launch vm.camera()
            vm.opening()
            val sender = scanner.google(this@ScanActivity, ScanPage.MAX - vm.ui.value.pages.size) ?: return@launch vm.camera()
            openedAt = SystemClock.elapsedRealtime()
            lock.expectReturn()
            runCatching { google.launch(IntentSenderRequest.Builder(sender).build()) }.onFailure { vm.camera() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(WAITING, openedAt > 0)
    }

    private fun finishWith(pages: List<ScanPage>) {
        if (pages.isNotEmpty()) setResult(RESULT_OK, Intent().putStringArrayListExtra(PAGES, ArrayList(pages.map { it.encode() })))
        finish()
    }

    companion object {
        const val PICTURES = "pictures"
        const val PAGES = "pages"
        const val AT = "at"
        private const val WAITING = "waiting"
    }
}
