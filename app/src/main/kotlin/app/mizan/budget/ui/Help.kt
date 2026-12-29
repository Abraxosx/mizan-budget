package app.mizan.budget.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Tune
import app.mizan.budget.ui.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What the buttons in the help can start. Outside of the app itself, such as in a test of one page, they do nothing. */
class HelpActions(val go: (String) -> Unit = {}, val expense: () -> Unit = {}, val salary: () -> Unit = {}, val savings: () -> Unit = {}, val tour: () -> Unit = {})

val LocalHelp = staticCompositionLocalOf { HelpActions() }

/** One question somebody has on a page, with its answer in steps and a way to do it right now. */
enum class HelpTopic(val title: String, val steps: List<String>, val start: (HelpActions) -> Unit) {
    SALARY("How do I add my salary?", listOf("Tap Add salary on Home.", "Type the amount and tap Save.", "Mizan then offers to divide it over your categories."), { it.salary() }),
    EXPENSE("How do I add an expense?", listOf("Tap Add expense on Home, or the + button on any page.", "Type the amount and choose a category.", "Tap Save."), { it.expense() }),
    LIMIT("How do I set a monthly limit for a category?", listOf("Tap Categories on Home.", "Tap Set limit next to the category.", "Type the amount, or tap % of income and type a percentage. Then tap the check mark."), { it.go("categories") }),
    SAVINGS("How do I put money in savings?", listOf("Tap Move to savings on Home.", "Type the amount, or tap a percentage of your income.", "Choose a savings account or a goal and tap Save. Nothing of it counts as spent."), { it.savings() }),
    CATEGORY("How do I make a new category?", listOf("Tap Categories on Home, then Add category.", "Type a name and, if you like, a monthly limit.", "Tap Save."), { it.go("categories") }),
    DIVIDE("How do I divide my income?", listOf("Tap Divide money.", "Give each category an amount, or let 50/30/20 do it.", "Tap Save limits."), { it.go("divide") }),
    FIND("How do I find an old entry?", listOf("Tap the search icon and type a shop or a note.", "Or swipe the month at the top to see earlier ones.", "The filter shows only one category, account or person."), { it.go("transactions") }),
    CORRECT("How do I correct or delete an entry?", listOf("Tap the entry, then tap Edit.", "To delete it, swipe it to the side.", "Tap Undo if it was a mistake."), { it.go("transactions") }),
    WHERE("Where does my money go?", listOf("Overview shows your largest categories.", "Tap one to see its entries.", "Trends shows how the months compare."), { it.go("insights") }),
    CHART("How do I get another chart?", listOf("Open the assistant.", "Ask for it in your own words, such as: chart of coffee by month.", "Keep it, and it stays under Insights."), { it.go("copilot") }),
    REPORT("How do I see a whole month as a table?", listOf("Tap the table icon at the top.", "Choose the month or the year.", "Share it or save it as a file."), { it.go("reports") }),
    FAMILY("How do I start a family budget?", listOf("Tap Start a family and give it a name.", "Invite the others with a code they scan or paste.", "Everyone keeps their own private entries."), { it.go("family") }),
    SHARE("How do I share an expense with my family?", listOf("Add the expense as usual.", "Open More options and turn on Share with family.", "The others see the amount and the category."), { it.expense() }),
    TRY("Can I try it without my family?", listOf("Choose Try it first.", "You see a pretend family with two parents and a child.", "Look at it through everyone's eyes, then remove it."), { it.go("family") }),
    LIST("How do I make a shopping list?", listOf("Tap + and give the list a name.", "Type what you need, such as: 2 kg tomatoes.", "Tick it off while you shop."), { it.go("lists") }),
    BOUGHT("How does a list become an expense?", listOf("Type the prices, or keep the ones from last time.", "Tick what you bought.", "Tap Finish shopping and it is saved as an expense."), { it.go("lists") }),
    PRICES("Did something get more expensive?", listOf("Mizan remembers what you paid for each thing.", "The list shows the last price and how much it changed.", "Tap an item to see its lowest and highest price."), { it.go("lists") }),
    GOAL("How do I save for something?", listOf("Tap Move to savings on Home, then New goal.", "Say what it is for and how much you need.", "Every amount you put in brings the goal closer."), { it.savings() }),
    BILL("How do I add a bill?", listOf("Tap Add bill at the bottom.", "Type the name, the amount and the next date.", "Mizan keeps the money aside and reminds you."), { it.go("recurring") }),
    HOME_EDIT("How do I change my Home page?", listOf("Tap the pencil at the top of Home.", "Choose comfortable or compact, add what you need and remove what you do not.", "Hold a row and drag it to its place, or tap it to move it under More on Home."), { it.go("customize") }),
    SHORTCUT("How do I log something with one tap?", listOf("Open 1-tap shortcuts and tap Add shortcut, or keep one that Mizan suggests.", "Give it a name, an amount and an account.", "Tap it on Home or on the widget of your launcher. Undo takes it back."), { it.go("shortcuts") }),
    SPLIT_BILL("How do I split a restaurant bill?", listOf("Tap Split a bill and name who was there.", "Photograph the bill, then tap who had what. Or share it live, and everybody taps for themselves.", "Tap Mark paid as the money comes in, and add your share to your entries."), { it.go("outings") }),
    PARTS("How do I follow an installment plan?", listOf("Tap Add, then An installment plan.", "Type the total, the number of payments and how many are done.", "Tap Paid each time. Mizan counts down and reminds you."), { it.go("commitments") }),
    CIRCLE("How does a savings circle work here?", listOf("Tap Add, then A savings circle.", "Say how many people pay how much, and when it is your turn.", "Mizan reminds you to pay, and on the day the pot is yours."), { it.go("commitments") }),
    TOOL("Where do I find something?", listOf("Open Tools, the last tab.", "Type a word into the search, such as gold or PIN.", "Tap what you were looking for."), { it.go("tools") }),
    SAFE_COPY("How do I keep my data safe?", listOf("Open Backup and restore.", "Choose a password and tap Save backup.", "Or log in, and an encrypted copy follows you to a new phone."), { it.go("backup") }),
    SCAN("How do I scan a receipt?", listOf("Tap the + button, then the scan icon.", "Hold the phone above the receipt. It is cut out and straightened.", "Deduct it, choose the category yourself, or only keep the receipt."), { it.expense() }),
    THEME("How do I change the look?", listOf("Open Tools, then Appearance.", "Tap All themes and choose one.", "Everything below it changes corners, fonts and icons."), { it.go("themes") }),
    OWN_THEME("How do I make my own theme?", listOf("Open Appearance, then Create your own theme.", "Change any color. The small Home shows it at once.", "Tap Save and use. Share sends it to a friend as a code."), { it.go("theme/new") }),
    AHEAD("How much will I have in a year?", listOf("Open Savings.", "Look under Where this leads.", "Move the slider to see what a little more would do."), { it.go("savings") }),
}

