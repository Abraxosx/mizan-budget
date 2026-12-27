package app.mizan.budget.platform

import android.util.JsonReader
import app.mizan.budget.BuildConfig
import app.mizan.budget.data.Clock
import app.mizan.budget.data.SettingsStore
import app.mizan.core.math.Versions
import java.io.InputStreamReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Asks GitHub for the number of the newest release. Nothing about the person or the phone is sent along. */
object UpdateCheck {
    const val PAGE = "https://github.com/Abraxosx/mizan-budget/releases/latest"
    private const val URL = "https://api.github.com/repos/Abraxosx/mizan-budget/releases/latest"

    /** The newest version, "" when nothing has been released yet, or null when GitHub could not be reached. */
    suspend fun latest(): String? = withContext(Dispatchers.IO) {
        try {
            SecureHttp.get(URL, mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "Mizan")) { stream -> tag(JsonReader(InputStreamReader(stream, Charsets.UTF_8))) }
        } catch (e: SecureHttp.HttpException) {
            if (e.code == 404) "" else null
        } catch (_: Exception) {
            null
        }
    }

    /** Only a plain version number is taken over, never any other text from the answer. */
    fun tag(json: JsonReader): String {
        var tag = ""
        json.beginObject()
        while (json.hasNext()) if (json.nextName() == "tag_name") tag = json.nextString() else json.skipValue()
        json.endObject()
        return tag.removePrefix("v").takeIf { Regex("[0-9]{1,4}(\\.[0-9]{1,4}){0,3}").matches(it) }.orEmpty()
    }

    /** Null when GitHub could not be asked, otherwise whether there is something newer than this app. */
    suspend fun run(settings: SettingsStore): Boolean? {
        val found = latest() ?: return null
        settings.update { it.copy(latestVersion = found, lastUpdateCheckAt = Clock.now()) }
        return Versions.isNewer(found, BuildConfig.VERSION_NAME)
    }
}
