package app.mizan.budget.ui.screens

import app.mizan.budget.ui.GroupedBars
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.clickable
import androidx.compose.runtime.key
import app.mizan.core.domain.Sentence
import app.mizan.budget.ui.LinkButton
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PushPin
import app.mizan.budget.ui.sideScroll
import app.mizan.budget.ui.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.mizan.budget.ai.LocalLlm
import app.mizan.budget.ai.Speaker
import app.mizan.budget.ai.VoiceEvent
import app.mizan.budget.ai.VoiceInput
import app.mizan.budget.data.ChangeExecutor
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.LoggedLine
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.ui.AmountBox
import app.mizan.budget.ui.AppViewModel
import app.mizan.budget.ui.BandChart
import app.mizan.budget.ui.BarColumn
import app.mizan.budget.ui.BarSegment
import app.mizan.budget.ui.BigMoney
import app.mizan.budget.ui.CardTitle
import app.mizan.budget.ui.Chip
import app.mizan.budget.ui.ChoiceChips
import app.mizan.budget.ui.CompareBar
import app.mizan.budget.ui.EmptyState
import app.mizan.budget.ui.FlowChart
import app.mizan.budget.ui.FlowColumn
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.HelpPage
import app.mizan.budget.ui.Hint
import app.mizan.budget.ui.LegendDot
import app.mizan.budget.ui.ListRow
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanNavigation
import app.mizan.budget.ui.MizanViewModel
import app.mizan.budget.ui.PaceChart
import app.mizan.budget.ui.RankedBar
import app.mizan.budget.ui.RingChart
import app.mizan.budget.ui.RingSlice
import app.mizan.budget.ui.Screen
import app.mizan.budget.ui.ScreenList
import app.mizan.budget.ui.SectionCard
import app.mizan.budget.ui.StackedBars
import app.mizan.budget.ui.TrendChart
import app.mizan.budget.ui.VSpace
import app.mizan.budget.ui.chartColor
import app.mizan.budget.ui.fmt
import app.mizan.budget.ui.moneyColors
import app.mizan.budget.ui.t
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.ActionProposal
import app.mizan.core.domain.AnswerChart
import app.mizan.core.domain.BudgetPlanner
import app.mizan.core.domain.Category
import app.mizan.core.domain.ChartPoint
import app.mizan.core.domain.Copilot
import app.mizan.core.domain.CopilotAnswer
import app.mizan.core.domain.Debt
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.Look
import app.mizan.core.domain.Msg
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.Records
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.SmallTalk
import app.mizan.core.domain.Spoken
import app.mizan.core.domain.SpokenOrder
import app.mizan.core.domain.TelemetryEvent
import app.mizan.core.domain.Transaction
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.EmergencyFund
import app.mizan.core.math.Fx
import app.mizan.core.math.MoneyMath
import app.mizan.core.math.PayYourselfFirst
import app.mizan.core.math.ZeroBased
import app.mizan.core.parsing.MoneyFinder
import app.mizan.core.parsing.Numerals
import java.util.Locale
import kotlin.random.Random
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** [asked] is the question in full; [free] marks text that the language model made up by itself. */
@Immutable
data class ChatTurn(
    val id: Int, val question: String, val answer: CopilotAnswer? = null, val reworded: String? = null, val asked: String = question, val free: Boolean = false,
    /** What was carried out: the place of the button and the name under which it can be taken back. */
    val done: Pair<Int, String>? = null, val undone: Boolean = false, val busy: Boolean = false, val problem: String? = null,
    /** A question about the world that Wikipedia may know, and what it said. */
    val lookup: Boolean = false, val source: String? = null,
)

/** Where a spoken conversation stands. */
@Immutable
data class VoiceTalk(val on: Boolean = false, val hold: Boolean = false, val step: Step = Step.IDLE, val heard: String = "", val problem: String? = null) { enum class Step { IDLE, LISTENING, THINKING, SPEAKING } }

class CopilotViewModel(private val copilot: Copilot, private val store: FinanceStore, private val llm: LocalLlm, private val settings: app.mizan.budget.data.SettingsStore, private val fx: FxRepository, private val desk: ChangeExecutor, private val voice: VoiceInput, private val speaker: Speaker, private val looks: app.mizan.budget.data.LooksRepository) : MizanViewModel() {
    private val state = MutableStateFlow<List<ChatTurn>>(emptyList())
    val turns: StateFlow<List<ChatTurn>> = state.asStateFlow()

    /** The last question in full, so that "and last month?" knows what it is about. */
    private var before: String? = null
    /** The record the last change was about, for "make it 9,000". */
    private var subject: Any? = null
    private val first = Random.nextInt(1_000)

    private val travel = kotlinx.coroutines.channels.Channel<Pair<String, String>>(kotlinx.coroutines.channels.Channel.CONFLATED)
    /** A page to open right now, with what is said about it. */
    val trips: Flow<Pair<String, String>> = travel.receiveAsFlow()

    /** The price of this hour goes into the sentence itself. No model ever writes a figure. */
    private suspend fun priced(a: CopilotAnswer, s: FinanceState): CopilotAnswer {
        if (a.go?.startsWith("assets?focus=gold") != true || s.settings.goldGram <= 0) return a
        val rate = if (s.settings.baseCurrency == "USD") 1_000_000_000L else fx.rate("USD", s.settings.baseCurrency) ?: return a
        fun gram(k: Int) = app.mizan.core.math.Metals.price(s.settings.goldGram, rate, s.base.decimals, k)
        return a.copy(messages = listOf(Msg("A gram of gold is about %1 for 24 karat and %2 for 21 karat.", app.mizan.core.domain.Arg.Money(gram(24)), app.mizan.core.domain.Arg.Money(gram(21)))))
    }

    fun ask(question: String, f: Formatter) {
        if (question.isBlank()) return
        // "Apply" and "undo" are answers to the card on the screen, whether they are spoken or typed.
        val card = state.value.lastOrNull()
        val offered = card?.answer?.proposals.orEmpty().withIndex().filter { it.value is ActionProposal.Apply }
        when (SpokenOrder.of(question)) {
            SpokenOrder.APPLY -> offered.singleOrNull()?.takeIf { card!!.done == null }?.let { (i, p) -> apply(card!!.id, i, p as ActionProposal.Apply, f) { problem -> tell(problem ?: f.t("Done"), f) }; return }
            SpokenOrder.UNDO -> if (card?.done != null && !card.undone) { undo(card.id); tell(f.t("Taken back. Everything is as it was before."), f); return }
            SpokenOrder.STOP -> if (talk.value.on) { endVoice(); return }
            null -> Unit
        }
        // Something to do and something to answer in one sentence are two turns, one after the other.
        val at = state.value.size
        val pieces = Sentence.turns(question.trim())
        state.update { l -> l + pieces.mapIndexed { i, x -> ChatTurn(at + i, x) } }
        Diagnostics.event(TelemetryEvent.ASSISTANT_ASKED)
        work({ answered(pieces.indices.map { at + it }, f) }) {
            pieces.forEachIndexed { i, x ->
                val old = store.current()
                reply(at + i, x, f)
                // What comes next is answered with what was just written down, not with the figures from before it.
                if (i < pieces.lastIndex && state.value.firstOrNull { it.id == at + i }?.done != null) { kotlinx.coroutines.withTimeoutOrNull(3_000) { store.state.first { it != null && it !== old } }; kotlinx.coroutines.delay(200) }
            }
        }
    }

