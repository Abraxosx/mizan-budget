package app.mizan.budget.ui.screens

import androidx.compose.ui.semantics.semantics
import app.mizan.core.math.CashCheck
import androidx.compose.runtime.saveable.Saver
import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Payments
import app.mizan.budget.ui.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.CurrencyPicker
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Picker
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.largeText
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.FxQuote
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.ActionProposal
import app.mizan.core.domain.BudgetIdeas
import app.mizan.core.domain.Msg
import app.mizan.core.domain.RateView
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import app.mizan.core.math.GeneratorBill
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.SmallNotes
import app.mizan.core.parsing.AmountParser

private const val DOLLAR = "USD"
const val CASH_CHECK_DAYS = 7
private const val DAY = 86_400_000L

/** Both dollar rates, the way they are quoted in Iraq: the price of 100 dollars in the main currency. */
class DollarRates(quotes: List<FxQuote>, private val base: String) {
    /** The rate the person typed in. It is used for everything. */
    val own: FxQuote? = quotes.filter { it.manual }.firstOrNull { (it.base == DOLLAR && it.quote == base) || (it.base == base && it.quote == DOLLAR) }
    val downloaded: FxQuote? = quotes.filter { !it.manual && it.base == DOLLAR && it.quote == base }.maxByOrNull { it.date }

    fun hundred(q: FxQuote): Long = Fx.convert(100_00, Currencies.of(DOLLAR), Currencies.of(base), if (q.base == DOLLAR) q.rateNanos else Fx.inverse(q.rateNanos))
}

/** Shown where the street and the official rate differ, or where dollars are kept next to another main currency. */
fun wantsDollarRate(s: FinanceState): Boolean = s.settings.baseCurrency != DOLLAR && (SmallNotes.thousands(1, s.settings.baseCurrency) != null || s.activeAccounts.any { it.currency == DOLLAR })

/** "Sulaymaniyah, today at 12:13", or only the time when no city is set. */
@Composable
fun streetWhen(c: AppSettings): String {
    val f = fmt
    val offset = Clock.offset(c.streetAt)
    val day = CalendarDate.fromUtcMillis(c.streetAt, offset)
    val time = (if (day == Clock.today()) t("today at %1", f.time(c.streetAt, offset)) else f.date(day) + " " + f.time(c.streetAt, offset)) + if (c.streetClosed) " · " + t("market closed") else ""
    return if (c.streetCity.isBlank()) t("Market price, %1", time) else t("Market in %1, %2", f.t(c.streetCity), time)
}

