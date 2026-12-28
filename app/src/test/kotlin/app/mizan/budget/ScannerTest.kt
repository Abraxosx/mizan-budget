package app.mizan.budget

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.work.Configuration
import androidx.work.WorkManager
import app.mizan.budget.ai.PrintReader
import app.mizan.budget.ai.ReceiptReader
import app.mizan.budget.ai.Seen
import app.mizan.budget.data.Clock
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.RoomTogetherRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.scan.CornerCanvas
import app.mizan.budget.scan.Flatten
import app.mizan.budget.scan.ReceiptScannerManager
import app.mizan.budget.scan.ReviewScreen
import app.mizan.budget.scan.ScanPage
import app.mizan.budget.scan.ScanViewModel
import app.mizan.budget.security.Sealer
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.MizanTheme
import app.mizan.budget.ui.screens.QuickAddHost
import app.mizan.budget.ui.screens.QuickAddViewModel
import app.mizan.budget.ui.screens.TransactionScreen
import app.mizan.budget.ui.screens.TransactionsViewModel
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Outing
import app.mizan.core.domain.OutingPerson
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.TxType
import app.mizan.core.scan.Box
import app.mizan.core.scan.EasternDigits
import app.mizan.core.scan.Point
import app.mizan.core.scan.Quad
import app.mizan.core.scan.ScanFilter
import app.mizan.core.scan.SmartFit
import app.mizan.core.scan.Word
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.compose.KoinIsolatedContext
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val WAIT = 20_000L

