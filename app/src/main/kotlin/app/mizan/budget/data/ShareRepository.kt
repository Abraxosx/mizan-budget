package app.mizan.budget.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import app.mizan.budget.account.AccountHttp
import app.mizan.budget.family.FamilyCrypto
import app.mizan.budget.family.FamilyServer
import app.mizan.budget.family.MemberKeys
import app.mizan.budget.family.SeqTakenException
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.FamilyLink
import app.mizan.core.domain.Outing
import app.mizan.core.domain.SharedGroup
import app.mizan.core.domain.SharedOuting
import app.mizan.core.domain.SharedSheet
import app.mizan.core.domain.SharedValue
import app.mizan.core.math.FamilyRole
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Dao
interface ShareDao {
    @Query("SELECT * FROM shared_spaces ORDER BY createdAt DESC") fun spaces(): Flow<List<SharedSpaceEntity>>
    @Query("SELECT * FROM shared_spaces") suspend fun spacesNow(): List<SharedSpaceEntity>
    @Query("SELECT * FROM shared_spaces WHERE id = :id") suspend fun space(id: String): SharedSpaceEntity?
    @Query("SELECT * FROM shared_spaces WHERE kind = :kind AND localId = :local") suspend fun spaceOf(kind: String, local: Long): SharedSpaceEntity?
    @Upsert suspend fun upsertSpace(x: SharedSpaceEntity)
    @Query("DELETE FROM shared_spaces WHERE id = :id") suspend fun deleteSpace(id: String)
    @Query("SELECT * FROM shared_values WHERE spaceId = :id") suspend fun values(id: String): List<SharedValueEntity>
    @Upsert suspend fun upsertValues(x: List<SharedValueEntity>)
    @Query("UPDATE shared_values SET sent = 1 WHERE spaceId = :id AND `key` = :key AND clock = :clock") suspend fun sent(id: String, key: String, clock: Long)
    @Query("SELECT spaceId, COUNT(*) AS waiting FROM shared_values WHERE sent = 0 GROUP BY spaceId") fun waiting(): Flow<List<Waiting>>
}

data class Waiting(val spaceId: String, val waiting: Int)

/** One shared bill or group, as the screens need it. [waiting] changes have not reached the server yet. */
data class SharedSpace(val id: String, val kind: String, val localId: Long, val owner: Boolean, val waiting: Int, val lastSync: Long)

/** Somebody on a shared list whom no phone has claimed yet. */
data class Seat(val uid: String, val name: String)

/** The keys of one shared bill on this phone. Stored as text inside the encrypted database. */
private data class ShareSecrets(val me: MemberKeys, val key: String, val session: String = "{}", val linked: Boolean = false, val seq: Long = 0, val token: String = "", val linkKey: String = "", val expires: Long = 0) {
    fun toJson(): String = JSONObject().put("me", JSONArray(listOf(me.sign, me.signPublic, me.box, me.boxPublic).map(FamilyCrypto::encode))).put("key", key).put("session", JSONObject(session)).put("linked", linked).put("seq", seq)
        .put("token", token).put("linkKey", linkKey).put("expires", expires).toString()

    companion object {
        fun of(text: String): ShareSecrets = JSONObject(text).run {
            val k = getJSONArray("me").let { a -> List(4) { FamilyCrypto.decode(a.getString(it)) } }
            ShareSecrets(MemberKeys(k[0], k[1], k[2], k[3]), getString("key"), getJSONObject("session").toString(), getBoolean("linked"), getLong("seq"), getString("token"), getString("linkKey"), getLong("expires"))
        }
    }
}

/**
 * Bills and groups that several phones work on at the same time. It uses the same server as the family, which stores packets it
 * cannot read. Only the bill itself is shared, never an account, an entry or anything else of a wallet.
 */
