package app.mizan.budget.ui.screens

import app.mizan.budget.ui.LinkButton
import app.mizan.budget.ui.Messages
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Diversity3
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.ShoppingCartCheckout
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mizan.budget.data.AppSettings
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FormSheet
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.SwitchRow
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.budget.ui.upTo
import app.mizan.core.domain.KnowledgeBase
import app.mizan.core.domain.SimpleMode
import app.mizan.core.domain.TxType
import app.mizan.core.math.BudgetLevel

/** One place of the app. [words] are other names somebody may search for. */
class Place(val name: String, val route: String, val icon: ImageVector, val color: Long, val words: String = "") { /** What it does, in a few plain words. */ val hint: String get() = hints[route].orEmpty() }

/** One colour for one kind of thing, everywhere: what is yours, what has to be paid, what is planned, what is looked at, what is shared. */
private const val EMERALD = 0xFF1F8A5F
private const val SLATE = 0xFF4A6FA5
private const val TEAL = 0xFF0F7F7A
private const val VIOLET = 0xFF6C5CC4
private const val STEEL = 0xFF2F86B0
private const val AMBER = 0xFFBF6B3A
private const val QUIET = 0xFF64748B

private val hints = mapOf(
    "lists" to "What to buy, with prices", "savings" to "What you put aside", "family" to "A budget for the whole house", "divide" to "Give your income a plan",
    "accounts" to "Wallets, banks and cards", "subscriptions" to "What renews, and when", "recurring" to "What comes every month", "commitments" to "Paid in parts, or in turns",
    "debts" to "What you owe, and until when", "goals" to "Save for something", "categories" to "Names, icons and order", "budgets" to "What each category may cost", "whatif" to "See what a purchase changes",
    "calculator" to "Sums, tips and shares", "outlook" to "Your money in the next months", "monthcost" to "What living costs you", "blueprints" to "Budgets to copy",
    "planned" to "Sleep on it, then decide", "shortcuts" to "Save it with one tap", "cash" to "Match your wallet to Mizan", "reports" to "Every category and month",
    "insights" to "Charts of your spending", "year" to "Your year on one page", "scan" to "A photo becomes an entry", "receipts" to "Find any receipt again", "assets" to "Gold, coins and shares",
    "rates" to "What the dollar costs today", "outings" to "Share a restaurant bill", "groups" to "Trips and shared flats", "ious" to "Who owes whom",
    "business" to "Work, tax and trips", "cards" to "Show them at the checkout", "vault" to "Passport, ID and papers", "import" to "Bring in a bank file",
    "export" to "Excel, CSV or PDF", "backup" to "So nothing gets lost", "rules" to "Categories filled in for you", "copilot" to "Ask about your money",
    "settings" to "Look, lock and language", "zakat" to "What is due on savings", "undo" to "Take back any change", "scenarios" to "See where two plans lead",
    "claims" to "A PDF for the accountant", "report" to "Tell us what went wrong", "attachments" to "Contracts, PDFs and voice notes", "desktop" to "See your reports in a browser",
)

