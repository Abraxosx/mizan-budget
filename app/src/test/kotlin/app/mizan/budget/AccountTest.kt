package app.mizan.budget

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.mizan.budget.account.AccountHttp
import app.mizan.budget.account.AccountKeys
import app.mizan.budget.account.AccountRepository
import app.mizan.budget.account.AccountService
import app.mizan.budget.backup.BackupManager
import app.mizan.budget.data.Clock
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.platform.SecureHttp
import app.mizan.budget.security.Sealer
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.budget.data.PeopleRepository
import app.mizan.budget.vault.IdDocument
import app.mizan.budget.vault.IdKind
import app.mizan.budget.vault.IdVault
import app.mizan.budget.vault.VaultKeys
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import app.mizan.budget.account.KeyKeeper
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The same tests run twice: here against a small stand-in, and in the job "account" of the workflow against a real Supabase
 * server with docs/account.sql (ACCOUNT_TEST_URL and ACCOUNT_TEST_KEY).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AccountTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val realUrl = System.getenv("ACCOUNT_TEST_URL").orEmpty()
    private val real = realUrl.isNotEmpty()
    private val fake = FakeAccountServer()
    private val http: AccountHttp = if (real) AccountHttp(::plain) else fake
    private val address = if (real) realUrl + "|" + System.getenv("ACCOUNT_TEST_KEY") else "https://fake.example|public-key-of-the-project"
    private val settings = SettingsStore(context)
    private var db: MizanDatabase = inMemoryDatabase()
    private lateinit var account: AccountRepository
    private val email = "ali-${UUID.randomUUID()}@example.com"

    @Before fun start() = newPhone()
    @After fun stop() { db.close(); runBlocking { settings.clear() } }

    /** Nothing is left of the phone before. */
    private fun newPhone() = runBlocking {
        db.close(); db = inMemoryDatabase()
        listOf("account.key", "account.login", "vault.keys").forEach { File(context.noBackupFilesDir, it).delete() }
        File(context.noBackupFilesDir, "met").deleteRecursively()
        settings.clear()
        settings.update { it.copy(accountServer = address, onboarded = true) }
        account = AccountRepository(context, settings, BackupManager(context, db, ReceiptVault(context, NoSeal), settings, NoSeal, VaultKeys(context, NoSeal)), http, NoSeal, 1_000)
    }

    private fun ledger() = RoomLedgerRepository(db, RoomFxRepository(db) { Clock.today() }, flowOf("IQD")) { Clock.now() }
    private suspend fun wallet(name: String) = ledger().saveAccount(Account(name = name, type = AccountType.CASH, currency = "IQD"))
    private suspend fun wallets() = ledger().accounts().first().map { it.name }
    private inline fun refused(sentence: String, block: () -> Unit) = assertEquals(sentence, assertFailsWith<LedgerException> { block() }.key)

    @Test
    fun anotherPhoneGetsEverythingBack() = runBlocking {
        account.signUp("  ${email.uppercase()} ", "correct horse")
        assertEquals(email, settings.now().accountEmail)
        assertTrue(settings.now().accountReady)
        wallet("نقد")
        account.backUp()
        assertTrue(settings.now().lastAccountBackupAt > 0)

        newPhone()
        refused("Wrong email or password.") { account.logIn(email, "correct horsf") }
        assertEquals("", settings.now().accountEmail)
        account.logIn(email, "correct horse")
        assertEquals(emptyList(), wallets())
        val copy = account.copies().single()
        assertTrue(copy.size > 100, "size ${copy.size}")
        assertTrue(account.restore(copy) > 0)
        assertEquals(listOf("نقد"), wallets())
        // The account of this phone is not part of the copy.
        assertEquals(email, settings.now().accountEmail)
    }

    /** After a reinstall nothing is asked: one login, and all of it is back, photos and documents included. */
    @Test
    fun aReinstallBringsEverythingBackByItself() = runBlocking {
        account.signUp(email, "correct horse")
        assertEquals(null, account.welcomeBack())
        wallet("Cash")
        settings.update { it.copy(hiddenCards = setOf(app.mizan.budget.data.HomeCard.RECENT), pinnedTools = "vault,cards") }
        val vault = IdVault(db, ReceiptVault(context, NoSeal), VaultKeys(context, NoSeal))
        val face = android.graphics.Bitmap.createBitmap(60, 40, android.graphics.Bitmap.Config.ARGB_8888)
        vault.save(IdDocument(kind = IdKind.PASSPORT, name = "Ali", number = "A1234567", front = vault.keep(face)))
        account.backUp()

        newPhone(); settings.update { it.copy(onboarded = false) }
        account.logIn(email, "correct horse")
        val w = account.welcomeBack()!!
        assertTrue(w.rows > 0); assertEquals(0, w.added)
        assertEquals(listOf("Cash"), wallets())
        settings.now().let { assertTrue(it.onboarded); assertEquals("vault,cards", it.pinnedTools); assertTrue(app.mizan.budget.data.HomeCard.RECENT in it.hiddenCards) }
        val again = IdVault(db, ReceiptVault(context, NoSeal), VaultKeys(context, NoSeal))
        val d = again.documents().first().single()
        assertEquals("A1234567", d.number); assertEquals(60, again.picture(d.front!!)!!.width)
    }

    /** What a guest wrote joins the ledger of the account. What both have is there once. */
    @Test
    fun aGuestKeepsEverythingAfterLoggingIn() = runBlocking {
        suspend fun spend(on: Long, amount: Long, payee: String) = ledger().save(app.mizan.core.domain.EntryDraft(type = app.mizan.core.domain.TxType.EXPENSE, accountId = on, amount = amount, date = Clock.today(), utcMillis = Clock.now(), payee = payee))
        account.signUp(email, "correct horse")
        spend(wallet("Cash"), 5_000, "Old shop"); wallet("Bank"); account.backUp()

        newPhone()
        spend(wallet("Cash"), 7_000, "New shop"); wallet("Dollars")
        account.logIn(email, "correct horse")
        val w = account.welcomeBack()!!
        assertTrue(w.added > 0)
        assertEquals(listOf("Bank", "Cash", "Dollars"), wallets().sorted())
        val entries = ledger().transactions().first()
        assertEquals(setOf("Old shop", "New shop"), entries.map { it.payee }.toSet()); assertEquals(1, entries.map { it.accountId }.distinct().size)
        // A second login changes nothing.
        account.backUp()
        assertEquals(0, account.welcomeBack()!!.added)
        assertEquals(2, ledger().transactions().first().size)
    }

    @Test
    fun aFriendIsFoundOnlyIfTheyWantTo() = runBlocking {
        val keys = VaultKeys(context, NoSeal); val people = PeopleRepository(account, keys, settings)
        val name = "omar" + kotlin.random.Random.nextInt(1_000_000)
        account.signUp(email, "correct horse"); people.publish(name, byEmail = false)
        val omar = listOf("account.key", "vault.keys").associateWith { File(context.noBackupFilesDir, it).readBytes() }
        newPhone(); File(context.noBackupFilesDir, "vault.keys").delete()
        account.signUp("sara-$email", "correct horse")
        assertFailsWith<LedgerException> { people.invite(name, "Sara", "Dinner", "mizan://share/join?x") }
        people.publish("", byEmail = true)
        assertFailsWith<LedgerException>("found by an address that is not shared") { people.invite(email, "Sara", "Dinner", "mizan://share/join?x") }
        people.invite("@$name", "Sara", "Dinner", "mizan://share/join?x")
        newPhone(); omar.forEach { (n, b) -> File(context.noBackupFilesDir, n).writeBytes(b) }
        settings.update { it.copy(accountEmail = email, accountReady = true, handle = name) }
        people.check()
        val x = people.letters.value.single()
        assertEquals(Triple("Sara", "Dinner", "mizan://share/join?x"), Triple(x.from, x.what, x.link))
        people.done(x); people.check(); assertEquals(emptyList(), people.letters.value)
    }

    /** A phone of its own beside the one of the test. */
    private inner class Phone(name: String, net: AccountHttp = http, keeper: KeyKeeper = KeyKeeper.None) {
        private val root = File(context.cacheDir, name).also { it.deleteRecursively(); it.mkdirs() }
        private val own = object : android.content.ContextWrapper(context) {
            override fun getFilesDir() = File(root, "files").also { it.mkdirs() }
            override fun getNoBackupFilesDir() = File(root, "keys").also { it.mkdirs() }
            override fun getCacheDir() = File(root, "cache").also { it.mkdirs() }
        }
        val db = inMemoryDatabase()
        val settings = SettingsStore(own, androidx.datastore.preferences.core.PreferenceDataStoreFactory.create { File(root, "settings-${UUID.randomUUID()}.preferences_pb") })
        val account = AccountRepository(own, settings, BackupManager(own, db, ReceiptVault(own, NoSeal), settings, NoSeal, VaultKeys(own, NoSeal)), net, NoSeal, 1_000, keeper)
        private val books = RoomLedgerRepository(db, RoomFxRepository(db) { Clock.today() }, flowOf("IQD")) { Clock.now() }
        suspend fun wallet(name: String) = books.saveAccount(Account(name = name, type = AccountType.CASH, currency = "IQD"))
        suspend fun spend(on: Long, amount: Long) = books.save(app.mizan.core.domain.EntryDraft(type = app.mizan.core.domain.TxType.EXPENSE, accountId = on, amount = amount, date = Clock.today(), utcMillis = Clock.now(), payee = "Shop"))
        suspend fun amounts() = books.transactions().first().map { kotlin.math.abs(it.amount) }.sorted()
        suspend fun start(onboarded: Boolean = true) = settings.update { it.copy(accountServer = address, onboarded = onboarded) }
    }

    @Test
    fun twoPhonesWorkAtTheSameTime() = runBlocking {
        val a = Phone("a"); val b = Phone("b"); a.start(); b.start(false)
        a.account.signUp(email, "correct horse"); a.account.welcomeBack()
        val cash = a.wallet("Cash"); a.spend(cash, 100); a.settings.update { it.copy(pinnedTools = "vault") }
        a.account.meet()
        b.account.logIn(email, "correct horse"); assertTrue(b.account.welcomeBack()!!.rows > 0)
        assertEquals(listOf(100L), b.amounts())

        // Both write before they meet, then one after the other.
        a.spend(cash, 200); b.spend(cash, 300); b.settings.update { it.copy(baseCurrency = "USD") }
        a.account.meet(); assertTrue(b.account.meet()); assertTrue(a.account.meet(send = false))
        assertEquals(listOf(100L, 200L, 300L), a.amounts()); assertEquals(a.amounts(), b.amounts())
        assertEquals("USD", a.settings.now().baseCurrency); assertEquals("vault", b.settings.now().pinnedTools)

        // Nothing new, so nothing goes back and forth.
        val copies = a.account.copies().map { it.name }
        repeat(3) { assertFalse(a.account.meet()); assertFalse(b.account.meet()) }
        assertEquals(copies, a.account.copies().map { it.name })

        // What one deletes does not come back from the other.
        a.db.openHelper.writableDatabase.execSQL("DELETE FROM transactions WHERE amount = -200")
        a.account.meet(); b.spend(cash, 400); b.account.meet(); a.account.meet()
        assertEquals(listOf(100L, 300L, 400L), a.amounts()); assertEquals(a.amounts(), b.amounts())
        a.db.close(); b.db.close()
    }

    /** The server went away right after the login. The new, nearly empty ledger must not take the place of the real one. */
    @Test
    fun anEmptyPhoneNeverReplacesTheAccount() = runBlocking {
        val a = Phone("old"); a.start(); a.account.signUp(email, "correct horse"); a.account.welcomeBack()
        a.spend(a.wallet("Cash"), 700); a.account.meet()
        val b = Phone("new"); b.start(false)
        b.account.logIn(email, "correct horse"); assertTrue(b.settings.now().accountLoading)
        // Somebody goes on with the first start and writes something down.
        b.settings.update { it.copy(onboarded = true) }; b.spend(b.wallet("Cash"), 5)
        b.account.meet()
        assertEquals(listOf(5L, 700L), b.amounts())
        a.account.meet(); assertEquals(listOf(5L, 700L), a.amounts())
        a.db.close(); b.db.close()
    }

    /** Google and no password: the phone keeps the key, also over a new installation. */
    @Test
    fun aKeptKeyOpensTheCopiesAfterAReinstall() = runBlocking {
        assumeTrue(!real)
        val kept = HashMap<String, String>()
        val keeper = object : KeyKeeper {
            override suspend fun keep(user: String, key: String): Boolean { kept[user] = key; return true }
            override suspend fun find(user: String) = kept[user]
            override suspend fun forget(user: String) { kept -= user }
        }
        suspend fun Phone.google() = account.finishGoogle(Uri.parse("mizan://login?code=" + fake.google(email, account.googlePage())))
        val a = Phone("g1", keeper = keeper); a.start(); a.google()
        // No question at all: the phone makes a key, and Google services keep it.
        assertTrue(a.settings.now().let { it.accountReady && it.accountKeyHere })
        a.spend(a.wallet("Cash"), 900); a.account.meet()
        val b = Phone("g2", keeper = keeper); b.start(false); b.google()
        assertTrue(b.settings.now().accountReady); assertTrue(b.account.welcomeBack()!!.rows > 0); assertEquals(listOf(900L), b.amounts())
        // Without Google services nothing pretends to be saved.
        val c = Phone("g3"); c.start(); c.google(); assertFalse(c.settings.now().accountReady)
        c.account.startFresh("battery staple"); c.spend(c.wallet("Cash"), 1); c.account.meet(); assertEquals(1, c.account.copies().size)
        listOf(a, b, c).forEach { it.db.close() }
    }

    // ---- nobody is locked out, see entry 189 of ITERATION_LOG.md

    /** Logs a phone in without a password, the way Google and a phone number do. */
    private suspend fun Phone.code(number: String) { account.sendCode(number); account.checkCode(number, fake.codeFor(number)) }
    private val number = "+9647701234567"

    /** "Skip for now": the copies stay byte for byte, and nothing goes up from this phone, now or later. */
    @Test
    fun goingOnWithoutThePasswordTouchesNoCopy() = runBlocking {
        assumeTrue(!real)
        val a = Phone("s1"); a.start(); a.code(number); a.account.setPassword("correct horse"); a.spend(a.wallet("Cash"), 700); a.account.meet()
        val before = fake.contents()
        val b = Phone("s2"); b.start(); b.code(number); b.spend(b.wallet("Cash"), 5)
        val x = b.account.locked()!!
        assertEquals(1, x.count); assertEquals(app.mizan.budget.account.KeySlotType.PASSWORD, x.slot!!.type); assertTrue(x.slot!!.createdAt > 0); assertEquals(1_000, x.slot!!.iterations)
        b.account.later(true); assertTrue(b.settings.now().let { it.accountLater && !it.accountReady && it.accountEmail.isNotEmpty() })
        assertFailsWith<LedgerException> { b.account.meet(force = true) }; assertFalse(b.account.backUpQuietly()); b.account.lookQuietly()
        assertEquals(before, fake.contents()); assertEquals(listOf(5L), b.amounts())
        // The password can still be entered later, and both ledgers become one.
        b.account.setPassword("correct horse"); assertFalse(b.settings.now().accountLater)
        b.account.welcomeBack(); assertEquals(listOf(5L, 700L), b.amounts())
        a.db.close(); b.db.close()
    }

    /** The old copy is kept aside, what is on this phone goes up under a new key, and the old password still opens the old copy. */
    @Test
    fun startingFreshPutsTheOldCopiesAside() = runBlocking {
        account.signUp(email, "correct horse"); wallet("Old wallet"); account.backUp()
        val old = account.copies().single()
        // The same account with a key nobody has: as after a login with Google under another backup password.
        val key = File(context.noBackupFilesDir, "account.key").readText()
        newPhone(); settings.update { it.copy(accountEmail = email, accountSeparate = true) }
        File(context.noBackupFilesDir, "account.key").writeText(JSONObject(key).put("data", "").put("login", "").toString())
        wallet("New wallet")
        assertEquals(1, account.locked()!!.count)
        if (!real) refused("Google services on this phone cannot keep a key. Choose a new password instead.") { account.startFresh("") }
        assertEquals(old.name, account.copies().single().name)
        account.startFresh("battery staple")
        assertEquals(emptyList(), account.copies()); assertEquals(old.name, account.setAside().single().name)
        assertTrue(settings.now().accountReady); assertFalse(settings.now().accountLoading)
        assertEquals(listOf("New wallet"), wallets())
        account.backUp(); assertNotEquals(old.keyId, account.copies().single().keyId)
        assertFailsWith<LedgerException> { account.openOld("wrong horse") }
        assertEquals(1, account.openOld("correct horse").added)
        assertEquals(listOf("New wallet", "Old wallet"), wallets().sorted())
        account.deleteOld(); assertEquals(emptyList(), account.setAside())
        account.deleteAccount()
    }

    /** Copies of older versions: a password stretched less often, a login without an address, and one locked with the password itself. */
    @Test
    fun copiesOfOlderVersionsStillOpen() = runBlocking {
        assumeTrue(!real)
        val a = Phone("l0"); a.start(); a.wallet("Cash").let { a.spend(it, 70) }
        val pack = BackupManager(context, a.db, ReceiptVault(context, NoSeal), a.settings, NoSeal, VaultKeys(context, NoSeal))
        val ways = listOf<(String) -> String>(
            { AccountKeys.of(it, "correct horse", app.mizan.budget.security.PasswordHash.PIN_ITERATIONS).data },
            { AccountKeys.of("", "correct horse", 1_000).data },
            { "correct horse" },
        )
        ways.forEachIndexed { i, way ->
            val who = number.dropLast(1) + i; val key = way(who)
            val b = Phone("l$i-new"); b.start(); b.code(who)
            // A name whose key part says nothing, as from a version that named its copies in another way.
            fake.put(who, AccountService.name(1_760_000_000_000, if (i == 2) "000000000000" else AccountKeys.keyId(key), "01234567"), pack.seal(pack.bundle(emptyList()), key))
            assertEquals(null, b.account.locked()!!.slot)
            assertEquals("This is not the password your copies were saved with.", assertFailsWith<LedgerException> { b.account.setPassword("wrong horse") }.key)
            b.account.setPassword("correct horse"); assertTrue(b.account.welcomeBack()!!.rows > 0)
            assertEquals(listOf(70L), b.amounts(), "way $i"); b.spend(b.wallet("Bank"), 1); b.account.meet(); assertEquals(AccountKeys.keyId(key), b.account.copies().first().keyId)
            b.db.close()
        }
        a.db.close()
    }

    @Test
    fun aFailureSaysWhy() = runBlocking {
        assumeTrue(!real)
        val kept = HashMap<String, String>()
        val keeper = object : KeyKeeper {
            override suspend fun keep(user: String, key: String): Boolean { kept[user] = key; return true }
            override suspend fun find(user: String) = kept[user]
            override suspend fun forget(user: String) { kept -= user }
        }
        val a = Phone("w1", keeper = keeper); a.start(); a.code(number); assertTrue(a.account.ownKey()); a.wallet("Cash"); a.account.meet()
        val b = Phone("w2"); b.start(); b.code(number)
        assertEquals(app.mizan.budget.account.KeySlotType.BLOCK_STORE, b.account.locked()!!.slot!!.type)
        refused(AccountRepository.PHONE_KEY) { b.account.setPassword("correct horse") }
        assertFalse(b.account.recover())
        // Google services answered too late at the login. Asked again, they have the key.
        var late = true
        val c = Phone("w3", keeper = object : KeyKeeper by keeper { override suspend fun find(user: String) = if (late) null else kept[user] }); c.start(); c.code(number)
        assertFalse(c.settings.now().accountReady); late = false
        assertTrue(c.account.recover()); assertTrue(c.settings.now().let { it.accountReady && it.accountKeyHere }); assertTrue(c.account.welcomeBack()!!.rows > 0)
        fake.put(number, AccountService.name(4_000_000_000_000, "0123456789ab", "01234567"), "MIZANBAK".toByteArray() + byteArrayOf(0, 0, 0, 9, 0, 1, 0, 0) + ByteArray(40))
        refused(AccountRepository.TOO_NEW) { b.account.setPassword("correct horse") }
        fake.put(number, AccountService.name(4_000_000_000_001, "0123456789ab", "01234567"), ByteArray(40))
        refused(AccountRepository.DAMAGED) { b.account.setPassword("correct horse") }
        listOf(a, b, c).forEach { it.db.close() }
    }

    @Test
    fun aRecoveryKeyOpensTheCopies() = runBlocking {
        account.signUp(email, "correct horse"); wallet("Cash"); account.backUp()
        val code = account.newRecoveryKey(); val key = File(context.noBackupFilesDir, "account.key").readText()
        suspend fun locked() { newPhone(); settings.update { it.copy(accountEmail = email) }; File(context.noBackupFilesDir, "account.key").writeText(JSONObject(key).put("data", "").toString()) }
        locked()
        refused("A recovery code has 32 letters and digits. Check what you entered.") { account.recoverWith("ABCD") }
        refused("This recovery code does not open your copies.") { account.recoverWith(app.mizan.budget.account.RecoveryKey.create()) }
        account.recoverWith(code.lowercase().replace("-", " ").replace('0', 'o')); assertTrue(account.welcomeBack()!!.rows > 0); assertEquals(listOf("Cash"), wallets())
        // It ends with the password.
        account.changePassword("correct horse", "battery staple")
        locked(); refused("No recovery code was made for these copies.") { account.recoverWith(code) }
        account.deleteAccount()
    }

    /** Logged in with email, while the copies were locked with a backup password chosen after Google. It used to ask for the login for ever. */
    @Test
    fun aLoginThatDoesNotFitTheCopiesAsksForTheirPassword() = runBlocking {
        account.signUp(email, "correct horse"); wallet("Cash"); account.backUp()
        val user = JSONObject(File(context.noBackupFilesDir, "account.key").readText())
        AccountService(address, http).upload(user.getString("access"), user.getString("user"), AccountService.name(Clock.now() + 9_000, "0123456789ab", "01234567"), ByteArray(60) { 1 })
        newPhone(); refused(AccountRepository.WAITING) { account.logIn(email, "correct horse") }
        assertTrue(settings.now().let { !it.accountReady && !it.accountProblem && it.accountEmail == email })
        // The password opens the older copy. The one that nothing opens is put aside.
        account.setPassword("correct horse"); assertTrue(account.welcomeBack()!!.rows > 0); assertEquals(1, account.setAside().size)
        account.deleteAccount()
    }

    /** A ledger that vanished from the phone is not a ledger somebody emptied. */
    @Test
    fun anEmptiedPhoneTakesTheCopyInsteadOfReplacingIt() = runBlocking {
        account.signUp(email, "correct horse"); wallet("Cash"); account.backUp()
        val copies = account.copies().map { it.name }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { db.clearAllTables() }
        account.backUp()
        assertEquals(listOf("Cash"), wallets()); assertEquals(copies, account.copies().map { it.name })
        account.deleteAccount()
    }

    // ---- three ways to one key

    private fun keyOf() = AccountKeys.keyId(JSONObject(File(context.noBackupFilesDir, "account.key").readText()).getString("data"))

    /** The password is forgotten and the phone is gone. The email opens the very same key, and the new password is one more way to it. */
    @Test
    fun anEmailOpensTheSameKeyAndNothingIsLost() = runBlocking {
        assumeTrue(!real) // The real server has no mailbox to look into.
        fake.recovery = true
        account.signUp(email, "correct horse"); wallet("Cash"); account.backUp()
        settings.update { it.copy(pinnedTools = "vault") }; account.backUp()
        val key = keyOf(); val copies = account.copies().map { it.name }
        newPhone(); settings.update { it.copy(onboarded = false) }
        refused("Wrong email or password.") { account.logIn(email, "forgotten") }
        account.sendReset(" ${email.uppercase()} ")
        // Not every server sends the link to the same page of the app.
        account.finishGoogle(Uri.parse("mizan://auth/reset-password?code=" + fake.mail.getValue(email)))
        settings.now().let { assertTrue(it.accountReset && it.accountReady && !it.accountSeparate) }
        assertEquals(key, keyOf())
        assertTrue(account.finishReset("battery staple")); assertFalse(settings.now().accountReset)
        assertTrue(account.welcomeBack()!!.rows > 0); assertEquals(listOf("Cash"), wallets()); assertEquals("vault", settings.now().pinnedTools)
        assertEquals(copies, account.copies().map { it.name })

        newPhone(); refused("Wrong email or password.") { account.logIn(email, "correct horse") }
        account.logIn(email, "battery staple"); assertEquals(key, keyOf()); assertTrue(account.welcomeBack()!!.rows > 0)
        // The link works once, and only on the phone that asked for it.
        refused("The login was not finished. Try again.") { account.finishGoogle(Uri.parse("mizan://login?code=" + fake.mail.getValue(email))) }
        account.sendReset(email); refused("This link is too old or was used already. Send a new email.") { account.finishGoogle(Uri.parse("mizan://login?error=access_denied&error_code=otp_expired")) }
    }

    @Test
    fun theCodeOpensTheSameKeyAndANewPasswordFollows() = runBlocking {
        account.signUp(email, "correct horse"); wallet("Cash"); account.backUp()
        val key = keyOf(); val code = account.newRecoveryKey(); val saved = File(context.noBackupFilesDir, "account.key").readText()
        newPhone(); settings.update { it.copy(accountEmail = email, accountSeparate = true) }
        File(context.noBackupFilesDir, "account.key").writeText(JSONObject(saved).put("data", "").put("login", "").toString())
        account.recoverWith(code); assertEquals(key, keyOf()); account.welcomeBack(); assertEquals(listOf("Cash"), wallets())
        account.setPassword("battery staple"); assertEquals(key, keyOf())
        assertTrue(account.health()!!.let { it.password && it.code })
        account.deleteAccount()
    }

    /** A new phone, one login with Google, and nothing else: no password, no question, and everything is there. */
    @Test
    fun aNewPhoneNeedsOnlyTheLogin() = runBlocking {
        assumeTrue(!real); fake.recovery = true
        suspend fun Phone.google() = account.finishGoogle(Uri.parse("mizan://login?code=" + fake.google(email, account.googlePage())))
        val a = Phone("n1"); a.start(); a.google()
        assertTrue(a.settings.now().let { it.accountReady && !it.accountKeyHere }, "a new account needs no password")
        a.spend(a.wallet("Cash"), 900); a.settings.update { it.copy(baseCurrency = "USD", pinnedTools = "vault", theme = app.mizan.budget.data.ThemeMode.DARK) }; a.account.meet()
        val b = Phone("n2"); b.start(false); b.google()
        assertTrue(b.settings.now().accountReady); assertTrue(b.account.welcomeBack()!!.rows > 0)
        assertEquals(listOf(900L), b.amounts())
        b.settings.now().let { assertTrue(it.onboarded); assertEquals("USD", it.baseCurrency); assertEquals("vault", it.pinnedTools); assertEquals(app.mizan.budget.data.ThemeMode.DARK, it.theme) }
        b.account.drill().let { assertTrue(it.ready && it.email && it.rows > 0); assertEquals(0, it.photosMissing) }
        // A login long ago is no proof any more, and neither is a password alone.
        fake.age(3_600)
        val s = AccountService(address, http); val token = JSONObject(File(File(context.cacheDir, "n2/keys"), "account.key").readText()).getString("access")
        refused(AccountService.VERIFY) { s.recoveryGet(token, b.account.copies().first().keyId) }
        a.db.close(); b.db.close()
    }

    /** Whoever wants it that way: no email, no Google and no server opens the copies. */
    @Test
    fun zeroKnowledgeTakesTheEmailSlotAway() = runBlocking {
        assumeTrue(!real); fake.recovery = true
        suspend fun Phone.google() = account.finishGoogle(Uri.parse("mizan://login?code=" + fake.google(email, account.googlePage())))
        val a = Phone("z1"); a.start(); a.google(); a.spend(a.wallet("Cash"), 900); a.account.meet()
        // Without any other way it would lock the person out, so it is refused.
        assertFailsWith<LedgerException> { a.account.zeroKnowledge(true) }
        a.account.setPassword("correct horse"); assertEquals(1, fake.secrets.size)
        a.account.zeroKnowledge(true); assertEquals(0, fake.secrets.size)
        assertTrue(a.account.health()!!.let { it.zero && !it.email && it.password })
        val b = Phone("z2"); b.start(false); b.google(); assertFalse(b.settings.now().accountReady); assertFalse(b.account.recover())
        b.account.setPassword("correct horse"); assertTrue(b.account.welcomeBack()!!.rows > 0); assertEquals(listOf(900L), b.amounts())
        // It stays off after a change of the password, and can be turned on again.
        b.account.changePassword("correct horse", "battery staple"); assertEquals(0, fake.secrets.size); assertTrue(b.account.health()!!.zero)
        b.account.zeroKnowledge(false); val c = Phone("z3"); c.start(false); c.google(); assertTrue(c.settings.now().accountReady)
        listOf(a, b, c).forEach { it.db.close() }
    }

    /** The account of an older version keeps its promise until the person decides otherwise. */
    @Test
    fun anOlderAccountGetsNoEmailSlotUnasked() = runBlocking {
        assumeTrue(!real); fake.recovery = true
        account.signUp(email, "correct horse"); wallet("Cash"); account.backUp()
        val user = JSONObject(File(context.noBackupFilesDir, "account.key").readText())
        // As 2.2 left it: the key is what the password gives, and nothing lies next to the copies.
        val old = AccountKeys.of(email, "correct horse", 1_000).data; val pack = BackupManager(context, db, ReceiptVault(context, NoSeal), settings, NoSeal, VaultKeys(context, NoSeal))
        val copy = pack.seal(pack.bundle(emptyList()), old); fake.wipe()
        AccountService(address, http).upload(user.getString("access"), user.getString("user"), AccountService.name(Clock.now(), AccountKeys.keyId(old), "01234567"), copy)
        newPhone(); account.logIn(email, "correct horse"); assertTrue(account.welcomeBack()!!.rows > 0); account.backUp()
        assertEquals(0, fake.secrets.size); assertTrue(account.health()!!.let { it.password && !it.email })
        account.zeroKnowledge(false); assertEquals(1, fake.secrets.size)
        newPhone(); account.sendReset(email); account.finishGoogle(Uri.parse("mizan://login?code=" + fake.mail.getValue(email)))
        assertTrue(account.finishReset("battery staple")); assertTrue(account.welcomeBack()!!.rows > 0); assertEquals(listOf("Cash"), wallets())
    }

    /** The account is gone, and the copy in the person's own Drive brings everything back. */
    @Test
    fun theCopyInDriveOpensLikeTheOthers() = runBlocking {
        assumeTrue(!real); fake.recovery = true
        val drive = FakeDrive()
        val a = Phone("d1"); a.start(); a.account.signUp(email, "correct horse"); a.account.mirror(drive); assertEquals(0, drive.files.size, "an empty phone fills nothing")
        a.spend(a.wallet("Cash"), 900); a.account.meet(); repeat(5) { Thread.sleep(3); a.account.mirror(drive) }
        assertEquals(6, drive.files.size); assertTrue(a.settings.now().lastMirrorAt > 0)
        for (x in listOf("correct horse", "Cash")) assertTrue(drive.files.values.none { x in String(it, Charsets.ISO_8859_1) })
        fake.wipe()
        val b = Phone("d2"); b.start(false); b.account.signUp("new-$email", "another word")
        assertFailsWith<LedgerException> { b.account.fromMirror(drive) }; assertFailsWith<LedgerException> { b.account.fromMirror(drive, "wrong horse") }
        // The password belongs to the other address, so it is this account that has to be the same.
        val c = Phone("d3"); c.start(false); assertFailsWith<LedgerException> { c.account.logIn(email, "wrong horse") }
        c.account.logIn(email, "correct horse"); assertTrue(c.account.fromMirror(drive, "correct horse")!!.rows > 0); assertEquals(listOf(900L), c.amounts())
        listOf(a, b, c).forEach { it.db.close() }
    }

    @Test
    fun onlyThreeCopiesOfAPhoneAreKept() = runBlocking {
        account.signUp(email, "correct horse")
        repeat(5) { account.backUp() }
        val mine = account.copies()
        assertEquals(3, mine.size)
        assertEquals(settings.now().lastAccountBackupAt, mine.first().at)
        val phone = settings.phoneId()
        newPhone()
        account.logIn(email, "correct horse")
        assertNotEquals(phone, settings.phoneId())
        // The same state again would not be copied a second time.
        wallet("Another")
        account.backUp()
        // The copies of the other phone stay.
        assertEquals(4, account.copies().size)
    }

    @Test
    fun wrongInputIsExplained() = runBlocking {
        refused("Enter a valid email address.") { account.signUp("ali", "correct horse") }
        refused("Choose a password with at least 8 characters.") { account.signUp(email, "short") }
        account.signUp(email, "correct horse")
        account.logOut()
        refused("There is already an account with this email. Log in instead.") { account.signUp(email, "another word") }
        refused("Log in again to go on.") { account.backUp() }
        settings.update { it.copy(accountServer = "") }
        if (!AccountRepository.builtIn) refused("Enter the address and the public key of the account server first.") { account.logIn(email, "correct horse") }
    }

    @Test
    fun aNewPasswordReplacesEveryCopy() = runBlocking {
        account.signUp(email, "correct horse")
        wallet("Cash"); account.backUp()
        val old = File(context.noBackupFilesDir, "account.key").readBytes(); val before = account.copies().single().keyId
        refused("The old password is wrong.") { account.changePassword("wrong horse", "battery staple") }
        account.changePassword("correct horse", "battery staple")
        val copy = account.copies().single()
        assertNotEquals(before, copy.keyId)
        account.backUp()

        newPhone()
        refused("Wrong email or password.") { account.logIn(email, "correct horse") }
        account.logIn(email, "battery staple")
        account.restore(account.copies().first())
        assertEquals(listOf("Cash"), wallets())

        // A phone that still has the old password does not add copies nobody can open.
        newPhone()
        File(context.noBackupFilesDir, "account.key").writeBytes(old)
        settings.update { it.copy(accountEmail = email, accountReady = true) }
        assertFailsWith<LedgerException> { account.backUp() }
        assertTrue(settings.now().accountProblem)
        assertFalse(account.backUpQuietly())
    }

    @Test
    fun nobodyReachesTheCopiesOfSomebodyElse() = runBlocking {
        account.signUp(email, "correct horse")
        account.backUp()
        val name = account.copies().single().name
        val owner = JSONObject(File(context.noBackupFilesDir, "account.key").readText())
        newPhone()
        account.signUp("other-$email", "correct horse")
        val other = JSONObject(File(context.noBackupFilesDir, "account.key").readText()).getString("access")
        val service = AccountService(address, http)
        val folder = owner.getString("user")
        assertEquals(emptyList(), service.copies(other, folder))
        assertFailsWith<LedgerException> { service.download(other, folder, name) }
        assertFailsWith<LedgerException> { service.upload(other, folder, AccountService.name(1_766_000_000_000, "0123456789ab", "01234567"), byteArrayOf(1)) }
        runCatching { service.delete(other, folder, listOf(name)) }
        assertEquals(name, service.copies(owner.getString("access"), folder).single().name)
    }

    @Test
    fun aDeletedAccountIsGone() = runBlocking {
        account.signUp(email, "correct horse")
        wallet("Cash"); account.backUp()
        account.deleteAccount()
        assertEquals("", settings.now().accountEmail)
        assertEquals(listOf("Cash"), wallets())
        refused("Wrong email or password.") { account.logIn(email, "correct horse") }
        account.signUp(email, "correct horse")
        assertEquals(emptyList(), account.copies())
    }

    @Test
    fun anExpiredSessionIsRenewed() = runBlocking {
        account.signUp(email, "correct horse")
        val file = File(context.noBackupFilesDir, "account.key")
        file.writeText(JSONObject(file.readText()).put("expires", 0).toString())
        account.backUp()
        // Even without a valid session, the phone can log in by itself.
        file.writeText(JSONObject(file.readText()).put("expires", 0).put("refresh", "nothing").toString())
        account.backUp()
        assertEquals(2, account.copies().size)
    }

    @Test
    fun theGoogleLoginStartsAtGoogleAndNeedsItsSecret() = runBlocking {
        val page = Uri.parse(account.googlePage())
        assertEquals("google", page.getQueryParameter("provider"))
        assertEquals("mizan://login", page.getQueryParameter("redirect_to"))
        if (real) (URL(page.toString()).openConnection() as HttpURLConnection).run {
            instanceFollowRedirects = false
            assertTrue(responseCode in 300..399)
            assertEquals("accounts.google.com", Uri.parse(getHeaderField("Location")).host)
        }
        refused("The login was not finished. Try again.") { account.finishGoogle(Uri.parse("mizan://login?code=${UUID.randomUUID()}")) }
        // Without a login that began here, a link from outside does nothing.
        refused("The login was not finished. Try again.") { account.finishGoogle(Uri.parse("mizan://login?code=x")) }
        assertEquals("", settings.now().accountEmail)
    }

    @Test
    fun aPhoneNumberLogsInWithACodeFromTheBot() = runBlocking {
        val digits = "77" + (10_000_000 + kotlin.random.Random.nextInt(89_999_999))
        val number = "+964$digits"
        val sender = kotlin.random.Random.nextInt(1_000_000, 900_000_000)
        fun say(what: JSONObject) { telegram("say", JSONObject().put("from", JSONObject().put("id", sender)).put("chat", JSONObject().put("id", sender).put("type", "private")).also { o -> what.keys().forEach { o.put(it, what.get(it)) } }) }
        fun heard(): List<JSONObject> = JSONArray(JSONObject(telegram("heard", JSONObject())).getString("result")).let { a -> List(a.length(), a::getJSONObject) }.filter { it.getInt("chat_id") == sender }
        fun answer(count: Int): JSONObject { repeat(60) { heard().getOrNull(count - 1)?.let { return it }; Thread.sleep(500) }; error("The bot did not answer: ${heard()}") }
        fun code(text: String) = Regex("^[0-9]{6}").find(text)!!.value

        assertEquals("https://t.me/mizan_test_bot?start=login", account.sendCode("0$digits"))
        val first = if (!real) fake.codeFor(number) else {
            say(JSONObject().put("text", "/start login"))
            assertTrue("request_contact" in answer(1).toString())
            // The contact of somebody else proves nothing.
            say(JSONObject().put("contact", JSONObject().put("phone_number", number).put("user_id", sender + 1)))
            assertTrue("request_contact" in answer(2).toString())
            say(JSONObject().put("contact", JSONObject().put("phone_number", number).put("user_id", sender)))
            code(answer(3).getString("text"))
        }
        refused("This code is wrong or too old. Ask for a new one.") { account.checkCode(number, if (first == "111111") "222222" else "111111") }
        account.checkCode("0$digits", first)
        assertEquals(number, settings.now().accountEmail)
        // A server with docs/recovery.sql needs no password. The fake one of this test has none.
        assertEquals(real, settings.now().accountReady)
        account.setPassword("correct horse")
        wallet("Cash"); account.backUp()
        if (real) {
            newPhone(); Thread.sleep(6_000); account.sendCode(number); account.checkCode(number, code(answer(4).getString("text")))
            assertTrue(settings.now().accountReady, "the code did not open the copies"); assertTrue(account.welcomeBack()!!.rows > 0); assertEquals(listOf("Cash"), wallets())
            assertTrue(account.drill().let { it.ready && it.email && it.password })
            // Without email recovery the same login is not enough.
            account.zeroKnowledge(true)
        }

        newPhone()
        if (real) Thread.sleep(6_000)
        account.sendCode(number)
        account.checkCode(number, if (real) code(answer(5).getString("text")) else fake.codeFor(number))
        assertFalse(settings.now().accountReady)
        refused("This is not the password your copies were saved with.") { account.setPassword("wrong horse") }
        account.setPassword("correct horse")
        account.restore(account.copies().single())
        assertEquals(listOf("Cash"), wallets())
    }

    @Test
    fun phoneNumbersAreUnderstood() {
        for (x in listOf("0770 123 4567", "770-123-4567", "+964 770 123 4567", "00964 770 1234567", "9647701234567", "٠٧٧٠١٢٣٤٥٦٧", "+964 0770 123 4567")) assertEquals("+9647701234567", AccountRepository.phone(x), x)
        assertEquals("+491701234567", AccountRepository.phone("+49 170 1234567"))
        for (x in listOf("", "123", "0170 1234567", "+0", "12345678901234567890")) assertFailsWith<LedgerException>(x) { AccountRepository.phone(x) }
    }

    @Test
    fun aGoogleAccountHasItsOwnBackupPassword() = runBlocking {
        assumeTrue(!real) // Needs a person at Google's page.
        suspend fun login() = account.finishGoogle(Uri.parse("mizan://login?code=" + fake.google(email, account.googlePage())))
        login()
        assertEquals(email, settings.now().accountEmail)
        assertTrue(settings.now().accountSeparate)
        assertFalse(settings.now().accountReady)
        refused("Enter your backup password first.") { account.backUp() }
        account.setPassword("correct horse")
        assertTrue(settings.now().accountReady)
        wallet("Cash"); account.backUp()
        login()
        assertTrue(settings.now().accountReady, "the same phone keeps the backup password")

        newPhone(); login()
        refused("This is not the password your copies were saved with.") { account.setPassword("wrong horse") }
        account.setPassword("correct horse")
        account.restore(account.copies().single())
        assertEquals(listOf("Cash"), wallets())
        account.changePassword("correct horse", "battery staple")
        account.backUp()
    }

    @Test
    fun theServerNeverSeesThePassword() = runBlocking {
        assumeTrue(!real)
        account.signUp(email, "correct horse")
        wallet("Secret wallet"); account.backUp()
        val seen = fake.seen.joinToString("\n") { String(it, Charsets.ISO_8859_1) }
        val keys = AccountKeys.of(email, "correct horse", 1_000)
        assertTrue(keys.secret in seen)
        for (x in listOf("correct horse", keys.data, "Secret wallet")) assertFalse(x in seen, x)
        assertNotEquals(keys.secret, keys.data)
        assertNotEquals(keys.secret, AccountKeys.of("b$email", "correct horse", 1_000).secret)
    }

    private fun telegram(path: String, body: JSONObject): String = plain("POST", "http://127.0.0.1:8099/$path", mapOf("Content-Type" to "application/json"), body.toString().toByteArray()).decodeToString()

    private fun plain(method: String, url: String, headers: Map<String, String>, body: ByteArray?): ByteArray = (URL(url).openConnection() as HttpURLConnection).run {
        requestMethod = method
        headers.forEach { (k, v) -> setRequestProperty(k, v) }
        if (body != null) { doOutput = true; outputStream.use { it.write(body) } }
        if (responseCode !in 200..299) throw SecureHttp.HttpException(responseCode, errorStream?.readBytes()?.decodeToString().orEmpty().also { println("$method ${url.substringBefore('?')} -> $responseCode ${it.take(200)}") })
        inputStream.use { it.readBytes() }
    }
}

