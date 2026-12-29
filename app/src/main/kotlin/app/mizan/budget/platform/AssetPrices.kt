package app.mizan.budget.platform

import android.content.Context
import android.util.Base64
import app.mizan.budget.data.AssetDayEntity
import app.mizan.budget.data.Clock
import app.mizan.budget.data.RoomWealthRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.security.KeystoreCipher
import app.mizan.budget.security.Sealer
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.data.LedgerRepository
import app.mizan.core.domain.AssetKind
import app.mizan.core.domain.Chain
import app.mizan.core.domain.Coins
import app.mizan.core.domain.Holding
import app.mizan.core.domain.Wealth
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.net.URLEncoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A request that a test can answer. The body is sent as JSON. */
fun interface Web {
    fun load(url: String, body: String?, headers: Map<String, String>): String

    companion object {
        val SECURE = Web { url, body, headers ->
            val h = mapOf("User-Agent" to "Mizan", "Accept" to "application/json") + (if (body != null) mapOf("Content-Type" to "application/json") else emptyMap()) + headers
            SecureHttp.request(if (body == null) "GET" else "POST", url, h, body?.let { b -> { it.write(b.toByteArray()) } }) { it.readBytes().decodeToString() }
        }
    }
}

data class Quote(val price: Long, val currency: String, val before: Long, val name: String = "")

/** Free public price lists. The list of coins is always the same one, so nobody learns which of them you own. */
class PriceSource(private val web: Web = Web.SECURE) {
    private fun get(url: String) = web.load(url, null, emptyMap())

    /** Dollars times 10^9, without floating point. */
    private fun nanos(text: String): Long = BigDecimal(text).movePointRight(9).setScale(0, RoundingMode.HALF_EVEN).toLong()
    private fun before(price: Long, percent: BigDecimal): Long = BigDecimal(price).divide(BigDecimal.ONE + percent.movePointLeft(2), 0, RoundingMode.HALF_EVEN).toLong()

    fun coins(): Map<String, Quote> {
        val out = HashMap<String, Quote>()
        // Two sources: the first also knows yesterday, the second knows more coins and steps in when the first is busy.
        runCatching {
            val o = JSONObject(get("https://api.coingecko.com/api/v3/simple/price?ids=" + Coins.all.joinToString(",") { it.id } + "&vs_currencies=usd&include_24hr_change=true"))
            for (c in Coins.all) o.optJSONObject(c.id)?.let { x -> if (x.has("usd")) nanos(x.get("usd").toString()).let { p -> if (p > 0) out[c.symbol] = Quote(p, "USD", x.optString("usd_24h_change").toBigDecimalOrNull()?.takeIf { it > BigDecimal(-99) }?.let { before(p, it) } ?: 0) } }
        }.onFailure { if (it !is IOException && it !is org.json.JSONException) throw it }
        val rates = runCatching { JSONObject(get("https://api.coinbase.com/v2/exchange-rates?currency=USD")).getJSONObject("data").getJSONObject("rates") }.getOrElse { e -> if (out.isEmpty()) throw IOException(e) else null }
        rates?.keys()?.forEach { s -> if (s !in out) rates.optString(s).toBigDecimalOrNull()?.takeIf { it.signum() > 0 }?.let { r -> runCatching { nanos(BigDecimal.ONE.divide(r, 18, RoundingMode.HALF_EVEN).toPlainString()) }.getOrNull()?.takeIf { it > 0 }?.let { out[s] = Quote(it, "USD", 0) } } }
        return out
    }

    /** One gram of the pure metal. [symbol] is XAU or XAG. */
    fun metal(symbol: String): Quote = Quote(Holding.perGram(nanos(JSONObject(get("https://api.gold-api.com/price/$symbol")).get("price").toString())), "USD", 0)

