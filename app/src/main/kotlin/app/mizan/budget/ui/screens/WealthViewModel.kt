package app.mizan.budget.ui.screens

import app.mizan.budget.data.Clock
import app.mizan.budget.data.LoyaltyCardEntity
import app.mizan.budget.data.RoomLedgerRepository
import app.mizan.budget.data.RoomWealthRepository
import app.mizan.budget.data.SettingsStore
import app.mizan.budget.data.ShareRepository
import app.mizan.budget.platform.AssetUpdater
import app.mizan.budget.platform.Exchange
import app.mizan.budget.platform.ExchangeKey
import app.mizan.budget.platform.Quote
import app.mizan.budget.ui.Messages
import app.mizan.budget.ui.MizanViewModel
import app.mizan.core.data.FxRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.Account
import app.mizan.core.domain.Chain
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Holding
import app.mizan.core.domain.SharedGroup
import app.mizan.core.domain.SplitCost
import app.mizan.core.domain.SplitGroup
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Currencies
import app.mizan.core.math.Fx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Investments, shared costs and shop cards. */
class WealthViewModel(private val wealth: RoomWealthRepository, private val assets: AssetUpdater, private val ledger: RoomLedgerRepository, private val settings: SettingsStore, private val fx: FxRepository, private val share: ShareRepository, private val scanner: app.mizan.budget.scan.ReceiptScannerManager, private val context: android.content.Context) : MizanViewModel() {
    val groups: StateFlow<List<SplitGroup>?> = wealth.groups().keepOrNull()
    val costs: StateFlow<List<SplitCost>?> = wealth.costs().keepOrNull()
    val cards: StateFlow<List<LoyaltyCardEntity>?> = wealth.cards().keepOrNull()

    private fun <T> kotlinx.coroutines.flow.Flow<T>.keepOrNull(): StateFlow<T?> = (this as kotlinx.coroutines.flow.Flow<T?>).keep(null)

    val trades: StateFlow<List<app.mizan.core.domain.AssetTrade>> = wealth.trades().keep(emptyList())
    val market: StateFlow<Map<Pair<app.mizan.core.domain.AssetKind, String>, app.mizan.core.domain.MarketInfo>> = wealth.market().keep(emptyMap())
    val history: StateFlow<Map<Pair<app.mizan.core.domain.AssetKind, String>, List<Pair<CalendarDate, Long>>>> = wealth.prices().keep(emptyMap())
    val watched: StateFlow<List<app.mizan.core.domain.AssetWatch>> = wealth.watched().keep(emptyList())
    fun watch(x: app.mizan.core.domain.AssetWatch, done: () -> Unit) = busyWork(done) { wealth.watch(x.copy(told = "")); assets.run(); schedule() }
    fun unwatch(x: app.mizan.core.domain.AssetWatch) = work { wealth.unwatch(x); schedule(); Messages.show("Removed", undo = { wealth.watch(x); schedule() }) }
    private suspend fun schedule() = app.mizan.budget.platform.Schedule.prices(context, wealth.watchedNow().any { it.above != null || it.below != null })
    fun shift(h: Holding, side: app.mizan.core.domain.TradeSide, quantity: Long, worth: Long, day: CalendarDate, note: String, done: () -> Unit) = busyWork(done) { wealth.shift(h, side, quantity, worth, day, note); assets.remember() }
    fun forget(x: app.mizan.core.domain.AssetTrade) = work { wealth.forgetTrade(x.id); Messages.show("Removed", undo = { wealth.restoreTrade(x) }) }
    /** A year of prices for the coins that are here. The list then learns which ones, so it is asked first. */
    fun coinHistory(on: Boolean) = busyWork { settings.update { it.copy(coinHistory = on) }; if (on) assets.run() }

    private val working = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = working

    private fun busyWork(after: () -> Unit = {}, block: suspend () -> Unit) = work(after) { working.value = true; try { block() } finally { working.value = false } }

    /** [quiet] is the check that runs by itself when the page opens. */
    fun refresh(quiet: Boolean) {
        if (working.value) return
        busyWork {
            if (quiet && Clock.now() - settings.now().lastAssetsAt < FRESH) return@busyWork
            val ok = assets.run()
            if (!quiet) Messages.show(if (ok) "Prices updated" else "No connection. Check your internet and try again.")
        }
    }

