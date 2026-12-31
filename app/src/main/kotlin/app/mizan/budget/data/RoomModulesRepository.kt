package app.mizan.budget.data

import androidx.room.withTransaction
import app.mizan.core.data.BucketRepository
import app.mizan.core.data.LedgerException
import app.mizan.core.data.ShoppingRepository
import app.mizan.core.domain.EntryDraft
import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.GoalContribution
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.math.Allocation
import app.mizan.core.math.CalendarDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Personal lists live only here. A family list is changed through the family space, which writes back into the same tables. */
class RoomShoppingRepository(private val db: MizanDatabase, private val ledger: RoomLedgerRepository, private val family: () -> FamilyRepository) : ShoppingRepository {
    private val dao = db.modules()

    override fun lists(): Flow<List<ShoppingList>> = dao.lists().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    override fun items(): Flow<List<ShoppingItem>> = dao.items().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    override fun history(): Flow<List<ShoppingItem>> = dao.history().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)

    override suspend fun saveList(l: ShoppingList): Long {
        if (l.name.isBlank()) throw LedgerException("Give it a name.")
        val old = if (l.id != 0L) dao.list(l.id) else null
        val shared = old?.sharedId ?: l.familyId?.let { UUID.randomUUID().toString() }
        if (l.familyId != null && old?.name != l.name.trim()) family().record(FamilyOp.LIST, shared!!, mapOf("name" to l.name.trim()), l.familyId)
        // The family event has just written the row, so the private choices are put on top of it.
        val row = shared?.let { dao.sharedList(it) } ?: old
        val e = ShoppingListEntity(row?.id ?: 0, l.name.trim(), l.categoryId, l.sort, l.familyId, shared, l.archived, row?.createdAt ?: Clock.now())
        return dao.upsertList(e).let { if (e.id != 0L) e.id else it }
    }

    override suspend fun deleteList(id: Long) {
        val l = dao.list(id) ?: return
        if (l.familyId != null && l.sharedId != null) family().record(FamilyOp.LIST_DELETE, l.sharedId, emptyMap(), l.familyId)
        db.withTransaction { dao.deleteOpenItemsOf(id); dao.deleteList(id) }
    }

    override suspend fun saveItem(i: ShoppingItem): Long {
        if (i.name.isBlank()) throw LedgerException("Give it a name.")
        if (i.quantity <= 0) throw LedgerException("Enter an amount above zero.")
        val list = dao.list(i.listId) ?: throw LedgerException("This list no longer exists.")
        val old = if (i.id != 0L) dao.item(i.id) else null
        val item = i.copy(name = i.name.trim(), note = i.note.trim(), sharedId = old?.sharedId ?: if (list.familyId != null) UUID.randomUUID().toString() else null)
        if (list.familyId != null) {
            val shared = item.sharedId!!
            if (old != null && old.copy(checked = item.checked).toDomain() == item) family().record(FamilyOp.TICK, shared, mapOf("checked" to if (item.checked) "1" else "0"), list.familyId)
            else family().record(FamilyOp.ITEM, shared, FamilyRepository.itemFields(list.sharedId!!, item), list.familyId)
        }
        val row = item.sharedId?.let { dao.sharedItem(it) } ?: old
        val e = item.copy(id = row?.id ?: 0).toEntity()
        return dao.upsertItem(e).let { if (e.id != 0L) e.id else it }
    }

    private suspend fun familyOf(i: ShoppingItemEntity): String? = i.listId?.let { dao.list(it) }?.familyId

    override suspend fun deleteItem(id: Long) {
        val i = dao.item(id) ?: return
        if (i.sharedId != null && i.boughtOn == null) family().record(FamilyOp.ITEM_DELETE, i.sharedId, emptyMap(), familyOf(i))
        dao.deleteItem(id)
    }

    override suspend fun setFavorite(name: String, favorite: Boolean) = dao.setFavorite(name, favorite)

    override suspend fun finish(ids: Set<Long>, on: CalendarDate) {
        // On the family's phones the bought things simply leave the list; the history stays with the buyer.
        val rows = dao.itemsById(ids.toList())
        dao.setBought(ids.toList(), on)
        for (r in rows) r.sharedId?.let { family().record(FamilyOp.ITEM_DELETE, it, emptyMap(), familyOf(r)) }
    }

    override suspend fun unfinish(ids: Set<Long>) = dao.setBought(ids.toList(), null)

    /** Books the shopping and clears the list in one step, so neither can happen without the other. */
    suspend fun checkOut(ids: Set<Long>, drafts: List<EntryDraft>, on: CalendarDate): Set<Long> {
        val saved = db.withTransaction {
            val entries = drafts.map { ledger.save(it) }.toSet()
            dao.setBought(ids.toList(), on)
            entries
        }
        for (r in dao.itemsById(ids.toList())) r.sharedId?.let { family().record(FamilyOp.ITEM_DELETE, it, emptyMap(), familyOf(r)) }
        return saved
    }
}

class RoomBucketRepository(db: MizanDatabase) : BucketRepository {
    private val dao = db.modules()
    override fun allocations(): Flow<List<Allocation>> = dao.allocations().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.IO)
    override suspend fun save(plans: List<Allocation>) {
        if (plans.any { it.amount < 0 }) throw LedgerException("Amounts cannot be negative.")
        dao.upsertAllocations(plans.map { it.toEntity() })
    }
    override fun goalContributions(): Flow<List<GoalContribution>> = dao.goalContributions().map { l -> l.map { GoalContribution(it.goalId, it.amount, it.date, it.note, it.id, it.transferGroup != null) } }.flowOn(Dispatchers.IO)
}
