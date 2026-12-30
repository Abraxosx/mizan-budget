package app.mizan.budget.backup

import android.app.PendingIntent
import android.content.Context
import app.mizan.budget.platform.SecureHttp
import app.mizan.core.data.EncryptedBlobStore
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The user's own Google Drive, limited to this app's hidden folder. Only files that are already
 * encrypted with the user's backup password are ever passed in.
 */
class DriveBlobStore(private val context: Context) : EncryptedBlobStore, app.mizan.budget.account.MirrorStore {
    class NeedsConsent(val intent: PendingIntent) : Exception("Drive access has to be approved first")

    private suspend fun headers(): Map<String, String> {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()
        val result = Identity.getAuthorizationClient(context).authorize(request).await()
        result.pendingIntent?.let { if (result.hasResolution()) throw NeedsConsent(it) }
        return mapOf("Authorization" to "Bearer ${result.accessToken}")
    }

    override suspend fun list(): List<EncryptedBlobStore.Blob> = withContext(Dispatchers.IO) {
        val auth = headers()
        val json = SecureHttp.get("$API/files?spaces=appDataFolder&orderBy=modifiedTime%20desc&pageSize=100&fields=files(id,name,modifiedTime,size)", auth) { it.readBytes().decodeToString() }
        val files = JSONObject(json).getJSONArray("files")
        List(files.length()) { i ->
            files.getJSONObject(i).let { EncryptedBlobStore.Blob(it.getString("id"), it.getString("name"), Instant.parse(it.getString("modifiedTime")).toEpochMilli(), it.optString("size", "0").toLong()) }
        }
    }

    override suspend fun upload(name: String, bytes: ByteArray) = send(name) { it.write(bytes) }
    override suspend fun upload(name: String, file: File) = send(name) { out -> file.inputStream().use { it.copyTo(out) } }

    private suspend fun send(name: String, content: (OutputStream) -> Unit): Unit = withContext(Dispatchers.IO) {
        val auth = headers()
        val boundary = "mizan-${UUID.randomUUID()}"
        val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put("appDataFolder"))
        SecureHttp.request("POST", "$UPLOAD/files?uploadType=multipart&fields=id", auth + ("Content-Type" to "multipart/related; boundary=$boundary"), body = { out ->
            out.write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
            content(out)
            out.write("\r\n--$boundary--".toByteArray())
        }) { it.readBytes() }
        // Keep the newest few; old backups would slowly eat the user's quota.
        // Those of the account are counted on their own, see AccountRepository.mirror.
        if (!name.startsWith(app.mizan.budget.account.AccountRepository.MIRROR)) list().filter { !it.name.startsWith(app.mizan.budget.account.AccountRepository.MIRROR) }.drop(KEEP).forEach { delete(it.id) }
    }

    override suspend fun download(id: String): ByteArray = withContext(Dispatchers.IO) { SecureHttp.get("$API/files/$id?alt=media", headers()) { it.readBytes() } }

    override suspend fun download(id: String, target: File): Unit = withContext(Dispatchers.IO) { SecureHttp.get("$API/files/$id?alt=media", headers()) { input -> target.outputStream().use { input.copyTo(it) } } }

    override suspend fun delete(id: String): Unit = withContext(Dispatchers.IO) { SecureHttp.request("DELETE", "$API/files/$id", headers()) { } }

    private companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val KEEP = 10
    }
}
