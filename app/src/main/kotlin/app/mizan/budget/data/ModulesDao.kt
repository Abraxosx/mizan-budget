package app.mizan.budget.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import app.mizan.core.math.CalendarDate
import kotlinx.coroutines.flow.Flow

@Dao
interface ModulesDao {
    // Shopping
    @Query("SELECT * FROM shopping_lists WHERE archived = 0 AND (sharedId IS NULL OR sharedId NOT LIKE 'mizan-kids%') ORDER BY createdAt, id") fun lists(): Flow<List<ShoppingListEntity>>
    @Query("SELECT * FROM shopping_lists WHERE id = :id") suspend fun list(id: Long): ShoppingListEntity?
    @Query("SELECT * FROM shopping_lists WHERE sharedId = :id") suspend fun sharedList(id: String): ShoppingListEntity?
    @Query("SELECT * FROM shopping_lists WHERE familyId = :family") suspend fun familyLists(family: String): List<ShoppingListEntity>
    @Upsert suspend fun upsertList(l: ShoppingListEntity): Long
    @Query("DELETE FROM shopping_lists WHERE id = :id") suspend fun deleteList(id: Long)
    @Query("DELETE FROM shopping_items WHERE listId = :id AND boughtOn IS NULL") suspend fun deleteOpenItemsOf(id: Long)

    @Query("SELECT * FROM shopping_items WHERE listId IS NOT NULL AND boughtOn IS NULL ORDER BY id") fun items(): Flow<List<ShoppingItemEntity>>
    @Query("SELECT * FROM shopping_items ORDER BY id DESC LIMIT 3000") fun history(): Flow<List<ShoppingItemEntity>>
    @Query("SELECT * FROM shopping_items WHERE id = :id") suspend fun item(id: Long): ShoppingItemEntity?
    @Query("SELECT * FROM shopping_items WHERE id IN (:ids)") suspend fun itemsById(ids: List<Long>): List<ShoppingItemEntity>
    @Query("SELECT * FROM shopping_items WHERE sharedId = :id") suspend fun sharedItem(id: String): ShoppingItemEntity?
    /** Chores and the rules for a child, which share the way of a list and are shown elsewhere. */
    @Query("SELECT i.* FROM shopping_items i JOIN shopping_lists l ON l.id = i.listId WHERE l.familyId = :family AND l.sharedId LIKE 'mizan-kids%'") fun kids(family: String): Flow<List<ShoppingItemEntity>>
    @Query("SELECT i.* FROM shopping_items i JOIN shopping_lists l ON l.id = i.listId WHERE l.familyId = :family AND i.sharedId IS NOT NULL AND i.boughtOn IS NULL") suspend fun sharedItems(family: String): List<ShoppingItemEntity>
    @Upsert suspend fun upsertItem(i: ShoppingItemEntity): Long
    @Query("DELETE FROM shopping_items WHERE id = :id") suspend fun deleteItem(id: Long)
    @Query("UPDATE shopping_items SET favorite = :favorite WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name))") suspend fun setFavorite(name: String, favorite: Boolean)
    @Query("UPDATE shopping_items SET boughtOn = :on, checked = 1 WHERE id IN (:ids)") suspend fun setBought(ids: List<Long>, on: CalendarDate?)

    // Buckets
    @Query("SELECT * FROM category_allocations ORDER BY periodStart") fun allocations(): Flow<List<AllocationEntity>>
    @Query("SELECT * FROM category_allocations") suspend fun allAllocations(): List<AllocationEntity>
    @Upsert suspend fun upsertAllocations(l: List<AllocationEntity>)
    @Query("SELECT * FROM goal_contributions") fun goalContributions(): Flow<List<GoalContributionEntity>>

