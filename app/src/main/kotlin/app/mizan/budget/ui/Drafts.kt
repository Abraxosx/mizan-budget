package app.mizan.budget.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.mizan.budget.data.FormDrafts
import app.mizan.core.math.CalendarDate
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.koin.compose.koinInject

/** Lets a form remember a day like any other field. */
val DaySaver: Saver<CalendarDate?, String> = Saver({ it?.toString() ?: "" }, { s -> if (s.isEmpty()) null else CalendarDate.parse(s) })
val DateSaver: Saver<CalendarDate, String> = Saver({ it.toString() }, { CalendarDate.parse(it) })

/** What was typed into a form that is not finished. [restored] is true when it was brought back. */
class Draft internal constructor(val restored: Boolean, private val keep: () -> Unit, private val finish: () -> Unit, val clear: () -> Unit) {
    /** Left without saving. */
    fun leave(then: () -> Unit) { keep(); then() }
    /** Saved, so nothing is left to remember. */
    fun done(then: () -> Unit) { finish(); then() }
}
val LocalDraft = compositionLocalOf<Draft?> { null }

/** Turns the fields of a form into text and back. Whatever is no plain value is left out and starts again as it was. */
internal object DraftCode {
    private fun put(v: Any?): JSONArray? = when (v) {
        null -> JSONArray().put("n"); is String -> JSONArray().put("s").put(v); is Boolean -> JSONArray().put("b").put(v); is Int -> JSONArray().put("i").put(v); is Long -> JSONArray().put("l").put(v.toString())
        is Enum<*> -> JSONArray().put("e").put(v.declaringJavaClass.name).put(v.name)
        is MutableState<*> -> put(v.value)?.let { JSONArray().put("m").put(it) }
        is List<*> -> v.map { put(it) ?: return null }.let { l -> JSONArray().put("a").put(JSONArray(l)) }
        else -> null
    }
    private class Lost : Exception()
    private fun take(a: JSONArray): Any? = when (a.getString(0)) {
        "n" -> null; "s" -> a.getString(1); "b" -> a.getBoolean(1); "i" -> a.getInt(1); "l" -> a.getString(1).toLong()
        "e" -> Class.forName(a.getString(1)).enumConstants?.firstOrNull { (it as Enum<*>).name == a.getString(2) } ?: throw Lost()
        "m" -> mutableStateOf(take(a.getJSONArray(1))); "a" -> a.getJSONArray(1).let { l -> ArrayList<Any?>().apply { for (i in 0 until l.length()) add(take(l.getJSONArray(i))) } }
        else -> throw Lost()
    }
    fun write(all: Map<String, List<Any?>>): String = JSONObject().also { o -> all.toSortedMap().forEach { (k, l) -> l.map { put(it) }.let { x -> if (x.none { it == null }) o.put(k, JSONArray(x)) } } }.toString()
    fun read(text: String): Map<String, List<Any?>> = runCatching { JSONObject(text).let { o -> o.keys().asSequence().mapNotNull { k -> runCatching { k to o.getJSONArray(k).let { l -> List(l.length()) { take(l.getJSONArray(it)) } } }.getOrNull() }.toMap() } }.getOrDefault(emptyMap())
}

/**
 * Keeps what is typed into [content] until it is saved: also when the page is left, the sheet is swiped away or the app is closed.
 * Every field of the form that is a `rememberSaveable` with a `key` comes back by itself. Without a name it would not: the ready
 * one is made from the place in the page, and that holds a number of the navigation which is new every time the page opens. Quick Add has none of this on purpose; it starts fresh.
 */
@Composable
fun DraftForm(form: String, content: @Composable (Draft) -> Unit) {
    val drafts = koinInject<FormDrafts>()
    var round by remember(form) { mutableIntStateOf(0) }
    key(form, round) {
        val before = remember { drafts.read(form) }
        val registry = remember { SaveableStateRegistry(before?.let(DraftCode::read)) { true } }
        val memory = remember { arrayOfNulls<String>(2) }
        val over = remember { booleanArrayOf(false) }
        fun now(): String = DraftCode.write(registry.performSave())
        fun keep() {
            if (over[0]) return
            val text = now().takeIf { it != "{}" } ?: memory[1] ?: return
            memory[1] = text
            // Opened and left without a change is no draft.
            if (before != null || memory[0] != null && text != memory[0]) drafts.save(form, text)
        }
        val draft = remember { Draft(before != null, ::keep, { over[0] = true; drafts.clear(form) }) { over[0] = true; drafts.clear(form); round++ } }
        CompositionLocalProvider(LocalSaveableStateRegistry provides registry, LocalDraft provides draft) { content(draft) }
        LaunchedEffect(Unit) { delay(150); memory[0] = now(); while (true) { delay(1_000); keep() } }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keep() }
        DisposableEffect(Unit) { onDispose { keep() } }
    }
}

/** On the page a form belongs to: something is waiting to be finished. */
@Composable
fun DraftCard(form: String, onOpen: () -> Unit) {
    val drafts = koinInject<FormDrafts>()
    var there by remember(form) { mutableStateOf(drafts.read(form) != null) }
    if (there) SectionCard(Modifier.testTag("draft_card"), onClick = onOpen) {
        ListRow(t("You have not finished this yet"), subtitle = t("Go on where you stopped."), leading = { IconTile(Icons.Rounded.EditNote, 0xFF4B6FA5) })
        LinkButton({ drafts.clear(form); there = false }, Modifier.testTag("draft_forget")) { Text(t("Clear draft")) }
    }
}

/** Inside the form itself: what was typed is back, and one tap empties it. */
@Composable
internal fun DraftNote() {
    val d = LocalDraft.current ?: return
    if (d.restored) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Hint(t("What you typed last time is back."), Modifier.weight(1f))
        LinkButton(d.clear, Modifier.padding(start = 12.dp).testTag("clear_draft")) { Text(t("Clear draft")) }
    }
}
