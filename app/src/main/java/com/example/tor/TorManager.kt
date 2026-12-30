package com.example.tor

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.example.data.model.AppSettings
import com.example.data.model.BridgeEntity
import com.example.data.model.BridgeHealthStatus
import com.example.data.model.BridgeType
import com.example.data.model.FailoverNotice
import com.example.data.model.LatencySample
import com.example.data.model.LogEventType
import com.example.data.model.TorConnectionState
import com.example.data.model.TorEngineMode
import com.example.data.repository.OnionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.torproject.jni.TorService
import java.io.File

data class WatchdogUiState(
    val secondsRemaining: Int = 10,
    val intervalSeconds: Int = 10,
    val isProbing: Boolean = false,
    val isEnabled: Boolean = true,
    val isProxyApplied: Boolean = false,
    val activeProxyEndpoint: String? = null,
    val lastCheckTimestamp: Long? = null,
    val autoSwitchCount: Int = 0,
    val totalChecks: Int = 0,
    val latencyHistory: List<LatencySample> = emptyList(),
    val lastFailover: FailoverNotice? = null
)

class TorManager(
    private val context: Context,
    private val repository: OnionRepository,
    private val controlClient: TorControlClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val switchMutex = Mutex()

    private val _connectionState = MutableStateFlow<TorConnectionState>(TorConnectionState.Disconnected)
    val connectionState: StateFlow<TorConnectionState> = _connectionState.asStateFlow()

    private val _watchdogState = MutableStateFlow(WatchdogUiState())
    val watchdogState: StateFlow<WatchdogUiState> = _watchdogState.asStateFlow()

    @Volatile
    private var currentSettings: AppSettings = AppSettings()

    @Volatile
    private var torService: TorService? = null

    @Volatile
    private var isServiceBound = false

    @Volatile
    private var wantsConnected = false

    @Volatile
    private var activeSocksPort = 9050

    @Volatile
    private var activeControlPort = 9051

    private var watchdogJob: Job? = null
    private var bootstrapMonitorJob: Job? = null
    private var failoverIdCounter = 0L

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? TorService.LocalBinder ?: return
            torService = binder.service
            isServiceBound = true
            startBootstrapMonitor()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            torService = null
            isServiceBound = false
            if (wantsConnected && currentSettings.engineMode == TorEngineMode.EMBEDDED) {
                _connectionState.value = TorConnectionState.Error("Сервис Tor неожиданно остановился")
            }
        }
    }

    init {
        scope.launch {
            repository.settings.collect { settings ->
                val modeChanged = currentSettings.engineMode != settings.engineMode
                val intervalChanged = currentSettings.checkIntervalSeconds != settings.checkIntervalSeconds
                currentSettings = settings
                _watchdogState.value = _watchdogState.value.copy(
                    intervalSeconds = settings.checkIntervalSeconds,
                    isEnabled = settings.autoSwitchEnabled,
                    secondsRemaining = if (intervalChanged) {
                        settings.checkIntervalSeconds
                    } else {
                        _watchdogState.value.secondsRemaining.coerceAtMost(settings.checkIntervalSeconds)
                    }
                )
                if (modeChanged && wantsConnected) {
                    disconnect()
                    connect()
                }
            }
        }
        startWatchdogLoop()
    }

    fun connect() {
        scope.launch {
            wantsConnected = true
            val settings = repository.settings.first()
            currentSettings = settings

            val activeBridge = ensureActiveBridge()
            if (activeBridge == null) {
                _connectionState.value = TorConnectionState.Error("Нет ни одного моста в списке")
                return@launch
            }

            if (settings.engineMode == TorEngineMode.EXTERNAL_PROXY) {
                connectExternalProxy(settings, activeBridge)
            } else {
                connectEmbeddedTor(activeBridge)
            }
        }
    }

    fun disconnect() {
        wantsConnected = false
        bootstrapMonitorJob?.cancel()
        bootstrapMonitorJob = null
        clearWebViewProxy()
        unbindTorServiceSafely()
        runCatching {
            val intent = Intent(context, TorService::class.java)
            context.stopService(intent)
        }
        _connectionState.value = TorConnectionState.Disconnected
        _watchdogState.value = _watchdogState.value.copy(
            isProxyApplied = false,
            activeProxyEndpoint = null
        )
        scope.launch {
            repository.addLog(
                type = LogEventType.TOR_STATE,
                bridgeName = repository.getActiveBridge()?.name ?: "Tor",
                message = "Соединение Tor остановлено пользователем"
            )
        }
    }

    fun clearFailoverNotice() {
        _watchdogState.value = _watchdogState.value.copy(lastFailover = null)
    }

    private suspend fun connectExternalProxy(settings: AppSettings, activeBridge: BridgeEntity) {
        _connectionState.value = TorConnectionState.Connecting(
            progress = 30,
            summary = "Проверка прокси ${settings.externalSocksHost}:${settings.externalSocksPort}..."
        )
        val open = BridgeProber.isLocalPortOpen(settings.externalSocksHost, settings.externalSocksPort)
        if (!open) {
            _connectionState.value = TorConnectionState.Error(
                "Прокси ${settings.externalSocksHost}:${settings.externalSocksPort} недоступен. Запустите Orbot или переключитесь на встроенный Tor."
            )
            repository.addLog(
                type = LogEventType.TOR_STATE,
                bridgeName = activeBridge.name,
                message = "Внешний SOCKS5 прокси ${settings.externalSocksHost}:${settings.externalSocksPort} не отвечает"
            )
            return
        }

        activeSocksPort = settings.externalSocksPort
        activeControlPort = settings.externalControlPort
        applyWebViewProxy(settings.externalSocksHost, settings.externalSocksPort)
        _connectionState.value = TorConnectionState.Connected(
            socksPort = activeSocksPort,
            controlPort = activeControlPort,
            isExternal = true
        )
        repository.addLog(
            type = LogEventType.TOR_STATE,
            bridgeName = activeBridge.name,
            message = "Подключено к внешнему SOCKS5 ${settings.externalSocksHost}:${settings.externalSocksPort}"
        )
    }

    private suspend fun connectEmbeddedTor(activeBridge: BridgeEntity) {
        _connectionState.value = TorConnectionState.Connecting(
            progress = 10,
            summary = "Инициализация Tor и моста ${activeBridge.name}..."
        )
        withContext(Dispatchers.IO) {
            writeTorrc(activeBridge)
        }
        val intent = Intent(context, TorService::class.java).apply {
            action = TorService.ACTION_START
        }
        try {
            withContext(Dispatchers.Main) {
                context.startService(intent)
                if (!isServiceBound) {
                    context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
                }
            }
            repository.addLog(
                type = LogEventType.TOR_STATE,
                bridgeName = activeBridge.name,
                message = "Запуск встроенного Tor с мостом ${activeBridge.address}:${activeBridge.port}"
            )
            // Also start monitor right away in case already bound
            startBootstrapMonitor()
        } catch (e: Exception) {
            _connectionState.value = TorConnectionState.Error(
                "Не удалось запустить встроенный Tor: ${e.localizedMessage ?: "ошибка сервиса"}"
            )
            repository.addLog(
                type = LogEventType.CHECK_FAIL,
                bridgeName = activeBridge.name,
                message = "Ошибка запуска TorService: ${e.localizedMessage ?: "unknown"}"
            )
        }
    }

    private fun writeTorrc(bridge: BridgeEntity) {
        val torrcFile = runCatching { TorService.getTorrc(context) }
            .getOrElse { File(context.filesDir, "tor/torrc") }
        torrcFile.parentFile?.mkdirs()

        val sb = StringBuilder()
        sb.appendLine("SocksPort 127.0.0.1:9050")
        sb.appendLine("ControlPort 127.0.0.1:9051")
        sb.appendLine("CookieAuthentication 0")
        sb.appendLine("AvoidDiskWrites 1")
        sb.appendLine("ClientOnly 1")
        sb.appendLine("ConnLimit 128")
        // Vanilla bridges work natively inside Tor without external PT binary
        if (bridge.parsedType == BridgeType.VANILLA) {
            sb.appendLine("UseBridges 1")
            sb.appendLine("Bridge ${bridge.toTorrcBridgeLine()}")
        } else {
            // If user entered an obfs4/webtunnel/snowflake line without a bundled PT binary,
            // keep torrc line commented note and let ControlPort/Orbot handle PT bridges.
            sb.appendLine("# Требуется внешний pluggable transport (${bridge.parsedType.label}):")
            sb.appendLine("# Bridge ${bridge.toTorrcBridgeLine()}")
            sb.appendLine("UseBridges 0")
        }
        torrcFile.writeText(sb.toString())
    }

    private fun startBootstrapMonitor() {
        bootstrapMonitorJob?.cancel()
        bootstrapMonitorJob = scope.launch {
            var attempts = 0
            while (isActive && wantsConnected && currentSettings.engineMode == TorEngineMode.EMBEDDED) {
                attempts++
                val svc = torService
                val socksPort = runCatching { svc?.socksPort ?: -1 }.getOrDefault(-1).let {
                    if (it > 0) it else 9050
                }
                activeSocksPort = socksPort
                activeControlPort = 9051

                val controlInfo = controlClient.getBootstrapStatus(
                    host = "127.0.0.1",
                    port = activeControlPort
                )
                val socksOpen = BridgeProber.isLocalPortOpen("127.0.0.1", activeSocksPort, 600)

                if (controlInfo != null) {
                    if (controlInfo.progress >= 100 && socksOpen) {
                        applyWebViewProxy("127.0.0.1", activeSocksPort)
                        _connectionState.value = TorConnectionState.Connected(
                            socksPort = activeSocksPort,
                            controlPort = activeControlPort,
                            isExternal = false
                        )
                        val activeBridge = repository.getActiveBridge()
                        repository.addLog(
                            type = LogEventType.TOR_STATE,
                            bridgeName = activeBridge?.name ?: "Tor",
                            message = "Сеть Tor готова (100%). Прокси 127.0.0.1:$activeSocksPort активен."
                        )
                        break
                    } else {
                        _connectionState.value = TorConnectionState.Connecting(
                            progress = controlInfo.progress.coerceIn(10, 99),
                            summary = translateBootstrap(controlInfo.summary)
                        )
                    }
                } else if (socksOpen && attempts >= 3) {
                    applyWebViewProxy("127.0.0.1", activeSocksPort)
                    _connectionState.value = TorConnectionState.Connected(
                        socksPort = activeSocksPort,
                        controlPort = activeControlPort,
                        isExternal = false
                    )
                    break
                } else if (attempts > 45) {
                    val active = repository.getActiveBridge()
                    if (active != null && currentSettings.autoSwitchEnabled) {
                        _connectionState.value = TorConnectionState.Connecting(
                            progress = 15,
                            summary = "Мост отвечает медленно, переключаемся..."
                        )
                        switchToNextBridge(
                            reason = "Тайм-аут загрузки Tor через мост",
                            isAuto = true,
                            penalizeCurrent = true
                        )
                        attempts = 0
                    } else {
                        _connectionState.value = TorConnectionState.Error(
                            "Tor не успел загрузиться. Попробуйте сменить мост."
                        )
                        break
                    }
                }
                delay(1500)
            }
        }
    }

    private fun startWatchdogLoop() {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            var remaining = currentSettings.checkIntervalSeconds
            while (isActive) {
                val interval = currentSettings.checkIntervalSeconds.coerceIn(5, 30)
                if (remaining > interval) remaining = interval

                _watchdogState.value = _watchdogState.value.copy(
                    secondsRemaining = remaining,
                    intervalSeconds = interval,
                    isEnabled = currentSettings.autoSwitchEnabled
                )

                delay(1000)

                if (!currentSettings.autoSwitchEnabled) {
                    remaining = interval
                    continue
                }

                remaining -= 1
                if (remaining <= 0) {
                    probeActiveBridgeAndMaybeSwitch()
                    remaining = currentSettings.checkIntervalSeconds.coerceIn(5, 30)
                }
            }
        }
    }

    fun triggerImmediateCheck() {
        scope.launch {
            probeActiveBridgeAndMaybeSwitch(forceCheck = true)
            _watchdogState.value = _watchdogState.value.copy(
                secondsRemaining = currentSettings.checkIntervalSeconds.coerceIn(5, 30)
            )
        }
    }

    fun triggerManualSwitch() {
        scope.launch {
            switchToNextBridge(
                reason = "Переключено пользователем вручную",
                isAuto = false,
                penalizeCurrent = false
            )
            _watchdogState.value = _watchdogState.value.copy(
                secondsRemaining = currentSettings.checkIntervalSeconds.coerceIn(5, 30)
            )
        }
    }

    fun selectSpecificBridge(bridgeId: Long) {
        scope.launch {
            switchMutex.withLock {
                val bridges = repository.getAllBridges()
                val current = bridges.firstOrNull { it.isActive }
                val target = bridges.firstOrNull { it.id == bridgeId } ?: return@withLock
                if (current?.id == target.id) {
                    probeActiveBridgeAndMaybeSwitch(forceCheck = true)
                    return@withLock
                }
                applyBridgeSwitchLocked(
                    from = current,
                    to = target,
                    reason = "Выбран вручную",
                    isAuto = false
                )
            }
        }
    }

    fun reportPageLoadError(url: String, description: String) {
        if (!currentSettings.autoSwitchEnabled || !currentSettings.switchOnPageError) return
        if (_connectionState.value !is TorConnectionState.Connected) return
        scope.launch {
            val active = repository.getActiveBridge()
            repository.addLog(
                type = LogEventType.CHECK_FAIL,
                bridgeName = active?.name ?: "Мост",
                message = "Ошибка загрузки страницы ($description)"
            )
            switchToNextBridge(
                reason = "Ошибка загрузки страницы",
                isAuto = true,
                penalizeCurrent = true
            )
        }
    }

    fun requestNewIdentity(onComplete: (Boolean) -> Unit = {}) {
        scope.launch {
            val active = repository.getActiveBridge()
            val controlRes = controlClient.signalNewNym(
                host = "127.0.0.1",
                port = activeControlPort
            )
            val svcSuccess = if (controlRes.isFailure) {
                runCatching {
                    torService?.torControlConnection?.signal("NEWNYM")
                    true
                }.getOrDefault(false)
            } else {
                true
            }
            repository.addLog(
                type = LogEventType.IDENTITY,
                bridgeName = active?.name ?: "Tor",
                message = if (svcSuccess) {
                    "Запрошена новая цепочка Tor (SIGNAL NEWNYM)"
                } else {
                    "Очищены данные сессии браузера (ControlPort недоступен)"
                }
            )
            withContext(Dispatchers.Main) { onComplete(svcSuccess) }
        }
    }

    fun probeSingleBridge(bridgeId: Long) {
        scope.launch {
            val bridge = repository.getAllBridges().firstOrNull { it.id == bridgeId } ?: return@launch
            val checking = bridge.copy(status = BridgeHealthStatus.CHECKING.name)
            repository.updateBridge(checking)
            val settings = currentSettings
            val res = BridgeProber.probeTcp(
                bridge = bridge,
                timeoutMs = settings.probeTimeoutMs,
                latencyThresholdMs = settings.latencyThresholdMs
            )
            val updated = applyProbeResult(bridge, res)
            repository.updateBridge(updated)
            val (type, latency, msg) = when (res) {
                is ProbeResult.Success -> Triple(LogEventType.CHECK_OK, res.latencyMs, "Ручная проверка: ${res.latencyMs} мс")
                is ProbeResult.Slow -> Triple(LogEventType.CHECK_SLOW, res.latencyMs, res.reason)
                is ProbeResult.Failure -> Triple(LogEventType.CHECK_FAIL, res.elapsedMs, res.reason)
            }
            repository.addLog(type = type, bridgeName = bridge.name, message = msg, latencyMs = latency)
        }
    }

    private suspend fun probeActiveBridgeAndMaybeSwitch(forceCheck: Boolean = false) {
        if (!forceCheck && _watchdogState.value.isProbing) return
        val active = ensureActiveBridge() ?: return
        val settings = currentSettings

        _watchdogState.value = _watchdogState.value.copy(isProbing = true)
        repository.updateBridge(active.copy(status = BridgeHealthStatus.CHECKING.name))

        val probeResult = BridgeProber.probeTcp(
            bridge = active,
            timeoutMs = settings.probeTimeoutMs,
            latencyThresholdMs = settings.latencyThresholdMs
        )
        val now = System.currentTimeMillis()
        val updatedActive = applyProbeResult(active, probeResult)
        repository.updateBridge(updatedActive)

        val measuredMs = when (probeResult) {
            is ProbeResult.Success -> probeResult.latencyMs
            is ProbeResult.Slow -> probeResult.latencyMs
            is ProbeResult.Failure -> settings.probeTimeoutMs
        }
        val isBad = probeResult !is ProbeResult.Success

        val newHistory = (_watchdogState.value.latencyHistory + LatencySample(
            timestamp = now,
            latencyMs = measuredMs,
            bridgeCode = active.countryCode,
            isBad = isBad
        )).takeLast(24)

        _watchdogState.value = _watchdogState.value.copy(
            isProbing = false,
            lastCheckTimestamp = now,
            totalChecks = _watchdogState.value.totalChecks + 1,
            latencyHistory = newHistory
        )

        when (probeResult) {
            is ProbeResult.Success -> {
                repository.addLog(
                    type = LogEventType.CHECK_OK,
                    bridgeName = active.name,
                    latencyMs = probeResult.latencyMs,
                    message = "Мост работает стабильно · ${probeResult.latencyMs} мс"
                )
            }
            is ProbeResult.Slow -> {
                repository.addLog(
                    type = LogEventType.CHECK_SLOW,
                    bridgeName = active.name,
                    latencyMs = probeResult.latencyMs,
                    message = probeResult.reason
                )
                if (settings.autoSwitchEnabled) {
                    switchToNextBridge(
                        reason = "Высокий пинг (${probeResult.latencyMs} мс)",
                        isAuto = true,
                        penalizeCurrent = true
                    )
                }
            }
            is ProbeResult.Failure -> {
                repository.addLog(
                    type = LogEventType.CHECK_FAIL,
                    bridgeName = active.name,
                    latencyMs = probeResult.elapsedMs,
                    message = probeResult.reason
                )
                if (settings.autoSwitchEnabled) {
                    switchToNextBridge(
                        reason = probeResult.reason,
                        isAuto = true,
                        penalizeCurrent = true
                    )
                }
            }
        }
    }

    private suspend fun switchToNextBridge(
        reason: String,
        isAuto: Boolean,
        penalizeCurrent: Boolean
    ) {
        switchMutex.withLock {
            val all = repository.getAllBridges()
            if (all.size < 2) return@withLock

            val current = all.firstOrNull { it.isActive } ?: all.first()
            if (penalizeCurrent) {
                repository.updateBridge(
                    current.copy(
                        cooldownUntil = System.currentTimeMillis() + 60_000L
                    )
                )
            }

            val now = System.currentTimeMillis()
            val candidates = all.filter { it.id != current.id }
            val ready = candidates.filter { it.cooldownUntil <= now }
            val pool = if (ready.isNotEmpty()) ready else candidates

            val next = pool.minWithOrNull(
                compareBy<BridgeEntity>(
                    { if (it.parsedStatus == BridgeHealthStatus.HEALTHY) 0 else if (it.parsedStatus == BridgeHealthStatus.UNKNOWN) 1 else if (it.parsedStatus == BridgeHealthStatus.SLOW) 2 else 3 },
                    { it.consecutiveFails },
                    { it.avgLatencyMs ?: 500 },
                    { it.lastCheckedAt ?: 0L }
                )
            ) ?: return@withLock

            applyBridgeSwitchLocked(
                from = current,
                to = next,
                reason = reason,
                isAuto = isAuto
            )
        }
    }

    private suspend fun applyBridgeSwitchLocked(
        from: BridgeEntity?,
        to: BridgeEntity,
        reason: String,
        isAuto: Boolean
    ) {
        repository.setActiveBridge(to.id)

        // Attempt live Tor ControlPort bridge switch first
        if (wantsConnected) {
            val torLine = to.toTorrcBridgeLine()
            val liveResult = if (to.parsedType == BridgeType.VANILLA) {
                controlClient.applyBridge(
                    bridgeLine = torLine,
                    host = "127.0.0.1",
                    port = activeControlPort
                )
            } else {
                controlClient.signalNewNym(host = "127.0.0.1", port = activeControlPort)
            }

            if (liveResult.isSuccess) {
                controlClient.signalNewNym(host = "127.0.0.1", port = activeControlPort)
            } else if (currentSettings.engineMode == TorEngineMode.EMBEDDED) {
                // Fallback: rewrite torrc for the new bridge if ControlPort wasn't up yet
                withContext(Dispatchers.IO) { writeTorrc(to) }
            }
        }

        val notice = FailoverNotice(
            id = ++failoverIdCounter,
            fromBridge = from?.name ?: "—",
            toBridge = to.name,
            reason = reason
        )

        _watchdogState.value = _watchdogState.value.copy(
            autoSwitchCount = if (isAuto) _watchdogState.value.autoSwitchCount + 1 else _watchdogState.value.autoSwitchCount,
            lastFailover = notice
        )

        repository.addLog(
            type = if (isAuto) LogEventType.AUTO_SWITCH else LogEventType.MANUAL_SWITCH,
            bridgeName = from?.name ?: "—",
            targetBridgeName = to.name,
            message = "${from?.name ?: "—"} → ${to.name} · $reason"
        )
    }

    private fun applyProbeResult(bridge: BridgeEntity, result: ProbeResult): BridgeEntity {
        val now = System.currentTimeMillis()
        return when (result) {
            is ProbeResult.Success -> {
                val prevAvg = bridge.avgLatencyMs
                val newAvg = if (prevAvg == null) result.latencyMs else ((prevAvg * 2 + result.latencyMs) / 3)
                bridge.copy(
                    status = BridgeHealthStatus.HEALTHY.name,
                    lastLatencyMs = result.latencyMs,
                    avgLatencyMs = newAvg,
                    successCount = bridge.successCount + 1,
                    consecutiveFails = 0,
                    lastCheckedAt = now,
                    cooldownUntil = 0L,
                    lastError = null
                )
            }
            is ProbeResult.Slow -> {
                val prevAvg = bridge.avgLatencyMs
                val newAvg = if (prevAvg == null) result.latencyMs else ((prevAvg * 2 + result.latencyMs) / 3)
                bridge.copy(
                    status = BridgeHealthStatus.SLOW.name,
                    lastLatencyMs = result.latencyMs,
                    avgLatencyMs = newAvg,
                    successCount = bridge.successCount + 1,
                    consecutiveFails = bridge.consecutiveFails + 1,
                    lastCheckedAt = now,
                    lastError = result.reason
                )
            }
            is ProbeResult.Failure -> {
                bridge.copy(
                    status = BridgeHealthStatus.FAILED.name,
                    lastLatencyMs = null,
                    failCount = bridge.failCount + 1,
                    consecutiveFails = bridge.consecutiveFails + 1,
                    lastCheckedAt = now,
                    lastError = result.reason
                )
            }
        }
    }

    private suspend fun ensureActiveBridge(): BridgeEntity? {
        val active = repository.getActiveBridge()
        if (active != null) return active
        val first = repository.getAllBridges().firstOrNull() ?: return null
        repository.setActiveBridge(first.id)
        return first.copy(isActive = true)
    }

    private fun applyWebViewProxy(host: String, port: Int) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            return
        }
        val config = ProxyConfig.Builder()
            .addProxyRule("socks5://$host:$port")
            .build()
        val executor = ContextCompat.getMainExecutor(context)
        runCatching {
            ProxyController.getInstance().setProxyOverride(config, executor) {
                _watchdogState.value = _watchdogState.value.copy(
                    isProxyApplied = true,
                    activeProxyEndpoint = "socks5://$host:$port"
                )
            }
        }
    }

    private fun clearWebViewProxy() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            return
        }
        val executor = ContextCompat.getMainExecutor(context)
        runCatching {
            ProxyController.getInstance().clearProxyOverride(executor) {
                _watchdogState.value = _watchdogState.value.copy(
                    isProxyApplied = false,
                    activeProxyEndpoint = null
                )
            }
        }
    }

    private fun unbindTorServiceSafely() {
        if (isServiceBound) {
            runCatching { context.unbindService(serviceConnection) }
            isServiceBound = false
            torService = null
        }
    }

    private fun translateBootstrap(summary: String): String {
        val lower = summary.lowercase()
        return when {
            "starting" in lower -> "Запуск клиента Tor…"
            "connecting to a relay" in lower -> "Подключение к мосту…"
            "connected to a relay" in lower -> "Соединение с мостом установлено…"
            "handshaking" in lower -> "TLS-рукопожатие с узлом…"
            "establishing an encrypted" in lower -> "Создание шифрованного канала…"
            "asking for networkstatus" in lower -> "Запрос статуса сети Tor…"
            "loading networkstatus" in lower -> "Загрузка консенсуса сети…"
            "loading authority" in lower -> "Проверка ключей каталогов…"
            "loading relay descriptors" in lower -> "Загрузка узлов маршрута…"
            "establishing a tor circuit" in lower -> "Построение цепочки Tor…"
            "done" in lower -> "Готово!"
            else -> summary.ifBlank { "Подключение к Tor…" }
        }
    }
}
