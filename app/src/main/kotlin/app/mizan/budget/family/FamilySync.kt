package app.mizan.budget.family

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FamilyRepository
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.platform.SecureHttp
import app.mizan.core.data.FamilyAccess
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.ErrorKind
import java.io.IOException
import java.net.Socket
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject

/** What the line at the top of the family page says. */
sealed interface SyncStatus {
    data object Unknown : SyncStatus
    data object Syncing : SyncStatus
    data class Synced(val at: Long) : SyncStatus
    data object Offline : SyncStatus
    /** [key] is a sentence. [setup] when only whoever runs the server can help. */
    data class Problem(val key: String, val setup: Boolean) : SyncStatus
}

/**
 * Keeps the family up to date while the app is open: every change goes out at once, and the server announces what the others
 * wrote over a connection that stays open. While the app is closed, WorkManager does the same every now and then.
 */
class FamilySync(
    context: Context, private val family: FamilyRepository, private val scope: CoroutineScope,
    private val connect: (URI) -> Socket = { SecureHttp.socket(it.host, if (it.port > 0) it.port else 443) },
) {
    private val network = context.getSystemService(ConnectivityManager::class.java)
    /** Every family has a line of its own. Trouble in one says nothing about the others. */
    private val states = MutableStateFlow<Map<String, SyncStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, SyncStatus>> = states.asStateFlow()
    /** The families whose news the server tells this phone by itself. */
    private val open = MutableStateFlow<Set<String>>(emptySet())
    val live: StateFlow<Set<String>> = open.asStateFlow()

    private val wanted = Channel<Unit>(Channel.CONFLATED)
    private var line: Job? = null

    init { scope.launch(Dispatchers.IO) { for (x in wanted) once() } }

    private fun cutOff(): Boolean = network != null && runCatching { network.activeNetwork == null }.getOrDefault(false)

    /** Asks for a sync and returns at once. Several wishes in a row become one. */
    fun now() { wanted.trySend(Unit) }

    /** One exchange with the server for every family. True means that everything went through. */
    suspend fun once(): Boolean {
        val ids = family.ids()
        states.update { m -> m.filterKeys { it in ids } }
        // Without any network the answer is known at once. A try would say "Syncing" until it runs out of time.
        if (cutOff()) { offline(ids); return false }
        return ids.map { once(it) }.all { it }
    }

    private fun offline(ids: List<String>) = states.update { m -> m + ids.associateWith { SyncStatus.Offline } }
    private fun set(id: String, x: SyncStatus) = states.update { it + (id to x) }

    private suspend fun once(id: String): Boolean {
        val before = states.value[id] ?: SyncStatus.Unknown
        set(id, SyncStatus.Syncing)
        return try {
            set(id, if (family.sync(id)) SyncStatus.Synced(Clock.now()) else SyncStatus.Unknown); true
        } catch (e: CancellationException) { set(id, before); throw e
        } catch (e: FamilySetupException) { set(id, SyncStatus.Problem(e.key, setup = true)); false
        } catch (e: LedgerException) { set(id, SyncStatus.Problem(e.key, setup = false)); false
        } catch (e: IOException) { set(id, SyncStatus.Offline); false
        } catch (e: Exception) { Diagnostics.error(ErrorKind.FAMILY, e); set(id, SyncStatus.Problem("Family sync stopped because of an error. It is tried again later.", setup = false)); false }
    }

    /** While the app is in front. */
    fun start() {
        if (line?.isActive == true) return
        line = scope.launch(Dispatchers.IO) {
            // Only families that are on the server need any of this.
            family.families.map { l -> l.filter { !it.demo && it.access == FamilyAccess.OPEN }.map { it.id }.toSet() }.distinctUntilChanged().collectLatest { ids -> if (ids.isNotEmpty()) coroutineScope { launch { watchNetwork(ids) }; ids.forEach { id -> launch { listen(id) } } } }
        }
    }

    fun stop() { line?.cancel(); line = null; open.value = emptySet() }

    private suspend fun watchNetwork(ids: Set<String>) {
        val callback = object : ConnectivityManager.NetworkCallback() { override fun onAvailable(n: Network) = now(); override fun onLost(n: Network) { if (cutOff()) offline(ids.toList()) } }
        val asked = runCatching { network?.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), callback) }.isSuccess
        // Without that right the first sync still has to happen.
        now()
        try { while (true) { delay(POLL); if (!open.value.containsAll(ids)) now() } } finally { if (asked) runCatching { network?.unregisterNetworkCallback(callback) } }
    }

    /** Stays connected and asks for a sync whenever the server mentions a new packet. */
    private suspend fun listen(id: String) {
        var pause = 2_000L
        while (true) {
            val began = Clock.now()
            try { family.liveLine(id)?.let { Announcements(connect).hold(it, { open.update { l -> l + id }; now() }, ::now) } } catch (e: CancellationException) { throw e } catch (_: Exception) { } finally { open.update { l -> l - id } }
            // Long talks end because the sign-in runs out. Those may go on at once.
            if (Clock.now() - began > 60_000) pause = 2_000L
            delay(pause); pause = minOf(pause * 2, 60_000L)
        }
    }

    private companion object { const val POLL = 60_000L; }
}