/** Every part of the app, the ones used most first. How the app itself behaves is under [settingPlaces]. */
val toolGroups: List<Pair<String, List<Place>>> = listOf(
    "Used most" to listOf(
        Place("Shopping lists", "lists", Icons.Rounded.ShoppingBasket, TEAL, "bazaar market groceries بازار"),
        Place("Savings", "savings", Icons.Rounded.Savings, EMERALD, "projection future ادخار"),
        Place("Family budget", "family", Icons.Rounded.Groups, TEAL, "household kids عائلة"),
        Place("Limits", "budgets", Icons.Rounded.PieChart, TEAL, "budget budgets envelope monthly limit divide money assign income zero-based 50/30/20 buckets ميزانية حدود تقسيم"),
        Place("Accounts", "accounts", Icons.Rounded.AccountBalance, EMERALD, "wallet bank card balance net worth محفظة رصيد"),
        Place("Subscriptions", "subscriptions", Icons.Rounded.Subscriptions, SLATE, "netflix spotify youtube renewal trial اشتراك اشتراكات"),
        Place("Bills and income", "recurring", Icons.Rounded.EventRepeat, SLATE, "rent salary generator electricity water planned recurring فاتورة راتب إيجار مولدة"),
        Place("Installments and circles", "commitments", Icons.Rounded.CreditScore, SLATE, "commitments installment plan gam'eya gameya savings circle rosca أقساط قسط جمعية سلفة التزامات"),
        Place("Debts", "debts", Icons.Rounded.MoneyOff, SLATE, "loan calculator installment payoff قرض قسط دين"),
        Place("Goals and saving for bills", "goals", Icons.Rounded.Flag, EMERALD, "target sinking fund هدف"),
    ),
    "Plan and decide" to listOf(
        Place("Categories", "categories", Icons.Rounded.Category, VIOLET, "subcategory rename icon color hide order فئات فئة"),
        Place("Can I buy it?", "whatif", Icons.Rounded.ShoppingCartCheckout, VIOLET, "what if afford simulator calculator"),
        Place("Calculator", "calculator", Icons.Rounded.Calculate, VIOLET, "sum tip percent split percentage حاسبة نسبة"),
        Place("Outlook", "outlook", Icons.Rounded.QueryStats, VIOLET, "forecast balance cash flow projection future توقعات"),
        Place("What a month costs", "monthcost", Icons.Rounded.Calculate, VIOLET, "cost of living month ahead cushion covered تكلفة الشهر"),
        Place("Ready plans", "blueprints", Icons.Rounded.Dashboard, VIOLET, "blueprints zero-based 50/30/20"),
        Place("Wait-first list", "planned", Icons.Rounded.HourglassTop, VIOLET, "cooling-off wish impulse"),
        Place("1-tap shortcuts", "shortcuts", Icons.Rounded.Bolt, VIOLET, "template repeat quick speed dial habit preset اختصار قالب"),
        Place("Compare futures", "scenarios", Icons.Rounded.CompareArrows, VIOLET, "scenario what if life event car flat plan سيناريو"),
        Place("Cash check", "cash", Icons.Rounded.Payments, VIOLET, "count wallet"),
    ),
    "Look back" to listOf(
        Place("Insights", "insights", Icons.Rounded.Insights, STEEL, "chart charts graph trends habits heatmap statistics cash flow تحليلات رسوم"),
        Place("Reports", "reports", Icons.Rounded.TableChart, STEEL, "all categories table month statistics تقرير"),
        Place("Year in review", "year", Icons.Rounded.WorkspacePremium, STEEL, "summary"),
        Place("Scan a receipt", "scan", Icons.Rounded.DocumentScanner, STEEL, "receipt photo camera ocr bill فاتورة وصل مسح"),
        Place("Receipts and warranties", "receipts", Icons.Rounded.ReceiptLong, STEEL, "invoice photo scan ocr وصل"),
        Place("Investments", "assets", Icons.Rounded.TrendingUp, STEEL, "crypto bitcoin gold stocks shares portfolio assets binance ذهب أسهم عملات استثمار"),
        Place("Zakat", "zakat", Icons.Rounded.VolunteerActivism, EMERALD, "nisab charity hijri islamic زكاة نصاب صدقة"),
        Place("Exchange rates", "rates", Icons.Rounded.CurrencyExchange, STEEL, "dollar street market telegram دولار صرف"),
    ),
    "With others" to listOf(
        Place("My outings", "outings", Icons.Rounded.Restaurant, AMBER, "split bill restaurant dinner friends tax service who owes فاتورة مطعم تقسيم الحساب طلعة"),
        Place("Group costs", "groups", Icons.Rounded.Diversity3, AMBER, "split trip share friends settle رحلة تقاسم"),
        Place("Shared bills and IOUs", "ious", Icons.Rounded.Group, AMBER, "friends owe split"),
        Place("Expense claim", "claims", Icons.Rounded.RequestQuote, AMBER, "reimbursement accountant pdf mileage مطالبة"),
        Place("Business and tax", "business", Icons.Rounded.Storefront, AMBER, "invoice mileage freelance"),
        Place("Loyalty & gift cards", "cards", Icons.Rounded.CreditCard, AMBER, "shop cards loyalty barcode points voucher بطاقة نقاط هدية"),
    ),
    "Your data and help" to listOf(
        Place("Import", "import", Icons.Rounded.FileDownload, QUIET, "csv excel ofx qif bank statement استيراد"),
        Place("Export", "export", Icons.Rounded.FileUpload, QUIET, "csv excel pdf تصدير"),
        Place("Backup and restore", "backup", Icons.Rounded.Backup, QUIET, "drive نسخة"),
        Place("IDs Vault", "vault", Icons.Rounded.Badge, QUIET, "passport id card driver license insurance warranty travel جواز هوية رخصة وثائق"),
        Place("Files and voice notes", "attachments", Icons.Rounded.AttachFile, QUIET, "pdf contract warranty memo audio ملف عقد صوت"),
        Place("Undo history", "undo", Icons.Rounded.History, QUIET, "take back restore log changes تراجع سجل"),
        Place("On your computer", "desktop", Icons.Rounded.Computer, QUIET, "browser web pc laptop big screen حاسوب متصفح"),
        Place("Automatic rules", "rules", Icons.Rounded.AutoFixHigh, QUIET, "engine قاعدة"),
        Place("Ask Mizan", "copilot", Icons.Rounded.AutoAwesome, QUIET, "help question assistant ai chart graph chat joke support مساعدة دردشة رسم"),
        Place("Report a bug", "report", Icons.Rounded.BugReport, QUIET, "problem error crash feedback contact developer خطأ مشكلة بلاغ"),
        Place("Settings", "settings", Icons.Rounded.Settings, QUIET, "language security appearance إعدادات"),
    ),
)

