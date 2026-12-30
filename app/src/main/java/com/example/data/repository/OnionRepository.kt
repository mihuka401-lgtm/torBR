package com.example.data.repository

import com.example.data.local.BookmarkDao
import com.example.data.local.BridgeDao
import com.example.data.local.BridgeLogDao
import com.example.data.local.SettingsDataStore
import com.example.data.model.AppSettings
import com.example.data.model.BookmarkEntity
import com.example.data.model.BridgeEntity
import com.example.data.model.BridgeLogEntity
import com.example.data.model.LogEventType
import kotlinx.coroutines.flow.Flow

class OnionRepository(
    private val bridgeDao: BridgeDao,
    private val logDao: BridgeLogDao,
    private val bookmarkDao: BookmarkDao,
    private val settingsDataStore: SettingsDataStore
) {
    val bridges: Flow<List<BridgeEntity>> = bridgeDao.observeBridges()
    val logs: Flow<List<BridgeLogEntity>> = logDao.observeLogs()
    val bookmarks: Flow<List<BookmarkEntity>> = bookmarkDao.observeBookmarks()
    val settings: Flow<AppSettings> = settingsDataStore.settingsFlow

    suspend fun getAllBridges(): List<BridgeEntity> = bridgeDao.getAllBridges()

    suspend fun getActiveBridge(): BridgeEntity? = bridgeDao.getActiveBridge()

    suspend fun addBridge(bridge: BridgeEntity): Long = bridgeDao.insertBridge(bridge)

    suspend fun updateBridge(bridge: BridgeEntity) = bridgeDao.updateBridge(bridge)

    suspend fun setActiveBridge(id: Long) = bridgeDao.setActiveBridge(id)

    suspend fun deleteBridge(id: Long) = bridgeDao.deleteBridgeById(id)

    suspend fun resetStaleCheckingStatuses() = bridgeDao.resetStaleCheckingStatuses()

    suspend fun addLog(
        type: LogEventType,
        bridgeName: String,
        message: String,
        targetBridgeName: String? = null,
        latencyMs: Int? = null
    ) {
        logDao.insertLog(
            BridgeLogEntity(
                timestamp = System.currentTimeMillis(),
                eventType = type.name,
                bridgeName = bridgeName,
                targetBridgeName = targetBridgeName,
                latencyMs = latencyMs,
                message = message
            )
        )
    }

    suspend fun clearLogs() = logDao.clearLogs()

    suspend fun addBookmark(title: String, url: String) {
        bookmarkDao.insertBookmark(BookmarkEntity(title = title.ifBlank { url }, url = url))
    }

    suspend fun removeBookmarkByUrl(url: String) = bookmarkDao.deleteByUrl(url)

    suspend fun removeBookmarkById(id: Long) = bookmarkDao.deleteById(id)

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsDataStore.updateSettings(transform)
    }
}
