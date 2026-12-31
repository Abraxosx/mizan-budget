package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CurrencyBitcoin
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Paid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.platform.Exchange
import app.mizan.budget.platform.ExchangeKey
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.ConfirmDialog
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.DeltaChip
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.RingChart
import app.mizan.budget.ui.RingSlice
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Segments
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.AssetKind
import app.mizan.core.domain.Chain
import app.mizan.core.domain.Coins
import app.mizan.core.domain.Holding
import app.mizan.core.domain.HoldingView
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import app.mizan.core.parsing.AmountParser
import kotlinx.collections.immutable.toImmutableList

internal fun kindName(k: AssetKind) = when (k) { AssetKind.CRYPTO -> "Crypto"; AssetKind.GOLD -> "Gold"; AssetKind.SILVER -> "Silver"; AssetKind.STOCK -> "Shares and funds"; AssetKind.PROPERTY -> "Property"; AssetKind.VEHICLE -> "Vehicle"; AssetKind.OTHER -> "Something else" }
internal fun kindIcon(k: AssetKind) = when (k) { AssetKind.CRYPTO -> Icons.Rounded.CurrencyBitcoin; AssetKind.GOLD -> Icons.Rounded.Diamond; AssetKind.SILVER -> Icons.Rounded.Paid; AssetKind.STOCK -> Icons.Rounded.TrendingUp; AssetKind.PROPERTY -> Icons.Rounded.Home; AssetKind.VEHICLE -> Icons.Rounded.DirectionsCar; AssetKind.OTHER -> Icons.Rounded.Inventory2 }
internal fun kindColor(k: AssetKind): Long = when (k) { AssetKind.CRYPTO -> 0xFFC4683C; AssetKind.GOLD -> 0xFFB0892F; AssetKind.SILVER -> 0xFF5F6F79; AssetKind.STOCK -> 0xFF2B6CB0; AssetKind.PROPERTY -> 0xFF0F766E; AssetKind.VEHICLE -> 0xFF7A6BC4; AssetKind.OTHER -> 0xFF577590 }

/** "0.05", never "0.05000000". */
fun plainUnits(v: Long): String = AmountParser.toPlain(v, 8).trimEnd('0').trimEnd('.')

private fun amountOf(h: Holding, f: Formatter): String = when (h.kind) {
    AssetKind.GOLD, AssetKind.SILVER -> f.t("%1 g", f.digits(plainUnits(h.quantity))) + if (h.kind == AssetKind.GOLD) " · " + f.t("%1 karat", f.digits("${h.karat}")) else ""
    AssetKind.PROPERTY, AssetKind.VEHICLE, AssetKind.OTHER -> if (h.quantity == Holding.UNITS) "" else f.digits(plainUnits(h.quantity))
    else -> f.digits(plainUnits(h.quantity)) + " " + h.symbol
}

