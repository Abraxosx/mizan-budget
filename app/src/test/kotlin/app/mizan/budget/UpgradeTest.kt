package app.mizan.budget

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import app.mizan.budget.account.AccountHttp
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.LooksRepository
import app.mizan.budget.data.LoyaltyCardEntity
import app.mizan.budget.data.ThemeMode
import app.mizan.budget.ui.tokensFor
import app.mizan.core.theme.Appearance
import app.mizan.core.theme.NavStyle
import app.mizan.core.theme.ThemeCode
import app.mizan.core.theme.Themes
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.PaydayRepository
import app.mizan.budget.data.ReceiptTextEntity
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomPlanningRepository
import app.mizan.budget.data.RoomTogetherRepository
import app.mizan.budget.data.RoomWealthRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.ShareRepository
import app.mizan.budget.backup.Merger
import app.mizan.budget.platform.Reminders
import app.mizan.budget.platform.SecureHttp
import app.mizan.budget.ui.Formatter
import app.mizan.budget.ui.Strings
import app.mizan.budget.vault.IdDocument
import app.mizan.budget.vault.IdKind
import app.mizan.budget.vault.IdVault
import app.mizan.budget.vault.LockedPdf
import app.mizan.budget.vault.VaultKeys
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.Category
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Installment
import app.mizan.core.domain.Outing
import app.mizan.core.domain.OutingPayment
import app.mizan.core.domain.OutingPerson
import app.mizan.core.domain.PaydayStep
import app.mizan.core.domain.RecurringItem
import app.mizan.core.domain.SharedGroup
import app.mizan.core.domain.SharedOuting
import app.mizan.core.domain.SplitCost
import app.mizan.core.domain.SplitGroup
import app.mizan.core.domain.SubscriptionInfo
import app.mizan.core.domain.TxStatus
import app.mizan.core.domain.TxType
import app.mizan.core.math.BillItem
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Frequency
import app.mizan.core.math.Recurrence
import app.mizan.budget.data.RoomFxRepository
import app.mizan.core.domain.SplitMath
import app.mizan.core.domain.Payday
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Shared bills on several phones, documents, cards, receipts and payday. The shared ones also run against a real server in the job "account". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpgradeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val realUrl = System.getenv("ACCOUNT_TEST_URL").orEmpty()
    private val real = realUrl.isNotEmpty()
    private val fake = FakeFamilyServer()
    private val address = if (real) realUrl + "|" + System.getenv("ACCOUNT_TEST_KEY") else "https://fake.example|public-key-of-the-project"
    private val today = Clock.today()
    private lateinit var app: KoinApplication
    private lateinit var db: MizanDatabase
    private val open = ArrayList<MizanDatabase>()

    @Before fun start() = runBlocking {
        if (!WorkManager.isInitialized()) WorkManager.initialize(testContext(), Configuration.Builder().build())
        db = inMemoryDatabase()
        app = koinApplication { androidContext(testContext()); modules(appModule, module { single { db } }) }
        app.koin.get<SettingsStore>().run { clear(); update { it.copy(onboarded = true, language = "en") } }
    }
    @After fun stop() { app.koin.get<CoroutineScope>().cancel(); app.close(); db.close(); open.forEach { it.close() } }

    private inner class Phone {
        val db = inMemoryDatabase().also(open::add)
        val ledger = RoomLedgerRepository(db, RoomFxRepository(db) { Clock.today() }, kotlinx.coroutines.flow.flowOf("IQD"))
        val together = RoomTogetherRepository(db, ledger); val wealth = RoomWealthRepository(db, ledger)
        var offline = false
        val share = ShareRepository(db, together, wealth, AccountHttp { m, u, h, b -> if (offline) throw java.io.IOException("no network"); if (real) plain(m, u, h, b) else fake.send(m, u, h, b) }, { address })
        suspend fun bill() = together.outings.first().single()
        suspend fun sync() = share.sync(share.spaces.first().single().id)
    }
    private fun plain(method: String, url: String, headers: Map<String, String>, body: ByteArray?): ByteArray = (URL(url).openConnection() as HttpURLConnection).run {
        requestMethod = method; headers.forEach { (k, v) -> setRequestProperty(k, v) }
        if (body != null) { doOutput = true; outputStream.use { it.write(body) } }
        if (responseCode !in 200..299) throw SecureHttp.HttpException(responseCode, errorStream?.readBytes()?.decodeToString().orEmpty())
        inputStream.use { it.readBytes() }
    }

    private suspend fun Phone.dinner() = together.saveOuting(Outing(name = "Dinner", date = today, currency = "IQD", people = listOf("Ali", "Omar", "Sara").map { OutingPerson(it) }, items = listOf(BillItem("Kebab", 2, 12_000, emptySet()), BillItem("Salad", 1, 5_000, emptySet())), service = 2_900))

    @Test
    fun aWholeTableClaimsItsDishesAtTheSameTime() = runBlocking<Unit> {
        val ali = Phone(); val omar = Phone(); val sara = Phone()
        val id = ali.dinner()
        val code = ali.share.invite(SharedOuting.KIND, id).text
        // One code for everybody. Each one says who they are.
        for ((p, name) in listOf(omar to "Omar", sara to "Sara")) {
            val (space, seats) = p.share.join("Join us\n$code\nthanks")
            assertTrue(seats.any { it.name == name }, "$seats")
            val route = p.share.sit(space, seats.first { it.name == name }.uid, "")
            assertTrue(route.startsWith("outing/"))
            assertEquals(name, p.bill().people[0].name)
        }
        assertEquals(29_000 + 2_900, omar.bill().bill.total)
        // All three tap before anybody syncs: nothing may get lost.
        suspend fun Phone.take(item: String) { val b = bill(); share.save(b, b.toggle(b.items.indexOfFirst { it.name == item }, 0)) }
        omar.take("Kebab"); sara.take("Kebab"); sara.take("Salad"); ali.take("Salad")
        repeat(2) { for (p in listOf(omar, sara, ali)) p.sync() }
        for (p in listOf(ali, omar, sara)) {
            val b = p.bill()
            fun who(n: String) = b.items.first { it.name == n }.eaters.map { b.people[it].name }.toSet()
            assertEquals(setOf("Omar", "Sara"), who("Kebab")); assertEquals(setOf("Ali", "Sara"), who("Salad"))
            assertEquals(mapOf("Ali" to 2_750L, "Omar" to 13_200L, "Sara" to 15_950L), b.people.indices.associate { b.people[it].name to b.bill.shares[it].total })
        }
        // Sara pays, and it is settled on every phone. The wallet entry stays on her own.
        val s = sara.bill(); val to = s.people.indexOfFirst { it.name == "Ali" }
        sara.together.pay(s, OutingPayment(0, to, 15_950, today), Clock.now())
        sara.sync(); ali.sync()
        assertEquals(13_200, ali.bill().toMe)
        if (!real) for (word in listOf("Kebab", "Sara", "Dinner", "15950")) assertFalse(word in fake.seen, "$word reached the server")
    }

    @Test
    fun whoIsNotOnTheListAddsThemselfAndTheRemovedStayReadable() = runBlocking<Unit> {
        val ali = Phone(); val guest = Phone()
        val code = ali.share.invite(SharedOuting.KIND, ali.dinner()).text
        val (space, _) = guest.share.join(code); guest.share.sit(space, null, "Hama")
        guest.sync(); ali.sync()
        assertEquals(listOf("Ali", "Omar", "Sara", "Hama"), ali.bill().people.map { it.name })
        // Offline changes wait and go out later.
        ali.offline = true
        ali.bill().let { b -> ali.share.save(b, b.copy(tip = 1_000)) }
        assertTrue(ali.share.spaces.first().single().waiting > 0)
        ali.offline = false; ali.sync(); guest.sync()
        assertEquals(1_000, guest.bill().tip)
        ali.share.stop(ali.share.spaces.first().single().id)
        assertEquals(null, ali.bill().spaceId); assertEquals(4, ali.bill().people.size)
    }

    @Test
    fun aGroupTravelsWithItsCosts() = runBlocking<Unit> {
        val ali = Phone(); val omar = Phone()
        val id = ali.wealth.saveGroup(SplitGroup(name = "Flat", currency = "IQD", members = listOf("Ali", "Omar"), ratios = listOf(2, 1), cap = 900_000))
        ali.wealth.saveCost(SplitCost(groupId = id, title = "Rent", amount = 600_000, paidBy = 0, shares = listOf(2, 1), date = today), 2)
        val (space, seats) = omar.share.join(ali.share.invite(SharedGroup.KIND, id).text)
        omar.share.sit(space, seats.single { it.name == "Omar" }.uid, "")
        val g = omar.wealth.groups().first().single()
        assertEquals(listOf("Omar", "Ali"), g.members); assertEquals(listOf(1L, 2L), g.ratios); assertEquals(900_000, g.cap)
        omar.wealth.saveCost(SplitCost(groupId = g.id, title = "Internet", amount = 45_000, paidBy = 0, shares = g.usual, date = today), 2)
        omar.sync(); ali.sync()
        val costs = ali.wealth.costs().first()
        assertEquals(setOf("Rent", "Internet"), costs.map { it.title }.toSet())
        assertEquals(listOf(170_000L, -170_000L), SplitMath.balances(2, costs))
    }

    // ---- receipts

    private suspend fun cash(): Long = app.koin.get<RoomLedgerRepository>().saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "IQD", openingBalance = 1_000_000))
    /** The figures follow a write a moment later, so this waits until they stand still. */
    private suspend fun state(): FinanceState { var last = app.koin.get<FinanceStore>().current(); var calm = 0; while (calm < 8) { kotlinx.coroutines.delay(60); val now = app.koin.get<FinanceStore>().current(); if (now === last) calm++ else { last = now; calm = 0 } }; return last }

    @Test
    fun aKeptReceiptChangesNoBalance() = runBlocking<Unit> {
        val planning = app.koin.get<RoomPlanningRepository>(); cash()
        val before = state().context.netWorth
        val x = ReceiptTextEntity(transactionId = null, merchant = "Tech House", date = today, amount = 25_000, currency = "IQD", note = "", text = "HDMI cable 25,000", warrantyUntil = today.plusDays(20), createdAt = Clock.now())
        val id = planning.keepReceipt(x, listOf("a.jpg", "b.jpg"))
        assertEquals(before, state().context.netWorth); assertEquals(0, state().transactions.size)
        assertEquals(listOf(id, id), planning.receipts(null).first().map { it.textId })
        val f = Formatter(Strings.load(testContext(), "en"), state().settings)
        assertEquals(listOf("w$id"), Reminders.find(state(), emptyList(), planning.receiptTexts().first(), emptyList(), emptyList(), emptyList(), today, f).map { it.key })
        val kept = planning.receiptTexts().first().single()
        val pages = planning.dropKept(kept); assertEquals(0, planning.receipts(null).first().size)
        planning.restoreKept(kept, pages); assertEquals(2, planning.receipts(null).first().size)
    }

    // ---- documents and cards

    @Test
    fun documentsAreUnreadableWithoutTheirKey() = runBlocking<Unit> {
        listOf("vault.keys").forEach { File(context.noBackupFilesDir, it).delete() }
        val photos = ReceiptVault(context, NoSeal); val vault = IdVault(db, photos, VaultKeys(context, NoSeal))
        val face = vault.keep(Bitmap.createBitmap(80, 50, Bitmap.Config.ARGB_8888))
        val id = vault.save(IdDocument(kind = IdKind.PASSPORT, name = "Ali Kareem", number = "A1234567", authority = "Baghdad", expires = today.plusDays(25), front = face))
        val row = db.documents().now().single()
        for (word in listOf("Ali", "A1234567", "Baghdad")) assertFalse(word in row.toString(), word)
        // Even with the lock of the phone open, the picture is locked with the key of the vault.
        assertFalse(photos.read(face).decodeToString().contains("JFIF"))
        vault.documents().first().single().let { assertEquals("A1234567" to "Ali Kareem", it.number to it.name) }
        assertEquals(80, vault.picture(face)!!.width)
        assertEquals(listOf(Triple(id, IdKind.PASSPORT, today.plusDays(25))), vault.ending())
        val key = File(context.noBackupFilesDir, "vault.keys").readBytes()
        File(context.noBackupFilesDir, "vault.keys").delete()
        val stranger = IdVault(db, photos, VaultKeys(context, NoSeal))
        stranger.documents().first().single().let { assertEquals("", it.number); assertEquals(IdVault.UNREADABLE, it.notes); assertFailsWith<LedgerException> { stranger.save(it) } }
        assertEquals(null, stranger.picture(face))
        VaultKeys(context, NoSeal).add(key.decodeToString())
        assertEquals("A1234567", IdVault(db, photos, VaultKeys(context, NoSeal)).documents().first().single().number)
        assertEquals(listOf(null, 180, 90, 30, 7, 7, null), listOf(181, 180, 90, 25, 7, 0, -1).map { IdVault.reminder(today.plusDays(it), today) })
    }

    @Test
    fun theTravelPackShowsNothingWithoutItsPassword() {
        val jpeg = byteArrayOf(-1, -40, -1, -32) + "JFIF secret picture".toByteArray()
        val a = LockedPdf.write(listOf(LockedPdf.Page(jpeg, 80, 50)), "correct horse").toString(Charsets.ISO_8859_1)
        assertTrue(a.startsWith("%PDF-2.0") && "/AESV3" in a && a.trimEnd().endsWith("%%EOF"))
        assertFalse("secret picture" in a || "correct horse" in a)
    }

    @Test
    fun aGiftCardEmptiesAndIsPutAway() = runBlocking<Unit> {
        val wealth = app.koin.get<RoomWealthRepository>()
        val id = wealth.saveCard(LoyaltyCardEntity(name = "Carrefour", code = "123", format = "CODE_128", color = 0, note = "", createdAt = 0, gift = true, balance = 50_000, currency = "IQD"))
        suspend fun card() = wealth.cards().first().single()
        wealth.spendGift(id, 20_000, "", today); assertEquals(30_000L to false, card().balance to card().archived)
        assertFailsWith<LedgerException> { wealth.spendGift(id, 30_001, "", today) }
        val last = wealth.spendGift(id, 30_000, "", today); assertEquals(0L to true, card().balance to card().archived)
        wealth.unspendGift(id, last); assertEquals(30_000L to false, card().balance to card().archived); assertEquals(1, wealth.giftUses().first().size)
    }

    // ---- subscriptions and payday

    @Test
    fun subscriptionsPauseRememberPricesAndWarn() = runBlocking<Unit> {
        val planning = app.koin.get<RoomPlanningRepository>(); val a = cash()
        val r = RecurringItem(name = "Netflix", type = TxType.EXPENSE, amount = 10_000, accountId = a, recurrence = Recurrence(Frequency.MONTHLY, 1, today.plusDays(1)), nextDate = today.plusDays(1))
        val id = planning.saveSubscription(r, SubscriptionInfo(0, "netflix", trialEnds = today.plusDays(1)))
        fun occasions(s: FinanceState) = Reminders.find(s, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), today, Formatter(Strings.load(testContext(), "en"), s.settings)).map { it.key.take(1) }
        assertEquals(listOf("t"), occasions(state())); assertTrue(state().dueSoon.single().trial)
        planning.saveSubscription(state().context.recurring.single { it.id == id }.copy(amount = 13_000), SubscriptionInfo(id, "netflix"))
        state().let { s -> assertEquals(3_000L, s.hikes.getValue(id).bps); assertEquals(listOf("s", "h"), occasions(s)) }
        planning.pause(id, true, today)
        state().let { s -> assertEquals(emptyList(), s.dueSoon); assertEquals(today, s.subscriptions.getValue(id).pausedOn); assertEquals(2, s.prices.getValue(id).size) }
        planning.pause(id, false, today); assertEquals(1, state().dueSoon.size)
    }

    @Test
    fun paydayDoesAllOfItAndTakesAllOfItBack() = runBlocking<Unit> {
        val planning = app.koin.get<RoomPlanningRepository>(); val ledger = app.koin.get<RoomLedgerRepository>(); val a = cash()
        val salary = ledger.saveCategory(Category(name = "Salary", kind = CategoryKind.INCOME, icon = "work"))
        ledger.save(EntryDraft(type = TxType.INCOME, accountId = a, amount = 1_500_000, date = today.plusMonths(-1), utcMillis = Clock.now(), categoryId = salary, payee = "Work"))
        val rent = planning.saveRecurring(RecurringItem(name = "Rent", type = TxType.EXPENSE, amount = 400_000, accountId = a, recurrence = Recurrence(Frequency.MONTHLY, 1, today), nextDate = today))
        app.koin.get<RoomTogetherRepository>().saveInstallment(Installment(name = "Phone", total = 1_200_000, count = 12, paid = 0, every = Recurrence(Frequency.MONTHLY, 1, today), accountId = a))
        val before = state(); val plan = before.payday()
        assertEquals(1_500_000, plan.amount); assertEquals(listOf("Rent", "Phone"), plan.steps.map { it.name })
        assertTrue(Payday.due(before.transactions, before.categories, 0, before.context.period, today))
        val run = app.koin.get<PaydayRepository>()
        val steps = plan.steps + PaydayStep("savings", "Savings", 150_000, a, PaydayStep.Kind.SAVINGS)
        val d = run.run(EntryDraft(type = TxType.INCOME, accountId = a, amount = 1_500_000, date = today, utcMillis = Clock.now(), categoryId = salary), steps, "Savings", before, today, Clock.now())
        val after = state()
        assertEquals(before.context.netWorth + 1_500_000 - 400_000 - 100_000, after.context.netWorth)
        assertEquals(150_000, after.balances.single { it.account.savings }.current); assertEquals(1, after.installments.single().paid)
        assertTrue(after.context.recurring.single { it.id == rent }.nextDate > today)
        run.undo(d)
        val back = state()
        assertEquals(before.context.netWorth, back.context.netWorth); assertEquals(0, back.installments.single().paid); assertEquals(today, back.context.recurring.single { it.id == rent }.nextDate)
    }

    /** A bill whose day has come waits for a yes. The sheet of payday is one. */
    @Test
    fun paydayConfirmsWhatIsWaiting() = runBlocking<Unit> {
        val ledger = app.koin.get<RoomLedgerRepository>(); val planning = app.koin.get<RoomPlanningRepository>(); val a = cash()
        val rent = planning.saveRecurring(RecurringItem(name = "Rent", type = TxType.EXPENSE, amount = 400_000, accountId = a, recurrence = Recurrence(Frequency.MONTHLY, 1, today), nextDate = today.plusMonths(2)))
        val id = ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = a, amount = 400_000, date = today, utcMillis = Clock.now(), status = TxStatus.PENDING, recurringId = rent))
        val before = state(); val steps = before.payday(1_500_000).steps
        assertEquals(listOf("p$id"), steps.map { it.key }); assertEquals(listOf("Rent"), before.dueSoon.map { it.name })
        val run = app.koin.get<PaydayRepository>(); val d = run.run(null, steps, "Savings", before, today, Clock.now())
        assertEquals(TxStatus.CLEARED, state().transactions.single { it.id == id }.status); assertTrue(state().dueSoon.isEmpty())
        run.undo(d); assertEquals(TxStatus.PENDING, state().transactions.single { it.id == id }.status)
    }

    // ---- looks

    @Test
    fun aThemeOfOnesOwnIsKeptUsedSharedAndDeleted() = runBlocking<Unit> {
        val looks = app.koin.get<LooksRepository>(); val settings = app.koin.get<SettingsStore>()
        val made = Themes.of("velvet_sunset")!!.copy(id = "", name = " Mine ", radius = 28)
        val id = looks.save(made)
        val kept = looks.themes.first().single(); assertEquals("Mine", kept.name); assertEquals(28, kept.radius); assertEquals(made.hero, kept.hero)
        looks.change { it.copy(dark = id, timed = id) }
        assertEquals(setOf(id), settings.now().ownThemes.keys)
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        settings.update { it.copy(theme = ThemeMode.DARK) }
        assertEquals(id, tokensFor(context, settings.now(), systemDark = false, timed = false).id)
        // A change is seen at once, also in the copy for the first frame.
        looks.save(kept.copy(radius = 8)); assertEquals(8, tokensFor(context, settings.now(), false, false).radius)
        val copy = looks.read("Look: " + ThemeCode.write(kept)); assertEquals("Mine", copy.name); assertTrue(copy.id.isEmpty())
        assertFailsWith<LedgerException> { looks.read("hello") }
        val undo = looks.delete(id); assertEquals(Themes.DARK, settings.now().look.dark); assertTrue(settings.now().ownThemes.isEmpty()); assertTrue(looks.themes.first().isEmpty())
        undo(); assertEquals(id, settings.now().look.dark); assertEquals(id, looks.themes.first().single().id)
        looks.delete(id)
    }

    /** What the first frame shows travels with the settings of a copy, and damaged values never stop the app. */
    @Test
    fun theLookTravelsWithTheSettings() = runBlocking<Unit> {
        val settings = app.koin.get<SettingsStore>(); val looks = app.koin.get<LooksRepository>()
        val id = looks.save(Themes.blank(true).copy(name = "Night"))
        looks.change { it.copy(dark = id, radius = 8, font = "dm", gradients = 40, nav = NavStyle.PILL) }
        val before = settings.now(); val text = settings.portable()
        settings.update { it.copy(look = Appearance(), ownThemes = emptyMap()) }
        settings.restorePortable(text); assertEquals(before.look, settings.now().look); assertEquals(before.ownThemes, settings.now().ownThemes)
        settings.restorePortable(org.json.JSONObject().put("look", "radius=999;font=comic;nav=X").put("own_themes", "a\tb\nrubbish").toString())
        assertEquals(Appearance(), settings.now().look)
        looks.delete(id); settings.update { it.copy(ownThemes = emptyMap()) }
    }

    // ---- joining two ledgers

    /** A new table with a link that the merger does not know would point at the wrong rows after a login. */
    @Test
    fun theMergerKnowsEveryLinkOfTheSchema() {
        val newest = File("schemas/app.mizan.budget.data.MizanDatabase").listFiles()!!.maxBy { it.nameWithoutExtension.toInt() }
        val tables = JSONObject(newest.readText()).getJSONObject("database").getJSONArray("entities")
        for (i in 0 until tables.length()) {
            val t = tables.getJSONObject(i); val keys = t.optJSONArray("foreignKeys") ?: continue
            for (k in 0 until keys.length()) {
                val x = keys.getJSONObject(k); val column = x.getJSONArray("columns").getString(0); val name = t.getString("tableName")
                if (name.startsWith("family_") || x.getString("table").startsWith("family_") || x.getString("table") == "shared_spaces") continue
                assertEquals(x.getString("table"), Merger.LINKS[name]?.get(column), "$name.$column")
            }
        }
    }
}
