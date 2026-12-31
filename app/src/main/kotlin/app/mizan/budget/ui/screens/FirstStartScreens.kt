package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import app.mizan.budget.ui.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mizan.budget.R
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.Clock
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.CategoryIcons
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.CurrencyPicker
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Starter
import app.mizan.core.domain.StarterTemplate
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.BudgetLevel
import app.mizan.core.math.Currencies
import app.mizan.core.math.MoneyPlan
import app.mizan.core.math.PlanKind
import app.mizan.core.math.SmallNotes
import kotlinx.coroutines.launch

/** The first start, one thing per page: log in or not, what the app does, then one choice at a time. */
private enum class FirstPage { WELCOME, ENTRIES, BUDGETS, GOALS, CURRENCY, ACCOUNTS, MODE, CATEGORIES, SHARING, PAYDAY }

private val introduction = setOf(FirstPage.ENTRIES, FirstPage.BUDGETS, FirstPage.GOALS)

@Composable
fun OnboardingScreen(settings: AppSettings, app: AppViewModel, onAccount: () -> Unit, ahead: Boolean = false, onRestore: () -> Unit) {
    val f = fmt
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val pages = FirstPage.entries
    val pager = rememberPagerState { pages.size }
    var template by rememberSaveable { mutableStateOf(StarterTemplate.ZERO_BASED) }
    var currency by rememberSaveable { mutableStateOf(settings.baseCurrency) }
    var payday by rememberSaveable { mutableStateOf(BudgetCycle.Monthly(1).encode()) }
    // What is left out, as [StarterChoice] names it. Categories typed here are kept as typed.
    var skipped by rememberSaveable { mutableStateOf(listOf<String>()) }
    var added by rememberSaveable { mutableStateOf(listOf<String>()) }
    var typed by rememberSaveable { mutableStateOf("") }
    var wallets by rememberSaveable(stateSaver = StartingAccounts) { mutableStateOf(listOf<Account>()) }
    var starting by rememberSaveable { mutableStateOf(false) }
    var planned by rememberSaveable { mutableStateOf(MoneyPlan.of(PlanKind.FIFTY).write()) }
    var quick by rememberSaveable { mutableStateOf(false) }
    val loggedIn = settings.accountReady

    fun add() {
        val name = typed.trim()
        if (name.isNotEmpty() && added.none { it.equals(name, true) } && Starter.setup(template).categories.none { f.t(it.name).equals(name, true) }) added = added + name
        typed = ""
    }
    fun open(page: FirstPage) { scope.launch { pager.animateScrollToPage(page.ordinal) } }
    /** Only the page that has come to rest leads on, so a double tap does not skip one. */
    fun next(from: FirstPage) { if (pager.settledPage == from.ordinal) open(pages[from.ordinal + 1]) }

    // Back from the account page with a login or without one, the introduction comes next.
    LaunchedEffect(loggedIn, ahead) { if ((loggedIn || ahead) && pager.currentPage == FirstPage.WELCOME.ordinal) pager.animateScrollToPage(FirstPage.ENTRIES.ordinal) }
    LaunchedEffect(pager.settledPage) { focus.clearFocus() }
    BackHandler(pager.currentPage > 0) { open(pages[pager.currentPage - 1]) }

    if (quick) QuickStart(settings, app, currency, { currency = it }) { quick = false }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                val here = pages[pager.currentPage]
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (here != FirstPage.WELCOME) {
                        IconButton({ open(pages[here.ordinal - 1]) }, Modifier.testTag("onboarding_back")) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Back")) }
                        Steps(here.ordinal, pages.size - 1, Modifier.weight(1f).padding(horizontal = 8.dp))
                        // Every page has an answer already, so each of them can be skipped. The last one has its Start button.
                        if (here != pages.last()) TextButton({ if (here in introduction) open(FirstPage.CURRENCY) else next(here) }, Modifier.testTag("onboarding_skip")) { Text(t("Skip")) } else Box(Modifier.size(48.dp))
                    }
                }
                HorizontalPager(pager, Modifier.weight(1f).testTag("onboarding_pages")) { index ->
                    when (val page = pages[index]) {
                        FirstPage.WELCOME -> Welcome(settings, app, { next(page) }, onAccount, onRestore, { quick = true }) { starting = true; app.startDemo(f.strings, currency) { starting = false } }
                        FirstPage.ENTRIES -> Page(page, t("Write down an expense in seconds"), t("Type the amount and tap a category, say it out loud, or scan the receipt. It all works without internet."), ::next) { EntriesExample(settings.baseCurrency) }
                        FirstPage.BUDGETS -> Page(page, t("See what you can still spend"), t("Set a limit for a category and Mizan shows how much is left until your next payday."), ::next) { BudgetsExample(settings.baseCurrency) }
                        FirstPage.GOALS -> Page(page, t("Save for what matters"), t("Goals show how much to put aside each month. Debts, investments, shopping lists and a family budget are there when you need them."), ::next) { GoalsExample(settings.baseCurrency) }
                        FirstPage.CURRENCY -> Page(page, t("Which currency do you use?"), t("Totals are shown in it. Accounts and entries can still use any other currency."), ::next) {
                            CurrencyPicker(t("Main currency"), Currencies.of(currency)) { currency = it.code }
                        }
                        FirstPage.ACCOUNTS -> Page(page, t("Where is your money now?"), t("Add your wallet, bank and cards with what is in them. You can skip this and add them later."), ::next) {
                            AccountRows(wallets, currency) { wallets = it }
                        }
                        FirstPage.MODE -> Page(page, t("Choose your savings plan"), t("It says how much of your income is for what. You find it again under Limits and Savings, and can change it any time."), ::next) {
                            PlanChoice(MoneyPlan.read(planned), sampleSalary(currency), currency) { planned = it.write() }
                        }
                        FirstPage.CATEGORIES -> Page(page, t("Pick your categories"), t("All of them are ticked. Untick what you do not need, or add your own. You can change this any time under Categories."), { add(); next(it) }) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(StarterTemplate.ZERO_BASED to "All categories", StarterTemplate.FREELANCER to "All, and a dollar account", StarterTemplate.MINIMAL to "Only a few", StarterTemplate.BLANK to "None").forEach { (x, name) ->
                                    Chip(t(name), template == x, modifier = Modifier.testTag("start_${x.name.lowercase()}")) { template = x; skipped = emptyList() }
                                }
                            }
                            Starter.setup(template).categories.let { l ->
                                if (l.isNotEmpty()) TickAll(l.count { it.name !in skipped }, l.size, { skipped = emptyList() }) { skipped = l.map { it.name } }
                                StarterChoice(l, skipped) { skipped = it }
                            }
                            if (added.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                added.forEach { name -> Chip(name, true) { added = added - name } }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextBox(typed, { typed = it.take(40) }, t("New category"), Modifier.weight(1f).testTag("onboarding_category"))
                                LinkButton({ add() }, enabled = typed.isNotBlank()) { Text(t("Add")) }
                            }
                        }
                        FirstPage.SHARING -> Page(page, t("Help Mizan get better?"), t("Mizan is new. Both of these are off, and you can change your mind any time under Security and privacy."), ::next) {
                            ShareChoices(settings, { v -> app.update { it.copy(crashReports = v, crashAsked = true) } }) { v -> app.update { it.copy(betaShare = v) } }
                        }
                        FirstPage.PAYDAY -> Page(page, t("When do you get paid?"), t("Your budgets start again on that day."), {
                            if (pager.settledPage == page.ordinal) {
                                add(); starting = true
                                app.finishOnboarding(template, currency, BudgetCycle.decode(payday), settings.language, f.strings, skipped.toSet(), added, wallets.map { a -> a.copy(id = 0, name = a.name.trim().ifEmpty { f.t(startName(a.type)) }) }, MoneyPlan.read(planned)) { starting = false }
                            }
                        }, enabled = !starting) { CycleEditor(BudgetCycle.decode(payday), Clock.today()) { payday = it.encode() } }
                    }
                }
            }
        }
    }
}