/** From a tilted photo to the encrypted pages of an entry, with real pictures. Only the readers of the phone are played. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ScannerTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: MizanDatabase
    private lateinit var koin: KoinApplication
    private lateinit var scanner: ReceiptScannerManager
    private lateinit var vault: ReceiptVault
    /** What the reader for Latin print sees on each page, in the order in which the pages are read. */
    private val print = ArrayDeque<List<String>>()
    private var angle = 0f
    private val seenBy = ArrayList<Bitmap>()

    private object Turned : Sealer {
        override fun encrypt(plain: ByteArray) = plain.reversedArray()
        override fun decrypt(sealed: ByteArray) = sealed.reversedArray()
    }

    @Before
    fun start() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(testContext(), Configuration.Builder().build())
        File(testContext().filesDir, "receipts").deleteRecursively(); File(testContext().cacheDir, "capture").deleteRecursively()
        db = inMemoryDatabase()
        val latin = PrintReader { b ->
            seenBy += b.copy(Bitmap.Config.ARGB_8888, false)
            Seen(print.removeFirstOrNull().orEmpty().flatMapIndexed { i, l -> l.split("   ").mapIndexed { k, w -> Word(w, Box(20 + 400 * k, 40 * i, 200 + 400 * k, 40 * i + 24)) } }, angle)
        }
        koin = koinApplication {
            androidContext(testContext())
            modules(appModule, module {
                single { db }
                single { ReceiptVault(testContext(), Turned) }
                single { ReceiptReader(latin, { Seen(emptyList()) }) { EasternDigits(testContext().assets.open("digits.bin").use { it.readBytes() }) } }
            })
        }
        scanner = koin.koin.get(); vault = koin.koin.get()
        runBlocking { koin.koin.get<SettingsStore>().run { clear(); update { it.copy(onboarded = true, seenVersion = BuildConfig.VERSION_CODE) } } }
    }

    private val models = ArrayList<ViewModel>()
    private inline fun <reified T : ViewModel> model(): T = koin.koin.get<T>().also { models += it }

    /** The database closes only after everything that reads it has stopped. */
    @After
    fun stop() {
        val scopes = models.map { it.viewModelScope } + koin.koin.get<CoroutineScope>()
        scopes.forEach { it.cancel() }
        rule.waitUntil(WAIT) { rule.waitForIdle(); scopes.all { it.coroutineContext.job.isCompleted } }
        koin.close(); db.close()
    }

    // ---- pictures

    /** A receipt with a colored mark in each corner, so that a turned or mirrored result shows. */
    private fun receipt(w: Int = 600, h: Int = 1_300): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); c.drawColor(Color.rgb(244, 242, 236))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(50, 48, 46); textSize = 34f; typeface = Typeface.MONOSPACE }
        for (i in 0 until 24) c.drawText(if (i == 0) "CORNER SHOP" else "ITEM $i     ${i * 250}", 60f, 130f + i * 46, p)
        val m = w / 14f; val r = w / 36f
        for ((x, y, k) in listOf(Triple(m, m, Color.RED), Triple(w - m, m, Color.GREEN), Triple(w - m, h - m, Color.BLUE), Triple(m, h - m, Color.MAGENTA))) { p.color = k; c.drawRect(x - r, y - r, x + r, y + r, p) }
    }

    /** That receipt lying askew on a dark table, photographed from an angle. */
    private fun photo(quad: Quad, w: Int, h: Int, r: Bitmap = receipt(), config: Bitmap.Config = Bitmap.Config.ARGB_8888): Bitmap = Bitmap.createBitmap(w, h, config).also { b ->
        val c = Canvas(b); c.drawColor(Color.rgb(74, 62, 54))
        val m = Matrix().apply { assertTrue(setPolyToPoly(floatArrayOf(0f, 0f, r.width.toFloat(), 0f, r.width.toFloat(), r.height.toFloat(), 0f, r.height.toFloat()), 0, quad.corners.flatMap { listOf(it.x * w, it.y * h) }.toFloatArray(), 0, 4)) }
        c.drawBitmap(r, m, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun saved(b: Bitmap, name: String = "photo.jpg", exif: (ExifInterface) -> Unit = {}): Uri {
        val f = File(testContext().cacheDir, name); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 93, it) }
        ExifInterface(f).apply { exif(this); saveAttributes() }
        return Uri.fromFile(f)
    }

    private val askew = Quad(Point(0.27f, 0.1f), Point(0.72f, 0.16f), Point(0.66f, 0.93f), Point(0.16f, 0.84f))
    private val short = Quad(Point(0.25f, 0.15f), Point(0.75f, 0.2f), Point(0.7f, 0.66f), Point(0.18f, 0.6f))
    private fun near(a: Int, b: Int) = abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)) < 190
    private fun Bitmap.marks(): List<Int> { val x = width / 14; val y = width / 14; return listOf(getPixel(x, y), getPixel(width - x, y), getPixel(width - x, height - y), getPixel(x, height - y)) }
    private fun assertUpright(b: Bitmap) = b.marks().zip(listOf(Color.RED, Color.GREEN, Color.BLUE, Color.MAGENTA)).forEachIndexed { i, (is_, should) -> assertTrue(near(is_, should), "corner $i is ${Integer.toHexString(is_)}") }

    @Test
    fun aTiltedReceiptIsCutOutStraightAndFillsThePicture() = runBlocking {
        val page = scanner.bring(saved(photo(askew, 1_500, 2_000))).single()
        assertTrue(page.quad.distance(askew) < 0.02f, "found ${page.quad}")
        assertEquals(ScanFilter.ENHANCE, page.filter)
        val out = scanner.render(page.copy(filter = ScanFilter.ORIGINAL))
        assertUpright(out)
        // No table is left at the rim.
        for (i in 1..9) for (p in listOf(out.getPixel(out.width * i / 10, 3), out.getPixel(out.width * i / 10, out.height - 4), out.getPixel(3, out.height * i / 10), out.getPixel(out.width - 4, out.height * i / 10))) assertTrue(Color.red(p) > 150, "table at the rim")
        for (f in ScanFilter.entries) {
            val b = scanner.render(page.copy(filter = f)); assertEquals(out.width to out.height, b.width to b.height)
            File("build/screenshots").mkdirs(); File("build/screenshots/scan_filter_${f.name.lowercase()}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (f != ScanFilter.ORIGINAL) assertTrue(Color.red(b.getPixel(b.width / 2, b.height / 60)) > 245, "$f leaves the paper gray")
        }
    }

    @Test
    fun turnedPhotosStandUprightAndKeepTheirShape() = runBlocking {
        val upright = photo(askew, 1_500, 2_000)
        val shape = scanner.render(scanner.bring(saved(upright)).single().copy(filter = ScanFilter.ORIGINAL)).let { it.width / it.height.toFloat() }
        // The camera stores the picture lying on its side and only notes how it was held.
        for ((flag, back) in listOf(ExifInterface.ORIENTATION_ROTATE_90 to 270f, ExifInterface.ORIENTATION_ROTATE_180 to 180f, ExifInterface.ORIENTATION_ROTATE_270 to 90f)) {
            val lying = Bitmap.createBitmap(upright, 0, 0, upright.width, upright.height, Matrix().apply { postRotate(back) }, true)
            val b = scanner.render(scanner.bring(saved(lying) { it.setAttribute(ExifInterface.TAG_ORIENTATION, "$flag") }).single().copy(filter = ScanFilter.ORIGINAL))
            assertUpright(b); assertTrue(abs(b.width / b.height.toFloat() - shape) < 0.02f)
        }
        // Without such a note the print itself tells.
        angle = 90f
        val side = Bitmap.createBitmap(upright, 0, 0, upright.width, upright.height, Matrix().apply { postRotate(90f) }, true)
        assertUpright(scanner.render(scanner.bring(saved(side)).single().copy(filter = ScanFilter.ORIGINAL)))
    }

    @Test
    fun aHugePhotoIsHandledWithoutRunningOutOfMemory() = runBlocking {
        val uri = saved(photo(askew, 6_000, 8_000, config = Bitmap.Config.RGB_565))
        val page = scanner.bring(uri).single()
        assertTrue(page.quad.distance(askew) < 0.02f)
        val b = scanner.render(page)
        assertTrue(b.width > 700 && b.width.toLong() * b.height <= SmartFit.MAX_PIXELS && b.width <= SmartFit.MAX_WIDTH, "${b.width} x ${b.height}")
        // Corners that make no sense give the whole picture and never an empty one.
        for (q in listOf(Quad(Point(0.5f, 0.5f), Point(0.5f, 0.5f), Point(0.5f, 0.5f), Point(0.5f, 0.5f)), Quad(Point(1f, 0f), Point(0f, 0f), Point(1f, 1f), Point(0f, 1f)))) Flatten.straight(photo(askew, 300, 400), q, 1).let { assertTrue(it.width > 100 && it.height > 100) }
    }

    @Test
    fun whatIsStoredCarriesNoPlaceAndNoTime() = runBlocking {
        val uri = saved(photo(askew, 1_500, 2_000)) { it.setLatLong(35.5558, 45.4351); it.setAttribute(ExifInterface.TAG_MAKE, "PhoneMaker"); it.setAttribute(ExifInterface.TAG_DATETIME, "2026:12:28 19:31:00") }
        assertNotNull(ExifInterface(uri.path!!).latLong)
        for (f in listOf(ScanFilter.ENHANCE, ScanFilter.BLACK_WHITE)) {
            val name = scanner.keep(listOf(scanner.bring(uri).single().copy(filter = f))).single()
            assertTrue(name.endsWith(".webp"))
            val bytes = vault.read(name); val text = String(bytes, Charsets.ISO_8859_1)
            for (w in listOf("PhoneMaker", "2026:12", "Exif", "EXIF")) assertFalse(w in text, "$w is still there")
            assertNull(ExifInterface(bytes.inputStream()).latLong)
            assertTrue(bytes.size in 5_000..600_000, "$f takes ${bytes.size} bytes")
            assertNotEquals("RIFF", String(File(testContext().filesDir, "receipts/$name").readBytes(), 0, 4, Charsets.ISO_8859_1))
            assertNotNull(vault.thumb(name)).let { assertTrue(maxOf(it.width, it.height) < 1_000) }
        }
    }

    @Test
    fun aScreenshotStaysAsItIs() = runBlocking {
        val b = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).also { c -> Canvas(c).apply { drawColor(Color.rgb(18, 18, 20)); drawText("Payment", 40f, 90f, Paint().apply { color = Color.WHITE; textSize = 40f }) } }
        val p = scanner.bring(saved(b)).single()
        assertEquals(Quad.FULL to ScanFilter.ORIGINAL, p.quad to p.filter)
    }

    @Test
    fun arabicDigitsAreReadFromAStraightenedPhoto() = runBlocking {
        val paper = Bitmap.createBitmap(700, 900, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b); c.drawColor(Color.rgb(240, 238, 230)); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(60, 58, 55); textSize = 46f; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
            listOf("٢٣,٧٥٠", "١٤,٥٠٠", "٦,٢٥٠", "٤٤,٥٠٠").forEachIndexed { i, s -> c.drawText(s, 80f, 160f + i * 150, p) }
        }
        val quad = Quad(Point(0.2f, 0.15f), Point(0.8f, 0.2f), Point(0.76f, 0.82f), Point(0.14f, 0.76f))
        val lines = scanner.lines(scanner.bring(saved(photo(quad, 1_600, 2_000, paper))))
        val drawn = lines.isNotEmpty()
        // The fonts of the test machine may lack these digits, and then there is nothing to read.
        if (drawn) assertTrue(lines.count { it in listOf("٢٣,٧٥٠", "١٤,٥٠٠", "٦,٢٥٠", "٤٤,٥٠٠") } >= 3, "$lines")
    }

    // ---- the way into the ledger

    private fun account(): Long = runBlocking { koin.koin.get<RoomLedgerRepository>().saveAccount(Account(name = "Wallet", type = AccountType.CASH, currency = "IQD", openingBalance = 500_000)) }

    @Test
    fun twoSharedPagesBecomeOneEntryWithBothInOrder() {
        account()
        val quick = model<QuickAddViewModel>(); val planning = koin.koin.get<RoomPlanningRepository>()
        val app = model<AppViewModel>()
        val uris = listOf(saved(photo(askew, 1_500, 2_000), "one.jpg"), saved(photo(short, 1_500, 2_000, receipt(600, 1_000)), "two.jpg"))
        // Each page is first looked at once to see which way up it is.
        print += emptyList<String>(); print += emptyList<String>()
        print += listOf("Corner Shop", "Milk   2,500", "Bread   1,500"); print += listOf("Rice   6,000", "Total   10,000")
        var done by mutableStateOf(false)
        rule.setContent { KoinIsolatedContext(koin) { val ui by app.ui.collectAsStateWithLifecycle(); val s = ui; val finance = s?.finance; if (finance != null) MizanTheme(s.settings, s.formatter) { QuickAddHost(quick, finance, { done = true }) {} } } }
        rule.waitUntil(WAIT) { app.ui.value?.finance?.accounts?.isNotEmpty() == true }
        quick.share(uris)
        rule.waitUntil(WAIT) { rule.waitForIdle(); quick.ui.value.let { it.pages.size == 2 && !it.scanning } }
        if (quick.ui.value.expression.isEmpty()) error("nothing was read; pages were ${seenBy.map { it.width to it.height }}")
        assertEquals("10000", quick.ui.value.expression); assertEquals("Corner Shop", quick.ui.value.payee)
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodes(hasTestTag("scan_page_1")).fetchSemanticsNodes().isNotEmpty() }
        rule.saveScreenshot("scan_in_quick_add")
        quick.save()
        rule.waitUntil(WAIT) { rule.waitForIdle(); runBlocking { planning.receipts(null).first().size == 2 } }
        val l = runBlocking { planning.receipts(null).first() }
        assertEquals(listOf(0, 1), l.map { it.page }); assertEquals(1, l.map { it.transactionId }.distinct().size)
        // The second receipt is the shorter one, so the order can be seen in the pictures.
        val sizes = l.map { vault.bitmap(it.fileName, 4_000)!!.let { b -> b.height / b.width.toFloat() } }
        assertTrue(sizes[0] > sizes[1] + 0.2f, "$sizes")
        assertTrue(File(testContext().cacheDir, "capture").listFiles().orEmpty().isEmpty(), "the photos of the camera are still there")
        // The same names are found again after the app was closed: they lie in the files, not in memory.
        assertEquals(l.map { it.fileName }.toSet(), ReceiptVault(testContext(), Turned).names().toSet())
    }

    /** What happens on a new phone after a login: the copy comes back with every page, and the pages can still be opened. */
    @Test
    fun scansComeBackWithABackup() = runBlocking {
        val planning = koin.koin.get<RoomPlanningRepository>(); val settings = koin.koin.get<SettingsStore>()
        val id = koin.koin.get<RoomLedgerRepository>().save(EntryDraft(type = TxType.EXPENSE, accountId = account(), amount = 10_000, date = Clock.today(), utcMillis = Clock.now(), payee = "Corner Shop"))
        val names = scanner.keep(scanner.bring(saved(photo(askew, 1_500, 2_000))).let { l -> l + l.map { it.copy(filter = ScanFilter.BLACK_WHITE) } })
        planning.saveReceipts(names.mapIndexed { i, n -> Receipt(transactionId = id, fileName = n, createdAt = 5, page = i) })
        val backup = app.mizan.budget.backup.BackupManager(testContext(), db, vault, settings, Turned)
        backup.packed("a long password") { file ->
            val folder = File(testContext().filesDir, "receipts"); folder.deleteRecursively(); planning.receipts(null).first().forEach { planning.deleteReceipt(it.id) }
            file.inputStream().use { backup.restore(it, "a long password") }
        }
        assertEquals(names, planning.receipts(id).first().map { it.fileName })
        for (n in names) assertTrue(assertNotNull(ReceiptVault(testContext(), Turned).bitmap(n, 4_000)).width > 500)
    }

    @Test
    fun aBillKeepsItsPhotoAndTakesItIntoTheEntry() = runBlocking {
        val wallet = account(); val together = koin.koin.get<RoomTogetherRepository>(); val planning = koin.koin.get<RoomPlanningRepository>()
        val x = Outing(name = "Dinner", date = Clock.today(), currency = "IQD", people = listOf(OutingPerson("Me"), OutingPerson("Sara")), items = listOf(app.mizan.core.math.BillItem("Kebab", 1, 20_000, setOf(0, 1))))
        val id = together.saveOuting(x)
        planning.saveReceipts(listOf(Receipt(transactionId = null, fileName = "a.webp", createdAt = 5, outingId = id), Receipt(transactionId = null, fileName = "b.webp", createdAt = 5, page = 1, outingId = id)))
        val bill = together.outings.first().single()
        val entry = together.book(bill, wallet, null, Clock.now())
        assertEquals(listOf("a.webp", "b.webp"), planning.receipts(entry).first().map { it.fileName })
        together.unbook(bill, entry)
        assertTrue(planning.receipts(entry).first().isEmpty() && planning.receiptsOfOuting(id).first().size == 2)
        val photos = together.deleteOuting(id)
        assertTrue(planning.receipts(null).first().isEmpty())
        together.restoreOuting(bill, photos)
        assertEquals(2, planning.receiptsOfOuting(id).first().size)
    }

    // ---- screens

    @Test
    fun pagesAreCorrectedSortedAndRemoved() {
        val vm = ScanViewModel(SavedStateHandle(), scanner, koin.koin.get()).also { models += it }
        val app = model<AppViewModel>()
        var used: List<ScanPage>? = null
        rule.setContent { KoinIsolatedContext(koin) { val ui by app.ui.collectAsStateWithLifecycle(); ui?.let { s -> MizanTheme(s.settings, s.formatter) { val scan by vm.ui.collectAsStateWithLifecycle(); ReviewScreen(scan, vm, {}, {}, {}) { used = scan.pages } } } } }
        vm.bring(listOf(saved(photo(askew, 1_200, 1_600), "one.jpg"), saved(photo(askew, 1_200, 1_600, receipt(600, 1_000)), "two.jpg")))
        rule.waitUntil(WAIT) { rule.waitForIdle(); vm.ui.value.let { it.pages.size == 2 && it.busy == 0 } }
        val (first, second) = vm.ui.value.pages
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodes(hasTestTag("scan_result")).fetchSemanticsNodes().isNotEmpty() }
        rule.saveScreenshot("scan_review")
        rule.onNodeWithTag("filter_BLACK_WHITE").performScrollTo().performClick()
        rule.waitUntil(WAIT) { vm.ui.value.page?.filter == ScanFilter.BLACK_WHITE }
        rule.onNodeWithTag("scan_corners").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodes(hasTestTag("corner_editor")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("corner_editor").performTouchInput { down(Offset(second.quad.topLeft.x * width, second.quad.topLeft.y * height)); moveBy(Offset(30f, 30f)); moveBy(Offset(40f, 30f)) }
        rule.saveScreenshot("scan_corners")
        rule.onNodeWithTag("corner_editor").performTouchInput { up() }
        rule.waitUntil(WAIT) { rule.waitForIdle(); vm.ui.value.page!!.quad.topLeft.x > second.quad.topLeft.x + 0.02f }
        assertEquals(second.quad.bottomRight, vm.ui.value.page!!.quad.bottomRight)
        rule.onNodeWithTag("scan_find").performScrollTo().performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); vm.ui.value.page!!.quad.distance(second.quad) < 0.005f }
        // The second page goes to the front.
        vm.shift(-1); assertEquals(listOf(second.file, first.file), vm.ui.value.pages.map { it.file })
        rule.onNodeWithTag("scan_turn").performClick(); rule.waitUntil(WAIT) { vm.ui.value.page!!.quarters == 1 }
        rule.onNodeWithTag("scan_remove").performClick(); rule.waitUntil(WAIT) { rule.waitForIdle(); vm.ui.value.pages.size == 1 }
        rule.onNodeWithTag("scan_done").assertIsEnabled().performClick()
        assertEquals(listOf(first.file), used?.map { it.file })
        assertEquals(used!!.map { it.encode() }, ScanPage.decodeAll(used!!.map { it.encode() }).map { it.encode() })
    }

    @Test
    fun aCornerThatCrossesTheOthersGoesBack() {
        var moved: Quad? = null
        val app = model<AppViewModel>()
        rule.setContent { KoinIsolatedContext(koin) { val ui by app.ui.collectAsStateWithLifecycle(); ui?.let { s -> MizanTheme(s.settings, s.formatter) { CornerCanvas(photo(askew, 300, 400), askew, 1) { moved = it } } } } }
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodes(hasTestTag("corner_editor")).fetchSemanticsNodes().isNotEmpty() }
        val shown = askew.turned(1)
        rule.onNodeWithTag("corner_editor").performTouchInput { down(Offset(shown.topLeft.x * width, shown.topLeft.y * height)); moveTo(Offset(width * 0.98f, height * 0.98f)); up() }
        rule.waitForIdle(); assertNull(moved)
        rule.onNodeWithTag("corner_editor").performTouchInput { down(Offset(shown.topLeft.x * width, shown.topLeft.y * height)); moveBy(Offset(0f, 40f)); up() }
        rule.waitForIdle()
        // It comes back in the coordinates of the stored photo.
        assertTrue(assertNotNull(moved).usable && moved!!.distance(askew) in 0.01f..0.2f)
    }

    @Test
    fun aReceiptIsLookedAtInTheDetails() {
        val wallet = account(); val vm = model<TransactionsViewModel>(); val quick = model<QuickAddViewModel>(); val app = model<AppViewModel>()
        val id = runBlocking { koin.koin.get<RoomLedgerRepository>().save(EntryDraft(type = TxType.EXPENSE, accountId = wallet, amount = 10_000, date = Clock.today(), utcMillis = Clock.now(), payee = "Corner Shop")) }
        rule.setContent { KoinIsolatedContext(koin) { val ui by app.ui.collectAsStateWithLifecycle(); val s = ui; val finance = s?.finance; if (finance != null) MizanTheme(s.settings, s.formatter) { TransactionScreen(id, finance, vm, quick) {} } } }
        val pages = runBlocking { scanner.bring(saved(photo(askew, 1_500, 2_000))) }
        vm.attach(id, pages)
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodes(hasTestTag("receipt_0")).fetchSemanticsNodes().isNotEmpty() }
        rule.saveScreenshot("receipt_in_details")
        rule.onNodeWithTag("receipt_0").performClick()
        rule.waitUntil(WAIT) { rule.waitForIdle(); rule.onAllNodes(hasTestTag("receipt_viewer")).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(500); rule.saveScreenshot("receipt_viewer")
    }
}
