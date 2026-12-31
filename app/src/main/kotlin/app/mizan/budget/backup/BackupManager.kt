package app.mizan.budget.backup

import app.mizan.core.data.LedgerSync
import app.mizan.core.data.SyncLedger
import app.mizan.core.data.SyncRow
import app.mizan.core.data.SyncShape
import org.json.JSONArray
import org.json.JSONObject
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.sqlite.db.SupportSQLiteDatabase
import app.mizan.budget.data.MizanDatabase
import app.mizan.budget.data.rest
import app.mizan.budget.data.ReceiptVault
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.security.KeystoreCipher
import app.mizan.budget.security.PasswordHash
import app.mizan.budget.security.Sealer
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [key] is an English sentence the app translates. */
class BackupException(val key: String, cause: Throwable? = null) : Exception(key, cause)

/**
 * File layout: "MIZANBAK", version, PBKDF2 iterations, 16-byte salt, then a Tink AES-256-GCM-HKDF
 * stream around a zip with one JSON file per table and the receipt photos.
 */
object BackupCrypto {
    private val MAGIC = "MIZANBAK".toByteArray(Charsets.US_ASCII)
    private const val VERSION = 1
    private const val SEGMENT = 1 shl 20

    fun encrypt(out: OutputStream, password: CharArray, iterations: Int = PasswordHash.BACKUP_ITERATIONS): OutputStream {
        val salt = PasswordHash.salt()
        val data = DataOutputStream(out)
        data.write(MAGIC)
        data.writeInt(VERSION)
        data.writeInt(iterations)
        data.write(salt)
        data.flush()
        return cipher(password, salt, iterations).newEncryptingStream(out, header(iterations, salt))
    }

    fun decrypt(input: InputStream, password: CharArray): InputStream {
        val data = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        try {
            data.readFully(magic)
            if (!magic.contentEquals(MAGIC)) throw BackupException(NOT_A_BACKUP)
            val version = data.readInt()
            if (version > VERSION) throw BackupException("This backup was made by a newer version of the app. Update Mizan, then try again.")
            if (version != VERSION) throw BackupException(NOT_A_BACKUP)
            val iterations = data.readInt()
            if (iterations !in 1_000..2_000_000) throw BackupException(NOT_A_BACKUP)
            val salt = ByteArray(16).also { data.readFully(it) }
            return cipher(password, salt, iterations).newDecryptingStream(input, header(iterations, salt))
        } catch (e: java.io.EOFException) {
            throw BackupException(NOT_A_BACKUP, e)
        }
    }

    /** How a file was made, readable without its password. Null when it is no backup at all. */
    data class Made(val version: Int, val iterations: Int) { val tooNew: Boolean get() = version > VERSION }
    fun made(file: ByteArray): Made? = runCatching {
        val d = DataInputStream(file.inputStream()); val magic = ByteArray(MAGIC.size).also { d.readFully(it) }
        if (magic.contentEquals(MAGIC)) Made(d.readInt(), d.readInt()) else null
    }.getOrNull()

    /** The whole header is authenticated, so changing any part of it makes the file fail to open. */
    private fun header(iterations: Int, salt: ByteArray): ByteArray =
        java.nio.ByteBuffer.allocate(MAGIC.size + 8 + salt.size).put(MAGIC).putInt(VERSION).putInt(iterations).put(salt).array()

    private fun cipher(password: CharArray, salt: ByteArray, iterations: Int): AesGcmHkdfStreaming =
        AesGcmHkdfStreaming(PasswordHash.derive(password, salt, iterations), "HmacSha256", 32, SEGMENT, 0)

    const val NOT_A_BACKUP = "This file is not a Mizan backup. Choose a file that ends in .bak."
    const val WRONG_PASSWORD = "Wrong password, or the file is damaged. Check the password and try again."
}

