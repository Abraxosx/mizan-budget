package app.mizan.budget.platform

import app.mizan.budget.data.Clock
import app.mizan.budget.data.SettingsStore
import app.mizan.core.data.FxRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the rates fresh without anybody asking: when Mizan comes to the front, every few minutes while it stays there, and from
 * time to time in the background. The last known rates stay in use whenever something fails.
 */
object FreshRates {
    /** The market moves all day. */
    const val MARKET = 10 * 60_000L
    /** The public list changes once a day and asks not to be called too often. */
    const val LIST = 30 * 60_000L
    private val one = Mutex()

    /** False when something could not be reached. */
    suspend fun run(settings: SettingsStore, fx: FxRepository, now: Long = Clock.now(), metals: suspend () -> Boolean = { true }, street: suspend (SettingsStore, FxRepository) -> StreetRateCheck.Result = { s, f -> StreetRateCheck.run(s, f) }): Boolean = one.withLock {
        var well = true
        val s = settings.now()
        if (s.fxAuto && now - s.lastFxAt >= LIST) { if (refreshed(fx, s.baseCurrency)) settings.update { it.copy(lastFxAt = now) } else well = false }
        if (s.streetOn && now - s.lastStreetAt >= MARKET && street(settings, fx) == StreetRateCheck.Result.OFFLINE) well = false
        // Only for somebody who has looked at metal prices before.
        if (s.metalsAt > 0 && now - s.metalsAt >= LIST && !metals()) well = false
        well
    }

    private suspend fun refreshed(fx: FxRepository, base: String): Boolean = try { fx.refresh(base) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Diagnostics.error(app.mizan.core.domain.ErrorKind.RATES, e); false }
}