    // Family
    /** The family that was opened last. */
    @Query("SELECT * FROM family_groups ORDER BY opened DESC, createdAt DESC, id LIMIT 1") fun group(): Flow<FamilyGroupEntity?>
    @Query("SELECT * FROM family_groups ORDER BY createdAt, id") fun groups(): Flow<List<FamilyGroupEntity>>
    @Query("SELECT * FROM family_groups ORDER BY createdAt, id") suspend fun allGroups(): List<FamilyGroupEntity>
    @Query("UPDATE family_groups SET opened = :at WHERE id = :id") suspend fun openGroup(id: String, at: Long)
    @Query("SELECT * FROM family_groups WHERE id = :id") suspend fun groupNow(id: String): FamilyGroupEntity?
    @Query("SELECT * FROM family_groups ORDER BY opened DESC, createdAt DESC, id LIMIT 1") suspend fun firstGroup(): FamilyGroupEntity?
    @Upsert suspend fun upsertGroup(g: FamilyGroupEntity)
    @Query("DELETE FROM family_groups WHERE id = :id") suspend fun deleteGroup(id: String)

    @Query("SELECT * FROM family_events WHERE familyId = :family") fun events(family: String): Flow<List<FamilyEventEntity>>
    @Query("SELECT * FROM family_events WHERE familyId = :family") suspend fun eventsNow(family: String): List<FamilyEventEntity>
    @Query("SELECT * FROM family_events WHERE familyId = :family AND sent = 0 ORDER BY seq") suspend fun unsent(family: String): List<FamilyEventEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertEvents(l: List<FamilyEventEntity>): List<Long>
    @Query("UPDATE family_events SET body = :body, clock = :clock WHERE id = :id") suspend fun setBody(id: String, body: String, clock: Long)
    @Query("UPDATE family_events SET sent = 1 WHERE id IN (:ids)") suspend fun markSent(ids: List<String>)
    @Query("UPDATE family_events SET sent = 0 WHERE familyId = :family AND author = :author") suspend fun markUnsent(family: String, author: String)
    @Query("DELETE FROM family_events WHERE id IN (:ids)") suspend fun dropEvents(ids: List<String>)
    @Query("SELECT COUNT(*) FROM family_events WHERE sent = 0 AND familyId = :family") fun waiting(family: String): Flow<Int>

    @Query("SELECT * FROM family_members WHERE familyId = :family") fun members(family: String): Flow<List<FamilyMemberEntity>>
    @Query("SELECT * FROM family_transactions WHERE familyId = :family ORDER BY date DESC, at DESC, id") fun entries(family: String): Flow<List<FamilyTransactionEntity>>
    @Query("SELECT * FROM family_contributions WHERE familyId = :family ORDER BY date DESC, at DESC, id") fun contributions(family: String): Flow<List<FamilyContributionEntity>>
    @Query("SELECT * FROM family_budgets WHERE familyId = :family") fun budgets(family: String): Flow<List<FamilyBudgetEntity>>
    @Query("SELECT * FROM family_goals WHERE familyId = :family") fun goals(family: String): Flow<List<FamilyGoalEntity>>
    @Query("SELECT * FROM family_members") fun allMembers(): Flow<List<FamilyMemberEntity>>
    @Insert suspend fun insertMembers(l: List<FamilyMemberEntity>)
    @Insert suspend fun insertEntries(l: List<FamilyTransactionEntity>)
    @Insert suspend fun insertContributions(l: List<FamilyContributionEntity>)
    @Insert suspend fun insertBudgets(l: List<FamilyBudgetEntity>)
    @Insert suspend fun insertGoals(l: List<FamilyGoalEntity>)
    @Query("DELETE FROM family_members WHERE familyId = :family") suspend fun clearMembers(family: String)
    @Query("DELETE FROM family_transactions WHERE familyId = :family") suspend fun clearEntries(family: String)
    @Query("DELETE FROM family_contributions WHERE familyId = :family") suspend fun clearContributions(family: String)
    @Query("DELETE FROM family_budgets WHERE familyId = :family") suspend fun clearBudgets(family: String)
    @Query("DELETE FROM family_goals WHERE familyId = :family") suspend fun clearGoals(family: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAlert(a: FamilyBudgetAlertEntity): Long
    @Query("SELECT * FROM family_budget_alerts WHERE shown = 0") suspend fun openAlerts(): List<FamilyBudgetAlertEntity>
    @Query("UPDATE family_budget_alerts SET shown = 1 WHERE familyId = :family AND budgetId = :budget AND month = :month AND level = :level") suspend fun markShown(family: String, budget: String, month: CalendarDate, level: app.mizan.core.math.AlertLevel)
}
