package app.mizan.budget.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(x: OutboxEntity)
    @Query("SELECT * FROM outbox ORDER BY at LIMIT 50") suspend fun next(): List<OutboxEntity>
    @Query("SELECT COUNT(*) FROM outbox WHERE kind = :kind") fun waiting(kind: String): Flow<Int>
    @Query("DELETE FROM outbox WHERE id = :id") suspend fun drop(id: String)
    @Query("DELETE FROM outbox WHERE kind IN (:kinds)") suspend fun clear(kinds: List<String>)
    @Query("UPDATE outbox SET tries = tries + 1 WHERE id = :id") suspend fun tried(id: String)
}
