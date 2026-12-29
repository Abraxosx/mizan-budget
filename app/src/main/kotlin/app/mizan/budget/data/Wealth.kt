package app.mizan.budget.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import app.mizan.core.data.LedgerException
import app.mizan.core.domain.AssetKind
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.Holding
import app.mizan.core.domain.SplitCost
import app.mizan.core.domain.SplitGroup
import app.mizan.core.domain.SplitMath
import app.mizan.core.domain.TxType
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.MoneyMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray

@Dao
interface WealthDao {
    @Query("SELECT * FROM holdings ORDER BY id") fun holdings(): Flow<List<HoldingEntity>>
    @Query("SELECT * FROM holdings ORDER BY id") suspend fun holdingsNow(): List<HoldingEntity>
    @Query("SELECT * FROM holdings WHERE id = :id") suspend fun holding(id: Long): HoldingEntity?
    @Upsert suspend fun upsertHolding(h: HoldingEntity): Long
    @Query("DELETE FROM holdings WHERE id = :id") suspend fun deleteHolding(id: Long)
    @Query("DELETE FROM holdings WHERE source = :source") suspend fun deleteSource(source: String)

    /** Only the price moves, so a quantity typed at the same moment is not lost. */
    @Query("UPDATE holdings SET price = :price, priceCurrency = :currency, priceAt = :at, priceBefore = :before WHERE id = :id") suspend fun setPrice(id: Long, price: Long, currency: String, at: Long, before: Long)

    @Query("SELECT * FROM asset_days ORDER BY day") fun days(): Flow<List<AssetDayEntity>>
    @Upsert suspend fun upsertDays(l: List<AssetDayEntity>)

    @Query("SELECT * FROM split_groups ORDER BY archived, createdAt DESC") fun groups(): Flow<List<SplitGroupEntity>>
    @Query("SELECT * FROM split_groups WHERE id = :id") suspend fun group(id: Long): SplitGroupEntity?
    @Upsert suspend fun upsertGroup(g: SplitGroupEntity): Long
    @Query("DELETE FROM split_groups WHERE id = :id") suspend fun deleteGroup(id: Long)
    @Query("SELECT * FROM split_costs ORDER BY date DESC, id DESC") fun costs(): Flow<List<SplitCostEntity>>
    @Query("SELECT * FROM split_costs WHERE groupId = :group") suspend fun costsNow(group: Long): List<SplitCostEntity>
    @Upsert suspend fun upsertCost(c: SplitCostEntity): Long
    @Query("DELETE FROM split_costs WHERE id = :id") suspend fun deleteCost(id: Long)

    @Query("SELECT * FROM loyalty_gift_cards ORDER BY name COLLATE NOCASE") fun cards(): Flow<List<LoyaltyCardEntity>>
    @Query("SELECT * FROM loyalty_gift_cards WHERE id = :id") suspend fun card(id: Long): LoyaltyCardEntity?
    @Query("SELECT * FROM gift_card_uses ORDER BY date DESC, id DESC") fun giftUses(): Flow<List<GiftUseEntity>>
    @Query("SELECT * FROM gift_card_uses WHERE id = :id") suspend fun giftUse(id: Long): GiftUseEntity?
    @Insert suspend fun insertGiftUse(x: GiftUseEntity): Long
    @Query("DELETE FROM gift_card_uses WHERE id = :id") suspend fun deleteGiftUse(id: Long)
    @Query("UPDATE split_groups SET spaceId = :space WHERE id = :id") suspend fun linkGroup(id: Long, space: String?)
    @Upsert suspend fun upsertCard(c: LoyaltyCardEntity): Long
    @Query("DELETE FROM loyalty_gift_cards WHERE id = :id") suspend fun deleteCard(id: Long)
}