val settingPlaces: List<Pair<String, List<Place>>> = listOf(
    "How you sort your money" to listOf(
        Place("Starting setup", "setup", Icons.Rounded.Dashboard, 0xFF7A6BC4, "start with template minimal 50/30/20 zero-based"),
        Place("Categories", "categories", Icons.Rounded.Category, 0xFF0F766E, "subcategory"),
        Place("Tags", "tags", Icons.Rounded.Sell, 0xFFAD5389),
        Place("Automatic rules", "rules", Icons.Rounded.AutoFixHigh, 0xFF7A6BC4),
    ),
    "Alerts and assistant" to listOf(
        Place("Bank alerts", "alerts", Icons.Rounded.NotificationsActive, 0xFFC4683C, "notification reminder sms quiet"),
        Place("Assistant", "assistant", Icons.Rounded.Psychology, 0xFF7A6BC4, "ai model"),
        Place("Changes by the assistant", "changes", Icons.Rounded.History, 0xFF7A6BC4, "undo log audit edited history سجل"),
    ),
    "App" to listOf(
        Place("Appearance", "look", Icons.Rounded.Palette, 0xFFAD5389, "theme dark light color gradient font icon oled amoled look design مظهر سمة لون خط داكن"),
        Place("Language and formats", "appearance", Icons.Rounded.Language, 0xFF3F7CAC, "language arabic currency numbers dates week لغة عربي عملة"),
        Place("Security and privacy", "security", Icons.Rounded.Lock, 0xFF2B6CB0, "pin fingerprint lock رمز"),
    ),
    "Your data" to listOf(
        Place("Backup and restore", "backup", Icons.Rounded.Backup, 0xFF0F766E, "drive"),
        Place("Import", "import", Icons.Rounded.FileDownload, 0xFF3F7CAC, "csv excel ofx bank"),
        Place("Export", "export", Icons.Rounded.FileUpload, 0xFF3F7CAC, "csv excel pdf"),
        Place("Check the ledger", "integrity", Icons.Rounded.Verified, 0xFF2F8F5B, "repair"),
        Place("Trash", "trash", Icons.Rounded.Delete, 0xFF5F6F79, "deleted undo"),
    ),
    "Help and feedback" to listOf(
        Place("Report a bug", "report", Icons.Rounded.BugReport, 0xFFC4683C, "problem error crash feedback contact developer خطأ مشكلة بلاغ"),
        Place("Help", "copilot", Icons.AutoMirrored.Rounded.HelpOutline, 0xFF577590),
    ),
)

