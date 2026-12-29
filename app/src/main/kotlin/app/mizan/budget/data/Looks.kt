package app.mizan.budget.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.mizan.core.data.LedgerException
import app.mizan.core.theme.Appearance
import app.mizan.core.theme.ItemStyle
import app.mizan.core.theme.ThemeCode
import app.mizan.core.theme.ThemeTokens
import app.mizan.core.theme.Themes
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@Dao
interface LooksDao {
    @Query("SELECT * FROM custom_themes ORDER BY createdAt, id") fun themes(): Flow<List<CustomThemeEntity>>
    @Query("SELECT * FROM custom_themes WHERE id = :id") suspend fun theme(id: String): CustomThemeEntity?
    @Upsert suspend fun save(t: CustomThemeEntity)
    @Query("DELETE FROM custom_themes WHERE id = :id") suspend fun deleteTheme(id: String)
    @Query("SELECT * FROM item_styles") fun styles(): Flow<List<ItemStyleEntity>>
    @Upsert suspend fun save(s: ItemStyleEntity)
    @Query("DELETE FROM item_styles WHERE kind = :kind AND refId = :id") suspend fun deleteStyle(kind: String, id: Long)
}

/** What can have colours of its own. The names are stored. */
enum class Styled { ACCOUNT, CATEGORY, GOAL, CARD, OUTING, GROUP }
data class StyleKey(val kind: Styled, val id: Long)

/**
 * Themes that were made in the app, and the colours of single things. Both live in the encrypted ledger and travel with its copies.
 * The themes in use are also kept with the settings, because the first frame is drawn before the ledger is open.
 */
class LooksRepository(private val db: MizanDatabase, private val settings: SettingsStore, scope: CoroutineScope) {
    private val dao get() = db.looks()
    val themes: Flow<List<ThemeTokens>> by lazy { dao.themes().map { l -> l.mapNotNull { ThemeCode.read(it.code, it.id) } } }
    val styles: StateFlow<Map<StyleKey, ItemStyle>> by lazy {
        dao.styles().map { l -> l.mapNotNull { x -> Styled.entries.firstOrNull { it.name == x.kind }?.let { k -> StyleKey(k, x.refId) to ItemStyle.read(x.style) } }.toMap() }.stateIn(scope, SharingStarted.Eagerly, emptyMap())
    }

    /** Stores a theme and returns its id. A theme without an id is a new one. */
    suspend fun save(t: ThemeTokens): String {
        val name = t.name.trim().take(40); if (name.isEmpty()) throw LedgerException("Type a name first")
        val id = t.id.ifEmpty { "own_" + UUID.randomUUID().toString().take(12) }
        val now = Clock.now()
        dao.save(CustomThemeEntity(id, name, ThemeCode.write(t.copy(name = name)), dao.theme(id)?.createdAt ?: now, now))
        refresh()
        return id
    }

    suspend fun theme(id: String): ThemeTokens? = dao.theme(id)?.let { ThemeCode.read(it.code, it.id) }
    fun read(code: String): ThemeTokens = ThemeCode.read(code, "") ?: throw LedgerException("This is not a theme code, or a part of it is missing.")

    /** What used it goes back to the theme that comes with the app. */
    suspend fun delete(id: String): suspend () -> Unit {
        val old = dao.theme(id); val before = settings.now().look
        dao.deleteTheme(id)
        settings.update { s -> s.look.let { a -> s.copy(look = a.copy(light = if (a.light == id) Themes.LIGHT else a.light, dark = if (a.dark == id) Themes.DARK else a.dark, oled = if (a.oled == id) Themes.OLED else a.oled, timed = if (a.timed == id) Themes.OLED else a.timed)) } }
        refresh()
        return { if (old != null) { dao.save(old); settings.update { s -> s.copy(look = s.look.copy(light = before.light, dark = before.dark, oled = before.oled, timed = before.timed)) }; refresh() } }
    }

    suspend fun change(edit: (Appearance) -> Appearance) { settings.update { it.copy(look = edit(it.look)) }; refresh() }

    /** Keeps the codes of the own themes in use where the first frame can find them. */
    suspend fun refresh() {
        val a = settings.now().look
        val used = listOf(a.light, a.dark, a.oled, a.timed).distinct().filter { Themes.of(it) == null }.mapNotNull { dao.theme(it) }
        settings.update { it.copy(ownThemes = used.associate { t -> t.id to t.code }) }
    }

    suspend fun style(kind: Styled, id: Long, s: ItemStyle) { if (s.plain) dao.deleteStyle(kind.name, id) else dao.save(ItemStyleEntity(kind.name, id, s.write())) }
    suspend fun styleNow(kind: Styled, id: Long): ItemStyle = dao.styles().first().firstOrNull { it.kind == kind.name && it.refId == id }?.let { ItemStyle.read(it.style) } ?: ItemStyle()
}