fun HoldingEntity.toDomain() = Holding(id, accountId, kind, symbol, name, quantity, cost, booked, price, priceCurrency, priceAt, priceBefore, karat, source, checkedAt)
fun Holding.toEntity() = HoldingEntity(id, accountId, kind, symbol, name, quantity, cost, booked, price, priceCurrency, priceAt, priceBefore, karat, source, checkedAt)
fun SplitGroupEntity.toDomain() = SplitGroup(id, name, currency, JSONArray(members).let { a -> List(a.length(), a::getString) }, archived, createdAt, ratios.split(',').mapNotNull { it.toLongOrNull() }, cap, uids.split(',').filter { it.isNotEmpty() }, spaceId)
fun SplitCostEntity.toDomain() = SplitCost(id, groupId, title, amount, paidBy, shares.split(',').map { it.toLong() }, exact, date, settlement, transactionId, foreignAmount, foreignCurrency, uid)
private fun SplitCost.toEntity() = SplitCostEntity(id, groupId, title.trim(), amount, paidBy, shares.joinToString(","), exact, date, settlement, transactionId, foreign, foreignCurrency, uid.ifEmpty { Uid.new() })

class RoomWealthRepository(private val db: MizanDatabase, private val ledger: RoomLedgerRepository) {
    private val dao = db.wealth()

    fun holdings(): Flow<List<Holding>> = dao.holdings().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    suspend fun holdingsNow(): List<Holding> = dao.holdingsNow().map { it.toDomain() }
    fun days(): Flow<List<AssetDayEntity>> = dao.days()
    fun groups(): Flow<List<SplitGroup>> = dao.groups().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    fun costs(): Flow<List<SplitCost>> = dao.costs().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    fun cards(): Flow<List<LoyaltyCardEntity>> = dao.cards()

    suspend fun save(h: Holding): Long {
        if (h.symbol.isBlank() && h.name.isBlank()) throw LedgerException("Give it a name.")
        if (h.quantity <= 0) throw LedgerException("Enter an amount above zero.")
        val e = h.copy(symbol = h.symbol.trim().uppercase(), name = h.name.trim()).toEntity()
        return dao.upsertHolding(e).let { if (e.id != 0L) e.id else it }
    }

    suspend fun delete(id: Long) = dao.deleteHolding(id)
    suspend fun setPrice(id: Long, price: Long, currency: String, at: Long, before: Long) = dao.setPrice(id, price, currency, at, before)
    suspend fun saveDays(l: List<AssetDayEntity>) = dao.upsertDays(l)

    /**
     * Buys more of [h] or sells some of it. The money moves between [moneyAccount] and the account of the holding, so both the
     * ledger and the holding stay right. [amount] is in the currency of the holding's account.
     */
    suspend fun trade(h: Holding, quantity: Long, amount: Long, moneyAccount: Long?, moneyAmount: Long, day: CalendarDate): Long = db.withTransaction {
        val old = if (h.id != 0L) dao.holding(h.id)?.toDomain() ?: throw LedgerException("This entry no longer exists.") else h.copy(quantity = 0, cost = 0, booked = 0)
        if (quantity == 0L || amount < 0) throw LedgerException("Enter an amount above zero.")
        if (old.quantity + quantity < 0) throw LedgerException("You cannot sell more than you have.")
        val buying = quantity > 0
        if (moneyAccount != null && moneyAccount != h.accountId && amount > 0) ledger.save(
            if (buying) EntryDraft(type = TxType.TRANSFER, accountId = moneyAccount, toAccountId = h.accountId, amount = moneyAmount, toAmount = amount, date = day, utcMillis = Clock.now(), note = h.name.ifBlank { h.symbol })
            else EntryDraft(type = TxType.TRANSFER, accountId = h.accountId, toAccountId = moneyAccount, amount = amount, toAmount = moneyAmount, date = day, utcMillis = Clock.now(), note = h.name.ifBlank { h.symbol }),
        )
        val through = moneyAccount != null
        // Selling takes the same share of the cost with it as of the quantity.
        val cost = old.cost?.let { if (buying) MoneyMath.add(it, amount) else MoneyMath.sub(it, MoneyMath.mulDiv(it, -quantity, old.quantity)) }
        val next = old.copy(quantity = old.quantity + quantity, cost = cost, booked = if (through) (if (buying) MoneyMath.add(old.booked, amount) else MoneyMath.sub(old.booked, amount)) else old.booked)
        if (next.quantity == 0L && next.booked == 0L) { if (old.id != 0L) dao.deleteHolding(old.id); 0L }
        else dao.upsertHolding(next.toEntity()).let { if (next.id != 0L) next.id else it }
    }