enum class HelpPage(val title: String, val about: String, val topics: List<HelpTopic>) {
    HOME("Home", "Home shows what you can still spend this month and what is coming. The four buttons are what you need every day.", listOf(HelpTopic.SALARY, HelpTopic.LIMIT, HelpTopic.SAVINGS)),
    BUDGETS("Categories and limits", "Here is every category with what you want to spend there each month, and what is left of it. Tap a number to change it.", listOf(HelpTopic.LIMIT, HelpTopic.CATEGORY, HelpTopic.DIVIDE)),
    TRANSACTIONS("Transactions", "Everything you spent, earned and moved, newest first.", listOf(HelpTopic.EXPENSE, HelpTopic.FIND, HelpTopic.CORRECT)),
    INSIGHTS("Insights", "Charts of your own numbers: where the money goes, how it changes, and what comes next.", listOf(HelpTopic.WHERE, HelpTopic.CHART, HelpTopic.REPORT)),
    FAMILY("Family budget", "A shared budget for one household. The others see only what you share.", listOf(HelpTopic.FAMILY, HelpTopic.SHARE, HelpTopic.TRY)),
    SHOPPING("Shopping lists", "Lists for the bazaar and the supermarket. They remember what things cost last time.", listOf(HelpTopic.LIST, HelpTopic.BOUGHT, HelpTopic.PRICES)),
    SAVINGS("Savings", "What you have put aside, how much each month, and where it leads in 1 and 5 years.", listOf(HelpTopic.SAVINGS, HelpTopic.GOAL, HelpTopic.AHEAD)),
    TOOLS("Tools", "Every part of Mizan on one page, the ones used most first. The gear at the top opens the settings.", listOf(HelpTopic.TOOL, HelpTopic.HOME_EDIT, HelpTopic.SAFE_COPY)),
    EDIT_HOME("Edit Home", "Home is made of widgets. Choose which ones you see, in which order and how large.", listOf(HelpTopic.HOME_EDIT, HelpTopic.TOOL)),
    DETAILS("One entry", "Everything about this entry, and every change that was made to it.", listOf(HelpTopic.CORRECT, HelpTopic.FIND)),
    BILLS("Bills and income", "What comes back every week, month or year, including your salary. Safe to spend counts it before it is due.", listOf(HelpTopic.BILL, HelpTopic.SALARY)),
    SUBSCRIPTIONS("Subscriptions", "What renews by itself: what it costs in a year, the days in a calendar, free trials that end, and prices that went up. Pause keeps everything and stops the payments.", listOf(HelpTopic.BILL)),
    VAULT("IDs Vault", "Your papers with photos and expiry dates, locked with your fingerprint or PIN and encrypted on this phone.", listOf(HelpTopic.SAFE_COPY)),
    DEBTS("Debts", "What you owe, when it ends, and what a little extra each month would save you.", listOf(HelpTopic.BILL)),
    ACCOUNTS("Accounts", "Where your money lies: cash, bank, cards, savings and loans. Together they are your net worth.", listOf(HelpTopic.SAVINGS, HelpTopic.SALARY)),
    INVESTMENTS("Investments", "Gold, coins, shares and other things you own, at today's prices.", listOf(HelpTopic.AHEAD)),
    OUTLOOK("Outlook", "Your balance in the coming months if life goes on as usual, with your bills and income on their days.", listOf(HelpTopic.BILL, HelpTopic.AHEAD)),
    REPORTS("Reports", "Every category and month as a table you can share.", listOf(HelpTopic.REPORT, HelpTopic.CHART)),
    MONTH("What a month costs", "All your bills and everyday spending in one figure, and how long your money would last.", listOf(HelpTopic.BILL)),
    YEAR("Year in review", "Your year in a few figures.", listOf(HelpTopic.REPORT)),
    CASH("Cash check", "Count what is in your wallet. Mizan compares it with your entries and corrects the difference.", listOf(HelpTopic.EXPENSE)),
    RATES("Exchange rates", "The market price of the dollar and the rates your other currencies are counted at.", listOf(HelpTopic.TOOL)),
    WHATIF("Can I buy it?", "Type a price and see what it would do to this month before you buy.", listOf(HelpTopic.LIMIT)),
    PLANS("Ready plans", "Proven ways to divide an income, filled in with your own numbers. Nothing changes until you tap a button.", listOf(HelpTopic.DIVIDE)),
    WAIT("Wait-first list", "Put down what you are tempted to buy. After a day or more Mizan asks whether you still want it.", listOf(HelpTopic.LIMIT)),
    SHORTCUTS("1-tap shortcuts", "Things you buy often. One tap writes them down with their amount, category and note. Mizan also finds new ones in your habits.", listOf(HelpTopic.SHORTCUT, HelpTopic.HOME_EDIT)),
    RULES("Automatic rules", "Rules choose the category for you. Correct a category once, and Mizan makes a rule of it.", listOf(HelpTopic.CORRECT)),
    RECEIPTS("Receipts and warranties", "Photos of your receipts, encrypted on this phone, with the day a warranty ends.", listOf(HelpTopic.SCAN)),
    GROUPS("Group costs", "For a trip, a flat or a dinner: who paid what, and who pays whom.", listOf(HelpTopic.SHARE)),
    OUTINGS("My outings", "Bills you share: who had what, what each one owes with tax and service, and who has paid.", listOf(HelpTopic.SPLIT_BILL)),
    COMMITMENTS("Installments and circles", "What you pay in parts until it is done, and savings circles where everybody gets the pot once.", listOf(HelpTopic.PARTS, HelpTopic.CIRCLE, HelpTopic.BILL)),
    IOUS("Shared bills and IOUs", "Who owes you, and whom you owe.", listOf(HelpTopic.EXPENSE)),
    UNDO("Undo history", "Every change of the last 180 days, by hand, by Payday or by the assistant. Undo puts everything back as it was, together.", listOf(HelpTopic.CORRECT)),
    ZAKAT("Zakat", "An estimate from your cash, savings, gold and silver. Below the nisab nothing is due.", listOf(HelpTopic.WHERE)),
    SCENARIOS("Compare futures", "Two plans beside each other, such as a car on installments and a bigger flat, and what they do to your balance in a year.", listOf(HelpTopic.WHERE)),
    FILES("Files and voice notes", "Contracts, invoices and spoken notes, encrypted on this phone.", listOf(HelpTopic.SCAN)),
    DESKTOP("On your computer", "Shows your reports in the browser of a computer in the same Wi-Fi. Nothing can be changed there, and it ends when you leave this page.", listOf(HelpTopic.REPORT)),
    BUSINESS("Business and tax", "Entries you marked as business, invoices and mileage.", listOf(HelpTopic.REPORT)),
    CARDS("Loyalty & gift cards", "The barcodes of your cards, ready for the till, with points, balance and expiry date.", listOf(HelpTopic.LIST)),
    TAGS("Tags", "A tag connects entries of different categories, such as everything about one trip.", listOf(HelpTopic.FIND)),
    IMPORT("Import", "Bring in the statement of your bank. What is already here is skipped.", listOf(HelpTopic.CORRECT)),
    EXPORT("Export", "Your entries as Excel, CSV or PDF.", listOf(HelpTopic.REPORT)),
    BACKUP("Backup and restore", "An encrypted copy of everything. Only your password opens it.", listOf(HelpTopic.SAFE_COPY)),
    ACCOUNT("Account", "Optional. With an account your data comes back on any phone. It is encrypted before it leaves this one.", listOf(HelpTopic.SAFE_COPY)),
    ALERTS("Bank alerts", "Mizan can read the messages of your bank on this phone and turn them into entries for you to confirm.", listOf(HelpTopic.CORRECT)),
    ASSISTANT("Ask Mizan", "Ask about your money, have a chart drawn, or ask how the app works. It answers on this phone.", listOf(HelpTopic.CHART)),
    SECURITY("Security and privacy", "Lock the app and decide what others can see.", listOf(HelpTopic.SAFE_COPY)),
    LOOKS("Appearance", "Choose one of the themes, or make one of your own. Fonts, corners, icons and movement are here as well.", listOf(HelpTopic.THEME, HelpTopic.OWN_THEME)),
    SETTINGS("Settings", "How Mizan looks, reminds you and keeps your data.", listOf(HelpTopic.TOOL, HelpTopic.SAFE_COPY)),
    TRASH("Trash", "What you deleted in the last 30 days. Tap Restore to bring it back.", listOf(HelpTopic.CORRECT)),
    DIVIDE("Divide money", "Give your income a plan: every category gets the amount it may use each month.", listOf(HelpTopic.DIVIDE, HelpTopic.SALARY, HelpTopic.LIMIT)),
}