/** Everything with a sensible answer already. Only the currency cannot be guessed. */
@Composable
private fun QuickStart(settings: AppSettings, app: AppViewModel, currency: String, onCurrency: (String) -> Unit, onDismiss: () -> Unit) {
    val f = fmt
    var simple by rememberSaveable { mutableStateOf(false) }
    var starting by rememberSaveable { mutableStateOf(false) }
    FormSheet(t("Start in 10 seconds"), onDismiss, t("Start"), !starting, {
        starting = true
        app.update { it.copy(simpleMode = simple) }
        app.finishOnboarding(StarterTemplate.ZERO_BASED, currency, BudgetCycle.Monthly(1), settings.language, f.strings) { starting = false }
    }) {
        CurrencyPicker(t("Main currency"), Currencies.of(currency)) { onCurrency(it.code) }
        SwitchRow(t("Simple mode"), simple, t("Only Home, entries, limits and the most needed tools. Everything else waits until you switch this off.")) { simple = it }
        Hint(t("You start with one cash account and all categories. Accounts, payday and a plan can be added at any time."))
    }
}

/** How far along the first start is. The welcome page does not count. */
@Composable
private fun Steps(done: Int, all: Int, modifier: Modifier) {
    val spoken = t("Step %1 of %2", fmt.digits("$done"), fmt.digits("$all"))
    Row(modifier.clearAndSetSemantics { contentDescription = spoken }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(all) { i -> Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (i < done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)) }
    }
}

