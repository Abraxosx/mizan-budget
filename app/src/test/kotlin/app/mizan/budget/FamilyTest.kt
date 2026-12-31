package app.mizan.budget

import android.app.Application
import app.mizan.budget.account.AccountHttp
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomShoppingRepository
import app.mizan.budget.family.FamilyCrypto
import app.mizan.budget.family.FamilySecrets
import app.mizan.budget.family.FamilySetupException
import app.mizan.budget.family.FamilySync
import app.mizan.budget.family.MemberKeys
import app.mizan.budget.family.PacketText
import app.mizan.budget.family.QrCode
import app.mizan.budget.family.SyncStatus
import app.mizan.budget.platform.SecureHttp
import app.mizan.core.data.FamilyAccess
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.FamilyKind
import app.mizan.core.domain.FamilyLink
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.FamilyPrivacy
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.TxType
import app.mizan.core.math.AlertLevel
import app.mizan.core.math.FamilyRole
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phones with a database each that share one server. The same tests run twice: here against [FakeFamilyServer], and in the job
 * "account" of the workflow against a real Supabase with docs/family.sql.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FamilyTest {
    private val realUrl = System.getenv("ACCOUNT_TEST_URL").orEmpty()
    private val real = realUrl.isNotEmpty()
    private val fake = FakeFamilyServer()
    private val address = if (real) realUrl + "|" + System.getenv("ACCOUNT_TEST_KEY") else "https://fake.example|public-key-of-the-project"

    private inner class Phone {
        val db: MizanDatabase = inMemoryDatabase().also(open::add)
        var offline = false
        val sent = StringBuilder()
        private val http = AccountHttp { method, url, headers, body ->
            if (offline) throw IOException("no network")
            body?.let { sent.append(it.decodeToString()).append('\n') }
            if (real) plain(method, url, headers, body) else fake.send(method, url, headers, body)
        }
        var changed: () -> Unit = {}
        val family = FamilyRepository(db, http, { address }) { changed() }
        val ledger = RoomLedgerRepository(db, RoomFxRepository(db) { Clock.today() }, flowOf("IQD"))
        val shopping = RoomShoppingRepository(db, ledger) { family }
        suspend fun space() = assertNotNull(family.space.first())
        suspend fun secrets() = FamilySecrets.fromJson(db.modules().firstGroup()!!.secrets)
        suspend fun names() = space().state.active.map { it.name }
    }

    private fun plain(method: String, url: String, headers: Map<String, String>, body: ByteArray?): ByteArray = (URL(url).openConnection() as HttpURLConnection).run {
        requestMethod = method
        headers.forEach { (k, v) -> setRequestProperty(k, v) }
        if (body != null) { doOutput = true; outputStream.use { it.write(body) } }
        if (responseCode !in 200..299) throw SecureHttp.HttpException(responseCode, errorStream?.readBytes()?.decodeToString().orEmpty().also { println("$method ${url.substringBefore('?')} -> $responseCode ${it.take(200)}") })
        inputStream.use { it.readBytes() }
    }

    private val open = ArrayList<MizanDatabase>()
    @After fun close() = open.forEach { it.close() }

    private suspend fun sync(vararg p: Phone) = p.forEach { assertTrue(it.family.sync()) }
    private suspend fun home(): Phone = Phone().also { it.family.create("Home", "Mum", "IQD") }
    private suspend fun Phone.join(owner: Phone, name: String, role: FamilyRole) { family.join("Join us:\n${owner.family.invite(role).text}\nthanks", name) }
    private suspend fun refused(sentence: String, block: suspend () -> Unit) { assertTrue(assertFailsWith<LedgerException> { block() }.key.startsWith(sentence)) }
    private fun entry(amount: Long, by: String, category: String = "Food", vararg more: Pair<String, String>) =
        mapOf("kind" to "EXPENSE", "amount" to "$amount", "date" to Clock.today().toString(), "category" to category, "paidBy" to by) + more

    @Test
    fun oneTapAndEverythingIsThere() = runBlocking<Unit> {
        val mum = home(); val m = mum.space().myId
        mum.family.add(FamilyOp.ENTRY, entry(900_000, m, "Salary", "kind" to "INCOME"))
        mum.family.add(FamilyOp.BUDGET, mapOf("name" to "Food", "category" to "Food", "limit" to "10000", "warn" to "8000", "children" to "1"))
        val adult = mum.family.invite(FamilyRole.ADULT).text; val child = mum.family.invite(FamilyRole.CHILD).text
        // The owner's phone does nothing from here on. The others are in all the same.
        val dad = Phone(); val kid = Phone()
        dad.family.join(adult, "Dad"); kid.family.join(child, "Kid")
        assertEquals(FamilyRole.ADULT, dad.space().role); assertEquals(FamilyRole.CHILD, kid.space().role)
        assertEquals("Home", dad.space().state.name); assertEquals(listOf(900_000L), dad.space().state.entries.map { it.amount }); assertEquals(1, kid.space().state.budgets.size)
        val d = dad.space().myId; val k = kid.space().myId
        dad.family.add(FamilyOp.ENTRY, entry(8_500, d, "Food", "own" to "1")); kid.family.add(FamilyOp.ENTRY, entry(700, k, "Food"))
        assertEquals(1, dad.space().waiting)
        sync(dad, kid, mum, dad, kid)
        assertEquals(0, dad.space().waiting); assertTrue(dad.space().lastSync > 0)
        for (p in listOf(mum, dad)) assertEquals(listOf("Dad", "Kid", "Mum"), p.names().sorted())
        assertEquals(mum.space().state.entries, dad.space().state.entries); assertEquals(3, mum.space().state.entries.size)
        assertEquals(listOf("Food" to AlertLevel.WARNING), dad.family.takeAlerts()); assertTrue(dad.family.takeAlerts().isEmpty())
        // The child sees its own spending. The server does not even hand it the rest, and it has no key to it.
        assertEquals(listOf(700L), kid.space().state.entries.map { it.amount })
        assertTrue(kid.secrets().keys.keys.none { it.startsWith("adults") })
        assertTrue(kid.db.modules().eventsNow(kid.space().id).none { "adults" in it.packet.substringBefore("\"body\"") && it.body.isEmpty() && it.author != k && PacketText.fromJson(JSONObject(it.packet)).audience == "adults" })
    }

    @Test
    fun rolesHoldOnThePhoneAndOnTheServer() = runBlocking<Unit> {
        val mum = home(); val dad = Phone(); val kid = Phone()
        dad.join(mum, "Dad", FamilyRole.ADULT); kid.join(mum, "Kid", FamilyRole.CHILD); sync(mum, dad)
        refused("Your role") { dad.family.add(FamilyOp.BUDGET, mapOf("name" to "x", "limit" to "5")) }
        refused("Your role") { dad.family.invite(FamilyRole.ADULT) }; refused("Your role") { dad.family.removeMember(kid.space().myId) }
        refused("Your role") { kid.family.add(FamilyOp.GOAL, mapOf("name" to "Bike", "target" to "5")) }; refused("Your role") { kid.family.invite(FamilyRole.ADULT) }
        dad.family.add(FamilyOp.ENTRY, entry(100, dad.space().myId))
        // Up to an adult, and the key to the adults' records comes along.
        mum.family.changeMember(kid.space().myId, "Kid", FamilyRole.ADULT, null); sync(dad, mum, kid)
        assertEquals(FamilyRole.ADULT, kid.space().role); assertTrue(kid.secrets().keys.keys.any { it.startsWith("adults") })
        kid.family.add(FamilyOp.ENTRY, entry(200, kid.space().myId)); sync(kid, mum)
        assertEquals(setOf(100L, 200L), mum.space().state.entries.map { it.amount }.toSet())
        // And back to a child, who cannot read what the adults write from now on.
        mum.family.changeMember(kid.space().myId, "Kid", FamilyRole.CHILD, 5_000)
        mum.family.add(FamilyOp.ENTRY, entry(300, mum.space().myId)); sync(mum, kid)
        assertEquals(FamilyRole.CHILD, kid.space().role); assertTrue(kid.space().state.entries.none { it.amount == 300L }); assertEquals(5_000, kid.space().state.members[kid.space().myId]?.allowance)
    }

    @Test
    fun changesMadeOfflineWaitAndTheLaterOneWins() = runBlocking<Unit> {
        val mum = home(); val dad = Phone(); dad.join(mum, "Dad", FamilyRole.ADULT); sync(mum)
        // An adult may change what is its own, the owner may change everything. So both can change what Dad wrote.
        val id = dad.family.add(FamilyOp.ENTRY, entry(1_000, dad.space().myId)); val other = dad.family.add(FamilyOp.ENTRY, entry(50, dad.space().myId)); sync(dad, mum)
        mum.offline = true; dad.offline = true
        mum.family.record(FamilyOp.ENTRY, id, entry(1_500, dad.space().myId)); dad.family.record(FamilyOp.ENTRY, id, entry(2_000, dad.space().myId))
        mum.family.record(FamilyOp.ENTRY_DELETE, other); dad.family.add(FamilyOp.ENTRY, entry(75, dad.space().myId))
        assertFailsWith<IOException> { mum.family.sync() }
        assertEquals(2, mum.space().waiting); assertEquals(2, dad.space().waiting)
        // What was entered is there at once, connected or not.
        assertTrue(mum.space().state.entries.any { it.amount == 1_500L })
        mum.offline = false; dad.offline = false
        sync(dad, mum, dad)
        assertEquals(mum.space().state.entries.toSet(), dad.space().state.entries.toSet())
        assertEquals(setOf(75L), mum.space().state.entries.filter { it.id != id }.map { it.amount }.toSet()); assertTrue(mum.space().state.entries.single { it.id == id }.amount in listOf(1_500L, 2_000L))
        assertEquals(0, mum.space().waiting + dad.space().waiting)
    }

    @Test
    fun aFamilyCanBeginWithoutAConnection() = runBlocking<Unit> {
        val mum = Phone().also { it.offline = true }
        mum.family.create("Home", "Mum", "IQD"); mum.family.add(FamilyOp.ENTRY, entry(10, mum.space().myId))
        assertFailsWith<IOException> { mum.family.invite(FamilyRole.ADULT) }
        mum.offline = false
        val dad = Phone(); dad.join(mum, "Dad", FamilyRole.ADULT)
        assertEquals(listOf(10L), dad.space().state.entries.map { it.amount })
        val late = Phone().also { it.offline = true }; val code = mum.family.invite(FamilyRole.ADULT).text
        assertFailsWith<IOException> { late.family.join(code, "Late") }; assertNull(late.family.space.first())
        late.offline = false; late.family.join(code, "Late"); assertEquals(FamilyRole.ADULT, late.space().role)
    }

    @Test
    fun invitationsWorkOnceAndCanBeCancelled() = runBlocking<Unit> {
        val mum = home(); val dad = Phone(); val thief = Phone()
        val link = mum.family.invite(FamilyRole.ADULT)
        assertEquals(link, mum.family.invite(FamilyRole.ADULT), "the same code again while nobody used it")
        dad.family.join(link.text, "Dad")
        refused("This invitation was used already.") { thief.family.join(link.text, "Thief") }; assertNull(thief.family.space.first())
        refused("You are in this family already.") { dad.family.join(link.text, "Dad") }
        val next = mum.family.invite(FamilyRole.ADULT); assertFalse(next == link)
        val fresh = mum.family.invite(FamilyRole.ADULT, fresh = true); assertFalse(next == fresh)
        mum.family.revokeInvites()
        for (l in listOf(next, fresh)) refused("This invitation has run out.") { thief.family.join(l.text, "Thief") }
        // Made-up tokens, a wrong key, and what stands in no code at all.
        fun with(token: String = link.token, key: String = link.key, id: String = link.familyId, until: Long = link.expires) = FamilyLink(id, token, key, until).text
        refused("This invitation is not valid any more.") { thief.family.join(with(token = "A".repeat(22)), "Thief") }
        refused("This invitation has run out.") { thief.family.join(with(until = Clock.now() / 1_000 * 1_000 - 5_000), "Thief") }
        refused("This invitation is incomplete.") { thief.family.join(link.text.dropLast(3), "Thief") }; refused("There is no Mizan invitation") { thief.family.join("hello", "Thief") }
        val good = mum.family.invite(FamilyRole.CHILD)
        refused("This invitation is incomplete.") { thief.family.join(with(token = good.token, key = FamilyCrypto.encode(FamilyCrypto.random(32)), until = good.expires), "Thief") }
        assertNull(thief.family.space.first()); sync(mum); assertEquals(listOf("Dad", "Mum"), mum.names().sorted())
    }

    @Test
    fun aRemovedMemberIsLockedOut() = runBlocking<Unit> {
        val mum = home(); val dad = Phone(); val son = Phone()
        dad.join(mum, "Dad", FamilyRole.ADULT); son.join(mum, "Son", FamilyRole.ADULT); sync(mum)
        val old = dad.secrets().keys.values.map(FamilyCrypto::decode)
        mum.offline = true; refused("This needs an internet connection.") { mum.family.removeMember(dad.space().myId) }; assertEquals(3, mum.names().size); mum.offline = false
        mum.family.removeMember(dad.space().myId)
        mum.family.add(FamilyOp.ENTRY, entry(987_654_321, mum.space().myId)); sync(mum, son)
        assertFalse(dad.family.sync()); assertEquals(FamilyAccess.REMOVED, dad.space().access); assertTrue(dad.space().state.entries.isEmpty())
        assertEquals(1, son.space().state.entries.size); assertEquals(listOf("Mum", "Son"), son.names().sorted())
        // Even with every packet in hand the old keys open nothing new.
        val packets = mum.db.modules().eventsNow(mum.space().id).filter { "987654321" in it.body }.map { PacketText.fromJson(JSONObject(it.packet)) }
        assertTrue(packets.isNotEmpty() && packets.none { p -> old.any { FamilyCrypto.open(p, it) != null } })
        // The phone may close that family and join again with a new invitation.
        dad.family.leave(); dad.join(mum, "Dad again", FamilyRole.ADULT); sync(mum); assertTrue("Dad again" in mum.names())
    }

    @Test
    fun leavingAndClosing() = runBlocking<Unit> {
        val mum = home(); val dad = Phone(); val son = Phone()
        dad.join(mum, "Dad", FamilyRole.ADULT); son.join(mum, "Son", FamilyRole.ADULT)
        dad.family.add(FamilyOp.ENTRY, entry(40, dad.space().myId)); dad.family.leave(); assertNull(dad.family.space.first())
        sync(mum); assertEquals(listOf("Mum", "Son"), mum.names().sorted()); assertEquals(listOf(40L), mum.space().state.entries.map { it.amount })
        mum.family.leave(); assertNull(mum.family.space.first())
        assertFalse(son.family.sync()); assertEquals(FamilyAccess.GONE, son.space().access)
        son.family.create("New", "Son", "IQD"); assertEquals(FamilyRole.OWNER, son.space().role)
        sync(son); if (!real) assertEquals(1, fake.people, "nothing of the closed family is left on the server")
    }

    @Test
    fun lostAnswersAndLostSignInsDoNoHarm() = runBlocking<Unit> {
        assumeTrue(!real)
        val mum = home(); fake.loseAnswer = true
        assertFailsWith<IOException> { mum.family.sync() }; sync(mum)
        val link = mum.family.invite(FamilyRole.ADULT); val dad = Phone()
        // First the sign-in is lost, then the answer to joining. The same tap again finishes it.
        fake.loseAnswer = true; assertFailsWith<IOException> { dad.family.join(link.text, "Dad") }
        dad.family.join(link.text, "Dad"); assertEquals(FamilyRole.ADULT, dad.space().role)
        dad.family.add(FamilyOp.ENTRY, entry(5, dad.space().myId)); fake.loseAnswer = true
        assertFailsWith<IOException> { dad.family.sync() }; sync(dad, mum); assertEquals(1, mum.space().state.entries.size)
        // The server forgets who is signed in. The phone gets its place back with the secret only it has.
        fake.forgetSignIns()
        for (p in listOf(mum, dad)) p.db.modules().firstGroup()!!.let { g -> p.db.modules().upsertGroup(g.copy(secrets = FamilySecrets.fromJson(g.secrets).let { s -> s.copy(session = JSONObject(s.session).put("expires", 0).toString()) }.toJson())) }
        dad.family.add(FamilyOp.ENTRY, entry(6, dad.space().myId)); sync(dad, mum)
        assertEquals(FamilyAccess.OPEN, dad.space().access); assertEquals(2, mum.space().state.entries.size)
    }

    @Test
    fun aServerThatIsNotReadyIsNamed() = runBlocking<Unit> {
        assumeTrue(!real)
        val mum = home()
        fake.anonymous = false; assertEquals(true, assertFailsWith<FamilySetupException> { mum.family.sync() }.key.contains("anonymous sign-ins are off"))
        fake.anonymous = true; fake.tables = false; assertEquals(true, assertFailsWith<FamilySetupException> { mum.family.sync() }.key.contains("tables are missing"))
        fake.tables = true; sync(mum)
        val bare = FamilyRepository(inMemoryDatabase().also(open::add), fake).also { it.create("Home", "Mum", "IQD") }
        assertTrue("without a sync server" in assertFailsWith<FamilySetupException> { bare.sync() }.key)
    }

    @Test
    fun aFamilyFromTheTimeOfFilesMovesOnline() = runBlocking<Unit> {
        val mum = home(); val dao = mum.db.modules()
        mum.family.add(FamilyOp.ENTRY, entry(1_234, mum.space().myId))
        // As version 1.9 left it: no server, and everything marked as handed over.
        dao.markSent(dao.eventsNow(mum.space().id).map { it.id }); dao.upsertGroup(dao.firstGroup()!!.copy(service = ""))
        val dad = Phone(); dad.join(mum, "Dad", FamilyRole.ADULT)
        assertEquals(listOf(1_234L), dad.space().state.entries.map { it.amount })
        dad.db.modules().upsertGroup(dad.db.modules().firstGroup()!!.copy(service = "")); assertEquals(FamilyAccess.OLD, dad.space().access); assertFalse(dad.family.sync())
        dad.join(mum, "Dad", FamilyRole.ADULT); assertEquals(FamilyAccess.OPEN, dad.space().access)
    }

    @Test
    fun signaturesAndCodes() = runBlocking<Unit> {
        val me = MemberKeys.create(); val id = FamilyCrypto.familyId(me.id); val key = FamilyCrypto.random(32)
        val p = FamilyCrypto.seal(id, "x", me, 1, "all", "all/1", key, "hello")
        assertEquals("hello", FamilyCrypto.open(p, key)); assertNull(FamilyCrypto.open(p, FamilyCrypto.random(32))); assertNull(FamilyCrypto.open(p.copy(seq = 2), key))
        assertTrue(FamilyCrypto.isGenuine(p, me.signPublic)); assertFalse(FamilyCrypto.isGenuine(p.copy(body = p.body.reversed()), me.signPublic)); assertFalse(FamilyCrypto.isGenuine(p.copy(audience = "adults"), me.signPublic)); assertFalse(FamilyCrypto.isGenuine(p, MemberKeys.create().signPublic))
        assertEquals("keys", FamilyCrypto.unwrap(key, id, FamilyCrypto.wrap(key, id, "keys"))); assertNull(FamilyCrypto.unwrap(key, "other", FamilyCrypto.wrap(key, id, "keys")))
        val link = FamilyLink(id, FamilyCrypto.encode(FamilyCrypto.random(16)), FamilyCrypto.encode(key), Clock.now() / 1_000 * 1_000 + 86_400_000)
        val code = QrCode.draw(link.text)
        assertEquals(link, FamilyRepository.link(QrCode.read(code)!!))
        // Black on white with a rim of its own, so a dark page around it does no harm.
        val dark = android.graphics.Bitmap.createBitmap(code.width + 200, code.height + 200, android.graphics.Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).apply { drawColor(android.graphics.Color.BLACK); drawBitmap(code, 100f, 100f, null) } }
        assertEquals(link.text, QrCode.read(dark)); assertEquals(android.graphics.Color.WHITE, code.getPixel(2, 2))
    }

    @Test
    fun everyInvitationCanBeReadFromAPicture() = repeat(40) { i ->
        val secret = FamilyCrypto.encode(FamilyCrypto.random(60 + i * 4))
        val code = QrCode.draw(secret)
        // As a screenshot, and smaller inside a larger picture.
        val photo = android.graphics.Bitmap.createBitmap(1_100, 1_500, android.graphics.Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).apply { drawColor(0xFFD8D2C4.toInt()); drawBitmap(code, 190f, 330f, null) } }
        assertEquals(secret, QrCode.read(code), "screenshot $i"); assertEquals(secret, QrCode.read(photo), "photo $i")
    }

    @Test
    fun nothingPrivateLeavesThePhone() = runBlocking<Unit> {
        val mum = home(); val dad = Phone(); dad.join(mum, "Dad", FamilyRole.ADULT)
        val account = mum.ledger.saveAccount(Account(name = "SecretSalaryAccount", type = AccountType.BANK, currency = "IQD", openingBalance = 987_654_321))
        mum.ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = account, amount = 424_242_424, date = Clock.today(), utcMillis = 5, payee = "SecretShop", note = "SecretNote"))
        // Ordinary entries add nothing at all to what waits for the family.
        assertEquals(0, mum.space().waiting)
        mum.family.add(FamilyOp.ENTRY, FamilyPrivacy.share(424_242_424, FamilyKind.EXPENSE, Clock.today(), "Food", "Groceries", null, mum.space().myId, true))
        assertEquals(1, mum.space().waiting); sync(mum, dad)
        for (word in listOf("Secret", "987654321", "424242424", "Food", "Groceries", "Mum", "Dad", "Home", "IQD")) {
            // Three letters turn up by chance in encrypted text, so a short word only counts when it stands alone.
            val alone = Regex(if (word.length < 6) "(?<![A-Za-z0-9+/=_-])$word(?![A-Za-z0-9+/=_-])" else word)
            assertFalse(alone.containsMatchIn(mum.sent) || alone.containsMatchIn(dad.sent), word)
        }
        val link = mum.family.invite(FamilyRole.CHILD); assertFalse(link.key in mum.sent); assertFalse(link.token in mum.sent)
        for (k in mum.secrets().keys.values) assertFalse(k in mum.sent)
        val readable = dad.db.modules().eventsNow(dad.space().id).joinToString("\n") { it.body }
        for (word in listOf("Secret", "987654321")) assertFalse(word in readable, word)
        assertEquals("Groceries", dad.space().state.entries.single().subcategory)
        assertTrue(dad.ledger.transactions().first().isEmpty() && dad.ledger.accounts().first().isEmpty())
    }

    @Test
    fun familyListsTravelAndPrivateOnesStay() = runBlocking<Unit> {
        val mum = home(); val dad = Phone(); dad.join(mum, "Dad", FamilyRole.ADULT)
        mum.shopping.saveList(ShoppingList(name = "Gift for Dad")).let { mum.shopping.saveItem(ShoppingItem(listId = it, name = "Watch")) }
        val shared = mum.shopping.saveList(ShoppingList(name = "Bazaar", familyId = mum.space().id))
        mum.shopping.saveItem(ShoppingItem(listId = shared, name = "Rice", quantity = 2_000)); mum.shopping.saveItem(ShoppingItem(listId = shared, name = "Tea"))
        sync(mum, dad)
        assertEquals(listOf("Bazaar"), dad.shopping.lists().first().map { it.name })
        val rice = dad.shopping.items().first().first { it.name == "Rice" }
        dad.shopping.saveItem(rice.copy(checked = true)); sync(dad, mum)
        assertEquals(mapOf("Watch" to false, "Rice" to true, "Tea" to false), mum.shopping.items().first().associate { it.name to it.checked })
        assertEquals(2_000, mum.shopping.items().first().first { it.name == "Rice" }.quantity)
        mum.shopping.finish(setOf(mum.shopping.items().first().first { it.name == "Rice" }.id), Clock.today()); sync(mum, dad)
        assertEquals(listOf("Tea"), dad.shopping.items().first().map { it.name })
        mum.family.leave()
        assertEquals(listOf("Gift for Dad"), mum.shopping.lists().first().map { it.name })
        assertTrue(mum.shopping.history().first().any { it.name == "Rice" && it.boughtOn != null })
    }

    /** Two families on one phone share nothing but the phone. */
    @Test
    fun twoFamiliesStayApart() = runBlocking<Unit> {
        val me = Phone(); val brother = Phone(); val parent = Phone()
        me.family.create("Family A", "Ali", "IQD", 0xFF0F766E.toInt(), "home"); val a = me.space().id
        brother.join(me, "Brother", FamilyRole.ADULT)
        me.family.create("Family B", "Ali", "USD", 0xFFAD5389.toInt(), "heart"); val b = me.space().id
        assertFalse(a == b); parent.join(me, "Parent", FamilyRole.ADULT); sync(me, parent, brother)
        assertEquals(setOf("Family A" to "IQD", "Family B" to "USD"), me.family.families.first().map { it.name to it.currency }.toSet())
        assertEquals(listOf(0xFFAD5389.toInt() to "heart", 0xFF0F766E.toInt() to "home"), listOf(parent, brother).map { it.space().state.run { color to icon } })
        // A key for each, and neither opens the other.
        val keys = me.db.modules().groups().first().map { FamilySecrets.fromJson(it.secrets) }; assertEquals(2, keys.map { it.toString() }.distinct().size)
        me.family.add(FamilyOp.ENTRY, entry(222, me.space().myId, "Dates"))
        me.family.open(a); assertEquals("Family A", me.space().state.name); assertTrue(me.space().state.entries.isEmpty())
        me.family.add(FamilyOp.ENTRY, entry(111, me.space().myId, "Rice"))
        me.shopping.saveItem(ShoppingItem(listId = me.shopping.saveList(ShoppingList(name = "List A", familyId = a)), name = "Tea"))
        sync(me, brother, parent)
        assertEquals(listOf(111L), brother.space().state.entries.map { it.amount }); assertEquals(listOf(222L), parent.space().state.entries.map { it.amount })
        assertEquals(listOf("List A"), brother.shopping.lists().first().map { it.name }); assertTrue(parent.shopping.lists().first().isEmpty())
        assertEquals(setOf("Ali", "Brother"), brother.names().toSet()); assertEquals(setOf("Ali", "Parent"), parent.names().toSet())
        // An entry for a family that is not the one on the screen goes where it belongs.
        me.shopping.saveItem(ShoppingItem(listId = me.shopping.lists().first().first { it.name == "List A" }.id, name = "Milk")); me.family.open(b); sync(me, brother, parent)
        assertEquals(setOf("Tea", "Milk"), brother.shopping.items().first().map { it.name }.toSet()); assertTrue(parent.shopping.items().first().isEmpty())
        // Leaving one leaves the other as it is.
        me.family.leave(); assertEquals("Family A", me.space().state.name); assertEquals(listOf(111L), me.space().state.entries.map { it.amount })
        assertTrue(me.db.modules().eventsNow(b).isEmpty())
    }

    /** Nobody asks for anything here: one phone writes, and the other one has it a moment later. */
    @Test
    fun newsArriveByThemselves() = runBlocking<Unit> {
        assumeTrue(real)
        val mum = home(); val dad = Phone(); dad.join(mum, "Dad", FamilyRole.ADULT); sync(mum)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val lines = listOf(mum, dad).map { p -> FamilySync(testContext(), p.family, scope) { Socket(it.host, it.port) }.also { s -> p.changed = s::now; s.start() } }
            withTimeout(40_000) { lines.forEach { l -> l.live.first { it.isNotEmpty() } } }
            val began = System.currentTimeMillis()
            mum.family.add(FamilyOp.ENTRY, entry(77, mum.space().myId))
            withTimeout(15_000) { dad.family.space.first { x -> x!!.state.entries.any { it.amount == 77L } } }
            println("arrived after ${System.currentTimeMillis() - began} ms")
            withTimeout(15_000) { lines[0].statuses.first { m -> m.values.any { it is SyncStatus.Synced } } }
            // Closing the app has to end the line, although it is waiting for news.
            lines.forEach { it.stop() }; withTimeout(10_000) { scope.coroutineContext[kotlinx.coroutines.Job]!!.children.toList().let { l -> while (l.count { it.isActive } > 2) kotlinx.coroutines.delay(50) } }
        } finally { scope.cancel() }
    }

    @Test
    fun theDemoNeedsNoSecondPhone() = runBlocking<Unit> {
        val phone = Phone()
        phone.family.createDemo("Demo", listOf("One", "Two", "Child"), "IQD")
        val x = phone.space()
        assertEquals(listOf(FamilyRole.OWNER, FamilyRole.ADULT, FamilyRole.CHILD), x.state.active.map { it.role })
        val child = x.state.active.last()
        phone.family.add(FamilyOp.ENTRY, entry(5_000, x.myId))
        phone.family.actAs(child.id)
        assertEquals(FamilyRole.CHILD, phone.space().role); assertTrue(phone.space().state.entries.isEmpty())
        phone.family.add(FamilyOp.ENTRY, entry(250, child.id))
        phone.family.actAs(x.myId)
        assertEquals(5_250, phone.space().state.entries.sumOf { it.amount })
        assertFalse(phone.family.sync())
    }
}