/** Writes and reads every table generically, so a new table is covered as soon as it is listed. */
class TableDump(private val db: SupportSQLiteDatabase) {
    fun write(table: String, out: OutputStream) {
        val w = JsonWriter(OutputStreamWriter(out, Charsets.UTF_8))
        w.beginArray()
        db.query("SELECT * FROM `$table`").use { c ->
            while (c.moveToNext()) {
                w.beginObject()
                for (i in 0 until c.columnCount) {
                    w.name(c.getColumnName(i))
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> w.nullValue()
                        Cursor.FIELD_TYPE_INTEGER -> w.value(c.getLong(i))
                        Cursor.FIELD_TYPE_BLOB -> w.value(BLOB + Base64.encodeToString(c.getBlob(i), Base64.NO_WRAP))
                        else -> w.value(c.getString(i))
                    }
                }
                w.endObject()
            }
        }
        w.endArray()
        w.flush()
    }

    /** Columns that no longer exist are dropped; new ones take their default. */
    fun read(table: String, input: InputStream): Int {
        val known = db.query("PRAGMA table_info(`$table`)").use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
        val r = JsonReader(InputStreamReader(input, Charsets.UTF_8))
        var rows = 0
        r.beginArray()
        while (r.hasNext()) {
            val values = ContentValues()
            r.beginObject()
            while (r.hasNext()) {
                val name = r.nextName()
                if (name !in known) { r.skipValue(); continue }
                when (r.peek()) {
                    JsonToken.NULL -> { r.nextNull(); values.putNull(name) }
                    JsonToken.NUMBER -> values.put(name, r.nextLong())
                    else -> r.nextString().let { if (it.startsWith(BLOB)) values.put(name, Base64.decode(it.removePrefix(BLOB), Base64.NO_WRAP)) else values.put(name, it) }
                }
            }
            r.endObject()
            db.insert(table, SQLiteDatabase.CONFLICT_ABORT, values)
            rows++
        }
        r.endArray()
        return rows
    }

    companion object {
        private const val BLOB = "\u0000b64:"

        fun rows(input: InputStream): List<SyncRow> {
            val r = JsonReader(InputStreamReader(input, Charsets.UTF_8)); val out = ArrayList<SyncRow>()
            r.beginArray()
            while (r.hasNext()) {
                val row = LinkedHashMap<String, Any?>()
                r.beginObject()
                while (r.hasNext()) { val name = r.nextName(); row[name] = when (r.peek()) { JsonToken.NULL -> { r.nextNull(); null }; JsonToken.NUMBER -> r.nextLong(); else -> r.nextString().let { if (it.startsWith(BLOB)) Base64.decode(it.removePrefix(BLOB), Base64.NO_WRAP) else it } } }
                r.endObject(); out += row
            }
            r.endArray()
            return out
        }

        fun rows(c: Cursor): List<SyncRow> = buildList {
            while (c.moveToNext()) add((0 until c.columnCount).associate { i -> c.getColumnName(i) to when (c.getType(i)) { Cursor.FIELD_TYPE_NULL -> null; Cursor.FIELD_TYPE_INTEGER -> c.getLong(i); Cursor.FIELD_TYPE_BLOB -> c.getBlob(i); else -> c.getString(i) } })
        }

        /** A name that only one of two rows may have stays with the first. Columns of an older version are left out. */
        fun insert(db: SupportSQLiteDatabase, table: String, row: SyncRow) {
            val known = db.query("PRAGMA table_info(`$table`)").use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
            val v = ContentValues(); row.forEach { (k, x) -> if (k in known) when (x) { null -> v.putNull(k); is Long -> v.put(k, x); is ByteArray -> v.put(k, x); else -> v.put(k, "$x") } }
            db.insert(table, SQLiteDatabase.CONFLICT_IGNORE, v)
        }
    }
}

data class Snapshot(val file: File, val reason: String, val createdAt: Long)

