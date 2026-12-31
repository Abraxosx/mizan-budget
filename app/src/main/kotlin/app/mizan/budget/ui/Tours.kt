package app.mizan.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import app.mizan.budget.ui.screens.settingPlaces
import app.mizan.budget.ui.screens.toolGroups
import kotlinx.coroutines.launch

/** One stop of a tour. [route] is the page it is about, when there is one. */
class TourStop(val title: String, val text: String, val icon: ImageVector, val color: Long, val route: String? = null, val chapter: String = "")

/** What somebody has to know to begin, and nothing else. */
internal val shortTour = listOf(
    TourStop("Safe to spend", "The big figure on Home is what you can spend until your salary comes: the money you have, less bills and savings. Under it you see how much that is a day.", Icons.Rounded.Shield, 0xFF1F8A5F, "home"),
    TourStop("Limits", "Give a category a monthly limit and see at a glance how much of it is left. Mizan can fill them all in from your income.", Icons.Rounded.PieChart, 0xFF0F7F7A, "budgets"),
    TourStop("Insights", "See where your money goes. Tap a slice to see what it is, tap it again to see its entries.", Icons.Rounded.Insights, 0xFF2F86B0, "insights"),
    TourStop("Tools", "Everything else is here: shopping lists, subscriptions, debts, receipts, gold, Zakat and more. Hold a tool to hide it or pin it to the top.", Icons.Rounded.GridView, 0xFF6C5CC4, "tools"),
    TourStop("Ask Mizan", "Tap the stars at the top of any main page and ask, or tell it what to do. It answers, opens the right page and never invents a figure.", Icons.Rounded.AutoAwesome, 0xFFBF6B3A, "copilot"),
)

private const val FIRST = "The basics"
private val basics = listOf(
    TourStop("Home", "Safe to spend, your accounts and your latest entries. Hold a card to move or hide it, and add others with the pencil at the top.", Icons.Rounded.Edit, 0xFF1F8A5F, "home", FIRST),
    TourStop("Add an entry", "Tap the + for an expense. Hold it for income, savings, a transfer, your voice, a photo of a receipt, or a shared bill.", Icons.Rounded.Add, 0xFF1F8A5F, "add", FIRST),
    TourStop("Entries", "Everything you wrote down, the newest first, with bills that wait to be paid at the top. Search by word or amount, filter by date or category, and tap an entry to change it.", Icons.AutoMirrored.Rounded.List, 0xFF4A6FA5, "transactions", FIRST),
    TourStop("Payday", "On your payday Mizan asks whether the salary is in. One tap adds it, pays what is due and puts savings aside. Late this month? Give the new day, and it asks again then.", Icons.Rounded.Payments, 0xFF1F8A5F, "payday", FIRST),
    TourStop("Bottom bar", "Four places of your choice, two on each side of the +. Hold any of them to exchange it for another page or tool.", Icons.Rounded.SwapHoriz, 0xFF4A6FA5, "bottombar", FIRST),
)

