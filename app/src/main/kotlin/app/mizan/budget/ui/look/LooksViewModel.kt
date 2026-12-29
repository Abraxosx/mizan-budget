package app.mizan.budget.ui.look

import android.content.Context
import android.net.Uri
import androidx.lifecycle.viewModelScope
import app.mizan.budget.data.LooksRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.Styled
import app.mizan.budget.data.ThemeMode
import app.mizan.budget.platform.AppIcons
import app.mizan.budget.platform.MoneyWidgets
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.core.data.LedgerException
import app.mizan.core.theme.AppIcon
import app.mizan.core.theme.Appearance
import app.mizan.core.theme.ItemStyle
import app.mizan.core.theme.PhotoPalette
import app.mizan.core.theme.ThemeCode
import app.mizan.core.theme.ThemeGroup
import app.mizan.core.theme.ThemeHistory
import app.mizan.core.theme.ThemeTokens
import app.mizan.core.theme.Themes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/** The theme that is being made, and which steps there are around it. */
class Draft(val tokens: ThemeTokens, val undo: Boolean, val redo: Boolean, val changed: Boolean)

class LooksViewModel(private val context: Context, private val looks: LooksRepository, private val settings: SettingsStore) : MizanViewModel() {
    val own: StateFlow<List<ThemeTokens>> = looks.themes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private var history: ThemeHistory? = null
    private var opened: ThemeTokens? = null
    val draft = MutableStateFlow<Draft?>(null)

    fun set(edit: (Appearance) -> Appearance) = work { looks.change(edit); MoneyWidgets.refresh(context) }
    fun mode(m: ThemeMode) = work { settings.update { it.copy(theme = m) }; MoneyWidgets.refresh(context) }

    /** Puts a theme where it belongs, and makes sure that it is seen right away. */
    fun use(t: ThemeTokens, systemDark: Boolean) = work {
        val s = settings.now()
        val timed = s.theme == ThemeMode.TIMED
        val dark = if (t.dynamic) (if (s.theme == ThemeMode.LIGHT) false else if (s.theme == ThemeMode.SYSTEM) systemDark else true) else t.dark
        val black = s.theme == ThemeMode.OLED && t.amoled
        looks.change { a -> if (t.dynamic) a.copy(light = t.id, dark = t.id) else if (black) a.copy(oled = t.id) else if (dark) a.copy(dark = t.id) else a.copy(light = t.id) }
        val seen = when (s.theme) { ThemeMode.SYSTEM, ThemeMode.TIMED -> systemDark == dark; ThemeMode.LIGHT -> !dark; ThemeMode.DARK -> dark; ThemeMode.OLED -> black }
        if (!seen) settings.update { it.copy(theme = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) }
        if (!seen && timed) Messages.show("The timetable for themes is off now.")
        MoneyWidgets.refresh(context)
    }

    // ---- making a theme

    fun open(from: ThemeTokens) { opened = from; history = ThemeHistory(from); show() }
    fun openById(id: String) = work { val t = Themes.of(id) ?: looks.theme(id) ?: Themes.blank(true); open(t) }
    fun close() { history = null; draft.value = null }
    fun change(grip: String? = null, edit: (ThemeTokens) -> ThemeTokens) { val h = history ?: return; h.change(edit(h.now), grip); show() }
    fun release() { history?.release() }
    fun undo() { history?.undo(); show() }
    fun redo() { history?.redo(); show() }
    private fun show() { draft.value = history?.let { Draft(it.now, it.canUndo, it.canRedo, it.now != opened) } }

    fun fromPhoto(uri: Uri) = work {
        val p = withContext(Dispatchers.IO) { smallPicture(context, uri, 160) } ?: throw LedgerException("That picture could not be opened.")
        val px = IntArray(p.width * p.height); p.getPixels(px, 0, p.width, 0, 0, p.width, p.height)
        val colors = PhotoPalette.colors(px)
        change { PhotoPalette.theme(it, colors) }
    }

    fun save(systemDark: Boolean, done: () -> Unit) = work(done) {
        val t = history?.now ?: return@work
        // A copy of a theme of the app is a new theme.
        val id = looks.save(t.copy(id = if (Themes.of(t.id) == null) t.id else "", group = ThemeGroup.CUSTOM, dynamic = false))
        use(t.copy(id = id, dynamic = false), systemDark)
        Messages.show("Theme saved")
    }

    fun delete(t: ThemeTokens) = work { val undo = looks.delete(t.id); Messages.show("Deleted", undo = undo) }
    fun code(t: ThemeTokens): String = ThemeCode.write(t.copy(name = t.name.ifBlank { "Mizan" }))
    fun import(code: String, done: () -> Unit) = work(done) { val t = looks.read(code); looks.save(t); Messages.show("Theme added: %1", t.name) }

    fun icon(i: AppIcon) = work { looks.change { it.copy(icon = i) }; AppIcons.use(context, i); Messages.show("Your home screen may take a moment to show the new icon.") }
    fun style(kind: Styled, id: Long, s: ItemStyle) = work { looks.style(kind, id, s) }
}
