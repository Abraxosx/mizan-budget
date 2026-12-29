package app.mizan.budget.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.mizan.budget.data.Clock
import app.mizan.budget.data.IdItemEntity
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.security.KeystoreCipher
import app.mizan.budget.security.Sealer
import app.mizan.core.data.LedgerException
import app.mizan.core.math.CalendarDate
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.X25519
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Keys that belong to the person and not to one phone. They lie in a file only the Android Keystore opens, and travel inside the
 * encrypted copies of the account, so documents can be read again on the next phone.
 */
class VaultKeys(context: Context, private val cipher: Sealer = KeystoreCipher(KeystoreCipher.FILES)) {
    private val file = File(context.noBackupFilesDir, "vault.keys")

    @Synchronized private fun load(): JSONObject = if (!file.exists()) JSONObject() else JSONObject(String(cipher.decrypt(file.readBytes())))
    @Synchronized private fun save(o: JSONObject) {
        val next = File(file.path + ".new")
        next.writeBytes(cipher.encrypt(o.toString().toByteArray()))
        if (!next.renameTo(file)) { file.writeBytes(next.readBytes()); next.delete() }
    }

    /** The key for new documents, made the first time it is needed. */
    @Synchronized fun current(): Pair<String, ByteArray> {
        val o = load()
        val id = o.keys().asSequence().filter { it.startsWith("id") }.minOrNull()
        if (id != null) return id to Base64.decode(o.getString(id), Base64.NO_WRAP)
        val fresh = "id" + UUID.randomUUID().toString().take(8); val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        save(o.put(fresh, Base64.encodeToString(key, Base64.NO_WRAP)))
        return fresh to key
    }
    fun key(id: String): ByteArray? = load().optString(id).takeIf { it.isNotEmpty() }?.let { Base64.decode(it, Base64.NO_WRAP) }

    /** For letters from friends. The public half stands on the server once somebody wants to be found. */
    @Synchronized fun box(): Pair<ByteArray, ByteArray> {
        val o = load()
        val private = o.optString(BOX).takeIf { it.isNotEmpty() }?.let { Base64.decode(it, Base64.NO_WRAP) } ?: X25519.generatePrivateKey().also { save(o.put(BOX, Base64.encodeToString(it, Base64.NO_WRAP))) }
        return private to X25519.publicFromPrivate(private)
    }

    fun export(): String = load().toString()
    /** Keys of another phone are added. Nothing here is replaced, because documents were locked with it. */
    @Synchronized fun add(text: String) {
        val from = runCatching { JSONObject(text) }.getOrNull() ?: return
        val o = load()
        for (k in from.keys()) if (!o.has(k)) o.put(k, from.getString(k))
        save(o)
    }
    fun clear() { file.delete() }

    private companion object { const val BOX = "box" }
}

/** The kinds of documents. The name is a sentence the app translates. */
enum class IdKind(val title: String) { ID_CARD("ID card"), PASSPORT("Passport"), LICENSE("Driver's license"), VEHICLE("Vehicle registration"), INSURANCE("Insurance card"), RESIDENCE("Residence card"), WARRANTY("Warranty"), OTHER("Other document") }

data class IdDocument(
    val id: Long = 0, val kind: IdKind, val title: String = "", val name: String = "", val number: String = "", val issued: CalendarDate? = null, val expires: CalendarDate? = null, val authority: String = "", val notes: String = "",
    val front: String? = null, val back: String? = null, val remind: Boolean = true, val createdAt: Long = 0,
)

@Dao
interface IdDao {
    @Query("SELECT * FROM id_vault_items ORDER BY kind, id") fun all(): Flow<List<IdItemEntity>>
    @Query("SELECT * FROM id_vault_items") suspend fun now(): List<IdItemEntity>
    @Upsert suspend fun upsert(x: IdItemEntity): Long
    @Query("DELETE FROM id_vault_items WHERE id = :id") suspend fun delete(id: Long)
}