/** Everything with a price, wherever it is kept. */
@Composable
fun InvestmentsScreen(s: FinanceState, vm: WealthViewModel, gold: Boolean = false, onBack: () -> Unit, go: (String) -> Unit = {}) {
    val trades by vm.trades.collectAsStateWithLifecycle()
    val market by vm.market.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val watched by vm.watched.collectAsStateWithLifecycle()
    var watching by remember { mutableStateOf<app.mizan.core.domain.AssetWatch?>(null) }
    var span by rememberSaveable { mutableStateOf(app.mizan.core.domain.Span.DAY) }
    val f = fmt
    val busy by vm.busy.collectAsStateWithLifecycle()
    val views = remember(s.assets) { s.assets.values.flatMap { it.views }.sortedByDescending { it.base } }
    var adding by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    var opened by remember { mutableStateOf<HoldingView?>(null) }
    LaunchedEffect(Unit) { vm.refresh(quiet = true) }
    Screen(t("Investments"), onBack, help = HelpPage.INVESTMENTS, add = AddAction("Add", "add_asset") { adding = true }, actions = {
        if (views.isNotEmpty()) IconButton({ vm.refresh(quiet = false) }, enabled = !busy) { Icon(Icons.Rounded.Refresh, t("Update prices")) }
    }) { inner ->
        ScreenList(inner) {
            if (busy) item(key = "busy") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            // Somebody who asked for the price of gold sees it first.
            if (gold) item(key = "metals") { androidx.compose.foundation.layout.Box(Modifier.testTag("gold_first")) { MetalCard(s, org.koin.androidx.compose.koinViewModel()) } }
            if (views.isEmpty()) {
                item(key = "none") { EmptyState(Icons.Rounded.TrendingUp, t("Nothing here yet"), t("Add coins, gold, shares, a home or a car. Prices of coins, gold and shares update by themselves, for free.")) }
                if (!gold) item(key = "metals") { MetalCard(s, org.koin.androidx.compose.koinViewModel()) }
                item(key = "watch") { WatchCard(watched, market, vm) { watching = it } }
                if (trades.isNotEmpty()) item(key = "log") { TradeLog(trades, vm) }
                item(key = "link") { SectionCard { app.mizan.budget.ui.NavRow(t("Link a wallet or an exchange"), Icons.Rounded.Link, t("Mizan reads the balance and never moves money")) { linking = true } } }
                return@ScreenList
            }
            item(key = "total") {
                PortfolioHero(s, views, trades, market, span, go) { span = it }
            }
            item(key = "curve") { PortfolioCurve(s, views, trades, history, span, vm, busy) }
            item(key = "stats") { PortfolioStats(s, views, trades) }
            val kinds = views.groupBy { it.holding.kind }.mapValues { (_, l) -> l.sumOf { it.base } }.filterValues { it > 0 }
            val slices = (if (kinds.size > 1) kinds.map { (k, v) -> RingSlice(k.ordinal.toLong(), f.t(kindName(k)), v, androidx.compose.ui.graphics.Color(kindColor(k))) } else views.filter { it.base > 0 }.take(7).mapIndexed { i, v -> RingSlice(v.holding.id, v.holding.symbol.ifEmpty { v.holding.name }, v.base, app.mizan.budget.ui.ChartPalette[i % app.mizan.budget.ui.ChartPalette.size]) })
            if (slices.size > 1) item(key = "ring") {
                SectionCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        RingChart(slices.toImmutableList(), size = 130.dp) {}
                        Column(Modifier.weight(1f)) { val all = slices.sumOf { it.amount }; slices.forEach { x -> Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { app.mizan.budget.ui.LegendDot(x.color); Text(x.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1); Text(f.percent(MoneyMath.ratioBps(x.amount, all) ?: 0), style = MaterialTheme.typography.labelLarge) } } }
                    }
                }
            }
            views.groupBy { it.holding.accountId }.forEach { (account, l) ->
                item(key = "a$account") { SectionCard { CardTitle(s.account(account)?.name.orEmpty()); l.forEach { v -> HoldingRow(v, s) { opened = v } } } }
            }
            item(key = "watch") { WatchCard(watched, market, vm) { watching = it } }
            if (trades.isNotEmpty()) item(key = "log") { TradeLog(trades, vm) }
            if (!gold) item(key = "metals") { MetalCard(s, org.koin.androidx.compose.koinViewModel()) }
            item(key = "link") { SectionCard { app.mizan.budget.ui.NavRow(t("Link a wallet or an exchange"), Icons.Rounded.Link, t("Mizan reads the balance and never moves money")) { linking = true } } }
            item(key = "time") { Hint((if (s.settings.lastAssetsAt > 0) t("Prices from %1.", f.date(CalendarDate.fromUtcMillis(s.settings.lastAssetsAt, Clock.offset())) + " " + f.time(s.settings.lastAssetsAt, Clock.offset())) + " " else "") + t("They come from free public lists and can be a few minutes old.")) }
        }
    }
    if (adding) HoldingForm(null, s, vm) { adding = false }
    watching?.let { w -> WatchForm(w, vm, market) { watching = null } }
    if (linking) LinkForm(null, s, vm) { linking = false }
    opened?.let { v -> HoldingSheet(v, s, vm) { opened = null } }
}

/** The holdings of one account, on its own page. */
@Composable
fun HoldingsCard(s: FinanceState, a: Account, vm: WealthViewModel) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    var opened by remember { mutableStateOf<HoldingView?>(null) }
    LaunchedEffect(a.id) { vm.refresh(quiet = true) }
    val views = s.assets[a.id]?.views.orEmpty()
    SectionCard {
        CardTitle(t("What is inside"))
        if (views.isEmpty()) Hint(t("Add what you own and its price updates by itself."))
        views.forEach { v -> HoldingRow(v, s) { opened = v } }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ adding = true }) { Text(t("Add")) }
            if (a.type == AccountType.CRYPTO) OutlinedButton({ linking = true }) { Text(t("Link a wallet or an exchange")) }
        }
    }
    if (adding) HoldingForm(a, s, vm) { adding = false }
    if (linking) LinkForm(a, s, vm) { linking = false }
    opened?.let { v -> HoldingSheet(v, s, vm) { opened = null } }
}

