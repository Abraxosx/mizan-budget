package app.mizan.budget.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material3.Button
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
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CategoryDot
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.CurrencyPicker
import app.mizan.budget.ui.HeroCard
import app.mizan.budget.ui.HeroText
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.Strings
import app.mizan.budget.ui.TextBox
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.math.BudgetLevel
import app.mizan.core.domain.Starter
import app.mizan.core.domain.StarterTemplate
import app.mizan.core.math.BudgetCycle
import app.mizan.core.math.Currencies
import app.mizan.core.math.SmallNotes
import kotlinx.coroutines.launch

/** The first start, one thing per page: log in or not, what the app does, then one choice at a time. */
private enum class FirstPage { WELCOME, ENTRIES, BUDGETS, GOALS, CURRENCY, MODE, CATEGORIES, PAYDAY }

private val introduction = setOf(FirstPage.ENTRIES, FirstPage.BUDGETS, FirstPage.GOALS)

@Composable
fun OnboardingScreen(settings: AppSettings, app: AppViewModel, onAccount: () -> Unit, onRestore: () -> Unit) {
    val f = fmt
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val pages = FirstPage.entries
    val pager = rememberPagerState { pages.size }
    var template by rememberSaveable { mutableStateOf(StarterTemplate.FIFTY_THIRTY_TWENTY) }
    var currency by rememberSaveable { mutableStateOf(settings.baseCurrency) }
    var payday by rememberSaveable { mutableStateOf(BudgetCycle.Monthly(1).encode()) }
    // What is left out, as [StarterChoice] names it. Categories typed here are kept as typed.
    var skipped by rememberSaveable { mutableStateOf(Starter.setup(template).optional.toList()) }
    var added by rememberSaveable { mutableStateOf(listOf<String>()) }
    var typed by rememberSaveable { mutableStateOf("") }
    var starting by rememberSaveable { mutableStateOf(false) }
    val loggedIn = settings.accountReady

    fun add() {
        val name = typed.trim()
        if (name.isNotEmpty() && added.none { it.equals(name, true) } && Starter.setup(template).categories.none { f.t(it.name).equals(name, true) }) added = added + name
        typed = ""
    }
    fun open(page: FirstPage) { scope.launch { pager.animateScrollToPage(page.ordinal) } }
    /** Only the page that has come to rest leads on, so a double tap does not skip one. */
    fun next(from: FirstPage) { if (pager.settledPage == from.ordinal) open(pages[from.ordinal + 1]) }

    // Back from the account page with a login, the introduction comes next.
    LaunchedEffect(loggedIn) { if (loggedIn && pager.currentPage == FirstPage.WELCOME.ordinal) pager.animateScrollToPage(FirstPage.ENTRIES.ordinal) }
    LaunchedEffect(pager.settledPage) { focus.clearFocus() }
    BackHandler(pager.currentPage > 0) { open(pages[pager.currentPage - 1]) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                val here = pages[pager.currentPage]
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (here != FirstPage.WELCOME) {
                        IconButton({ open(pages[here.ordinal - 1]) }, Modifier.testTag("onboarding_back")) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Back")) }
                        Steps(here.ordinal, pages.size - 1, Modifier.weight(1f).padding(horizontal = 8.dp))
                        if (here in introduction) TextButton({ open(FirstPage.CURRENCY) }, Modifier.testTag("onboarding_skip")) { Text(t("Skip")) } else Box(Modifier.size(48.dp))
                    }
                }
                HorizontalPager(pager, Modifier.weight(1f).testTag("onboarding_pages")) { index ->
                    when (val page = pages[index]) {
                        FirstPage.WELCOME -> Welcome(settings, app, { next(page) }, onAccount, onRestore)
                        FirstPage.ENTRIES -> Page(page, t("Write down an expense in seconds"), t("Type the amount and tap a category, say it out loud, or scan the receipt. It all works without internet."), ::next) { EntriesExample(settings.baseCurrency) }
                        FirstPage.BUDGETS -> Page(page, t("See what you can still spend"), t("Set a limit for a category and Mizan shows how much is left until your next payday."), ::next) { BudgetsExample(settings.baseCurrency) }
                        FirstPage.GOALS -> Page(page, t("Save for what matters"), t("Goals show how much to put aside each month. Debts, investments, shopping lists and a family budget are there when you need them."), ::next) { GoalsExample(settings.baseCurrency) }
                        FirstPage.CURRENCY -> Page(page, t("Which currency do you use?"), t("Totals are shown in it. Accounts and entries can still use any other currency."), ::next) {
                            CurrencyPicker(t("Main currency"), Currencies.of(currency)) { currency = it.code }
                        }
                        FirstPage.MODE -> Page(page, t("Choose your saving mode"), t("You can change this later in Settings, under Starting setup."), ::next) {
                            TemplateChoice(template) { x -> template = x; skipped = Starter.setup(x).optional.toList() }
                        }
                        FirstPage.CATEGORIES -> Page(page, t("Pick your categories"), t("Open a category to see its subcategories. Untick what you do not need, or add your own. You can change all of this later."), { add(); next(it) }) {
                            StarterChoice(Starter.setup(template).categories, skipped) { skipped = it }
                            if (added.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                added.forEach { name -> Chip(name, true) { added = added - name } }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextBox(typed, { typed = it.take(40) }, t("New category"), Modifier.weight(1f).testTag("onboarding_category"))
                                TextButton({ add() }, enabled = typed.isNotBlank()) { Text(t("Add")) }
                            }
                        }
                        FirstPage.PAYDAY -> Page(page, t("When do you get paid?"), t("Your budgets start again on that day."), {
                            if (pager.settledPage == page.ordinal) {
                                add(); starting = true
                                app.finishOnboarding(template, currency, BudgetCycle.decode(payday), settings.language, f.strings, skipped.toSet(), added) { starting = false }
                            }
                        }, enabled = !starting) { CycleEditor(BudgetCycle.decode(payday), Clock.today()) { payday = it.encode() } }
                    }
                }
            }
        }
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
private fun Welcome(settings: AppSettings, app: AppViewModel, onNext: () -> Unit, onAccount: () -> Unit, onRestore: () -> Unit) {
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
                Button(onAccount, Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("onboarding_account")) { Icon(Icons.Rounded.AccountCircle, null, Modifier.padding(end = 8.dp).size(20.dp)); Text(t("Log in or create an account")) }
                OutlinedButton(onNext, Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("onboarding_next")) { Text(t("Continue without an account")) }
            } else {
                Chip(t("Logged in as %1", settings.accountEmail), true, Icons.Rounded.AccountCircle, Modifier.testTag("onboarding_account")) { onAccount() }
                Button(onNext, Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("onboarding_next")) { Text(t("Continue")) }
            }
            TextButton(onRestore, Modifier.heightIn(min = 48.dp)) { Text(t("I have a backup")) }
        }
    }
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
        listOf(Triple("Groceries", 6_200L, BudgetLevel.OK), Triple("Dining", 8_800L, BudgetLevel.WARNING), Triple("Fuel", 3_500L, BudgetLevel.OK)).forEachIndexed { i, (name, used, level) ->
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