    private suspend fun reply(id: Int, question: String, f: Formatter) {
        val s = store.current()
        fun set(change: (ChatTurn) -> ChatTurn) = state.update { l -> l.map { if (it.id == id) change(it) else it } }
        val model = s.settings.llmEnabled && llm.installed
        val records = desk.records(s, arrangement(s))
        app.mizan.core.domain.AppTasks.read(question, s.context, pages, copilot.shownName)?.let { x -> val a = priced(x, s); set { it.copy(answer = a) }; a.go?.let { travel.trySend(it to a.messages.joinToString(" ", transform = f::message)) }; return }
        command(question, s, records, model)?.let { (a, plan, now) ->
            set { it.copy(answer = a) }
            // Plain orders are carried out at once, with Undo beside them. If that fails, the card stays and says why.
            if (now) carry(id, 0, a.proposals.first() as ActionProposal.Apply, f)?.let { set { t -> t.copy(answer = a.copy(messages = listOf(Msg("This did not work.")))) } }
            else if (plan.changes.isEmpty() && plan.choices.isEmpty() && a.next.isEmpty()) set { it.copy(answer = a.copy(next = tries)) }
            return
        }
        val topic = copilot.talk.topic(question)?.takeIf { it.fixed || question.none(Char::isDigit) && question.trim().split(' ').size <= 9 }
        if (topic != null && (topic.fixed || !model)) {
            val turn = if (topic == SmallTalk.Topic.COIN || topic == SmallTalk.Topic.DICE) Random.nextInt(60) else first + id
            val next = if (topic.fixed) emptyList() else listOf("Tell me a joke", "Tell me a fun fact", "Roast me", "Give me a riddle").filterNot { copilot.talk.topic(it) == topic }
            set { it.copy(answer = CopilotAnswer(emptyList(), next = next), reworded = copilot.talk.line(topic, turn)) }
            return
        }
        val language = Locale.forLanguageTag(f.strings.language).getDisplayLanguage(Locale.ENGLISH)
        if (topic != null) { chat(question, s, f, language, ::set) ?: set { it.copy(answer = CopilotAnswer(emptyList()), reworded = copilot.talk.line(topic, first + id)) }; return }

        val amount = MoneyFinder.find(question, s.settings.baseCurrency).filter { it.amount > 0 }.mapNotNull { m ->
            // "$900" in a dinar budget is a dollar price, not nine hundred dinars.
            val currency = m.currency ?: s.settings.baseCurrency
            if (currency == s.settings.baseCurrency) m.amount else fx.rate(currency, s.settings.baseCurrency)?.let { Fx.convert(m.amount, Currencies.of(currency), s.base, it) }
        }.maxOrNull()
        val full = copilot.resolve(question, before, s.context)
        val answer = copilot.answer(full, s.context, amount, records = records)
        // Nothing in the figures or the help fits, so this is for the model, if there is one.
        if (answer.open && model && chat(question, s, f, language, ::set) != null) return
        // An order that was not understood gets the way to say it and the page it is about, never just a no.
        if (answer.open && WISH.containsMatchIn(Numerals.clean(question))) {
            val about = app.mizan.core.domain.AppTasks.about(question, pages, copilot.shownName).take(2).map { ActionProposal.Open(Msg("Open %1", app.mizan.core.domain.Arg.Term(it.name)), it.id) }
            set { it.copy(answer = CopilotAnswer(listOf(Msg("I can do that when you name the thing, and the amount if there is one. For example:")), proposals = about, next = tries)) }
            return
        }
        // Anything else about the world can be looked up, once somebody wants that.
        val world = copilot.general(question) && copilot.defined(question) == null && answer.parts.isEmpty() && (answer.open || answer.articles.isNotEmpty() || answer.breakdown.isEmpty() && answer.entries.isEmpty() && answer.chart == null && answer.go == null)
        if (world && answer.open && s.settings.webAnswers && look(id, question, f)) return
        if (world) set { it.copy(lookup = true) }
        before = full
        // A page of the help was the closest thing to an order. Then the ways to say it stand below.
        val ordered = answer.articles.isNotEmpty() && answer.next.isEmpty() && WISH.find(Numerals.clean(question).trim())?.range?.first == 0
        set { it.copy(answer = if (ordered) answer.copy(next = tries) else answer, asked = full) }
        if (!model || answer.open || answer.made || answer.parts.isNotEmpty() || answer.entries.isNotEmpty()) return
        // The computed answer is already on screen; the model may replace its wording, never its figures.
        val facts = (answer.messages.map(f::plainMessage) + answer.breakdown.map { "${f.t(it.label)}: ${f.money(it.amount, reveal = true)}" } + answer.articles.take(1).map { it.title + ". " + it.body }).joinToString("\n")
        if (!s.settings.hideBalances) llm.reword(question, facts, language)?.let { text -> set { it.copy(reworded = text) } }
        }

    /** One question goes to Wikipedia, and only that question. After the first time by hand it happens by itself. */
    fun lookUp(id: Int, f: Formatter) = work {
        val t = state.value.firstOrNull { it.id == id } ?: return@work
        state.update { l -> l.map { if (it.id == id) it.copy(lookup = false, busy = true) else it } }
        settings.update { it.copy(webAnswers = true) }
        try { if (!look(id, t.question, f)) app.mizan.budget.ui.Messages.show("Wikipedia knows nothing about this. Try other words.") } finally { state.update { l -> l.map { if (it.id == id) it.copy(busy = false) else it } } }
    }
    private suspend fun look(id: Int, question: String, f: Formatter): Boolean {
        val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { web.look(question, f.strings.language) } ?: return false
        state.update { l -> l.map { if (it.id == id) it.copy(answer = CopilotAnswer(emptyList()), reworded = found.text, source = found.title, lookup = false) else it } }
        return true
    }
    private val web = app.mizan.budget.platform.WebAnswers()

    // ---- talking

    private val talk = MutableStateFlow(VoiceTalk())
    val voiceTalk: StateFlow<VoiceTalk> = talk.asStateFlow()
    private var hearing: kotlinx.coroutines.Job? = null
    val voiceAvailable: Boolean get() = voice.available

    /** One sentence with [hold], a whole conversation without: after every answer it listens again until somebody says stop. */
    fun startVoice(f: Formatter, hold: Boolean = false) { speaker.stop(); talk.value = VoiceTalk(on = true, hold = hold); hear(f) }
    /** The finger left the button. */
    fun letGo() { if (talk.value.hold) voice.finish() }
    fun endVoice() { hearing?.cancel(); hearing = null; speaker.stop(); talk.value = VoiceTalk() }
    /** One tap cuts the answer short, and the next question can be asked at once. */
    fun interrupt(f: Formatter) { speaker.stop(); if (talk.value.on && !talk.value.hold) hear(f) else talk.value = VoiceTalk() }

    private fun hear(f: Formatter) {
        hearing?.cancel()
        talk.update { it.copy(step = VoiceTalk.Step.LISTENING, heard = "", problem = null) }
        hearing = viewModelScope.launch {
            val language = settings.now().voiceLanguage.ifEmpty { f.strings.language }
            voice.listen(language).collect { e ->
                when (e) {
                    VoiceEvent.Listening -> Unit
                    is VoiceEvent.Partial -> talk.update { it.copy(heard = e.text) }
                    is VoiceEvent.Failed -> talk.update { it.copy(step = VoiceTalk.Step.IDLE, problem = e.key) }
                    is VoiceEvent.Done -> { talk.update { it.copy(step = VoiceTalk.Step.THINKING, heard = e.text) }; ask(e.text, f) }
                }
            }
        }
    }