@Composable
private fun Page(page: FirstPage, title: String, body: String, onNext: (FirstPage) -> Unit, enabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val last = page == FirstPage.entries.last()
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            VSpace(4.dp)
            content()
        }
        Button({ onNext(page) }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).heightIn(min = 54.dp).testTag(if (last) "onboarding_start" else "onboarding_next"), enabled = enabled) { Text(if (last) t("Start") else t("Continue")) }
    }
}

@Composable
private fun Welcome(settings: AppSettings, app: AppViewModel, onNext: () -> Unit, onAccount: () -> Unit, onRestore: () -> Unit, onQuick: () -> Unit, onDemo: () -> Unit) {
    val f = fmt
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Box(Modifier.size(104.dp).clip(RoundedCornerShape(30.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(156.dp))
            }
            VSpace(4.dp)
            Text(t("Know what you can spend"), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
            Text(t("No ads, no limits. Your entries stay encrypted on this phone, and an account is optional. Only exchange rates are downloaded, and nothing about you is sent."), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (Strings.LANGUAGES.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Strings.LANGUAGES.forEach { (code, name) -> Chip(name, code == f.strings.language) { app.update { it.copy(language = code) } } }
            }
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            if (settings.accountEmail.isEmpty()) {
                // Someone who moves to a new phone gets everything back from here.
                Button(onAccount, Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("onboarding_account")) { Icon(Icons.Rounded.AccountCircle, null, Modifier.padding(end = 8.dp).size(20.dp)); Text(t("Already have an account? Log in to restore")) }
                OutlinedButton(onNext, Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("onboarding_next")) { Text(t("I am new here")) }
            } else {
                Chip(t("Logged in as %1", settings.accountEmail), true, Icons.Rounded.AccountCircle, Modifier.testTag("onboarding_account")) { onAccount() }
                Button(onNext, Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("onboarding_next")) { Text(t("Continue")) }
            }
            TextButton(onQuick, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("onboarding_quick")) { Text(t("Just pick a currency and start")) }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                LinkButton(onDemo, Modifier.heightIn(min = 48.dp).testTag("onboarding_demo")) { Text(t("Try the demo household")) }
                LinkButton(onRestore, Modifier.heightIn(min = 48.dp)) { Text(t("I have a backup")) }
            }
        }
    }
}

private fun startName(x: AccountType) = when (x) { AccountType.CASH -> "Cash"; AccountType.BANK -> "Bank"; AccountType.CARD -> "Credit card"; AccountType.EWALLET -> "E-wallet"; else -> "Savings" }
private val startTypes = listOf(AccountType.CASH, AccountType.BANK, AccountType.CARD, AccountType.EWALLET, AccountType.SAVINGS)

/** Survives turning the phone or a look at the account page. */
private val StartingAccounts = androidx.compose.runtime.saveable.listSaver<List<Account>, String>(
    { l -> l.flatMap { listOf(it.type.name, it.name, it.currency, "${it.openingBalance}", "${it.color}", "${it.id}") } },
    { l -> l.chunked(6).map { x -> val (type, name, currency, opening, color) = x; Account(id = x[5].toLong(), name = name, type = AccountType.valueOf(type), currency = currency, openingBalance = opening.toLong(), color = color.toInt(), savings = type == "SAVINGS") } },
)