class BackupManager(
    private val context: Context,
    private val db: MizanDatabase,
    private val vault: ReceiptVault,
    private val settings: SettingsStore,
    private val secrets: Sealer = KeystoreCipher(KeystoreCipher.FILES),
    private val keys: app.mizan.budget.vault.VaultKeys = app.mizan.budget.vault.VaultKeys(context, secrets),
) {
    private val snapshots = File(context.filesDir, "snapshots")
    private val savedPassword = File(context.noBackupFilesDir, "backup.key")

    /** [photoBytes] limits the receipt photos; the newest come first. */
    suspend fun export(out: OutputStream, password: String, photoBytes: Long = Long.MAX_VALUE) = withContext(Dispatchers.IO) {
        val preferences = settings.portable()
        BackupCrypto.encrypt(out, password.toCharArray()).use { writeZip(it, preferences, photoBytes) }
    }

    /** An encrypted backup in a file of its own while [use] runs. Hundreds of photos would not fit into memory. */
    suspend fun <T> packed(password: String, photoBytes: Long = Long.MAX_VALUE, use: suspend (File) -> T): T = withContext(Dispatchers.IO) {
        val file = File.createTempFile(UPLOAD, ".tmp", context.cacheDir)
        try {
            file.outputStream().use { export(it, password, photoBytes) }
            use(file)
        } finally {
            file.delete()
        }
    }

    /** Copies that were being unpacked when the app was stopped hold readable data, so they go first. */
    fun removeLeftovers() {
        // The scanner's pages of today may belong to an entry that is still being written.
        File(context.cacheDir, "capture").listFiles { f -> System.currentTimeMillis() - f.lastModified() > 86_400_000L }?.forEach { it.delete() }
        context.cacheDir.listFiles { f -> f.name.startsWith(UPLOAD) && System.currentTimeMillis() - f.lastModified() > 86_400_000L }?.forEach { it.delete() }
        for (name in listOf(RESTORE, ROLLBACK, EXPORT, DOWNLOAD, "shared.pdf")) File(context.cacheDir, name).delete()
    }

    /** The photos something refers to, the newest first. */
    suspend fun photos(): List<String> { val used = db.planning().receiptFiles().toSet(); return vault.newestFirst().filter { it in used } }
    fun photo(name: String): ByteArray? = runCatching { vault.read(name) }.getOrNull()
    fun putPhoto(name: String, bytes: ByteArray) = vault.restore(name, bytes)

    /** Decrypts and checks the whole file before touching the ledger, and keeps a way back. */
    suspend fun restore(input: InputStream, password: String): Int = withContext(Dispatchers.IO) {
        val plain = File(context.cacheDir, RESTORE)
        try {
            unpack(input, password.toCharArray(), plain)
            snapshot("restore")
            unzip(plain)
        } finally {
            plain.delete()
        }
    }

    /** What came of [merge]: rows from the copy, and rows of this phone that were added to them. */
    data class Merged(val restored: Int, val added: Int, val before: Snapshot)

    /** Loads a copy and adds what is on this phone to it. All of it or nothing, with a way back. */
    suspend fun merge(input: InputStream, password: String): Merged = withContext(Dispatchers.IO) {
        val plain = File(context.cacheDir, RESTORE)
        try {
            unpack(input, password.toCharArray(), plain)
            val before = snapshot("merge")
            var added = 0
            val raw = db.openHelper.writableDatabase
            val (rows, preferences) = plain.inputStream().use { source ->
                readZip(source, before = { Merger(raw).read(MizanDatabase.TABLES) }) { mine -> added = Merger(raw).add(mine) }
            }
            preferences?.let { settings.restorePortable(it) }
            Merged(rows, added, before)
        } finally { plain.delete() }
    }

    private fun unpack(input: InputStream, password: CharArray, target: File) {
        try {
            BackupCrypto.decrypt(input, password).use { source -> target.outputStream().use { source.copyTo(it) } }
        } catch (e: BackupException) {
            throw e
        } catch (e: IOException) {
            if (context.cacheDir.usableSpace < LOW_SPACE) throw BackupException("There is not enough free storage. Free up some space, then try again.", e)
            throw BackupException(BackupCrypto.WRONG_PASSWORD, e)
        }
    }

    private suspend fun unzip(plain: File): Int {
        val (rows, preferences) = plain.inputStream().use { readZip(it) }
        // Only after the ledger is safely in place.
        preferences?.let { settings.restorePortable(it) }
        return rows
    }

    private fun writeZip(out: OutputStream, preferences: String, photoBytes: Long, chain: List<String> = emptyList()) {
        val raw = db.openHelper.writableDatabase
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("schema"))
            zip.write(MizanDatabase.VERSION.toString().toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("settings.json"))
            zip.write(preferences.toByteArray())
            zip.closeEntry()
            if (chain.isNotEmpty()) { zip.putNextEntry(ZipEntry("chain")); zip.write(chain.joinToString("\n").toByteArray()); zip.closeEntry() }
            zip.putNextEntry(ZipEntry("vault.keys"))
            zip.write(keys.export().toByteArray())
            zip.closeEntry()
            // One transaction, so the tables all show the same moment.
            raw.beginTransactionNonExclusive()
            try {
                val dump = TableDump(raw)
                for (t in MizanDatabase.TABLES) {
                    zip.putNextEntry(ZipEntry("tables/$t.json"))
                    dump.write(t, zip)
                    zip.closeEntry()
                }
                raw.setTransactionSuccessful()
            } finally {
                raw.endTransaction()
            }
            var room = photoBytes
            for (name in if (photoBytes > 0) vault.newestFirst() else emptyList()) {
                room -= vault.size(name)
                if (room < 0) break
                // One damaged photo must not stand in the way of every backup.
                val photo = runCatching { vault.read(name) }.getOrNull() ?: continue
                zip.putNextEntry(ZipEntry("receipts/$name"))
                zip.write(photo)
                zip.closeEntry()
            }
        }
    }

    private fun readZip(input: InputStream, before: () -> List<Merger.Row> = { emptyList() }, after: (List<Merger.Row>) -> Unit = {}): Pair<Int, String?> {
        var preferences: String? = null
        var locks: String? = null
        val raw = db.openHelper.writableDatabase
        var rows = 0
        var sawSchema = false
        db.runInTransaction {
            raw.execSQL("PRAGMA defer_foreign_keys = ON")
            val mine = before()
            db.rest(true)
            for (t in MizanDatabase.TABLES.reversed()) raw.execSQL("DELETE FROM `$t`")
            val dump = TableDump(raw)
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    when {
                        e.name == "schema" -> {
                            sawSchema = true
                            val version = zip.readBytes().decodeToString().trim().toIntOrNull() ?: throw BackupException(BackupCrypto.NOT_A_BACKUP)
                            if (version > MizanDatabase.VERSION) throw BackupException("This backup was made by a newer version of the app. Update Mizan, then try again.")
                        }
                        e.name == "settings.json" -> preferences = zip.readBytes().decodeToString()
                        e.name == "vault.keys" -> locks = zip.readBytes().decodeToString()
                        e.name.startsWith("tables/") -> {
                            val table = e.name.removePrefix("tables/").removeSuffix(".json").let { MizanDatabase.RENAMED[it] ?: it }
                            if (table in MizanDatabase.TABLES) rows += dump.read(table, Unclosable(zip))
                        }
                        // The vault only accepts its own flat file names, so a crafted path cannot escape.
                        e.name.startsWith("receipts/") -> vault.restore(e.name.removePrefix("receipts/"), zip.readBytes())
                    }
                }
            }
            if (!sawSchema) throw BackupException(BackupCrypto.NOT_A_BACKUP)
            after(mine)
            app.mizan.budget.data.AccountsAndFood.tidy(raw)
            db.rest(false)
        }
        locks?.let(keys::add)
        db.invalidationTracker.refreshVersionsAsync()
        return rows to preferences
    }

    /** Silent safety copy, encrypted with a Keystore key. The newest [KEEP] are kept. */
    suspend fun snapshot(reason: String): Snapshot = withContext(Dispatchers.IO) {
        snapshots.mkdirs()
        val at = System.currentTimeMillis()
        val file = File(snapshots, "$at-$reason.snap")
        val preferences = settings.portable()
        val password = java.util.UUID.randomUUID().toString()
        file.outputStream().use { out ->
            val sealed = secrets.encrypt(password.toByteArray())
            DataOutputStream(out).apply { writeInt(sealed.size); write(sealed); flush() }
            // The password is random, so stretching it would only cost time.
            BackupCrypto.encrypt(out, password.toCharArray(), iterations = 1_000).use { writeZip(it, preferences, photoBytes = 0) }
        }
        listSnapshots().drop(KEEP).forEach { it.file.delete() }
        Snapshot(file, reason, at)
    }

    fun listSnapshots(): List<Snapshot> = snapshots.listFiles().orEmpty().mapNotNull { f ->
        val at = f.name.substringBefore('-').toLongOrNull() ?: return@mapNotNull null
        Snapshot(f, f.name.substringAfter('-').removeSuffix(".snap"), at)
    }.sortedByDescending { it.createdAt }

    suspend fun rollback(s: Snapshot): Int = withContext(Dispatchers.IO) {
        val plain = File(context.cacheDir, ROLLBACK)
        try {
            s.file.inputStream().use { input ->
                val data = DataInputStream(input)
                val sealed = ByteArray(data.readInt()).also { data.readFully(it) }
                unpack(input, String(secrets.decrypt(sealed)).toCharArray(), plain)
            }
            unzip(plain)
        } finally {
            plain.delete()
        }
    }

    // ---- two phones of one person, see [LedgerSync]

    /** Everything a copy holds, unpacked. [chain] names the copies it was made from. */
    class Contents(val rows: SyncLedger, val settings: Map<String, Any>, val keys: String?, val chain: List<String>)

    /** The ledger and settings as they are now, without photos and not encrypted. It never leaves the phone like this. */
    suspend fun bundle(chain: List<String>): ByteArray = withContext(Dispatchers.IO) { val preferences = settings.portable(); java.io.ByteArrayOutputStream().also { writeZip(it, preferences, 0, chain) }.toByteArray() }
    suspend fun seal(bundle: ByteArray, password: String): ByteArray = withContext(Dispatchers.IO) { java.io.ByteArrayOutputStream().also { out -> BackupCrypto.encrypt(out, password.toCharArray()).use { it.write(bundle) } }.toByteArray() }
    suspend fun unseal(copy: ByteArray, password: String): ByteArray = withContext(Dispatchers.IO) {
        try { BackupCrypto.decrypt(copy.inputStream(), password.toCharArray()).use { it.readBytes() } } catch (e: BackupException) { throw e } catch (e: IOException) { throw BackupException(BackupCrypto.WRONG_PASSWORD, e) }
    }

    fun open(bundle: ByteArray): Contents {
        val rows = HashMap<String, List<SyncRow>>(); var preferences: Map<String, Any> = emptyMap(); var locks: String? = null; var chain = emptyList<String>(); var schema = 0
        ZipInputStream(bundle.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when {
                    e.name == "schema" -> schema = zip.readBytes().decodeToString().trim().toIntOrNull() ?: 0
                    e.name == "chain" -> chain = zip.readBytes().decodeToString().lines().filter { it.isNotBlank() }
                    e.name == "settings.json" -> preferences = values(zip.readBytes().decodeToString())
                    e.name == "vault.keys" -> locks = zip.readBytes().decodeToString()
                    e.name.startsWith("tables/") -> { val t = e.name.removePrefix("tables/").removeSuffix(".json").let { MizanDatabase.RENAMED[it] ?: it }; if (t in MizanDatabase.TABLES) rows[t] = TableDump.rows(Unclosable(zip)) }
                }
            }
        }
        if (schema == 0) throw BackupException(BackupCrypto.NOT_A_BACKUP)
        if (schema > MizanDatabase.VERSION) throw BackupException("This backup was made by a newer version of the app. Update Mizan, then try again.")
        return Contents(rows, preferences, locks, chain)
    }

    private fun values(json: String): Map<String, Any> = runCatching { JSONObject(json) }.getOrNull()?.let { o -> o.keys().asSequence().associateWith { k -> o.get(k).let { if (it is JSONArray) List(it.length()) { i -> it.getString(i) }.sorted() else if (it is Number) it.toLong() else it } } }.orEmpty()

    /** Tells whether two states are the same. What every phone works out by itself does not count. */
    fun mark(x: Contents): String {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
        fun put(s: String) = hash.update(s.toByteArray())
        for (t in MizanDatabase.TABLES) if (t !in OWN && t !in FAMILY) { put("#$t"); x.rows[t].orEmpty().map { r -> r.toSortedMap().entries.joinToString("|") { (k, v) -> "$k=" + if (v is ByteArray) v.contentHashCode() else v } }.sorted().forEach(::put) }
        x.settings.toSortedMap().forEach { (k, v) -> put("$k=$v") }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    /** Adds what the other phone changed since [base] to this one. All of it or nothing. */
    suspend fun sync(base: Contents, theirs: Contents) = withContext(Dispatchers.IO) {
        val here = values(settings.portable())
        val raw = db.openHelper.writableDatabase
        val shape = SyncShape(Merger.ORDER, MizanDatabase.TABLES.associateWith { t -> db.query("PRAGMA table_info(`$t`)", null).use { c -> buildList { while (c.moveToNext()) if (c.getInt(5) > 0) add(c.getInt(5) to c.getString(1)) }.sortedBy { it.first }.map { it.second } } }, Merger.LINKS, Merger.PARENT, ::relink, OWN, FAMILY)
        db.runInTransaction {
            raw.execSQL("PRAGMA defer_foreign_keys = ON")
            val mine = MizanDatabase.TABLES.associateWith { t -> raw.query("SELECT * FROM `$t`").use(TableDump::rows) }
            val merged = LedgerSync(shape).merge(base.rows, mine, theirs.rows)
            db.rest(true)
            for (t in MizanDatabase.TABLES.reversed()) raw.execSQL("DELETE FROM `$t`")
            for (t in MizanDatabase.TABLES) merged[t].orEmpty().forEach { r -> TableDump.insert(raw, t, r) }
            db.rest(false)
        }
        theirs.keys?.let(keys::add)
        db.invalidationTracker.refreshVersionsAsync()
        val all = LedgerSync.settings(base.settings, here, theirs.settings)
        if (all != here) settings.restorePortable(JSONObject().also { o -> all.forEach { (k, v) -> o.put(k, if (v is List<*>) JSONArray(v) else v) } }.toString())
    }

    private fun relink(table: String, row: SyncRow, at: (String, Long) -> Long): SyncRow = when (table) {
        "budgets" -> row + ("categoryIds" to "${row["categoryIds"]}".split(',').mapNotNull { it.toLongOrNull() }.joinToString(",") { "${at("categories", it)}" })
        "item_styles" -> Merger.STYLED["${row["kind"]}"]?.let { t -> row + ("refId" to at(t, row["refId"] as Long)) } ?: row
        "entry_links", "attachments" -> Merger.LINKED["${row["kind"]}"]?.let { t -> row + ("refId" to at(t, row["refId"] as Long)) } ?: row
        "shared_spaces" -> row + ("localId" to at(if (row["kind"] == "outing") "outings" else "split_groups", row["localId"] as Long))
        else -> row
    }

    /** Password for unattended Drive backups, readable only through the Keystore. */
    fun rememberPassword(password: String?) { if (password == null) savedPassword.delete() else savedPassword.writeBytes(secrets.encrypt(password.toByteArray())) }
    fun rememberedPassword(): String? = runCatching { if (savedPassword.exists()) String(secrets.decrypt(savedPassword.readBytes())) else null }.getOrNull()

    /** Hides the zip's stream end from readers that would close it. */
    private class Unclosable(private val inner: InputStream) : InputStream() {
        override fun read(): Int = inner.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len)
        override fun close() = Unit
    }

    companion object {
        /** Rates and worths of a day are worked out on every phone. */
        private val OWN = setOf("fx_rates", "asset_days", "undo_log", "asset_market", "asset_prices", "outbox")
        /** The family has a sync of its own. */
        private val FAMILY = MizanDatabase.TABLES.filter { it.startsWith("family_") }.toSet()
        const val EXPORT = "export.tmp"
        const val DOWNLOAD = "download.tmp"
        private const val UPLOAD = "upload-"
        private const val KEEP = 5
        private const val RESTORE = "restore.tmp"
        private const val ROLLBACK = "rollback.tmp"
        private const val LOW_SPACE = 5L * 1024 * 1024
    }
}
