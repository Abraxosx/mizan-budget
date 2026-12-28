package app.mizan.budget.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Diversity3
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.ShoppingCartCheckout
import androidx.compose.material.icons.rounded.Storefront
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
import app.mizan.budget.data.FinanceState
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BudgetBar
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.IconTile
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.NavRow
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.SectionLabel
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.budget.ui.upTo
import app.mizan.core.domain.KnowledgeBase
import app.mizan.core.domain.TxType
import app.mizan.core.math.BudgetLevel

/** One place of the app. [words] are other names somebody may search for. */
class Place(val name: String, val route: String, val icon: ImageVector, val color: Long, val words: String = "")

/** Every part of the app, the ones used most first. How the app itself behaves is under [settingPlaces]. */
val toolGroups: List<Pair<String, List<Place>>> = listOf(
    "Used most" to listOf(
        Place("Shopping lists", "lists", Icons.Rounded.ShoppingBasket, 0xFFC4683C, "bazaar market groceries بازار"),
        Place("Savings", "savings", Icons.Rounded.Savings, 0xFF2F8F5B, "projection future ادخار"),
        Place("Family budget", "family", Icons.Rounded.Groups, 0xFFAD5389, "household kids عائلة"),
        Place("Divide money", "divide", Icons.Rounded.CallSplit, 0xFF0F766E, "assign income limits zero-based 50/30/20 تقسيم"),
        Place("Accounts", "accounts", Icons.Rounded.AccountBalance, 0xFF3F7CAC, "wallet bank card balance net worth محفظة رصيد"),
        Place("Bills and subscriptions", "recurring", Icons.Rounded.EventRepeat, 0xFF2B6CB0, "rent salary income planned recurring فاتورة راتب إيجار"),
        Place("Installments and circles", "commitments", Icons.Rounded.CreditScore, 0xFF4B6FA5, "commitments installment plan gam'eya gameya savings circle rosca أقساط قسط جمعية سلفة التزامات"),
        Place("Debts", "debts", Icons.Rounded.MoneyOff, 0xFFB5483A, "loan calculator installment payoff قرض قسط دين"),
        Place("Goals and saving for bills", "goals", Icons.Rounded.Flag, 0xFF0F766E, "target sinking fund هدف"),
    ),
    "Plan and decide" to listOf(
        Place("Categories and limits", "categories", Icons.Rounded.Category, 0xFF7A6BC4, "budget envelope monthly limit subcategory ميزانية فئات"),
        Place("Can I buy it?", "whatif", Icons.Rounded.ShoppingCartCheckout, 0xFFB0892F, "what if afford simulator calculator"),
        Place("Calculator", "calculator", Icons.Rounded.Calculate, 0xFF4B6FA5, "sum tip percent split percentage حاسبة نسبة"),
        Place("Outlook", "outlook", Icons.Rounded.QueryStats, 0xFF7A6BC4, "forecast balance cash flow projection future توقعات"),
        Place("What a month costs", "monthcost", Icons.Rounded.Calculate, 0xFF2F8F5B, "cost of living month ahead cushion covered تكلفة الشهر"),
        Place("Ready plans", "blueprints", Icons.Rounded.Dashboard, 0xFF577590, "blueprints zero-based 50/30/20"),
        Place("Wait-first list", "planned", Icons.Rounded.HourglassTop, 0xFF5F6F79, "cooling-off wish impulse"),
        Place("1-tap shortcuts", "shortcuts", Icons.Rounded.Bolt, 0xFFB0892F, "template repeat quick speed dial habit preset اختصار قالب"),
        Place("Cash check", "cash", Icons.Rounded.Payments, 0xFF2F8F5B, "count wallet"),
    ),
    "Look back" to listOf(
        Place("Reports", "reports", Icons.Rounded.TableChart, 0xFF2B6CB0, "all categories table month statistics تقرير"),
        Place("Year in review", "year", Icons.Rounded.WorkspacePremium, 0xFF7A6BC4, "summary"),
        Place("Scan a receipt", "scan", Icons.Rounded.DocumentScanner, 0xFF3F7CAC, "receipt photo camera ocr bill فاتورة وصل مسح"),
        Place("Receipts and warranties", "receipts", Icons.Rounded.ReceiptLong, 0xFF7B5E57, "invoice photo scan ocr وصل"),
        Place("Investments", "assets", Icons.Rounded.TrendingUp, 0xFFC4683C, "crypto bitcoin gold stocks shares portfolio assets binance ذهب أسهم عملات استثمار"),
        Place("Exchange rates", "rates", Icons.Rounded.CurrencyExchange, 0xFF0F766E, "dollar street market telegram دولار صرف"),
    ),
    "With others" to listOf(
        Place("My outings", "outings", Icons.Rounded.Restaurant, 0xFFC4683C, "split bill restaurant dinner friends tax service who owes فاتورة مطعم تقسيم الحساب طلعة"),
        Place("Group costs", "groups", Icons.Rounded.Diversity3, 0xFF2F8F5B, "split trip share friends settle رحلة تقاسم"),
        Place("Shared bills and IOUs", "ious", Icons.Rounded.Group, 0xFF577590, "friends owe split"),
        Place("Business and tax", "business", Icons.Rounded.Storefront, 0xFF546E7A, "invoice mileage freelance"),
        Place("Shop cards", "cards", Icons.Rounded.CreditCard, 0xFFAD5389, "loyalty barcode بطاقة"),
    ),
    "Your data and help" to listOf(
        Place("Import", "import", Icons.Rounded.FileDownload, 0xFF3F7CAC, "csv excel ofx qif bank statement استيراد"),
        Place("Export", "export", Icons.Rounded.FileUpload, 0xFF3F7CAC, "csv excel pdf تصدير"),
        Place("Backup and restore", "backup", Icons.Rounded.Backup, 0xFF0F766E, "drive نسخة"),
        Place("Automatic rules", "rules", Icons.Rounded.AutoFixHigh, 0xFF7A6BC4, "engine قاعدة"),
        Place("Ask Mizan", "copilot", Icons.Rounded.AutoAwesome, 0xFF0F766E, "help question assistant ai chart graph chat joke support مساعدة دردشة رسم"),
        Place("Settings", "settings", Icons.Rounded.Settings, 0xFF5F6F79, "language security appearance إعدادات"),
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
        Place("Appearance and formats", "appearance", Icons.Rounded.Palette, 0xFFAD5389, "language arabic theme dark currency لغة عربي"),
        Place("Security and privacy", "security", Icons.Rounded.Lock, 0xFF2B6CB0, "pin fingerprint lock رمز"),
    ),
    "Your data" to listOf(
        Place("Backup and restore", "backup", Icons.Rounded.Backup, 0xFF0F766E, "drive"),
        Place("Import", "import", Icons.Rounded.FileDownload, 0xFF3F7CAC, "csv excel ofx bank"),
        Place("Export", "export", Icons.Rounded.FileUpload, 0xFF3F7CAC, "csv excel pdf"),
        Place("Check the ledger", "integrity", Icons.Rounded.Verified, 0xFF2F8F5B, "repair"),
        Place("Trash", "trash", Icons.Rounded.Delete, 0xFF5F6F79, "deleted undo"),
    ),
    "Help" to listOf(Place("Help", "copilot", Icons.AutoMirrored.Rounded.HelpOutline, 0xFF577590)),
)