/** Documents, locked with AES-256-GCM from Tink before they reach the database, a copy or a file. */
class IdVault(private val db: MizanDatabase, private val photos: ReceiptVault, private val keys: VaultKeys) {
    private val dao = db.documents()

    fun documents(): Flow<List<IdDocument>> = dao.all().map { l -> l.map(::open) }.flowOn(Dispatchers.IO)

    /** For reminders: only what kind it is and when it ends. Nothing has to be unlocked for that. */
    suspend fun ending(): List<Triple<Long, IdKind, CalendarDate>> = dao.now().filter { it.remind }.mapNotNull { x -> x.expires?.let { Triple(x.id, kind(x.kind), it) } }

    private fun kind(name: String) = IdKind.entries.firstOrNull { it.name == name } ?: IdKind.OTHER

    private fun open(x: IdItemEntity): IdDocument {
        val o = runCatching { JSONObject(unseal(x.sealed).decodeToString()) }.getOrNull()
        fun s(k: String) = o?.optString(k).orEmpty()
        return IdDocument(x.id, kind(x.kind), s("title"), s("name"), s("number"), s("issued").takeIf { it.isNotEmpty() }?.let(CalendarDate::parse), x.expires, s("authority"), if (o == null) UNREADABLE else s("notes"), x.front, x.back, x.remind, x.createdAt)
    }

    suspend fun save(d: IdDocument): Long = withContext(Dispatchers.IO) {
        if (d.notes == UNREADABLE) throw LedgerException(UNREADABLE)
        if (d.title.isBlank() && d.number.isBlank() && d.name.isBlank() && d.front == null) throw LedgerException("Enter a number or a name, or scan the document.")
        val o = JSONObject().put("title", d.title.trim()).put("name", d.name.trim()).put("number", d.number.trim()).put("issued", d.issued?.toString().orEmpty()).put("authority", d.authority.trim()).put("notes", d.notes.trim())
        val now = Clock.now()
        dao.upsert(IdItemEntity(d.id, d.kind.name, d.expires, seal(o.toString().toByteArray()), d.front, d.back, d.remind, if (d.createdAt == 0L) now else d.createdAt, now)).let { if (d.id != 0L) d.id else it }
    }

    suspend fun delete(id: Long) = dao.delete(id)

    // ---- pictures, locked twice: with the key of the vault, and like every photo with the key of the phone

    suspend fun keep(b: Bitmap): String = withContext(Dispatchers.IO) {
        val out = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 88, out)
        "${UUID.randomUUID()}.jpg".also { photos.restore(it, seal(out.toByteArray()).toByteArray()) }
    }
    fun picture(name: String, maxSide: Int = 1_800): Bitmap? = runCatching {
        val bytes = unseal(photos.read(name).decodeToString())
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var s = 1; while (maxOf(bounds.outWidth, bounds.outHeight) / (s * 2) >= maxSide) s *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()

    fun seal(plain: ByteArray): String { val (id, key) = keys.current(); return id + ":" + Base64.encodeToString(AesGcmJce(key).encrypt(plain, id.toByteArray()), Base64.NO_WRAP) }
    fun unseal(sealed: String): ByteArray { val id = sealed.substringBefore(':'); return AesGcmJce(keys.key(id) ?: throw LedgerException(UNREADABLE)).decrypt(Base64.decode(sealed.substringAfter(':'), Base64.NO_WRAP), id.toByteArray()) }

    companion object {
        const val UNREADABLE = "This document was locked on another phone, and its key did not come along."
        /** Days before the end at which somebody is reminded. */
        val REMINDERS = listOf(180, 90, 30, 7)
        /** The next reminder that is due, or null. The nearest one counts, so a phone that was off says it once. */
        fun reminder(expires: CalendarDate, today: CalendarDate): Int? { val left = today.daysUntil(expires); return if (left < 0) null else REMINDERS.filter { left <= it }.minOrNull() }
    }
}
