package app.mizan.budget.account

import app.mizan.budget.security.Sealer
import java.io.File

/** The last copies this phone and the account agreed on, sealed. They show later what each phone has changed since. */
class MetCopies(private val folder: File, private val cipher: Sealer) {
    private val mark = File(folder, "mark")
    /** The newest first. */
    fun names(): List<String> = folder.list().orEmpty().filter { it.endsWith(".met") }.sortedDescending().map { it.removeSuffix(".met") }
    fun read(name: String): ByteArray? = runCatching { cipher.decrypt(File(folder, "$name.met").readBytes()) }.getOrNull()
    /** What the ledger looked like at the last meeting. */
    fun state(): String = runCatching { mark.readText() }.getOrDefault("")
    fun add(name: String, bundle: ByteArray, state: String) {
        folder.mkdirs()
        val next = File(folder, "new"); next.writeBytes(cipher.encrypt(bundle)); next.renameTo(File(folder, "$name.met"))
        mark.writeText(state)
        names().drop(KEEP).forEach { File(folder, "$it.met").delete() }
    }
    fun clear() { folder.deleteRecursively() }

    private companion object { const val KEEP = 4 }
}