    /** Replaces what a public address or an exchange holds. Costs that were typed in stay. */
    suspend fun sync(accountId: Long, source: String, found: Map<String, Long>, names: (String) -> String) = db.withTransaction {
        val now = Clock.now()
        val old = dao.holdingsNow().filter { it.source == source && it.accountId == accountId }.associateBy { it.symbol }
        for ((symbol, quantity) in found) {
            val e = old[symbol]
            if (quantity <= 0) continue
            dao.upsertHolding(e?.copy(quantity = quantity, checkedAt = now) ?: HoldingEntity(0, accountId, AssetKind.CRYPTO, symbol, names(symbol), quantity, null, 0, 0, "USD", 0, 0, 24, source, now))
        }
        for ((symbol, e) in old) if ((found[symbol] ?: 0) <= 0) dao.deleteHolding(e.id)
        // An empty address stays visible with its main coin, so the person sees that it is linked.
        if (found.values.all { it <= 0 }) dao.upsertHolding(HoldingEntity(0, accountId, AssetKind.CRYPTO, source.substringBefore(':').takeIf { ':' in source } ?: "USDT", names(source.substringBefore(':')), 0, null, 0, 0, "USD", 0, 0, 24, source, now))
    }

    suspend fun unlink(source: String) = dao.deleteSource(source)

    /** Told about every group that was changed here. */
    var changed: suspend (Long) -> Unit = {}
    suspend fun groupNow(id: Long): Pair<SplitGroup, List<SplitCost>>? = dao.group(id)?.let { g -> g.toDomain() to dao.costsNow(id).map { it.toDomain() } }

    suspend fun saveGroup(g: SplitGroup): Long {
        if (g.name.isBlank()) throw LedgerException("Give it a name.")
        val members = g.members.map { it.trim() }.filter { it.isNotEmpty() }
        if (members.size < 2) throw LedgerException("Add at least one other person.")
        if (members.distinctBy { it.lowercase() }.size != members.size) throw LedgerException("Two people have the same name. Tell them apart, for example with a surname.")
        return db.withTransaction {
            val old = if (g.id != 0L) dao.group(g.id) else null
            val e = SplitGroupEntity(g.id, g.name.trim(), g.currency, JSONArray(members).toString(), g.archived, old?.createdAt ?: Clock.now(), if (g.ratios.size == members.size) g.ratios.joinToString(",") else "", g.cap, List(members.size) { i -> g.uids.getOrNull(i) ?: Uid.new() }.joinToString(","), old?.spaceId ?: g.spaceId)
            // People can be added later; the costs so far do not concern them.
            if (old != null) dao.costsNow(g.id).forEach { c -> val n = c.shares.count { it == ',' } + 1; if (n < members.size) dao.upsertCost(c.copy(shares = c.shares + ",0".repeat(members.size - n))) }
            dao.upsertGroup(e).let { if (e.id != 0L) e.id else it }
        }.also { changed(it) }
    }

