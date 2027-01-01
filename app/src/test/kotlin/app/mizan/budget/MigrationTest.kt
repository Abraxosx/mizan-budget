package app.mizan.budget

import android.app.Application
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.OtherCurrencies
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
    fun versionOneDataSurvivesTheStepToVersionTwo() {
        val helper = androidx.room.testing.MigrationTestHelper(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), MizanDatabase::class.java)
        helper.createDatabase("migration-test", 1).use { old ->
            old.execSQL("INSERT INTO accounts (id, name, type, currency, openingBalance, color, archived, includeInNetWorth, includeInSafeToSpend, includeInStats, sortOrder, pinned) VALUES (1, 'Box', 'SAVINGS', 'IQD', 5, 0, 0, 1, 1, 1, 0, 0), (2, 'Cash', 'CASH', 'IQD', 7, 0, 0, 1, 1, 1, 0, 0)")
            old.execSQL("INSERT INTO goals (id, name, kind, target, saved, monthly, color) VALUES (1, 'Car', 'SAVINGS', 100, 5, 0, 0)")
            old.execSQL("INSERT INTO debts (id, name, balance, aprBps, minimum) VALUES (1, 'Car', 900, 0, 50)")
            old.execSQL("INSERT INTO goal_contributions (id, goalId, amount, date) VALUES (1, 1, 5, '2026-12-01')")
            old.execSQL("INSERT INTO templates (id, name, type, amount, accountId, categoryId, payee, pinned) VALUES (4, 'Lunch', 'EXPENSE', 7000, 2, NULL, 'Noori Food', 1)")
        }
        // Validation compares every table, column, key and index with what Room expects.
        helper.runMigrationsAndValidate("migration-test", MizanDatabase.VERSION, true, *MizanDatabase.MIGRATIONS).use { new ->
            new.query("SELECT name, savings, openingBalance FROM accounts ORDER BY id").use { c ->
                c.moveToNext(); assertEquals(listOf("Box", "1", "5"), List(3, c::getString))
                c.moveToNext(); assertEquals(listOf("Cash", "0", "7"), List(3, c::getString))
            }
            // Templates live on as shortcuts, and every kind of record has room for a note.
            new.query("SELECT id, name, amount, payee, pinned, note, dismissed, uses FROM quick_shortcuts").use { c -> assertEquals(1, c.count); c.moveToNext(); assertEquals(listOf("4", "Lunch", "7000", "Noori Food", "1", "", "0", "0"), List(8, c::getString)) }
            new.query("SELECT note FROM goal_contributions").use { c -> c.moveToNext(); assertEquals("", c.getString(0)) }
            new.query("SELECT COUNT(note) FROM recurring").use { c -> c.moveToNext(); assertEquals(0, c.getInt(0)) }
            new.query("SELECT saved, accountId FROM goals").use { c -> c.moveToNext(); assertEquals(5, c.getInt(0)); assertTrue(c.isNull(1)) }
            new.query("SELECT balance, original FROM debts").use { c -> c.moveToNext(); assertEquals(900 to 900, c.getInt(0) to c.getInt(1)) }
            new.query("SELECT amount, transferGroup FROM goal_contributions").use { c -> c.moveToNext(); assertEquals(5, c.getInt(0)); assertTrue(c.isNull(1)) }
        }
    }

    @Test
    fun cardsAndPaidBillsSurviveTheStepToVersionTen() {
        val helper = androidx.room.testing.MigrationTestHelper(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), MizanDatabase::class.java)
        helper.createDatabase("migration-ten", 9).use { old ->
            old.execSQL("INSERT INTO loyalty_cards (id, name, code, format, color, note, createdAt) VALUES (3, 'Carrefour', '123', 'CODE_128', 5, 'x', 9)")
            old.execSQL("INSERT INTO outings (id, name, date, currency, tax, service, payer, note, createdAt) VALUES (1, 'Dinner', '2026-12-20', 'IQD', 0, 500, 0, '', 1)")
            old.execSQL("INSERT INTO outing_participants (outingId, place, name, paid) VALUES (1, 0, 'Me', 0), (1, 1, 'Sara', 1)")
            old.execSQL("INSERT INTO outing_items (outingId, place, name, quantity, price, eaters) VALUES (1, 0, 'Rice', 2, 1000, '0,1')")
        }
        helper.runMigrationsAndValidate("migration-ten", 10, true, *MizanDatabase.MIGRATIONS).use { new ->
            new.query("SELECT id, name, code, gift, archived FROM loyalty_gift_cards").use { c -> c.moveToNext(); assertEquals(listOf("3", "Carrefour", "123", "0", "0"), List(5, c::getString)) }
            new.query("SELECT i.quantity, i.mode, p.paid, o.tip FROM outings o JOIN outing_items i ON i.outingId = o.id JOIN outing_participants p ON p.outingId = o.id AND p.place = 1").use { c -> c.moveToNext(); assertEquals(listOf("2", "EQUAL", "1", "0"), List(4, c::getString)) }
        }
    }

    @Test
    fun looksGetTheirTables() {
        val helper = androidx.room.testing.MigrationTestHelper(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), MizanDatabase::class.java)
        helper.createDatabase("migration-eleven", 10).use { old -> old.execSQL("INSERT INTO split_groups (id, name, currency, members, archived, createdAt) VALUES (1, 'Trip', 'IQD', 'Me', 0, 1)") }
        helper.runMigrationsAndValidate("migration-eleven", 11, true, *MizanDatabase.MIGRATIONS).use { new ->
            new.execSQL("INSERT INTO item_styles (kind, refId, style) VALUES ('GROUP', 1, 'color=#112233')")
            new.query("SELECT COUNT(*) FROM custom_themes").use { c -> c.moveToNext(); assertEquals(0, c.getInt(0)) }
        }
    }

    @Test
    fun entriesLearnWhatTheyPaidFor() {
        val helper = androidx.room.testing.MigrationTestHelper(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), MizanDatabase::class.java)
        helper.createDatabase("migration-twelve", 11).use { old -> old.execSQL("INSERT INTO split_groups (id, name, currency, members, archived, createdAt) VALUES (1, 'Trip', 'IQD', 'Me', 0, 1)") }
        helper.runMigrationsAndValidate("migration-twelve", 12, true, *MizanDatabase.MIGRATIONS).use { new ->
            new.execSQL("INSERT INTO attachments (kind, refId, name, mime, file, bytes, createdAt) VALUES ('ENTRY', 1, 'a.pdf', 'application/pdf', 'x.pdf', 3, 1)")
            for (t in listOf("entry_links", "undo_log", "ocr_words")) new.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToNext(); assertEquals(0, c.getInt(0)) }
        }
    }

    /** Sweets move to Food with everything that hangs on them, whatever somebody made of their list. */
    @Test
    fun snacksMoveToFoodAndBalancesGetTheirDay() {
        fun upgraded(name: String, rows: List<String>, check: (androidx.sqlite.db.SupportSQLiteDatabase) -> Unit) {
            val helper = androidx.room.testing.MigrationTestHelper(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), MizanDatabase::class.java)
            helper.createDatabase(name, 12).use { old -> rows.forEach(old::execSQL) }
            helper.runMigrationsAndValidate(name, 13, true, *MizanDatabase.MIGRATIONS).use(check)
        }
        fun category(id: Int, parent: Int?, name: String) = "INSERT INTO categories (id, parentId, name, kind, bucket, icon, color, includeInStats, includeInSafeToSpend, archived, sortOrder, pinned) VALUES ($id, $parent, '$name', 'EXPENSE', 'WANTS', 'cake', 7, 1, 1, 0, $id, 0)"
        fun androidx.sqlite.db.SupportSQLiteDatabase.read(sql: String) = query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        val account = "INSERT INTO accounts (id, name, type, currency, openingBalance, color, archived, includeInNetWorth, includeInSafeToSpend, includeInStats, sortOrder, pinned, savings) VALUES "
        val entry = "INSERT INTO transactions (id, type, accountId, amount, currency, date, utcMillis, categoryId, payee, note, status, baseAmount, baseCurrency, fxRateNanos, scope, taxDeductible, excludeFromStats, source, createdAt, updatedAt) VALUES (1, 'EXPENSE', 1, -500, 'IQD', '2026-11-03', 1, 2, 'Sweets', '', 'CLEARED', -500, 'IQD', 1000000000, 'PERSONAL', 0, 0, 'MANUAL', 1, 1)"
        upgraded("sweets", listOf(account + "(1, 'Cash', 'CASH', 'IQD', 100, 0, 0, 1, 1, 1, 0, 0, 0), (2, 'Bank', 'BANK', 'IQD', 5, 0, 0, 1, 1, 1, 1, 0, 0)", category(1, null, "Groceries"), category(2, 1, "Snacks and sweets"), category(3, null, "Dining"), entry)) { db ->
            assertEquals(listOf("Food"), db.read("SELECT p.name FROM transactions t JOIN categories c ON c.id = t.categoryId JOIN categories p ON p.id = c.parentId"))
            assertEquals(listOf("Groceries", "Food"), db.read("SELECT name FROM categories WHERE parentId IS NULL ORDER BY id"))
            assertEquals(listOf("2026-11-03"), db.read("SELECT openedOn FROM accounts WHERE id = 1")); assertEquals(listOf(app.mizan.budget.data.Clock.today().toString()), db.read("SELECT openedOn FROM accounts WHERE id = 2"))
        }
        // Without a group for food one is made. A Food of one's own is used as it is, and Dining stays.
        upgraded("alone", listOf(account + "(1, 'Cash', 'CASH', 'IQD', 100, 0, 0, 1, 1, 1, 0, 0, 0)", category(1, null, "Groceries"), category(2, 1, "Snacks and sweets"))) { db -> assertEquals(listOf("Food"), db.read("SELECT p.name FROM categories c JOIN categories p ON p.id = c.parentId WHERE c.id = 2")) }
        upgraded("own", listOf(account + "(1, 'Cash', 'CASH', 'IQD', 100, 0, 0, 1, 1, 1, 0, 0, 0)", category(1, null, "Groceries"), category(2, 1, "Snacks and sweets"), category(3, null, "Dining"), category(4, null, "Food"))) { db ->
            assertEquals(listOf("4"), db.read("SELECT parentId FROM categories WHERE id = 2")); assertEquals(listOf("Dining"), db.read("SELECT name FROM categories WHERE id = 3"))
        }
    }

    /** Debts keep what is owed, and what an older version switched off by mistake is on again. What was paused or is over stays off. */
    @Test
    fun loansAndCoinsGetTheirTables() {
        val helper = androidx.room.testing.MigrationTestHelper(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), MizanDatabase::class.java)
        val today = app.mizan.budget.data.Clock.today()
        helper.createDatabase("migration-fourteen", 13).use { old ->
            old.execSQL("INSERT INTO accounts (id, name, type, currency, openingBalance, color, archived, includeInNetWorth, includeInSafeToSpend, includeInStats, sortOrder, pinned, savings) VALUES (1, 'Cash', 'CASH', 'IQD', 100, 0, 0, 1, 1, 1, 0, 0, 0)")
            for (i in 1..3) old.execSQL("INSERT INTO recurring (id, name, type, amount, accountId, frequency, intervalCount, anchor, nextDate, autoPost, subscription, active, note, averaging) VALUES ($i, 'S$i', 'EXPENSE', 9, 1, 'MONTHLY', 1, '2026-01-01', '2027-01-01', 1, 1, 0, '', 0)")
            for ((i, paused, end) in listOf(Triple(1, "NULL", today.plusDays(9)), Triple(2, "'2026-12-01'", today.plusDays(9)), Triple(3, "NULL", today.plusDays(-9)))) old.execSQL("INSERT INTO subscriptions (recurringId, preset, pausedOn, remindDays, endsOn, reminders) VALUES ($i, '', $paused, 0, '$end', '')")
            old.execSQL("INSERT INTO debts (id, name, balance, aprBps, minimum, original) VALUES (1, 'Car', 900, 0, 50, 1000)")
        }
        helper.runMigrationsAndValidate("migration-fourteen", 14, true, *MizanDatabase.MIGRATIONS).use { new ->
            new.query("SELECT active FROM recurring ORDER BY id").use { c -> assertEquals(listOf("1", "0", "0"), buildList { while (c.moveToNext()) add(c.getString(0)) }) }
            new.query("SELECT balance, original, lent, currency FROM debts").use { c -> c.moveToNext(); assertEquals(listOf("900", "1000", "0", ""), List(4, c::getString)) }
            for (t in listOf("debt_payments", "asset_trades", "asset_market", "asset_prices", "asset_watch")) new.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToNext(); assertEquals(0, c.getInt(0)) }
        }
    }

    /** Subcategories nobody could reach are seen again once their category is, shared lists keep their family, and reports get a place to wait. */
    @Test
    fun familiesAndReportsGetTheirPlace() {
        val helper = androidx.room.testing.MigrationTestHelper(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), MizanDatabase::class.java)
        helper.createDatabase("migration-fifteen", 14).use { old ->
            for ((id, parent, hidden) in listOf(Triple(1, "NULL", 1), Triple(2, "1", 0), Triple(3, "NULL", 1), Triple(4, "3", 1)))
                old.execSQL("INSERT INTO categories (id, parentId, name, kind, bucket, icon, color, includeInStats, includeInSafeToSpend, archived, sortOrder, pinned) VALUES ($id, $parent, 'C$id', 'EXPENSE', 'NEEDS', 'food', 0, 1, 1, $hidden, $id, 0)")
        }
        helper.runMigrationsAndValidate("migration-fifteen", 15, true, *MizanDatabase.MIGRATIONS).use { new ->
            new.query("SELECT archived FROM categories ORDER BY id").use { c -> assertEquals(listOf("0", "0", "1", "1"), buildList { while (c.moveToNext()) add(c.getString(0)) }) }
            new.query("SELECT COUNT(*) FROM outbox").use { c -> c.moveToNext(); assertEquals(0, c.getInt(0)) }
        }
    }

    @Test
    fun paymentsGetACurrencyOfTheirOwn() {
        val helper = androidx.room.testing.MigrationTestHelper(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(), MizanDatabase::class.java)
        helper.createDatabase("migration-sixteen", 15).use { old ->
            old.execSQL("PRAGMA foreign_keys = OFF")
            old.execSQL("INSERT INTO entry_links (transactionId, kind, refId, amount) VALUES (7, 'INSTALLMENT', 1, 5000)")
        }
        helper.runMigrationsAndValidate("migration-sixteen", 16, true, OtherCurrencies).use { new ->
            new.query("SELECT amount, currency, rateNanos, rateUnit FROM entry_links").use { c -> c.moveToNext(); assertEquals(listOf("5000", "", null, ""), List(4, c::getString)) }
        }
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