@Composable
private fun HoldingRow(v: HoldingView, s: FinanceState, onClick: () -> Unit) {
    val f = fmt
    val h = v.holding
    ListRow(
        h.name.ifBlank { h.symbol }, onClick = onClick, subtitle = listOf(amountOf(h, f), if (h.linked) f.t("linked") else "").filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { null },
        leading = { IconTile(kindIcon(h.kind), kindColor(h.kind)) },
        trailing = { Column(horizontalAlignment = Alignment.End) { Text(app.mizan.budget.ui.sectionMoney(s, "investments", v.value, s.account(h.accountId)?.currency ?: s.settings.baseCurrency), style = MaterialTheme.typography.titleSmall); if (h.changeBps != null) DeltaChip(h.changeBps, goodWhenUp = true) else if (h.kind.live && h.price == 0L) Hint(f.t("no price yet")) } },
    )
}

/** What one holding cost and earned, with buying more and selling. */
@Composable
private fun HoldingSheet(v: HoldingView, s: FinanceState, vm: WealthViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val h = v.holding
    val currency = s.account(h.accountId)?.currency ?: s.settings.baseCurrency
    var trade by rememberSaveable { mutableStateOf(0) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var unlinking by rememberSaveable { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf(false) }
    if (moving) { ShiftForm(v, s, vm) { moving = false; onDismiss() }; return }
    if (editing) { HoldingForm(s.account(h.accountId), s, vm, h) { editing = false; onDismiss() }; return }
    if (trade != 0) { TradeForm(v, s, vm, buying = trade == 1) { trade = 0; onDismiss() }; return }
    FormSheet(h.name.ifBlank { h.symbol }, onDismiss) {
        BigMoney(v.value, currency = currency, style = MaterialTheme.typography.displaySmall)
        Column {
            amountOf(h, f).takeIf { it.isNotEmpty() }?.let { ListRow(t("You have"), trailing = { Text(it, style = MaterialTheme.typography.titleSmall) }) }
            if (h.price > 0 && h.kind.live) ListRow(if (h.kind == AssetKind.GOLD || h.kind == AssetKind.SILVER) t("Price of a pure gram") else t("Price"), trailing = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { DeltaChip(h.changeBps, goodWhenUp = true); Text(priceText(h, f), style = MaterialTheme.typography.titleSmall) } })
            h.cost?.let { c -> ListRow(t("You paid"), trailing = { Text(f.money(c, currency), style = MaterialTheme.typography.titleSmall) }) }
            app.mizan.core.domain.Portfolio.averagePrice(h, Currencies.of(currency).decimals)?.takeIf { h.kind.live }?.let { a -> ListRow(t("Average buy price"), trailing = { Text(unitPrice(a, currency, f), Modifier.testTag("average_price"), style = MaterialTheme.typography.titleSmall) }) }
            v.gain?.let { g -> ListRow(if (g >= 0) t("Gain") else t("Loss"), trailing = { Text(f.money(g, currency, signed = true) + (v.gainBps?.let { " · " + f.percent(it, signed = true) } ?: ""), style = MaterialTheme.typography.titleSmall, color = if (g >= 0) moneyColors.income else moneyColors.expense) }) }
        }
        MarketRows(h, vm, f)
        if (h.linked) {
            Hint(if (':' in h.source) t("Read from the public address %1.", h.source.substringAfter(':')) else t("Read from %1.", Exchange.valueOf(h.source).title))
            OutlinedButton({ editing = true }) { Text(t("Enter what you paid")) }
            LinkButton({ unlinking = true }) { Text(t("Unlink")) }
        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ trade = 1 }) { Text(t("Buy more")) }
            OutlinedButton({ trade = -1 }) { Text(t("Sell")) }
            OutlinedButton({ moving = true }, Modifier.testTag("asset_move")) { Text(t("Transfer or staking")) }
            LinkButton({ editing = true }) { Text(t("Edit")) }
        }
    }
    if (unlinking) ConfirmDialog(t("Unlink?"), t("Mizan forgets this address or key and removes what it read. Your coins stay where they are."), t("Unlink"), { unlinking = false }) { vm.delete(h); onDismiss() }
}

private fun priceText(h: Holding, f: Formatter): String = unitPrice(h.price, h.priceCurrency, f)

