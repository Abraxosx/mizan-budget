package app.mizan.budget.data

import androidx.room.withTransaction
import app.mizan.budget.family.FamilyCrypto
import app.mizan.budget.family.FamilyInvite
import app.mizan.budget.family.FamilySecrets
import app.mizan.budget.family.MemberKeys
import app.mizan.budget.family.PacketText
import app.mizan.budget.family.PendingInvite
import app.mizan.budget.family.SupabaseTransport
import app.mizan.budget.platform.SecureHttp
import app.mizan.core.data.FamilyPacket
import app.mizan.core.data.FamilySpace
import app.mizan.core.data.FamilySyncRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Audience
import app.mizan.core.domain.FamilyCodec
import app.mizan.core.domain.FamilyEvent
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
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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
class FamilyRepository(private val db: MizanDatabase, private val onChange: () -> Unit = {}) : FamilySyncRepository {
    private val dao = db.modules()
    private val lock = Mutex()

    override val space: Flow<FamilySpace?> = dao.group().flatMapLatest { g ->
        if (g == null) flowOf(null) else {
            val people = combine(dao.members(g.id), dao.waiting(g.id)) { m, w -> m to w }
            combine(people, dao.entries(g.id), dao.contributions(g.id), dao.budgets(g.id), dao.goals(g.id)) { (m, waiting), e, c, b, goals ->
                val members = m.associate { it.id to it.toDomain() }
                val state = FamilyState(
                    g.name, g.currency, g.founder, members, m.mapNotNull { x -> x.agreedBps?.let { x.id to it } }.toMap(), e.map { it.toDomain() }, c.map { it.toDomain() }, b.map { it.toDomain() }, goals.map { it.toDomain() },
                )
                FamilySpace(g.id, g.myId, state, members[g.myId]?.takeIf { it.active }?.role, g.demo, g.service.isNotEmpty(), if (g.demo) 0 else waiting, g.lastSync)
            }
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun create(name: String, myName: String, currency: String): String = found(name, myName, currency, demo = false)

    private suspend fun found(name: String, myName: String, currency: String, demo: Boolean): String = lock.withLock {
        if (name.isBlank() || myName.isBlank()) throw LedgerException("Give it a name.")
        if (dao.firstGroup() != null) throw LedgerException("Leave the current family first.")
        val me = MemberKeys.create()
        val id = FamilyCrypto.familyId(me.id)
        val secrets = FamilySecrets(mapOf(me.id to me), FamilyCrypto.encode(me.signPublic), FamilyCrypto.encode(me.boxPublic)).withNewKey(Audience.ALL).withNewKey(Audience.ADULTS)
        dao.upsertGroup(FamilyGroupEntity(id, name.trim(), currency, me.id, me.id, secrets.toJson(), "", 0, 0, demo, Clock.now()))
        write(id, FamilyOp.FAMILY, "family", mapOf("name" to name.trim(), "currency" to currency))
        write(id, FamilyOp.MEMBER, me.id, memberFields(myName, FamilyRole.OWNER, me))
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

    private suspend fun group(): FamilyGroupEntity = dao.firstGroup() ?: throw LedgerException("There is no family yet.")
    private suspend fun changeSecrets(id: String, change: (FamilySecrets) -> FamilySecrets) {
        val g = dao.groupNow(id)!!
        dao.upsertGroup(g.copy(secrets = change(FamilySecrets.fromJson(g.secrets)).toJson()))
    }

    override suspend fun record(op: FamilyOp, target: String, fields: Map<String, String>): String = lock.withLock { write(group().id, op, target, fields) }.also { onChange() }
    suspend fun record(op: FamilyOp, target: String): String = record(op, target, emptyMap())
    suspend fun add(op: FamilyOp, fields: Map<String, String>): String = UUID.randomUUID().toString().also { record(op, it, fields) }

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

    suspend fun invite(role: FamilyRole): FamilyInvite = lock.withLock {
        val g = group()
        mustBeFounder(g)
        val invite = PendingInvite(FamilyCrypto.encode(FamilyCrypto.random(16)), role, Clock.now() + INVITE_DAYS * 86_400_000L)
        changeSecrets(g.id) { s -> s.copy(invites = s.invites.filter { it.expires > Clock.now() } + invite) }
        val s = FamilySecrets.fromJson(g.secrets)
        if (g.service.isNotEmpty()) transport(g).addInvite(g.id, FamilyCrypto.hash(invite.secret.toByteArray()), invite.expires)
        FamilyInvite(g.id, g.name, g.currency, s.founderSign, s.founderBox, invite.secret, g.service, invite.expires)
    }

    /** Creates my keys and a request that only the owner can open. The owner's phone answers with the family keys. */
    suspend fun join(invite: FamilyInvite, myName: String) {
        lock.withLock {
            if (myName.isBlank()) throw LedgerException("Give it a name.")
            if (invite.expires < Clock.now()) throw LedgerException("This invitation has run out. Ask for a new one.")
            if (dao.firstGroup() != null) throw LedgerException("Leave the current family first.")
            val me = MemberKeys.create()
            val founder = FamilyCrypto.memberId(FamilyCrypto.decode(invite.founderSign))
            val secrets = FamilySecrets(mapOf(me.id to me), invite.founderSign, invite.founderBox)
            val g = FamilyGroupEntity(invite.familyId, invite.name, invite.currency, founder, me.id, secrets.toJson(), invite.service, 0, 0, false, Clock.now())
            val request = JSONObject().put("name", myName.trim()).put("sign", FamilyCrypto.encode(me.signPublic)).put("box", FamilyCrypto.encode(me.boxPublic)).put("secret", invite.secret)
            val id = UUID.randomUUID().toString()
            val packet = FamilyCrypto.sealFor(g.id, id, me, 1, JOIN, FamilyCrypto.decode(invite.founderBox), request.toString())
            db.withTransaction {
                dao.upsertGroup(g)
                dao.insertEvents(listOf(FamilyEventEntity(id, g.id, me.id, 1, 0, "", PacketText.toJson(packet).toString(), sent = false)))
            }
            if (g.service.isNotEmpty()) try {
                transport(g).requestJoin(g.id, FamilyCrypto.hash(invite.secret.toByteArray()), me.id)
            } catch (e: Exception) {
                // Without the request there is nothing to wait for, so the phone goes back to where it was.
                dao.deleteGroup(g.id)
                throw if (e is SecureHttp.HttpException && e.code == 400) LedgerException("This invitation was used already or has run out. Ask for a new one.") else e
            }
        }
        onChange()
    }

    /** Owner's side: a request that carries a valid, unused invitation becomes a member and gets the keys for its role. */
    private suspend fun admit(g: FamilyGroupEntity, p: FamilyPacket) {
        val secrets = FamilySecrets.fromJson(g.secrets)
        val me = secrets.members[g.founder] ?: return
        val o = FamilyCrypto.openBox(p, me)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        val sign = runCatching { FamilyCrypto.decode(o.getString("sign")) }.getOrNull() ?: return
        val box = runCatching { FamilyCrypto.decode(o.getString("box")) }.getOrNull()?.takeIf { it.size == 32 } ?: return
        if (!FamilyCrypto.isGenuine(p, sign)) return
        val invite = secrets.invites.firstOrNull { it.secret == o.optString("secret") && it.expires > Clock.now() } ?: return
        changeSecrets(g.id) { s -> s.copy(invites = s.invites - invite).let { if (invite.role == FamilyRole.CHILD) it.withNewKey(Audience.child(p.author)) else it } }
        // The request itself is the member's first event; later ones count from there.
        dao.insertEvents(listOf(FamilyEventEntity(p.id, g.id, p.author, p.seq, 0, "", PacketText.toJson(p).toString(), sent = true)))
        write(g.id, FamilyOp.MEMBER, p.author, mapOf("name" to o.optString("name").trim().take(60).ifEmpty { "?" }, "role" to invite.role.name, "sign" to FamilyCrypto.encode(sign), "box" to FamilyCrypto.encode(box), "from" to "0"))
        handOverKeys(g.id, p.author, invite.role)
        // The other adults have to be able to read the child's entries as well.
        if (invite.role == FamilyRole.CHILD) FamilyReducer.reduce(readable(g.id), g.founder).active.filter { it.role == FamilyRole.ADULT }.forEach { handOverKeys(g.id, it.id, it.role) }
        if (g.service.isNotEmpty()) transport(g).admit(g.id, p.author, invite.role)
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
            write(g.id, FamilyOp.MEMBER, memberId, buildMap { put("name", name.trim()); put("role", role.name); put("sign", old.signKey); put("box", old.boxKey); put("from", "${last + 1}"); allowance?.let { put("allowance", "$it") } })
            // Someone who becomes a child must not read what the adults write from now on.
            if (old.role == FamilyRole.ADULT && role == FamilyRole.CHILD) renewKeys(g.id) else if (old.role != role) handOverKeys(g.id, memberId, role)
            if (old.role != role && g.service.isNotEmpty()) transport(g).admit(g.id, memberId, role)
        }
        onChange()
    }

    suspend fun removeMember(memberId: String) {
        lock.withLock {
            val g = group()
            mustBeFounder(g)
            val last = dao.eventsNow(g.id).filter { it.author == memberId }.maxOfOrNull { it.seq } ?: 0
            write(g.id, FamilyOp.REMOVE, memberId, mapOf("last" to "$last"))
            renewKeys(g.id)
            if (g.service.isNotEmpty()) transport(g).expel(g.id, memberId)
        }
        onChange()
    }

    /** New keys for everyone who is still here, so a former member cannot read anything written later. */
    private suspend fun renewKeys(familyId: String) {
        val g = dao.groupNow(familyId)!!
        val left = FamilyReducer.reduce(readable(familyId), g.founder).active
        changeSecrets(familyId) { s -> (listOf(Audience.ALL, Audience.ADULTS) + left.filter { it.role == FamilyRole.CHILD }.map { Audience.child(it.id) }).fold(s) { acc, a -> acc.withNewKey(a) } }
        for (m in left) if (m.id != g.founder) handOverKeys(familyId, m.id, m.role)
    }

    private fun mustBeFounder(g: FamilyGroupEntity) { if (g.myId != g.founder) throw LedgerException("Your role in the family does not allow this.") }

    override suspend fun leave() = lock.withLock {
        val g = group()
        db.withTransaction {
            for (l in dao.familyLists()) { dao.deleteOpenItemsOf(l.id); dao.deleteList(l.id) }
            dao.deleteGroup(g.id)
        }
    }

    // ---- Carrying packets ---------------------------------------------------------------------------------------

    private fun transport(g: FamilyGroupEntity) = SupabaseTransport(g.service, FamilySecrets.fromJson(g.secrets).session) { session -> changeSecrets(g.id) { it.copy(session = session) } }

    /** Points this family at a free sync service, or back to files with an empty address. */
    suspend fun setService(address: String) {
        lock.withLock {
            val g = group()
            mustBeFounder(g)
            if (address.isNotEmpty()) SupabaseTransport.check(address)
            val changed = g.copy(service = address, cursor = 0)
            if (address.isNotEmpty()) transport(changed).createFamily(g.id, g.myId)
            // [transport] may just have stored a fresh sign-in.
            dao.upsertGroup(dao.groupNow(g.id)!!.copy(service = address, cursor = 0))
        }
        onChange()
    }

    /** False when there is nothing to talk to. Network errors are passed on, so the caller can try again later. */
    override suspend fun sync(): Boolean = lock.withLock {
        val g = dao.firstGroup() ?: return@withLock false
        if (g.demo || g.service.isEmpty()) return@withLock false
        withContext(Dispatchers.IO) {
            val t = transport(g)
            pull(g, t)
            push(g, t)
            dao.upsertGroup(dao.groupNow(g.id)!!.copy(lastSync = Clock.now()))
        }
        true
    }

    private suspend fun push(g: FamilyGroupEntity, t: SupabaseTransport) {
        for (page in dao.unsent(g.id).chunked(200)) {
            t.push(page.map { PacketText.fromJson(JSONObject(it.packet)) })
            dao.markSent(page.map { it.id })
        }
    }

    private suspend fun pull(g: FamilyGroupEntity, t: SupabaseTransport) {
        var cursor = g.cursor
        while (true) {
            val page = t.pull(g.id, cursor)
            if (page.packets.isEmpty()) break
            // Packets from someone this phone has not met yet stay on the service until the owner's news arrives.
            if (!accept(g.id, page.packets, sent = true)) break
            cursor = page.cursor
            dao.upsertGroup(dao.groupNow(g.id)!!.copy(cursor = cursor))
        }
    }

    /** The family entry made from a private one. Only this phone can tell that the two belong together. */
    suspend fun sharedIdOf(transactionId: Long): String? = dao.firstGroup()?.let { g ->
        FamilySecrets.fromJson(g.secrets).members[g.myId]?.let { "s" + FamilyCrypto.hash(it.sign + "$transactionId".toByteArray()).take(30) }
    }
    suspend fun exists(entryId: String): Boolean = dao.firstGroup()?.let { g -> readable(g.id).any { it.target == entryId } } == true

    /** Every packet this phone has. All of them are encrypted, so the file may travel through any app. */
    suspend fun exportTo(out: OutputStream) = lock.withLock {
        val g = group()
        withContext(Dispatchers.IO) {
            GZIPOutputStream(out).bufferedWriter().use { w ->
                w.write("$FILE_HEADER ${g.id}\n")
                for (e in dao.eventsNow(g.id)) { w.write(e.packet); w.write("\n") }
            }
            if (g.service.isEmpty()) dao.markSent(dao.unsent(g.id).map { it.id })
        }
    }

    suspend fun importFrom(input: InputStream): Int = lock.withLock {
        val g = group()
        withContext(Dispatchers.IO) {
            val lines = try { GZIPInputStream(input).bufferedReader().useLines { it.take(MAX_EVENTS).toList() } } catch (e: java.io.IOException) { throw LedgerException("This is not a family update.") }
            if (lines.firstOrNull()?.startsWith(FILE_HEADER) != true) throw LedgerException("This is not a family update.")
            if (lines.first() != "$FILE_HEADER ${g.id}") throw LedgerException("This update belongs to another family.")
            val packets = lines.drop(1).filter { it.isNotBlank() }.map { runCatching { PacketText.fromJson(JSONObject(it)) }.getOrNull() ?: throw LedgerException("This is not a family update.") }
            val before = dao.eventsNow(g.id).size
            accept(g.id, packets, sent = g.service.isEmpty())
            dao.upsertGroup(dao.groupNow(g.id)!!.copy(lastSync = Clock.now()))
            dao.eventsNow(g.id).size - before
        }
    }

    /**
     * Takes in packets from anywhere. Nothing is believed before its signature fits a member the owner has admitted.
     * Returns false when some came from an unknown author.
     */
    private suspend fun accept(familyId: String, packets: List<FamilyPacket>, sent: Boolean): Boolean {
        val g = dao.groupNow(familyId)!!
        val known = dao.eventsNow(familyId).map { it.id }.toSet()
        val fresh = packets.filter { it.familyId == familyId && it.id !in known }
        // The owner's packets come first, because they introduce everybody else.
        val (owner, others) = fresh.partition { it.author == g.founder }
        take(familyId, owner.sortedBy { it.seq }, sent)
        if (g.myId == g.founder) for (p in others.filter { it.audience == JOIN }) admit(dao.groupNow(familyId)!!, p)
        val complete = take(familyId, others.filter { it.audience != JOIN }.sortedBy { it.seq }, sent)
        rebuild(familyId)
        return complete
    }

    private suspend fun take(familyId: String, packets: List<FamilyPacket>, sent: Boolean): Boolean {
        if (packets.isEmpty()) return true
        val g = dao.groupNow(familyId)!!
        val founderSign = FamilySecrets.fromJson(g.secrets).founderSign
        val signers = FamilyReducer.reduce(readable(familyId), g.founder).members.mapValues { it.value.signKey } + (g.founder to founderSign)
        var complete = true
        val rows = ArrayList<FamilyEventEntity>()
        for (p in packets) {
            val signer = signers[p.author]
            if (signer == null) { complete = false; continue }
            if (FamilyCrypto.isGenuine(p, FamilyCrypto.decode(signer))) rows += FamilyEventEntity(p.id, familyId, p.author, p.seq, 0, "", PacketText.toJson(p).toString(), sent)
        }
        dao.insertEvents(rows)
        read(familyId)
        return complete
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
        if (state.name.isNotEmpty()) dao.upsertGroup(g.copy(name = state.name, currency = state.currency))
        dao.clearMembers(familyId); dao.insertMembers(state.members.values.map { it.toEntity(familyId, state.split[it.id]) })
        dao.clearEntries(familyId); dao.insertEntries(state.entries.map { it.toEntity(familyId) })
        dao.clearContributions(familyId); dao.insertContributions(state.contributions.map { it.toEntity(familyId) })
        dao.clearBudgets(familyId); dao.insertBudgets(state.budgets.map { it.toEntity(familyId) })
        dao.clearGoals(familyId); dao.insertGoals(state.goals.map { it.toEntity(familyId) })
        writeLists(familyId, state)
        noteAlerts(familyId, state)
    }

    private suspend fun writeLists(familyId: String, state: FamilyState) {
        val lists = dao.familyLists().associateBy { it.sharedId }
        for (l in state.lists) {
            val old = lists[l.id]
            if (old == null) dao.upsertList(ShoppingListEntity(0, l.name, null, ShoppingSort.UNCHECKED_FIRST, familyId, l.id, false, Clock.now())) else if (old.name != l.name) dao.upsertList(old.copy(name = l.name))
        }
        val gone = lists.keys - state.lists.map { it.id }.toSet()
        for (id in gone) lists.getValue(id).let { dao.deleteOpenItemsOf(it.id); dao.deleteList(it.id) }
        val ids = dao.familyLists().associate { it.sharedId to it.id }
        val items = dao.sharedItems().associateBy { it.sharedId }
        for (i in state.items) {
            val list = ids[i.listId] ?: continue
            val old = items[i.id]
            // Category and favorite are my own business and stay as they are.
            val e = i.item.copy(id = old?.id ?: 0, listId = list, categoryId = old?.categoryId, favorite = old?.favorite ?: false).toEntity()
            if (old != e && dao.sharedItem(i.id)?.boughtOn == null) dao.upsertItem(e)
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
        val names = dao.firstGroup()?.let { g -> FamilyPrivacy.viewFor(FamilyReducer.reduce(readable(g.id), g.founder), g.myId).budgets.associate { it.id to it.name } }.orEmpty()
        open.forEach { dao.markShown(it.familyId, it.budgetId, it.month, it.level) }
        open.groupBy { it.budgetId }.mapNotNull { (id, l) -> names[id]?.let { it to l.maxOf { a -> a.level } } }
    }

    companion object {
        const val JOIN = "join"
        const val KEYS = "keys:"
        private const val INVITE_DAYS = 3
        private const val MAX_EVENTS = 200_000
        private const val FILE_HEADER = "mizan-family-update-1"

        fun can(role: FamilyRole?, action: FamilyAction, own: Boolean = false): Boolean = role != null && FamilyRules.can(role, action, own)

        fun itemFields(listId: String, i: ShoppingItem): Map<String, String> = buildMap {
            put("list", listId); put("name", i.name); put("quantity", "${i.quantity}"); put("unit", i.unit.name); i.price?.let { put("price", "$it") }
            if (i.note.isNotEmpty()) put("note", i.note)
            put("urgent", if (i.urgent) "1" else "0"); put("checked", if (i.checked) "1" else "0")
        }
    }
}
