package app.mizan.budget.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.DateSaver
import app.mizan.budget.ui.DeltaChip
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.LinkButton
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.TrendChart
import app.mizan.budget.ui.ViewCurrency
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.sectionMoney
import app.mizan.budget.ui.t
import app.mizan.core.domain.AssetKind
import app.mizan.core.domain.AssetTrade
import app.mizan.core.domain.AssetWatch
import app.mizan.core.domain.Coins
import app.mizan.core.domain.Holding
import app.mizan.core.domain.HoldingView
import app.mizan.core.domain.MarketInfo
import app.mizan.core.domain.Portfolio
import app.mizan.core.domain.Span
import app.mizan.core.domain.TradeSide
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import app.mizan.core.parsing.AmountParser
import kotlinx.collections.immutable.toImmutableList

private const val SECTION = "investments"
private typealias Market = Map<Pair<AssetKind, String>, MarketInfo>

/** What the sales so far earned or lost, and what the rest is up or down, both in the main currency. */
private class Gains(val open: Long?, val sold: Long, val cost: Long)
private fun gains(s: FinanceState, views: List<HoldingView>, trades: List<AssetTrade>): Gains {
    val known = views.filter { it.gain != null }
    val sold = trades.filter { it.realized != null }.sumOf { s.context.toBase(it.accountId, it.realized!!) }
    return Gains(if (known.isEmpty()) null else known.sumOf { s.context.toBase(it.holding.accountId, it.gain!!) }, sold, known.sumOf { s.context.toBase(it.holding.accountId, it.holding.cost ?: 0) })
}

@Composable
internal fun PortfolioHero(s: FinanceState, views: List<HoldingView>, trades: List<AssetTrade>, market: Market, span: Span, go: (String) -> Unit, onSpan: (Span) -> Unit) {
    val f = fmt
    val base = s.settings.baseCurrency
    val total = views.sumOf { it.base }
    val g = remember(views, trades) { gains(s, views, trades) }
    val change = remember(views, trades, market, span) { Portfolio.change(views, market, span, g.sold, g.open, g.cost) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HeroCard {
            HeroText(t("Worth today"), style = MaterialTheme.typography.titleMedium)
            s.shown(SECTION, total, base).let { (v, c) -> BigMoney(v, Modifier.testTag("assets_total"), currency = c, color = LocalContentColor.current) }
            HeroText(if (change == null) t("%1: not known yet", t(span.title)) else t("%1: %2", t(span.title), s.shown(SECTION, change.amount, base).let { (v, c) -> f.money(v, c, signed = true) } + (change.bps?.let { " (" + f.percent(it, signed = true) + ")" } ?: "")), Modifier.testTag("assets_change"))
            if (change != null && !change.whole) HeroText(if (span == Span.ALL) t("Only for what has a buying price") else t("Only for what has a price from that time"))
        }
        ChoiceChips(Span.entries.toList(), span, { f.t(it.title) }) { onSpan(it) }
        Row { ViewCurrency(SECTION, s, go) }
    }
}

@Composable
internal fun PortfolioCurve(s: FinanceState, views: List<HoldingView>, trades: List<AssetTrade>, history: Map<Pair<AssetKind, String>, List<Pair<CalendarDate, Long>>>, span: Span, vm: WealthViewModel, busy: Boolean) {
    val f = fmt
    val length = when (span) { Span.DAY, Span.WEEK -> 7; Span.MONTH -> 30; else -> 365 }
    val days = remember(length, s.today) { (0..length).map { s.today.plusDays(it - length) } }
    val line = remember(views, trades, history, days) { Portfolio.curve(views, trades, history, days) }
    SectionCard(Modifier.testTag("portfolio_curve")) {
        CardTitle(t("How the value moved"))
        if (line == null) Hint(t("The curve begins with the prices of today and grows every day."))
        else {
            // Days before the first known price would only be a flat line.
            val first = history.filterKeys { k -> views.any { it.holding.kind to it.holding.symbol == k } }.values.mapNotNull { it.firstOrNull()?.first }.minOrNull() ?: days.first()
            val from = days.indexOfFirst { it >= first }.coerceIn(0, days.size - 2)
            TrendChart(line.drop(from).map { s.shown(SECTION, it, s.settings.baseCurrency).first }.toImmutableList(), f.date(days[from]), t("Today"), Modifier.padding(vertical = 10.dp), 140.dp)
        }
        if (views.any { it.holding.kind == AssetKind.CRYPTO } && !s.settings.coinHistory) {
            Hint(t("Load the last year for your coins? Mizan then asks the public price list for each of your coins by its name. Amounts are never sent."))
            LinkButton({ vm.coinHistory(true) }, Modifier.testTag("coin_history"), enabled = !busy) { Text(t("Load the last year")) }
        }
    }
}