@Composable
fun HelpButton(page: HelpPage) {
    var open by rememberSaveable { mutableStateOf(false) }
    IconButton({ open = true }, Modifier.testTag("help")) { Icon(Icons.AutoMirrored.Rounded.HelpOutline, t("Help")) }
    if (open) HelpSheet(page) { open = false }
}

@Composable
private fun HelpSheet(page: HelpPage, onDismiss: () -> Unit) {
    val help = LocalHelp.current
    var shown by rememberSaveable { mutableStateOf<HelpTopic?>(null) }
    fun leave(then: () -> Unit) { onDismiss(); then() }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface, contentWindowInsets = { WindowInsets.statusBars }) {
        Column(
            Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).testTag("help_sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(t(page.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(t(page.about), style = MaterialTheme.typography.bodyLarge)
            page.topics.forEach { topic ->
                val open = shown == topic
                Surface({ shown = if (open) null else topic }, Modifier.fillMaxWidth().testTag("help_${topic.name.lowercase()}"), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t(topic.title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                        }
                        AnimatedVisibility(open) {
                            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                topic.steps.forEachIndexed { i, step -> NumberedStep(i + 1, t(step)) }
                                Button({ leave { topic.start(help) } }, Modifier.testTag("help_do")) { Text(t("Do it now")) }
                            }
                        }
                    }
                }
            }
            FilledTonalButton({ leave { help.go("copilot") } }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("help_ask")) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.padding(end = 8.dp).size(20.dp)); Text(t("Ask the assistant")) }
            TextButton({ leave { help.tour() } }, Modifier.fillMaxWidth().testTag("help_tour")) { Text(t("Show the short tour")) }
        }
    }
}

