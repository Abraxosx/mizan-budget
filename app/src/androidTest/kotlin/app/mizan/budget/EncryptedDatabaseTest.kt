package app.mizan.budget

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.security.DatabaseKey
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {
    /** Keeps the test files apart from the database the running app has open. */
    private class Sandbox(base: Context, private val directory: File) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getNoBackupFilesDir(): File = directory
        override fun getDatabasePath(name: String): File = File(directory, name)
    }

    private val day = CalendarDate.of(2026, 12, 20)
    private lateinit var directory: File
    private lateinit var context: Context

    @Before
    fun prepare() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        directory = File(target.cacheDir, "encrypted-test").apply { deleteRecursively(); mkdirs() }
        context = Sandbox(target, directory)
    }

    @After
    fun clean() { directory.deleteRecursively() }

    private fun <T> withLedger(block: suspend (RoomLedgerRepository) -> T): T {
        val db = MizanDatabase.open(context, DatabaseKey(context))
        try {
            return runBlocking { block(RoomLedgerRepository(db, RoomFxRepository(db) { day }, flowOf("IQD"))) }
        } finally {
            db.close()
        }
    }

    private fun write() = withLedger { ledger ->
        val cash = ledger.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD"))
        ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = cash, amount = 12_000, date = day, utcMillis = 5, payee = "Neighbourhood Bakery"))
    }

    @Test
    fun entriesSurviveClosingAndReopening() {
        val id = write()
        val entry = withLedger { it.transactions().first().single() }
        assertEquals(id, entry.id)
        assertEquals(-12_000L, entry.amount)
        assertEquals("Neighbourhood Bakery", entry.payee)
    }

    @Test
    fun nothingOnDiskIsReadable() {
        write()
        val database = File(directory, MizanDatabase.FILE)
        assertTrue(database.length() > 0)
        for (file in directory.listFiles().orEmpty().filter { it.isFile }) {
            val content = String(file.readBytes(), Charsets.ISO_8859_1)
            assertFalse(file.name, content.startsWith("SQLite format 3"))
            assertFalse(file.name, content.contains("Neighbourhood Bakery"))
            assertFalse(file.name, content.contains("CREATE TABLE"))
        }
    }

    @Test
    fun aLostKeyIsReportedInsteadOfReplaced() {
        write()
        assertTrue(File(directory, "db.key").delete())
        assertThrows(IOException::class.java) { DatabaseKey(context).passphrase() }
    }
}
