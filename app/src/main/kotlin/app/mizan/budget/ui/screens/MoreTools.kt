package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mizan.budget.data.AttachmentEntity
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.UndoStepEntity
import app.mizan.budget.ui.AddAction
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.Button
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.DateBox
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.LegendDot
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MoneyText
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.AssetKind
import app.mizan.core.domain.LifeEvent
import app.mizan.core.domain.OutlookPlanner
import app.mizan.core.domain.Scenarios
import app.mizan.core.domain.TxScope
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.HijriDate
import app.mizan.core.math.Metals
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.NisabBasis
import app.mizan.core.math.Period
import app.mizan.core.math.TimeRanges
import app.mizan.core.math.ZakatInput
import app.mizan.core.math.ZakatMath
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel

/** Every change of the last 180 days, whoever made it. Each one can be taken back. */
@Composable
fun UndoHistoryScreen(s: FinanceState, vm: ExtrasViewModel, onBack: () -> Unit) {
    val f = fmt
    val steps by vm.steps.collectAsStateWithLifecycle()
    Screen(t("Undo history"), onBack, help = HelpPage.UNDO) { inner ->
        ScreenList(inner, gap = 6.dp) {
            val l = steps ?: return@ScreenList
            if (l.isEmpty()) { item(key = "none") { EmptyState(Icons.Rounded.History, t("Nothing changed yet"), t("Whatever you add, change or delete is listed here for 180 days, and one tap takes it back.")) }; return@ScreenList }
            item(key = "hint") { Hint(t("Everything you, Payday, the assistant or a bill changed in the last 180 days.")) }
            l.groupBy { Clock.dateAt(it.atUtcMillis) }.forEach { (day, of) ->
                item(key = "day$day") { SectionLabel(f.dayHeading(day, s.today)) }
                items(of.size, key = { "s${of[it].id}" }) { i -> StepRow(of[i], vm) }
            }
        }
    }
}

@Composable
private fun StepRow(x: UndoStepEntity, vm: ExtrasViewModel) {
    val f = fmt
    val counted = "%1" in x.title
    SectionCard(Modifier.testTag("step_${x.id}")) {
        ListRow(
            if (counted) t(x.title, f.digits(x.detail)) else t(x.title), subtitle = listOfNotNull(x.detail.takeIf { !counted && it.isNotBlank() }?.let { f.t(it) }, f.time(x.atUtcMillis, Clock.offset())).joinToString(" · "),
            trailing = { if (x.undone) Hint(t("Taken back")) else LinkButton({ vm.undo(x) }, Modifier.testTag("undo_${x.id}")) { Text(t("Undo")) } },
        )
    }
}

/** What gold and silver cost here now: by karat, by the gram and by the mithqal, at the rate of the dollar this person uses. */
@Composable
internal fun MetalCard(s: FinanceState, vm: ExtrasViewModel) {
    val f = fmt; val c = s.settings
    val rate by vm.rate.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(c.baseCurrency, c.lastStreetAt, c.lastFxAt) { vm.loadRate(c.baseCurrency) }
    LaunchedEffect(Unit) { vm.metals() }
    val decimals = Currencies.of(c.baseCurrency).decimals
    SectionCard(Modifier.testTag("metal_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle(t("Gold and silver now"), Modifier.weight(1f))
            IconButton({ vm.metals(force = true) }, enabled = !busy) { Icon(Icons.Rounded.Refresh, t("Update prices")) }
        }
        if (c.metalsAt > 0) FreshBadge(c.metalsAt, live = true)
        val r = rate
        when {
            c.goldGram == 0L -> if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Hint(t("The price could not be loaded. Check the internet connection."))
            r == null -> Hint(t("Add a rate for the dollar under Exchange rates to see prices in %1.", c.baseCurrency))
            else -> {
                VSpace(6.dp)
                Row(Modifier.fillMaxWidth()) { Hint("", Modifier.weight(1.1f)); Hint(t("1 gram"), Modifier.weight(1f)); Hint(t("1 mithqal (5 g)"), Modifier.weight(1.2f)) }
                for (k in Metals.KARATS) Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).testTag("gold_$k"), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Gold %1 karat", f.digits("$k")), Modifier.weight(1.1f), style = MaterialTheme.typography.bodyMedium)
                    MoneyText(Metals.price(c.goldGram, r, decimals, k), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    MoneyText(Metals.price(c.goldGram, r, decimals, k, Metals.MITHQAL), Modifier.weight(1.2f), style = MaterialTheme.typography.titleSmall)
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Silver"), Modifier.weight(1.1f), style = MaterialTheme.typography.bodyMedium)
                    MoneyText(Metals.price(c.silverGram, r, decimals), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    MoneyText(Metals.price(c.silverGram, r, decimals, 24, Metals.MITHQAL), Modifier.weight(1.2f), style = MaterialTheme.typography.titleSmall)
                }
                Hint(t("The world price, at your dollar rate of %1. A jeweller adds the work.", f.digits(app.mizan.core.math.Fx.formatRate(r))))
            }
        }
    }
}