/** The fifth tab: all of the app on one page, with a search that also knows the settings. */
@Composable
fun ToolsHubScreen(padding: PaddingValues, go: (String) -> Unit) {
    val f = fmt
    var word by rememberSaveable { mutableStateOf("") }
    val wanted = KnowledgeBase.fold(word.trim().lowercase())
    Screen(t("Tools"), null, help = HelpPage.TOOLS, actions = { IconButton({ go("settings") }, Modifier.testTag("open_settings")) { Icon(Icons.Rounded.Settings, t("Settings")) } }) { inner ->
        ScreenList(PaddingValues(top = inner.calculateTopPadding(), bottom = padding.calculateBottomPadding())) {
            item(key = "search") {
                OutlinedTextField(
                    word, { word = it }, Modifier.fillMaxWidth().testTag("tools_search"), placeholder = { Text(t("Search tools and settings")) }, singleLine = true, shape = MaterialTheme.shapes.large,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = if (word.isEmpty()) null else ({ IconButton({ word = "" }) { Icon(Icons.Rounded.Close, t("Clear")) } }),
                )
            }
            if (wanted.isEmpty()) {
                toolGroups.forEach { (title, places) ->
                    item(key = title, contentType = "group") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { SectionLabel(t(title)); PlaceGrid(places, go) } }
                }
                return@ScreenList
            }
            val account = Place("Account", "account", Icons.Rounded.AccountCircle, 0xFF2B6CB0, "login log in sign up google email phone number telegram password حساب دخول")
            val found = ((toolGroups + settingPlaces).flatMap { it.second } + account).filter { p -> KnowledgeBase.fold((f.t(p.name) + " " + p.name + " " + p.words).lowercase()).contains(wanted) }.distinctBy { it.route }
            if (found.isEmpty()) item(key = "none") { EmptyState(Icons.Rounded.Apps, t("Nothing found"), t("Try another word, or ask Mizan."), action = t("Ask"), onAction = { go("copilot") }) }
            else item(key = "found") { SectionCard { found.forEach { p -> NavRow(t(p.name), p.icon, color = p.color) { go(p.route) } } } }
        }
    }
}

