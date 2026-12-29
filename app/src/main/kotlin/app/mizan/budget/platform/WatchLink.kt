package app.mizan.budget.platform

import android.content.Context
import app.mizan.budget.data.Clock
import app.mizan.budget.data.FinanceState
import app.mizan.budget.data.FinanceStore
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.StartupGate
import app.mizan.budget.ui.Formatter
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.CategoryKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Shortcuts
import app.mizan.core.domain.Starter
import app.mizan.core.domain.TxSource
import app.mizan.core.domain.TxType
import app.mizan.core.parsing.EntryKind
import app.mizan.core.parsing.QuickAddParser
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Gives a watch with Wear OS three things to show: a title, an amount and up to three shortcuts. Nothing else leaves the phone. */
object WatchLink {
    fun show(context: Context, s: FinanceState, f: Formatter) {
        val on = s.settings.watchOn
        runCatching {
            val r = PutDataMapRequest.create("/mizan/safe").apply {
                if (on) {
                    val l = Shortcuts.shown(s.allShortcuts.filter { it.pinned }, emptyList(), 3)
                    dataMap.putString("title", f.t("Safe to spend")); dataMap.putString("amount", f.money(s.context.safe.total)); dataMap.putString("hint", f.t("%1 a day", f.money(s.context.safe.dailyAllowance)))
                    dataMap.putStringArrayList("keys", ArrayList(l.map { Shortcuts.key(it) })); dataMap.putStringArrayList("names", ArrayList(l.map { it.name }))
                }
            }.asPutDataRequest().setUrgent()
            // Without the services of Google, or without a watch, this simply does nothing.
            Wearable.getDataClient(context).putDataItem(r).addOnFailureListener { }
        }
    }

    /** "coffee 3000" from the watch becomes an entry. Null when no amount was understood. */
    suspend fun write(text: String, s: FinanceState, ledger: RoomLedgerRepository): Long? {
        val account = s.account(s.usualAccount) ?: return null
        val e = QuickAddParser.parseMany(text, account.currency, s.today, s.activeAccounts.map { it.name }).singleOrNull()?.takeIf { it.amount > 0 && it.currency == account.currency } ?: return null
        val type = if (e.kind == EntryKind.INCOME) TxType.INCOME else TxType.EXPENSE
        val kind = if (type == TxType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
        val category = e.categoryHint?.let { h -> Starter.path(h).firstNotNullOfOrNull { n -> s.activeCategories.firstOrNull { it.kind == kind && it.name.equals(n, true) } } }?.id
        val into = e.accountHint?.let { h -> s.activeAccounts.firstOrNull { it.name.equals(h, true) && it.currency == account.currency } } ?: account
        return ledger.save(EntryDraft(type = type, accountId = into.id, amount = e.amount, date = e.date ?: s.today, utcMillis = Clock.now(), categoryId = category, payee = e.merchant.orEmpty(), note = if (e.merchant == null) text.take(200) else "", source = TxSource.VOICE))
    }
}

/** Listens to the watch. What arrives there was tapped or said by whoever wears it. */
class WatchService : WearableListenerService(), KoinComponent {
    private val gate: StartupGate by inject()
    private val settings: SettingsStore by inject()
    private val store: FinanceStore by inject()
    private val ledger: RoomLedgerRepository by inject()
    private val tap: OneTap by inject()

    override fun onMessageReceived(m: MessageEvent) {
        val text = String(m.data).take(300)
        // This runs on a thread of its own, and the system ends it when the work is done.
        runBlocking {
            withTimeoutOrNull(20_000) {
                gate.open(); if (!gate.isReady() || !settings.now().watchOn) return@withTimeoutOrNull
                try { if (m.path == "/mizan/log") tap.log(text) else if (m.path == "/mizan/say") WatchLink.write(text, store.current(), ledger) } catch (_: LedgerException) { }
            }
        }
    }
}
