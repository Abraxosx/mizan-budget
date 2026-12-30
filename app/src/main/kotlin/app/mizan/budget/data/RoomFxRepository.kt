package app.mizan.budget.data

import android.util.JsonReader
import app.mizan.budget.platform.SecureHttp
import app.mizan.core.data.FxQuote
import app.mizan.core.data.FxRepository
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import java.io.InputStreamReader
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Downloaded rates are stored against US dollars; other pairs are worked out from those. */
class RoomFxRepository(db: MizanDatabase, private val today: () -> CalendarDate) : FxRepository {
    private val dao = db.fx()

    override fun quotes(): Flow<List<FxQuote>> = dao.all().map { l -> l.map { FxQuote(it.base, it.quote, it.date, it.rateNanos, it.manual) } }.flowOn(Dispatchers.IO)

    override suspend fun rate(from: String, to: String, on: CalendarDate?): Long? {
        if (from == to) return Fx.SCALE
        val day = on ?: today()
        val direct = stored(from, to, day)
        val reverse = stored(to, from, day)
        // A manual rate in either direction beats a downloaded one.
        val best = listOfNotNull(direct?.let { it to false }, reverse?.let { it to true }).sortedByDescending { it.first.manual }.firstOrNull()
        if (best != null) return if (best.second) Fx.inverse(best.first.rateNanos) else best.first.rateNanos
        val pivotFrom = if (from == PIVOT) Fx.SCALE else stored(PIVOT, from, day)?.rateNanos ?: return null
        val pivotTo = if (to == PIVOT) Fx.SCALE else stored(PIVOT, to, day)?.rateNanos ?: return null
        return Fx.cross(pivotFrom, pivotTo)
    }

    override suspend fun rough(from: String, to: String): Long? {
        rate(from, to)?.let { return it }
        val day = today()
        suspend fun dollar(c: String) = if (c == PIVOT) Fx.SCALE else stored(PIVOT, c, day)?.rateNanos ?: stored(c, PIVOT, day)?.rateNanos?.let(Fx::inverse) ?: BuiltInRates.of(c)
        return Fx.cross(dollar(from) ?: return null, dollar(to) ?: return null)
    }

    private suspend fun stored(a: String, b: String, day: CalendarDate): FxRateEntity? = dao.latest(a, b, day) ?: dao.oldest(a, b)

    override suspend fun setManual(from: String, to: String, rateNanos: Long, date: CalendarDate) {
        dao.clearManual(from, to)
        dao.upsert(listOf(FxRateEntity(from, to, date, true, rateNanos)))
    }

    override suspend fun clearManual(from: String, to: String) = dao.clearManual(from, to)

    override suspend fun refresh(base: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            fun load(url: String) = runCatching { SecureHttp.get(url) { stream -> parse(JsonReader(InputStreamReader(stream, Charsets.UTF_8))) } }.getOrDefault(emptyMap())
            // The second list has fewer currencies, but it is better than old figures.
            val rates = load(URL).ifEmpty { load(SECOND) }
            if (rates.isEmpty()) return@runCatching false
            val day = today()
            dao.upsert(rates.map { (code, rate) -> FxRateEntity(PIVOT, code, day, false, rate) })
            true
        }.getOrDefault(false)
    }

    companion object {
        const val PIVOT = "USD"
        /** Free, needs no key and covers IQD. Its terms ask for the attribution shown on the rates screen. */
        const val URL = "https://open.er-api.com/v6/latest/USD"
        /** The rates of the European Central Bank, also free and without a key. The dinar is not among them. */
        const val SECOND = "https://api.frankfurter.dev/v1/latest?base=USD"
        const val ATTRIBUTION = "https://www.exchangerate-api.com"

        /** Reads the numbers as text, so no rate ever passes through floating point. */
        fun parse(json: JsonReader): Map<String, Long> {
            val out = HashMap<String, Long>()
            json.beginObject()
            while (json.hasNext()) {
                if (json.nextName() != "rates") { json.skipValue(); continue }
                json.beginObject()
                while (json.hasNext()) {
                    val code = json.nextName()
                    val nanos = BigDecimal(json.nextString()).movePointRight(9).setScale(0, RoundingMode.HALF_EVEN)
                    if (Currencies.find(code) != null && nanos.signum() > 0 && nanos < BigDecimal(Long.MAX_VALUE)) out[code] = nanos.toLong()
                }
                json.endObject()
            }
            json.endObject()
            return out
        }
    }
}