/** Profit that is still open, profit that was taken, and what was paid. */
@Composable
internal fun PortfolioStats(s: FinanceState, views: List<HoldingView>, trades: List<AssetTrade>) {
    val f = fmt
    val base = s.settings.baseCurrency
    val g = remember(views, trades) { gains(s, views, trades) }
    @Composable fun signed(v: Long, tag: String) = Text(s.shown(SECTION, v, base).let { (a, c) -> f.money(a, c, signed = true) }, Modifier.testTag(tag), style = MaterialTheme.typography.titleSmall, color = if (v >= 0) moneyColors.income else moneyColors.expense)
    SectionCard(Modifier.testTag("portfolio_stats")) {
        CardTitle(t("Profit and loss"))
        ListRow(t("Not sold yet"), subtitle = t("Value now against what you paid"), trailing = { if (g.open == null) Text("–") else signed(g.open, "gain_open") })
        ListRow(t("From sales"), subtitle = t("What sales brought beyond their cost"), trailing = { signed(g.sold, "gain_sold") })
        ListRow(t("Paid in all"), subtitle = t("For what you still have"), trailing = { Text(sectionMoney(s, SECTION, g.cost, base), style = MaterialTheme.typography.titleSmall) })
        val best = views.filter { it.gainBps != null }
        if (best.size > 1) {
            best.maxBy { it.gainBps!! }.let { v -> ListRow(t("Best"), subtitle = v.holding.name.ifBlank { v.holding.symbol }, trailing = { DeltaChip(v.gainBps, goodWhenUp = true) }) }
            best.minBy { it.gainBps!! }.let { v -> ListRow(t("Weakest"), subtitle = v.holding.name.ifBlank { v.holding.symbol }, trailing = { DeltaChip(v.gainBps, goodWhenUp = true) }) }
        }
    }
}

/** Every span of one thing, its highest price and its size. */
@Composable
internal fun MarketRows(h: Holding, vm: WealthViewModel, f: Formatter) {
    if (!h.kind.live) return
    val market by vm.market.collectAsStateWithLifecycle()
    val m = market[h.kind to h.symbol] ?: return
    MarketFacts(m, f)
}

@Composable
private fun MarketFacts(m: MarketInfo, f: Formatter) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Span.entries.filter { it != Span.ALL }.forEach { x -> m.changeBps(x)?.let { c -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Text(t(x.title), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); DeltaChip(c, goodWhenUp = true) } } }
    }
    Column {
        if (m.high > 0) ListRow(t("Highest price"), trailing = { Text(unitPrice(m.high, m.currency, f), style = MaterialTheme.typography.titleSmall) })
        if (m.cap > 0) ListRow(t("Market cap"), subtitle = if (m.rank > 0) t("Rank %1", f.digits("${m.rank}")) else null, trailing = { Text(f.compact(m.cap * 100, "USD"), style = MaterialTheme.typography.titleSmall) })
    }
}

private fun sideName(x: TradeSide) = when (x) { TradeSide.BUY -> "Bought"; TradeSide.SELL -> "Sold"; TradeSide.IN -> "Moved in"; TradeSide.OUT -> "Moved out"; TradeSide.STAKE -> "Staking reward" }

