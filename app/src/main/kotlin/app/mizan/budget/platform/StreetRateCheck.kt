package app.mizan.budget.platform

import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.SettingsStore
import app.mizan.core.data.FxRepository
import app.mizan.core.math.Fx
import app.mizan.core.parsing.StreetChannel
import app.mizan.core.parsing.StreetRate
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Opens the public web page of a Telegram channel, as any browser would, and takes the dollar price from it. No account is involved. */
object StreetRateCheck {
    enum class Result { UPDATED, NO_PRICE, OFFLINE }

    private const val DOLLAR = "USD"
    private const val LARGEST_PAGE = 3_000_000
    /** The screen and the hourly check may ask at the same moment. */
    private val one = Mutex()

    suspend fun run(settings: SettingsStore, fx: FxRepository, load: suspend (String) -> String? = ::page): Result = one.withLock {
        val s = settings.now()
        val html = load(s.streetChannel) ?: return@withLock Result.OFFLINE
        val found = StreetChannel.read(html, official(fx, s.streetCurrency))
        // The channel may have been changed while the page was loading.
        if (found == null || settings.now().let { it.streetChannel != s.streetChannel || it.streetCurrency != s.streetCurrency }) { settings.update { it.copy(lastStreetAt = Clock.now()) }; return@withLock Result.NO_PRICE }
        take(settings, found)
        if (settings.now().streetUsed) use(settings, fx)
        Result.UPDATED
    }

    /** What the channel says right now, without saving anything. */
    suspend fun look(channel: String, currency: String, fx: FxRepository): Pair<Result, StreetRate?> {
        val html = page(channel) ?: return Result.OFFLINE to null
        val found = StreetChannel.read(html, official(fx, currency))
        return (if (found == null) Result.NO_PRICE else Result.UPDATED) to found
    }

    private suspend fun take(settings: SettingsStore, r: StreetRate) = settings.update {
        it.copy(street = r.perDollar, streetAt = r.postedAt, streetBefore = r.dayBefore ?: 0, streetClosed = r.closed, streetOthers = r.others.entries.joinToString(";") { (c, v) -> "$c=$v" }, lastStreetAt = Clock.now())
    }

    /** Counts the person's money at the market price from now on. Saved entries keep the rate they were written with. */
    suspend fun use(settings: SettingsStore, fx: FxRepository) {
        val s = settings.now()
        if (s.street <= 0 || s.streetCurrency == DOLLAR) return
        val now = fx.quotes().first().firstOrNull { it.manual && it.base == DOLLAR && it.quote == s.streetCurrency }
        if (now == null || now.rateNanos != s.street || now.date != Clock.today()) fx.setManual(DOLLAR, s.streetCurrency, s.street, Clock.today())
    }

    private suspend fun official(fx: FxRepository, currency: String): Long? = fx.quotes().first().filter { !it.manual && it.base == DOLLAR && it.quote == currency }.maxByOrNull { it.date }?.rateNanos

    fun others(s: AppSettings): Map<String, Long> = s.streetOthers.split(';').mapNotNull { x -> x.substringAfter('=', "").toLongOrNull()?.takeIf { it > 0 }?.let { x.substringBefore('=') to it } }.toMap()

    /** One unit of [code] in the local currency at the market. */
    fun local(s: AppSettings, code: String): Long? = others(s)[code]?.takeIf { s.street > 0 }?.let { runCatching { app.mizan.core.math.MoneyMath.mulDiv(it, s.street, Fx.SCALE) }.getOrNull() }

    private suspend fun page(channel: String): String? = withContext(Dispatchers.IO) {
        try { SecureHttp.get(StreetChannel.url(channel), mapOf("User-Agent" to "Mizan", "Accept" to "text/html")) { it.text() } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    private fun InputStream.text(): String {
        val out = ByteArrayOutputStream()
        val block = ByteArray(16_384)
        while (out.size() < LARGEST_PAGE) { val n = read(block); if (n < 0) break; out.write(block, 0, n) }
        return out.toString("UTF-8")
    }
}