/** One unit, given times 10^9. A coin worth a fraction of a cent needs more digits than money has. */
internal fun unitPrice(price: Long, currency: String, f: Formatter): String {
    var unit = 1L
    repeat(9 - Currencies.of(currency).decimals) { unit *= 10 }
    return if (price >= unit * 100) f.money(MoneyMath.mulDiv(price, 1, unit), currency, reveal = true) else f.digits(Fx.formatRate(price)) + " " + currency
}

/** The account a new holding goes to: the one given, one of the right kind, or a new one. */
@Composable
private fun homeFor(kind: AssetKind, given: Account?, s: FinanceState): List<Account> = if (given != null) listOf(given) else remember(kind, s.accounts) {
    s.activeAccounts.filter { a -> when (kind) { AssetKind.CRYPTO -> a.type == AccountType.CRYPTO; AssetKind.PROPERTY, AssetKind.VEHICLE, AssetKind.OTHER -> a.type == AccountType.PROPERTY; else -> a.type == AccountType.INVESTMENT || a.type == AccountType.RETIREMENT } }
}

private fun newHome(kind: AssetKind, s: FinanceState, name: String) = Account(
    name = name, type = when (kind) { AssetKind.CRYPTO -> AccountType.CRYPTO; AssetKind.PROPERTY, AssetKind.VEHICLE, AssetKind.OTHER -> AccountType.PROPERTY; else -> AccountType.INVESTMENT },
    currency = if (kind == AssetKind.CRYPTO || kind == AssetKind.STOCK) "USD" else s.settings.baseCurrency, color = AccountColors[s.accounts.size % AccountColors.size], sortOrder = s.accounts.size, includeInSafeToSpend = false,
)