/** Four across on one sheet, so a whole group is seen at once and nothing shouts. */
@Composable
private fun PlaceGrid(places: List<Place>, go: (String) -> Unit) {
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            places.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { p -> Shortcut(p.icon, p.color, t(short(p)), Modifier.testTag("tool_${p.route}")) { go(p.route) } }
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

private fun short(p: Place) = when (p.route) { "recurring" -> "Bills"; "goals" -> "Goals"; "lists" -> "Shopping"; "family" -> "Family"; "rates" -> "Rates"; "ious" -> "IOUs"; "receipts" -> "Receipts"; "business" -> "Business"; "backup" -> "Backup"; "monthcost" -> "Month cost"; "rules" -> "Rules"; "categories" -> "Categories"; "planned" -> "Wait list"; "year" -> "Year"; "cash" -> "Cash check"; "assets" -> "Invest"; else -> p.name }

@Composable
internal fun RowScope.Shortcut(icon: ImageVector, color: Long, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconTile(icon, color, size = 44.dp)
        VSpace(6.dp)
        Text(label, style = MaterialTheme.typography.labelMedium.upTo(1.2f), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
    Step("Set your monthly limits", "One category is enough to begin", "categories", s.context.budgets.isNotEmpty() || s.buckets.isNotEmpty()),
    Step("Add your first expense", "Tap + and type what you spent", "add", s.transactions.any { it.type == TxType.EXPENSE }),
    Step("Put something in savings", "Even a small amount counts", "savings", s.movedDays.isNotEmpty() || s.accounts.any { it.savings }),
    Step("Make a backup", "So nothing is lost with the phone", "backup", s.settings.lastBackupAt > 0 || s.settings.lastDriveBackupAt > 0 || s.settings.lastAccountBackupAt > 0),
)

@Composable
fun StartCard(s: FinanceState, app: AppViewModel, onStep: (String) -> Unit) {
    val f = fmt
    val steps = remember(s) { startSteps(s) }
    val done = steps.count { it.done }
    SectionCard {
        CardTitle(t("Get started"), action = t("Hide"), onAction = { app.update { it.copy(startHidden = true) } })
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