/** "Updated 2 min ago · Live". Where the figure comes from is said elsewhere. */
@Composable
fun FreshBadge(at: Long, live: Boolean, modifier: Modifier = Modifier) {
    val f = fmt
    val minutes by androidx.compose.runtime.produceState(ago(at), at) { while (true) { value = ago(at); kotlinx.coroutines.delay(20_000) } }
    if (at <= 0) return
    val age = when { minutes < 1 -> t("Updated just now"); minutes < 60 -> t("Updated %1 min ago", f.digits("$minutes")); minutes < 60 * 24 -> t("Updated %1 h ago", f.digits("${minutes / 60}")); else -> t("Updated %1 days ago", f.digits("${minutes / 60 / 24}")) }
    // More than a day old is no longer live, whatever the switch says.
    val fresh = live && minutes < 60 * 26
    Row(modifier.testTag("fresh_badge"), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (fresh) moneyColors.income else MaterialTheme.colorScheme.outline))
        Text(age + " · " + if (!live) t("My rate") else if (fresh) t("Live") else t("Last known"), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
private fun ago(at: Long): Long = maxOf(0L, Clock.now() - at) / 60_000

/** Live follows the market, or the international list where no market is known. Custom keeps the figure somebody typed. */
@Composable
fun LiveOrOwn(live: Boolean, tag: String, onLive: () -> Unit, onOwn: () -> Unit) = app.mizan.budget.ui.Segments(listOf(true, false), live, { if (it) t("Live rate") else t("My rate") }, { if (it) "${tag}_live" else "${tag}_own" }) { if (it != live) { if (it) onLive() else onOwn() } }

/** Home shows only the price and how far it is from the international one. Everything else is one tap away. */
@Composable
fun DollarGlance(s: FinanceState, plan: PlanViewModel, go: (String) -> Unit) {
    val f = fmt
    val c = s.settings
    val base = c.baseCurrency
    val rates = remember(s.quotes, base) { DollarRates(s.quotes, base) }
    val official = rates.downloaded?.let(rates::hundred)
    val street = c.street.takeIf { c.streetOn && it > 0 && c.streetCurrency == base }
    fun hundred(nanos: Long) = Fx.convert(100_00, Currencies.of(DOLLAR), Currencies.of(base), nanos)
    val shown = street?.let(::hundred) ?: rates.own?.let(rates::hundred) ?: official
    SectionCard(onClick = { go("rates") }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(Icons.Rounded.CurrencyExchange, 0xFF0F766E)
            Column(Modifier.weight(1f)) {
                Text(t("Price of 100 dollars"), style = MaterialTheme.typography.titleSmall)
                Hint(when { street != null -> streetWhen(c); shown == null -> t("Tap to enter it, or turn on live prices."); rates.own != null -> t("Your market rate from %1", f.date(rates.own.date)); else -> t("International rate from %1", f.date(rates.downloaded!!.date)) })
            }
            if (shown != null && !largeText) Column(horizontalAlignment = Alignment.End) {
                Text(f.money(shown, reveal = true), Modifier.testTag("dollar_rate"), style = MaterialTheme.typography.titleMedium)
                if (official != null && official != shown) MoneyMath.deltaBps(shown, official)?.let { Hint(t("%1 to international", f.percent(it, signed = true))) }
            }
        }
        if (shown != null && largeText) {
            VSpace(6.dp)
            Text(f.money(shown, reveal = true), Modifier.testTag("dollar_rate"), style = MaterialTheme.typography.titleMedium)
            if (official != null && official != shown) MoneyMath.deltaBps(shown, official)?.let { Hint(t("%1 to international", f.percent(it, signed = true))) }
        }
        if (!c.streetOn && c.streetCurrency == base) {
            VSpace(10.dp)
            OutlinedButton({ plan.liveRates(true) }, Modifier.testTag("live_rates")) { Text(t("Turn on live prices")) }
        }
    }
}