@Composable
private fun HoldingForm(given: Account?, s: FinanceState, vm: WealthViewModel, old: Holding? = null, onDismiss: () -> Unit) {
    val f = fmt
    val busy by vm.busy.collectAsStateWithLifecycle()
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: if (given == null || given.type == AccountType.CRYPTO) AssetKind.CRYPTO else if (given.type == AccountType.PROPERTY) AssetKind.PROPERTY else AssetKind.GOLD) }
    var symbol by rememberSaveable { mutableStateOf(old?.symbol.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var word by rememberSaveable { mutableStateOf(old?.let { it.name.ifBlank { it.symbol } }.orEmpty()) }
    var quantity by rememberSaveable { mutableStateOf(old?.let { plainUnits(it.quantity) }.orEmpty()) }
    var mithqal by rememberSaveable { mutableStateOf(false) }
    var karat by rememberSaveable { mutableStateOf(old?.karat ?: 21) }
    var cost by rememberSaveable { mutableStateOf(old?.cost) }
    var worth by rememberSaveable { mutableStateOf<Long?>(if (old != null && !old.kind.live) old.value() else null) }
    var account by rememberSaveable { mutableStateOf<Long?>(null) }
    var found by remember { mutableStateOf<app.mizan.budget.platform.Quote?>(null) }
    val homes = homeFor(kind, given, s)
    val home = homes.firstOrNull { it.id == account } ?: homes.firstOrNull()
    val currency = home?.currency ?: newHome(kind, s, "").currency
    val units = when { !kind.live -> Holding.UNITS; else -> AmountParser.parse(quantity, 8)?.let { if (mithqal && (kind == AssetKind.GOLD || kind == AssetKind.SILVER)) it * Holding.MITHQAL_GRAMS else it } ?: 0L }
    val title = f.t(when (kind) { AssetKind.CRYPTO -> "Crypto"; AssetKind.PROPERTY, AssetKind.VEHICLE, AssetKind.OTHER -> "Property"; else -> "Investments" })
    val metal = kind == AssetKind.GOLD || kind == AssetKind.SILVER
    val ready = units > 0 && when (kind) { AssetKind.CRYPTO, AssetKind.STOCK -> symbol.isNotBlank(); AssetKind.GOLD, AssetKind.SILVER -> true; else -> name.isNotBlank() && (worth ?: 0) > 0 }

    fun save(accountId: Long) {
        val fixed = if (kind.live) null else worth!!
        var unit = 1L
        repeat(9 - Currencies.of(currency).decimals) { unit *= 10 }
        val h = (old ?: Holding(accountId = accountId, kind = kind, symbol = "", name = "", quantity = 0)).copy(
            accountId = accountId, kind = kind, symbol = when (kind) { AssetKind.GOLD -> "XAU"; AssetKind.SILVER -> "XAG"; else -> symbol.trim().uppercase() },
            name = name.trim().ifEmpty { if (kind == AssetKind.GOLD) f.t("Gold") else if (kind == AssetKind.SILVER) f.t("Silver") else Coins.find(symbol)?.name ?: symbol.trim().uppercase() },
            quantity = if (old?.linked == true) old.quantity else units, karat = if (kind == AssetKind.GOLD) karat else 24, cost = cost,
        ).let { if (fixed == null) it else it.copy(price = MoneyMath.mulDiv(fixed, unit, 1), priceCurrency = currency, priceAt = Clock.now()) }
        vm.save(h, onDismiss)
    }

    FormSheet(if (old == null) t("Add something you own") else t("Edit"), onDismiss, t("Save"), ready && !busy, {
        if (home != null) save(home.id) else vm.newAccount(newHome(kind, s, title), ::save)
    }, if (old == null || old.linked) null else ({ vm.delete(old); onDismiss() })) {
        if (old == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AssetKind.entries.forEach { k -> Chip(f.t(kindName(k)), kind == k, kindIcon(k), Modifier.testTag("kind_${k.name.lowercase()}")) { kind = k; symbol = ""; word = ""; name = ""; found = null } }
        }
        if (old?.linked != true) when (kind) {
            AssetKind.CRYPTO -> {
                TextBox(word, { word = it; symbol = Coins.find(it)?.symbol ?: ""; name = "" }, t("Coin, such as Bitcoin or BTC"), Modifier.testTag("coin_search"))
                val exact = Coins.find(symbol)
                if (exact == null || word.isBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Coins.search(word).take(8).forEach { c -> Chip(c.symbol + " · " + c.name) { symbol = c.symbol; word = c.name; name = c.name } }
                    if (word.trim().length in 2..10 && Coins.search(word).isEmpty()) Chip(t("Use %1", word.trim().uppercase())) { symbol = word.trim().uppercase(); name = symbol }
                } else Hint(exact.name + " · " + exact.symbol)
            }
            AssetKind.STOCK -> {
                TextBox(symbol, { symbol = it.trim().uppercase().take(15); found = null }, t("Symbol, such as AAPL"), Modifier.testTag("stock_symbol"))
                OutlinedButton({ vm.lookUp(symbol) { q -> found = q; name = q.name } }, enabled = symbol.isNotBlank() && !busy) { Text(t("Look up the price")) }
                found?.let { q -> Hint(q.name + " · " + f.digits(Fx.formatRate(q.price)) + " " + q.currency) }
            }
            AssetKind.GOLD, AssetKind.SILVER -> {
                Segments(listOf(false, true), mithqal, { if (it) t("Mithqal (5 g)") else t("Gram") }, { if (it) "unit_mithqal" else "unit_gram" }) { mithqal = it }
                if (kind == AssetKind.GOLD) ChoiceChips(listOf(24, 22, 21, 18), karat, { f.t("%1 karat", f.digits("$it")) }) { karat = it }
                TextBox(name, { name = it }, t("Name (optional)"))
            }
            else -> TextBox(name, { name = it }, t("Name"), Modifier.testTag("asset_name"))
        }
        if (kind.live && old?.linked != true) TextBox(quantity, { quantity = it }, if (metal) t("Weight") else t("How many"), Modifier.testTag("asset_quantity"), keyboard = KeyboardType.Decimal)
        if (!kind.live) AmountBox(worth, { worth = it }, t("Worth today"), currency, Modifier.testTag("asset_worth"))
        AmountBox(cost, { cost = it }, t("What you paid in all (optional)"), currency, Modifier.testTag("asset_cost"))
        if (homes.size > 1 && old == null) Picker(t("Account"), homes, home, { it.name }) { account = it?.id }
        if (old == null) Hint(t("This does not touch your other accounts. To buy with money from an account, use Buy more afterwards."))
    }
}

@Composable
private fun TradeForm(v: HoldingView, s: FinanceState, vm: WealthViewModel, buying: Boolean, onDismiss: () -> Unit) {
    val f = fmt
    val h = v.holding
    val busy by vm.busy.collectAsStateWithLifecycle()
    val here = s.account(h.accountId) ?: return
    var quantity by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf<Long?>(null) }
    var other by rememberSaveable { mutableStateOf<Long?>(null) }
    var moved by rememberSaveable { mutableStateOf<Long?>(null) }
    var day by remember { mutableStateOf(s.today) }
    val units = AmountParser.parse(quantity, 8) ?: 0L
    val money = s.activeAccounts.filter { it.type.liquid }
    val from = s.account(other)
    val foreign = from != null && from.currency != here.currency
    FormSheet(if (buying) t("Buy %1", h.name.ifBlank { h.symbol }) else t("Sell %1", h.name.ifBlank { h.symbol }), onDismiss, t("Save"), units > 0 && (amount ?: 0) > 0 && (!foreign || (moved ?: 0) > 0) && !busy, {
        val a = amount ?: 0
        val m = if (foreign) moved ?: 0 else a
        if (buying) vm.buy(h, units, a, other, m, day, onDismiss) else vm.sell(h, units, a, other, m, day, onDismiss)
    }) {
        TextBox(quantity, { quantity = it }, if (h.kind == AssetKind.GOLD || h.kind == AssetKind.SILVER) t("Weight in grams") else t("How many"), Modifier.testTag("trade_quantity"), keyboard = KeyboardType.Decimal)
        if (!buying) LinkButton({ quantity = plainUnits(h.quantity); amount = v.value }) { Text(t("Everything")) }
        AmountBox(amount, { amount = it }, if (buying) t("Paid in all") else t("Received in all"), here.currency, Modifier.testTag("trade_amount"))
        Picker(if (buying) t("Paid from") else t("Received in"), money, from, { it.name }, none = t("Do not touch another account")) { other = it?.id }
        if (foreign) AmountBox(moved, { moved = it }, if (buying) t("Taken from %1", from!!.name) else t("Arrived in %1", from!!.name), from.currency)
        DateBox(t("Date"), day) { day = it ?: s.today }
    }
}

