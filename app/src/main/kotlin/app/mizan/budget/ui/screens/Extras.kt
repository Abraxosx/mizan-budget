package app.mizan.budget.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mizan.budget.backup.ClaimPack
import app.mizan.budget.data.AttachmentEntity
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.Journal
import app.mizan.budget.data.LinksDao
import app.mizan.budget.data.OcrWordEntity
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.UndoStepEntity
import app.mizan.budget.platform.AssetUpdater
import app.mizan.budget.platform.Diagnostics
import app.mizan.core.domain.ErrorKind
import app.mizan.budget.platform.FreshRates
import app.mizan.budget.scan.ScanPage
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Messages
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Transaction
import app.mizan.core.math.Period
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a file can belong to. */
enum class FileOf { ENTRY, INSTALLMENT, INVOICE, DOCUMENT, SUBSCRIPTION }

/** The history of changes, files, metal prices and the words the scanner misreads. */
class ExtrasViewModel(
    private val links: LinksDao, private val journal: Journal, private val vault: ReceiptVault, private val assets: AssetUpdater,
    private val planning: RoomPlanningRepository, private val settings: SettingsStore, private val fx: FxRepository, private val scanner: app.mizan.budget.scan.ReceiptScannerManager,
) : ViewModel() {
    private fun <T> Flow<T>.keep(first: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), first)
    val steps: StateFlow<List<UndoStepEntity>?> = (links.steps() as Flow<List<UndoStepEntity>?>).keep(null)
    val files: StateFlow<List<AttachmentEntity>> = links.attachments().keep(emptyList())
    val words: StateFlow<List<OcrWordEntity>> = links.words().keep(emptyList())
    private val working = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = working

    private fun work(block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (e: CancellationException) { throw e } catch (e: LedgerException) { Messages.show(e.message ?: "Something went wrong.") }
        catch (e: Exception) { Diagnostics.error(ErrorKind.OTHER, e); Messages.show("Something went wrong.") }
    }

    fun undo(x: UndoStepEntity) = work { journal.undo(x.id); Messages.show("Taken back") }

    /** Prices of pure gold and silver, at most every half hour unless somebody asks. */
    fun metals(force: Boolean = false) = work {
        if (!force && Clock.now() - settings.now().metalsAt < FreshRates.LIST) return@work
        working.value = true
        try { if (!assets.metals() && force) Messages.show("The price could not be loaded. Check the internet connection.") } finally { working.value = false }
    }
    private val dollar = MutableStateFlow<Long?>(null)
    /** What one dollar costs in the main currency, at the rate this person uses. */
    val rate: StateFlow<Long?> = dollar
    fun loadRate(base: String) = work { dollar.value = if (base == "USD") 1_000_000_000L else fx.rate("USD", base) }

    fun attach(context: Context, of: FileOf, ref: Long, uri: Uri) = work {
        val app = context.applicationContext
        val (name, mime, bytes) = withContext(Dispatchers.IO) {
            val r = app.contentResolver
            var name = "file"; var size = 0L
            r.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) { name = c.getString(0) ?: name; size = if (c.isNull(1)) 0 else c.getLong(1) } }
            if (size > ReceiptVault.LARGEST) throw LedgerException("This file is too large. Up to 15 MB fit.")
            val bytes = r.openInputStream(uri)?.use { it.readNBytesUpTo(ReceiptVault.LARGEST + 1) } ?: throw LedgerException("That file could not be opened.")
            Triple(name, r.getType(uri) ?: "application/octet-stream", bytes)
        }
        keep(of, ref, name, mime, bytes)
    }

    private val invoice = MutableStateFlow(false)
    val readingInvoice: StateFlow<Boolean> = invoice

    /** The invoice of a subscription, read on this phone. The pages stay in the cache until the subscription is saved. */
    fun readInvoice(pages: List<ScanPage>, currency: String, found: (app.mizan.core.parsing.ServiceInvoice) -> Unit) = work {
        invoice.value = true
        try {
            val x = app.mizan.core.parsing.InvoiceParser.parse(scanner.lines(pages), currency, Clock.today(), app.mizan.core.domain.BillPresets.subscriptions.map { it.name })
            withContext(Dispatchers.Main) { found(x) }
        } catch (e: java.io.IOException) { throw LedgerException("That picture could not be opened.") } finally { invoice.value = false }
    }
    fun bringInvoice(uri: Uri, done: (List<ScanPage>) -> Unit) = work { val l = scanner.bring(uri); if (l.isEmpty()) throw LedgerException("That file could not be opened."); withContext(Dispatchers.Main) { done(l) } }

    /** Seals the pages of an invoice and hangs them on the subscription. */
    fun keepInvoice(pages: List<ScanPage>, ref: Long) = work {
        val now = Clock.now()
        scanner.keep(pages).forEachIndexed { i, file -> links.attach(AttachmentEntity(kind = FileOf.SUBSCRIPTION.name, refId = ref, name = "Invoice ${Clock.today()}${if (pages.size > 1) " ${i + 1}" else ""}.jpg", mime = "image/jpeg", file = file, bytes = withContext(Dispatchers.IO) { vault.read(file).size.toLong() }, createdAt = now)) }
        scanner.forget(pages)
    }

    fun attachVoice(of: FileOf, ref: Long, name: String, file: File) = work { val b = withContext(Dispatchers.IO) { file.readBytes().also { file.delete() } }; if (b.isNotEmpty()) keep(of, ref, name, "audio/mp4", b) }

    private suspend fun keep(of: FileOf, ref: Long, name: String, mime: String, bytes: ByteArray) {
        val end = ReceiptVault.endOf(mime) ?: throw LedgerException("Only PDF files, pictures and sound can be attached.")
        if (bytes.size > ReceiptVault.LARGEST) throw LedgerException("This file is too large. Up to 15 MB fit.")
        val file = withContext(Dispatchers.IO) { vault.keep(bytes, end) }
        links.attach(AttachmentEntity(kind = of.name, refId = ref, name = name.take(120), mime = mime, file = file, bytes = bytes.size.toLong(), createdAt = Clock.now()))
        Messages.show("Attached")
    }

    // The file itself stays for a while, so that this can be taken back. A daily tidy-up removes it.
    fun detach(x: AttachmentEntity) = work { links.detach(x.id); Messages.show("Removed", undo = { links.attach(x) }) }

    /** Unsealed into the folder for shared files, which is emptied by itself. */
    suspend fun open(context: Context, x: AttachmentEntity): File? = withContext(Dispatchers.IO) {
        runCatching { File(File(context.cacheDir, "capture").apply { mkdirs() }, x.name.filter { it.isLetterOrDigit() || it in " ._-" }.ifBlank { "file" }).also { it.writeBytes(vault.read(x.file)) } }.getOrElse { Messages.show("That file could not be opened."); null }
    }

    fun learnWord(wrong: String, right: String) = work { if (wrong.isNotBlank() && right.isNotBlank() && wrong != right) links.learnWord(OcrWordEntity(wrong.trim().take(60), right.trim().take(60), Clock.now())) }
    fun forgetWord(x: OcrWordEntity) = work { links.forgetWord(x.wrong); Messages.show("Removed", undo = { links.learnWord(x) }) }

    fun claim(context: Context, s: FinanceState, f: Formatter, period: Period, entries: List<Transaction>, who: String, mileage: Boolean, photos: Boolean, done: (File) -> Unit) = work {
        working.value = true
        try {
            val trips = if (mileage) planning.trips().first().filter { it.date in period } else emptyList()
            val pictures = if (photos) planning.receipts(null).first() else emptyList()
            val file = withContext(Dispatchers.IO) {
                File(File(context.cacheDir, "capture").apply { mkdirs() }, "mizan-claim-${period.start}.pdf").also { x -> x.outputStream().use { ClaimPack(s, f, vault).write(period, entries, trips, pictures, who, it) } }
            }
            done(file)
        } finally { working.value = false }
    }
}

private fun java.io.InputStream.readNBytesUpTo(most: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16_384)
    while (out.size() < most) { val n = read(b, 0, minOf(b.size, most - out.size())); if (n < 0) break; out.write(b, 0, n) }
    return out.toByteArray()
}