    fun stock(symbol: String): Quote? {
        if (!STOCK.matches(symbol)) return null
        val meta = JSONObject(get("https://query1.finance.yahoo.com/v8/finance/chart/$symbol?range=1d&interval=1d")).getJSONObject("chart").optJSONArray("result")?.optJSONObject(0)?.optJSONObject("meta") ?: return null
        // London quotes in pence.
        val pence = meta.optString("currency") == "GBp"
        val price = nanos(meta.get("regularMarketPrice").toString()).let { if (pence) it / 100 else it }
        return Quote(price, if (pence) "GBP" else meta.getString("currency"), meta.optString("regularMarketChangePercent").toBigDecimalOrNull()?.takeIf { it > BigDecimal(-99) }?.let { before(price, it) } ?: 0, meta.optString("longName").ifEmpty { meta.optString("shortName") })
    }

    companion object { val STOCK = Regex("[A-Z0-9][A-Z0-9.^=-]{0,14}") }
}

/** Reads what a public address holds. The address goes to a public explorer of that network and nowhere else. */
class ChainReader(private val web: Web = Web.SECURE) {
    private class Token(val symbol: String, val contract: String, val decimals: Int)

    /** Units times 10^8 for every coin found, also zero. */
    fun read(chain: Chain, address: String): Map<String, Long> {
        require(chain.pattern.matches(address)) { "not an address" }
        return when (chain) {
            Chain.BTC -> mapOf("BTC" to explorer("https://mempool.space/api/address/$address"))
            Chain.LTC -> mapOf("LTC" to explorer("https://litecoinspace.org/api/address/$address"))
            Chain.DOGE -> mapOf("DOGE" to JSONObject(get("https://api.blockcypher.com/v1/doge/main/addrs/$address/balance")).getLong("final_balance"))
            Chain.ETH -> evm("https://ethereum-rpc.publicnode.com", "ETH", address, listOf(Token("USDT", "0xdAC17F958D2ee523a2206206994597C13D831ec7", 6), Token("USDC", "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48", 6)))
            Chain.BSC -> evm("https://bsc-rpc.publicnode.com", "BNB", address, listOf(Token("USDT", "0x55d398326f99059fF775485246999027B3197955", 18), Token("USDC", "0x8AC76a51cc950d9822D68b83fE1Ad97B32Cd580d", 18)))
            Chain.POLYGON -> evm("https://polygon-bor-rpc.publicnode.com", "POL", address, listOf(Token("USDT", "0xc2132D05D31c914a87C6611C10748AEb04B58e8F", 6), Token("USDC", "0x3c499c542cEF5E3811e1192ce70d8cC03d5c3359", 6)))
            Chain.TRON -> JSONObject(get("https://api.trongrid.io/v1/accounts/$address")).getJSONArray("data").optJSONObject(0).let { o ->
                val tokens = o?.optJSONArray("trc20") ?: JSONArray()
                val usdt = (0 until tokens.length()).firstNotNullOfOrNull { i -> tokens.getJSONObject(i).optString("TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t").ifEmpty { null } }
                mapOf("TRX" to units(BigInteger.valueOf(o?.optLong("balance") ?: 0), 6), "USDT" to units(BigInteger(usdt ?: "0"), 6))
            }
            Chain.SOL -> JSONArray(web.load("https://solana-rpc.publicnode.com", rpc("getBalance", JSONArray().put(address)).let { a -> JSONArray().put(a.put("id", 1)).put(tokens(address, "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB").put("id", 2)).put(tokens(address, "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v").put("id", 3)) }.toString(), emptyMap())).let { a ->
                val answers = (0 until a.length()).associate { i -> a.getJSONObject(i).let { it.getInt("id") to it.getJSONObject("result").get("value") } }
                fun held(id: Int): Long = (answers[id] as JSONArray).let { l -> (0 until l.length()).sumOf { i -> units(BigInteger(l.getJSONObject(i).getJSONObject("account").getJSONObject("data").getJSONObject("parsed").getJSONObject("info").getJSONObject("tokenAmount").getString("amount")), 6) } }
                mapOf("SOL" to units(BigInteger(answers.getValue(1).toString()), 9), "USDT" to held(2), "USDC" to held(3))
            }
            Chain.TON -> mapOf("TON" to units(BigInteger(JSONObject(get("https://toncenter.com/api/v2/getAddressBalance?address=" + URLEncoder.encode(address, "UTF-8"))).getString("result")), 9))
            Chain.XRP -> JSONObject(web.load("https://s1.ripple.com:51234/", """{"method":"account_info","params":[{"account":"$address","ledger_index":"validated"}]}""", emptyMap())).getJSONObject("result").let { r -> mapOf("XRP" to units(BigInteger(r.optJSONObject("account_data")?.getString("Balance") ?: "0"), 6)) }
        }
    }