/** Reading a public address needs no key at all. An exchange needs one that may only read. */
@Composable
private fun LinkForm(given: Account?, s: FinanceState, vm: WealthViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val busy by vm.busy.collectAsStateWithLifecycle()
    var exchange by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var chain by rememberSaveable { mutableStateOf<Chain?>(null) }
    var which by rememberSaveable { mutableStateOf(Exchange.BINANCE) }
    var key by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf("") }
    val fits = remember(address) { Chain.of(address) }
    val picked = chain?.takeIf { it in fits } ?: fits.firstOrNull()
    val homes = homeFor(AssetKind.CRYPTO, given, s)
    val name = f.t("Crypto")
    fun link(id: Long) { if (exchange) vm.linkExchange(id, which, ExchangeKey(key.trim(), secret.trim(), phrase.trim()), onDismiss) else picked?.let { vm.linkAddress(id, it, address, onDismiss) } }
    FormSheet(t("Link a wallet or an exchange"), onDismiss, t("Link"), !busy && if (exchange) key.isNotBlank() && secret.isNotBlank() && (!which.passphrase || phrase.isNotBlank()) else picked != null, { homes.firstOrNull()?.let { link(it.id) } ?: vm.newAccount(newHome(AssetKind.CRYPTO, s, name), ::link) }) {
        Segments(listOf(false, true), exchange, { if (it) t("Exchange") else t("Wallet address") }, { if (it) "link_exchange" else "link_address" }) { exchange = it }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!exchange) {
            TextBox(address, { address = it.trim().take(120) }, t("Public address"), Modifier.testTag("wallet_address"))
            if (address.isNotEmpty() && fits.isEmpty()) Text(t("This does not look like an address of a supported network."), color = moneyColors.expense, style = MaterialTheme.typography.bodySmall)
            if (fits.size > 1) ChoiceChips(fits, picked, { it.title }) { chain = it } else fits.firstOrNull()?.let { Hint(it.title) }
            Hint(t("Works for %1. The address is sent to a public explorer of that network. Never enter a secret phrase or a private key anywhere.", Chain.entries.joinToString { it.title }))
        } else {
            ChoiceChips(Exchange.entries.toList(), which, { it.title }) { which = it }
            TextBox(key, { key = it }, t("API key"), Modifier.testTag("exchange_key"), keyboard = KeyboardType.Password)
            SecretBox(secret, { secret = it }, t("API secret"))
            if (which.passphrase) SecretBox(phrase, { phrase = it }, t("Passphrase"))
            Hint(t("Create the key on the page of the exchange and allow reading only. Never allow trading or withdrawals. The key is encrypted on this phone and goes only to the exchange."))
        }
    }
}
