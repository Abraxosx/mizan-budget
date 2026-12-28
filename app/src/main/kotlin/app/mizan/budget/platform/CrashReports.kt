package app.mizan.budget.platform

import app.mizan.budget.BuildConfig

/**
 * Firebase Crashlytics, the free collector of Google. It is only on the classpath when google-services.json exists, so it is
 * reached by reflection. Reports are off until the person switches them on, and it sees nothing but what [scrub] leaves.
 */
object CrashReports {
    private var next: Thread.UncaughtExceptionHandler? = null
    @Volatile private var on = false

    /** Replaces every message, because messages can hold amounts, payees or notes. Only types and code lines stay. */
    fun scrub(t: Throwable, depth: Int = 0): Throwable =
        RuntimeException(t.javaClass.name, t.cause?.takeIf { depth < 5 && it !== t }?.let { scrub(it, depth + 1) }).apply { stackTrace = t.stackTrace }

    fun start() {
        next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error -> Diagnostics.crash(error); next?.uncaughtException(thread, scrub(error)) }
    }

    fun setEnabled(enabled: Boolean) { on = enabled; call("setCrashlyticsCollectionEnabled", Boolean::class.javaPrimitiveType!!, enabled) }

    /** An error that was caught. */
    fun record(t: Throwable) { if (on) call("recordException", Throwable::class.java, scrub(t)) }

    /** The name of a screen or an action, as it stands in the log. */
    fun breadcrumb(name: String) { if (on) call("log", String::class.java, name) }

    private fun call(method: String, type: Class<*>, value: Any) {
        if (!BuildConfig.HAS_FIREBASE) return
        runCatching {
            val firebase = Class.forName("com.google.firebase.crashlytics.FirebaseCrashlytics")
            firebase.getMethod(method, type).invoke(firebase.getMethod("getInstance").invoke(null), value)
        }
    }
}
