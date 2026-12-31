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

/** [role] is what the server thinks of this phone, or null once the family is gone. */
data class FamilyPage(val role: String?, val packets: List<FamilyPacket>, val cursor: Long)

/**
 * [access] tells whether the server still lets this phone in. [linked] is false until the family has reached the server for the first time.
 */
data class FamilySpace(val id: String, val myId: String, val state: FamilyState, val role: FamilyRole?, val demo: Boolean, val linked: Boolean, val access: FamilyAccess, val waiting: Int, val lastSync: Long)

/** One of the families on this phone, as the switcher shows it. */
data class FamilyHead(val id: String, val name: String, val currency: String, val color: Int, val icon: String, val demo: Boolean, val access: FamilyAccess, val open: Boolean, val role: FamilyRole?)

enum class FamilyAccess {
    OPEN,
    /** The owner removed this phone. */
    REMOVED,
    /** The owner deleted the family. */
    GONE,
    /** Joined with an update file, before there was a server. Only a new invitation helps. */
    OLD,
}

/** Personal data never goes through here. Only [record] puts something into the shared space, field by field. */
interface FamilySyncRepository {
    /** The family that is open. Every other one keeps its own keys, members and history and is not touched by it. */
    val space: Flow<FamilySpace?>
    val families: Flow<List<FamilyHead>>
    suspend fun open(familyId: String)
    suspend fun create(name: String, myName: String, currency: String): String
    /** Goes into the open family, unless another one is named. */
    suspend fun record(op: FamilyOp, target: String, fields: Map<String, String>, familyId: String? = null): String
    suspend fun sync(): Boolean
    suspend fun leave()
}