class ShareRepository(
    private val db: MizanDatabase, private val together: RoomTogetherRepository, private val wealth: RoomWealthRepository, private val http: AccountHttp = AccountHttp.SECURE,
    private val address: suspend () -> String = { "" }, private val onChange: () -> Unit = {},
) {
    private val dao = db.sharing()
    private val lock = Mutex()

    /** An invitation that was opened from outside the app and waits for its page. */
    val arrived = MutableStateFlow<String?>(null)

    val spaces: Flow<List<SharedSpace>> = combine(dao.spaces(), dao.waiting()) { l, w -> val n = w.associate { it.spaceId to it.waiting }; l.map { SharedSpace(it.id, it.kind, it.localId, it.owner, n[it.id] ?: 0, it.lastSync) } }.flowOn(Dispatchers.IO)

    init {
        together.changed = { id -> note(SharedOuting.KIND, id) }
        wealth.changed = { id -> note(SharedGroup.KIND, id) }
    }

    // ---- what is on this phone

    /** The bill or group of this phone as fields, or null when it is gone. */
    private suspend fun local(kind: String, id: Long): Map<String, String>? =
        if (kind == SharedOuting.KIND) together.outingNow(id)?.let(SharedOuting::values) else wealth.groupNow(id)?.let { (g, c) -> SharedGroup.values(g, c) }

    private suspend fun sheet(id: String) = SharedSheet(dao.values(id).associate { it.key to SharedValue(it.key, it.value, it.clock, it.author) })
    private suspend fun keep(id: String, l: List<SharedValue>, sent: Boolean) = dao.upsertValues(l.map { SharedValueEntity(id, it.key, it.value, it.clock, it.author, sent) })

    /** Writes down what was changed here, for the others. */
    private suspend fun note(kind: String, localId: Long) {
        if (dao.spaceOf(kind, localId) == null) return
        lock.withLock { record(dao.spaceOf(kind, localId) ?: return@withLock) }
        onChange()
    }

    private suspend fun record(x: SharedSpaceEntity) {
        val now = local(x.kind, x.localId) ?: return
        val sheet = sheet(x.id)
        // Who sits where is not part of the bill itself.
        keep(x.id, sheet.changes(now + sheet.live.filterKeys { it.startsWith(SEAT) }, ShareSecrets.of(x.secrets).me.id), sent = false)
    }

    /**
     * Saves a bill that somebody was working on while it may have changed elsewhere. Only what differs from [before] is written, so a
     * form that was open for a minute does not undo what the others tapped in that minute.
     */
    suspend fun save(before: Outing, after: Outing): Long {
        val x = if (after.id != 0L) dao.spaceOf(SharedOuting.KIND, after.id) else null
        if (x == null) return together.saveOuting(after)
        lock.withLock {
            val old = SharedOuting.values(before); val new = SharedOuting.values(named(after))
            val sheet = sheet(x.id)
            val wanted = sheet.live - (old.keys - new.keys) + new.filter { old[it.key] != it.value }
            db.withTransaction { keep(x.id, sheet.changes(wanted, ShareSecrets.of(x.secrets).me.id), sent = false); show(x, named(after)) }
        }
        onChange()
        return after.id
    }

    private fun named(x: Outing) = x.copy(people = x.people.map { if (it.uid.isEmpty()) it.copy(uid = Uid.new()) else it }, items = x.items.map { if (it.uid.isEmpty()) it.copy(uid = Uid.new()) else it }, payments = x.payments.map { if (it.uid.isEmpty()) it.copy(uid = Uid.new()) else it })

    /** Brings the tables of the app in line with the shared fields. */
    private suspend fun show(x: SharedSpaceEntity, newest: Outing? = null) {
        if (x.myPerson.isEmpty()) return
        val live = sheet(x.id).live
        // Somebody may have taken this person off the list. The bill then stays readable, with a place of its own for them.
        val id = if (x.kind == SharedOuting.KIND) {
            val old = newest ?: together.outingNow(x.localId)
            val o = SharedOuting.read(live, x.myPerson, old) ?: return
            together.keepOuting(o.copy(spaceId = x.id))
        } else {
            val old = wealth.groupNow(x.localId)
            val (g, c) = SharedGroup.read(live, x.myPerson, old?.first, old?.second.orEmpty()) ?: return
            wealth.keepGroup(g.copy(spaceId = x.id), c)
        }
        if (id != x.localId) dao.space(x.id)?.let { dao.upsertSpace(it.copy(localId = id)) }
    }

    // ---- inviting and joining

    /** Puts a bill or group online, if it is not yet, and gives the code that lets the others in. The same code works for the whole table. */
    suspend fun invite(kind: String, localId: Long): FamilyLink {
        val space = lock.withLock { dao.spaceOf(kind, localId) ?: open(kind, localId) }
        if (!space.owner) throw LedgerException("Only the person who shared this can invite others.")
        return lock.withLock { withContext(Dispatchers.IO) {
            exchange(dao.space(space.id)!!)
            val x = dao.space(space.id) ?: throw LedgerException("This no longer exists.")
            var s = ShareSecrets.of(x.secrets)
            if (s.token.isEmpty() || s.expires < Clock.now() + 3_600_000) {
                s = s.copy(token = FamilyCrypto.encode(FamilyCrypto.random(16)), linkKey = FamilyCrypto.encode(FamilyCrypto.random(32)), expires = (Clock.now() / 1_000 + DAYS * 86_400) * 1_000)
                server(x).invite(x.id, s.token, FamilyRole.ADULT, FamilyCrypto.wrap(FamilyCrypto.decode(s.linkKey), x.id, JSONObject().put("kind", x.kind).put("key", s.key).toString()), s.expires, SEATS)
                dao.space(x.id)?.let { now -> dao.upsertSpace(now.copy(secrets = ShareSecrets.of(now.secrets).copy(token = s.token, linkKey = s.linkKey, expires = s.expires).toJson())) }
            }
            FamilyLink(x.id, s.token, s.linkKey, s.expires, share = true)
        } }
    }

    private suspend fun open(kind: String, localId: Long): SharedSpaceEntity = db.withTransaction {
        // Bills from before sharing existed have no names for their lines yet. Saving gives them some.
        if (kind == SharedOuting.KIND) together.outingNow(localId)?.let { together.keepOuting(it) } else wealth.groupNow(localId)?.let { (g, c) -> wealth.keepGroup(g.copy(uids = List(g.members.size) { i -> g.uids.getOrNull(i) ?: Uid.new() }), c.map { if (it.uid.isEmpty()) it.copy(uid = Uid.new()) else it }) }
        val me = MemberKeys.create()
        val id = FamilyCrypto.familyId(me.id + UUID.randomUUID())
        val mine = if (kind == SharedOuting.KIND) together.outingNow(localId)?.people?.first()?.uid else wealth.groupNow(localId)?.first?.uids?.first()
        val x = SharedSpaceEntity(id, kind, localId, mine ?: throw LedgerException("This no longer exists."), true, ShareSecrets(me, FamilyCrypto.encode(FamilyCrypto.random(32))).toJson(), 0, 0, OPEN, Clock.now())
        dao.upsertSpace(x)
        keep(id, SharedSheet().changes(local(kind, localId).orEmpty() + (SEAT + me.id to x.myPerson), me.id), sent = false)
        if (kind == SharedOuting.KIND) db.together().linkOuting(localId, id) else db.wealth().linkGroup(localId, id)
        x
    }

    /** Uses an invitation. Returns the id of the space and the people who are still free, so that this person can say who they are. */
    suspend fun join(text: String): Pair<String, List<Seat>> {
        val link = when (val r = FamilyLink.parse(text, Clock.now())) {
            is FamilyLink.Result.Found -> if (r.link.share) r.link else throw LedgerException("This invitation is for a family. Open it under Family budget.")
            FamilyLink.Result.None -> throw LedgerException("There is no Mizan invitation in this text or code.")
            FamilyLink.Result.Damaged -> throw LedgerException("This invitation is incomplete. Copy or scan the whole code again.")
            FamilyLink.Result.Expired -> throw LedgerException("This invitation has run out. Ask for a new one.")
            FamilyLink.Result.OtherVersion -> throw LedgerException("This invitation was made with another version of Mizan. Update both phones and make a new one.")
        }
        return lock.withLock { withContext(Dispatchers.IO) {
            if (dao.space(link.familyId) == null) {
                val me = MemberKeys.create()
                var session = "{}"
                val (_, wrapped) = FamilyServer(address(), http, JSONObject(), { session = it.toString() }).join(link.familyId, link.token, me.id, FamilyCrypto.phoneSecret(me, link.familyId))
                val o = JSONObject(FamilyCrypto.unwrap(FamilyCrypto.decode(link.key), link.familyId, wrapped) ?: throw LedgerException("This invitation is incomplete. Copy or scan the whole code again."))
                // The place in the tables is filled as soon as this person has said who they are. Until then the number only keeps it apart.
                dao.upsertSpace(SharedSpaceEntity(link.familyId, o.getString("kind"), -Clock.now(), "", false, ShareSecrets(me, o.getString("key"), session, linked = true).toJson(), 0, 0, OPEN, Clock.now()))
            }
            exchange(dao.space(link.familyId)!!)
            link.familyId to free(link.familyId)
        } }
    }

    private suspend fun free(id: String): List<Seat> {
        val live = sheet(id).live
        val taken = live.filterKeys { it.startsWith(SEAT) }.values.toSet()
        return live.filterKeys { it.startsWith("p/") }.mapKeys { it.key.drop(2) }.filterKeys { it !in taken }.map { (uid, p) -> Seat(uid, SharedSheet.unpack(p)["name"].orEmpty()) }.sortedBy { it.name.lowercase() }
    }

    /** Takes a place at the table: one that is on the list already, or a new one. Returns where to go. */
    suspend fun sit(id: String, uid: String?, name: String): String {
        lock.withLock { db.withTransaction {
            val x = dao.space(id) ?: throw LedgerException("This no longer exists.")
            val me = ShareSecrets.of(x.secrets).me.id
            val sheet = sheet(id)
            val seat = uid ?: Uid.new()
            if (uid == null && name.isBlank()) throw LedgerException("Give it a name.")
            keep(id, sheet.changes(sheet.live + (SEAT + me to seat) + (if (uid == null) mapOf("p/$seat" to SharedSheet.pack("name" to name.trim().take(40), "ratio" to if (x.kind == SharedGroup.KIND) 1 else null)) else emptyMap()), me), sent = false)
            val next = x.copy(myPerson = seat, localId = 0)
            dao.upsertSpace(next)
            show(next)
        } }
        onChange()
        val x = dao.space(id)!!
        return (if (x.kind == SharedOuting.KIND) "outing/" else "group/") + x.localId
    }

    /** Whoever shared it closes it for everybody; the others only stop taking part. What is on this phone stays as a copy of its own. */
    suspend fun stop(id: String) = lock.withLock { withContext(Dispatchers.IO) {
        val x = dao.space(id) ?: return@withContext
        if (ShareSecrets.of(x.secrets).linked) try { server(x).leave(id) } catch (e: java.io.IOException) { throw LedgerException("This needs an internet connection. Connect and try again.") }
        unlink(x)
    } }

    /** For a bill that is thrown away while there is no connection: the others keep theirs. */
    suspend fun forget(kind: String, localId: Long) = lock.withLock { dao.spaceOf(kind, localId)?.let { x -> runCatching { withContext(Dispatchers.IO) { server(x).leave(x.id) } }; dao.deleteSpace(x.id) } }

    private suspend fun unlink(x: SharedSpaceEntity) = db.withTransaction {
        if (x.kind == SharedOuting.KIND) db.together().linkOuting(x.localId, null) else db.wealth().linkGroup(x.localId, null)
        dao.deleteSpace(x.id)
    }

    // ---- the server

    private suspend fun server(x: SharedSpaceEntity): FamilyServer {
        val me = ShareSecrets.of(x.secrets).me
        return FamilyServer(address(), http, JSONObject(ShareSecrets.of(x.secrets).session), { s -> dao.space(x.id)?.let { now -> dao.upsertSpace(now.copy(secrets = ShareSecrets.of(now.secrets).copy(session = s.toString()).toJson())) } }, { it.reclaim(x.id, me.id, FamilyCrypto.phoneSecret(me, x.id)) })
    }

    /** Everything new from the others and to them, for every shared bill and group. Network errors are passed on. */
    suspend fun syncAll() = lock.withLock { withContext(Dispatchers.IO) { dao.spacesNow().forEach { exchange(it) } } }
    suspend fun sync(id: String) = lock.withLock { withContext(Dispatchers.IO) { dao.space(id)?.let { exchange(it) } } }

    /** The connection for news about one bill, while its page is open. */
    suspend fun liveLine(id: String): FamilyRepository.LiveLine? = dao.space(id)?.takeIf { ShareSecrets.of(it.secrets).linked }?.let { x -> server(x).let { FamilyRepository.LiveLine(it.socketAddress(), it.token(), id) } }

    private suspend fun exchange(first: SharedSpaceEntity) {
        val id = first.id
        val server = server(first)
        val secrets = ShareSecrets.of(first.secrets)
        if (!secrets.linked) {
            server.create(id, secrets.me.id, FamilyCrypto.phoneSecret(secrets.me, id))
            dao.space(id)!!.let { dao.upsertSpace(it.copy(secrets = ShareSecrets.of(it.secrets).copy(linked = true).toJson())) }
        }
        val key = FamilyCrypto.decode(secrets.key)
        while (true) {
            val x = dao.space(id) ?: return
            val page = server.pull(id, x.cursor)
            // Closed by its owner, or this phone was taken off. What was here stays, as a copy.
            if (page.role == null || page.role == "REMOVED") { unlink(x); return }
            if (page.packets.isEmpty()) break
            // A packet that does not open or makes no sense is passed over, so it cannot stop the rest.
            val news = page.packets.flatMap { p -> runCatching { FamilyCrypto.open(p, key)?.let(::unpack) }.getOrNull().orEmpty().map { it.copy(author = p.author) } }
            db.withTransaction {
                val before = sheet(id)
                val after = before.merge(news)
                keep(id, after.values.values.filter { before.values[it.key] != it }, sent = true)
                dao.upsertSpace(x.copy(cursor = page.cursor))
                if (after.live != before.live) show(x)
            }
        }
        push(id, server, key)
        dao.space(id)?.let { dao.upsertSpace(it.copy(lastSync = Clock.now())) }
    }

    private suspend fun push(id: String, server: FamilyServer, key: ByteArray) {
        val waiting = dao.values(id).filter { !it.sent }
        var part = ArrayList<SharedValueEntity>(); var size = 0
        suspend fun send() {
            if (part.isEmpty()) return
            var tries = 0
            while (true) {
                val x = dao.space(id) ?: return
                val s = ShareSecrets.of(x.secrets)
                // Counted before sending: a number whose answer got lost is never used for anything else.
                dao.upsertSpace(x.copy(secrets = s.copy(seq = s.seq + 1).toJson()))
                try { server.push(listOf(FamilyCrypto.seal(id, UUID.randomUUID().toString(), s.me, s.seq + 1, "all", "all/1", key, pack(part)))); break } catch (e: SeqTakenException) { if (++tries > 200) throw e }
            }
            part.forEach { dao.sent(id, it.key, it.clock) }
            part = ArrayList(); size = 0
        }
        for (v in waiting) { val n = (v.value?.toByteArray()?.size ?: 0) + 120; if (size + n > LARGEST) send(); part += v; size += n }
        send()
    }

    private fun pack(l: List<SharedValueEntity>): String = JSONArray(l.map { v -> JSONObject().put("k", v.key).put("c", v.clock).also { o -> v.value?.let { o.put("v", it) } } }).toString()
    private fun unpack(text: String): List<SharedValue> = JSONArray(text).let { a -> List(a.length()) { a.getJSONObject(it) } }.map { SharedValue(it.getString("k"), if (it.has("v")) it.getString("v") else null, it.getLong("c"), "") }

    companion object {
        private const val SEAT = "m/"
        private const val OPEN = "OPEN"
        private const val DAYS = 7
        private const val SEATS = 50
        private const val LARGEST = 20_000
        fun link(text: String): Boolean = text.contains(FamilyLink.SHARE, ignoreCase = true)
    }
}