/** The last tab: all of the app on one page, with a search that also knows the settings. */
@Composable
fun ToolsHubScreen(settings: AppSettings, app: AppViewModel, padding: PaddingValues, open: (String) -> Unit) {
    val f = fmt
    var word by rememberSaveable { mutableStateOf("") }
    val wanted = KnowledgeBase.fold(word.trim().lowercase())
    var pinning by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Place?>(null) }
    val hidden = remember(settings.hiddenTools) { settings.hiddenTools.split(',').filter { it.isNotEmpty() }.toSet() }
    // What was opened last stands beside what was pinned.
    fun go(route: String) { if (toolGroups.any { g -> g.second.any { it.route == route } }) app.update { s -> s.copy(recentTools = (listOf(route) + s.recentTools.split(',').filter { it.isNotEmpty() && it != route }).take(6).joinToString(",")) }; open(route) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val pins = pinnedPlaces(settings).filter { it.route !in hidden }
    val recent = settings.recentTools.split(',').filter { r -> r.isNotEmpty() && r !in hidden && pins.none { it.route == r } }.let { l -> places(*l.toTypedArray()) }.take(PINS)
    Screen(t("Tools"), null, help = HelpPage.TOOLS, actions = { IconButton({ go("settings") }, Modifier.testTag("open_settings")) { Icon(Icons.Rounded.Settings, t("Settings")) } }) { inner ->
        ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = padding.calculateBottomPadding())) {
            item(key = "search") {
                OutlinedTextField(
                    word, { word = it }, Modifier.fillMaxWidth().testTag("tools_search"), placeholder = { Text(t("Search tools and settings")) }, singleLine = true, shape = MaterialTheme.shapes.large,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = if (word.isEmpty()) null else ({ IconButton({ word = "" }) { Icon(Icons.Rounded.Close, t("Clear")) } }),
                )
            }
            if (wanted.isEmpty()) {
                item(key = "pinned", contentType = "pinned") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.Bottom) { SectionLabel(t("Pinned"), Modifier.weight(1f)); LinkButton({ pinning = true }, Modifier.testTag("edit_pins"), cut = 14.dp) { Text(t("Edit")) } }
                        PlaceGrid(pins, "pin", ::go)
                        if (recent.isNotEmpty()) { SectionLabel(t("Used last")); PlaceGrid(recent, "recent", ::go) }
                    }
                }
                toolGroups.forEach { (title, all) ->
                    val places = all.filter { SimpleMode.shows(it.route, settings.simpleMode) }
                    if (places.any { it.route !in hidden })
                    item(key = title, contentType = "group") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { SectionLabel(t(title)); PlaceTiles(places.filter { it.route !in hidden }, ::go) { menu = it } } }
                }
                item(key = "choose") {
                    SectionCard(onClick = { choosing = true }, modifier = Modifier.testTag("choose_tools")) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconTile(Icons.Rounded.Checklist, QUIET, size = 40.dp)
                            Column(Modifier.weight(1f)) { Text(t("Choose tools"), style = MaterialTheme.typography.titleSmall); Hint(if (hidden.isEmpty()) t("Hide what you do not need") else t("Hidden tools: %1", f.digits("${hidden.size}"))) }
                        }
                    }
                }
                if (settings.simpleMode) item(key = "simple") { LinkButton({ app.update { it.copy(simpleMode = false) } }, Modifier.testTag("leave_simple")) { Text(t("Simple mode is on. Show everything")) } }
                return@ScreenList
            }
            val account = Place("Account", "account", Icons.Rounded.AccountCircle, 0xFF2B6CB0, "login log in sign up google email phone number telegram password حساب دخول")
            val found = ((toolGroups + settingPlaces).flatMap { it.second } + account).filter { p -> KnowledgeBase.fold((f.t(p.name) + " " + p.name + " " + p.words).lowercase()).contains(wanted) }.distinctBy { it.route }
            if (found.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Apps, t("Nothing found"), t("Try another word, or ask Mizan."), action = t("Ask"), onAction = { go("copilot") }) }
            else item(key = "found") { SectionCard { found.forEach { p -> NavRow(t(p.name), p.icon, p.hint.takeIf { it.isNotEmpty() }?.let { t(it) }, p.color) { go(p.route) } } } }
        }
    }
    if (pinning) PinSheet(settings, app) { pinning = false }
    if (choosing) ToolChooser(settings, app) { choosing = false }
    menu?.let { p ->
        FormSheet(t(p.name), { menu = null }) {
            Hint(t(p.hint))
            val pins = pinnedPlaces(settings).map { it.route }
            NavRow(if (p.route in pins) t("Remove from the top") else t("Pin to the top"), Icons.Rounded.PushPin, color = p.color) {
                val next = if (p.route in pins) pins - p.route else (if (pins.size < PINS) pins else pins.drop(1)) + p.route
                if (next.isNotEmpty()) app.update { it.copy(pinnedTools = next.joinToString(",")) }; menu = null
            }
            if (p.route != "settings") NavRow(t("Hide"), Icons.Rounded.VisibilityOff, t("The search still finds it"), p.color) {
                val before = settings.hiddenTools
                app.update { it.copy(hiddenTools = (hidden + p.route).joinToString(",")) }; menu = null
                Messages.show("Hidden", undo = { app.update { it.copy(hiddenTools = before) } })
            }
        }
    }
}