    private fun get(url: String) = web.load(url, null, emptyMap())
    private fun units(raw: BigInteger, decimals: Int): Long = BigDecimal(raw).movePointLeft(decimals).movePointRight(8).setScale(0, RoundingMode.DOWN).toLong()
    private fun explorer(url: String): Long = JSONObject(get(url)).getJSONObject("chain_stats").let { it.getLong("funded_txo_sum") - it.getLong("spent_txo_sum") }
    private fun rpc(method: String, params: JSONArray) = JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params)
    private fun tokens(owner: String, mint: String) = rpc("getTokenAccountsByOwner", JSONArray().put(owner).put(JSONObject().put("mint", mint)).put(JSONObject().put("encoding", "jsonParsed")))

    private fun evm(url: String, coin: String, address: String, tokens: List<Token>): Map<String, Long> {
        val asked = JSONArray().put(rpc("eth_getBalance", JSONArray().put(address).put("latest")).put("id", 0))
        tokens.forEachIndexed { i, t -> asked.put(rpc("eth_call", JSONArray().put(JSONObject().put("to", t.contract).put("data", "0x70a08231" + address.removePrefix("0x").lowercase().padStart(64, '0'))).put("latest")).put("id", i + 1)) }
        val a = JSONArray(web.load(url, asked.toString(), emptyMap()))
        val answers = (0 until a.length()).associate { i -> a.getJSONObject(i).let { it.getInt("id") to BigInteger(it.getString("result").removePrefix("0x").ifEmpty { "0" }, 16) } }
        return mapOf(coin to units(answers.getValue(0), 18)) + tokens.mapIndexed { i, t -> t.symbol to units(answers.getValue(i + 1), t.decimals) }
    }
}

enum class Exchange(val title: String, val passphrase: Boolean) { BINANCE("Binance", false), BYBIT("Bybit", false), OKX("OKX", true) }
data class ExchangeKey(val key: String, val secret: String, val phrase: String = "")

/** Reads balances with a key that may only read. The key is sealed by the Android Keystore and never leaves the phone except to the exchange. */
class ExchangeReader(private val web: Web = Web.SECURE, private val now: () -> Long = Clock::now) {
    fun read(x: Exchange, k: ExchangeKey): Map<String, Long> = when (x) {
        Exchange.BINANCE -> "omitZeroBalances=true&recvWindow=20000&timestamp=${now()}".let { q ->
            JSONObject(web.load("https://api.binance.com/api/v3/account?$q&signature=${hex(hmac(k.secret, q))}", null, mapOf("X-MBX-APIKEY" to k.key))).getJSONArray("balances").rows { it.getString("asset") to units(it.getString("free")) + units(it.getString("locked")) }
        }
        Exchange.BYBIT -> now().toString().let { at ->
            val q = "accountType=UNIFIED"
            val o = JSONObject(web.load("https://api.bybit.com/v5/account/wallet-balance?$q", null, mapOf("X-BAPI-API-KEY" to k.key, "X-BAPI-TIMESTAMP" to at, "X-BAPI-RECV-WINDOW" to "20000", "X-BAPI-SIGN" to hex(hmac(k.secret, at + k.key + "20000" + q)))))
            if (o.optInt("retCode", -1) != 0) throw SecureHttp.HttpException(401, o.optString("retMsg"))
            o.getJSONObject("result").getJSONArray("list").optJSONObject(0)?.getJSONArray("coin")?.rows { it.getString("coin") to units(it.getString("walletBalance")) }.orEmpty()
        }
        Exchange.OKX -> java.time.Instant.ofEpochMilli(now()).truncatedTo(java.time.temporal.ChronoUnit.MILLIS).let { t ->
            val at = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC).format(t)
            val path = "/api/v5/account/balance"
            val o = JSONObject(web.load("https://www.okx.com$path", null, mapOf("OK-ACCESS-KEY" to k.key, "OK-ACCESS-TIMESTAMP" to at, "OK-ACCESS-PASSPHRASE" to k.phrase, "OK-ACCESS-SIGN" to Base64.encodeToString(hmac(k.secret, at + "GET" + path), Base64.NO_WRAP))))
            if (o.optString("code") != "0") throw SecureHttp.HttpException(401, o.optString("msg"))
            o.getJSONArray("data").optJSONObject(0)?.getJSONArray("details")?.rows { it.getString("ccy") to units(it.getString("cashBal")) }.orEmpty()
        }
    }.filterValues { it > 0 }

    private fun JSONArray.rows(row: (JSONObject) -> Pair<String, Long>): Map<String, Long> = (0 until length()).map { row(getJSONObject(it)) }.groupBy({ it.first.uppercase() }, { it.second }).mapValues { it.value.sum() }
    private fun units(text: String): Long = (text.toBigDecimalOrNull() ?: BigDecimal.ZERO).movePointRight(8).setScale(0, RoundingMode.DOWN).toLong()

    companion object {
        fun hmac(secret: String, text: String): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")); doFinal(text.toByteArray()) }
        fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
    }
}

