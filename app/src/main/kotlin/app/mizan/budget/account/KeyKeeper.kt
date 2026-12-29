package app.mizan.budget.account

import android.content.Context
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.DeleteBytesRequest
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Remembers the key of an account across a new installation, so that a login with Google is enough to open the copies again.
 * Everything here may fail, for example on a phone without Google services. Then the password is asked for.
 */
interface KeyKeeper {
    suspend fun keep(user: String, key: String): Boolean
    suspend fun find(user: String): String?
    suspend fun forget(user: String)

    object None : KeyKeeper {
        override suspend fun keep(user: String, key: String) = false
        override suspend fun find(user: String): String? = null
        override suspend fun forget(user: String) = Unit
    }
}

/** Block Store of Google Play services. It leaves the phone only sealed with the screen lock, which Google cannot open. */
class BlockStoreKeeper(context: Context) : KeyKeeper {
    private val store = Blockstore.getClient(context)
    private fun name(user: String) = "account.$user"
    private suspend fun <T> quietly(block: suspend () -> T): T? = try { withTimeoutOrNull(8_000) { block() } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    override suspend fun keep(user: String, key: String): Boolean {
        val sealed = quietly { store.isEndToEndEncryptionAvailable.await() } == true
        quietly { store.storeBytes(StoreBytesData.Builder().setKey(name(user)).setBytes(key.toByteArray()).setShouldBackupToCloud(sealed).build()).await() }
        return find(user) == key
    }
    override suspend fun find(user: String): String? = quietly { store.retrieveBytes(RetrieveBytesRequest.Builder().setKeys(listOf(name(user))).build()).await().blockstoreDataMap[name(user)]?.bytes?.decodeToString()?.takeIf { it.isNotEmpty() } }
    override suspend fun forget(user: String) { quietly { store.deleteBytes(DeleteBytesRequest.Builder().setKeys(listOf(name(user))).build()).await() } }
}