@Composable
internal fun TradeLog(trades: List<AssetTrade>, vm: WealthViewModel) {
    val f = fmt
    var all by rememberSaveable { mutableStateOf(false) }
    var asked by remember { mutableStateOf<AssetTrade?>(null) }
    SectionCard(Modifier.testTag("trade_log")) {
        CardTitle(t("Log"))
        (if (all) trades else trades.take(6)).forEach { x ->
            ListRow(
                t(sideName(x.side)) + " · " + x.name.ifBlank { x.symbol }, onClick = { asked = x }, subtitle = f.date(x.date) + " · " + f.digits(plainUnits(x.quantity)) + " " + (if (x.kind == AssetKind.GOLD || x.kind == AssetKind.SILVER) t("g") else x.symbol) + if (x.note.isNotBlank()) " · ${x.note}" else "",
                leading = { IconTile(when (x.side) { TradeSide.BUY -> Icons.Rounded.ShoppingCart; TradeSide.SELL -> Icons.Rounded.Sell; TradeSide.IN -> Icons.Rounded.CallReceived; TradeSide.OUT -> Icons.Rounded.CallMade; TradeSide.STAKE -> Icons.Rounded.Savings }, if (x.side.adds) 0xFF2E7D6B else 0xFFB5545C) },
                trailing = { Column(horizontalAlignment = Alignment.End) { if (x.amount > 0) Text(f.money(x.amount, x.currency), style = MaterialTheme.typography.titleSmall); x.realized?.let { Text(f.money(it, x.currency, signed = true), style = MaterialTheme.typography.labelMedium, color = if (it >= 0) moneyColors.income else moneyColors.expense) } } },
            )
        }
        if (trades.size > 6) LinkButton({ all = !all }) { Text(if (all) t("Show less") else t("Show all (%1)", f.digits("${trades.size}"))) }
    }
    asked?.let { x ->
        FormSheet(t(sideName(x.side)) + " · " + x.name.ifBlank { x.symbol }, { asked = null }, onDelete = { vm.forget(x); asked = null }) {
            Text(f.date(x.date) + " · " + f.digits(plainUnits(x.quantity)) + " " + x.symbol)
            Hint(t("Deleting only takes this line out of the log. What you have stays as it is."))
        }
    }
}

/** Coins that came from another wallet, went there, or were earned by staking. */
@Composable
internal fun ShiftForm(v: HoldingView, s: FinanceState, vm: WealthViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val h = v.holding
    val busy by vm.busy.collectAsStateWithLifecycle()
    var side by rememberSaveable { mutableStateOf(TradeSide.IN) }
    var quantity by rememberSaveable { mutableStateOf("") }
    var worth by rememberSaveable { mutableStateOf<Long?>(null) }
    var day by rememberSaveable(stateSaver = DateSaver) { mutableStateOf(s.today) }
    var note by rememberSaveable { mutableStateOf("") }
    val units = AmountParser.parse(quantity, 8) ?: 0L
    FormSheet(h.name.ifBlank { h.symbol }, onDismiss, t("Save"), units > 0 && !busy && (side.adds || units <= h.quantity), { vm.shift(h, side, units, worth ?: 0, day, note, onDismiss) }) {
        ChoiceChips(listOf(TradeSide.IN, TradeSide.OUT, TradeSide.STAKE), side, { f.t(sideName(it)) }) { side = it }
        TextBox(quantity, { quantity = it }, if (h.kind == AssetKind.GOLD || h.kind == AssetKind.SILVER) t("Weight in grams") else t("How many"), Modifier.testTag("shift_quantity"), keyboard = KeyboardType.Decimal)
        if (side == TradeSide.IN) AmountBox(worth, { worth = it }, t("What it had cost you (optional)"), s.account(h.accountId)?.currency ?: s.settings.baseCurrency)
        DateBox(t("Date"), day) { d -> d?.let { day = it } }
        TextBox(note, { note = it.take(200) }, t("Note"))
        Hint(t("This changes only how much you have here. No other account moves."))
    }
}

