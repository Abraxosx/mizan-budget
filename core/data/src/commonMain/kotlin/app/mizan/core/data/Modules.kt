package app.mizan.core.data

import app.mizan.core.domain.FamilyOp
import app.mizan.core.domain.FamilyState
import app.mizan.core.domain.GoalContribution
import app.mizan.core.domain.ShoppingItem
import app.mizan.core.domain.ShoppingList
import app.mizan.core.math.Allocation
import app.mizan.core.math.CalendarDate
import app.mizan.core.math.FamilyRole
import kotlinx.coroutines.flow.Flow

interface ShoppingRepository {
    fun lists(): Flow<List<ShoppingList>>
    /** Items still on their list. */
    fun items(): Flow<List<ShoppingItem>>
    /** Everything ever bought or listed, newest first, for autocomplete. */
    fun history(): Flow<List<ShoppingItem>>
    suspend fun saveList(l: ShoppingList): Long
    suspend fun deleteList(id: Long)
    suspend fun saveItem(i: ShoppingItem): Long
    suspend fun deleteItem(id: Long)
    suspend fun setFavorite(name: String, favorite: Boolean)
    suspend fun finish(ids: Set<Long>, on: CalendarDate)
    suspend fun unfinish(ids: Set<Long>)
}

interface BucketRepository {
    fun allocations(): Flow<List<Allocation>>
    suspend fun save(plans: List<Allocation>)
    fun goalContributions(): Flow<List<GoalContribution>>
}

/** One signed and encrypted family event. Whoever carries it learns the sender, the audience and the size, nothing else. */
data class FamilyPacket(
    val id: String,
    val familyId: String,
    val author: String,
    val seq: Long,
    val audience: String,
    val keyId: String,
    val body: String,
    val signature: String,
)

data class FamilyPage(val packets: List<FamilyPacket>, val cursor: Long)

/** Moves packets between phones. It never sees a key, so any free service can do it. */
interface FamilyTransport {
    suspend fun push(packets: List<FamilyPacket>)
    suspend fun pull(familyId: String, after: Long): FamilyPage
}

data class FamilySpace(val id: String, val myId: String, val state: FamilyState, val role: FamilyRole?, val demo: Boolean, val online: Boolean, val waiting: Int, val lastSync: Long)

/** Personal data never goes through here. Only [record] puts something into the shared space, field by field. */
interface FamilySyncRepository {
    val space: Flow<FamilySpace?>
    suspend fun create(name: String, myName: String, currency: String): String
    suspend fun record(op: FamilyOp, target: String, fields: Map<String, String>): String
    suspend fun sync(): Boolean
    suspend fun leave()
}
