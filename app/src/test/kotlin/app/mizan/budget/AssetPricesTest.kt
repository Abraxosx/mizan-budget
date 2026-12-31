package app.mizan.budget

import android.app.Application
import app.mizan.budget.data.Clock
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomWealthRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.platform.AssetUpdater
import app.mizan.budget.platform.ChainReader
import app.mizan.budget.platform.Exchange
import app.mizan.budget.platform.ExchangeKey
import app.mizan.budget.platform.ExchangeReader
import app.mizan.budget.platform.PriceSource
import app.mizan.budget.platform.SecureHttp
import app.mizan.budget.platform.Web
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.AssetKind
import app.mizan.core.domain.Chain
import app.mizan.core.domain.Holding
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Answers in the form the real services gave on 27 December 2026. */
object FakePrices : Web {
    var online = true
    override fun load(url: String, body: String?, headers: Map<String, String>): String = if (!online) throw IOException("offline") else when {
        "market_chart" in url -> """{"prices":[[1764547200000,40000.5],[1764633600000,41000]]}"""
        "coingecko" in url -> """[{"id":"bitcoin","name":"Bitcoin","current_price":50000,"market_cap":1000000000000,"market_cap_rank":1,"ath":126000,"price_change_percentage_24h":24.0,"price_change_percentage_24h_in_currency":25.0,"price_change_percentage_7d_in_currency":-20.0,"price_change_percentage_30d_in_currency":null,"price_change_percentage_1y_in_currency":100.0},{"id":"shiba-inu","current_price":3.19e-6,"price_change_percentage_24h":-1.5}]"""
        "coinbase" in url -> """{"data":{"currency":"USD","rates":{"BTC":"0.0000201","TON":"1.25","NOPE":"0"}}}"""
        "gold-api.com/price/XAU" in url -> """{"currency":"USD","name":"Gold","price":3110.34768,"symbol":"XAU"}"""
        "gold-api.com/price/XAG" in url -> """{"currency":"USD","name":"Silver","price":31.1034768,"symbol":"XAG"}"""
        "chart/AAPL" in url -> """{"chart":{"result":[{"meta":{"currency":"USD","symbol":"AAPL","regularMarketPrice":330.0,"regularMarketChangePercent":10.0,"longName":"Apple Inc."},"timestamp":[1735600000,1764500000,1766400000,1766900000],"indicators":{"quote":[{"close":[200.0,300.0,null,310.5]}]}}]}}"""
        "chart/VOD.L" in url -> """{"chart":{"result":[{"meta":{"currency":"GBp","regularMarketPrice":95.5}}]}}"""
        "chart/" in url -> throw SecureHttp.HttpException(404)
        "mempool" in url || "litecoinspace" in url -> """{"chain_stats":{"funded_txo_sum":1687988597,"spent_txo_sum":1287005839}}"""
        "ethereum-rpc" in url -> """[{"jsonrpc":"2.0","id":0,"result":"0x532c660391fc732d"},{"id":1,"result":"0x14ff86b8"},{"id":2,"result":"0x"}]"""
        "bsc-rpc" in url -> """[{"id":2,"result":"0x0"},{"id":0,"result":"0x26ccf950945b91e"},{"id":1,"result":"0x8ac7230489e80000"}]"""
        "trongrid" in url -> if ("Tempty" in url) """{"data":[]}""" else """{"data":[{"balance":1500000,"trc20":[{"TXXX":"5"},{"TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t":"250000000"}]}]}"""
        "solana" in url -> """[{"id":1,"result":{"value":40699364}},{"id":2,"result":{"value":[{"account":{"data":{"parsed":{"info":{"tokenAmount":{"amount":"3000000"}}}}}}]}},{"id":3,"result":{"value":[]}}]"""
        "toncenter" in url -> """{"ok":true,"result":"1593484656126613"}"""
        "ripple" in url -> """{"result":{"account_data":{"Balance":"40925799417"}}}"""
        "blockcypher" in url -> """{"final_balance":6223540467666}"""
        "binance" in url -> { require(headers["X-MBX-APIKEY"] == "k"); """{"balances":[{"asset":"BTC","free":"0.25","locked":"0.25"},{"asset":"USDT","free":"10.5","locked":"0"},{"asset":"X","free":"0","locked":"0"}]}""" }
        "bybit" in url -> """{"retCode":10003,"retMsg":"API key is invalid."}"""
        "okx" in url -> """{"code":"0","data":[{"details":[{"ccy":"TON","cashBal":"12.5"}]}]}"""
        else -> error(url)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AssetPricesTest {
    @Test
    fun pricesComeFromTheListsAsWholeNumbers() {
        val p = PriceSource(FakePrices)
        val c = p.coins()
        assertEquals(50_000_000_000_000, c.getValue("BTC").price)
        assertEquals(40_000_000_000_000, c.getValue("BTC").before)
        c.getValue("BTC").earlier!!.let { assertEquals(listOf(62_500_000_000_000, 0L, 25_000_000_000_000, 126_000_000_000_000, 1_000_000_000_000L, 1L), listOf(it.week, it.month, it.year, it.high, it.cap, it.rank.toLong())) }
        assertEquals(listOf(40_000_500_000_000, 41_000_000_000_000), p.coinYear("bitcoin").map { it.second })
        assertEquals(3_190, c.getValue("SHIB").price)
        assertEquals(800_000_000, c.getValue("TON").price)
        assertTrue("NOPE" !in c)
        assertEquals(100_000_000_000, p.metal("XAU").price)
        assertEquals(1_000_000_000, p.metal("XAG").price)
        assertEquals("Apple Inc.", p.stock("AAPL")!!.name)
        assertEquals(300_000_000_000, p.stock("AAPL")!!.before)
        assertEquals(listOf(200L, 300L, 310L), p.stock("AAPL")!!.days.map { it.second / 1_000_000_000 })
        assertEquals("GBP" to 955_000_000L, p.stock("VOD.L")!!.let { it.currency to it.price })
        assertNull(p.stock("../secret"))
    }

    @Test
    fun everyNetworkIsRead() {
        val r = ChainReader(FakePrices)
        assertEquals(mapOf("BTC" to 400_982_758L), r.read(Chain.BTC, "bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh"))
        assertEquals(mapOf("ETH" to 599_327_736L, "USDT" to 35_229_048_800L, "USDC" to 0L), r.read(Chain.ETH, EVM))
        assertEquals(1_000_000_000, r.read(Chain.BSC, EVM).getValue("USDT")) // ten dollars with 18 decimals
        assertEquals(mapOf("TRX" to 150_000_000L, "USDT" to 25_000_000_000L), r.read(Chain.TRON, "TJRabPrwbZy45sbavfcjinPJC18kjpRTv8"))
        assertEquals(mapOf("SOL" to 4_069_936L, "USDT" to 300_000_000L, "USDC" to 0L), r.read(Chain.SOL, "vines1vzrYbzLMRdu58ou5XTby4qAqVRLmqo36NKPTg"))
        assertEquals(159_348_465_612_661, r.read(Chain.TON, "EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N").getValue("TON"))
        assertEquals(4_092_579_941_700, r.read(Chain.XRP, "rEb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh").getValue("XRP"))
        assertEquals(6_223_540_467_666, r.read(Chain.DOGE, "DH5yaieqoZN36fDVciNyRueRGvGLR3mr7L").getValue("DOGE"))
        assertFailsWith<IllegalArgumentException> { r.read(Chain.BTC, "bc1q/../../x") }
    }

    @Test
    fun addressesFindTheirNetwork() {
        assertEquals(listOf(Chain.BTC), Chain.of("bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh"))
        assertEquals(listOf(Chain.ETH, Chain.BSC, Chain.POLYGON), Chain.of(EVM))
        assertEquals(Chain.TRON, Chain.of("TJRabPrwbZy45sbavfcjinPJC18kjpRTv8").first())
        assertEquals(listOf(Chain.TON), Chain.of("EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N"))
        assertEquals(emptyList(), Chain.of("witch collapse practice feed shame open despair creek road again ice least"))
    }

    @Test
    fun exchangesGetARightlySignedQuestion() {
        // The example from Binance's own documentation.
        assertEquals("c8db56825ae71d6d79447849e617115f4a920fa2acdcab2b053c4b2838bd6b71", ExchangeReader.hex(ExchangeReader.hmac("NhqPtmdSJYdKjVHjA7PZj4Mge3R5YNiP1e3UZjInClVN65XAbvqqM6A7H5fATj0j", "symbol=LTCBTC&side=BUY&type=LIMIT&timeInForce=GTC&quantity=1&price=0.1&recvWindow=5000&timestamp=1499827319559")))
        val r = ExchangeReader(FakePrices) { 1_700_000_000_000 }
        assertEquals(mapOf("BTC" to 50_000_000L, "USDT" to 1_050_000_000L), r.read(Exchange.BINANCE, ExchangeKey("k", "s")))
        assertEquals(mapOf("TON" to 1_250_000_000L), r.read(Exchange.OKX, ExchangeKey("k", "s", "p")))
        assertFailsWith<SecureHttp.HttpException> { r.read(Exchange.BYBIT, ExchangeKey("k", "s")) }
    }

    private fun world(block: suspend (MizanDatabase, RoomLedgerRepository, RoomWealthRepository, AssetUpdater, SettingsStore) -> Unit) = runBlocking {
        val db = inMemoryDatabase()
        val settings = SettingsStore(testContext())
        settings.clear()
        try {
            val fx = RoomFxRepository(db) { Clock.today() }
            val ledger = RoomLedgerRepository(db, fx, flowOf("USD")) { Clock.now() }
            val wealth = RoomWealthRepository(db, ledger)
            block(db, ledger, wealth, AssetUpdater(testContext(), wealth, ledger, fx, settings, FakePrices, NoSeal), settings)
        } finally { FakePrices.online = true; db.close(); settings.clear() }
    }

    @Test
    fun aLinkedWalletFollowsItsAddress() = world { _, ledger, wealth, assets, settings ->
        val id = ledger.saveAccount(Account(name = "Coins", type = AccountType.CRYPTO, currency = "USD"))
        assets.linkAddress(id, Chain.TRON, "TJRabPrwbZy45sbavfcjinPJC18kjpRTv8")
        assertEquals(setOf("TRX", "USDT"), wealth.holdingsNow().map { it.symbol }.toSet())
        assertFailsWith<LedgerException> { assets.linkAddress(id, Chain.TRON, "TJRabPrwbZy45sbavfcjinPJC18kjpRTv8") }
        // What was paid stays when the balance is read again.
        wealth.save(wealth.holdingsNow().first { it.symbol == "USDT" }.copy(cost = 250_00))
        assertTrue(assets.run())
        assertEquals(250_00, wealth.holdingsNow().first { it.symbol == "USDT" }.cost)
        assertTrue(settings.now().lastAssetsAt > 0)
        FakePrices.online = false
        assertTrue(!assets.run())
        assertEquals(2, wealth.holdingsNow().size)
        assets.unlink(wealth.holdingsNow()[0].source)
        assertEquals(0, wealth.holdingsNow().size)
    }

    @Test
    fun buyingMovesMoneyOnce() = world { _, ledger, wealth, assets, _ ->
        val bank = ledger.saveAccount(Account(name = "Bank", type = AccountType.BANK, currency = "USD", openingBalance = 100_000_00))
        val coins = ledger.saveAccount(Account(name = "Coins", type = AccountType.CRYPTO, currency = "USD"))
        val id = wealth.trade(Holding(accountId = coins, kind = AssetKind.CRYPTO, symbol = "BTC", name = "Bitcoin", quantity = 0), Holding.UNITS, 40_000_00, bank, 40_000_00, Clock.today())
        assets.run()
        suspend fun ledgerOf(a: Long) = ledger.balances().first().first { it.account.id == a }.current
        assertEquals(60_000_00, ledgerOf(bank))
        assertEquals(40_000_00, ledgerOf(coins))
        val h = wealth.holdingsNow().single()
        assertEquals(40_000_00 to 40_000_00, h.cost!!.toInt() to h.booked.toInt())
        assertEquals(50_000_00, ledgerOf(coins) + h.value() - h.booked)
        // Half is sold with a profit: the money arrives, half of the cost goes with it.
        wealth.trade(h, -Holding.UNITS / 2, 25_000_00, bank, 25_000_00, Clock.today())
        val left = wealth.holdingsNow().single { it.id == id }
        assertEquals(85_000_00, ledgerOf(bank))
        assertEquals(20_000_00, left.cost)
        assertEquals(25_000_00, ledgerOf(coins) + left.value() - left.booked)
        assertFailsWith<LedgerException> { wealth.trade(left, -Holding.UNITS, 1, null, 0, Clock.today()) }
    }

    private companion object { const val EVM = "0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045" }
}