/** A sentence or two for each page of the app. [TourTest] fails when a page is missing here. */
internal val tourTexts: Map<String, String> = mapOf(
    "lists" to "Write what to buy and tick it off at the shop. Mizan remembers prices and turns the finished list into one entry.",
    "savings" to "What you put aside each month, and where that leads in one and five years.",
    "family" to "One budget for the household. Everybody adds entries on their own phone; what is private stays private, and the sync is encrypted.",
    "budgets" to "What each category may cost a month, how much is left, and whether it goes too fast. Divide money fills them in from your income.",
    "accounts" to "Wallets, banks, cards and savings, each with its balance. A starting balance counts as money you have, everywhere in the app.",
    "subscriptions" to "Everything that renews: price, next day, end day and several reminders. Attach an invoice and Mizan reads it, writes the payment down and helps you renew.",
    "recurring" to "Salary, rent, generator, internet. Write them down once, and Mizan keeps the money for them out of Safe to spend.",
    "commitments" to "Things you pay in parts, and savings circles where each month somebody else gets the pot.",
    "debts" to "What you owe and what others owe you, with every payment. Pay a part or mark it repaid with one tap, and compare which debt to clear first.",
    "goals" to "Save for something you want, or spread a yearly bill over the months before it.",
    "categories" to "What your categories are called, how they look, their order, and which of them you see. Add ready ones with one tap.",
    "whatif" to "Type a price and see what is left to spend after it, and whether your balance holds for a month.",
    "calculator" to "Sums, tips and shares, and what the result means for your Safe to spend.",
    "outlook" to "Your balance over the next months, with bills, salary and everyday spending already in it.",
    "monthcost" to "What a month of your life costs in one figure, and how much of the next month is already covered.",
    "blueprints" to "Proven ways to divide an income, such as 50/30/20, filled in with your own numbers.",
    "planned" to "Things you would like to buy. Mizan asks again after a few days, when the wish has cooled down.",
    "shortcuts" to "What you buy often, saved as a button. One tap, and it is written down.",
    "scenarios" to "A new car, a move, another job: put two plans beside each other and see where each leads.",
    "cash" to "Count your wallet and type what is in it. Mizan adds the difference as an entry, so the balance is right again.",
    "insights" to "Charts of your spending: categories, days, shops, needs and wants, and how your worth grows.",
    "reports" to "Every category in every month as a table, with the entries behind each figure, and an export.",
    "year" to "Your year on one page, with a picture you can share. It shows no amounts.",
    "scan" to "Take a photo of a receipt. Shop, date, amount and category are read on your phone, and nothing is uploaded.",
    "receipts" to "All receipts in one place, searchable by any word on them, with a reminder before a warranty ends.",
    "assets" to "Coins, gold, silver and shares with live prices: what you gained, what you paid on average, your purchases and sales, and alerts for a price.",
    "zakat" to "Nisab, what counts, what you owe, and the Hijri day it is due.",
    "rates" to "The official rate and the one of the street market. Accounts in other currencies follow the one you choose.",
    "outings" to "Share a restaurant bill with tax, tip and discounts, and see who pays whom.",
    "groups" to "A trip or a shared flat: who paid what, and the fewest payments that settle it.",
    "ious" to "Who owes you, whom you owe, and a friendly reminder to send.",
    "claims" to "Gather expenses with their receipts into a PDF for your employer or accountant.",
    "business" to "Entries for work kept apart, with invoices, mileage and what is due for tax.",
    "cards" to "Shop cards and gift cards with their barcode, and how much is left on them.",
    "import" to "Bring in a file of your bank or of another app. Doubles are found before anything is added.",
    "export" to "Excel, CSV or PDF, for any time you choose.",
    "backup" to "An encrypted copy to your account, Google Drive or a file. Only you can open it.",
    "vault" to "Passport, ID and other papers, locked and encrypted, with a reminder before they run out.",
    "attachments" to "Contracts, PDFs and voice notes, kept with the entry they belong to.",
    "undo" to "Every change of the last weeks. Take back any one of them.",
    "desktop" to "Open your reports in the browser of a computer on the same Wi-Fi. Nothing leaves your home.",
    "rules" to "Say once which category a shop belongs to, and it is filled in from then on.",
    "report" to "Tell the developer what went wrong. It is sent when you are online again, if you are not now.",
    "copilot" to "Ask about your money, about any page, or about finance in general. Tell it to change something, and it does. It also likes a joke.",
    "settings" to "The look, the language, the lock, alerts and everything about your data.",
    "setup" to "Begin again with a ready set of categories and accounts. What you have stays.",
    "tags" to "A word of your own on an entry, such as Eid or work trip, to find everything that belongs together.",
    "alerts" to "Mizan can read the payment messages of your bank and prepare the entries. You decide which ones are added.",
    "assistant" to "How the assistant talks and what it may do. A language model on your phone is optional and free.",
    "changes" to "Everything the assistant changed for you, each with an undo.",
    "look" to "Themes, colors, fonts, icons and how round the corners are. Make a theme of your own.",
    "appearance" to "English or Arabic, currency, numbers, dates, and the day your month begins.",
    "security" to "A PIN or your fingerprint, and hidden amounts when somebody looks over your shoulder.",
    "integrity" to "Checks that every balance is the sum of its entries, and repairs what is not.",
    "trash" to "What you deleted waits here for a month.",
)

