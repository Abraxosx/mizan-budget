package app.mizan.budget.data

import android.content.Context
import app.mizan.budget.security.KeystoreCipher
import app.mizan.budget.security.Sealer
import java.io.File
import org.json.JSONObject

/**
 * Long forms that were left halfway. They hold amounts and names, so the file is sealed like the photos, and it never leaves this
 * phone. A draft belongs to one version of the app, because a form may ask for other things after an update.
 */
class FormDrafts(context: Context, private val version: Int = app.mizan.budget.BuildConfig.VERSION_CODE, private val cipher: Sealer = KeystoreCipher(KeystoreCipher.FILES)) {
    private val file = File(context.noBackupFilesDir, "forms.draft")
    private var all: JSONObject? = null

    @Synchronized private fun load(): JSONObject = all ?: (runCatching { JSONObject(String(cipher.decrypt(file.readBytes()))) }.getOrNull()?.takeIf { it.optInt(VERSION) == version } ?: JSONObject().put(VERSION, version)).also { all = it }
    @Synchronized private fun write() { runCatching { file.writeBytes(cipher.encrypt(load().toString().toByteArray())) } }

    @Synchronized fun read(form: String): String? = load().optString(form).ifEmpty { null }
    @Synchronized fun save(form: String, content: String) { if (read(form) == content) return; load().put(form, content); write() }
    @Synchronized fun clear(form: String) { if (!load().has(form)) return; load().remove(form); write() }
    /** The forms of a page that wait to be finished, such as every one that begins with "installment:". */
    @Synchronized fun waiting(prefix: String): List<String> = load().keys().asSequence().filter { it.startsWith(prefix) }.toList()

    private companion object { const val VERSION = "#version" }
}
