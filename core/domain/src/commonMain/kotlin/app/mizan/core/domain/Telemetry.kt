package app.mizan.core.domain

/** Things that happen in the app, by name only. A name from this list is all that is ever written down about them. */
enum class TelemetryEvent(val key: String) {
    APP_STARTED("app_started"), ENTRY_SAVED("quick_add_saved"), SHORTCUT_LOGGED("shortcut_logged"), WIDGET_LOGGED("widget_logged"), UNDONE("undone"), ASSISTANT_ASKED("assistant_asked"), ASSISTANT_APPLIED("assistant_applied"),
    IMPORTED("import_done"), RECEIPT_READ("receipt_read"), BACKUP_SAVED("backup_saved"), RESTORED("backup_restored"), SHOPPING_DONE("shopping_done"),
}

/** Where something went wrong. */
enum class ErrorKind(val key: String) {
    CRASH("crash"), NATIVE_CRASH("native_crash"), NOT_RESPONDING("anr"), DATABASE("database"), CSV("csv_parse_failed"), OCR("ocr_failed"), ASSISTANT("assistant_failed"), DRIVE("drive_sync_failed"), ACCOUNT("account_sync_failed"),
    FAMILY("family_sync_failed"), BACKUP("backup_failed"), RATES("rates_failed"), OTHER("other"), SLOW("slow"),
}

/** One line of the log. [name] is a screen, an event or an [ErrorKind]; everything in [types] and [frames] is code, never data. */
data class DiagnosticEntry(val at: Long, val kind: Kind, val name: String, val types: List<String> = emptyList(), val frames: List<String> = emptyList(), val millis: Long? = null) {
    enum class Kind(val key: String) { SCREEN("screen"), ACTION("action"), ERROR("error") }
}

/** An error as the platform hands it over: the types from the outside in, and the code lines. Messages are not even asked for. */
class RawError(val types: List<String>, val frames: List<String>)

/** Takes what has passed the scrubber: the log on the phone, and the reports if the person allows them. */
fun interface TelemetrySink { fun write(entry: DiagnosticEntry) }

/**
 * The only door into the log and the crash reports. There is no way to hand it a sentence: events and kinds come from fixed lists,
 * screens are cut down to their name, and of an error only the names of types and code lines stay. Whatever does not look
 * exactly like code is thrown away, not repaired.
 */
class SanitizingTelemetryLogger(private val now: () -> Long, private val sink: TelemetrySink) {
    fun event(e: TelemetryEvent) = emit(DiagnosticEntry(now(), DiagnosticEntry.Kind.ACTION, e.key))

    /** [route] may carry a search text or a name after ? or /, so only its first word counts. */
    fun screen(route: String) { screenName(route)?.let { emit(DiagnosticEntry(now(), DiagnosticEntry.Kind.SCREEN, it)) } }

    fun error(kind: ErrorKind, e: RawError, at: Long = now()) = emit(DiagnosticEntry(at, DiagnosticEntry.Kind.ERROR, kind.key, types(e.types), frames(e.frames)))

    /** Something that took longer than it should. The duration is rounded, because nobody needs it to the millisecond. */
    fun slow(e: TelemetryEvent, millis: Long) = emit(DiagnosticEntry(now(), DiagnosticEntry.Kind.ERROR, ErrorKind.SLOW.key + "_" + e.key, millis = millis / 100 * 100))

    private fun emit(e: DiagnosticEntry) { if (isClean(e)) sink.write(e) }