    /** What the card says, spoken. The figures are the ones on the screen. */
    private fun answered(ids: List<Int>, f: Formatter) { if (talk.value.on) tell(ids.mapNotNull { spoken(it, f) }.joinToString("\n"), f) }
    private fun spoken(id: Int, f: Formatter): String? {
        val t = state.value.firstOrNull { it.id == id } ?: return null
        val a = t.answer
        val apply = a?.proposals.orEmpty().filterIsInstance<ActionProposal.Apply>()
        return buildList {
            t.reworded?.let(::add) ?: a?.said?.take(if (a.parts.isEmpty()) 3 else 6)?.forEach { add(f.message(it)) }
            if (a != null && a.said.isEmpty() && t.reworded == null) a.articles.firstOrNull()?.let { add(it.title + ". " + it.body) }
            if (t.done != null) add(f.t("Done"))
            else if (apply.size == 1) { apply[0].lines.take(3).forEach { x -> add(f.arg(x.title) + ": " + f.t(x.field) + " " + listOfNotNull(x.before?.let(f::arg), x.after?.let(f::arg)).joinToString(" → ")) }; add(f.t("Say \"apply\" to do it.")) }
            if (a?.breakdown?.isNotEmpty() == true) a.breakdown.take(3).let { l -> add(l.joinToString(", ") { f.t(it.label) + " " + f.money(it.amount) }) }
        }.joinToString("\n")
    }

    private fun tell(text: String, f: Formatter) {
        if (!talk.value.on) return
        viewModelScope.launch {
            val s = settings.now()
            fun next() { if (talk.value.on && !talk.value.hold) hear(f) else if (talk.value.hold) talk.value = VoiceTalk() }
            if (!s.voiceReplies) return@launch next()
            talk.update { it.copy(step = VoiceTalk.Step.SPEAKING) }
            speaker.say(Spoken.clean(text, f.strings.language), f.strings.language, s.speechRate / 100f, { Messages.show("This phone has no voice for your language. The answer is on the screen.") }) { next() }
        }
    }

    fun voice(change: (app.mizan.budget.data.AppSettings) -> app.mizan.budget.data.AppSettings) = work { settings.update(change) }
    override fun onCleared() { speaker.release() }

    /** A request to change something becomes a card with before and after. Null when the sentence is a question. */
    private suspend fun command(question: String, s: FinanceState, records: Records, model: Boolean): Triple<CopilotAnswer, app.mizan.core.domain.Commands.Plan, Boolean>? {
        val text = Numerals.clean(question)
        // "It" is the record as it is now, not as it was when it was last talked about.
        subject = subject?.let { now(it, s, records) }
        val plan = copilot.commands.read(text, s.context, records, subject, desk.figures(text, s), desk.entries(text, s))
        val open = plan == null || plan.changes.isEmpty() && plan.choices.isEmpty()
        // The model may find other words for a request that was not understood. It is read again by the same rules.
        val better = if (open && model && WISH.containsMatchIn(text)) llm.command(text, names(s))?.let { t -> copilot.commands.read(t, s.context, records, subject, desk.figures(t, s), desk.entries(t, s))?.takeIf { it.changes.isNotEmpty() || it.choices.isNotEmpty() } } else null
        val chosen = better ?: plan ?: return null
        chosen.subject?.let { subject = it }
        // What the language model put into other words is shown before it happens.
        val direct = better == null && copilot.commands.direct(chosen)
        val a = copilot.commands.answer(chosen, s.context, records.app)
        return Triple(if (better != null && a.messages.isNotEmpty()) a.copy(messages = listOf(Msg("This is what would change. Nothing happens before you tap Apply.")) + chosen.problems) else a, chosen, direct)
    }

    private val pages: List<app.mizan.core.domain.Named> by lazy { (app.mizan.budget.ui.barPlaces + settingPlaces).flatMap { it.second }.distinctBy { it.route }.map { app.mizan.core.domain.Named(it.route, it.name) } }

    /** How the app is set up right now, for "put Reports on the bottom bar" and the like. */
    private suspend fun arrangement(s: FinanceState): app.mizan.core.domain.AppState {
        val c = s.settings
        fun home(x: app.mizan.budget.data.AppSettings) = app.mizan.core.domain.HomeState(x.homeCards.map { it.name }, x.hiddenCards.map { it.name }.toSet())
        val themes = app.mizan.core.theme.Themes.all + looks.themes.first()
        val now = when (c.theme) { app.mizan.budget.data.ThemeMode.OLED -> c.look.oled; app.mizan.budget.data.ThemeMode.DARK -> c.look.dark; app.mizan.budget.data.ThemeMode.LIGHT -> c.look.light; else -> "" }
        return app.mizan.core.domain.AppState(
            pages.filter { it.id in app.mizan.budget.ui.barRoutes }, app.mizan.budget.ui.barOf(c), homeWidgets.map { app.mizan.core.domain.Named(it.card.name, it.name) }, home(c), home(c.withDefaultHome()),
            themes.map { app.mizan.core.domain.Named(it.id, it.name) }, now, c.moneyPlan,
        )
    }

    private fun now(x: Any, s: FinanceState, r: Records): Any? = when (x) {
        is Transaction -> s.transactions.firstOrNull { it.id == x.id }
        is QuickShortcut -> r.shortcuts.firstOrNull { it.id == x.id }
        is RecurringItem -> s.context.recurring.firstOrNull { it.id == x.id }
        is Category -> s.category(x.id)
        is Goal -> s.context.goals.firstOrNull { it.id == x.id }
        is Debt -> (s.context.debts + s.lent).firstOrNull { it.id == x.id }
        is Account -> s.account(x.id)
        is ShoppingItem -> r.items.firstOrNull { it.id == x.id }
        else -> null
    }

    private fun names(s: FinanceState): List<String> = (s.shortcuts.map { it.name } + s.activeCategories.map { it.name } + s.context.recurring.map { it.name } + s.analytics.merchants(s.context.period).take(10).map { it.name }).distinct()

    private fun turn(id: Int, change: (ChatTurn) -> ChatTurn) = state.update { l -> l.map { if (it.id == id) change(it) else it } }

    /** Carries out the steps behind button [index], all of them or none. */
    fun apply(id: Int, index: Int, p: ActionProposal.Apply, f: Formatter, then: (String?) -> Unit = {}) {
        if (state.value.firstOrNull { it.id == id }?.let { it.busy || it.done != null } != false) return
        work { val problem = carry(id, index, p, f); withContext(Dispatchers.Main) { then(problem) } }
    }

