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
import androidx.compose.material3.Button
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
    LIMIT("How do I set a monthly limit for a category?", listOf("Tap Categories on Home.", "Tap Set limit next to the category.", "Type the amount and tap the check mark."), { it.go("categories") }),
    SAVINGS("How do I put money in savings?", listOf("Tap Move to savings on Home.", "Type the amount and choose a savings account or a goal.", "Tap Save. Nothing of it counts as spent."), { it.savings() }),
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
