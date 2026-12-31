package app.mizan.core.domain

/** What a report by a person is about. */
enum class BugCategory(val title: String) {
    CRASH("Crash or freeze"), MATH("Wrong math"), SYNC("Sync or cloud"), LOOK("Look and theme"), ASSISTANT("Assistant or scanner"), OTHER("Something else"),
}

/** One problem as the developer gets it. Everything in [trace] has passed [SanitizingTelemetryLogger]. */
data class TelemetryRecord(
    val id: String, val at: Long, val type: Type, val name: String, val version: String, val build: Int, val screen: String, val theme: String, val device: String, val android: Int, val locale: String, val online: Boolean,
    val types: List<String> = emptyList(), val frames: List<String> = emptyList(), val steps: List<String> = emptyList(),
) {
    enum class Type { CRASH, NON_FATAL, ANR, EVENT }

    val trace: String get() = (types + frames.map { "  at $it" }).joinToString("\n")

    /** The same failure at the same place, whoever had it. */
    val signature: String get() = if (types.isEmpty() && frames.isEmpty()) name else {
        val line = frames.firstOrNull { "app.mizan" in it } ?: frames.firstOrNull().orEmpty()
        name + ":" + types.lastOrNull().orEmpty().substringAfterLast('.') + "@" + line.substringBefore('(').substringAfter("app.mizan.")
    }

    fun fields(): Map<String, Any?> = linkedMapOf(
        "id" to id, "createdAt" to at, "type" to type.name, "name" to name, "appVersion" to version, "buildCode" to build, "screen" to screen, "themeId" to theme, "deviceModel" to device, "androidApi" to android, "locale" to locale, "isOnline" to online,
        "errorSignature" to signature, "stackTrace" to trace, "steps" to steps,
    )

    companion object {
        fun typeOf(kind: String): Type = when (kind) {
            ErrorKind.CRASH.key, ErrorKind.NATIVE_CRASH.key -> Type.CRASH
            ErrorKind.NOT_RESPONDING.key -> Type.ANR
            else -> Type.NON_FATAL
        }
    }
}

/** A report somebody wrote. */
data class BugReport(val id: String, val at: Long, val category: BugCategory, val message: String, val version: String, val build: Int, val screen: String, val theme: String, val device: String, val android: Int, val locale: String, val online: Boolean, val trace: String, val screenshot: String = "") {
    fun fields(): Map<String, Any?> = linkedMapOf(
        "id" to id, "createdAt" to at, "category" to category.name, "message" to message.trim().take(MOST), "appVersion" to version, "buildCode" to build, "lastScreen" to screen, "recentErrorTrace" to trace,
        "deviceInfo" to "$device, Android $android, $locale, theme $theme, ${if (online) "online" else "offline"}",
    ) + if (screenshot.isEmpty()) emptyMap() else mapOf("screenshot" to screenshot)

    companion object { const val MOST = 2_000 }
}

/**
 * What may leave the phone for the developer. It is a list of what is allowed, not of what is forbidden: a table or a column that is not
 * named here is never read. The IDs Vault, photos, files, notes, names, shops, passwords, PINs, tokens and keys are not named here.
 */
object BetaShare {
    val COLUMNS: Map<String, List<String>> = linkedMapOf(
        "accounts" to listOf("id", "type", "currency", "openingBalance", "archived", "includeInSafeToSpend", "savings"),
        "categories" to listOf("id", "parentId", "kind", "bucket", "icon", "archived"),
        "budgets" to listOf("id", "categoryIds", "limitAmount", "shareBps", "rollover"),
        "transactions" to listOf("id", "type", "accountId", "amount", "currency", "date", "categoryId", "status", "source"),
        "recurring" to listOf("id", "type", "amount", "categoryId", "frequency", "intervalCount", "nextDate", "autoPost", "subscription", "active", "foreignCurrency"),
        "installments" to listOf("id", "total", "count", "paid", "frequency", "every", "firstDue", "foreignCurrency"),
        "goals" to listOf("id", "kind", "target", "saved", "monthly", "due", "foreignCurrency"),
    )

    /** Names no field may have, at any depth. The last look before anything is written down for sending. */
    private val FORBIDDEN = Regex("""vault|passw|token|secret|^pin$|recovery|sealed|key$|session|cardtail|cardnumber|document|passport|licen[cs]e|iban|^front$|^back$|photo|payee|^notes?$|email|phone""", RegexOption.IGNORE_CASE)

    fun isClean(x: Any?): Boolean = when (x) {
        is Map<*, *> -> x.all { (k, v) -> !FORBIDDEN.containsMatchIn(k.toString().replace("_", "")) && isClean(v) }
        is Iterable<*> -> x.all(::isClean)
        else -> true
    }

    /** Only the allowed columns of an allowed table. Anything else is dropped, also when a caller asks for it. */
    fun clean(table: String, row: Map<String, Any?>): Map<String, Any?>? = COLUMNS[table]?.let { c -> c.filter { it in row }.associateWith { row[it] } }
}

/** Writes reports for reading and for other programs. */
object DeveloperExport {
    fun json(x: Any?): String = when (x) {
        null -> "null"
        is Boolean, is Int, is Long -> x.toString()
        is Map<*, *> -> x.entries.joinToString(",", "{", "}") { (k, v) -> quote(k.toString()) + ":" + json(v) }
        is Iterable<*> -> x.joinToString(",", "[", "]") { json(it) }
        else -> quote(x.toString())
    }

    private fun quote(s: String) = buildString {
        append('"')
        for (c in s) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c < ' ') append("\\u").append(c.code.toString(16).padStart(4, '0')) else append(c)
        }
        append('"')
    }

    /** What people wrote first, then the failures: the most frequent on top, the same one only once with its count. */
    fun markdown(title: String, records: List<TelemetryRecord>, bugs: List<BugReport> = emptyList()): String = buildString {
        append("# ").append(line(title)).append("\n")
        if (bugs.isNotEmpty()) append("\n## Reports\n")
        for (b in bugs.sortedByDescending { it.at }) {
            append("\n### ").append(b.category.title).append("\n\n").append(b.message.trim().lines().joinToString("\n") { "> $it" }).append("\n\n")
            append("- App: ${line(b.version)} (${b.build})\n- Screen: ${line(b.screen)}\n- Device: ${line(b.device)}, Android ${b.android}, ${line(b.locale)}\n- Theme: ${line(b.theme)}\n- Online: ${if (b.online) "yes" else "no"}\n")
            if (records.isEmpty() && b.trace.isNotBlank()) append(code(b.trace))
        }
        val failures = records.filter { it.type != TelemetryRecord.Type.EVENT }.groupBy { it.signature }.values.sortedWith(compareByDescending<List<TelemetryRecord>> { it.size }.thenByDescending { l -> l.maxOf { it.at } })
        append("\n## Problems\n")
        if (failures.isEmpty()) append("\nNone.\n")
        for (l in failures) {
            val x = l.maxBy { it.at }
            append("\n### ${line(x.signature)}\n\n- Type: ${x.type}\n- Times: ${l.size}\n- App: ${line(x.version)} (${x.build})\n- Screen: ${line(x.screen)}\n- Device: ${line(x.device)}, Android ${x.android}\n")
            if (x.steps.isNotEmpty()) append("- Before it: ${x.steps.joinToString(", ") { line(it) }}\n")
            if (x.trace.isNotBlank()) append(code(x.trace))
        }
    }

    private fun line(s: String) = s.replace('\n', ' ')
    private fun code(s: String) = "\n```\n" + s.replace("```", "'''") + "\n```\n"
}
