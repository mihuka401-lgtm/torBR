package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.BookmarkEntity
import com.example.data.model.BridgeEntity
import com.example.data.model.BridgeLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BridgeDao {
    @Query("SELECT * FROM bridges ORDER BY isActive DESC, isCustom DESC, id ASC")
    fun observeBridges(): Flow<List<BridgeEntity>>

    @Query("SELECT * FROM bridges ORDER BY id ASC")
    suspend fun getAllBridges(): List<BridgeEntity>

    @Query("SELECT * FROM bridges WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveBridge(): BridgeEntity?

    @Query("SELECT COUNT(*) FROM bridges")
    suspend fun countBridges(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBridge(bridge: BridgeEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(bridges: List<BridgeEntity>)

    @Update
    suspend fun updateBridge(bridge: BridgeEntity)

    @Query("UPDATE bridges SET isActive = CASE WHEN id = :activeId THEN 1 ELSE 0 END")
    suspend fun setActiveBridge(activeId: Long)

    @Query("DELETE FROM bridges WHERE id = :id")
    suspend fun deleteBridgeById(id: Long)

    @Query("UPDATE bridges SET status = 'UNKNOWN' WHERE status = 'CHECKING'")
    suspend fun resetStaleCheckingStatuses()
}

@Dao
interface BridgeLogDao {
    @Query("SELECT * FROM bridge_logs ORDER BY timestamp DESC LIMIT 250")
    fun observeLogs(): Flow<List<BridgeLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: BridgeLogEntity)

    @Query("DELETE FROM bridge_logs")
    suspend fun clearLogs()
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT COUNT(*) FROM bookmarks")
    suspend fun countBookmarks(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(bookmark: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(bookmarks: List<BookmarkEntity>)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)
}
