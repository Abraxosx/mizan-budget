package app.mizan.core.domain

/** [id] is the name CoinGecko uses. Tickers repeat, so a coin is always asked for by its id. */
data class Coin(val symbol: String, val name: String, val id: String)

/** A network whose public addresses can be looked up without any account. */
enum class Chain(val symbol: String, val title: String, val pattern: Regex) {
    BTC("BTC", "Bitcoin", Regex("(?:bc1[ac-hj-np-z02-9]{11,71}|[13][1-9A-HJ-NP-Za-km-z]{25,34})")),
    ETH("ETH", "Ethereum", Regex("0x[0-9a-fA-F]{40}")),
    BSC("BNB", "BNB Smart Chain", Regex("0x[0-9a-fA-F]{40}")),
    POLYGON("POL", "Polygon", Regex("0x[0-9a-fA-F]{40}")),
    TRON("TRX", "Tron", Regex("T[1-9A-HJ-NP-Za-km-z]{33}")),
    SOL("SOL", "Solana", Regex("[1-9A-HJ-NP-Za-km-z]{32,44}")),
    TON("TON", "TON", Regex("(?:[EUk0]Q[A-Za-z0-9_-]{46}|-?[01]:[0-9a-fA-F]{64})")),
    XRP("XRP", "XRP Ledger", Regex("r[1-9A-HJ-NP-Za-km-z]{24,34}")),
    LTC("LTC", "Litecoin", Regex("(?:ltc1[ac-hj-np-z02-9]{11,71}|[LM3][1-9A-HJ-NP-Za-km-z]{26,33})")),
    DOGE("DOGE", "Dogecoin", Regex("[DA9][1-9A-HJ-NP-Za-km-z]{25,34}"));

    companion object {
        /** The networks an address could belong to, the most likely first. */
        fun of(address: String): List<Chain> = entries.filter { it.pattern.matches(address.trim()) }.let { l -> if (l.size > 1 && SOL in l && address.length < 40) l.filter { it != SOL } else l }
    }
}

object Coins {
    val all: List<Coin> = """
        BTC|Bitcoin|bitcoin;ETH|Ethereum|ethereum;USDT|Tether|tether;USDC|USD Coin|usd-coin;BNB|BNB|binancecoin;SOL|Solana|solana;XRP|XRP|ripple;TRX|Tron|tron;TON|Toncoin|the-open-network;DOGE|Dogecoin|dogecoin
        ADA|Cardano|cardano;AVAX|Avalanche|avalanche-2;SHIB|Shiba Inu|shiba-inu;DOT|Polkadot|polkadot;LINK|Chainlink|chainlink;BCH|Bitcoin Cash|bitcoin-cash;LTC|Litecoin|litecoin;NEAR|NEAR Protocol|near;UNI|Uniswap|uniswap;ICP|Internet Computer|internet-computer
        POL|Polygon|polygon-ecosystem-token;DAI|Dai|dai;ETC|Ethereum Classic|ethereum-classic;APT|Aptos|aptos;SUI|Sui|sui;XLM|Stellar|stellar;ATOM|Cosmos|cosmos;FIL|Filecoin|filecoin;ARB|Arbitrum|arbitrum;OP|Optimism|optimism
        HBAR|Hedera|hedera-hashgraph;PEPE|Pepe|pepe;XMR|Monero|monero;VET|VeChain|vechain;INJ|Injective|injective-protocol;AAVE|Aave|aave;MKR|Maker|maker;ALGO|Algorand|algorand;KAS|Kaspa|kaspa;TAO|Bittensor|bittensor
        NOT|Notcoin|notcoin;FLOKI|Floki|floki;BONK|Bonk|bonk;WIF|dogwifhat|dogwifcoin;SEI|Sei|sei-network;STX|Stacks|blockstack;GRT|The Graph|the-graph;SAND|The Sandbox|the-sandbox;MANA|Decentraland|decentraland;CAKE|PancakeSwap|pancakeswap-token
        OKB|OKB|okb;CRO|Cronos|crypto-com-chain;HYPE|Hyperliquid|hyperliquid;PAXG|PAX Gold|pax-gold;WLD|Worldcoin|worldcoin-wld;FDUSD|First Digital USD|first-digital-usd
    """.trimIndent().split('\n', ';').map { it.trim().split('|') }.filter { it.size == 3 }.map { (s, n, id) -> Coin(s, n, id) }
    private val bySymbol = all.associateBy { it.symbol }
    fun find(symbol: String): Coin? = bySymbol[symbol.trim().uppercase()]
    fun search(text: String): List<Coin> = text.trim().lowercase().let { q -> if (q.isEmpty()) all.take(12) else all.filter { it.symbol.lowercase().startsWith(q) || q in it.name.lowercase() } }
}