@Composable
fun DollarCard(s: FinanceState, plan: PlanViewModel) {
    val f = fmt
    val c = s.settings
    val base = c.baseCurrency
    val busy by plan.streetBusy.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    var source by rememberSaveable { mutableStateOf(false) }
    val rates = remember(s.quotes, base) { DollarRates(s.quotes, base) }
    val official = rates.downloaded
    val own = rates.own?.takeIf { !c.streetUsed || c.street == 0L || !c.streetOn }
    val street = c.street.takeIf { c.streetOn && it > 0 && c.streetCurrency == base }
    fun hundred(nanos: Long) = Fx.convert(100_00, Currencies.of(DOLLAR), Currencies.of(base), nanos)
    /** What the person's dollars are worth right now is worked out from this one. */
    val used = when { c.streetUsed && street != null -> hundred(street); own != null -> rates.hundred(own); official != null -> rates.hundred(official); else -> null }
    SectionCard {
        CardTitle(t("Price of 100 dollars"), action = t("Today's rate"), onAction = { editing = true })
        val shown = if (own != null) rates.hundred(own) else street?.let(::hundred) ?: used
        LiveOrOwn(own == null, "dollar", { plan.useLive() }, { editing = true })
        VSpace(8.dp)
        if (shown == null) Hint(if (c.streetOn) t("The price is loaded as soon as there is a connection.") else t("Enter the market rate you see today. It is used for your dollars."))
        else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BigMoney(shown, Modifier.weight(1f, fill = false).testTag("dollar_rate"), style = MaterialTheme.typography.headlineMedium)
                if (street != null && c.streetBefore > 0 && c.streetBefore != c.street) {
                    val step = hundred(street) - hundred(c.streetBefore)
                    Text(f.money(step, signed = true, reveal = true), Modifier.padding(horizontal = 10.dp).testTag("dollar_step"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
                }
            }
            FreshBadge(if (own != null) 0 else if (street != null) c.lastStreetAt else c.lastFxAt, true)
            Hint(when { own != null -> t("Your market rate from %1", f.date(own.date)); street != null -> streetWhen(c); own != null -> t("Your market rate from %1", f.date(own.date)); else -> t("International rate from %1", f.date(official!!.date)) })
        }
        if (official != null && (street != null || own != null)) {
            val theirs = rates.hundred(official)
            ListRow(t("International rate"), subtitle = f.date(official.date), trailing = { Text(f.money(theirs, reveal = true), style = MaterialTheme.typography.titleSmall) })
            MoneyMath.deltaBps(street?.let(::hundred) ?: shown!!, theirs)?.takeIf { it != 0L }?.let { Hint(if (it > 0) t("The market is %1 higher.", f.percent(it)) else t("The market is %1 lower.", f.percent(-it))) }
        }
        if (street != null && own != null) ListRow(t("Your own rate"), subtitle = f.date(own.date), trailing = { Text(f.money(rates.hundred(own), reveal = true), style = MaterialTheme.typography.titleSmall) })
        if (street != null) {
            VSpace(6.dp)
            Text(t("Count my money at"), style = MaterialTheme.typography.titleSmall)
            VSpace(4.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(t("Market price"), c.streetUsed, modifier = Modifier.testTag("use_street")) { plan.useStreet() }
                if (official != null) Chip(t("International rate"), !c.streetUsed && own == null, modifier = Modifier.testTag("use_international")) { plan.useInternational() }
                Chip(t("My own rate"), own != null) { editing = true }
            }
        }
        if (official != null && used != null) {
            val other = remember(s, rates) { RateView.netWorth(s.balances, base) { x -> if (x == DOLLAR) official.rateNanos else s.quotes.filter { q -> !q.manual && q.base == DOLLAR && q.quote == x }.maxByOrNull { it.date }?.let { Fx.cross(it.rateNanos, official.rateNanos) } } }
            if (other != null && other != s.context.netWorth) { ListRow(if (c.streetUsed && street != null) t("Net worth at the market price") else t("Net worth at your rate"), trailing = { Text(f.money(s.context.netWorth), style = MaterialTheme.typography.titleSmall) }); ListRow(t("Net worth at the international rate"), trailing = { Text(f.money(other), style = MaterialTheme.typography.titleSmall) }) }
        }
        if (c.streetOn) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            LinkButton({ plan.refreshStreet(quiet = false) }, enabled = !busy) { Text(if (busy) t("Loading") else t("Update now")) }
            LinkButton({ source = true }) { Text(t("City and channel")) }
        } else if (c.streetCurrency == base) {
            VSpace(6.dp)
            Hint(t("Mizan can read the market price from the public Telegram channel %1 and compare it with the international rate. Nothing about you is sent.", c.streetChannel))
            OutlinedButton({ plan.liveRates(true) }, Modifier.padding(top = 8.dp).testTag("live_rates"), enabled = !busy) { Text(t("Turn on live prices")) }
        }
    }
    if (source) StreetForm(c, plan) { source = false }
    if (editing) {
        var price by rememberSaveable { mutableStateOf(own?.let(rates::hundred)) }
        FormSheet(t("Price of 100 dollars"), { editing = false }, t("Save"), (price ?: 0) > 0, { plan.saveDollarPrice(price ?: 0) { editing = false } }) {
            Hint(t("Entries you already saved keep their own rate."))
            AmountBox(price, { price = it }, t("100 dollars cost"), base, Modifier.testTag("dollar_price"))
            price?.let { SmallNotes.thousands(it, base) }?.let { v -> LinkButton({ plan.saveDollarPrice(v) { editing = false } }) { Text(t("Use %1", f.money(v, reveal = true))) } }
        }
    }
}

/** Where the market price comes from. Another city needs only the link of a channel that posts its price. */
@Composable
fun StreetForm(c: AppSettings, plan: PlanViewModel, onDismiss: () -> Unit) {
    val shownCity = fmt.t(c.streetCity)
    var city by rememberSaveable { mutableStateOf(shownCity) }
    var link by rememberSaveable { mutableStateOf("t.me/" + c.streetChannel) }
    var currency by rememberSaveable { mutableStateOf(c.streetCurrency) }
    val busy by plan.streetBusy.collectAsStateWithLifecycle()
    FormSheet(t("City and channel"), onDismiss, t("Save"), link.isNotBlank() && !busy, { plan.saveStreet(link, if (city == shownCity) c.streetCity else city, currency, onDismiss) }) {
        TextBox(city, { city = it.take(40) }, t("City (optional)"), Modifier.testTag("street_city"))
        TextBox(link, { link = it.take(120) }, t("Telegram channel"), Modifier.testTag("street_channel"))
        CurrencyPicker(t("Price is in"), Currencies.of(currency), without = DOLLAR) { currency = it.code }
        Hint(t("Any public channel works that posts a line such as 100 USD = 168,600. Mizan opens its web page, so no Telegram account is needed."))
        if (c.streetOn) SwitchRow(t("Live prices"), true) { plan.liveRates(false); onDismiss() }
    }
}

