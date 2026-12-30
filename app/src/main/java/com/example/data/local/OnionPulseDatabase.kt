package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.BookmarkEntity
import com.example.data.model.BridgeEntity
import com.example.data.model.BridgeLogEntity
import com.example.data.model.BridgeType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [BridgeEntity::class, BridgeLogEntity::class, BookmarkEntity::class],
    version = 1,
    exportSchema = false
)
abstract class OnionPulseDatabase : RoomDatabase() {
    abstract fun bridgeDao(): BridgeDao
    abstract fun bridgeLogDao(): BridgeLogDao
    abstract fun bookmarkDao(): BookmarkDao

    companion object {
        @Volatile
        private var INSTANCE: OnionPulseDatabase? = null

        fun getInstance(context: Context): OnionPulseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OnionPulseDatabase::class.java,
                    "onionpulse.db"
                )
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            CoroutineScope(Dispatchers.IO).launch {
                                INSTANCE?.let { database ->
                                    seedDefaults(database)
                                }
                            }
                        }
                    })
                    .build()
                    .also { INSTANCE = it }
            }
        }

        private suspend fun seedDefaults(database: OnionPulseDatabase) {
            val bridgeDao = database.bridgeDao()
            if (bridgeDao.countBridges() == 0) {
                bridgeDao.insertAll(defaultBridges())
            }
            val bookmarkDao = database.bookmarkDao()
            if (bookmarkDao.countBookmarks() == 0) {
                bookmarkDao.insertAll(defaultBookmarks())
            }
        }

        fun defaultBridges(): List<BridgeEntity> = listOf(
            BridgeEntity(
                name = "Gabelmoo (DE)",
                countryCode = "DE",
                address = "131.188.40.189",
                port = 443,
                bridgeType = BridgeType.VANILLA.name,
                isActive = true
            ),
            BridgeEntity(
                name = "Dizum (NL)",
                countryCode = "NL",
                address = "45.66.35.11",
                port = 443,
                bridgeType = BridgeType.VANILLA.name
            ),
            BridgeEntity(
                name = "Tor26 (AT)",
                countryCode = "AT",
                address = "217.196.147.77",
                port = 443,
                bridgeType = BridgeType.VANILLA.name
            ),
            BridgeEntity(
                name = "Maatuska (SE)",
                countryCode = "SE",
                address = "171.25.193.9",
                port = 443,
                bridgeType = BridgeType.VANILLA.name
            ),
            BridgeEntity(
                name = "Longclaw (US)",
                countryCode = "US",
                address = "199.58.81.140",
                port = 443,
                bridgeType = BridgeType.VANILLA.name
            ),
            BridgeEntity(
                name = "Moria1 (US)",
                countryCode = "US",
                address = "128.31.0.39",
                port = 9101,
                bridgeType = BridgeType.VANILLA.name
            ),
            BridgeEntity(
                name = "Faravahar (US)",
                countryCode = "US",
                address = "154.35.175.225",
                port = 443,
                bridgeType = BridgeType.VANILLA.name
            )
        )

        fun defaultBookmarks(): List<BookmarkEntity> = listOf(
            BookmarkEntity(
                title = "Check Tor",
                url = "https://check.torproject.org/"
            ),
            BookmarkEntity(
                title = "Tor BridgeDB",
                url = "https://bridges.torproject.org/"
            ),
            BookmarkEntity(
                title = "DuckDuckGo Lite",
                url = "https://lite.duckduckgo.com/lite/"
            ),
            BookmarkEntity(
                title = "DuckDuckGo Onion",
                url = "https://duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion/"
            ),
            BookmarkEntity(
                title = "Wikipedia",
                url = "https://ru.wikipedia.org/"
            ),
            BookmarkEntity(
                title = "EFF Privacy",
                url = "https://www.eff.org/"
            )
        )
    }
}