@Composable
internal fun WatchCard(l: List<AssetWatch>, market: Market, vm: WealthViewModel, onEdit: (AssetWatch) -> Unit) {
    val f = fmt
    SectionCard(Modifier.testTag("watchlist")) {
        CardTitle(t("Watchlist and price alerts"))
        if (l.isEmpty()) Hint(t("Follow a coin, a share or gold without owning it, and be told when it reaches your price."))
        l.forEach { w ->
            val m = market[w.kind to w.symbol]
            ListRow(
                w.name.ifBlank { w.symbol }, Modifier.testTag("watch_${w.symbol}"), onClick = { onEdit(w) }, leading = { IconTile(kindIcon(w.kind), kindColor(w.kind)) },
                subtitle = listOfNotNull(w.above?.let { f.t("above %1", unitPrice(it, m?.currency ?: "USD", f)) }, w.below?.let { f.t("below %1", unitPrice(it, m?.currency ?: "USD", f)) }).joinToString(" · ").ifEmpty { null },
                trailing = { Column(horizontalAlignment = Alignment.End) { Text(m?.let { unitPrice(it.price, it.currency, f) } ?: "–", style = MaterialTheme.typography.titleSmall); m?.changeBps(Span.DAY)?.let { DeltaChip(it, goodWhenUp = true) } } },
            )
        }
        OutlinedButton({ onEdit(AssetWatch(AssetKind.CRYPTO, "", "")) }, Modifier.padding(top = 8.dp).testTag("add_watch")) { Icon(Icons.Rounded.Add, null, Modifier.padding(end = 6.dp)); Text(t("Follow a price")) }
    }
}

@Composable
internal fun WatchForm(w: AssetWatch, vm: WealthViewModel, market: Market, onDismiss: () -> Unit) {
    val f = fmt
    val busy by vm.busy.collectAsStateWithLifecycle()
    val new = w.symbol.isEmpty()
    var kind by rememberSaveable { mutableStateOf(w.kind) }
    var word by rememberSaveable { mutableStateOf(w.name) }
    var symbol by rememberSaveable { mutableStateOf(w.symbol) }
    fun plain(v: Long?) = v?.let { AmountParser.toPlain(it, 9).trimEnd('0').trimEnd('.') }.orEmpty()
    var above by rememberSaveable { mutableStateOf(plain(w.above)) }
    var below by rememberSaveable { mutableStateOf(plain(w.below)) }
    val code = when (kind) { AssetKind.GOLD -> "XAU"; AssetKind.SILVER -> "XAG"; else -> symbol }
    val m = market[kind to code]
    fun price(x: String) = x.trim().takeIf { it.isNotEmpty() }?.let { AmountParser.parse(it, 9) }?.takeIf { it > 0 }
    FormSheet(if (new) t("Follow a price") else w.name.ifBlank { w.symbol }, onDismiss, t("Save"), code.isNotBlank() && !busy, {
        vm.watch(AssetWatch(kind, code, when (kind) { AssetKind.GOLD -> f.t("Gold"); AssetKind.SILVER -> f.t("Silver"); else -> Coins.find(code)?.name?.takeIf { kind == AssetKind.CRYPTO } ?: word.ifBlank { code } }, price(above), price(below)), onDismiss)
    }, if (new) null else ({ vm.unwatch(w); onDismiss() })) {
        if (new) {
            ChoiceChips(listOf(AssetKind.CRYPTO, AssetKind.GOLD, AssetKind.SILVER, AssetKind.STOCK), kind, { f.t(kindName(it)) }) { kind = it; symbol = ""; word = "" }
            when (kind) {
                AssetKind.CRYPTO -> {
                    TextBox(word, { word = it; symbol = Coins.find(it)?.symbol ?: "" }, t("Coin, such as Bitcoin or BTC"), Modifier.testTag("watch_search"))
                    if (symbol.isEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Coins.search(word).take(8).forEach { c -> Chip(c.symbol + " · " + c.name) { symbol = c.symbol; word = c.name } } } else Hint("$word · $symbol")
                }
                AssetKind.STOCK -> TextBox(symbol, { symbol = it.trim().uppercase().take(15) }, t("Symbol, such as AAPL"), Modifier.testTag("watch_symbol"))
                else -> Hint(t("The price of one pure gram in dollars."))
            }
        } else m?.let { Text(unitPrice(it.price, it.currency, f), style = MaterialTheme.typography.headlineMedium); MarketFacts(it, f) }
        val currency = m?.currency ?: "USD"
        TextBox(above, { above = it }, t("Tell me when it is above (%1)", currency), Modifier.testTag("watch_above"), keyboard = KeyboardType.Decimal)
        TextBox(below, { below = it }, t("Tell me when it is below (%1)", currency), Modifier.testTag("watch_below"), keyboard = KeyboardType.Decimal)
        Hint(t("Mizan looks about once an hour while there is a connection. Leave both empty only to follow it."))
    }
}