fun cashAccounts(s: FinanceState) = s.balances.filter { it.account.type == AccountType.CASH && !it.account.archived }
fun cashCheckDue(s: FinanceState, now: Long = Clock.now()): Boolean = s.settings.cashCheck && cashAccounts(s).isNotEmpty() && now - s.settings.lastCashCheckAt >= CASH_CHECK_DAYS * DAY

@Composable
fun CashCard(go: (String) -> Unit) = NoticeRow(Icons.Rounded.Payments, t("Time to count your cash"), "cash_notice") { go("cash") }

/** Counts every wallet in one go. Missing money can be booked as spending, because that is what it nearly always is. */
@Composable
fun CashCheckScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val wallets = cashAccounts(s)
    // The typed text outlives a turned phone and the lock, so what was counted has to as well.
    var counted by rememberSaveable(stateSaver = Counted) { mutableStateOf(mapOf<Long, Long>()) }
    var spending by rememberSaveable { mutableStateOf(true) }
    Screen(t("Cash check"), onBack, help = HelpPage.CASH) { inner ->
        ScreenList(inner) {
            if (wallets.isEmpty()) { item { EmptyState(Icons.Rounded.Payments, t("No cash account"), t("Add an account of the type Cash first.")) }; return@ScreenList }
            item { Hint(t("Count the money in your wallet and type what is really there. Only this account counts, not your bank.")) }
            wallets.forEach { b ->
                item(key = b.account.id) {
                    val check = counted[b.account.id]?.let { CashCheck(b.current, it, b.account.currency) }
                    fun money(v: Long) = f.money(v, b.account.currency)
                    SectionCard {
                        Text(b.account.name, style = MaterialTheme.typography.titleMedium)
                        CheckRow(t("Mizan expects"), money(b.current), "expected_${b.account.id}")
                        if (b.current < 0) Hint(t("This account is below zero, which a wallet cannot be. Its starting amount or some income was never written down. Save the count and it is right again."), Modifier.testTag("below_zero"))
                        VSpace(6.dp)
                        AmountBox(counted[b.account.id], { v -> counted = if (v == null) counted - b.account.id else counted + (b.account.id to v) }, t("Counted"), b.account.currency, Modifier.testTag("counted_${b.account.id}"))
                        if (check != null) {
                            VSpace(8.dp)
                            CheckRow(t("You counted"), money(check.counted))
                            val color = when { check.matches -> moneyColors.income; check.difference < 0 -> moneyColors.expense; else -> moneyColors.warning }
                            Text(
                                when { check.matches -> t("Matches expected balance"); check.difference < 0 -> t("%1 less than expected", money(check.amount)); else -> t("%1 more than expected", money(check.amount)) },
                                Modifier.padding(top = 4.dp).testTag("gap"), color = color, style = MaterialTheme.typography.titleMedium,
                            )
                            check.meant?.let { m -> Hint(t("Did you mean %1? Type the whole amount.", money(m)), Modifier.testTag("cash_meant")) }
                        }
                    }
                }
            }
            val known = counted.filterKeys { id -> wallets.any { it.account.id == id } }
            if (wallets.any { b -> (known[b.account.id] ?: b.current) < b.current }) item {
                SectionCard { SwitchRow(t("Count missing money as spending"), spending, t("Off keeps it out of your spending, as a plain correction.")) { spending = it } }
            }
            item { Button({ plan.cashCheck(known, spending, f.t("Not written down"), onBack) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("cash_done"), enabled = known.isNotEmpty()) { Text(t("Save the count")) } }
        }
    }
}

@Composable
private fun CheckRow(name: String, amount: String, tag: String = "") = Row(Modifier.fillMaxWidth().padding(top = 4.dp).semantics(mergeDescendants = true) {}.then(if (tag.isEmpty()) Modifier else Modifier.testTag(tag)), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(amount, style = MaterialTheme.typography.titleSmall)
}

