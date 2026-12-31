package app.mizan.budget.platform

import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import app.mizan.budget.BuildConfig
import app.mizan.budget.account.AccountHttp
import app.mizan.budget.data.Clock
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.OutboxEntity
import app.mizan.budget.data.SettingsStore
import app.mizan.core.domain.BetaShare
import app.mizan.core.domain.BugCategory
import app.mizan.core.domain.BugReport
import app.mizan.core.domain.DeveloperExport
import app.mizan.core.domain.TelemetryEvent
import app.mizan.core.domain.TelemetryRecord
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Everything that goes to the developer passes through here: problems the app noticed, reports people write, and the figures of those who
 * take part in the beta. It waits in the encrypted database until there is a connection. The server only takes and never gives anything back.
 */
class ReportCenter(
    private val context: Context, private val db: MizanDatabase, private val settings: SettingsStore, private val http: AccountHttp = AccountHttp.SECURE,
    /** The login of the account, or null without one. */
    private val login: suspend () -> String? = { null },
    private val wake: () -> Unit = {},
    private val address: String = BuildConfig.ACCOUNT_URL, private val key: String = BuildConfig.ACCOUNT_KEY,
) {
    private val dao = db.outbox()
    private val one = Mutex()
    val configured: Boolean get() = address.isNotEmpty() && key.isNotEmpty()
    val waiting: Flow<Int> = dao.waiting(BUG)

    /** What the app noticed by itself. Without a yes nothing is kept for sending. */
    suspend fun collect() { val s = settings.now(); if (s.crashReports) for (r in Diagnostics.take()) put(TELEMETRY, r.id, r.fields(), named = s.betaShare) }

    /** Counts a start, so that the share of starts without a crash can be worked out for every version. */
    suspend fun started() {
        val s = settings.now()
        if (!s.crashReports) return
        val id = UUID.randomUUID().toString()
        put(TELEMETRY, id, Diagnostics.record(id, Clock.now(), TelemetryRecord.Type.EVENT, TelemetryEvent.APP_STARTED.key).fields(), named = s.betaShare)
    }

    fun draft(category: BugCategory, message: String, screenshot: String = ""): BugReport {
        val r = Diagnostics.record(UUID.randomUUID().toString(), Clock.now(), TelemetryRecord.Type.EVENT, "report")
        return BugReport(r.id, r.at, category, message, r.version, r.build, r.screen, r.theme, r.device, r.android, r.locale, r.online, Diagnostics.recent().joinToString("\n\n") { it.signature + "\n" + it.trace }.take(6_000), screenshot)
    }

    /** True when it has arrived, false when it waits for a connection. */
    suspend fun report(b: BugReport, named: Boolean): Boolean {
        put(BUG, b.id, b.fields(), named)
        flush()
        return dao.next().none { it.id == b.id }.also { if (!it) wake() }
    }

    private suspend fun put(kind: String, id: String, fields: Map<String, Any?>, named: Boolean) {
        check(BetaShare.isClean(fields)) { "not for sending" }
        dao.put(OutboxEntity(id, kind, DeveloperExport.json(mapOf("named" to named, "body" to fields)), Clock.now()))
    }

    /** The figures of somebody who takes part in the beta: once a day, and always only the newest state. */
    suspend fun snapshot(force: Boolean = false) {
        val s = settings.now()
        if (!s.betaShare || s.demo || !force && Clock.now() - s.lastBetaAt < NEARLY_A_DAY) return
        put(SNAPSHOT, SNAPSHOT, figures(), named = true)
        settings.update { it.copy(lastBetaAt = Clock.now()) }
    }

    /** Reads the columns that [BetaShare] names, and none besides. */
    suspend fun figures(): Map<String, Any?> = withContext(Dispatchers.IO) {
        val out = linkedMapOf<String, Any?>()
        for ((table, columns) in BetaShare.COLUMNS) out[table] = db.query("SELECT ${columns.joinToString { "`$it`" }} FROM `$table` ORDER BY rowid DESC LIMIT $MOST_ROWS", null).use { c ->
            buildList { while (c.moveToNext()) BetaShare.clean(table, columns.withIndex().associate { (i, n) -> n to if (c.isNull(i)) null else if (c.getType(i) == Cursor.FIELD_TYPE_INTEGER) c.getLong(i) else c.getString(i) })?.let(::add) }
        }
        val s = settings.now()
        out["preferences"] = mapOf("language" to s.language, "currency" to s.baseCurrency, "theme" to Diagnostics.theme, "simple" to s.simpleMode, "cards" to s.homeCards.filter { it !in s.hiddenCards }.map { it.name }, "bankAlerts" to s.alertsEnabled)
        out["appVersion"] = BuildConfig.VERSION_NAME; out["buildCode"] = BuildConfig.VERSION_CODE
        out
    }

    /** Takes back what was shared: nothing waits here any more, and the server deletes what it has from this login and this phone. */
    suspend fun forget(kind: String) {
        dao.clear(listOf(kind))
        put(FORGET, "$FORGET-$kind", mapOf("kind" to kind), named = true)
        if (!flush()) wake()
    }

    /** Sends what waits, the oldest first. True when nothing is left. */
    suspend fun flush(): Boolean = one.withLock { withContext(Dispatchers.IO) {
        if (!configured) return@withContext false
        for (x in dao.next()) {
            val o = JSONObject(x.body)
            val token = if (o.optBoolean("named")) try { login() } catch (e: CancellationException) { throw e } catch (_: Exception) { null } else null
            // The figures belong to a login. Without one they are not sent under any other name.
            if (token == null && x.kind == SNAPSHOT) { if (x.tries >= 4) dao.drop(x.id) else dao.tried(x.id); continue }
            // The body is already text and stays as it was checked.
            val body = JSONObject().put("p_kind", x.kind).put("p_install", settings.reportId()).put("p_body", o.getJSONObject("body")).toString()
            try {
                http.send("POST", "$address/rest/v1/rpc/mizan_send", buildMap { put("apikey", key); put("Content-Type", "application/json"); token?.let { put("Authorization", "Bearer $it") } }, body.toByteArray())
                dao.drop(x.id)
            } catch (e: SecureHttp.HttpException) {
                // The server is there and does not want it. After a few tries nobody waits for it any longer.
                val busy = e.code >= 500 || e.code == 404 || e.code == 429
                if (!busy && x.tries >= 4) dao.drop(x.id) else dao.tried(x.id)
                if (busy) return@withContext false
            } catch (e: IOException) { return@withContext false }
        }
        dao.next().isEmpty()
    } }

    /** For a report by hand, when the server cannot be reached or this build has none. */
    fun log(b: BugReport? = null): String = DeveloperExport.markdown("Mizan ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Diagnostics.recent(20), listOfNotNull(b?.copy(screenshot = "")))

    /** A picture somebody chose, drawn anew and small. Place, time and model that were in it are gone then. */
    suspend fun picture(uri: Uri): String? = withContext(Dispatchers.IO) { runCatching {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
        val o = BitmapFactory.Options().apply { inSampleSize = maxOf(1, maxOf(size.outWidth, size.outHeight) / 1_600) }
        val b = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } ?: return@runCatching null
        val part = minOf(1f, 1_280f / maxOf(b.width, b.height))
        val small = Bitmap.createScaledBitmap(b, maxOf(1, (b.width * part).toInt()), maxOf(1, (b.height * part).toInt()), true)
        listOf(80, 60, 40, 25).firstNotNullOfOrNull { q -> ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray().takeIf { it.size <= MOST_PICTURE } }?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
    }.getOrNull() }

    companion object {
        const val TELEMETRY = "telemetry"; const val BUG = "bug"; const val SNAPSHOT = "snapshot"; const val FORGET = "forget"
        private const val MOST_ROWS = 3_000
        private const val MOST_PICTURE = 300_000
        private const val NEARLY_A_DAY = 20 * 3_600_000L
    }
}