private val HIJRI = listOf("Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Ula", "Jumada al-Akhira", "Rajab", "Shaban", "Ramadan", "Shawwal", "Dhu al-Qadah", "Dhu al-Hijjah")

/** An estimate from what is in Mizan already, with room for what is not. */
@Composable
fun ZakatScreen(s: FinanceState, app: AppViewModel, vm: ExtrasViewModel, onBack: () -> Unit) {
    val f = fmt; val c = s.settings
    val rate by vm.rate.collectAsStateWithLifecycle()
    LaunchedEffect(c.baseCurrency, c.lastStreetAt, c.lastFxAt) { vm.loadRate(c.baseCurrency); vm.metals() }
    val own = remember(c.zakatExtra) { c.zakatExtra.split(',').map { it.toLongOrNull() ?: 0L }.let { l -> List(3) { l.getOrElse(it) { 0L } } } }
    fun put(i: Int, v: Long?) = app.update { it.copy(zakatExtra = own.toMutableList().also { l -> l[i] = v ?: 0 }.joinToString(",")) }
    val counted = remember(s) { s.balances.filter { !it.account.archived && it.account.includeInNetWorth } }
    // What lies in investments is counted by what it is, so only the money of an account goes in here.
    val money = remember(s) { counted.filter { it.account.type != AccountType.CARD }.map { b -> b to maxOf(0L, b.base - s.context.toBase(b.account.id, s.assets[b.account.id]?.extra ?: 0)) } }
    val cash = money.filter { !it.first.account.savings }.sumOf { it.second }; val savings = money.filter { it.first.account.savings }.sumOf { it.second }
    val metals = remember(s) { s.assets.values.flatMap { it.views }.filter { it.holding.kind == AssetKind.GOLD || it.holding.kind == AssetKind.SILVER }.sumOf { it.base } }
    val decimals = Currencies.of(c.baseCurrency).decimals
    val basis = if (c.zakatGold) NisabBasis.GOLD else NisabBasis.SILVER
    val nisab = rate?.let { r -> ZakatMath.nisab(basis, Metals.price(c.goldGram, r, decimals), Metals.price(c.silverGram, r, decimals)) }
    val x = ZakatMath.work(ZakatInput(cash, savings, metals, own[0], own[1], own[2]), nisab, c.zakatSolar)
    Screen(t("Zakat"), onBack, help = HelpPage.ZAKAT) { inner ->
        ScreenList(inner) {
            item(key = "hero") {
                HeroCard {
                    HeroText(if (x.reached) t("Zakat due") else if (nisab == null) t("Zakat estimate") else t("Below the nisab"), style = MaterialTheme.typography.titleMedium)
                    BigMoney(x.due, Modifier.testTag("zakat_due"), color = LocalContentColor.current)
                    HeroText(when { nisab == null -> t("The nisab needs the price of metal and a dollar rate."); x.reached -> t("%1 of %2", if (c.zakatSolar) f.percent(258) else f.percent(250), f.money(x.base)); else -> t("Your %1 are below the nisab of %2, so nothing is due.", f.money(x.base), f.money(nisab)) })
                }
            }
            item(key = "sum") {
                SectionCard {
                    CardTitle(t("What is counted"))
                    val style = MaterialTheme.typography.titleSmall
                    ListRow(t("Cash and bank"), trailing = { MoneyText(cash, style = style) })
                    ListRow(t("Savings"), trailing = { MoneyText(savings, style = style) })
                    ListRow(t("Gold and silver"), subtitle = if (metals == 0L) t("Add what you own under Investments") else null, trailing = { MoneyText(metals, style = style) })
                    AmountBox(own[0].takeIf { it > 0 }, { put(0, it) }, t("Goods for trade and shares"), c.baseCurrency)
                    AmountBox(own[1].takeIf { it > 0 }, { put(1, it) }, t("Lent, and sure to come back"), c.baseCurrency)
                    AmountBox(own[2].takeIf { it > 0 }, { put(2, it) }, t("Debts that are due now"), c.baseCurrency)
                }
            }
            item(key = "nisab") {
                SectionCard {
                    CardTitle(t("Nisab"))
                    ChoiceChips(listOf(false, true), c.zakatGold, { if (it) f.t("85 g of gold") else f.t("595 g of silver") }) { v -> app.update { it.copy(zakatGold = v) } }
                    if (nisab != null) ListRow(t("Nisab today"), trailing = { MoneyText(nisab, Modifier.testTag("zakat_nisab"), style = MaterialTheme.typography.titleSmall) })
                    if (c.metalsAt > 0) FreshBadge(c.metalsAt, live = true)
                }
            }
            item(key = "day") {
                SectionCard {
                    CardTitle(t("When it is due"))
                    val hijri = HijriDate.from(s.today)
                    val saved = c.zakatDay.split('-').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }
                    @Composable fun words(h: HijriDate) = t("%1 %2 %3", f.digits("${h.day}"), t(HIJRI[h.month - 1]), f.digits("${h.year}"))
                    Hint(t("Today is %1.", words(hijri)))
                    if (saved != null) {
                        val next = HijriDate(hijri.year, saved[0].coerceIn(1, 12), saved[1].coerceIn(1, 30)).let { h -> if (h.toCalendar() < s.today) h.nextYear() else h }
                        val on = next.toCalendar()
                        ListRow(t("Next due"), subtitle = words(next), trailing = { Text(f.date(on), Modifier.testTag("zakat_day"), style = MaterialTheme.typography.titleSmall) })
                        Hint(t("In %1 days. The real day can differ by one, because it follows the moon.", f.digits("${s.today.daysUntil(on)}")))
                    }
                    DateBox(if (saved == null) t("Since when do you have this much?") else t("Another day"), null) { d -> d?.let { HijriDate.from(it).let { h -> app.update { x -> x.copy(zakatDay = "${h.month}-${h.day}") } } } }
                    SwitchRow(t("I pay by the solar year"), c.zakatSolar, t("It is eleven days longer, so the part is 2.58% instead of 2.5%.")) { v -> app.update { it.copy(zakatSolar = v) } }
                }
            }
            item(key = "note") { Hint(t("An estimate. Schools differ on jewellery, debts and the nisab. Ask somebody you trust about your own case.")) }
        }
    }
}