private val Counted = Saver<Map<Long, Long>, LongArray>({ m -> m.flatMap { listOf(it.key, it.value) }.toLongArray() }, { l -> l.toList().chunked(2).associate { it[0] to it[1] } })

/** Amperes times the price of one. In Iraq the price is announced anew every month, so changing it takes one field. */
@Composable
fun GeneratorForm(s: FinanceState, plan: PlanViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val saved = s.context.recurring.firstOrNull { it.id != 0L && it.id == s.settings.generatorItem }
    var amps by rememberSaveable { mutableStateOf(if (s.settings.generatorAmps > 0) AmountParser.toPlain(s.settings.generatorAmps, 3).trimEnd('0').trimEnd('.') else "") }
    var price by rememberSaveable { mutableStateOf(s.settings.generatorPrice.takeIf { it > 0 }) }
    var accountId by rememberSaveable { mutableStateOf(saved?.accountId ?: s.activeAccounts.firstOrNull { it.type == AccountType.CASH }?.id ?: s.activeAccounts.firstOrNull()?.id) }
    val guess = s.activeCategories.let { l -> listOf("Generator", "Electricity", "Utilities").firstNotNullOfOrNull { n -> l.firstOrNull { it.name == n } } }
    var categoryId by rememberSaveable { mutableStateOf(if (saved != null) saved.categoryId else guess?.id) }
    var next by remember { mutableStateOf(saved?.nextDate ?: s.today.withDayClamped(1).plusMonths(1)) }
    val milli = AmountParser.parse(amps, 3)?.takeIf { it > 0 }
    val currency = s.account(accountId)?.currency ?: s.settings.baseCurrency
    val total = if (milli != null && (price ?: 0) > 0) GeneratorBill.total(milli, price!!) else null
    FormSheet(t("Generator bill"), onDismiss, t("Save"), total != null && accountId != null, { plan.saveGenerator(milli!!, price!!, accountId!!, categoryId, next, f.t("Generator"), onDismiss) }) {
        Hint(t("Your amperes times this month's price. Come back when the price changes."))
        TextBox(amps, { amps = it }, t("Amperes"), Modifier.testTag("amps"), keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal)
        AmountBox(price, { price = it }, t("Price of 1 ampere"), currency, Modifier.testTag("amp_price"))
        price?.let { SmallNotes.thousands(it, currency) }?.let { v -> Hint(t("Did you mean %1?", f.money(v, currency, reveal = true))) }
        total?.let { Text(t("%1 a month", f.money(it, currency)), Modifier.testTag("generator_total"), style = MaterialTheme.typography.titleLarge) }
        Picker(t("Account"), s.activeAccounts, s.account(accountId), { it.name }) { a -> a?.let { accountId = it.id } }
        CategoryBox(s, QuickAddViewModel.categoriesFor(s.activeCategories, TxType.EXPENSE), s.category(categoryId), none = t("Uncategorized")) { categoryId = it?.id }
        DateBox(t("Next date"), next) { d -> d?.let { next = it } }
    }
}

/** Limits taken from real spending, for a Budgets screen that is still empty. */
@Composable
fun BudgetIdeasCard(s: FinanceState, plan: PlanViewModel, f: Formatter) {
    val ideas = remember(s) { BudgetIdeas.suggest(s.analytics, s.context.budgets.map { it.budget }, s.context.period, s.today) }
    if (ideas.isEmpty()) return
    fun create(limits: Map<Long, Long>) = plan.accept(ActionProposal.CreateBudgets(Msg("Create all"), limits)) {}
    SectionCard(Modifier.testTag("budget_ideas")) {
        CardTitle(t("Suggested from your spending"))
        ideas.forEach { (id, limit) ->
            val c = s.category(id)
            ListRow(
                c?.name?.let(f::t).orEmpty(), subtitle = t("%1 for each period", f.money(limit)), leading = { CategoryDot(c?.icon, c?.color ?: 0, id = c?.id) },
                trailing = { OutlinedButton({ create(mapOf(id to limit)) }) { Text(t("Add")) } },
            )
        }
        if (ideas.size > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { Button({ create(ideas) }, Modifier.testTag("accept_ideas")) { Text(t("Create all")) } }
    }
}
