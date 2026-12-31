package app.mizan.budget.platform

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import androidx.annotation.RequiresApi
import app.mizan.budget.BuildConfig
import app.mizan.core.domain.DiagnosticEntry
import app.mizan.core.domain.DiagnosticRing
import app.mizan.core.domain.ErrorKind
import app.mizan.core.domain.RawError
import app.mizan.core.domain.SanitizingTelemetryLogger
import app.mizan.core.domain.TelemetryEvent
import app.mizan.core.domain.TelemetryRecord
import app.mizan.core.theme.Themes
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * The log of what the app did and where it failed. It stays on this phone, holds names of screens and lines of code and nothing
 * else, and everything enters through [SanitizingTelemetryLogger]. Reports leave the phone only when the person has allowed them.
 */
object Diagnostics {
    const val FILE = "diagnostic_log.json"
    private const val PENDING = "diagnostic_pending.json"
    private const val SEEN = "diagnostic_seen"
    private const val MOST_PENDING = 10
    private const val SLOW_START = 4_000L

    private val ring = DiagnosticRing()
    private val writer = Executors.newSingleThreadScheduledExecutor { Thread(it, "diagnostics").apply { isDaemon = true } }
    private var soon: ScheduledFuture<*>? = null
    @Volatile private var folder: File? = null
    /** Off until the person says yes. */
    @Volatile var allowed = false
        private set
    /** True when the last run ended in a crash that nobody was told about yet. */
    @Volatile var crashedBefore = false
        private set

    private val log = SanitizingTelemetryLogger(System::currentTimeMillis) { e ->
        synchronized(ring) { ring.write(e) }
        CrashReports.breadcrumb(e.kind.key + ":" + e.name)
        later()
    }

    /** The class names and code lines of an error. Its message is never looked at. */
    fun raw(t: Throwable): RawError {
        val chain = generateSequence(t) { it.cause?.takeIf { c -> c !== it } }.take(5).toList()
        // The innermost cause is where it really happened, so its lines come first.
        return RawError(chain.map { it.javaClass.name }, chain.last().stackTrace.map { it.toString() } + if (chain.size > 1) t.stackTrace.map { it.toString() } else emptyList())
    }

    fun event(e: TelemetryEvent) = log.event(e)
    fun screen(route: String) = log.screen(route)

    fun error(kind: ErrorKind, t: Throwable) {
        // No connection is not a fault of the app.
        if (t is CancellationException || generateSequence(t) { it.cause }.take(6).any { it is java.net.UnknownHostException || it is java.net.SocketException || it is java.net.SocketTimeoutException || it is javax.net.ssl.SSLException }) return
        log.error(kind, raw(t))
        CrashReports.record(t)
        remember()
        if (allowed) noticed()
    }

    /** Called with the time from the start of the process to the first page. */
    fun started(millis: Long) { log.event(TelemetryEvent.APP_STARTED); if (millis in SLOW_START..120_000) log.slow(TelemetryEvent.APP_STARTED, millis) }

    fun open(context: Context) {
        folder = context.filesDir
        val net = context.getSystemService(ConnectivityManager::class.java)
        online = { runCatching { net?.activeNetwork != null }.getOrDefault(false) }
        writer.execute {
            runCatching { synchronized(ring) { val now = ring.all(); ring.clear(); parse(File(context.filesDir, FILE)).forEach(ring::write); now.forEach(ring::write) } }
            val last = File(context.filesDir, SEEN).takeIf { it.exists() }?.readText()?.toLongOrNull() ?: 0L
            crashedBefore = synchronized(ring) { ring.all() }.any { it.name == ErrorKind.CRASH.key && it.at > last }
            if (Build.VERSION.SDK_INT >= 30) runCatching { exits(context, last) }
            runCatching { File(context.filesDir, SEEN).writeText("${System.currentTimeMillis()}") }
            save()
        }
    }