    /** Null when it worked, else what was in the way. */
    private suspend fun carry(id: Int, index: Int, p: ActionProposal.Apply, f: Formatter): String? {
        turn(id) { it.copy(busy = true, problem = null) }
        return try {
            val batch = desk.apply(p.changes, p.lines.map { x -> LoggedLine(f.arg(x.title), x.field, x.before?.let(f::plain).orEmpty(), x.after?.let(f::plain).orEmpty()) }, store.current())
            turn(id) { it.copy(done = index to batch) }
            Diagnostics.event(TelemetryEvent.ASSISTANT_APPLIED)
            null
        } catch (e: LedgerException) { f.t(e.key).also { m -> turn(id) { it.copy(problem = m) } }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { Diagnostics.error(app.mizan.core.domain.ErrorKind.ASSISTANT, e); f.t("Something went wrong. Check whether your last change was saved, then try again.").also { m -> turn(id) { it.copy(problem = m) } } } finally { turn(id) { it.copy(busy = false) } }
    }

    fun undo(id: Int) = work {
        val batch = state.value.firstOrNull { it.id == id }?.done?.second ?: return@work
        if (!desk.canUndo(batch)) return@work Messages.show("This can no longer be taken back here. The list of changes shows what it was before.")
        desk.undo(batch)
        turn(id) { it.copy(undone = true) }
    }

    /** The text appears while it is being written. Null when the model gave nothing. */
    private suspend fun chat(question: String, s: FinanceState, f: Formatter, language: String, set: ((ChatTurn) -> ChatTurn) -> Unit): String? {
        val earlier = state.value.dropLast(1).takeLast(3).mapNotNull { t -> (t.reworded ?: t.answer?.said?.joinToString(" ", transform = f::plainMessage)?.ifBlank { null })?.let { t.question to it } }
        fun show(text: String) = set { it.copy(answer = CopilotAnswer(emptyList()), reworded = text, free = true) }
        val text = llm.chat(question, earlier, if (s.settings.hideBalances) "" else about(s, f), language, ::show)
        if (text != null) show(text) else set { it.copy(answer = null, reworded = null, free = false) }
        return text
    }

    /** A few lines about the person's money. They never leave the phone. */
    private fun about(s: FinanceState, f: Formatter): String = buildList {
        fun money(v: Long) = f.money(v, reveal = true)
        val c = s.context
        add("Money at hand: ${money(c.liquid)}")
        add("Money at hand now: ${money(c.safe.input.atHand)}")
        add("Safe to spend until the salary on ${c.safe.nextSalary}: ${money(c.safe.total)}, about ${money(c.safe.dailyAllowance)} a day for ${c.safe.daysRemaining} days")
        add("Spent since ${c.period.start}: ${money(s.analytics.expenses(c.period))}, received: ${money(s.analytics.income(c.period))}")
        add("Saved since ${c.period.start}: ${money(s.analytics.saved(c.period))}, left over, neither spent nor saved: ${money(s.analytics.unspent(c.period))}")
        add("Owed to others in all: ${money(copilot.owedInAll(c))}, others owe: ${money(copilot.lentInAll(c))}")
        s.analytics.byCategory(c.period).take(5).takeIf { it.isNotEmpty() }?.let { l -> add("Most spent on: ${l.joinToString { f.t(it.name) + " " + money(it.total) }}") }
        c.goals.take(3).forEach { add("Goal ${it.name}: ${money(it.saved)} of ${money(it.target)}") }
        c.debts.filter { it.balance > 0 }.take(3).forEach { add("Debt ${it.name}: ${money(it.balance)}") }
    }.joinToString("\n")

    fun home(chart: String) = work { settings.update { it.copy(pinnedChart = chart, hiddenCards = it.hiddenCards - app.mizan.budget.data.HomeCard.CHART) }; Messages.show("The chart is on Home now") }
    fun keep(chart: String) = work { settings.update { it.copy(savedCharts = (it.savedCharts - chart + chart).takeLast(MOST_CHARTS)) }; Messages.show("Kept under Insights") }

    private companion object {
        const val MOST_CHARTS = 12
        val tries = listOf("Add all categories", "Add expense 7,000 for lunch", "Put Reports on the bottom bar", "Move Accounts to the top of Home", "Switch to Pure AMOLED")
        val WISH = Regex("""\b(?:change|edit|update|rename|move|transfer|set|raise|lower|increase|reduce|delete|remove|add|note|tick|check off|mark|correct|fix|put|switch|make|create|show|hide|restore|reset|replace|pay|log|record|use|divide|count)\b|غي|عد|احذف|انقل|أضف|اضف|ارفع|خف""", RegexOption.IGNORE_CASE)
    }
}

/** The charts that were drawn on request and kept. They follow the figures: each one is worked out again when it is shown. */
@Composable
fun KeptChart(question: String, s: FinanceState, onRemove: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val copilot = koinInject<Copilot>()
    val a by produceState<CopilotAnswer?>(null, question, s) { value = withContext(Dispatchers.Default) { copilot.answer(question, s.context) } }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Sentence.undrawn(question).replace(Regex("\\s+"), " ").replace(Regex(" (?:as an? )?chart$"), "").replaceFirstChar { it.uppercase() }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton({ go("copilot") }) { Icon(Icons.Rounded.AutoAwesome, t("Ask Mizan")) }
            IconButton(onRemove) { Icon(Icons.Rounded.Close, t("Remove")) }
        }
        a?.let { x -> x.said.lastOrNull()?.let { Hint(f.message(it)) }; x.chart?.let { c -> VSpace(10.dp); Shareable(question, { c.table(f) }, null) { AnswerPicture(c, f, go = go) } } ?: Hint(t("Nothing recorded for this period yet.")) }
    }
}

@Composable
fun CopilotScreen(s: FinanceState, vm: CopilotViewModel, plan: PlanViewModel, startTalking: Boolean = false, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val turns by vm.turns.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(turns.size, turns.lastOrNull()?.answer, turns.lastOrNull()?.reworded) { if (turns.isNotEmpty()) list.animateScrollToItem(turns.size) }
    fun send(q: String) { vm.ask(q, f); text = "" }
    // The answer goes along to the page, and the way back leads to the conversation.
    LaunchedEffect(vm) { vm.trips.collect { (route, words) -> go(route); Messages.show("%1", words) } }
    val talk by vm.voiceTalk.collectAsStateWithLifecycle()
    val mic = rememberMicrophone(vm, s.settings.voiceNoticeSeen)
    var begun by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(startTalking) { if (startTalking && !begun) { begun = true; mic(false) } }
    // Nobody is listened to behind a closed page or a dark screen.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.endVoice() } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { vm.endVoice() }
    Screen(t("Ask Mizan"), onBack, help = HelpPage.ASSISTANT) { inner ->
        Column(Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()).imePadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            LazyColumn(Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth(), list, PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Hint(t("Answers are worked out on this phone from your own entries. They are estimates and general guidelines, not financial advice.")) }
                items(turns.size, key = { turns[it].id }) { i -> Turn(turns[i], f, plan, vm, go, if (i == turns.lastIndex) ::send else null) }
            }
            if (talk.on) VoicePanel(talk, s.settings, vm, { vm.interrupt(f) }) { mic(false) }
            else Row(Modifier.fillMaxWidth().sideScroll().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("How much can I spend today?", "Add all categories", "Add expense 7,000 for lunch", "Put Reports on the bottom bar", "Chart of my spending by weekday", "Pie chart of my spending by shop", "Compare this month with last month", "Projection of my savings for 5 years", "Burn-down pace of this month", "Show my notes", "Raise my Food limit to 15%", "Show my cash flow", "Report of all categories", "Tell me a joke", "Forecast 90 days", "Show my spending month by month", "Check my finances", "What if I save 100,000 a month?", "Create a 50/30/20 budget", "Compare with last month", "How is my portfolio?", "How do I import a CSV file?").forEach { q -> f.t(q).let { x -> Chip(x) { send(x) } } }
            }
            Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(text, { text = it }, Modifier.weight(1f).testTag("copilot_input"), placeholder = { Text(t("Ask anything, or have a chart drawn")) }, shape = MaterialTheme.shapes.extraLarge, maxLines = 3, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send(text) }))
                if (text.isBlank() && !talk.on || talk.hold) TalkButton({ mic(false) }, { mic(true) }) { vm.letGo() }
                else IconButton({ send(text) }, enabled = text.isNotBlank()) { Icon(Icons.AutoMirrored.Rounded.Send, t("Send")) }
            }
        }
    }
}

/** Asks for the microphone, explains once who may hear it, and then begins. True stands for "while the button is held". */
@Composable
private fun rememberMicrophone(vm: CopilotViewModel, accepted: Boolean): (Boolean) -> Unit {
    val f = fmt
    val context = androidx.compose.ui.platform.LocalContext.current
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.startVoice(f) else Messages.show("Microphone access is off. You can turn it on in the phone's settings.") }
    fun begin(hold: Boolean) { if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) vm.startVoice(f, hold) else ask.launch(android.Manifest.permission.RECORD_AUDIO) }
    var explaining by remember { mutableStateOf(false) }
    if (explaining) app.mizan.budget.ui.ConfirmDialog(
        t("Before you speak"), t("Mizan uses the speech service of your phone and keeps only the text. On some phones that service sends the sound to its provider, such as Google. If you do not want that, type the sentence instead."), t("Continue"), { explaining = false },
    ) { vm.voice { it.copy(voiceNoticeSeen = true) }; begin(false) }
    return { hold ->
        when {
            !vm.voiceAvailable -> Messages.show("Voice input is not available right now. Type the sentence instead.")
            !accepted -> explaining = true
            else -> begin(hold)
        }
    }
}