/** The Android Keystore does not exist in these tests. */
object NoSeal : Sealer { override fun encrypt(plain: ByteArray) = plain; override fun decrypt(sealed: ByteArray) = sealed }

/** Answers like Supabase does, as far as the app uses it. */
class FakeAccountServer : AccountHttp {
    private class User(val id: String, val email: String, var secret: String)
    private val users = mutableListOf<User>()
    private val tokens = mutableMapOf<String, User>()
    private val codes = mutableMapOf<String, Pair<User, String>>()
    private val waiting = mutableMapOf<String, String>()
    private val files = sortedMapOf<String, ByteArray>()
    val seen = mutableListOf<ByteArray>()
    /** Whether docs/recovery.sql was run. */
    var recovery = false
    val secrets = mutableMapOf<Pair<String, String>, String>()
    /** The code in the link of the last email to an address. */
    val mail = mutableMapOf<String, String>()
    private val proof = mutableMapOf<String, Long>()
    private var ahead = 0L
    fun age(seconds: Long) { ahead += seconds }
    fun wipe() { files.clear(); secrets.clear() }
    private val cards = mutableMapOf<String, Triple<String, Boolean, String>>()
    private val letters = mutableListOf<Triple<Long, String, String>>()

    /** What Google and the server do in the browser. Returns the code of the link back to the app. */
    fun google(email: String, page: String): String {
        val user = users.firstOrNull { it.email == email } ?: User(UUID.randomUUID().toString(), email, "").also(users::add)
        return UUID.randomUUID().toString().also { codes[it] = user to Uri.parse(page).getQueryParameter("code_challenge")!! }
    }

