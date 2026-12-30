package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class BridgeHealthStatus {
    UNKNOWN,
    CHECKING,
    HEALTHY,
    SLOW,
    FAILED
}

enum class BridgeType(val label: String) {
    VANILLA("Vanilla"),
    OBFS4("obfs4"),
    WEBTUNNEL("WebTunnel"),
    SNOWFLAKE("Snowflake")
}

enum class TorEngineMode(val label: String) {
    EMBEDDED("Встроенный Tor"),
    EXTERNAL_PROXY("Внешний прокси (Orbot)")
}

enum class SecurityLevel(val label: String, val jsEnabled: Boolean, val description: String) {
    STANDARD("Стандартный", true, "JavaScript и все функции сайтов включены"),
    SAFER("Умеренный", true, "Блокировка всплывающих окон и сторонних куки"),
    SAFEST("Строгий", false, "JavaScript отключён для максимальной анонимности")
}

enum class LogEventType(val label: String) {
    CHECK_OK("Проверка OK"),
    CHECK_SLOW("Медленный"),
    CHECK_FAIL("Сбой"),
    AUTO_SWITCH("Автопереключение"),
    MANUAL_SWITCH("Ручная смена"),
    TOR_STATE("Tor"),
    IDENTITY("Новая личность")
}

@Entity(tableName = "bridges")
data class BridgeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val countryCode: String,
    val address: String,
    val port: Int,
    val fingerprint: String = "",
    val rawBridgeLine: String = "",
    val bridgeType: String = BridgeType.VANILLA.name,
    val isCustom: Boolean = false,
    val isActive: Boolean = false,
    val status: String = BridgeHealthStatus.UNKNOWN.name,
    val lastLatencyMs: Int? = null,
    val avgLatencyMs: Int? = null,
    val successCount: Int = 0,
    val failCount: Int = 0,
    val consecutiveFails: Int = 0,
    val lastCheckedAt: Long? = null,
    val cooldownUntil: Long = 0L,
    val lastError: String? = null
) {
    val parsedType: BridgeType
        get() = runCatching { BridgeType.valueOf(bridgeType) }.getOrDefault(BridgeType.VANILLA)

    val parsedStatus: BridgeHealthStatus
        get() = runCatching { BridgeHealthStatus.valueOf(status) }.getOrDefault(BridgeHealthStatus.UNKNOWN)

    val successRatePercent: Int
        get() {
            val total = successCount + failCount
            return if (total == 0) 0 else ((successCount * 100f) / total).toInt()
        }

    fun toTorrcBridgeLine(): String {
        if (rawBridgeLine.isNotBlank()) {
            return rawBridgeLine.removePrefix("Bridge ").removePrefix("bridge ").trim()
        }
        return if (fingerprint.isNotBlank()) {
            "$address:$port $fingerprint"
        } else {
            "$address:$port"
        }
    }
}

@Entity(tableName = "bridge_logs")
data class BridgeLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val eventType: String,
    val bridgeName: String,
    val targetBridgeName: String? = null,
    val latencyMs: Int? = null,
    val message: String
) {
    val parsedType: LogEventType
        get() = runCatching { LogEventType.valueOf(eventType) }.getOrDefault(LogEventType.TOR_STATE)
}

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class AppSettings(
    val autoSwitchEnabled: Boolean = true,
    val checkIntervalSeconds: Int = 10,
    val latencyThresholdMs: Int = 1500,
    val probeTimeoutMs: Int = 2500,
    val switchOnPageError: Boolean = true,
    val blockWithoutTor: Boolean = true,
    val engineMode: TorEngineMode = TorEngineMode.EMBEDDED,
    val externalSocksHost: String = "127.0.0.1",
    val externalSocksPort: Int = 9050,
    val externalControlPort: Int = 9051,
    val securityLevel: SecurityLevel = SecurityLevel.SAFER,
    val desktopMode: Boolean = false,
    val clearOnExit: Boolean = false
)

sealed interface TorConnectionState {
    data object Disconnected : TorConnectionState
    data class Connecting(val progress: Int, val summary: String) : TorConnectionState
    data class Connected(val socksPort: Int, val controlPort: Int, val isExternal: Boolean) : TorConnectionState
    data class Error(val message: String) : TorConnectionState
}

data class LatencySample(
    val timestamp: Long,
    val latencyMs: Int,
    val bridgeCode: String,
    val isBad: Boolean
)

data class FailoverNotice(
    val id: Long,
    val fromBridge: String,
    val toBridge: String,
    val reason: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class BrowserTab(
    val id: String,
    val title: String = "Новая вкладка",
    val url: String = "",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val errorText: String? = null
)