/** A tap begins a conversation. Holding it listens for as long as the finger stays. */
@Composable
private fun TalkButton(onTap: () -> Unit, onHold: () -> Unit, onRelease: () -> Unit) {
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap); val hold by androidx.compose.runtime.rememberUpdatedState(onHold); val release by androidx.compose.runtime.rememberUpdatedState(onRelease)
    val label = t("Talk to Mizan")
    Surface(
        Modifier.padding(start = 6.dp).size(48.dp).testTag("talk").semantics { role = androidx.compose.ui.semantics.Role.Button; contentDescription = label; onClick(label) { tap(); true } }.pointerInput(Unit) {
            detectTapGestures(onPress = {
                val quick = kotlinx.coroutines.withTimeoutOrNull(350) { tryAwaitRelease() }
                if (quick == null) { hold(); tryAwaitRelease(); release() } else if (quick) tap()
            })
        }, shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
    ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Mic, null) } }
}

@Composable
private fun VoicePanel(talk: VoiceTalk, settings: app.mizan.budget.data.AppSettings, vm: CopilotViewModel, onInterrupt: () -> Unit, onAgain: () -> Unit) {
    val f = fmt
    Surface(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp).testTag("voice_panel"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(when (talk.step) { VoiceTalk.Step.LISTENING -> Icons.Rounded.Mic; VoiceTalk.Step.SPEAKING -> Icons.AutoMirrored.Rounded.VolumeUp; else -> Icons.Rounded.AutoAwesome }, null)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(when (talk.step) { VoiceTalk.Step.LISTENING -> t("Listening…"); VoiceTalk.Step.THINKING -> t("One moment…"); VoiceTalk.Step.SPEAKING -> t("Speaking"); VoiceTalk.Step.IDLE -> t(talk.problem ?: "Tap Speak to go on") }, Modifier.testTag("voice_step"), style = MaterialTheme.typography.titleSmall)
                    if (talk.heard.isNotBlank()) Text(talk.heard, Modifier.testTag("voice_heard"), style = MaterialTheme.typography.bodyLarge)
                }
                IconButton({ vm.endVoice() }, Modifier.testTag("voice_end")) { Icon(Icons.Rounded.Close, t("End the conversation")) }
            }
            Row(Modifier.sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (talk.step == VoiceTalk.Step.SPEAKING) Chip(t("Stop speaking"), icon = Icons.Rounded.Close, modifier = Modifier.testTag("voice_interrupt"), onClick = onInterrupt)
                if (talk.step == VoiceTalk.Step.IDLE) Chip(t("Speak"), icon = Icons.Rounded.Mic, modifier = Modifier.testTag("voice_again"), onClick = onAgain)
                Chip(if (settings.voiceReplies) t("Answers aloud") else t("Answers silent"), settings.voiceReplies, modifier = Modifier.testTag("voice_mute")) { vm.voice { it.copy(voiceReplies = !it.voiceReplies) } }
                val rates = listOf(75, 100, 125, 150)
                Chip(t("Speed %1", f.digits((settings.speechRate / 100.0).toString().removeSuffix(".0")) + "×"), modifier = Modifier.testTag("voice_speed")) { vm.voice { it.copy(speechRate = rates[(rates.indexOf(it.speechRate) + 1) % rates.size]) } }
                val languages = listOf("" to "Language of the app", "en" to "English", "ar" to "Arabic", "ku" to "Kurdish")
                Chip(t(languages.first { it.first == settings.voiceLanguage }.second), modifier = Modifier.testTag("voice_language")) { vm.voice { s -> s.copy(voiceLanguage = languages[(languages.indexOfFirst { it.first == s.voiceLanguage } + 1) % languages.size].first) } }
            }
        }
    }
}