    fun codeFor(phone: String): String = waiting.getValue(phone)
    fun contents(): Map<String, Int> = files.mapValues { it.value.contentHashCode() }
    fun put(who: String, name: String, bytes: ByteArray) { files[users.first { it.email == who }.id + "/" + name] = bytes }

    private fun fail(code: Int, text: String): Nothing = throw SecureHttp.HttpException(code, """{"error_code":"$text"}""")
    private fun session(u: User, proven: Boolean = false): ByteArray {
        val (a, r) = UUID.randomUUID().toString() to UUID.randomUUID().toString()
        tokens[a] = u; tokens[r] = u
        if (proven) proof[a] = System.currentTimeMillis() / 1_000
        return JSONObject().put("access_token", a).put("refresh_token", r).put("expires_in", 3_600).put("user", JSONObject().put("app_metadata", JSONObject().put("providers", JSONArray(listOf(if (u.secret.isNotEmpty()) "email" else "google")))).put("id", u.id).put(if (u.email.startsWith("+")) "phone" else "email", u.email.removePrefix("+"))).toString().toByteArray()
    }

    override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): ByteArray {
        body?.let(seen::add)
        val path = url.substringAfter("example")
        val user = headers["Authorization"]?.removePrefix("Bearer ")?.let { tokens[it] ?: fail(401, "bad_jwt") }
        fun o() = JSONObject(body!!.decodeToString())
        fun mine(p: String) = user != null && p.startsWith(user.id + "/")
        val folder = "/storage/v1/object/"
        return when {
            path == "/auth/v1/signup" -> { val b = o(); if (users.any { it.email == b.getString("email") }) fail(422, "user_already_exists"); session(User(UUID.randomUUID().toString(), b.getString("email"), b.getString("password")).also(users::add)) }
            path.endsWith("=password") -> { val b = o(); session(users.firstOrNull { it.email == b.getString("email") && it.secret == b.getString("password") } ?: fail(400, "invalid_credentials")) }
            path.endsWith("=refresh_token") -> session(tokens[o().getString("refresh_token")] ?: fail(400, "refresh_token_not_found"))
            path.endsWith("=pkce") -> { val b = o(); val (u, challenge) = codes.remove(b.getString("auth_code")) ?: fail(404, "flow_state_not_found"); if (AccountKeys.challenge(b.getString("code_verifier")) != challenge) fail(400, "bad_code_verifier"); session(u, true) }
            path == "/rest/v1/rpc/mizan_phone_bot" -> "\"mizan_test_bot\"".toByteArray()
            path == "/auth/v1/otp" -> { waiting[o().getString("phone")] = "%06d".format(kotlin.random.Random.nextInt(1_000_000)); "{}".toByteArray() }
            path == "/auth/v1/verify" -> { val b = o(); val p = b.getString("phone"); if (waiting[p] != b.getString("token")) fail(403, "otp_expired"); waiting.remove(p); session(users.firstOrNull { it.email == p } ?: User(UUID.randomUUID().toString(), p, "").also(users::add), true) }
            path == "/auth/v1/settings" -> """{"external":{"google":true}}""".toByteArray()
            path == "/auth/v1/user" -> { user!!.secret = o().getString("password"); "{}".toByteArray() }
            path.startsWith("/auth/v1/logout") -> ByteArray(0)
            path == "/rest/v1/rpc/people_publish" -> { val b = o(); val h = b.getString("p_handle"); if (h.isNotEmpty() && cards.any { it.key != user!!.id && it.value.first == h }) fail(400, "handle_taken"); if (h.isEmpty() && !b.getBoolean("p_by_email")) cards.remove(user!!.id) else cards[user!!.id] = Triple(h, b.getBoolean("p_by_email"), b.getString("p_box")); ByteArray(0) }
            path == "/rest/v1/rpc/people_find" -> { val w = o().getString("p_who"); if (user!!.id !in cards) fail(400, "publish_first"); val hit = cards.entries.firstOrNull { (id, c) -> id != user.id && (c.first == w || c.second && users.first { it.id == id }.email == w) }; (hit?.let { JSONObject().put("id", it.key).put("box", it.value.third).toString() } ?: "null").toByteArray() }
            path == "/rest/v1/rpc/people_send" -> { val b = o(); letters += Triple(letters.size + 1L, b.getString("p_to"), b.getString("p_body")); ByteArray(0) }
            path == "/rest/v1/rpc/people_letters" -> JSONArray(letters.filter { it.second == user!!.id }.map { JSONObject().put("id", it.first).put("body", it.third) }).toString().toByteArray()
            path == "/rest/v1/rpc/people_read" -> { val n = o().getLong("p_until"); letters.removeAll { it.second == user!!.id && it.first <= n }; ByteArray(0) }
            path.startsWith("/auth/v1/recover?") -> { val b = o(); users.firstOrNull { it.email == b.getString("email") }?.let { u -> UUID.randomUUID().toString().let { c -> codes[c] = u to b.getString("code_challenge"); mail[u.email] = c } }; "{}".toByteArray() }
            path.startsWith("/rest/v1/rpc/recovery_") -> {
                if (!recovery) throw SecureHttp.HttpException(404, """{"code":"PGRST202","message":"Could not find the function public.${path.substringAfterLast('/')}"}""")
                val b = o(); val key = user!!.id to b.optString("p_key_id")
                when (path.substringAfterLast('_')) {
                    "put" -> { secrets[key] = b.getString("p_secret"); ByteArray(0) }
                    "ready" -> "${key in secrets}".toByteArray()
                    "drop" -> { if (b.isNull("p_key_id")) secrets.keys.removeAll { it.first == user.id } else secrets.remove(key); ByteArray(0) }
                    else -> { val at = proof[headers["Authorization"]!!.removePrefix("Bearer ")] ?: 0; if (at < System.currentTimeMillis() / 1_000 + ahead - 900) fail(400, "verify_first"); (secrets[key]?.let { "\"$it\"" } ?: "null").toByteArray() }
                }
            }
            path == "/rest/v1/rpc/delete_account" -> { users.remove(user); ByteArray(0) }
            path == folder + "list/backups" -> { val p = o().getString("prefix") + "/"; JSONArray(files.filterKeys { it.startsWith(p) && mine(it) && '/' !in it.removePrefix(p) }.map { (k, v) -> JSONObject().put("name", k.removePrefix(p)).put("metadata", JSONObject().put("size", v.size)) }).toString().toByteArray() }
            path == folder + "copy" -> { val b = o(); val (from, to) = b.getString("sourceKey") to b.getString("destinationKey"); if (!mine(from) || !mine(to)) fail(400, "unauthorized"); if (to in files) fail(409, "Duplicate"); files[to] = files[from] ?: fail(404, "not_found"); "{}".toByteArray() }
            method == "DELETE" -> { val a = o().getJSONArray("prefixes"); for (i in 0 until a.length()) if (mine(a.getString(i))) files.remove(a.getString(i)); "[]".toByteArray() }
            path.startsWith(folder + "authenticated/backups/") -> path.substringAfter("backups/").let { if (mine(it)) files[it] else null } ?: fail(400, "not_found")
            path.startsWith(folder + "backups/") -> { val p = path.substringAfter("backups/"); if (!mine(p)) fail(400, "unauthorized"); files[p] = body!!; "{}".toByteArray() }
            else -> fail(404, path)
        }
    }
}

/** The hidden folder in somebody's Drive. */
class FakeDrive : app.mizan.budget.account.MirrorStore {
    val files = linkedMapOf<String, ByteArray>()
    override suspend fun list() = files.map { (n, b) -> app.mizan.core.data.EncryptedBlobStore.Blob(n, n, 0, b.size.toLong()) }
    override suspend fun upload(name: String, file: File) { files[name] = file.readBytes() }
    override suspend fun download(id: String, target: File) { target.writeBytes(files.getValue(id)) }
    override suspend fun delete(id: String) { files.remove(id) }
}