@Composable
private fun NumberedStep(n: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) { Text(fmt.digits("$n"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary) }
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

private class TourCard(val title: String, val text: String, val icon: ImageVector, val color: Long)

private val tourCards = listOf(
    TourCard("Add your salary", "Tap Add salary on Home and type the amount. Mizan then knows what you have for the month.", Icons.Rounded.Payments, 0xFF2F8F5B),
    TourCard("Set your limits", "Tap Categories and give each one a monthly limit. Or tap Divide money and do them all at once.", Icons.Rounded.Tune, 0xFF0F766E),
    TourCard("Watch your savings grow", "Tap Move to savings whenever you put something aside. You see each month, and where it leads in 1 and 5 years.", Icons.Rounded.Savings, 0xFF7A6BC4),
)

/** Three cards for somebody new. They can be skipped at once and opened again from every help page. */
@Composable
fun ShortTour(onDone: () -> Unit) {
    val pager = rememberPagerState { tourCards.size }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDone, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface, contentWindowInsets = { WindowInsets.statusBars }) {
        Column(Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.navigationBarsPadding().padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(pager, Modifier.fillMaxWidth().testTag("tour")) { i ->
                val card = tourCards[i]
                Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 12.dp).heightIn(min = 230.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
                    IconTile(card.icon, card.color, size = 84.dp)
                    Text(t(card.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Text(t(card.text), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(tourCards.size) { i -> Box(Modifier.size(if (i == pager.currentPage) 10.dp else 8.dp).clip(CircleShape).background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onDone, Modifier.testTag("tour_skip")) { Text(t("Skip")) }
                val last = pager.currentPage == tourCards.lastIndex
                Button({ if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("tour_next")) { Text(if (last) t("Start") else t("Next")) }
            }
        }
    }
}