/** What somebody owns on the first day, one card for each place. A credit card starts with what is owed on it. */
@Composable
private fun AccountRows(list: List<Account>, currency: String, onChange: (List<Account>) -> Unit) {
    val f = fmt
    fun change(i: Int, a: Account) = onChange(list.mapIndexed { k, x -> if (k == i) a else x })
    val focus = LocalFocusManager.current
    // A new card comes into sight by itself, with the keyboard out of the way.
    val fresh = androidx.compose.runtime.remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var last by androidx.compose.runtime.remember { mutableStateOf(list.size) }
    LaunchedEffect(list.size) { if (list.size > last) { kotlinx.coroutines.delay(350); fresh.bringIntoView() }; last = list.size }
    // The boxes remember what is typed, so each stays with its own card when another one goes.
    list.forEachIndexed { i, a -> androidx.compose.runtime.key(a.id) {
        SectionCard(if (i == list.lastIndex) Modifier.bringIntoViewRequester(fresh) else Modifier) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.name.ifBlank { f.t(startName(a.type)) }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton({ onChange(list.filterIndexed { k, _ -> k != i }) }, Modifier.testTag("start_remove_$i")) { Icon(Icons.Rounded.Close, t("Remove")) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                startTypes.forEach { x -> Chip(f.t(startName(x)), a.type == x, CategoryIcons.account(x), Modifier.testTag("start_type_${i}_${x.name.lowercase()}")) {
                    val v = app.mizan.core.math.MoneyMath.abs(a.openingBalance)
                    change(i, a.copy(type = x, savings = x == AccountType.SAVINGS, openingBalance = if (x == AccountType.CARD) -v else v))
                } }
            }
            VSpace(8.dp)
            TextBox(a.name, { change(i, a.copy(name = it.take(40))) }, t("Name, for example %1", f.t(startName(a.type))), Modifier.testTag("start_name_$i"))
            VSpace(8.dp)
            // The figure is kept in the smallest unit, so another currency starts the box again.
            CurrencyPicker(t("Currency"), Currencies.of(a.currency)) { change(i, a.copy(currency = it.code, openingBalance = if (Currencies.of(a.currency).decimals == it.decimals) a.openingBalance else 0)) }
            VSpace(8.dp)
            androidx.compose.runtime.key(a.currency) {
                AmountBox(app.mizan.core.math.MoneyMath.abs(a.openingBalance).takeIf { it > 0 }, { v -> change(i, a.copy(openingBalance = (v ?: 0).let { if (a.type == AccountType.CARD) -it else it })) }, if (a.type == AccountType.CARD) t("What you owe on it now") else t("What is in it now"), a.currency, Modifier.testTag("start_amount_$i"))
            }
        }
    } }
    OutlinedButton({
        focus.clearFocus()
        val type = startTypes.firstOrNull { x -> list.none { it.type == x } } ?: AccountType.BANK
        onChange(list + Account(id = (list.maxOfOrNull { it.id } ?: 0) + 1, name = "", type = type, currency = currency, color = AccountColors[list.size % AccountColors.size], savings = type == AccountType.SAVINGS))
    }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("start_add_account")) { Icon(Icons.Rounded.Add, null, Modifier.padding(end = 8.dp)); Text(if (list.isEmpty()) t("Add an account") else t("Add another account")) }
    if (list.isEmpty()) Hint(t("Without any, you start with an empty cash account."))
}

/** Round figures that look right in dollars and in dinars. */
private fun example(amount: Long, currency: String): Long {
    var unit = 1L
    repeat(Currencies.of(currency).decimals) { unit *= 10 }
    return amount * unit * if (SmallNotes.thousands(unit, currency) != null) 1_000 else 1
}

@Composable
private fun EntriesExample(currency: String) {
    val f = fmt
    SectionCard {
        Hint(t("Example"))
        listOf(Triple("Groceries", "cart", -45L), Triple("Fuel", "fuel", -25L), Triple("Coffee", "coffee", -3L), Triple("Salary", "work", 1_500L)).forEachIndexed { i, (name, icon, amount) ->
            ListRow(f.t(name), leading = { CategoryDot(icon, COLORS[i]) }, trailing = { Text(f.money(example(amount, currency), currency, signed = true), style = MaterialTheme.typography.titleMedium, color = if (amount > 0) moneyColors.income else MaterialTheme.colorScheme.onSurface) })
        }
    }
}

@Composable
private fun BudgetsExample(currency: String) {
    val f = fmt
    HeroCard {
        HeroText(t("Safe to spend"))
        Text(f.money(example(320, currency), currency), style = MaterialTheme.typography.headlineLarge)
        HeroText(t("Example"))
    }
    SectionCard {
        listOf(Triple("Groceries", 6_200L, BudgetLevel.OK), Triple("Food", 8_800L, BudgetLevel.WARNING), Triple("Fuel", 3_500L, BudgetLevel.OK)).forEachIndexed { i, (name, used, level) ->
            if (i > 0) VSpace(12.dp)
            Row(Modifier.fillMaxWidth()) {
                Text(f.t(name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(f.percent(used), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            BudgetBar(used, null, level)
        }
    }
}

@Composable
private fun GoalsExample(currency: String) {
    val f = fmt
    SectionCard {
        Hint(t("Example"))
        listOf(Triple("Emergency fund", 1_200L, 2_000L), Triple("Vacation", 300L, 1_200L)).forEach { (name, saved, target) ->
            VSpace(10.dp)
            Text(f.t(name), style = MaterialTheme.typography.titleMedium)
            Text(t("%1 of %2", f.money(example(saved, currency), currency), f.money(example(target, currency), currency)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BudgetBar(saved * 10_000 / target, null, BudgetLevel.OK)
        }
    }
}

private val COLORS = listOf(0xFF2E7D6B.toInt(), 0xFFC2703D.toInt(), 0xFF8D6E63.toInt(), 0xFF3F7CAC.toInt())
