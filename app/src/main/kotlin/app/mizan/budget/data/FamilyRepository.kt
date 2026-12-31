package app.mizan.budget.data

import androidx.room.withTransaction
import app.mizan.budget.account.AccountHttp
import app.mizan.budget.family.FamilyCrypto
import app.mizan.budget.family.FamilySecrets
import app.mizan.budget.family.FamilyServer
import app.mizan.budget.family.Greeting
import app.mizan.budget.family.MemberKeys
import app.mizan.budget.family.PacketText
import app.mizan.budget.family.PendingInvite
import app.mizan.budget.family.SeqTakenException
import app.mizan.core.data.FamilyAccess
import app.mizan.core.data.FamilyHead
import app.mizan.core.data.FamilyPacket
import app.mizan.core.data.FamilySpace
import app.mizan.core.data.FamilySyncRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.FamilyShoppingItem
import app.mizan.core.domain.Kids
import app.mizan.core.domain.Audience
import app.mizan.core.domain.FamilyCodec
import app.mizan.core.domain.FamilyEvent
import app.mizan.core.domain.FamilyLink
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.FamilyPrivacy
import app.mizan.core.domain.FamilyReducer
import app.mizan.core.domain.FamilyReport
import app.mizan.core.domain.FamilyState
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingSort
import app.mizan.core.math.AlertLevel
import app.mizan.core.math.FamilyAction
import app.mizan.core.math.FamilyRole
import app.mizan.core.math.FamilyRules
import app.mizan.core.math.TimeRanges
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The family space on this phone. It knows nothing about the personal ledger: whatever is shared arrives here as the
 * few named fields of a [FamilyOp]. Everything that leaves the phone is signed and encrypted first.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FamilyRepository(
    private val db: MizanDatabase,
    private val http: AccountHttp = AccountHttp.SECURE,
    /** Address and public key of the server, or nothing when this build has none. */
    private val address: suspend () -> String = { "" },
    private val onChange: () -> Unit = {},
) : FamilySyncRepository {
    private val dao = db.modules()
    private val lock = Mutex()

    /** An invitation that was tapped in a chat or scanned with another app. */
    val arrived = MutableStateFlow<String?>(null)

    override val space: Flow<FamilySpace?> = dao.group().flatMapLatest { g ->
        if (g == null) flowOf(null) else {
            val people = combine(dao.members(g.id), dao.waiting(g.id), dao.kids(g.id)) { m, w, k -> Triple(m, w, k) }
            combine(people, dao.entries(g.id), dao.contributions(g.id), dao.budgets(g.id), dao.goals(g.id)) { (m, waiting, kids), e, c, b, goals ->
                val members = m.associate { it.id to it.toDomain() }
                val secrets = FamilySecrets.fromJson(g.secrets)
                val state = FamilyState(
                    g.name, g.currency, g.founder, g.color, g.icon, members, m.mapNotNull { x -> x.agreedBps?.let { x.id to it } }.toMap(), e.map { it.toDomain() }, c.map { it.toDomain() }, b.map { it.toDomain() }, goals.map { it.toDomain() }, items = kids.mapNotNull { i -> i.sharedId?.let { FamilyShoppingItem(it, Kids.LIST, i.toDomain()) } },
                )
                FamilySpace(g.id, g.myId, state, members[g.myId]?.takeIf { it.active }?.role, g.demo, secrets.linked, if (!g.demo && g.service.isEmpty() && g.myId != g.founder) FamilyAccess.OLD else secrets.access, if (g.demo) 0 else waiting, g.lastSync)
            }
        }
    }.flowOn(Dispatchers.IO)

    override val families: Flow<List<FamilyHead>> = combine(dao.groups(), dao.allMembers()) { l, people ->
        val open = l.sortedWith(compareByDescending<FamilyGroupEntity> { it.opened }.thenByDescending { it.createdAt }.thenBy { it.id }).firstOrNull()?.id
        l.map { g -> FamilyHead(g.id, g.name, g.currency, g.color, g.icon, g.demo, access(g), g.id == open, people.firstOrNull { it.familyId == g.id && it.id == g.myId && it.active }?.role) }
    }.flowOn(Dispatchers.IO)

    private fun access(g: FamilyGroupEntity) = if (!g.demo && g.service.isEmpty() && g.myId != g.founder) FamilyAccess.OLD else FamilySecrets.fromJson(g.secrets).access

    /** Shows another family. Nothing of the one before is closed or changed. */
    override suspend fun open(familyId: String) = lock.withLock { show(familyId) }
    private suspend fun show(id: String) { dao.openGroup(id, maxOf(Clock.now(), (dao.firstGroup()?.opened ?: 0) + 1)) }

    /** Works without a connection. The family reaches the server with the next [sync]. */
    override suspend fun create(name: String, myName: String, currency: String): String = create(name, myName, currency, 0, "")
    suspend fun create(name: String, myName: String, currency: String, color: Int, icon: String): String { closeDemo(); return found(name, myName, currency, demo = false, color, icon).also { onChange() } }
    /** The example makes room for a real family. */
    private suspend fun closeDemo() { for (g in dao.allGroups()) if (g.demo) lock.withLock { drop(g.id) } }

    private suspend fun found(name: String, myName: String, currency: String, demo: Boolean, color: Int = 0, icon: String = ""): String = lock.withLock {
        if (name.isBlank() || myName.isBlank()) throw LedgerException("Give it a name.")
        val me = MemberKeys.create()
        val id = FamilyCrypto.familyId(me.id)
        val secrets = FamilySecrets(mapOf(me.id to me), FamilyCrypto.encode(me.signPublic), FamilyCrypto.encode(me.boxPublic)).withNewKey(Audience.ALL).withNewKey(Audience.ADULTS)
        dao.upsertGroup(FamilyGroupEntity(id, name.trim(), currency, me.id, me.id, secrets.toJson(), if (demo) "" else SERVER, 0, 0, demo, Clock.now()))
        show(id)
        write(id, FamilyOp.FAMILY, "family", mapOf("name" to name.trim(), "currency" to currency))
        write(id, FamilyOp.MEMBER, me.id, memberFields(myName, FamilyRole.OWNER, me))
        if (color != 0 || icon.isNotEmpty()) write(id, FamilyOp.FAMILY, "family", mapOf("color" to "$color", "icon" to icon))
        id
    }

    private fun memberFields(name: String, role: FamilyRole, keys: MemberKeys, allowance: Long? = null) = buildMap {
        put("name", name.trim()); put("role", role.name); put("sign", FamilyCrypto.encode(keys.signPublic)); put("box", FamilyCrypto.encode(keys.boxPublic)); put("from", "0")
        allowance?.let { put("allowance", "$it") }
    }

    /** A pretend family with three people on one phone. It is never synchronized and can be thrown away at any time. */
    suspend fun createDemo(name: String, names: List<String>, currency: String): String {
        val id = found(name, names[0], currency, demo = true)
        lock.withLock {
            for ((n, role) in listOf(names[1] to FamilyRole.ADULT, names[2] to FamilyRole.CHILD)) {
                val keys = MemberKeys.create()
                changeSecrets(id) { s -> s.copy(members = s.members + (keys.id to keys)).let { if (role == FamilyRole.CHILD) it.withNewKey(Audience.child(keys.id)) else it } }
                write(id, FamilyOp.MEMBER, keys.id, memberFields(n, role, keys))
            }
        }
        return id
    }

    /** Demo only: look at the family through another member's eyes. */
    suspend fun actAs(memberId: String) = lock.withLock {
        val g = group()
        if (!g.demo || memberId !in FamilySecrets.fromJson(g.secrets).members) return@withLock
        dao.upsertGroup(g.copy(myId = memberId))
        rebuild(g.id)
    }

    private suspend fun group(id: String? = null): FamilyGroupEntity = (if (id == null) dao.firstGroup() else dao.groupNow(id)) ?: throw LedgerException("There is no family yet.")
    private suspend fun changeSecrets(id: String, change: (FamilySecrets) -> FamilySecrets) {
        val g = dao.groupNow(id)!!
        dao.upsertGroup(g.copy(secrets = change(FamilySecrets.fromJson(g.secrets)).toJson()))
    }

    override suspend fun record(op: FamilyOp, target: String, fields: Map<String, String>, familyId: String?): String = lock.withLock { write(group(familyId).id, op, target, fields) }.also { onChange() }
    suspend fun record(op: FamilyOp, target: String): String = record(op, target, emptyMap())
    /** A line for a child: a chore, a reward or a rule. */
    suspend fun forKid(target: String, fields: Map<String, String>) {
        if (dao.sharedList(localId(group().id, Kids.LIST)) == null) record(FamilyOp.LIST, Kids.LIST, mapOf("name" to "Kids"))
        record(FamilyOp.ITEM, target, fields)
    }
    suspend fun add(op: FamilyOp, fields: Map<String, String>, familyId: String? = null): String = UUID.randomUUID().toString().also { record(op, it, fields, familyId) }

    private suspend fun readable(familyId: String): List<FamilyEvent> = dao.eventsNow(familyId).mapNotNull { FamilyCodec.decode(it.body) }

    private suspend fun write(familyId: String, op: FamilyOp, target: String, fields: Map<String, String>): String = withContext(Dispatchers.Default) {
        val g = dao.groupNow(familyId)!!
        val secrets = FamilySecrets.fromJson(g.secrets)
        val me = secrets.members[g.myId] ?: throw LedgerException("You are no longer part of this family.")
        val rows = dao.eventsNow(familyId)
        val events = rows.mapNotNull { FamilyCodec.decode(it.body) }
        val state = FamilyReducer.reduce(events, g.founder)
        val audience = FamilyPrivacy.audience(op, target, fields, me.id, state)
        val seq = (rows.filter { it.author == me.id }.maxOfOrNull { it.seq } ?: 0) + 1
        val event = FamilyEvent(UUID.randomUUID().toString(), me.id, seq, (rows.maxOfOrNull { it.clock } ?: 0) + 1, Clock.now(), op, target, audience, fields)
        // The same rules that run on every other phone decide here, so a refused change is never even stored.
        if (FamilyReducer.reduce(events + event, g.founder).refused > state.refused) throw LedgerException("Your role in the family does not allow this.")
        val (keyId, key) = secrets.current(audience) ?: throw LedgerException("The family keys have not arrived yet. Sync first.")
        val body = FamilyCodec.encode(event)
        store(g, event, body, FamilyCrypto.seal(familyId, event.id, me, seq, audience, keyId, key, body))
        rebuild(familyId)
        event.id
    }

    private suspend fun store(g: FamilyGroupEntity, e: FamilyEvent, body: String, p: FamilyPacket) {
        dao.insertEvents(listOf(FamilyEventEntity(e.id, g.id, e.author, e.seq, e.clock, body, PacketText.toJson(p).toString(), sent = g.demo)))
    }

    // ---- Members -------------------------------------------------------------------------------------------------

    /**
     * An invitation that works at once, also while this phone is off. The owner's signed event tells the family what role the
     * bearer gets, and the server hands out the locked keys to the first one who brings the token.
     */
    suspend fun invite(role: FamilyRole, fresh: Boolean = false): FamilyLink = lock.withLock {
        val id = group().also(::mustBeFounder).id
        exchange(id)
        val g = group(id)
        val used = readable(g.id).filter { it.op == FamilyOp.HELLO }.map { it.target }.toSet()
        val open = FamilySecrets.fromJson(g.secrets).invites.filter { it.id !in used && it.expires > Clock.now() + 3_600_000 }
        open.firstOrNull { it.role == role }?.takeIf { !fresh }?.let { return@withLock FamilyLink(g.id, it.token, it.key, it.expires) }
        val key = FamilyCrypto.random(32)
        val invite = PendingInvite(UUID.randomUUID().toString(), FamilyCrypto.encode(FamilyCrypto.random(16)), FamilyCrypto.encode(key), role, (Clock.now() / 1_000 + INVITE_DAYS * 86_400L) * 1_000)
        val secrets = FamilySecrets.fromJson(g.secrets)
        val (adultsId, adultsKey) = secrets.current(Audience.ADULTS)!!
        write(g.id, FamilyOp.INVITE, invite.id, mapOf("role" to role.name, "key" to FamilyCrypto.encode(FamilyCrypto.inviteSigner(key).publicKey), "expires" to "${invite.expires}", "adults" to adultsId.substringAfterLast('/')))
        // The event has to be there before anybody can answer it.
        exchange(g.id)
        val keys = JSONObject(secrets.keys.filterKeys { k -> role != FamilyRole.CHILD || k.substringBeforeLast('/') == Audience.ALL } as Map<*, *>)
        val content = JSONObject().put("invite", invite.id).put("name", g.name).put("currency", g.currency).put("sign", secrets.founderSign).put("box", secrets.founderBox).put("keys", keys)
        if (role == FamilyRole.CHILD) content.put("child", FamilyCrypto.encode(FamilyCrypto.childKey(adultsKey, invite.id)))
        online(g) { it.invite(g.id, invite.token, role, FamilyCrypto.wrap(key, g.id, content.toString()), invite.expires) }
        changeSecrets(g.id) { x -> x.copy(invites = open.filter { it.role != role || !fresh } + invite) }
        FamilyLink(g.id, invite.token, invite.key, invite.expires)
    }

    /** Every open invitation stops working, whoever has it. */
    suspend fun revokeInvites() = lock.withLock {
        val g = group()
        mustBeFounder(g)
        online(g) { it.revoke(g.id) }
        changeSecrets(g.id) { it.copy(invites = emptyList()) }
    }

    private class Joining(val link: FamilyLink, val me: MemberKeys, var session: JSONObject)
    /** Kept until it worked, because an invitation counts for one phone only. */
    private var joining: Joining? = null

    /** One tap: the server checks the invitation, this phone becomes a member and fetches everything the family has. */
    suspend fun join(text: String, myName: String): String {
        val link = link(text)
        if (myName.isBlank()) throw LedgerException("Give it a name.")
        closeDemo()
        lock.withLock {
            dao.groupNow(link.familyId)?.let { if (access(it) == FamilyAccess.OPEN) throw LedgerException("You are in this family already."); drop(it.id) }
            val j = joining?.takeIf { it.link == link } ?: Joining(link, MemberKeys.create(), JSONObject()).also { joining = it }
            val server = FamilyServer(address(), http, j.session, { j.session = it })
            val (role, wrapped) = server.join(link.familyId, link.token, j.me.id, FamilyCrypto.phoneSecret(j.me, link.familyId))
            val key = FamilyCrypto.decode(link.key)
            val o = FamilyCrypto.unwrap(key, link.familyId, wrapped)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: throw LedgerException(DAMAGED)
            val founder = FamilyCrypto.memberId(FamilyCrypto.decode(o.getString("sign")))
            // The number of the family is made from the owner's key, so nobody can slip in another owner.
            if (FamilyCrypto.familyId(founder) != link.familyId) throw LedgerException(DAMAGED)
            val given = o.getJSONObject("keys").let { k -> k.keys().asSequence().associateWith { k.getString(it) } }
            val keys = if (role == FamilyRole.CHILD) given + ("${Audience.child(j.me.id)}/1" to o.getString("child")) else given
            val invite = o.getString("invite")
            val secrets = FamilySecrets(mapOf(j.me.id to j.me), o.getString("sign"), o.getString("box"), keys, session = j.session.toString(), linked = true, greeting = Greeting(invite, myName.trim(), FamilyCrypto.prove(key, link.familyId, invite, j.me)))
            dao.upsertGroup(FamilyGroupEntity(link.familyId, o.getString("name"), o.getString("currency"), founder, j.me.id, secrets.toJson(), SERVER, 0, 0, false, Clock.now()))
            show(link.familyId)
            joining = null
            arrived.value = null
            // From here on this phone is in. If the connection breaks now, the next sync goes on.
            try { exchange(link.familyId) } catch (_: IOException) { }
        }
        onChange()
        return link.familyId
    }

    /** A new member tells the family who it is. Everything it wrote from now on hangs on this first event. */
    private suspend fun greet(id: String) {
        val g = group(id)
        val hello = FamilySecrets.fromJson(g.secrets).let { s -> s.greeting?.let { it to s.members.getValue(g.myId) } } ?: return
        val (x, me) = hello
        if (dao.eventsNow(g.id).none { it.author == me.id }) write(g.id, FamilyOp.HELLO, x.invite, mapOf("name" to x.name, "sign" to FamilyCrypto.encode(me.signPublic), "box" to FamilyCrypto.encode(me.boxPublic), "proof" to x.proof))
        changeSecrets(g.id) { it.copy(greeting = null) }
    }

    private suspend fun handOverKeys(familyId: String, memberId: String, role: FamilyRole) {
        val g = dao.groupNow(familyId)!!
        val secrets = FamilySecrets.fromJson(g.secrets)
        val me = secrets.members.getValue(g.founder)
        val member = FamilyReducer.reduce(readable(familyId), g.founder).members[memberId] ?: return
        val keys = secrets.keys.filterKeys { k -> Audience.includes(k.substringBeforeLast('/'), memberId, role) }
        val rows = dao.eventsNow(familyId)
        val seq = (rows.filter { it.author == me.id }.maxOfOrNull { it.seq } ?: 0) + 1
        val id = UUID.randomUUID().toString()
        val p = FamilyCrypto.sealFor(familyId, id, me, seq, KEYS + memberId, FamilyCrypto.decode(member.boxKey), JSONObject(keys as Map<*, *>).toString())
        dao.insertEvents(listOf(FamilyEventEntity(id, familyId, me.id, seq, 0, "", PacketText.toJson(p).toString(), sent = g.demo)))
    }

    suspend fun changeMember(memberId: String, name: String, role: FamilyRole, allowance: Long?) {
        lock.withLock {
            val g = group()
            mustBeFounder(g)
            val old = FamilyReducer.reduce(readable(g.id), g.founder).members[memberId] ?: return@withLock
            val last = dao.eventsNow(g.id).filter { it.author == memberId }.maxOfOrNull { it.seq } ?: 0
            if (role == FamilyRole.CHILD && old.role != FamilyRole.CHILD) changeSecrets(g.id) { it.withNewKey(Audience.child(memberId)) }
            if (old.role != role) online(g) { it.setRole(g.id, memberId, role) }
            write(g.id, FamilyOp.MEMBER, memberId, buildMap { put("name", name.trim()); put("role", role.name); put("sign", old.signKey); put("box", old.boxKey); put("from", "${last + 1}"); allowance?.let { put("allowance", "$it") } })
            // Someone who becomes a child must not read what the adults write from now on.
            if (old.role == FamilyRole.ADULT && role == FamilyRole.CHILD) renewKeys(g.id) else if (old.role != role) handOverKeys(g.id, memberId, role)
        }
        onChange()
    }

    suspend fun removeMember(memberId: String) {
        lock.withLock {
            val g = group()
            mustBeFounder(g)
            val last = dao.eventsNow(g.id).filter { it.author == memberId }.maxOfOrNull { it.seq } ?: 0
            // The server shuts the door first. Without a connection nothing changes, so nobody believes it did.
            online(g) { it.remove(g.id, memberId) }
            write(g.id, FamilyOp.REMOVE, memberId, mapOf("last" to "$last"))
            renewKeys(g.id)
        }
        onChange()
    }

    /** New keys for everyone who is still here, so a former member cannot read anything written later. */
    private suspend fun renewKeys(familyId: String) {
        val g = dao.groupNow(familyId)!!
        val left = FamilyReducer.reduce(readable(familyId), g.founder).active
        changeSecrets(familyId) { s -> (listOf(Audience.ALL, Audience.ADULTS) + left.filter { it.role == FamilyRole.CHILD }.map { Audience.child(it.id) }).fold(s) { acc, a -> acc.withNewKey(a) } }
        for (m in left) if (m.id != g.founder) handOverKeys(familyId, m.id, m.role)
        // Open invitations carry the old keys.
        if (FamilySecrets.fromJson(g.secrets).invites.isNotEmpty()) { online(dao.groupNow(familyId)!!) { it.revoke(familyId) }; changeSecrets(familyId) { it.copy(invites = emptyList()) } }
    }

    private fun mustBeFounder(g: FamilyGroupEntity) { if (g.myId != g.founder) throw LedgerException("Your role in the family does not allow this.") }

    /** The others see it at once. When the owner leaves, the family is deleted for everybody. */
    override suspend fun leave() = lock.withLock {
        val g = group()
        val secrets = FamilySecrets.fromJson(g.secrets)
        if (!g.demo && secrets.linked && secrets.access == FamilyAccess.OPEN) {
            if (g.myId != g.founder) { exchange(g.id); if (dao.eventsNow(g.id).any { it.author == g.myId }) write(g.id, FamilyOp.LEAVE, g.myId, emptyMap()); exchange(g.id) }
            online(g) { it.leave(g.id) }
        }
        drop(g.id)
    }

    /** Takes one family off this phone. The others stay as they are. */
    private suspend fun drop(id: String) = db.withTransaction {
        for (l in dao.familyLists(id)) { dao.deleteOpenItemsOf(l.id); dao.deleteList(l.id) }
        dao.deleteGroup(id)
    }

    // ---- Over the internet --------------------------------------------------------------------------------------

    private suspend fun server(g: FamilyGroupEntity): FamilyServer {
        val secrets = FamilySecrets.fromJson(g.secrets)
        val me = secrets.members.getValue(g.myId)
        return FamilyServer(address(), http, JSONObject(secrets.session), { session -> changeSecrets(g.id) { it.copy(session = session.toString()) } }) { s -> if (secrets.linked) s.reclaim(g.id, me.id, FamilyCrypto.phoneSecret(me, g.id)) }
    }

    /** For things that make no sense later, such as shutting somebody out. */
    private suspend fun <T> online(g: FamilyGroupEntity, block: suspend (FamilyServer) -> T): T = try { block(server(g)) } catch (e: IOException) { throw LedgerException("This needs an internet connection. Connect and try again.") }

    /** What the live connection needs, or nothing while there is no family on the server. */
    suspend fun liveLine(id: String? = null): LiveLine? = (if (id == null) dao.firstGroup() else dao.groupNow(id))?.takeIf { !it.demo }?.let { g ->
        val secrets = FamilySecrets.fromJson(g.secrets)
        if (!secrets.linked || secrets.access != FamilyAccess.OPEN) null else server(g).let { LiveLine(it.socketAddress(), it.token(), g.id) }
    }
    class LiveLine(val address: String, val token: String, val familyId: String)

    /** False when there is nothing to sync. Network errors are passed on, so the caller can try again later. */
    suspend fun sync(id: String): Boolean = lock.withLock { withContext(Dispatchers.IO) { exchange(id) } }
    suspend fun ids(): List<String> = dao.allGroups().map { it.id }
    /** Every family by itself: what stops one of them does not stop the next. The first problem is passed on at the end. */
    override suspend fun sync(): Boolean {
        val results = ids().map { runCatching { sync(it) }.onFailure { e -> if (e is kotlinx.coroutines.CancellationException) throw e } }
        results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        return results.any { it.getOrDefault(false) }
    }

    /** The first contact, then everything new from the others, then everything new from here. */
    private suspend fun exchange(id: String): Boolean {
        val first = dao.groupNow(id) ?: return false
        if (first.demo) return false
        if (first.service.isEmpty()) { if (first.myId != first.founder) return false; moveOnline(first) }
        val g = group(id)
        val secrets = FamilySecrets.fromJson(g.secrets)
        if (secrets.access != FamilyAccess.OPEN) return false
        val s = server(g)
        if (!secrets.linked) {
            s.create(g.id, g.myId, FamilyCrypto.phoneSecret(secrets.members.getValue(g.myId), g.id))
            changeSecrets(g.id) { it.copy(linked = true) }
        }
        if (!pull(g.id, s)) return false
        greet(g.id)
        try { push(g.id, s) } catch (e: SeqTakenException) { renumber(g.id, dao.eventsNow(g.id).filter { it.author == g.myId }.maxOf { it.seq }); push(g.id, s) }
        dao.upsertGroup(dao.groupNow(g.id)!!.copy(lastSync = Clock.now()))
        return true
    }

    /** A family from before version 1.10, when phones exchanged files. The owner's phone brings it to the server. */
    private suspend fun moveOnline(g: FamilyGroupEntity) {
        dao.markUnsent(g.id, g.myId)
        // Packets of others cannot be sent in their name.
        dao.markSent(dao.unsent(g.id).filter { it.author != g.myId }.map { it.id })
        dao.upsertGroup(g.copy(service = SERVER, cursor = 0))
    }

    private suspend fun push(id: String, s: FamilyServer) {
        val me = group(id).myId
        for (page in dao.unsent(id).filter { it.author == me }.chunked(100)) {
            s.push(page.map { PacketText.fromJson(JSONObject(it.packet)) })
            dao.markSent(page.map { it.id })
        }
    }

    private suspend fun pull(id: String, s: FamilyServer): Boolean {
        while (true) {
            val before = dao.groupNow(id)!!.cursor
            val page = s.pull(id, before)
            if (page.role == null || page.role == "REMOVED") {
                val access = if (page.role == null) FamilyAccess.GONE else FamilyAccess.REMOVED
                changeSecrets(id) { it.copy(access = access) }
                return false
            }
            if (page.packets.isEmpty()) return true
            accept(id, page.packets)
            dao.upsertGroup(dao.groupNow(id)!!.copy(cursor = page.cursor))
        }
    }

    /** Gives what was not sent yet new numbers behind [last]. Needed when a backup of this member is used on two phones. */
    private suspend fun renumber(familyId: String, last: Long) {
        val g = dao.groupNow(familyId)!!
        val secrets = FamilySecrets.fromJson(g.secrets)
        val me = secrets.members[g.myId] ?: return
        var next = last + 1
        val renewed = ArrayList<FamilyEventEntity>(); val lost = ArrayList<String>()
        for (row in dao.unsent(familyId).filter { it.author == g.myId }) {
            val e = FamilyCodec.decode(row.body)?.copy(seq = next)
            val key = e?.let { secrets.current(it.audience) }
            lost += row.id
            if (e == null || key == null) continue
            val body = FamilyCodec.encode(e)
            renewed += row.copy(seq = next++, body = body, packet = PacketText.toJson(FamilyCrypto.seal(familyId, e.id, me, e.seq, e.audience, key.first, key.second, body)).toString())
        }
        db.withTransaction { dao.dropEvents(lost); dao.insertEvents(renewed) }
    }

    /** The family entry made from a private one. Only this phone can tell that the two belong together. */
    suspend fun sharedIdOf(transactionId: Long, familyId: String? = null): String? = (if (familyId == null) dao.firstGroup() else dao.groupNow(familyId))?.let { g ->
        FamilySecrets.fromJson(g.secrets).members[g.myId]?.let { "s" + FamilyCrypto.hash(it.sign + "$transactionId".toByteArray()).take(30) }
    }
    /** Who I am in that family. It is somebody else in every one. */
    suspend fun me(familyId: String): String = group(familyId).myId
    /** The families that know this private entry, with its number there. */
    suspend fun sharedIn(transactionId: Long): Map<String, String> = dao.allGroups().mapNotNull { g -> sharedIdOf(transactionId, g.id)?.takeIf { id -> readable(g.id).any { it.target == id } }?.let { g.id to it } }.toMap()

    /** Takes in packets from the server. Nothing is believed before its signature fits a member of the family. */
    private suspend fun accept(familyId: String, packets: List<FamilyPacket>) {
        val g = dao.groupNow(familyId)!!
        val rows = dao.eventsNow(familyId)
        val known = rows.map { it.id }.toSet()
        val fresh = packets.filter { it.familyId == familyId && it.id !in known }
        // Another phone with a copy of this member wrote on. What waits here moves behind it.
        val waiting = rows.filter { it.author == g.myId && !it.sent }.map { it.seq }.toSet()
        if (fresh.any { it.author == g.myId && it.seq in waiting }) renumber(familyId, maxOf(rows.filter { it.author == g.myId }.maxOf { it.seq }, fresh.filter { it.author == g.myId }.maxOf { it.seq }))
        // The owner's packets come first, because they bring keys and invitations, and then the greetings that answer them.
        val (owner, others) = fresh.partition { it.author == g.founder }
        take(familyId, owner.sortedBy { it.seq })
        val (hello, rest) = others.partition { it.seq == 1L }
        welcome(familyId, hello)
        take(familyId, (rest + hello).sortedBy { it.seq })
        rebuild(familyId)
    }

    /** Lets in whoever proves to have held an invitation of the owner. */
    private suspend fun welcome(familyId: String, packets: List<FamilyPacket>) {
        if (packets.isEmpty()) return
        val g = dao.groupNow(familyId)!!
        val secrets = FamilySecrets.fromJson(g.secrets)
        val invites = readable(familyId).filter { it.op == FamilyOp.INVITE && it.author == g.founder }.associateBy { it.target }
        val rows = ArrayList<FamilyEventEntity>()
        for (p in packets) {
            val key = secrets.keys[p.keyId]?.takeIf { p.audience == Audience.ALL && p.keyId.substringBeforeLast('/') == Audience.ALL } ?: continue
            val text = FamilyCrypto.open(p, FamilyCrypto.decode(key)) ?: continue
            val e = FamilyCodec.decode(text)?.takeIf { it.op == FamilyOp.HELLO && it.id == p.id && it.author == p.author && it.seq == 1L && it.audience == p.audience } ?: continue
            val invite = invites[e.target] ?: continue
            val sign = e.fields["sign"].orEmpty(); val box = e.fields["box"].orEmpty()
            if (runCatching { FamilyCrypto.decode(box).size }.getOrDefault(0) != 32) continue
            if (!FamilyCrypto.isGenuine(p, runCatching { FamilyCrypto.decode(sign) }.getOrNull() ?: continue)) continue
            if (!FamilyCrypto.proven(e.fields["proof"].orEmpty(), invite.fields["key"].orEmpty(), familyId, e.target, p.author, sign, box)) continue
            rows += FamilyEventEntity(p.id, familyId, p.author, p.seq, e.clock, text, PacketText.toJson(p).toString(), sent = true)
        }
        dao.insertEvents(rows)
        childKeys(familyId)
    }

    /** The adults' phones work out the key of a child that has just joined. */
    private suspend fun childKeys(familyId: String) {
        val g = dao.groupNow(familyId)!!
        val secrets = FamilySecrets.fromJson(g.secrets)
        val events = readable(familyId)
        val invites = events.filter { it.op == FamilyOp.INVITE && it.author == g.founder && it.fields["role"] == FamilyRole.CHILD.name }.associateBy { it.target }
        val found = events.filter { it.op == FamilyOp.HELLO && it.target in invites }.mapNotNull { e ->
            val id = "${Audience.child(e.author)}/1"
            val adults = secrets.keys["${Audience.ADULTS}/${invites.getValue(e.target).fields["adults"]}"]
            if (id in secrets.keys || adults == null) null else id to FamilyCrypto.encode(FamilyCrypto.childKey(FamilyCrypto.decode(adults), e.target))
        }
        if (found.isNotEmpty()) changeSecrets(familyId) { it.copy(keys = it.keys + found) }
    }

    private suspend fun take(familyId: String, packets: List<FamilyPacket>) {
        if (packets.isNotEmpty()) {
            val g = dao.groupNow(familyId)!!
            val signers = FamilyReducer.reduce(readable(familyId), g.founder).members.mapValues { it.value.signKey } + (g.founder to FamilySecrets.fromJson(g.secrets).founderSign)
            dao.insertEvents(packets.mapNotNull { p ->
                val signer = signers[p.author]?.let { runCatching { FamilyCrypto.decode(it) }.getOrNull() } ?: return@mapNotNull null
                if (FamilyCrypto.isGenuine(p, signer)) FamilyEventEntity(p.id, familyId, p.author, p.seq, 0, "", PacketText.toJson(p).toString(), sent = true) else null
            })
        }
        read(familyId)
    }

    /** Opens everything this phone has a key for. Runs twice, because the owner's packets may bring new keys. */
    private suspend fun read(familyId: String) = repeat(2) {
        val g = dao.groupNow(familyId)!!
        val secrets = FamilySecrets.fromJson(g.secrets)
        val me = secrets.members[g.myId] ?: return@repeat
        val found = HashMap<String, String>()
        for (row in dao.eventsNow(familyId)) if (row.body.isEmpty()) {
            val p = PacketText.fromJson(JSONObject(row.packet))
            if (p.audience == KEYS + me.id && p.author == g.founder) {
                val o = FamilyCrypto.openBox(p, me)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: continue
                for (k in o.keys()) if (k !in secrets.keys) found[k] = o.getString(k)
                continue
            }
            val key = secrets.keys[p.keyId]?.takeIf { p.keyId.substringBeforeLast('/') == p.audience } ?: continue
            val text = FamilyCrypto.open(p, FamilyCrypto.decode(key)) ?: continue
            // The readable part has to say the same as the signed envelope.
            val e = FamilyCodec.decode(text)?.takeIf { it.id == p.id && it.author == p.author && it.seq == p.seq && it.audience == p.audience } ?: continue
            dao.setBody(row.id, text, e.clock)
        }
        if (found.isNotEmpty()) changeSecrets(familyId) { it.copy(keys = it.keys + found) }
    }

    // ---- Tables -------------------------------------------------------------------------------------------------

    /** Replays the history and writes the result into the tables the screens read. */
    private suspend fun rebuild(familyId: String) = db.withTransaction {
        val g = dao.groupNow(familyId) ?: return@withTransaction
        val state = FamilyPrivacy.viewFor(FamilyReducer.reduce(readable(familyId), g.founder), g.myId)
        if (state.name.isNotEmpty()) dao.upsertGroup(g.copy(name = state.name, currency = state.currency, color = state.color, icon = state.icon))
        dao.clearMembers(familyId); dao.insertMembers(state.members.values.map { it.toEntity(familyId, state.split[it.id]) })
        dao.clearEntries(familyId); dao.insertEntries(state.entries.map { it.toEntity(familyId) })
        dao.clearContributions(familyId); dao.insertContributions(state.contributions.map { it.toEntity(familyId) })
        dao.clearBudgets(familyId); dao.insertBudgets(state.budgets.map { it.toEntity(familyId) })
        dao.clearGoals(familyId); dao.insertGoals(state.goals.map { it.toEntity(familyId) })
        writeLists(familyId, state)
        noteAlerts(familyId, state)
    }

    private suspend fun writeLists(familyId: String, state: FamilyState) {
        val lists = dao.familyLists(familyId).associateBy { it.sharedId }
        for (l in state.lists) {
            val old = lists[localId(familyId, l.id)]
            if (old == null) { if (dao.sharedList(localId(familyId, l.id)) == null) dao.upsertList(ShoppingListEntity(0, l.name, null, ShoppingSort.UNCHECKED_FIRST, familyId, localId(familyId, l.id), false, Clock.now())) } else if (old.name != l.name) dao.upsertList(old.copy(name = l.name))
        }
        val gone = lists.keys - state.lists.map { localId(familyId, it.id) }.toSet()
        for (id in gone) lists.getValue(id).let { dao.deleteOpenItemsOf(it.id); dao.deleteList(it.id) }
        val ids = dao.familyLists(familyId).associate { it.sharedId to it.id }
        val items = dao.sharedItems(familyId).associateBy { it.sharedId }
        for (i in state.items) {
            val list = ids[localId(familyId, i.listId)] ?: continue
            val old = items[i.id]
            // Category and favorite are my own business and stay as they are.
            val e = i.item.copy(id = old?.id ?: 0, listId = list, categoryId = old?.categoryId, favorite = old?.favorite ?: false).toEntity()
            // The same number in another family is not ours to touch.
            val row = dao.sharedItem(i.id)
            if (old != e && row?.boughtOn == null && row?.id == old?.id) dao.upsertItem(e)
        }
        for (id in items.keys - state.items.map { it.id }.toSet()) dao.deleteItem(items.getValue(id).id)
    }

    private suspend fun noteAlerts(familyId: String, state: FamilyState) {
        val month = TimeRanges.monthOf(Clock.today())
        for (b in FamilyReport(state, month).budgets) if (b.level != AlertLevel.NONE) dao.insertAlert(FamilyBudgetAlertEntity(familyId, b.budget.id, month.start, b.level, Clock.now(), shown = false))
    }

    /** Budget alerts nobody has been told about yet, the worst level per budget only. */
    suspend fun takeAlerts(): List<Pair<String, AlertLevel>> = db.withTransaction {
        val open = dao.openAlerts()
        val several = dao.allGroups().size > 1
        open.forEach { dao.markShown(it.familyId, it.budgetId, it.month, it.level) }
        open.groupBy { it.familyId }.flatMap { (family, alerts) ->
            val g = dao.groupNow(family) ?: return@flatMap emptyList()
            val names = FamilyPrivacy.viewFor(FamilyReducer.reduce(readable(g.id), g.founder), g.myId).budgets.associate { it.id to it.name }
            alerts.groupBy { it.budgetId }.mapNotNull { (id, l) -> names[id]?.let { (if (several) "${g.name}: $it" else it) to l.maxOf { a -> a.level } } }
        }
    }

    companion object {
        /** Marks a family that lives on the server. Which server that is stands in the build or the settings. */
        private const val SERVER = "cloud"
        private const val DAMAGED = "This invitation is incomplete. Copy or scan the whole code again."

        /** The invitation in a text, or a sentence that says what is wrong with it. */
        fun link(text: String): FamilyLink = when (val r = FamilyLink.parse(text, Clock.now())) {
            is FamilyLink.Result.Found -> r.link.also { if (it.share) throw LedgerException("This invitation is for a shared bill. Open it under My outings.") }
            FamilyLink.Result.None -> throw LedgerException("There is no Mizan invitation in this text or code.")
            FamilyLink.Result.Damaged -> throw LedgerException(DAMAGED)
            FamilyLink.Result.Expired -> throw LedgerException("This invitation has run out. Ask for a new one.")
            FamilyLink.Result.OtherVersion -> throw LedgerException("This invitation was made with another version of Mizan. Update both phones and make a new one.")
        }

        /** The list of the chores has the same number in every family, so on this phone it gets the family's behind it. */
        fun localId(familyId: String, id: String) = if (id == Kids.LIST) "$id:$familyId" else id

        const val KEYS = "keys:"
        private const val INVITE_DAYS = 3

        fun can(role: FamilyRole?, action: FamilyAction, own: Boolean = false): Boolean = role != null && FamilyRules.can(role, action, own)

        fun itemFields(listId: String, i: ShoppingItem): Map<String, String> = buildMap {
            put("list", listId); put("name", i.name); put("quantity", "${i.quantity}"); put("unit", i.unit.name); i.price?.let { put("price", "$it") }
            if (i.note.isNotEmpty()) put("note", i.note)
            put("urgent", if (i.urgent) "1" else "0"); put("checked", if (i.checked) "1" else "0")
        }
    }
}
