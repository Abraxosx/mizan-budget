package app.mizan.budget.data

import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.security.DatabaseKey
import app.mizan.budget.security.KeyLostException
import app.mizan.core.domain.ErrorKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Opens the encrypted ledger once, off the main thread, before any screen or background job may use it. */
class StartupGate(private val key: DatabaseKey, private val database: () -> MizanDatabase, private val afterwards: suspend () -> Unit) {
    enum class State { OPENING, READY, KEY_LOST, DAMAGED }

    private val current = MutableStateFlow(State.OPENING)
    val state: StateFlow<State> = current.asStateFlow()
    private val done = CompletableDeferred<Boolean>()

    suspend fun open() = withContext(Dispatchers.IO) {
        val result = try {
            database().openHelper.writableDatabase
            afterwards()
            State.READY
        } catch (e: Exception) {
            Diagnostics.error(ErrorKind.DATABASE, e)
            if (generateSequence<Throwable>(e) { it.cause }.any { it is KeyLostException }) State.KEY_LOST else State.DAMAGED
        }
        current.value = result
        done.complete(result == State.READY)
    }

    suspend fun isReady(): Boolean = done.await()

    /** Leaves the unreadable ledger behind. The app has to be started again afterwards. */
    fun startFresh() = key.delete()
}