/** Every tool with a switch. A change counts at once, is part of the encrypted copy, and is there again on the next phone. */
@Composable
private fun ToolChooser(settings: AppSettings, app: AppViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val hidden = settings.hiddenTools.split(',').filter { it.isNotEmpty() }.toSet()
    fun save(l: Set<String>) = app.update { it.copy(hiddenTools = l.sorted().joinToString(",")) }
    FormSheet(t("Choose tools"), onDismiss, t("Done"), onSave = onDismiss) {
        Hint(t("A hidden tool keeps everything in it. The search still finds it, and you can bring it back here."))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("Hidden tools: %1", f.digits("${hidden.size}")), Modifier.weight(1f).testTag("hidden_count"), style = MaterialTheme.typography.titleSmall)
            LinkButton({ save(emptySet()) }, Modifier.testTag("show_all_tools"), enabled = hidden.isNotEmpty()) { Text(t("Show all")) }
        }
        toolGroups.forEach { (title, all) ->
            Text(t(title), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            // Without the settings there would be no way to anything else.
            all.filter { it.route != "settings" }.forEach { p -> Box(Modifier.testTag("tool_on_${p.route}")) { SwitchRow(t(p.name), p.route !in hidden, t(p.hint)) { on -> save(if (on) hidden - p.route else hidden + p.route) } } }
        }
    }
}

