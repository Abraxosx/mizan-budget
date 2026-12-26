package app.mizan.budget.platform

import android.content.Context
import app.mizan.budget.BuildConfig

/**
 * Firebase is only on the classpath when google-services.json exists, so it is reached by
 * reflection. Reports are off until the person switches them on.
 */
object CrashReports {
    private var next: Thread.UncaughtExceptionHandler? = null

    /** Replaces every message, because messages can hold amounts, payees or notes. Only types and code lines stay. */
    fun scrub(t: Throwable, depth: Int = 0): Throwable =
        RuntimeException(t.javaClass.name, t.cause?.takeIf { depth < 5 && it !== t }?.let { scrub(it, depth + 1) }).apply { stackTrace = t.stackTrace }

    fun start(@Suppress("UNUSED_PARAMETER") context: Context) {
        if (!BuildConfig.HAS_FIREBASE) return
        next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error -> next?.uncaughtException(thread, scrub(error)) }
    }

    fun setEnabled(enabled: Boolean) {
        if (!BuildConfig.HAS_FIREBASE) return
        runCatching {
            val type = Class.forName("com.google.firebase.crashlytics.FirebaseCrashlytics")
            val instance = type.getMethod("getInstance").invoke(null)
            type.getMethod("setCrashlyticsCollectionEnabled", Boolean::class.javaPrimitiveType).invoke(instance, enabled)
        }
    }
}
