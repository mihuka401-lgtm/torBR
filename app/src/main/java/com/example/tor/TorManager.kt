package com.example.tor

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.torproject.jni.TorService
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

data class WatchdogUiState(
    val secondsRemaining: Int = 10,
    val intervalSeconds: Int = 10,
    val isProbing: Boolean = false,
    val isEnabled: Boolean = true,
    val isProxyApplied: Boolean = false,
    val isProxySupported: Boolean = true,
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

    private val _watchdogState = MutableStateFlow(
        WatchdogUiState(
            isProxySupported = runCatching {
                WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
            }.getOrDefault(false)
        )
    )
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
    private var activeSocksPort = -1

    @Volatile
    private var activeHttpTunnelPort = -1

    @Volatile
    private var activeControlPort = 9051

    @Volatile
    private var torBroadcastStatus: String = TorService.STATUS_OFF

    private var watchdogJob: Job? = null
    private var bootstrapMonitorJob: Job? = null
    private var failoverIdCounter = 0L
    private val secondsRemainingInternal = AtomicInteger(10)
    private val lastPageErrorActionAt = AtomicLong(0L)

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != TorService.ACTION_STATUS) return
            val status = intent.getStringExtra(TorService.EXTRA_STATUS) ?: return
            torBroadcastStatus = status
            if (status == TorService.STATUS_ON && wantsConnected && currentSettings.engineMode == TorEngineMode.EMBEDDED) {
                startBootstrapMonitor()
            } else if (status == TorService.STATUS_OFF && wantsConnected && currentSettings.engineMode == TorEngineMode.EMBEDDED) {
                _connectionState.value = TorConnectionState.Error(
                    "Tor остановился. Проверьте подключение к интернету или смените мост."
                )
                scope.launch { clearWebViewProxyAwait() }
            }
        }
    }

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
                scope.launch { clearWebViewProxyAwait() }
            }
        }
    }

    init {
        runCatching {
            ContextCompat.registerReceiver(
                context,
                statusReceiver,
                IntentFilter(TorService.ACTION_STATUS),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        scope.launch {
            repository.resetStaleCheckingStatuses()
        }
        scope.launch {
            repository.settings.collect { settings ->
                val modeChanged = currentSettings.engineMode != settings.engineMode
                val intervalChanged = currentSettings.checkIntervalSeconds != settings.checkIntervalSeconds
                currentSettings = settings
                if (intervalChanged) {
                    secondsRemainingInternal.set(settings.checkIntervalSeconds.coerceIn(5, 30))
                } else {
                    val cur = secondsRemainingInternal.get()
                    if (cur > settings.checkIntervalSeconds) {
                        secondsRemainingInternal.set(settings.checkIntervalSeconds.coerceIn(5, 30))
                    }
                }
                _watchdogState.value = _watchdogState.value.copy(
                    intervalSeconds = settings.checkIntervalSeconds,
                    isEnabled = settings.autoSwitchEnabled,
                    secondsRemaining = secondsRemainingInternal.get()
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

            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                repository.addLog(
                    type = LogEventType.CHECK_FAIL,
                    bridgeName = activeBridge.name,
                    message = "Внимание: Android System WebView на устройстве не поддерживает PROXY_OVERRIDE. Обновите Android System WebView."
                )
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
        scope.launch { clearWebViewProxyAwait() }
        unbindTorServiceSafely()
        runCatching {
            val intent = Intent(context, TorService::class.java)
            context.stopService(intent)
        }
        activeSocksPort = -1
        activeHttpTunnelPort = -1
        torBroadcastStatus = TorService.STATUS_OFF
        _connectionState.value = TorConnectionState.Disconnected
        scope.launch {
            repository.addLog(
                type = LogEventType.TOR_STATE,
                bridgeName = repository.getActiveBridge()?.name ?: "Tor",
                message = "Соединение Tor остановлено пользователем"
            )
        }
    }

    fun clearProxyForBypass() {
        scope.launch { clearWebViewProxyAwait() }
    }

    fun clearFailoverNotice() {
        _watchdogState.value = _watchdogState.value.copy(lastFailover = null)
    }

    private suspend fun connectExternalProxy(settings: AppSettings, activeBridge: BridgeEntity) {
        _connectionState.value = TorConnectionState.Connecting(
            progress = 30,
            summary = "Проверка прокси ${settings.externalSocksHost}:${settings.externalSocksPort}..."
        )
        val open = BridgeProber.isLocalPortOpen(settings.externalSocksHost, settings.externalSocksPort, 1200)
        if (!open) {
            clearWebViewProxyAwait()
            _connectionState.value = TorConnectionState.Error(
                "Прокси ${settings.externalSocksHost}:${settings.externalSocksPort} недоступен. Запустите Orbot или выберите встроенный Tor."
            )
            repository.addLog(
                type = LogEventType.TOR_STATE,
                bridgeName = activeBridge.name,
                message = "Внешний SOCKS5 прокси ${settings.externalSocksHost}:${settings.externalSocksPort} не отвечает"
            )
            return
        }

        _connectionState.value = TorConnectionState.Connecting(
            progress = 75,
            summary = "Проверка туннеля через SOCKS5..."
        )
        val verify = BridgeProber.verifySocks5Tunnel(
            proxyHost = settings.externalSocksHost,
            proxyPort = settings.externalSocksPort,
            timeoutMs = 7000
        )
        if (verify.isFailure) {
            clearWebViewProxyAwait()
            val reason = verify.exceptionOrNull()?.message ?: "Туннель не готов"
            _connectionState.value = TorConnectionState.Error("Внешний прокси не пропускает трафик: $reason")
            repository.addLog(
                type = LogEventType.CHECK_FAIL,
                bridgeName = activeBridge.name,
                message = "Проверка SOCKS5 не прошла: $reason"
            )
            return
        }

        activeSocksPort = settings.externalSocksPort
        activeControlPort = settings.externalControlPort
        val proxyOk = applyWebViewProxyAwait("socks5://${settings.externalSocksHost}:$activeSocksPort")
        if (!proxyOk) {
            _connectionState.value = TorConnectionState.Error(
                "Ваш WebView не поддерживает проксирование (обновите Android System WebView в Google Play)."
            )
            return
        }

        _connectionState.value = TorConnectionState.Connected(
            socksPort = activeSocksPort,
            controlPort = activeControlPort,
            isExternal = true
        )
        repository.addLog(
            type = LogEventType.TOR_STATE,
            bridgeName = activeBridge.name,
            latencyMs = verify.getOrNull(),
            message = "Подключено к внешнему SOCKS5 ${settings.externalSocksHost}:$activeSocksPort (тест ${verify.getOrNull()} мс)"
        )
    }

    private suspend fun connectEmbeddedTor(activeBridge: BridgeEntity) {
        _connectionState.value = TorConnectionState.Connecting(
            progress = 8,
            summary = "Подготовка Tor и узла ${activeBridge.name}..."
        )
        clearWebViewProxyAwait()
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
                message = "Запуск встроенного Tor (${activeBridge.address}:${activeBridge.port})"
            )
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

    /**
     * Writes safe, conflict-free torrc directives for TorService on real Android devices:
     * - Does NOT hardcode SocksPort/ControlPort so TorService avoids port collisions with Orbot or zombie processes.
     * - Disables IPv6 (fixes dead-route hangs on mobile carriers).
     * - Enables FascistFirewall/ReachableAddresses on 80/443 friendliness? Kept flexible.
     * - Uses UseBridges 1 ONLY for genuine bridges carrying a 40-char fingerprint (otherwise Tor rejects bare DirAuth IPs!).
     */
    private fun writeTorrc(bridge: BridgeEntity) {
        val torrcFile = runCatching { TorService.getTorrc(context) }
            .getOrElse { File(context.filesDir, "tor/torrc") }
        torrcFile.parentFile?.mkdirs()

        val sb = StringBuilder()
        sb.appendLine("AvoidDiskWrites 1")
        sb.appendLine("ClientOnly 1")
        sb.appendLine("ClientUseIPv6 0")
        sb.appendLine("ConnectionPadding 0")
        sb.appendLine("ReducedConnectionPadding 1")
        sb.appendLine("SocksTimeout 30")
        sb.appendLine("CircuitBuildTimeout 25")
        sb.appendLine("LearnCircuitBuildTimeout 1")

        val hasValidVanillaBridge = bridge.parsedType == BridgeType.VANILLA && bridge.fingerprint.length == 40
        if (hasValidVanillaBridge) {
            sb.appendLine("UseBridges 1")
            sb.appendLine("Bridge ${bridge.toTorrcBridgeLine()}")
        } else {
            // Standard Tor bootstrap through the consensus avoids Tor 0.4.8 rejecting bare IPs without fingerprints.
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
                val socksPort = runCatching { svc?.socksPort ?: -1 }.getOrDefault(-1)
                val httpPort = runCatching { svc?.httpTunnelPort ?: -1 }.getOrDefault(-1)
                if (socksPort > 0) activeSocksPort = socksPort
                if (httpPort > 0) activeHttpTunnelPort = httpPort

                // Read REAL authenticated bootstrap progress directly from TorService's TorControlConnection!
                val bootstrapPair = readTorBootstrapFromServiceOrControl()
                val progress = bootstrapPair?.first
                val summary = bootstrapPair?.second

                if (progress != null && progress < 100) {
                    _connectionState.value = TorConnectionState.Connecting(
                        progress = progress.coerceIn(5, 99),
                        summary = translateBootstrap(summary.orEmpty())
                    )
                } else if (torBroadcastStatus == TorService.STATUS_ON || (progress != null && progress >= 100)) {
                    // NEVER flip to Connected until the proxy port is open AND genuinely passes real traffic!
                    val verifyHttp = if (activeHttpTunnelPort > 0) {
                        BridgeProber.verifyHttpTunnel(
                            proxyHost = "127.0.0.1",
                            proxyPort = activeHttpTunnelPort,
                            timeoutMs = 7000
                        )
                    } else null

                    val verifySocks = if (verifyHttp?.isSuccess != true && activeSocksPort > 0) {
                        BridgeProber.verifySocks5Tunnel(
                            proxyHost = "127.0.0.1",
                            proxyPort = activeSocksPort,
                            timeoutMs = 7000
                        )
                    } else null

                    val proxyUrl = when {
                        verifyHttp?.isSuccess == true -> "http://127.0.0.1:$activeHttpTunnelPort"
                        verifySocks?.isSuccess == true -> "socks5://127.0.0.1:$activeSocksPort"
                        else -> null
                    }

                    if (proxyUrl != null) {
                        val applied = applyWebViewProxyAwait(proxyUrl)
                        if (!applied) {
                            _connectionState.value = TorConnectionState.Error(
                                "Android System WebView на вашем телефоне не поддерживает PROXY_OVERRIDE. Обновите WebView из Google Play."
                            )
                            break
                        }
                        val latency = verifyHttp?.getOrNull() ?: verifySocks?.getOrNull()
                        _connectionState.value = TorConnectionState.Connected(
                            socksPort = if (activeSocksPort > 0) activeSocksPort else activeHttpTunnelPort,
                            controlPort = activeControlPort,
                            isExternal = false
                        )
                        val activeBridge = repository.getActiveBridge()
                        repository.addLog(
                            type = LogEventType.TOR_STATE,
                            bridgeName = activeBridge?.name ?: "Tor",
                            latencyMs = latency,
                            message = "Сеть Tor проверена (100%). Прокси $proxyUrl активен (${latency ?: 0} мс)."
                        )
                        break
                    } else {
                        val err = verifyHttp?.exceptionOrNull()?.message
                            ?: verifySocks?.exceptionOrNull()?.message
                            ?: "Ожидание готовности цепочки Tor..."
                        _connectionState.value = TorConnectionState.Connecting(
                            progress = 92,
                            summary = "Проверка туннеля: $err"
                        )
                    }
                } else if (attempts <= 3) {
                    _connectionState.value = TorConnectionState.Connecting(
                        progress = 12,
                        summary = "Запуск демона Tor…"
                    )
                }

                // After ~45s of failing to reach 100%, auto-rotate bridge or report real error clearly
                if (attempts > 30) {
                    val active = repository.getActiveBridge()
                    clearWebViewProxyAwait()
                    if (active != null && currentSettings.autoSwitchEnabled && attempts <= 60) {
                        _connectionState.value = TorConnectionState.Connecting(
                            progress = 18,
                            summary = "Текущий узел не отвечает, пробуем другой..."
                        )
                        switchToNextBridge(
                            reason = "Тайм-аут загрузки Tor",
                            isAuto = true,
                            penalizeCurrent = true
                        )
                        attempts = 0
                    } else {
                        _connectionState.value = TorConnectionState.Error(
                            "Не удалось построить цепочку Tor. На мобильных сетях часто блокируют прямые узлы — добавьте свежий мост obfs4/snowflake через Orbot или смените сеть."
                        )
                        break
                    }
                }
                delay(1500)
            }
        }
    }

    private suspend fun readTorBootstrapFromServiceOrControl(): Pair<Int, String>? = withContext(Dispatchers.IO) {
        // 1. Prefer TorService's already-authenticated TorControlConnection (works reliably on real phones!)
        val svcConn = runCatching { torService?.torControlConnection }.getOrNull()
        if (svcConn != null) {
            val line = runCatching { svcConn.getInfo("status/bootstrap-phase") }.getOrNull()
            if (!line.isNullOrBlank()) {
                val p = Regex("""PROGRESS=(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull()
                val s = Regex("""SUMMARY="([^"]+)"""").find(line)?.groupValues?.get(1) ?: "Подключение..."
                if (p != null) return@withContext p to s
            }
        }
        // 2. Fallback to TCP ControlPort if exposed (e.g. external Tor/Orbot)
        val info = controlClient.getBootstrapStatus(host = "127.0.0.1", port = activeControlPort)
        if (info != null) return@withContext info.progress to info.summary
        null
    }

    private fun startWatchdogLoop() {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            secondsRemainingInternal.set(currentSettings.checkIntervalSeconds.coerceIn(5, 30))
            while (isActive) {
                val interval = currentSettings.checkIntervalSeconds.coerceIn(5, 30)
                val current = secondsRemainingInternal.get().coerceIn(0, interval)
                _watchdogState.value = _watchdogState.value.copy(
                    secondsRemaining = current,
                    intervalSeconds = interval,
                    isEnabled = currentSettings.autoSwitchEnabled
                )

                delay(1000)

                if (!currentSettings.autoSwitchEnabled) {
                    secondsRemainingInternal.set(interval)
                    continue
                }

                val next = secondsRemainingInternal.decrementAndGet()
                if (next <= 0) {
                    probeActiveBridgeAndMaybeSwitch()
                    secondsRemainingInternal.set(currentSettings.checkIntervalSeconds.coerceIn(5, 30))
                }
            }
        }
    }

    fun triggerImmediateCheck() {
        scope.launch {
            probeActiveBridgeAndMaybeSwitch(forceCheck = true)
            val interval = currentSettings.checkIntervalSeconds.coerceIn(5, 30)
            secondsRemainingInternal.set(interval)
            _watchdogState.value = _watchdogState.value.copy(secondsRemaining = interval)
        }
    }

    fun triggerManualSwitch() {
        scope.launch {
            switchToNextBridge(
                reason = "Переключено пользователем вручную",
                isAuto = false,
                penalizeCurrent = false
            )
            val interval = currentSettings.checkIntervalSeconds.coerceIn(5, 30)
            secondsRemainingInternal.set(interval)
            _watchdogState.value = _watchdogState.value.copy(secondsRemaining = interval)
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
        val now = System.currentTimeMillis()
        val prev = lastPageErrorActionAt.get()
        if (now - prev < 5_000L) return
        if (!lastPageErrorActionAt.compareAndSet(prev, now)) return

        scope.launch {
            val active = repository.getActiveBridge()
            repository.addLog(
                type = LogEventType.CHECK_FAIL,
                bridgeName = active?.name ?: "Мост",
                message = "Ошибка загрузки страницы ($description)"
            )
            // Rebuild Tor circuit immediately (NEWNYM) and rotate bridge if proxy/tunnel itself failed
            val lower = description.lowercase()
            val isSevereTunnelError = "proxy" in lower || "прокси" in lower ||
                "tunnel" in lower || "туннел" in lower ||
                "refused" in lower || "сброш" in lower ||
                "timed out" in lower || "тайм-аут" in lower
            if (isSevereTunnelError) {
                switchToNextBridge(
                    reason = description.take(40),
                    isAuto = true,
                    penalizeCurrent = true
                )
            } else {
                requestNewIdentity {}
            }
        }
    }

    fun requestNewIdentity(onComplete: (Boolean) -> Unit = {}) {
        scope.launch {
            val active = repository.getActiveBridge()
            val svcSuccess = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = torService?.torControlConnection
                    if (conn != null) {
                        conn.signal("NEWNYM")
                        true
                    } else {
                        false
                    }
                }.getOrDefault(false)
            }
            val finalOk = if (svcSuccess) {
                true
            } else {
                controlClient.signalNewNym(host = "127.0.0.1", port = activeControlPort).isSuccess
            }
            repository.addLog(
                type = LogEventType.IDENTITY,
                bridgeName = active?.name ?: "Tor",
                message = if (finalOk) {
                    "Запрошена новая цепочка Tor (SIGNAL NEWNYM)"
                } else {
                    "Очищены данные сессии браузера"
                }
            )
            withContext(Dispatchers.Main) { onComplete(finalOk) }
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
                    message = "Мост отвечает · ${probeResult.latencyMs} мс"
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
                    {
                        when (it.parsedStatus) {
                            BridgeHealthStatus.HEALTHY -> 0
                            BridgeHealthStatus.UNKNOWN -> 1
                            BridgeHealthStatus.SLOW -> 2
                            else -> 3
                        }
                    },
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

        if (wantsConnected) {
            val hasValidVanillaBridge = to.parsedType == BridgeType.VANILLA && to.fingerprint.length == 40
            val svcApplied = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = torService?.torControlConnection ?: return@runCatching false
                    if (hasValidVanillaBridge) {
                        conn.setConf(listOf("UseBridges 1", "Bridge ${to.toTorrcBridgeLine()}"))
                    } else {
                        conn.setConf(listOf("UseBridges 0"))
                    }
                    conn.signal("NEWNYM")
                    true
                }.getOrDefault(false)
            }

            if (!svcApplied) {
                if (hasValidVanillaBridge) {
                    controlClient.applyBridge(
                        bridgeLine = to.toTorrcBridgeLine(),
                        host = "127.0.0.1",
                        port = activeControlPort
                    )
                }
                controlClient.signalNewNym(host = "127.0.0.1", port = activeControlPort)
                if (currentSettings.engineMode == TorEngineMode.EMBEDDED) {
                    withContext(Dispatchers.IO) { writeTorrc(to) }
                }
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

    /**
     * Suspends until Chromium WebView confirms the proxy rule has actually been installed,
     * eliminating the race condition where pages started loading before the proxy was active.
     */
    private suspend fun applyWebViewProxyAwait(proxyRule: String): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            _watchdogState.value = _watchdogState.value.copy(
                isProxyApplied = false,
                isProxySupported = false,
                activeProxyEndpoint = null
            )
            return false
        }
        val config = ProxyConfig.Builder()
            .addProxyRule(proxyRule)
            .build()
        val executor = ContextCompat.getMainExecutor(context)
        return suspendCancellableCoroutine { cont ->
            try {
                ProxyController.getInstance().setProxyOverride(config, executor) {
                    _watchdogState.value = _watchdogState.value.copy(
                        isProxyApplied = true,
                        isProxySupported = true,
                        activeProxyEndpoint = proxyRule
                    )
                    if (cont.isActive) cont.resume(true)
                }
            } catch (_: Exception) {
                _watchdogState.value = _watchdogState.value.copy(
                    isProxyApplied = false,
                    activeProxyEndpoint = null
                )
                if (cont.isActive) cont.resume(false)
            }
        }
    }

    private suspend fun clearWebViewProxyAwait() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            return
        }
        val executor = ContextCompat.getMainExecutor(context)
        suspendCancellableCoroutine { cont ->
            try {
                ProxyController.getInstance().clearProxyOverride(executor) {
                    _watchdogState.value = _watchdogState.value.copy(
                        isProxyApplied = false,
                        activeProxyEndpoint = null
                    )
                    if (cont.isActive) cont.resume(Unit)
                }
            } catch (_: Exception) {
                _watchdogState.value = _watchdogState.value.copy(
                    isProxyApplied = false,
                    activeProxyEndpoint = null
                )
                if (cont.isActive) cont.resume(Unit)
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
            "connecting to a relay" in lower -> "Подключение к узлу/мосту…"
            "connected to a relay" in lower -> "Соединение с узлом установлено…"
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