/** Two across, each with a few words about what it is for. Holding one offers to pin or hide it. */
@Composable
private fun PlaceTiles(places: List<Place>, go: (String) -> Unit, onHold: (Place) -> Unit) {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val more = t("Pin or hide")
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            places.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { p ->
                        Row(
                            Modifier.weight(1f).clip(MaterialTheme.shapes.small).combinedClickable(role = Role.Button, onLongClickLabel = more, onLongClick = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onHold(p) }) { go(p.route) }
                                .testTag("tool_${p.route}").heightIn(min = 60.dp).padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            IconTile(p.icon, p.color, size = 40.dp)
                            Column(Modifier.weight(1f)) {
                                Text(t(short(p)), style = MaterialTheme.typography.titleSmall.upTo(1.3f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t(p.hint), style = MaterialTheme.typography.bodySmall.upTo(1.3f), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** The words under the title of a page that is opened from Tools. */
fun placeHint(route: String?): String? = route?.substringBefore('?')?.let { r -> hints[r] }?.takeIf { it.isNotEmpty() && route != "settings" }

private const val PINS = 4
private val firstPins = listOf("budgets", "categories", "savings", "subscriptions")

/** The four at the top, in the order in which they were chosen. */
fun pinnedPlaces(settings: AppSettings): List<Place> {
    val all = toolGroups.flatMap { it.second }
    val own = settings.pinnedTools.split(',').mapNotNull { r -> all.firstOrNull { it.route == r } }
    return own.ifEmpty { places(*firstPins.toTypedArray()) }.take(PINS)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PinSheet(settings: AppSettings, app: AppViewModel, onDismiss: () -> Unit) {
    val f = fmt
    val chosen = pinnedPlaces(settings).map { it.route }
    FormSheet(t("Pinned"), onDismiss) {
        Hint(t("Choose up to four. %1 of 4 chosen.", f.digits("${chosen.size}")))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            toolGroups.flatMap { it.second }.forEach { p ->
                val on = p.route in chosen
                Chip(t(p.name), on, if (on) null else p.icon, Modifier.testTag("pinch_${p.route}")) {
                    val next = if (on) chosen - p.route else if (chosen.size < PINS) chosen + p.route else chosen.drop(1) + p.route
                    if (next.isNotEmpty()) app.update { it.copy(pinnedTools = next.joinToString(",")) }
                }
            }
        }
    }
}

/** Four across on one sheet, so a whole group is seen at once and nothing shouts. */
@Composable
private fun PlaceGrid(places: List<Place>, tag: String, go: (String) -> Unit) {
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            places.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { p -> Shortcut(p.icon, p.color, t(short(p)), Modifier.testTag("${tag}_${p.route}")) { go(p.route) } }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A row of the places used most, for Home and the budgets page. */
@Composable
fun Shortcuts(places: List<Place>, all: Boolean, go: (String) -> Unit) {
    SectionCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            places.forEach { p -> Shortcut(p.icon, p.color, t(short(p)), Modifier.testTag("go_${p.route}")) { go(p.route) } }
            if (all) Shortcut(Icons.Rounded.Apps, 0xFF5F6F79, t("Tools"), Modifier.testTag("open_tools")) { go("tools") }
        }
    }
}

private fun short(p: Place) = when (p.route) { "recurring" -> "Bills"; "goals" -> "Goals"; "commitments" -> "Installments"; "cards" -> "Cards"; "lists" -> "Shopping"; "family" -> "Family"; "rates" -> "Rates"; "ious" -> "IOUs"; "receipts" -> "Receipts"; "business" -> "Business"; "backup" -> "Backup"; "monthcost" -> "Month cost"; "rules" -> "Rules"; "categories" -> "Categories"; "planned" -> "Wait list"; "year" -> "Year"; "cash" -> "Cash check"; "assets" -> "Invest"; "attachments" -> "Files"; "desktop" -> "On a computer"; else -> p.name }

@Composable
internal fun RowScope.Shortcut(icon: ImageVector, color: Long, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconTile(icon, color, size = 44.dp)
        VSpace(6.dp)
        Text(label, style = MaterialTheme.typography.labelMedium.upTo(if (label.length > 12 && " " !in label) 1f else 1.2f), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun places(vararg routes: String): List<Place> = toolGroups.flatMap { it.second }.let { all -> routes.map { r -> all.first { it.route == r } } }
val homeShortcuts: List<Place> = places("recurring", "debts", "assets", "lists")
val planShortcuts: List<Place> = places("recurring", "goals", "savings", "debts")

/** Shown until the first three steps are done or it is put away. The backup has a reminder of its own. */
fun wantsStart(s: FinanceState): Boolean = !s.settings.startHidden && startSteps(s).dropLast(1).any { !it.done }

private class Step(val title: String, val hint: String, val route: String, val done: Boolean)

private fun startSteps(s: FinanceState): List<Step> = listOf(
    Step("Add your salary", "So Mizan knows what you have for the month", "salary", s.context.recurring.isNotEmpty() || s.transactions.any { it.type == TxType.INCOME }),
    Step("Set your monthly limits", "One category is enough to begin", "budgets", s.context.budgets.isNotEmpty() || s.buckets.isNotEmpty()),
    Step("Add your first expense", "Tap + and type what you spent", "add", s.transactions.any { it.type == TxType.EXPENSE }),
    Step("Put something in savings", "Even a small amount counts", "savings", s.analytics.savesAnything || s.accounts.any { it.savings }),
    Step("Make a backup", "So nothing is lost with the phone", "backup", s.settings.lastBackupAt > 0 || s.settings.lastDriveBackupAt > 0 || s.settings.lastAccountBackupAt > 0),
)

@Composable
fun StartCard(s: FinanceState, app: AppViewModel, onStep: (String) -> Unit) {
    val f = fmt
    val steps = remember(s) { startSteps(s) }
    val done = steps.count { it.done }
    // After two steps the list folds away into one line, so that the figures below come into sight.
    var chosen by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val open = chosen ?: (done < 2)
    if (!open) {
        SectionCard(Modifier.testTag("start_strip"), onClick = { chosen = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Get started"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Hint(t("%1 of %2 done", f.digits("$done"), f.digits("${steps.size}")))
                LinkButton({ app.update { it.copy(startHidden = true) }; Messages.show("Hidden for good", undo = { app.update { it.copy(startHidden = false) } }) }, Modifier.padding(start = 12.dp).testTag("start_forever")) { Text(t("Dismiss forever")) }
            }
            BudgetBar(done * 10_000L / steps.size, null, BudgetLevel.OK, height = 4.dp)
        }
        return
    }
    SectionCard {
        CardTitle(t("Get started"), action = t("Hide"), leads = false, onAction = { app.update { it.copy(startHidden = true) } })
        BudgetBar(done * 10_000L / steps.size, null, BudgetLevel.OK, height = 8.dp)
        VSpace(4.dp)
        steps.forEach { x ->
            ListRow(
                t(x.title), Modifier.testTag("start_${x.route}"), subtitle = if (x.done) null else t(x.hint), onClick = if (x.done) null else ({ onStep(x.route) }),
                leading = { Icon(if (x.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (x.done) f.t("Done") else null, Modifier.size(24.dp), tint = if (x.done) moneyColors.income else MaterialTheme.colorScheme.outline) },
                trailing = if (x.done) null else ({ Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }),
                titleColor = if (x.done) MaterialTheme.colorScheme.onSurfaceVariant else androidx.compose.ui.graphics.Color.Unspecified,
            )
        }
    }
}
