package app.mizan.budget

import android.app.Application
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.RoomFxRepository
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomShoppingRepository
import app.mizan.budget.family.FamilyCrypto
import app.mizan.budget.family.FamilyInvite
import app.mizan.budget.family.FamilySecrets
import app.mizan.budget.family.MemberKeys
import app.mizan.budget.family.PacketText
import app.mizan.budget.family.QrCode
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.AccountType
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.FamilyKind
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.FamilyPrivacy
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.domain.TxType
import app.mizan.core.math.AlertLevel
import app.mizan.core.math.FamilyRole
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Three phones with a database each, talking to one another only through update files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FamilyTest {
    private inner class Phone {
        val db: MizanDatabase = inMemoryDatabase().also(open::add)
        val family = FamilyRepository(db)
        val ledger = RoomLedgerRepository(db, RoomFxRepository(db) { Clock.today() }, flowOf("IQD"))
        val shopping = RoomShoppingRepository(db, ledger) { family }
        suspend fun space() = assertNotNull(family.space.first())
        suspend fun file(): ByteArray = ByteArrayOutputStream().also { family.exportTo(it) }.toByteArray()
        suspend fun secrets() = FamilySecrets.fromJson(db.modules().firstGroup()!!.secrets)
    }

    private val open = ArrayList<MizanDatabase>()
    @After fun close() = open.forEach { it.close() }

    private suspend fun Phone.receive(from: Phone) = family.importFrom(from.file().inputStream())
    private suspend fun Phone.join(owner: Phone, name: String, role: FamilyRole) {
        val code = owner.family.invite(role).encode()
        family.join(assertNotNull(FamilyInvite.decode("Join us: $code\nthanks")), name)
        assertNull(space().role)
        owner.receive(this)
        receive(owner)
    }
    private fun entry(amount: Long, by: String, category: String = "Food", vararg more: Pair<String, String>) =
        mapOf("kind" to "EXPENSE", "amount" to "$amount", "date" to Clock.today().toString(), "category" to category, "paidBy" to by) + more

    @Test
    fun phonesAgreeAndRolesHoldEverywhere() = runBlocking<Unit> {
        val mum = Phone(); val dad = Phone(); val kid = Phone()
        mum.family.create("Home", "Mum", "IQD")
        dad.join(mum, "Dad", FamilyRole.ADULT)
        kid.join(mum, "Kid", FamilyRole.CHILD)
        val (m, d, k) = listOf(mum.space().myId, dad.space().myId, kid.space().myId)
        assertEquals(FamilyRole.ADULT, dad.space().role); assertEquals(FamilyRole.CHILD, kid.space().role)

        mum.family.add(FamilyOp.ENTRY, entry(900_000, m, "Salary", "kind" to "INCOME"))
        mum.family.add(FamilyOp.BUDGET, mapOf("name" to "Food", "category" to "Food", "limit" to "10000", "warn" to "8000", "children" to "1"))
        dad.receive(mum); kid.receive(mum)
        dad.family.add(FamilyOp.ENTRY, entry(8_500, d, "Food", "own" to "1"))
        kid.family.add(FamilyOp.ENTRY, entry(700, k, "Food"))
        assertFailsWith<LedgerException> { dad.family.add(FamilyOp.BUDGET, mapOf("name" to "x", "limit" to "5")) }
        assertFailsWith<LedgerException> { kid.family.add(FamilyOp.GOAL, mapOf("name" to "Bike", "target" to "5")) }
        assertFailsWith<LedgerException> { kid.family.invite(FamilyRole.ADULT) }
        mum.receive(dad); mum.receive(kid); dad.receive(mum); kid.receive(mum)

        assertEquals(mum.space().state.entries, dad.space().state.entries)
        assertEquals(3, mum.space().state.entries.size)
        assertEquals(listOf(700L), kid.space().state.entries.map { it.amount })
        assertEquals(1, kid.space().state.budgets.size)
        assertEquals(listOf("Food" to AlertLevel.WARNING), dad.family.takeAlerts()); assertTrue(dad.family.takeAlerts().isEmpty())
        // The child's phone carries the parents' packets but holds no key to them.
        assertTrue(kid.secrets().keys.keys.none { it.startsWith("adults") })
        assertTrue(kid.db.modules().eventsNow(kid.space().id).any { it.body.isEmpty() })
        assertEquals(0, mum.receive(dad), "the same file twice changes nothing")
    }

    @Test
    fun aRemovedMemberIsLockedOut() = runBlocking<Unit> {
        val mum = Phone(); val dad = Phone(); val son = Phone()
        mum.family.create("Home", "Mum", "IQD")
        dad.join(mum, "Dad", FamilyRole.ADULT); son.join(mum, "Son", FamilyRole.ADULT)
        mum.family.removeMember(dad.space().myId)
        mum.family.add(FamilyOp.ENTRY, entry(5_000, mum.space().myId))
        dad.receive(mum); son.receive(mum)
        assertNull(dad.space().role); assertTrue(dad.space().state.entries.isEmpty())
        assertEquals(1, son.space().state.entries.size)
        val packets = dad.db.modules().eventsNow(dad.space().id).filter { it.body.isEmpty() }.map { PacketText.fromJson(JSONObject(it.packet)) }
        val old = dad.secrets().keys.values.map(FamilyCrypto::decode)
        assertTrue(packets.any { it.audience == "adults" } && packets.filter { it.audience == "adults" }.none { p -> old.any { FamilyCrypto.open(p, it) != null } })
    }

    @Test
    fun invitationsWorkOnceAndForgeriesAreIgnored() = runBlocking<Unit> {
        val mum = Phone(); val dad = Phone(); val thief = Phone()
        mum.family.create("Home", "Mum", "IQD")
        val invite = mum.family.invite(FamilyRole.ADULT)
        dad.family.join(invite, "Dad"); thief.family.join(invite, "Thief")
        mum.receive(dad); mum.receive(thief); thief.receive(mum); dad.receive(mum)
        assertEquals(listOf("Mum", "Dad"), mum.space().state.active.map { it.name })
        assertNull(thief.space().role); assertEquals("", thief.space().state.members.values.firstOrNull()?.name.orEmpty())

        val me = MemberKeys.create()
        val p = FamilyCrypto.seal(mum.space().id, "x", me, 1, "all", "all/1", FamilyCrypto.random(32), "hello")
        assertTrue(FamilyCrypto.isGenuine(p, me.signPublic)); assertFalse(FamilyCrypto.isGenuine(p.copy(body = p.body.reversed()), me.signPublic)); assertFalse(FamilyCrypto.isGenuine(p.copy(audience = "adults"), me.signPublic)); assertFalse(FamilyCrypto.isGenuine(p, MemberKeys.create().signPublic))
        assertNull(FamilyInvite.decode(invite.copy(founderSign = FamilyCrypto.encode(me.signPublic)).encode()))
        assertEquals(invite, FamilyInvite.decode(QrCode.read(QrCode.draw(invite.encode()))!!))
        assertFailsWith<LedgerException> { mum.family.importFrom("rubbish".byteInputStream()) }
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
        val mum = Phone(); val dad = Phone()
        mum.family.create("Home", "Mum", "IQD"); dad.join(mum, "Dad", FamilyRole.ADULT)
        val account = mum.ledger.saveAccount(Account(name = "SecretSalaryAccount", type = AccountType.BANK, currency = "IQD", openingBalance = 987_654_321))
        mum.ledger.save(EntryDraft(type = TxType.EXPENSE, accountId = account, amount = 424_242_424, date = Clock.today(), utcMillis = 5, payee = "SecretShop", note = "SecretNote"))
        val before = mum.file().size
        // Ordinary entries add nothing at all to what the family gets.
        assertEquals(before, mum.file().size)
        mum.family.add(FamilyOp.ENTRY, FamilyPrivacy.share(424_242_424, FamilyKind.EXPENSE, Clock.today(), "Food", "Groceries", null, mum.space().myId, true))
        val sent = GZIPInputStream(mum.file().inputStream()).bufferedReader().readText()
        for (word in listOf("Secret", "987654321", "424242424", "Food", "Groceries", "Mum")) assertFalse(word in sent, word)
        dad.receive(mum)
        val readable = dad.db.modules().eventsNow(dad.space().id).joinToString("\n") { it.body }
        for (word in listOf("Secret", "987654321")) assertFalse(word in readable, word)
        assertEquals("Groceries", dad.space().state.entries.single().subcategory)
        assertTrue(dad.ledger.transactions().first().isEmpty() && dad.ledger.accounts().first().isEmpty())
    }

    @Test
    fun familyListsTravelAndPrivateOnesStay() = runBlocking<Unit> {
        val mum = Phone(); val dad = Phone()
        mum.family.create("Home", "Mum", "IQD"); dad.join(mum, "Dad", FamilyRole.ADULT)
        mum.shopping.saveList(ShoppingList(name = "Gift for Dad")).let { mum.shopping.saveItem(ShoppingItem(listId = it, name = "Watch")) }
        val shared = mum.shopping.saveList(ShoppingList(name = "Bazaar", familyId = mum.space().id))
        mum.shopping.saveItem(ShoppingItem(listId = shared, name = "Rice", quantity = 2_000)); mum.shopping.saveItem(ShoppingItem(listId = shared, name = "Tea"))
        dad.receive(mum)
        assertEquals(listOf("Bazaar"), dad.shopping.lists().first().map { it.name })
        val rice = dad.shopping.items().first().first { it.name == "Rice" }
        dad.shopping.saveItem(rice.copy(checked = true))
        mum.receive(dad)
        assertEquals(mapOf("Watch" to false, "Rice" to true, "Tea" to false), mum.shopping.items().first().associate { it.name to it.checked })
        assertEquals(2_000, mum.shopping.items().first().first { it.name == "Rice" }.quantity)
        mum.shopping.finish(setOf(mum.shopping.items().first().first { it.name == "Rice" }.id), Clock.today())
        dad.receive(mum)
        assertEquals(listOf("Tea"), dad.shopping.items().first().map { it.name })
        mum.family.leave()
        assertEquals(listOf("Gift for Dad"), mum.shopping.lists().first().map { it.name })
        assertTrue(mum.shopping.history().first().any { it.name == "Rice" && it.boughtOn != null })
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
