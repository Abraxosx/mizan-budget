package app.mizan.budget

import android.app.Application
import app.mizan.budget.backup.BackupCrypto
import app.mizan.budget.backup.BackupException
import app.mizan.budget.backup.TableDump
import app.mizan.budget.data.Clock
import app.mizan.budget.data.ChangeLogEntity
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.SuggestionEntity
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Budget
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.Debt
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.QuickShortcut
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.Goal
import app.mizan.core.domain.GoalKind
import app.mizan.core.domain.Invoice
import app.mizan.core.domain.Iou
import app.mizan.core.domain.MileageTrip
import app.mizan.core.domain.PlannedPurchase
import app.mizan.core.domain.Receipt
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.Rule
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.Tag
import app.mizan.core.domain.TxSplit
import app.mizan.core.domain.TxType
import app.mizan.core.math.Allocation
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Fx
import app.mizan.core.math.Recurrence
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BackupTest {
    private val secret = "Salary 1,500,000 د.ع 💰".repeat(500).toByteArray()

    private fun encrypt(plain: ByteArray, password: String): ByteArray {
        val out = ByteArrayOutputStream()
        BackupCrypto.encrypt(out, password.toCharArray(), iterations = 1_000).use { it.write(plain) }
        return out.toByteArray()
    }

    private fun decrypt(file: ByteArray, password: String): ByteArray =
        BackupCrypto.decrypt(ByteArrayInputStream(file), password.toCharArray()).use { it.readBytes() }

    @Test
    fun settingsSurviveABackupWithTheirKinds() = runBlocking {
        val store = SettingsStore(androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>())
        store.clear()
        // Small whole numbers look the same in the file, whether the app keeps them as a short or a long number.
        store.update { it.copy(streetOn = true, streetUsed = true, street = 1_686_000_000_000, streetAt = 5, streetBefore = 0, generatorAmps = 5_000, generatorPrice = 12, runwayMonths = 9, quietStart = 21, homeCards = it.homeCards.reversed(), hideBalances = true, template = "MINIMAL") }
        val before = store.now()
        store.update { it.copy(accountEmail = "ali@example.com", accountReady = true, lastAccountBackupAt = 9) }
        val file = store.portable()
        assertFalse("ali@example.com" in file || "account_ready" in file)
        store.clear()
        store.restorePortable(file)
        val after = store.now()
        assertEquals(before.copy(onboarded = after.onboarded), after)
        // A damaged value is skipped instead of stopping the app at every start.
        store.restorePortable("""{"street": "many", "hide": 3, "runway": 7, "unknown": 1}""")
        assertEquals(1_686_000_000_000, store.now().street)
        assertEquals(7, store.now().runwayMonths)
        store.clear()
    }

    @Test
    fun theNewestPhotosGoFirstAndADamagedOneDoesNotStopABackup() = runBlocking {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val folder = java.io.File(context.filesDir, "receipts")
        folder.deleteRecursively()
        val vault = app.mizan.budget.data.ReceiptVault(context, object : app.mizan.budget.security.Sealer {
            override fun encrypt(plain: ByteArray) = plain
            override fun decrypt(sealed: ByteArray) = if (sealed.first() == 9.toByte()) throw IOException("damaged") else sealed
        })
        val db = inMemoryDatabase()
        val settings = SettingsStore(context)
        val backup = app.mizan.budget.backup.BackupManager(context, db, vault, settings, NoSeal)
        for (i in 1..5) { vault.restore("photo-$i.jpg", ByteArray(1_000) { if (i == 4) 9 else i.toByte() }); java.io.File(folder, "photo-$i.jpg").setLastModified(i * 1_000_000L) }

        suspend fun restored(photoBytes: Long): List<String> = backup.packed("password", photoBytes) { file ->
            folder.deleteRecursively()
            file.inputStream().use { backup.restore(it, "password") }
            vault.names().sorted()
        }
        assertEquals(listOf("photo-1.jpg", "photo-2.jpg", "photo-3.jpg", "photo-5.jpg"), restored(Long.MAX_VALUE))
        for (i in 1..5) java.io.File(folder, "photo-$i.jpg").setLastModified(i * 1_000_000L)
        assertEquals(listOf("photo-3.jpg", "photo-5.jpg"), restored(2_500))
        assertEquals(emptyList(), restored(0))
        assertEquals(emptyList(), context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("upload-") })
        db.close()
        settings.clear()
    }

    @Test
    fun theRightPasswordOpensABackup() {
        val file = encrypt(secret, "correct horse")
        assertContentEquals(secret, decrypt(file, "correct horse"))
        assertFalse(String(file, Charsets.ISO_8859_1).contains("Salary"))
    }

    @Test
    fun theSameBackupNeverLooksTheSameTwice() = assertFalse(encrypt(secret, "a").contentEquals(encrypt(secret, "a")))

    @Test
    fun aWrongPasswordFails() {
        val file = encrypt(secret, "correct horse")
        assertFailsWith<IOException> { decrypt(file, "correct horsf") }
    }

    @Test
    fun aSingleChangedByteFails() {
        val file = encrypt(secret, "pass")
        // One byte of the salt, one in the middle and the last one.
        for (at in listOf(20, file.size / 2, file.size - 1)) {
            val damaged = file.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertFailsWith<IOException>("byte $at") { decrypt(damaged, "pass") }
        }
        assertFailsWith<IOException> { decrypt(file.copyOf(file.size - 5), "pass") }
    }

    @Test
    fun otherFilesAreRecognised() {
        for (content in listOf("", "PK", "%PDF-1.7 this is some other document entirely", "MIZANBAK")) {
            val e = assertFailsWith<BackupException>(content) { decrypt(content.toByteArray(), "pass") }
            assertEquals(BackupCrypto.NOT_A_BACKUP, e.key)
        }
    }

    @Test
    fun everyTableSurvivesARoundTrip() {
        val source = inMemoryDatabase()
        val copy = inMemoryDatabase()
        try {
            runBlocking { fill(source) }
            val from = TableDump(source.openHelper.writableDatabase)
            val to = TableDump(copy.openHelper.writableDatabase)
            fun dump(d: TableDump, table: String) = ByteArrayOutputStream().also { d.write(table, it) }.toByteArray()

            for (table in MizanDatabase.TABLES) {
                val rows = to.read(table, ByteArrayInputStream(dump(from, table)))
                assertTrue(rows > 0, "The test ledger has no rows in $table")
                assertEquals(dump(from, table).decodeToString(), dump(to, table).decodeToString())
            }
            runBlocking {
                val entries = copy.ledger().allRaw()
                assertEquals(source.ledger().allRaw(), entries)
                assertEquals(source.ledger().allSplits(), copy.ledger().allSplits())
                val dinner = entries.first { it.payee == "مطعم بغداد 🍽️" }
                assertEquals("عشاء \"العائلة\"\nوالأصدقاء", dinner.note)
                assertNull(dinner.fingerprint)
                assertNull(dinner.deletedAt)
            }
        } finally {
            source.close()
            copy.close()
        }
    }

    private suspend fun fill(db: MizanDatabase) {
        val day = CalendarDate.of(2026, 12, 20)
        val fx = RoomFxRepository(db) { day }
        val ledger = RoomLedgerRepository(db, fx, flowOf("IQD")) { 1_000 }
        val planning = RoomPlanningRepository(db, ledger, fx)

        fx.setManual("USD", "IQD", 1_310 * Fx.SCALE, day)
        val cash = ledger.saveAccount(Account(name = "نقد 💵", type = AccountType.CASH, currency = "IQD", openingBalance = -5))
        val dollars = ledger.saveAccount(Account(name = "Dollars", type = AccountType.BANK, currency = "USD", cardTail = "0042"))
        val food = ledger.saveCategory(Category(name = "طعام", kind = CategoryKind.EXPENSE))
        val sweets = ledger.saveCategory(Category(parentId = food, name = "Sweets 🍰", kind = CategoryKind.EXPENSE))
        val tag = ledger.saveTag(Tag(name = "عائلة"))

        val dinner = EntryDraft(
            type = TxType.EXPENSE, accountId = cash, amount = 48_000, date = day, utcMillis = 1_766_000_000_000, payee = "مطعم بغداد 🍽️", note = "عشاء \"العائلة\"\nوالأصدقاء",
            tagIds = listOf(tag), splits = listOf(TxSplit(categoryId = food, amount = 40_000), TxSplit(categoryId = null, amount = 8_000, note = "حصة", excluded = true)),
        )
        val id = ledger.save(dinner)
        ledger.save(dinner.copy(id = id, amount = 50_000, splits = listOf(TxSplit(categoryId = sweets, amount = 42_000), TxSplit(categoryId = null, amount = 8_000, excluded = true))))
        ledger.save(EntryDraft(type = TxType.TRANSFER, accountId = dollars, toAccountId = cash, amount = 10_00, date = day, utcMillis = 5, fingerprint = "row-1"))
        planning.saveReceipt(Receipt(transactionId = id, fileName = "a.jpg", createdAt = 7, warrantyUntil = day))
        planning.saveReceipt(Receipt(transactionId = null, fileName = "b.webp", createdAt = 8, page = 2, outingId = 1))

        val budget = planning.saveBudget(Budget(name = "طعام", categoryIds = listOf(food, sweets), limit = 300_000, startDate = day))
        val goal = planning.saveGoal(Goal(name = "Trip ✈️", kind = GoalKind.SAVINGS, target = 2_000_000))
        planning.moveBudgetToGoal(budget, goal, 10_000, day)
        planning.saveDebt(Debt(name = "Car", balance = 4_000_000, aprBps = 1_250, minimum = 200_000))
        planning.saveRecurring(RecurringItem(name = "Internet", type = TxType.EXPENSE, amount = 45_000, accountId = cash, recurrence = Recurrence(Frequency.MONTHLY, 1, day), nextDate = day))
        db.planning().insertChanges(listOf(ChangeLogEntity(batch = "a", atUtcMillis = 9, title = "قهوة", field = "Note", oldValue = "", newValue = "x")))
        planning.saveShortcut(QuickShortcut(name = "قهوة ☕", type = TxType.EXPENSE, amount = null, accountId = null, categoryId = food))
        planning.saveIou(Iou(person = "سارة", amount = -3_000, currency = "IQD", date = day))
        planning.saveRule(Rule(name = "Restaurants", payeeContains = "مطعم", setCategoryId = food))
        planning.saveTrip(MileageTrip(date = day, meters = 12_400, purpose = "Client", ratePerKm = 250))
        planning.saveInvoice(Invoice(number = "7", client = "Studio", amount = 900_00, currency = "USD", issued = day, due = day.plusDays(30)))
        planning.savePlanned(PlannedPurchase(name = "Headphones 🎧", amount = 150_000, createdAt = 1, decideAt = 2))
        planning.saveImportMapping("date;amount", "Bank", "{\"date\":0}")
        planning.addSuggestion(
            SuggestionEntity(type = TxType.EXPENSE, amount = 9_000, currency = "IQD", payee = "", categoryHint = null, accountHint = "0042", date = day, utcMillis = 9, dedupeKey = "x"),
        )

        val family = app.mizan.budget.data.FamilyRepository(db)
        val shopping = app.mizan.budget.data.RoomShoppingRepository(db, ledger) { family }
        family.create("بيتنا", "ماما", "IQD")
        val me = db.modules().firstGroup()!!.myId
        family.add(FamilyOp.ENTRY, mapOf("kind" to "EXPENSE", "amount" to "9000", "date" to Clock.today().toString(), "category" to "طعام", "paidBy" to me))
        family.add(FamilyOp.CONTRIBUTION, mapOf("amount" to "50", "date" to "2026-12-01"))
        family.add(FamilyOp.BUDGET, mapOf("name" to "طعام", "category" to "", "limit" to "10000", "warn" to "8000"))
        family.add(FamilyOp.GOAL, mapOf("name" to "رحلة", "target" to "10000"))
        shopping.saveItem(ShoppingItem(listId = shopping.saveList(ShoppingList(name = "بازار 🧺", categoryId = food)), name = "خبز", quantity = 1_500, price = 250))
        val together = app.mizan.budget.data.RoomTogetherRepository(db, ledger, fx, kotlinx.coroutines.flow.flowOf("IQD"))
        together.saveInstallment(app.mizan.core.domain.Installment(name = "هاتف 📱", total = 960_000, count = 12, paid = 3, every = Recurrence(Frequency.MONTHLY, 1, day), accountId = cash, note = "قسط \"المحل\""))
        together.saveCircle(app.mizan.core.domain.SavingsCircle(name = "جمعية", share = 100_000, members = 10, turn = 4, paid = 2, every = Recurrence(Frequency.MONTHLY, 1, day), accountId = cash))
        together.saveOuting(app.mizan.core.domain.Outing(name = "عشاء 🍽️", date = day, currency = "IQD", people = listOf("أنا", "سارة").map { app.mizan.core.domain.OutingPerson(it) }, items = listOf(app.mizan.core.math.BillItem("كباب", 2, 8_000, setOf(0, 1))), service = 1_000, createdAt = 4))
        val wealth = app.mizan.budget.data.RoomWealthRepository(db, ledger)
        wealth.save(app.mizan.core.domain.Holding(accountId = dollars, kind = app.mizan.core.domain.AssetKind.GOLD, symbol = "XAU", name = "خاتم 💍", quantity = 500_000_000, cost = null, karat = 21))
        wealth.saveDays(listOf(app.mizan.budget.data.AssetDayEntity(dollars, day, 77)))
        val trip = wealth.saveGroup(app.mizan.core.domain.SplitGroup(name = "أربيل", currency = "IQD", members = listOf("أنا", "سارة \"س\"")))
        wealth.saveCost(app.mizan.core.domain.SplitCost(groupId = trip, title = "وقود", amount = 9_000, paidBy = 1, shares = listOf(1, 2), date = day), 2)
        wealth.saveCard(app.mizan.budget.data.LoyaltyCardEntity(name = "Carrefour", code = "4006381333931", format = "EAN_13", color = -5, note = "", createdAt = 0))
        db.wealth().insertGiftUse(app.mizan.budget.data.GiftUseEntity(cardId = 1, amount = 500, date = day, note = "قهوة"))
        db.together().insertPayments(listOf(app.mizan.budget.data.OutingPaymentEntity(outingId = 1, fromPlace = 1, toPlace = 0, amount = 700, date = day, entry = null, uid = "p1")))
        val tv = db.planning().recurring().first().first().id
        planning.saveSubscription(RecurringItem(id = 0, name = "شاهد", type = TxType.EXPENSE, amount = 9_000, accountId = cash, recurrence = Recurrence(Frequency.MONTHLY, 1, day), nextDate = day), app.mizan.core.domain.SubscriptionInfo(tv, "shahid", trialEnds = day))
        planning.keepReceipt(app.mizan.budget.data.ReceiptTextEntity(transactionId = null, merchant = "متجر", date = day, amount = null, currency = "IQD", note = "", text = "HDMI\nكيبل", warrantyUntil = day, createdAt = 3), listOf("c.jpg"))
        db.documents().upsert(app.mizan.budget.data.IdItemEntity(kind = "PASSPORT", expires = day, sealed = "id1:abc", front = null, back = null, remind = true, createdAt = 1, updatedAt = 2))
        db.sharing().upsertSpace(app.mizan.budget.data.SharedSpaceEntity("s1", "outing", 1, "u1", true, "{}", 4, 5, "OPEN", 6))
        val entry = db.ledger().allRaw().first().id
        db.links().link(app.mizan.budget.data.EntryLinkEntity(entry, "INSTALLMENT", 1, 5))
        db.links().attach(app.mizan.budget.data.AttachmentEntity(kind = "ENTRY", refId = entry, name = "عقد.pdf", mime = "application/pdf", file = "a.pdf", bytes = 9, createdAt = 1))
        db.links().learnWord(app.mizan.budget.data.OcrWordEntity("Carrefoor", "Carrefour", 1))
        db.links().addStep(app.mizan.budget.data.UndoStepEntity(atUtcMillis = 1, title = "Entry added", detail = "x", payload = "[]"))
        db.sharing().upsertValues(listOf(app.mizan.budget.data.SharedValueEntity("s1", "p/u1", "علي", 7, "m", false)))
        db.looks().save(app.mizan.budget.data.CustomThemeEntity("own_1", "ليلي \"أنا\"", app.mizan.core.theme.ThemeCode.write(app.mizan.core.theme.Themes.blank(true).copy(name = "ليلي")), 1, 2))
        db.looks().save(app.mizan.budget.data.ItemStyleEntity("ACCOUNT", cash, app.mizan.core.theme.ItemStyle(second = -5).write()))
        app.mizan.budget.data.RoomBucketRepository(db).save(listOf(Allocation(food, day, 300_000, -5, true)))
        db.planning().upsertDebtPayment(app.mizan.budget.data.DebtPaymentEntity(debtId = 1, amount = 50_000, date = day, due = true))
        val gold = app.mizan.core.domain.AssetKind.GOLD
        db.wealth().upsertTrade(app.mizan.budget.data.AssetTradeEntity(accountId = dollars, kind = gold, symbol = "XAU", name = "خاتم 💍", side = app.mizan.core.domain.TradeSide.SELL, quantity = 5, amount = 7, currency = "USD", realized = -2, date = day, note = "بيع \"أ\"", transactionId = null, createdAt = 3))
        db.wealth().upsertMarket(listOf(app.mizan.budget.data.AssetMarketEntity(gold, "XAU", 1, "USD", 2, 3, 4, 5, 6, 7, 8, 9)))
        db.wealth().upsertPrices(listOf(app.mizan.budget.data.AssetPriceEntity(gold, "XAU", day, 11, "USD")))
        db.wealth().upsertWatch(app.mizan.budget.data.AssetWatchEntity(gold, "XAU", "ذهب", 100, null, "", 4))
        db.outbox().put(app.mizan.budget.data.OutboxEntity("r-1", "bug", "{\"named\":false,\"body\":{}}", 5))
    }
}
