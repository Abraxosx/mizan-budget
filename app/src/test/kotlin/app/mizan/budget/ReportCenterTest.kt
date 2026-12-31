package app.mizan.budget

import android.app.Application
import app.mizan.budget.account.AccountHttp
import app.mizan.budget.data.IdItemEntity
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.platform.ReportCenter
import app.mizan.budget.platform.SecureHttp
import app.mizan.core.domain.BugCategory
import app.mizan.core.domain.ErrorKind
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Reports wait in the database until there is a connection, and hold nothing they should not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReportCenterTest {
    private lateinit var db: MizanDatabase
    private lateinit var settings: SettingsStore
    private var offline = false
    private var token: String? = null
    private var woken = 0
    private val sent = ArrayList<Pair<Map<String, String>, JSONObject>>()
    private var answer = 200
    private val center by lazy {
        ReportCenter(testContext(), db, settings, { _, url, headers, body ->
            if (offline) throw IOException("no network")
            assertTrue(url.endsWith("/rest/v1/rpc/mizan_send"))
            if (answer != 200) throw SecureHttp.HttpException(answer)
            sent += headers to JSONObject(body!!.decodeToString()); ByteArray(0)
        }, { token }, { woken++ }, "https://fake.example", "public")
    }

    @Before fun start() { db = inMemoryDatabase(); settings = SettingsStore(testContext(), androidx.datastore.preferences.core.PreferenceDataStoreFactory.create { File(testContext().cacheDir, "s-${java.util.UUID.randomUUID()}.preferences_pb") }); listOf(Diagnostics.FILE, "diagnostic_pending.json", "diagnostic_seen").forEach { File(testContext().filesDir, it).delete() }; Diagnostics.open(testContext()); Diagnostics.allow(false); Thread.sleep(300) }
    @After fun end() = db.close()

    @Test
    fun aReportWaitsForTheConnection() = runBlocking<Unit> {
        offline = true
        assertFalse(center.report(center.draft(BugCategory.MATH, "The total is wrong"), named = false))
        assertEquals(1, center.waiting.first()); assertEquals(1, woken); assertTrue(sent.isEmpty())
        assertFalse(center.flush()); assertEquals(1, center.waiting.first())
        offline = false
        assertTrue(center.flush()); assertEquals(0, center.waiting.first())
        val (headers, x) = sent.single(); assertFalse("Authorization" in headers)
        assertEquals("bug", x.getString("p_kind")); assertEquals("The total is wrong", x.getJSONObject("p_body").getString("message")); assertEquals("MATH", x.getJSONObject("p_body").getString("category"))
        assertEquals(settings.reportId(), x.getString("p_install"))
        assertTrue(center.flush()); assertEquals(1, sent.size)
    }

    @Test
    fun aServerThatIsNotReadyLosesNothing() = runBlocking<Unit> {
        answer = 404
        assertFalse(center.report(center.draft(BugCategory.OTHER, "x"), named = false)); repeat(10) { center.flush() }
        assertEquals(1, center.waiting.first())
        answer = 200; assertTrue(center.flush()); assertEquals(1, sent.size)
        // What is refused for good does not wait forever.
        answer = 400; center.report(center.draft(BugCategory.OTHER, "y"), named = false); repeat(6) { center.flush() }; assertEquals(0, center.waiting.first())
    }

    @Test
    fun problemsLeaveOnlyWithAYes() = runBlocking<Unit> {
        Diagnostics.error(ErrorKind.OCR, IllegalStateException("Noori 45000")); center.collect(); center.started(); assertTrue(center.flush()); assertTrue(sent.isEmpty())
        settings.update { it.copy(crashReports = true) }
        offline = true; center.collect(); center.started(); center.flush(); assertTrue(sent.isEmpty())
        offline = false; assertTrue(center.flush())
        assertEquals(setOf("NON_FATAL", "EVENT"), sent.map { it.second.getJSONObject("p_body").getString("type") }.toSet())
        val all = sent.joinToString { it.second.toString() }; assertFalse("Noori" in all); assertFalse("45000" in all); assertTrue("ocr_failed" in all)
        settings.update { it.copy(crashReports = false) }; center.forget(ReportCenter.TELEMETRY)
        assertEquals("forget", sent.last().second.getString("p_kind"))
    }

    @Test
    fun theFiguresHoldNoNamesAndNothingOfTheVault() = runBlocking<Unit> {
        seedAccounts(db)
        db.documents().upsert(IdItemEntity(0, "PASSPORT", null, "SEALED-PASSPORT", "FRONT-PHOTO", "BACK-PHOTO", false, 1, 1))
        center.snapshot(); assertTrue(center.flush()); assertTrue(sent.isEmpty(), "nobody agreed")
        settings.update { it.copy(betaShare = true, driveBackup = true) }
        center.snapshot(); center.flush(); assertTrue(sent.isEmpty(), "no login")
        token = "secret-login"; center.snapshot(force = true); assertTrue(center.flush())
        val (headers, x) = sent.single(); assertEquals("Bearer secret-login", headers["Authorization"])
        val body = x.toString()
        for (s in listOf("SEALED-PASSPORT", "FRONT-PHOTO", "BACK-PHOTO", "secret-login", "My wallet", "Noori")) assertFalse(s in body, s)
        assertEquals(1, x.getJSONObject("p_body").getJSONArray("accounts").length()); assertEquals("CASH", x.getJSONObject("p_body").getJSONArray("accounts").getJSONObject(0).getString("type"))
    }

    private suspend fun seedAccounts(db: MizanDatabase) = app.mizan.budget.data.RoomLedgerRepository(db, app.mizan.budget.data.RoomFxRepository(db) { app.mizan.budget.data.Clock.today() }, kotlinx.coroutines.flow.flowOf("IQD"))
        .saveAccount(app.mizan.core.domain.Account(name = "My wallet", type = app.mizan.core.domain.AccountType.CASH, currency = "IQD"))
}