    companion object {
        private const val MOST_TYPES = 5
        private const val MOST_FRAMES = 24
        private const val LONGEST = 180
        private val SCREEN = Regex("[a-z]{2,24}")
        private val NAME = Regex("[a-z_]{2,48}")
        /** A Java type: a package and a name. A single word could be anybody's, so it does not pass. Digits may only follow a letter, so no figure can pass as a type. */
        private val TYPE = Regex("""(?:[A-Za-z_$][A-Za-z_$]*\d{0,3}[A-Za-z_$]*\.)+[A-Za-z_$][A-Za-z_$]*\d{0,3}[A-Za-z_$]*(?:\$\d{1,3})*""")
        private val FRAME = Regex("""((?:[A-Za-z_$][A-Za-z0-9_$]*\.)+[A-Za-z_$<][A-Za-z0-9_$<>-]*)\((?:(SourceFile|[A-Za-z_$][A-Za-z0-9_$]*\.(?:kt|java))(?::(\d{1,6}))?|Native Method|Unknown Source(?::(\d{1,6}))?)\)""")
        private val GENERATED = Regex("""\$\$(?:Lambda|ExternalSyntheticLambda|InternalSyntheticLambda)[^.(]*""")
        private val CLEAN_FRAME = Regex("""(?:[A-Za-z_$][A-Za-z0-9_$]*\.)+[A-Za-z_$<][A-Za-z0-9_$<>-]*\((?:SourceFile|Native|[A-Za-z_$][A-Za-z0-9_$]*\.(?:kt|java))(?::\d{1,6})?\)""")

        fun screenName(route: String): String? = route.substringBefore('?').substringBefore('/').takeIf { SCREEN.matches(it) }
        fun types(raw: List<String>): List<String> = raw.map { GENERATED.replace(it.trim(), "") }.filter { it.length <= LONGEST && TYPE.matches(it) }.take(MOST_TYPES)

        /** "at a.b.C.m(File.kt:12)" becomes "a.b.C.m(File.kt:12)"; anything else, such as a message, is gone. */
        fun frames(raw: List<String>): List<String> = raw.mapNotNull { l ->
            // Newer Android versions put the name of a module before a slash.
            val line = GENERATED.replace(l.trim().removePrefix("at ").substringAfterLast('/'), "\\\$Lambda")
            FRAME.matchEntire(line)?.takeIf { line.length <= LONGEST }?.let { m -> m.groupValues[1] + "(" + (m.groupValues[2].ifEmpty { "Native" }) + (m.groupValues[3].ifEmpty { m.groupValues[4] }).let { if (it.isEmpty()) "" else ":$it" } + ")" }
        }.take(MOST_FRAMES)

        /** The last look before anything is written: every part has to be a name or a code line. */
        fun isClean(e: DiagnosticEntry): Boolean = NAME.matches(e.name) && e.types.all { TYPE.matches(it) && it.length <= LONGEST } && e.frames.all { CLEAN_FRAME.matches(it) && it.length <= LONGEST } && (e.millis == null || e.millis in 0..3_600_000)

        /** The model of the phone and the like: letters, digits and a few signs. */
        fun device(raw: String): String = raw.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in " .-_()+" }.trim().take(40)
    }
}

/** The log as a ring: when it is full, the oldest lines go. Errors stay longer than the steps before them. */
class DiagnosticRing(private val most: Int = 400, private val mostBytes: Int = 64_000) : TelemetrySink {
    private val entries = ArrayDeque<DiagnosticEntry>()
    private var bytes = 0
    private fun size(e: DiagnosticEntry) = 60 + e.name.length + e.types.sumOf { it.length + 3 } + e.frames.sumOf { it.length + 3 }

    override fun write(entry: DiagnosticEntry) {
        entries.addLast(entry); bytes += size(entry)
        while (entries.size > most || bytes > mostBytes) {
            val quiet = entries.indexOfFirst { it.kind != DiagnosticEntry.Kind.ERROR }
            val at = if (quiet >= 0 && quiet < entries.size - 40) quiet else 0
            bytes -= size(entries.removeAt(at))
        }
    }

    fun all(): List<DiagnosticEntry> = entries.toList()
    fun clear() { entries.clear(); bytes = 0 }
    /** The steps right before [at], for a report. */
    fun before(at: Long, count: Int = 12): List<String> = entries.filter { it.at <= at && it.kind != DiagnosticEntry.Kind.ERROR }.takeLast(count).map { it.kind.key + ":" + it.name }
}
