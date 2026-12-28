package app.mizan.budget.scan

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.core.scan.Quad
import app.mizan.core.scan.ScanFilter
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Immutable
data class ScanUi(
    val step: Step = Step.OPENING,
    val pages: List<ScanPage> = emptyList(),
    val current: Int = 0,
    /** The corners are being moved. Otherwise the finished page is shown. */
    val corners: Boolean = false,
    /** Photos that are being worked on right now. */
    val busy: Int = 0,
    /** The camera stays open for the next page. */
    val many: Boolean = false,
) {
    enum class Step { OPENING, CAMERA, REVIEW }
    val page: ScanPage? get() = pages.getOrNull(current)
    val full: Boolean get() = pages.size + busy >= ScanPage.MAX
}

/** The pages of one scan while they are taken, straightened and put in order. */
class ScanViewModel(private val kept: SavedStateHandle, private val scanner: ReceiptScannerManager, private val settings: SettingsStore) : MizanViewModel() {
    private val state = MutableStateFlow(ScanUi(step = if (kept.contains(STEP)) ScanUi.Step.REVIEW else ScanUi.Step.OPENING, pages = ScanPage.decodeAll(kept.get<ArrayList<String>>(PAGES)).filter(scanner::exists)))
    val ui: StateFlow<ScanUi> = state.asStateFlow()

    private fun change(f: (ScanUi) -> ScanUi) {
        state.update { f(it).let { u -> u.copy(current = u.current.coerceIn(0, maxOf(0, u.pages.lastIndex))) } }
        kept[PAGES] = ArrayList(state.value.pages.map { it.encode() })
        if (state.value.step == ScanUi.Step.REVIEW) kept[STEP] = true
    }

    fun edit(pages: List<ScanPage>, at: Int) = change { it.copy(step = ScanUi.Step.REVIEW, pages = pages.filter(scanner::exists), current = at) }
    fun camera() = change { it.copy(step = ScanUi.Step.CAMERA) }
    fun opening() = change { it.copy(step = ScanUi.Step.OPENING) }
    fun review() = change { it.copy(step = ScanUi.Step.REVIEW) }

    fun bring(uris: List<Uri>) {
        change { it.copy(step = ScanUi.Step.REVIEW) }
        for (u in uris.take(ScanPage.MAX - state.value.pages.size)) add { scanner.bring(u, ScanPage.MAX - state.value.pages.size) }
    }

    fun snapped(file: File, seen: Quad?) {
        if (!state.value.many) change { it.copy(step = ScanUi.Step.REVIEW) }
        add { listOf(scanner.photographed(file, seen)) }
    }

    fun fromGoogle(result: GmsDocumentScanningResult?, done: (List<ScanPage>) -> Unit) {
        val first = state.value.pages.isEmpty()
        work { val l = scanner.fromGoogle(result); if (first && l.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { done(l) } else { change { it.copy(step = ScanUi.Step.REVIEW, pages = (it.pages + l).take(ScanPage.MAX), current = it.pages.size) } } }
    }

    private val order = kotlinx.coroutines.sync.Mutex()

    /** Pages keep the order in which they were taken, however long each one needs. */
    private fun add(make: suspend () -> List<ScanPage>) {
        state.update { it.copy(busy = it.busy + 1) }
        work {
            try {
                order.lock()
                val l = try { make() } catch (e: java.io.IOException) { Messages.show("That picture could not be opened."); emptyList() } catch (e: SecurityException) { Messages.show("That picture could not be opened."); emptyList() } finally { order.unlock() }
                // Without a clear outline the corners are shown at once, because they are probably wrong.
                if (l.isNotEmpty()) change { it.copy(pages = (it.pages + l).take(ScanPage.MAX), current = it.pages.size, corners = l.size == 1 && l[0].let { p -> !p.finished && p.quad == Quad.FULL && p.filter != ScanFilter.ORIGINAL }) }
            } finally { state.update { it.copy(busy = it.busy - 1) } }
        }
    }

    fun select(i: Int) = change { it.copy(current = i) }
    fun corners(on: Boolean) = change { it.copy(corners = on) }
    fun many(on: Boolean) = change { it.copy(many = on) }
    fun auto(on: Boolean) = work { settings.update { it.copy(scanAuto = on) } }

    private fun page(f: (ScanPage) -> ScanPage) = change { u -> u.copy(pages = u.pages.mapIndexed { i, p -> if (i == u.current) f(p) else p }) }
    /** Touching the corners of a finished page makes it an ordinary one, so the filters work on it too. */
    fun move(q: Quad) = page { it.copy(quad = q, finished = false) }
    fun whole() = page { it.copy(quad = Quad.FULL) }
    fun turn() = page { it.turned(1) }
    fun filter(f: ScanFilter) = page { it.copy(filter = f) }
    fun filterAll(f: ScanFilter) = change { u -> u.copy(pages = u.pages.map { it.copy(filter = f) }) }
    fun find() = work {
        val p = state.value.page ?: return@work
        val q = scanner.edges(p)
        if (q == null) Messages.show("No paper was found. Move the corners yourself.") else change { u -> u.copy(pages = u.pages.map { if (it.file == p.file) it.copy(quad = q) else it }) }
    }

    fun shift(by: Int) = change { u ->
        val to = u.current + by
        if (to !in u.pages.indices) u else u.copy(pages = u.pages.toMutableList().apply { add(to, removeAt(u.current)) }, current = to)
    }

    fun remove() {
        val before = state.value
        change { u -> u.copy(pages = u.pages.filterIndexed { i, _ -> i != u.current }) }
        val gone = before.page ?: return
        Messages.show("Page removed", undo = { change { u -> u.copy(pages = u.pages.toMutableList().apply { add(minOf(before.current, size), gone) }, current = before.current) } })
    }

    suspend fun photo(p: ScanPage) = scanner.photo(p)
    suspend fun view(p: ScanPage) = scanner.view(p)
    suspend fun thumb(p: ScanPage) = scanner.thumb(p)
    fun discard() = scanner.forget(state.value.pages)
    fun newFile(): File = scanner.newFile()

    private companion object { const val PAGES = "pages"; const val STEP = "review" }
}