    /** What Android remembers about earlier runs: pages that stopped responding, and crashes in native code. */
    @RequiresApi(30)
    private fun exits(context: Context, last: Long) {
        for (x in context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 8)) {
            if (last == 0L || x.timestamp <= last) continue
            val kind = when (x.reason) { ApplicationExitInfo.REASON_ANR -> ErrorKind.NOT_RESPONDING; ApplicationExitInfo.REASON_CRASH_NATIVE -> ErrorKind.NATIVE_CRASH; else -> continue }
            // Only the main thread of our own process, and of that only what looks like a code line.
            val lines = if (kind != ErrorKind.NOT_RESPONDING) emptyList() else x.traceInputStream?.bufferedReader()?.useLines { l -> l.dropWhile { !it.startsWith("\"main\"") }.drop(1).takeWhile { it.isNotBlank() }.filter { it.trimStart().startsWith("at ") }.take(60).toList() }.orEmpty()
            log.error(kind, RawError(listOf("app.mizan." + if (kind == ErrorKind.NOT_RESPONDING) "NotResponding" else "NativeCrash"), lines), x.timestamp)
            remember()
        }
    }

    /** The app is going down: written at once, on the thread that failed. */
    fun crash(t: Throwable) {
        runCatching { log.error(ErrorKind.CRASH, raw(t)); remember(); save() }
    }

    /** The newest error waits in a file of its own until it is allowed to leave, or is thrown away. */
    private fun remember() {
        val dir = folder ?: return
        val e = synchronized(ring) { ring.all().lastOrNull { it.kind == DiagnosticEntry.Kind.ERROR } } ?: return
        val steps = synchronized(ring) { ring.before(e.at) }
        val o = JSONObject().put("id", UUID.randomUUID().toString()).put("at", e.at).put("kind", e.name).put("types", JSONArray(e.types)).put("frames", JSONArray(e.frames)).put("steps", JSONArray(steps))
            .put("version", BuildConfig.VERSION_NAME).put("build", BuildConfig.VERSION_CODE).put("screen", lastScreen()).put("theme", theme).put("online", online())
        synchronized(this) {
            val file = File(dir, PENDING)
            val all = runCatching { JSONArray(file.readText()) }.getOrElse { JSONArray() }
            if (all.length() < MOST_PENDING && (0 until all.length()).none { all.getJSONObject(it).let { x -> x.getString("kind") == e.name && x.getJSONArray("frames").toString() == o.getJSONArray("frames").toString() } }) replace(file, all.put(o).toString())
        }
    }

    /** The choice of the person. Whoever says no leaves nothing waiting. */
    fun allow(on: Boolean) { allowed = on; CrashReports.setEnabled(on) }

    fun forget() { crashedBefore = false; synchronized(this) { folder?.let { File(it, PENDING).delete() } } }

    /** What waits, taken out of its file. The caller keeps it in the database until it has arrived. */
    fun take(): List<TelemetryRecord> {
        val file = File(folder ?: return emptyList(), PENDING)
        crashedBefore = false
        val all = synchronized(this) { runCatching { JSONArray(file.readText()) }.getOrNull().also { file.delete() } } ?: return emptyList()
        return (0 until all.length()).mapNotNull { i ->
            runCatching {
                val o = all.getJSONObject(i); val kind = o.getString("kind")
                // Whoever changed the file by hand does not get past the check either.
                val e = DiagnosticEntry(o.getLong("at"), DiagnosticEntry.Kind.ERROR, kind, list(o, "types"), list(o, "frames")).takeIf(SanitizingTelemetryLogger::isClean) ?: return@runCatching null
                record(o.getString("id"), e.at, TelemetryRecord.typeOf(kind), kind, o.getString("version"), o.getInt("build"), SanitizingTelemetryLogger.screenName(o.optString("screen")) ?: "home", o.optString("theme"), o.optBoolean("online"), e.types, e.frames, list(o, "steps").filter { STEP.matches(it) })
            }.getOrNull()
        }
    }

    private val STEP = Regex("(screen|action):[a-z_]{2,48}")
    private val THEME = Regex("[a-z_]{2,40}")
    @Volatile var theme = "unknown"
        private set
    @Volatile private var online: () -> Boolean = { true }
    /** Told whenever an error was put aside, so that it can leave soon. */
    @Volatile var noticed: () -> Unit = {}

    /** The name of a theme that comes with the app. One that somebody made is only called their own. */
    fun look(id: String) { theme = if (Themes.of(id) != null) id else "own_theme" }

    fun record(
        id: String, at: Long, type: TelemetryRecord.Type, name: String, version: String = BuildConfig.VERSION_NAME, build: Int = BuildConfig.VERSION_CODE, screen: String = lastScreen(), look: String = theme, on: Boolean = online(),
        types: List<String> = emptyList(), frames: List<String> = emptyList(), steps: List<String> = emptyList(),
    ) = TelemetryRecord(
        id, at, type, name, version, build, screen, look.takeIf { THEME.matches(it) } ?: "unknown", SanitizingTelemetryLogger.device("${Build.MANUFACTURER} ${Build.MODEL}"), Build.VERSION.SDK_INT,
        Locale.getDefault().toLanguageTag().filter { it.isLetterOrDigit() || it == '-' }.take(20), on, types, frames, steps,
    )

    /** Where somebody was before the pages that lead to a report. */
    fun lastScreen(): String = synchronized(ring) { ring.all() }.lastOrNull { it.kind == DiagnosticEntry.Kind.SCREEN && it.name !in setOf("report", "settings", "tools", "security") }?.name ?: "home"

    /** The last errors of the log, for a report that somebody writes. */
    fun recent(most: Int = 5): List<TelemetryRecord> {
        val (errors, steps) = synchronized(ring) { ring.all().filter { it.kind == DiagnosticEntry.Kind.ERROR }.takeLast(most).let { l -> l to l.map { ring.before(it.at) } } }
        return errors.mapIndexed { i, e -> record("", e.at, TelemetryRecord.typeOf(e.name), e.name, types = e.types, frames = e.frames, steps = steps[i]) }
    }

    // ---- the file

    private fun later() { synchronized(writer) { if (soon?.isDone != false) soon = writer.schedule({ save() }, 3, TimeUnit.SECONDS) } }

    /** Everything as it may be shown to anyone. */
    fun text(): String = JSONObject()
        .put("app", BuildConfig.VERSION_NAME).put("code", BuildConfig.VERSION_CODE).put("android", Build.VERSION.SDK_INT).put("model", SanitizingTelemetryLogger.device("${Build.MANUFACTURER} ${Build.MODEL}"))
        .put("note", "Names of screens and lines of code only. No amounts, names, notes or accounts.")
        .put("entries", JSONArray(synchronized(ring) { ring.all() }.map(::json))).toString(1)

    private fun list(o: JSONObject, name: String) = o.optJSONArray(name)?.let { l -> List(l.length(), l::getString) }.orEmpty()

    private fun json(e: DiagnosticEntry) = JSONObject().put("at", e.at).put("kind", e.kind.key).put("name", e.name).apply {
        if (e.types.isNotEmpty()) put("types", JSONArray(e.types))
        if (e.frames.isNotEmpty()) put("frames", JSONArray(e.frames))
        e.millis?.let { put("millis", it) }
    }

    private fun save() { runCatching { replace(File(folder ?: return, FILE), text()) } }

    private fun replace(file: File, text: String) {
        val next = File(file.path + ".new")
        next.writeText(text)
        if (!next.renameTo(file)) { file.delete(); next.renameTo(file) }
    }

    /** Reads the file of the last run. Lines that somebody changed by hand have to pass the same check as new ones. */
    private fun parse(file: File): List<DiagnosticEntry> {
        if (!file.exists()) return emptyList()
        val a = JSONObject(file.readText()).getJSONArray("entries")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val kind = DiagnosticEntry.Kind.entries.firstOrNull { it.key == o.getString("kind") } ?: return@mapNotNull null
            DiagnosticEntry(o.getLong("at"), kind, o.getString("name"), list(o, "types"), list(o, "frames"), if (o.has("millis")) o.getLong("millis") else null).takeIf(SanitizingTelemetryLogger::isClean)
        }
    }
}