/** Every page there is, in the order of the Tools page, with the basics first and the settings last. */
internal val fullTour: List<TourStop> by lazy {
    val seen = HashSet<String>()
    basics + (toolGroups + settingPlaces).flatMap { (group, l) -> l.filter { it.route in tourTexts && seen.add(it.route) }.map { TourStop(it.name, tourTexts.getValue(it.route), it.icon, it.color, it.route, group) } }
}

/** Five cards for somebody new or somebody who is back on a new phone. They can be skipped at once and opened again from every help page. */
@Composable
fun ShortTour(onDone: () -> Unit, onFull: () -> Unit = {}) {
    val pager = rememberPagerState { shortTour.size }
    val scope = rememberCoroutineScope()
    BottomSheet(onDone) {
        Column(Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.navigationBarsPadding().padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(pager, Modifier.fillMaxWidth().testTag("tour")) { i -> StopCard(shortTour[i]) }
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(shortTour.size) { i -> Box(Modifier.size(if (i == pager.currentPage) 10.dp else 8.dp).clip(CircleShape).background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) }
            }
            val last = pager.currentPage == shortTour.lastIndex
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(if (last) onFull else onDone, Modifier.testTag(if (last) "tour_full" else "tour_skip")) { Text(if (last) t("Full tour") else t("Skip")) }
                Button({ if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("tour_next")) { Text(if (last) t("Start") else t("Next")) }
            }
        }
    }
}

/** Page by page through all of the app. Every stop can be opened; coming back goes on where it was left. */
@Composable
fun FullTour(from: Int, onPlace: (Int) -> Unit, onOpen: (String) -> Unit, onDone: () -> Unit) {
    val stops = fullTour
    val f = fmt
    val pager = rememberPagerState(from.coerceIn(stops.indices)) { stops.size }
    val scope = rememberCoroutineScope()
    val at = pager.currentPage
    LaunchedEffect(at) { onPlace(at) }
    val chapters = remember { stops.map { it.chapter }.distinct() }
    val chapter = stops[at].chapter
    BottomSheet(onDone) {
        Column(Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.navigationBarsPadding().padding(bottom = 14.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("Full tour"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(t("%1 of %2", f.digits("${at + 1}"), f.digits("${stops.size}")), Modifier.testTag("tour_place"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LinearProgressIndicator({ (at + 1f) / stops.size }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp))
            // The parts of the tour. One tap goes to the first page of a part.
            Row(Modifier.sideScroll().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { chapters.forEach { c -> Chip(t(c), c == chapter) { scope.launch { pager.scrollToPage(stops.indexOfFirst { it.chapter == c }) } } } }
            HorizontalPager(pager, Modifier.fillMaxWidth().testTag("full_tour")) { i -> StopCard(stops[i]) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val last = at == stops.lastIndex
                OutlinedButton({ stops[at].route?.let(onOpen) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("tour_open")) { Text(t("Open it"), maxLines = 1) }
                Button({ if (last) { onPlace(0); onDone() } else scope.launch { pager.animateScrollToPage(at + 1) } }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("tour_next")) { Text(if (last) t("Done") else t("Next"), maxLines = 1) }
            }
            TextButton(onDone, Modifier.align(Alignment.CenterHorizontally).testTag("tour_skip")) { Text(t("Close the tour")) }
        }
    }
}

@Composable
private fun StopCard(x: TourStop) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 12.dp).heightIn(min = 250.dp, max = 420.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
) {
    IconTile(x.icon, x.color, size = 84.dp)
    Text(t(x.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Text(t(x.text), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