/** Two futures beside the one that is planned already. */
@Composable
fun ScenarioScreen(s: FinanceState, app: AppViewModel, onBack: () -> Unit) {
    val f = fmt
    val two = remember(s.settings.scenarios) { s.settings.scenarios.split('\n').map { l -> l.split(';').mapNotNull(LifeEvent::read) }.let { l -> List(2) { l.getOrElse(it) { emptyList() } } } }
    fun save(side: Int, l: List<LifeEvent>) = app.update { it.copy(scenarios = two.toMutableList().also { x -> x[side] = l }.joinToString("\n") { x -> x.joinToString(";") { e -> e.write() } }) }
    var editing by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val days = 365
    val lines by produceState<List<List<Long>>?>(null, s, two) {
        value = withContext(Dispatchers.Default) {
            val o = OutlookPlanner.plan(s.context, days)
            val start = o.forecast.points.first().balance
            listOf(o.forecast) .plus(two.map { Scenarios.with(o, s.today, start, days, it) }).map { x -> x.points.map { it.balance } }
        }
    }
    val colors = listOf(MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.primary, moneyColors.warning)
    val names = listOf(t("As it is"), t("Plan %1", "A"), t("Plan %1", "B"))
    Screen(t("Compare futures"), onBack, help = HelpPage.SCENARIOS) { inner ->
        ScreenList(inner) {
            item(key = "chart") {
                SectionCard {
                    CardTitle(t("Your balance in the next 12 months"))
                    val l = lines
                    if (l == null) { CircularProgressIndicator(Modifier.size(28.dp)); return@SectionCard }
                    val spoken = names.mapIndexed { i, n -> n + ": " + f.money(l[i].last()) }.joinToString(". ")
                    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    val rule = MaterialTheme.colorScheme.outlineVariant
                    Canvas(Modifier.fillMaxWidth().height(190.dp).padding(vertical = 10.dp).semantics { contentDescription = spoken }.testTag("scenario_chart")) {
                        val low = minOf(0L, l.minOf { it.min() }); val high = maxOf(1L, l.maxOf { it.max() })
                        fun yOf(v: Long) = size.height * (1f - ((v - low).toDouble() / (high - low)).toFloat())
                        drawLine(rule, Offset(0f, yOf(0)), Offset(size.width, yOf(0)), 1.dp.toPx())
                        l.forEachIndexed { i, points ->
                            if (i > 0 && two[i - 1].isEmpty()) return@forEachIndexed
                            val p = Path(); points.forEachIndexed { k, v -> val x = size.width * k / (points.size - 1).coerceAtLeast(1); val at = if (rtl) size.width - x else x; if (k == 0) p.moveTo(at, yOf(v)) else p.lineTo(at, yOf(v)) }
                            drawPath(p, colors[i], style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = if (i == 0) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null))
                        }
                    }
                    names.forEachIndexed { i, n ->
                        if (i > 0 && two[i - 1].isEmpty()) return@forEachIndexed
                        val worst = l[i].min()
                        ListRow(n, leading = { LegendDot(colors[i]) }, subtitle = if (worst < 0) t("Runs short: down to %1 on %2", f.money(worst), f.date(s.today.plusDays(l[i].indexOf(worst)))) else t("Lowest point: %1", f.money(worst)), trailing = { MoneyText(l[i].last(), Modifier.testTag("scenario_end_$i"), style = MaterialTheme.typography.titleSmall, color = if (l[i].last() < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface) })
                    }
                }
            }
            two.forEachIndexed { side, events ->
                item(key = "side$side") {
                    SectionCard {
                        CardTitle(names[side + 1], action = t("Add"), onAction = { editing = side to -1 })
                        if (events.isEmpty()) Hint(if (side == 0) t("For example: a car, 5,000,000 now and 400,000 a month.") else t("For example: the car and a bigger flat."))
                        events.forEachIndexed { i, e ->
                            ListRow(e.name, onClick = { editing = side to i }, subtitle = listOfNotNull(e.once.takeIf { it != 0L }?.let { f.money(it, signed = true) + " " + t("once") }, e.monthly.takeIf { it != 0L }?.let { f.money(it, signed = true) + " " + t("a month") }, if (e.afterMonths > 0) t("in %1 months", f.digits("${e.afterMonths}")) else null).joinToString(" · "))
                        }
                        if (side == 1 && events.isEmpty() && two[0].isNotEmpty()) LinkButton({ save(1, two[0]) }) { Text(t("Begin with a copy of plan %1", "A")) }
                    }
                }
            }
            item(key = "note") { Hint(t("Nothing here changes your ledger. The dashed line is how things go on without a change.")) }
        }
    }
    editing?.let { (side, at) ->
        val old = two[side].getOrNull(at) ?: LifeEvent("")
        var name by rememberSaveable { mutableStateOf(old.name) }
        var income by rememberSaveable { mutableStateOf(old.once > 0 || old.monthly > 0) }
        var once by rememberSaveable { mutableStateOf(kotlin.math.abs(old.once).takeIf { it > 0 }) }
        var monthly by rememberSaveable { mutableStateOf(kotlin.math.abs(old.monthly).takeIf { it > 0 }) }
        var after by rememberSaveable { mutableStateOf(old.afterMonths) }
        var months by rememberSaveable { mutableStateOf(old.months) }
        FormSheet(if (at < 0) t("What changes?") else old.name, { editing = null }, t("Save"), name.isNotBlank() && (once != null || monthly != null), {
            val sign = if (income) 1 else -1
            val e = LifeEvent(name.trim(), sign * (once ?: 0), sign * (monthly ?: 0), after, months)
            save(side, if (at < 0) two[side] + e else two[side].mapIndexed { i, x -> if (i == at) e else x }); editing = null
        }, if (at < 0) null else ({ save(side, two[side].filterIndexed { i, _ -> i != at }); editing = null })) {
            if (at < 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Car", "Bigger flat", "New job").forEach { n -> val x = t(n); Chip(x) { name = x; income = n == "New job"; if (n == "Car") months = 36 } } }
            TextBox(name, { name = it.take(40) }, t("Name"), Modifier.testTag("event_name"))
            ChoiceChips(listOf(false, true), income, { if (it) f.t("Money comes in") else f.t("Money goes out") }) { income = it }
            AmountBox(once, { once = it }, t("Once"), s.settings.baseCurrency, Modifier.testTag("event_once"))
            AmountBox(monthly, { monthly = it }, t("Every month"), s.settings.baseCurrency, Modifier.testTag("event_monthly"))
            Text(t("When does it begin?"), style = MaterialTheme.typography.titleSmall)
            ChoiceChips(listOf(0, 1, 3, 6), after, { m -> if (m == 0) f.t("Now") else f.t("in %1 months", f.digits("$m")) }) { after = it }
            if (monthly != null) { Text(t("For how long?"), style = MaterialTheme.typography.titleSmall); ChoiceChips(listOf(0, 6, 12, 24, 36), months, { m -> if (m == 0) f.t("Always") else f.t("%1 months", f.digits("$m")) }) { months = it } }
        }
    }
}

/** One month of expenses somebody else pays back, as one PDF. */
@Composable
fun ClaimScreen(s: FinanceState, plan: PlanViewModel, vm: ExtrasViewModel, onBack: () -> Unit) {
    val f = fmt; val context = LocalContext.current
    var back by rememberSaveable { mutableStateOf(0) }
    var who by rememberSaveable { mutableStateOf("") }
    var all by rememberSaveable { mutableStateOf(false) }
    var mileage by rememberSaveable { mutableStateOf(true) }
    var photos by rememberSaveable { mutableStateOf(true) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val trips by plan.trips.collectAsStateWithLifecycle(); val receipts by plan.receipts.collectAsStateWithLifecycle()
    val period: Period = remember(back, s.today) { TimeRanges.monthOf(s.today.plusMonths(-back)) }
    val entries = remember(s, period, all) { s.transactions.filter { it.type == TxType.EXPENSE && it.date in period && (all || it.scope == TxScope.BUSINESS || it.taxDeductible) }.sortedBy { it.date } }
    var left by remember(period, all) { mutableStateOf(setOf<Long>()) }
    val chosen = entries.filter { it.id !in left }
    val driven = if (mileage) trips.filter { it.date in period }.sumOf { it.value } else 0L
    Screen(t("Expense claim"), onBack, help = HelpPage.BUSINESS) { inner ->
        ScreenList(inner) {
            item(key = "what") {
                SectionCard {
                    CardTitle(t("What goes in"))
                    ChoiceChips(listOf(0, 1, 2), back, { f.month(TimeRanges.monthOf(s.today.plusMonths(-it)).start) }) { back = it }
                    ChoiceChips(listOf(false, true), all, { if (it) f.t("All expenses") else f.t("Business and tax") }) { all = it }
                    TextBox(who, { who = it.take(60) }, t("Your name (optional)"))
                    SwitchRow(t("Mileage"), mileage) { mileage = it }
                    SwitchRow(t("Photos of the receipts"), photos) { photos = it }
                }
            }
            item(key = "sum") {
                SectionCard {
                    ListRow(t("To be paid back"), subtitle = t("%1 entries", f.digits("${chosen.size}")), trailing = { MoneyText(MoneyMath.add(chosen.sumOf { MoneyMath.abs(it.baseAmount) }, driven), Modifier.testTag("claim_total")) })
                    Button({ vm.claim(context, s, f, period, chosen, who, mileage, photos) { sendFile(context, it, "application/pdf", f.t("Expense claim")) } }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("claim_make"), enabled = !busy && (chosen.isNotEmpty() || driven > 0)) { Text(t("Make the PDF")) }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            if (entries.isEmpty()) item(key = "none") { Hint(t("Nothing is marked as business or tax in this month. Choose All expenses, or mark an entry under More.")) }
            items(entries.size, key = { entries[it].id }) { i ->
                val x = entries[i]
                ListRow(x.payee.ifBlank { x.note }.ifBlank { t("Expense") }, subtitle = listOfNotNull(f.date(x.date), if (receipts.any { it.transactionId == x.id }) t("with receipt") else null).joinToString(" · "), onClick = { left = if (x.id in left) left - x.id else left + x.id },
                    leading = { Checkbox(x.id !in left, null) }, trailing = { MoneyText(MoneyMath.abs(x.amount), currency = x.currency, style = MaterialTheme.typography.titleSmall) })
            }
        }
    }
}

/** Every contract, invoice and voice memo, and what it belongs to. */
@Composable
fun AttachmentsScreen(s: FinanceState, vm: ExtrasViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val files by vm.files.collectAsStateWithLifecycle()
    Screen(t("Files and voice notes"), onBack, help = HelpPage.FILES) { inner ->
        ScreenList(inner) {
            item(key = "add") { SectionCard { CardTitle(t("Files on their own")); Files(FileOf.DOCUMENT, 0, vm) } }
            val of = files.filter { it.kind != FileOf.DOCUMENT.name }
            if (of.isEmpty()) item(key = "hint") { Hint(t("Contracts, invoices and voice notes can also hang on an entry, an installment plan or an invoice. Open it and tap Attach.")) }
            else item(key = "rest") {
                SectionCard {
                    CardTitle(t("With an entry or a plan"))
                    of.forEach { x ->
                        FileRow(x, vm, when (x.kind) {
                            FileOf.ENTRY.name -> s.transactions.firstOrNull { it.id == x.refId }?.let { e -> e.payee.ifBlank { null } ?: f.date(e.date) }
                            else -> if (x.kind == FileOf.SUBSCRIPTION.name) s.context.recurring.firstOrNull { it.id == x.refId }?.name else t(if (x.kind == FileOf.INSTALLMENT.name) "Installment plan" else "Invoice")
                        }) { if (x.kind == FileOf.ENTRY.name) go("tx/${x.refId}") else go(when (x.kind) { FileOf.INVOICE.name -> "business"; FileOf.SUBSCRIPTION.name -> "subscriptions"; else -> "commitments" }) }
                    }
                }
            }
            item(key = "note") { Hint(t("Files are encrypted on this phone. Up to 15 MB each.")) }
        }
    }
}

/** What is attached to one thing, with a button to add a file or to speak a note. */
@Composable
internal fun Files(of: FileOf, ref: Long, vm: ExtrasViewModel = koinViewModel()) {
    val context = LocalContext.current; val f = fmt
    val files by vm.files.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.attach(context, of, ref, uri) }
    val memo = remember { VoiceMemo(context) }
    var recording by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) recording = memo.start() else Messages.show("Mizan may not use the microphone. You can allow it in the settings of your phone.") }
    DisposableEffect(memo) { onDispose { memo.drop() } }
    files.filter { it.kind == of.name && it.refId == ref }.forEach { FileRow(it, vm, null, null) }
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ pick.launch(arrayOf("application/pdf", "image/*", "audio/*")) }, Modifier.testTag("attach_file")) { Icon(Icons.Rounded.AttachFile, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(t("Attach file")) }
        val name = t("Voice note") + " " + f.date(Clock.today())
        OutlinedButton({
            if (recording) { recording = false; memo.stop()?.let { vm.attachVoice(of, ref, "$name.m4a", it) } }
            else if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) recording = memo.start()
            else ask.launch(android.Manifest.permission.RECORD_AUDIO)
        }, Modifier.testTag("attach_voice")) { Icon(if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(if (recording) t("Stop") else t("Voice note")) }
    }
    if (recording) Hint(t("Recording…"))
}