/** The connection over which the server says that there is something new. What it is has to be fetched with a sync. */
class Announcements(private val connect: (URI) -> Socket = { SecureHttp.socket(it.host, if (it.port > 0) it.port else 443) }) {
    /** Returns when the connection ends. [opened] is called once news are announced, because what came before was not. */
    suspend fun hold(line: FamilyRepository.LiveLine, opened: () -> Unit, news: () -> Unit) = coroutineScope {
        val address = URI(line.address)
        val socket = runInterruptible(Dispatchers.IO) { connect(address) }
        // Reading cannot be interrupted. Closing the socket ends it.
        val ws = try { WebSocket(socket, address) } catch (e: Exception) { runCatching { socket.close() }; throw e }
        val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { runCatching { socket.close() } } }
        // The answers to the heartbeat arrive more often than this, so silence means that the line is dead.
        socket.soTimeout = 70_000
        val beat = launch(Dispatchers.IO) {
            var n = 1
            while (isActive) { delay(25_000); runCatching { ws.send(message("phoenix", "heartbeat", JSONObject(), ++n)) }.onFailure { runCatching { socket.close() }; return@launch } }
        }
        // The rules of the server allow a sign-in for an hour. Before that the connection is made anew with a fresh one.
        val renew = launch { delay(RENEW); runCatching { socket.close() } }
        try {
            val changes = JSONArray().put(JSONObject().put("event", "INSERT").put("schema", "public").put("table", "family_packets").put("filter", "family_id=eq.${line.familyId}"))
            val config = JSONObject().put("broadcast", JSONObject().put("ack", false).put("self", false)).put("presence", JSONObject().put("key", "")).put("postgres_changes", changes)
            ws.send(message("realtime:family-${line.familyId}", "phx_join", JSONObject().put("config", config).put("access_token", line.token), 1))
            while (isActive) {
                val o = JSONObject(ws.read() ?: break)
                when (o.optString("event")) {
                    "postgres_changes" -> news()
                    "system" -> if (o.optJSONObject("payload")?.optString("status") == "ok") opened()
                    "phx_error", "phx_close" -> break
                    "phx_reply" -> if (o.optString("ref") == "1" && o.optJSONObject("payload")?.optString("status") == "error") break
                }
            }
        } finally { ws.close(); beat.cancel(); renew.cancel(); closer.cancel() }
    }

    private fun message(topic: String, event: String, payload: JSONObject, ref: Int) = JSONObject().put("topic", topic).put("event", event).put("payload", payload).put("ref", "$ref").put("join_ref", "1").toString()

    private companion object { const val RENEW = 50 * 60_000L }
}