    /** What came from the phones of the others replaces the costs here. Entries in this ledger stay linked by the name of the cost. */
    suspend fun keepGroup(g: SplitGroup, costs: List<SplitCost>): Long = db.withTransaction {
        val old = if (g.id != 0L) dao.group(g.id) else null
        val id = dao.upsertGroup(SplitGroupEntity(g.id, g.name, g.currency, JSONArray(g.members).toString(), old?.archived ?: g.archived, old?.createdAt ?: Clock.now(), g.ratios.joinToString(","), g.cap, g.uids.joinToString(","), g.spaceId)).let { if (g.id != 0L) g.id else it }
        val known = costs.map { it.uid }.toSet()
        dao.costsNow(id).filter { it.uid !in known }.forEach { dao.deleteCost(it.id) }
        costs.forEach { dao.upsertCost(it.copy(groupId = id).toEntity()) }
        id
    }

    /** Undo: the group as it was, here and for the others. */
    suspend fun saveBack(g: SplitGroup, costs: List<SplitCost>) { changed(keepGroup(g, costs)) }

    /** Somebody who paid for nothing can go; their part of every cost is taken over by the others. */
    suspend fun leaveGroup(g: SplitGroup, person: Int) = db.withTransaction {
        val costs = SplitMath.without(dao.costsNow(g.id).map { it.toDomain() }, person) ?: throw LedgerException("This person paid for something. Settle that first, or delete those costs.")
        costs.forEach { dao.upsertCost(it.toEntity()) }
        fun <T> List<T>.less() = filterIndexed { i, _ -> i != person }
        saveGroup(g.copy(members = g.members.less(), ratios = g.ratios.less(), uids = g.uids.less()))
    }

    suspend fun deleteGroup(id: Long) = dao.deleteGroup(id)

    suspend fun saveCost(c: SplitCost, members: Int): Long {
        if (c.title.isBlank() && !c.settlement) throw LedgerException("Give it a name.")
        if (c.amount <= 0) throw LedgerException("Enter an amount above zero.")
        if (!SplitMath.valid(c, members)) throw LedgerException("The shares have to add up to the amount.")
        return dao.upsertCost(c.toEntity()).let { if (c.id != 0L) c.id else it }.also { changed(c.groupId) }
    }
    suspend fun deleteCost(c: SplitCost) { dao.deleteCost(c.id); changed(c.groupId) }

    suspend fun saveCard(c: LoyaltyCardEntity): Long {
        if (c.name.isBlank()) throw LedgerException("Give it a name.")
        if (c.code.isBlank() && c.front == null) throw LedgerException("Enter the number on the card.")
        if ((c.balance ?: 0) < 0 || (c.points ?: 0) < 0) throw LedgerException("Amounts cannot be negative.")
        return dao.upsertCard(c.copy(name = c.name.trim(), code = c.code.trim(), createdAt = if (c.createdAt == 0L) Clock.now() else c.createdAt)).let { if (c.id != 0L) c.id else it }
    }
    suspend fun deleteCard(id: Long) = dao.deleteCard(id)

    fun giftUses(): Flow<List<GiftUseEntity>> = dao.giftUses()
    /** Takes a purchase off a gift card. An empty card goes to the archive by itself. */
    suspend fun spendGift(id: Long, amount: Long, note: String, day: CalendarDate): Long = db.withTransaction {
        val c = dao.card(id) ?: throw LedgerException("This no longer exists.")
        if (amount <= 0) throw LedgerException("Enter an amount above zero.")
        val left = MoneyMath.sub(c.balance ?: 0, amount)
        if (left < 0) throw LedgerException("There is not that much left on the card.")
        dao.upsertCard(c.copy(balance = left, archived = left == 0L))
        dao.insertGiftUse(GiftUseEntity(cardId = id, amount = amount, date = day, note = note.trim()))
    }
    suspend fun unspendGift(id: Long, use: Long) = db.withTransaction {
        val u = dao.giftUse(use) ?: return@withTransaction
        dao.deleteGiftUse(use)
        dao.card(id)?.let { dao.upsertCard(it.copy(balance = MoneyMath.add(it.balance ?: 0, u.amount), archived = false)) }
        Unit
    }
}
