package app.mizan.budget

import android.app.Application
import app.mizan.budget.data.MizanDatabase
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MigrationTest {
    private lateinit var db: MizanDatabase

    @Before
    fun open() { db = inMemoryDatabase() }

    @After
    fun close() = db.close()

    private fun column(sql: String, name: String): List<String> = db.openHelper.readableDatabase.query(sql).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow(name))) }
    }

    @Test
    fun everyVersionHasAMigrationToTheNextOne() {
        val steps = MizanDatabase.MIGRATIONS.map { it.startVersion to it.endVersion }
        for (v in 1 until MizanDatabase.VERSION) assertTrue(v to v + 1 in steps, "There is no migration from version $v to ${v + 1}")
        assertEquals(steps.distinct(), steps)
    }

    @Test
    fun theTableListMatchesTheDatabase() {
        val internal = setOf("android_metadata", "room_master_table", "sqlite_sequence")
        val created = column("SELECT name FROM sqlite_master WHERE type = 'table'", "name").filter { it !in internal }
        assertEquals(created.sorted(), MizanDatabase.TABLES.sorted())
    }

    @Test
    fun parentsAreListedBeforeTheirChildren() {
        val order = MizanDatabase.TABLES
        for (child in order) for (parent in column("PRAGMA foreign_key_list(`$child`)", "table")) {
            assertTrue(order.indexOf(parent) < order.indexOf(child), "$parent has to come before $child")
        }
    }
}