    fun buy(h: Holding, quantity: Long, cost: Long, from: Long?, paid: Long, day: CalendarDate, done: () -> Unit) = busyWork(done) { wealth.trade(h, quantity, cost, from, paid, day); assets.run() }
    fun sell(h: Holding, quantity: Long, amount: Long, to: Long?, received: Long, day: CalendarDate, done: () -> Unit) = busyWork(done) { wealth.trade(h, -quantity, amount, to, received, day); assets.remember() }
    fun save(h: Holding, done: () -> Unit) = busyWork(done) { wealth.start(h, Clock.today()); assets.run() }
    fun delete(h: Holding) = work { if (h.linked) assets.unlink(h.source) else wealth.delete(h.id); assets.remember(); if (!h.linked) Messages.show("Removed", undo = { wealth.save(h.copy(id = 0)) }) }
    fun linkAddress(account: Long, chain: Chain, address: String, done: () -> Unit) = busyWork(done) { assets.linkAddress(account, chain, address); Messages.show("Linked") }
    fun linkExchange(account: Long, x: Exchange, key: ExchangeKey, done: () -> Unit) = busyWork(done) { assets.linkExchange(account, x, key); Messages.show("Linked") }
    /** Coins and shares need an account to live in. The first one is made on the way. */
    fun newAccount(a: Account, then: (Long) -> Unit) = work { val id = ledger.saveAccount(a); withContext(Dispatchers.Main) { then(id) } }
    fun lookUp(symbol: String, found: (Quote) -> Unit) = busyWork { val q = assets.stock(symbol); withContext(Dispatchers.Main) { found(q) } }

    /** Today's rate, the one the rest of the app uses. */
    fun convert(amount: Long, from: String, to: String, done: (Long) -> Unit) = work {
        val rate = fx.rate(from, to) ?: throw LedgerException("Add an exchange rate for this currency first.")
        val value = Fx.convert(amount, Currencies.of(from), Currencies.of(to), rate)
        withContext(Dispatchers.Main) { done(value) }
    }

    fun saveGroup(g: SplitGroup, done: (Long) -> Unit) = work { val id = wealth.saveGroup(g); withContext(Dispatchers.Main) { done(id) } }
    fun deleteGroup(g: SplitGroup) = work { if (g.spaceId != null) share.forget(SharedGroup.KIND, g.id); wealth.deleteGroup(g.id) }
    fun leave(g: SplitGroup, person: Int) = work {
        val before = wealth.groupNow(g.id) ?: return@work
        wealth.leaveGroup(g, person)
        Messages.show("%1 was removed", g.members[person], undo = { wealth.saveBack(before.first, before.second) })
    }
    /** Somebody has settled up. If the owner of the phone is one of the two, the money moves in the chosen account as well. It is no income and no spending. */
    fun settle(c: SplitCost, g: SplitGroup, accountId: Long?) = work {
        val out = c.paidBy == 0
        val id = wealth.saveCost(c, g.members.size)
        val entry = accountId?.let { ledger.saveLinked(EntryDraft(type = if (out) TxType.EXPENSE else TxType.INCOME, accountId = it, amount = c.amount, date = c.date, utcMillis = Clock.now(), payee = g.members[if (out) c.shares.indexOfFirst { x -> x > 0 } else c.paidBy], note = g.name, excludeFromStats = true), app.mizan.budget.data.LinkKind.GROUP, id) }
        if (entry != null) wealth.saveCost(c.copy(id = id, transactionId = entry), g.members.size)
        Messages.show("Settled", undo = { if (entry != null) ledger.trashTransactions(setOf(entry)); wealth.deleteCost(c.copy(id = id)) })
    }
    fun deleteCost(c: SplitCost) = work { wealth.deleteCost(c); c.transactionId?.let { ledger.trashTransactions(setOf(it)) } }

    /** [mine] books the owner's own part as an expense, so the budget sees it. Money lent to the others is not spending. */
    fun saveCost(c: SplitCost, g: SplitGroup, mine: Mine?, done: () -> Unit) = work(done) {
        val entry = mine?.let { m -> if (m.amount <= 0) null else ledger.save(EntryDraft(id = c.transactionId ?: 0, type = TxType.EXPENSE, accountId = m.accountId, amount = m.amount, date = c.date, utcMillis = Clock.now(), categoryId = m.categoryId, payee = c.title.trim(), note = g.name)) }
        if (mine == null) c.transactionId?.let { ledger.trashTransactions(setOf(it)) }
        wealth.saveCost(c.copy(transactionId = entry), g.members.size)
    }

    data class Mine(val accountId: Long, val amount: Long, val categoryId: Long?)

    val giftUses: StateFlow<List<app.mizan.budget.data.GiftUseEntity>> = wealth.giftUses().keep(emptyList())
    fun spendGift(c: LoyaltyCardEntity, amount: Long) = work { val id = wealth.spendGift(c.id, amount, "", Clock.today()); Messages.show(if (amount == c.balance) "The card is empty and went to the archive" else "Taken off the card", undo = { wealth.unspendGift(c.id, id) }) }
    /** Front and back, kept encrypted like receipts. */
    fun cardPhotos(pages: List<app.mizan.budget.scan.ScanPage>, done: (List<String>) -> Unit) = work { val l = scanner.keep(pages.take(2)); scanner.forget(pages); withContext(Dispatchers.Main) { done(l) } }
    fun saveCard(c: LoyaltyCardEntity, done: () -> Unit) = work(done) { wealth.saveCard(c) }
    fun deleteCard(id: Long) = work { wealth.deleteCard(id) }

    private companion object { const val FRESH = 10 * 60_000L }
}