/** Keeps prices and linked balances fresh, and remembers what everything was worth each day. */
class AssetUpdater(
    context: Context,
    private val wealth: RoomWealthRepository,
    private val ledger: LedgerRepository,
    private val fx: FxRepository,
    private val settings: SettingsStore,
    web: Web = Web.SECURE,
    private val cipher: Sealer = KeystoreCipher(KeystoreCipher.FILES),
) {
    private val prices = PriceSource(web)
    private val chains = ChainReader(web)
    private val exchanges = ExchangeReader(web)
    private val file = File(context.noBackupFilesDir, "exchange.key")
    private val one = Mutex()

    private fun keys(): JSONObject = runCatching { JSONObject(String(cipher.decrypt(file.readBytes()))) }.getOrElse { JSONObject() }
    private fun key(x: Exchange): ExchangeKey? = keys().optJSONObject(x.name)?.let { ExchangeKey(it.getString("key"), it.getString("secret"), it.optString("phrase")) }

    /** Fresh quantities and prices. Returns false when nothing could be reached. */
    suspend fun run(): Boolean = one.withLock { withContext(Dispatchers.IO) {
        val before = wealth.holdingsNow()
        if (before.isEmpty()) return@withContext true
        var reached = false
        for ((source, l) in before.filter { it.linked }.groupBy { it.source }) if (attempt { wealth.sync(l[0].accountId, source, balances(source), ::coinName) }) reached = true
        val l = wealth.holdingsNow()
        val now = Clock.now()
        suspend fun put(h: Holding, q: Quote) = wealth.setPrice(h.id, q.price, q.currency, now, q.before)
        if (l.any { it.kind == AssetKind.CRYPTO }) if (attempt { val q = prices.coins(); for (h in l) if (h.kind == AssetKind.CRYPTO) q[h.symbol]?.let { put(h, it) } }) reached = true
        for ((kind, symbol) in listOf(AssetKind.GOLD to "XAU", AssetKind.SILVER to "XAG")) if (l.any { it.kind == kind }) if (attempt { val q = prices.metal(symbol); for (h in l) if (h.kind == kind) put(h, q.copy(before = yesterday(h, q.price))) }) reached = true
        for ((symbol, same) in l.filter { it.kind == AssetKind.STOCK }.groupBy { it.symbol }) if (attempt { prices.stock(symbol)?.let { q -> same.forEach { put(it, q) } } }) reached = true
        if (reached) { settings.update { it.copy(lastAssetsAt = now) }; remember() }
        reached
    } }

    /** What a gram of pure gold and silver costs now. The last known prices stay when it cannot be reached. */
    suspend fun metals(): Boolean = withContext(Dispatchers.IO) {
        var gold = 0L; var silver = 0L
        if (!attempt { gold = prices.metal("XAU").price; silver = prices.metal("XAG").price }) return@withContext false
        settings.update { it.copy(goldGram = gold, silverGram = silver, metalsAt = Clock.now()) }
        true
    }

    /** The metal list has no figure for the day before, so the last price of an earlier day is used. */
    private fun yesterday(h: Holding, price: Long): Long = if (h.price <= 0 || price <= 0) 0 else if (Clock.offset().let { o -> (h.priceAt + o) / DAY == (Clock.now() + o) / DAY }) h.priceBefore else h.price

    /** One figure a day for every account, so the curve of an account also shows how prices moved. */
    suspend fun remember() {
        val accounts = ledger.accounts().first()
        val base = settings.now().baseCurrency
        val holdings = wealth.holdingsNow()
        val rates = (accounts.map { it.currency } + holdings.map { it.priceCurrency } + base).distinct().let { l -> l.flatMap { a -> l.filter { it != a }.map { b -> (a to b) to fx.rate(a, b) } }.toMap() }
        val sums = Wealth.value(holdings, accounts, base) { a, b -> rates[a to b] }
        wealth.saveDays(sums.map { (id, s) -> AssetDayEntity(id, Clock.today(), s.extra) })
    }

    private fun coinName(symbol: String): String = Coins.find(symbol)?.name ?: symbol

    private fun balances(source: String): Map<String, Long> {
        val name = source.substringBefore(':')
        if (':' in source) return chains.read(Chain.valueOf(name), source.substringAfter(':'))
        val x = Exchange.valueOf(name)
        return exchanges.read(x, key(x) ?: throw LedgerException("Enter the key of the exchange again."))
    }

    suspend fun linkAddress(accountId: Long, chain: Chain, address: String) = link(accountId, "${chain.name}:${address.trim()}") {
        try { chains.read(chain, address.trim()) } catch (e: SecureHttp.HttpException) { throw LedgerException("This address was not found on the network.") }
    }

    suspend fun linkExchange(accountId: Long, x: Exchange, k: ExchangeKey) = link(accountId, x.name) {
        val found = try { exchanges.read(x, k) } catch (e: SecureHttp.HttpException) {
            throw LedgerException(if (e.code == 451 || e.code == 403) "This exchange does not answer in your country." else "The exchange refused this key. Check that it is complete, allowed to read, and not limited to other internet addresses.")
        }
        file.writeBytes(cipher.encrypt(keys().put(x.name, JSONObject().put("key", k.key).put("secret", k.secret).put("phrase", k.phrase)).toString().toByteArray()))
        found
    }

    private suspend fun link(accountId: Long, source: String, read: () -> Map<String, Long>) {
        withContext(Dispatchers.IO) {
            if (wealth.holdingsNow().any { it.source == source }) throw LedgerException("This is linked already.")
            val found = try { read() } catch (e: IOException) { throw LedgerException("No connection. Check your internet and try again.") } catch (e: org.json.JSONException) { throw LedgerException("The answer could not be read. Try again later.") }
            wealth.sync(accountId, source, found, ::coinName)
        }
        run()
    }

    suspend fun unlink(source: String) {
        wealth.unlink(source)
        if (':' !in source) withContext(Dispatchers.IO) { val k = keys(); k.remove(source); if (k.length() == 0) file.delete() else file.writeBytes(cipher.encrypt(k.toString().toByteArray())) }
    }

    /** Looks a share up before it is added, so a typo is noticed at once. */
    suspend fun stock(symbol: String): Quote = withContext(Dispatchers.IO) {
        try { prices.stock(symbol.trim().uppercase()) } catch (e: SecureHttp.HttpException) { null } catch (e: IOException) { throw LedgerException("No connection. Check your internet and try again.") } catch (e: org.json.JSONException) { null }
            ?: throw LedgerException("No price was found for this symbol. Shares outside the United States need an ending, for example 2222.SR.")
    }

    private suspend fun attempt(block: suspend () -> Unit): Boolean = try { block(); true } catch (e: CancellationException) { throw e } catch (_: Exception) { false }

    private companion object { const val DAY = 86_400_000L }
}