@Composable
private fun Turn(turn: ChatTurn, f: Formatter, plan: PlanViewModel, vm: CopilotViewModel, go: (String) -> Unit, onAsk: ((String) -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) { Text(turn.question, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
        val a = turn.answer
        if (a == null) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else AnswerCard(a, turn.reworded, f, plan, go, turn, vm)
        if (turn.free) Hint(t("Written by the language model on this phone. It can be wrong."))
        if (a != null && onAsk != null && a.next.isNotEmpty()) Row(Modifier.sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { a.next.forEach { q -> f.t(q).let { x -> Chip(x) { onAsk(x) } } } }
    }
}

@Composable
fun AnswerCard(a: CopilotAnswer, reworded: String?, f: Formatter, plan: PlanViewModel, go: (String) -> Unit, turn: ChatTurn? = null, vm: CopilotViewModel? = null) = SectionCard { AnswerBody(a, reworded, f, plan, go, turn?.asked.orEmpty(), turn, vm) }

/** Draws the figures, with one tap for every other way to draw them. What is kept, pinned or shared is the one on the screen. */
@Composable
private fun AnswerChartView(c: AnswerChart, question: String, made: Boolean, legend: Boolean, f: Formatter, vm: CopilotViewModel?, go: (String) -> Unit) {
    var chosen by rememberSaveable(question) { mutableStateOf(c.kind) }
    val view = c.view(chosen)
    if (c.options.size > 1) Row(Modifier.sideScroll().padding(bottom = 10.dp).testTag("chart_kinds"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        c.options.forEach { k -> Chip(t(kindName(k, c)), k == view.kind, modifier = Modifier.testTag("chart_as_${k.name}")) { chosen = k } }
    }
    if (made && vm != null && question.isNotEmpty()) {
        val asked = if (view.kind == c.kind) question else Sentence.drawn(question, view)
        Shareable(Sentence.undrawn(question), { view.table(f) }, { vm.home(asked) }, { Chip(t("Keep this chart"), icon = Icons.Rounded.PushPin, modifier = Modifier.testTag("keep_chart")) { vm.keep(asked) } }) { AnswerPicture(view, f, legend, go) }
    } else AnswerPicture(view, f, legend, go)
}

private fun kindName(k: AnswerChart.Kind, c: AnswerChart): String = when (k) {
    AnswerChart.Kind.BARS -> if (c.points.any { it.parts.isNotEmpty() }) "Stacked" else "Bars"
    AnswerChart.Kind.RING -> "Pie"; AnswerChart.Kind.LINE -> "Line"; AnswerChart.Kind.RANKED -> "List"; AnswerChart.Kind.GROUPED -> "Side by side"; else -> "Table"
}

@Composable
private fun AnswerBody(a: CopilotAnswer, reworded: String?, f: Formatter, plan: PlanViewModel, go: (String) -> Unit, question: String, turn: ChatTurn? = null, vm: CopilotViewModel? = null) {
    fun open(x: Look?) { if (x != null) go(MizanNavigation.routeFor(x)) }
    var done by rememberSaveable { mutableStateOf(setOf<Int>()) }
    Column {
        if (reworded != null) Text(reworded, style = MaterialTheme.typography.bodyLarge)
        else a.messages.forEachIndexed { i, m -> Text(f.message(m), Modifier.padding(top = if (i == 0) 0.dp else 6.dp), style = if (i == 0 && a.lead) MaterialTheme.typography.headlineSmall else if (i == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium) }
        a.articles.forEachIndexed { i, x -> if (i > 0) VSpace(14.dp); Text(x.title, style = MaterialTheme.typography.titleMedium); VSpace(4.dp); Text(x.body, style = MaterialTheme.typography.bodyMedium) }
        if (a.series.size > 1) { VSpace(10.dp); TrendChart(a.series.toImmutableList(), t("Now"), "", height = 110.dp) }
        a.chart?.let { c -> VSpace(12.dp); AnswerChartView(c, question, a.made, a.breakdown.isEmpty(), f, vm, go) }
        a.parts.forEachIndexed { i, x -> key(i) { if (i > 0) VSpace(18.dp); Text(x.title, Modifier.padding(bottom = 6.dp).testTag("answer_part"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary); AnswerBody(x.answer, null, f, plan, go, x.title, vm = vm) } }
        if (a.breakdown.isNotEmpty()) {
            VSpace(8.dp)
            val max = a.breakdown.maxOf { MoneyMath.abs(it.amount) }
            a.breakdown.forEachIndexed { i, b -> RankedBar(f.t(b.label), f.money(b.amount), null, MoneyMath.abs(b.amount), max, chartColor(b.color, i)) { open(b.look) } }
        }
        a.entries.forEach { x ->
            val note = (listOf(x.note) + x.splits.map { it.note }).firstOrNull { it.isNotBlank() }
            ListRow(x.payee.ifBlank { x.note.ifBlank { f.t(if (x.type == TxType.TRANSFER) "Transfer" else "Entry") } }, Modifier.testTag("answer_entry"), subtitle = listOfNotNull(f.date(x.date), note).joinToString(" · "), onClick = { go("tx/${x.id}") }, trailing = { Text(f.money(x.amount, x.currency), style = MaterialTheme.typography.titleSmall) })
        }
        a.look?.let { x -> VSpace(8.dp); OutlinedButton({ open(x) }, Modifier.fillMaxWidth().testTag("answer_all")) { Text(t("Show all of them")) } }
        turn?.source?.let { Hint(t("From Wikipedia: %1", it), Modifier.padding(top = 8.dp).testTag("answer_source")) }
        if (turn?.lookup == true && vm != null) { VSpace(8.dp); OutlinedButton({ vm.lookUp(turn.id, f) }, Modifier.fillMaxWidth().testTag("look_up")) { Text(t("Look it up on Wikipedia")) }; Hint(t("Only this question is sent, never your figures.")) }
        a.proposals.forEachIndexed { i, p ->
            VSpace(8.dp)
            if (p is ActionProposal.Apply) { if (turn != null && vm != null) ApplyCard(p, i, a.proposals.count { it is ActionProposal.Apply } > 1, turn, vm, f, go); return@forEachIndexed }
            Button({ done = done + i; plan.accept(p, go) }, Modifier.fillMaxWidth(), enabled = i !in done || p is ActionProposal.Open || p is ActionProposal.LogEntry) { Text(f.message(p.label)) }
        }
    }
}

/** Before and after of every step. Plain orders are done already when it appears, the rest waits for Apply; Undo takes all of it back. */
@Composable
private fun ApplyCard(p: ActionProposal.Apply, index: Int, choice: Boolean, turn: ChatTurn, vm: CopilotViewModel, f: Formatter, go: (String) -> Unit) {
    val mine = turn.done?.first == index
    if (turn.done != null && !mine) return
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.fillMaxWidth().padding(14.dp).testTag("change_card")) {
            if (choice) Text(f.message(p.label), style = MaterialTheme.typography.titleSmall)
            p.lines.groupBy { it.title }.entries.forEachIndexed { i, (title, lines) ->
                if (i > 0) VSpace(10.dp)
                if (!choice) Text(f.arg(title), style = MaterialTheme.typography.titleSmall)
                lines.forEach { x ->
                    val field = f.t(x.field)
                    val old = x.before?.let(f::arg)
                    val new = x.after?.let(f::arg)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(field, Modifier.weight(0.38f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(0.62f)) {
                            if (old != null) Text(old, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = TextDecoration.LineThrough)
                            Text(new ?: f.t(if (x.field == "Deleted") "Goes away" else "Empty"), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = if (new == null) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            VSpace(10.dp)
            when {
                turn.undone -> Text(t("Taken back. Everything is as it was before."), style = MaterialTheme.typography.bodyMedium)
                mine -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = moneyColors.income); Text(t("Done"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    LinkButton({ go("changes") }) { Text(t("All changes")) }
                    LinkButton({ vm.undo(turn.id) }, Modifier.testTag("change_undo")) { Text(t("Undo")) }
                }
                else -> Button({ vm.apply(turn.id, index, p, f) }, Modifier.fillMaxWidth().testTag("change_apply"), enabled = !turn.busy) { Text(t(if (choice) "This one" else "Apply")) }
            }
            if (turn.problem != null && !mine) Text(turn.problem, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Everything the assistant changed, with what was there before. */
@Composable
fun ChangesScreen(plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    val all by plan.changes.collectAsStateWithLifecycle()
    Screen(t("Changes by the assistant"), onBack, help = HelpPage.ASSISTANT) { inner ->
        ScreenList(inner) {
            item { Hint(t("What you ask for in plain words is done at once and can be taken back. Deleting and big changes are shown first. This list stays on this phone for 180 days.")) }
            if (all.isEmpty()) item { EmptyState(Icons.Rounded.AutoAwesome, t("Nothing changed yet"), t("Ask for a change in your own words, such as: change yesterday's coffee to 4,000.")) }
            all.groupBy { it.batch }.entries.forEach { (batch, rows) ->
                item(key = batch) {
                    SectionCard {
                        Text(f.date(CalendarDate.fromUtcMillis(rows[0].atUtcMillis, Clock.offset(rows[0].atUtcMillis))) + if (rows[0].undone) " · " + t("Taken back") else "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        rows.forEach { x -> ListRow(x.title, subtitle = t(x.field) + ": " + listOf(x.oldValue, x.newValue).filter { it.isNotEmpty() }.joinToString(" → ") { if (f.hidden) it.replace(Regex("\\d"), "•") else it }) }
                    }
                }
            }
        }
    }
}

/** The picture that belongs to an answer. The figures come from the same calculation as the words. */
@Composable
private fun AnswerPicture(c: AnswerChart, f: Formatter, legend: Boolean = true, go: (String) -> Unit) {
    fun open(x: Look?) { if (x != null) go(MizanNavigation.routeFor(x)) }
    val money = c.unit == AnswerChart.Unit.MONEY
    fun figure(v: Long) = if (money) f.money(v) else f.digits("$v")
    fun name(p: ChartPoint) = p.month?.let { f.monthShort(it.month) } ?: f.digits(f.t(p.label))
    fun whole(p: ChartPoint) = p.month?.let(f::month) ?: p.day?.let(f::date) ?: f.digits(f.t(p.label))
    fun spoken(p: ChartPoint) = whole(p) + " " + figure(p.value)
    when (c.kind) {
        AnswerChart.Kind.LINE -> {
            TrendChart(c.points.map { it.value }.toImmutableList(), whole(c.points.first()), whole(c.points.last()), height = 140.dp, plannedFrom = c.points.indexOfFirst { it.planned }.takeIf { it > 0 }?.let { it - 1 })
        }
        AnswerChart.Kind.BARS -> {
            val color = MaterialTheme.colorScheme.primary
            val colors = c.names.indices.map { chartColor(c.colors.getOrElse(it) { 0 }, it) }
            val columns = c.points.mapIndexed { i, p ->
                BarColumn(name(p), if (p.parts.isEmpty()) listOf(BarSegment(i.toLong(), p.value, if (p.planned) color.copy(alpha = 0.4f) else color)) else p.parts.mapIndexed { k, v -> BarSegment(k.toLong(), v, colors[k]) }, spoken(p))
            }.toImmutableList()
            var picked by rememberSaveable { mutableStateOf(c.points.indexOfLast { !it.planned }) }
            StackedBars(columns, height = 130.dp) { i, k ->
                picked = i
                // A piece of a stacked bar stands for its own category only.
                val key = k?.takeIf { c.points[i].parts.isNotEmpty() }?.let { c.keys.getOrNull(it.toInt()) }
                open(c.points[i].look?.let { if (key != null) it.copy(categories = listOf(key)) else it })
            }
            c.points.getOrNull(picked)?.let { p ->
                VSpace(6.dp); Text((if (p.parts.isEmpty()) spoken(p) else whole(p) + " " + figure(p.parts.sum())) + if (p.planned) " · " + f.t("estimate") else "", style = MaterialTheme.typography.labelLarge)
                c.names.forEachIndexed { k, n -> Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { LegendDot(colors[k]); Text(f.t(n), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(figure(p.parts.getOrElse(k) { 0 }), style = MaterialTheme.typography.bodyMedium) } }
            }
        }
        AnswerChart.Kind.GROUPED -> {
            val colors = c.names.indices.map { chartColor(c.colors.getOrElse(it) { 0 }, it) }
            var picked by rememberSaveable { mutableStateOf(c.points.indexOfLast { p -> p.parts.any { it != 0L } }) }
            GroupedBars(c.points.map { p -> BarColumn(name(p), p.parts.mapIndexed { k, v -> BarSegment(k.toLong(), v, colors[k]) }, whole(p) + " " + c.names.mapIndexed { k, n -> f.t(n) + " " + figure(p.parts.getOrElse(k) { 0 }) }.joinToString(", ")) }.toImmutableList(), Modifier.testTag("grouped_chart")) { picked = it }
            c.points.getOrNull(picked)?.let { p ->
                VSpace(6.dp); Text(whole(p), style = MaterialTheme.typography.labelLarge)
                c.names.forEachIndexed { k, n -> Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { LegendDot(colors[k]); Text(f.t(n), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(figure(p.parts.getOrElse(k) { 0 }), style = MaterialTheme.typography.bodyMedium) } }
            }
        }
        AnswerChart.Kind.TABLE -> Column(Modifier.fillMaxWidth().testTag("table_chart")) {
            val two = c.names.isNotEmpty() && c.points.any { it.parts.isNotEmpty() }
            @Composable fun line(cells: List<String>, strong: Boolean, onTap: (() -> Unit)? = null) = Row(Modifier.fillMaxWidth().let { if (onTap != null) it.clickable(onClick = onTap) else it }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val style = if (strong) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium
                cells.forEachIndexed { i, x -> Text(x, Modifier.weight(1f), style = style, textAlign = if (i == 0) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.End) }
            }
            line(listOf("") + if (two) c.names.map { f.t(it) } else listOf(f.t("Amount")), true)
            c.points.forEach { p -> HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)); line(listOf(whole(p)) + if (two) c.names.indices.map { figure(p.parts.getOrElse(it) { 0 }) } else listOf(figure(p.value)), false, p.look?.let { l -> { open(l) } }) }
            if (two) { HorizontalDivider(); line(listOf(f.t("Total")) + c.names.indices.map { k -> figure(c.points.sumOf { it.parts.getOrElse(k) { 0 } }) }, true) }
        }
        AnswerChart.Kind.SANKEY -> c.sankey?.let { x -> app.mizan.budget.ui.SankeyChart(x, Modifier.testTag("sankey_chart"), 260.dp) }
        AnswerChart.Kind.RANKED -> { val max = c.points.maxOf { MoneyMath.abs(it.value) }; c.points.forEachIndexed { i, p -> RankedBar(whole(p), figure(p.value), null, MoneyMath.abs(p.value), max, chartColor(p.color, i)) { open(p.look) } } }
        AnswerChart.Kind.COMPARE -> {
            val max = c.points.maxOf { maxOf(it.value, it.other) }
            Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                c.names.forEachIndexed { i, n -> LegendDot(MaterialTheme.colorScheme.primary.copy(alpha = if (i == 0) 1f else 0.38f)); Text(f.t(n), style = MaterialTheme.typography.labelMedium) }
            }
            c.points.forEachIndexed { i, p -> CompareBar(whole(p), figure(p.value), figure(p.other), p.value, p.other, max, chartColor(p.color, i), Modifier.testTag("compare_bar")) { open(p.look) } }
        }
        AnswerChart.Kind.BAND -> {
            var picked by rememberSaveable { mutableStateOf(c.points.lastIndex) }
            val end = c.points.last()
            BandChart(
                c.points.map { it.value }.toImmutableList(), c.points.map { it.low }.toImmutableList(), c.points.map { it.high }.toImmutableList(), whole(c.points.first()), whole(end),
                f.t("%1: about %2, between %3 and %4", whole(end), f.money(end.value), f.money(end.low), f.money(end.high)), Modifier.testTag("band_chart"), picked = picked,
            ) { picked = it }
            c.points.getOrNull(picked)?.let { p -> VSpace(6.dp); Text(f.t("%1: about %2, between %3 and %4", whole(p), f.money(p.value), f.money(p.low), f.money(p.high)), style = MaterialTheme.typography.labelLarge) }
        }
        AnswerChart.Kind.PACE -> PaceChart(c.points.map { it.value }.toImmutableList(), c.days, c.target, Modifier.testTag("pace_chart"), 150.dp) { open(c.points[it].look) }
        AnswerChart.Kind.FLOW -> {
            var picked by rememberSaveable { mutableStateOf(c.points.indexOfLast { !it.planned }) }
            FlowChart(c.points.map { p -> FlowColumn(name(p), p.value, p.other, p.planned, f.t("%1: %2 in, %3 out", p.month?.let(f::month).orEmpty(), f.money(p.value), f.money(p.other))) }.toImmutableList(), height = 130.dp) { picked = it }
            FlowLegend()
            c.points.getOrNull(picked)?.let { p -> VSpace(6.dp); Text(f.t("%1: %2 in, %3 out", p.month?.let(f::month).orEmpty(), f.money(p.value), f.money(p.other)) + if (p.planned) " · " + f.t("estimate") else "", style = MaterialTheme.typography.labelLarge) }
        }
        AnswerChart.Kind.RING -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val shown = c.points.filter { it.value > 0 }
            val slices = shown.mapIndexed { i, p -> RingSlice(i.toLong(), whole(p), p.value, chartColor(p.color, i)) }.toImmutableList()
            var picked by rememberSaveable { mutableStateOf(-1) }
            RingChart(slices, size = 170.dp, onTap = { picked = it.key!!.toInt(); open(shown[picked].look) }) {
                val p = shown.getOrNull(picked); Text(p?.let(::whole) ?: f.t("Total"), style = MaterialTheme.typography.labelMedium)
                (p?.value ?: shown.sumOf { it.value }).let { v -> if (money) BigMoney(v, style = MaterialTheme.typography.titleSmall) else Text(figure(v), style = MaterialTheme.typography.titleSmall) }
            }
            // Without a list below, the ring would not say what its colors mean.
            if (legend) slices.forEach { x -> Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { LegendDot(x.color); Text(x.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(figure(x.amount), style = MaterialTheme.typography.bodyMedium) } }
        }
    }
}

@Composable
fun WhatIfScreen(s: FinanceState, plan: PlanViewModel, onBack: () -> Unit) {
    val f = fmt
    var price by rememberSaveable { mutableStateOf<Long?>(null) }
    var days by rememberSaveable { mutableStateOf(30) }
    var name by rememberSaveable { mutableStateOf("") }
    val cost = price ?: 0L
    val plain = remember(s, days) { s.context.forecast(days) }
    val bought = remember(s, days, cost) { s.context.forecast(days, cost) }
    val after = s.context.safe.total - cost
    val threshold = s.settings.coolingThreshold
    Screen(t("Can I buy it?"), onBack, help = HelpPage.WHATIF) { inner ->
        ScreenList(inner) {
            item { SectionCard { AmountBox(price, { price = it }, t("Price"), s.settings.baseCurrency); VSpace(10.dp); ChoiceChips(listOf(30, 60, 90), days, { f.t("%1 days", f.digits("$it")) }) { days = it } } }
            item {
                SectionCard {
                    Text(if (cost == 0L) t("Safe to spend now") else if (after >= 0) t("It fits. Left to spend:") else t("Over Safe to spend by"), style = MaterialTheme.typography.titleMedium)
                    BigMoney(if (after < 0) -after else after, color = if (after < 0) moneyColors.expense else MaterialTheme.colorScheme.onSurface)
                    if (after >= 0 && s.context.safe.daysRemaining > 0) Hint(t("%1 a day until %2", f.money(after / s.context.safe.daysRemaining), f.date(s.context.safe.nextSalary)))
                }
            }
            item {
                SectionCard {
                    CardTitle(t("Balance forecast"))
                    TrendChart(bought.points.map { it.balance }.toImmutableList(), t("Today"), f.date(s.today.plusDays(days)), Modifier.padding(vertical = 10.dp))
                    ListRow(t("Lowest balance"), subtitle = f.date(bought.lowest.date), trailing = { Text(f.money(bought.lowest.balance), color = if (bought.goesNegative) moneyColors.expense else MaterialTheme.colorScheme.onSurface) })
                    ListRow(t("Balance after %1 days", f.digits("$days")), trailing = { Text(f.money(bought.end)) })
                    if (cost > 0) ListRow(t("Without the purchase"), trailing = { Text(f.money(plain.end)) })
                    Hint(t("Counts your bills and income on their dates and your usual daily spending."))
                }
            }
            if (cost > 0) item {
                SectionCard {
                    CardTitle(t("Not sure yet?"))
                    Hint(if (threshold in 1..cost) t("This is above your impulse limit. Wait %1 hours before you decide.", f.digits("${s.settings.coolingHours}")) else t("Put it on the wait-first list and decide later."))
                    VSpace(8.dp)
                    app.mizan.budget.ui.TextBox(name, { name = it }, t("What is it?"))
                    VSpace(8.dp)
                    Button({ plan.queuePurchase(name.trim(), cost, onBack) }, enabled = name.isNotBlank()) { Text(t("Wait and remind me later")) }
                }
            }
        }
    }
}

@Composable
fun BlueprintsScreen(s: FinanceState, app: AppViewModel, copilot: Copilot, plan: PlanViewModel, onBack: () -> Unit, go: (String) -> Unit) {
    val f = fmt
    val c = s.context
    val income = maxOf(s.analytics.averageIncome(s.today), c.safe.input.income)
    Screen(t("Ready plans"), onBack, help = HelpPage.PLANS) { inner ->
        ScreenList(inner) {
            item { Hint(t("Proven ways to budget, filled in with your own numbers. Nothing changes until you tap a button.")) }
            item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { CardTitle("50/30/20"); AnswerCard(remember(s) { copilot.budgetPlan(c) }, null, f, plan, go) } }
            item {
                val limits = BudgetPlanner.apart(c.budgets.filter { it.budget.categoryIds.isNotEmpty() }, s.categories).map { it.budget.limit }
                val assigned = limits + listOf(c.safe.input.goalContributions, c.safe.input.sinkingFunds)
                val free = ZeroBased.unassigned(c.safe.input.income, assigned)
                SectionCard {
                    CardTitle(t("Divide all of your income")); Hint(t("Give every part of your income a category, until nothing is left to assign.")); VSpace(8.dp)
                    Text(t("Left to assign"), style = MaterialTheme.typography.labelLarge); BigMoney(free, style = MaterialTheme.typography.headlineMedium, color = if (free == 0L) moneyColors.income else if (free < 0) moneyColors.expense else moneyColors.warning)
                    ListRow(t("Income this period"), trailing = { Text(f.money(c.safe.input.income)) }); ListRow(t("Limits"), trailing = { Text(f.money(limits.sum())) }); ListRow(t("Goals and saving for bills"), trailing = { Text(f.money(c.safe.input.goalContributions + c.safe.input.sinkingFunds)) })
                    Button({ go("divide") }) { Text(t("Divide money")) }
                }
            }
            item {
                val (reserve, rest) = PayYourselfFirst.spendable(income, s.settings.savingsBps)
                SectionCard {
                    CardTitle(t("Pay yourself first")); Hint(t("Savings are set aside before anything else.")); VSpace(8.dp)
                    ChoiceChips(listOf(500L, 1_000L, 1_500L, 2_000L, 2_500L, 3_000L), s.settings.savingsBps, { f.percent(it) }) { v -> app.update { it.copy(savingsBps = v) } }
                    ListRow(t("Average monthly income"), trailing = { Text(f.money(income)) }); ListRow(t("Set aside first"), trailing = { Text(f.money(reserve)) }); ListRow(t("Left to live on"), trailing = { Text(f.money(rest)) })
                    if (reserve > 0) Button({ plan.accept(ActionProposal.CreateGoal(Msg("Pay yourself first"), Goal(name = f.t("Savings"), kind = GoalKind.SAVINGS, target = reserve * 12, monthly = reserve)), go) }) { Text(t("Set aside %1 a month", f.money(reserve))) }
                }
            }
            item {
                val essential = s.analytics.averageEssential(s.today)
                val r = EmergencyFund.runway(c.liquid, essential, s.settings.runwayMonths)
                SectionCard {
                    CardTitle(t("Emergency fund")); Hint(t("Based only on spending you marked as Needs.")); VSpace(8.dp)
                    ChoiceChips(listOf(3, 4, 6, 9, 12), s.settings.runwayMonths, { f.t("%1 months", f.digits("$it")) }) { v -> app.update { it.copy(runwayMonths = v) } }
                    ListRow(t("Essential spending a month"), trailing = { Text(f.money(essential)) }); ListRow(t("Target"), trailing = { Text(f.money(r.target)) }); ListRow(t("Still missing"), trailing = { Text(f.money(r.shortfall)) })
                    if (r.shortfall > 0 && c.goals.none { it.kind == GoalKind.EMERGENCY }) Button({ plan.accept(ActionProposal.CreateGoal(Msg("Emergency fund"), Goal(name = f.t("Emergency fund"), kind = GoalKind.EMERGENCY, target = r.target, monthly = MoneyMath.mulDiv(r.shortfall, 1, 12))), go) }) { Text(t("Start this fund")) }
                }
            }
            item { SectionCard(onClick = { go("debts") }) { CardTitle(t("Snowball or avalanche"), opens = true); Hint(t("Compare payoff dates and interest on your real debts.")) } }
            item { SectionCard(onClick = { go("goals") }) { CardTitle(t("Saving for bills"), opens = true); Hint(t("Spread yearly bills over the months before they are due.")) } }
            item { SectionCard(onClick = { go("planned") }) { CardTitle(t("Wait before you buy"), opens = true); Hint(t("Wait one to three days before you buy something you want but do not need.")) } }
            item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { CardTitle(t("Subscriptions and unusual spending")); AnswerCard(remember(s) { copilot.answer("subscription", c).let { a -> a.copy(messages = a.messages + copilot.answer("duplicate", c).messages) } }, null, f, plan, go) } }
        }
    }
}