@Composable
private fun FileRow(x: AttachmentEntity, vm: ExtrasViewModel, belongs: String?, onGo: (() -> Unit)?) {
    val context = LocalContext.current; val scope = rememberCoroutineScope(); val f = fmt
    val sound = x.mime.startsWith("audio/")
    var playing by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    DisposableEffect(x.id) { onDispose { playing?.release() } }
    ListRow(x.name, subtitle = listOfNotNull(belongs, f.t("%1 KB", f.digits("${maxOf(1, x.bytes / 1_024)}"))).joinToString(" · "), leading = { Icon(if (sound) (if (playing != null) Icons.Rounded.Stop else Icons.Rounded.PlayArrow) else if (x.mime == "application/pdf") Icons.Rounded.PictureAsPdf else if (x.mime.startsWith("image/")) Icons.Rounded.Image else Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary) },
        onClick = {
            playing?.let { it.release(); playing = null } ?: scope.launch {
                val file = vm.open(context, x) ?: return@launch
                if (sound) runCatching { android.media.MediaPlayer().apply { setDataSource(file.path); setOnCompletionListener { it.release(); playing = null }; prepare(); start() } }.onSuccess { playing = it }.onFailure { Messages.show("That file could not be opened.") }
                else runCatching {
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, x.mime).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }.onFailure { Messages.show("No app was found that can open this file.") }
            }
        }, trailing = { Row { if (onGo != null) LinkButton(onGo) { Text(t("Open")) }; IconButton({ vm.detach(x) }) { Icon(Icons.Rounded.Close, t("Remove")) } } })
}

/** Records into a file that only this app can read, and which is gone as soon as it is sealed. */
private class VoiceMemo(private val context: android.content.Context) {
    private var recorder: android.media.MediaRecorder? = null
    private var file: File? = null
    fun start(): Boolean = runCatching {
        val out = File(context.cacheDir, "memo.m4a"); file = out
        @Suppress("DEPRECATION") val r = if (android.os.Build.VERSION.SDK_INT >= 31) android.media.MediaRecorder(context) else android.media.MediaRecorder()
        recorder = r
        r.setAudioSource(android.media.MediaRecorder.AudioSource.MIC); r.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4); r.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(48_000); r.setAudioSamplingRate(22_050); r.setMaxDuration(10 * 60_000); r.setOutputFile(out.path); r.prepare(); r.start()
    }.onFailure { drop(); Messages.show("The microphone is in use by another app.") }.isSuccess
    /** Null when it was too short to hold anything. */
    fun stop(): File? { val r = recorder ?: return null; recorder = null; val ok = runCatching { r.stop() }.isSuccess; r.release(); return file?.takeIf { ok } }
    fun drop() { recorder?.let { r -> runCatching { r.stop() }; r.release() }; recorder = null; file?.delete() }
}
