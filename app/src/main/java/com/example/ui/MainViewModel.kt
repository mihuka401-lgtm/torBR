package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.AppSettings
import com.example.data.model.BookmarkEntity
import com.example.data.model.BridgeEntity
import com.example.data.model.BridgeLogEntity
import com.example.data.model.BrowserTab
import com.example.data.model.LogEventType
import com.example.data.model.SecurityLevel
import com.example.data.model.TorConnectionState
import com.example.data.model.TorEngineMode
import com.example.data.repository.OnionRepository
import com.example.tor.BridgeParser
import com.example.tor.TorManager
import com.example.tor.WatchdogUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class MainDestination(val route: String) {
    BROWSER("browser"),
    BRIDGES("bridges"),
    LOGS("logs"),
    SETTINGS("settings")
}

class MainViewModel(
    private val repository: OnionRepository,
    private val torManager: TorManager
) : ViewModel() {

    val bridges: StateFlow<List<BridgeEntity>> = repository.bridges.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val logs: StateFlow<List<BridgeLogEntity>> = repository.logs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val bookmarks: StateFlow<List<BookmarkEntity>> = repository.bookmarks.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val settings: StateFlow<AppSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppSettings()
    )

    val connectionState: StateFlow<TorConnectionState> = torManager.connectionState
    val watchdogState: StateFlow<WatchdogUiState> = torManager.watchdogState

    private val _currentDestination = MutableStateFlow(MainDestination.BROWSER)
    val currentDestination: StateFlow<MainDestination> = _currentDestination.asStateFlow()

    private val initialTabId = UUID.randomUUID().toString()
    private val _tabs = MutableStateFlow(listOf(BrowserTab(id = initialTabId)))
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(initialTabId)
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val _allowBypassOnce = MutableStateFlow(false)
    val allowBypassOnce: StateFlow<Boolean> = _allowBypassOnce.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    fun navigateTo(destination: MainDestination) {
        _currentDestination.value = destination
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    // Tor Controls
    fun connectTor() {
        _allowBypassOnce.value = false
        torManager.connect()
    }

    fun disconnectTor() = torManager.disconnect()

    fun bypassGuardOnce() {
        _allowBypassOnce.value = true
        torManager.clearProxyForBypass()
    }

    fun checkBridgeNow() = torManager.triggerImmediateCheck()

    fun switchToNextBridge() = torManager.triggerManualSwitch()

    fun selectBridge(bridgeId: Long) = torManager.selectSpecificBridge(bridgeId)

    fun probeBridge(bridgeId: Long) = torManager.probeSingleBridge(bridgeId)

    fun dismissFailoverBanner() = torManager.clearFailoverNotice()

    fun requestNewIdentity(onClearWebData: () -> Unit) {
        onClearWebData()
        torManager.requestNewIdentity { ok ->
            _toastMessage.value = if (ok) {
                "Новая личность: цепочка Tor и данные сброшены"
            } else {
                "Данные браузера и cookies очищены"
            }
        }
    }

    // Bridge Management
    fun addBridgeFromInput(
        rawLine: String,
        name: String,
        countryCode: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit
    ) {
        val parsed = BridgeParser.parseBridgeLine(rawLine, name, countryCode)
        parsed.onSuccess { entity ->
            viewModelScope.launch {
                repository.addBridge(entity)
                repository.addLog(
                    type = LogEventType.TOR_STATE,
                    bridgeName = entity.name,
                    message = "Добавлен мост ${entity.address}:${entity.port} (${entity.parsedType.label})"
                )
                _toastMessage.value = "Мост ${entity.name} добавлен"
                onSuccess()
            }
        }.onFailure { err ->
            onError(err.message ?: "Неверный формат моста")
        }
    }

    fun deleteBridge(bridge: BridgeEntity) {
        viewModelScope.launch {
            if (bridge.isActive) {
                val others = bridges.value.filter { it.id != bridge.id }
                if (others.isEmpty()) {
                    _toastMessage.value = "Нельзя удалить последний мост"
                    return@launch
                }
                repository.setActiveBridge(others.first().id)
            }
            repository.deleteBridge(bridge.id)
            _toastMessage.value = "Мост ${bridge.name} удалён"
        }
    }

    // Browser Tab Management
    fun openUrl(rawInput: String, switchToBrowser: Boolean = true) {
        val normalized = BridgeParser.normalizeUserUrl(rawInput)
        if (normalized.isEmpty()) {
            _toastMessage.value = "Некорректный или небезопасный адрес"
            return
        }
        updateActiveTab { it.copy(url = normalized, title = normalized, errorText = null, isLoading = true) }
        if (switchToBrowser) {
            _currentDestination.value = MainDestination.BROWSER
        }
    }

    fun goHome() {
        updateActiveTab { it.copy(url = "", title = "Новая вкладка", progress = 0, isLoading = false, errorText = null) }
    }

    fun newTab(url: String = "") {
        val id = UUID.randomUUID().toString()
        val tab = BrowserTab(id = id, url = url, title = if (url.isBlank()) "Новая вкладка" else url)
        _tabs.update { it + tab }
        _activeTabId.value = id
        _currentDestination.value = MainDestination.BROWSER
    }

    fun selectTab(tabId: String) {
        if (_tabs.value.any { it.id == tabId }) {
            _activeTabId.value = tabId
        }
    }

    fun closeTab(tabId: String) {
        val current = _tabs.value
        if (current.size <= 1) {
            goHome()
            return
        }
        val remaining = current.filterNot { it.id == tabId }
        _tabs.value = remaining
        if (_activeTabId.value == tabId) {
            _activeTabId.value = remaining.last().id
        }
    }

    fun onWebPageStarted(tabId: String, url: String) {
        updateTab(tabId) { it.copy(url = url, isLoading = true, errorText = null) }
    }

    fun onWebPageFinished(tabId: String, url: String, title: String?, canBack: Boolean, canForward: Boolean) {
        updateTab(tabId) {
            it.copy(
                url = url,
                title = title?.takeIf { t -> t.isNotBlank() } ?: url,
                progress = 100,
                isLoading = false,
                canGoBack = canBack,
                canGoForward = canForward
            )
        }
    }

    fun onWebProgress(tabId: String, progress: Int) {
        updateTab(tabId) { it.copy(progress = progress, isLoading = progress < 100) }
    }

    fun onWebError(tabId: String, url: String, description: String) {
        updateTab(tabId) { it.copy(isLoading = false, errorText = description) }
        torManager.reportPageLoadError(url, description)
    }

    private fun updateActiveTab(transform: (BrowserTab) -> BrowserTab) {
        updateTab(_activeTabId.value, transform)
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.update { list ->
            list.map { if (it.id == tabId) transform(it) else it }
        }
    }

    // Bookmarks
    fun toggleBookmark(title: String, url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            val exists = bookmarks.value.any { it.url == url }
            if (exists) {
                repository.removeBookmarkByUrl(url)
                _toastMessage.value = "Закладка удалена"
            } else {
                repository.addBookmark(title, url)
                _toastMessage.value = "Добавлено в закладки"
            }
        }
    }

    fun removeBookmark(id: Long) {
        viewModelScope.launch { repository.removeBookmarkById(id) }
    }

    // Logs
    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
            _toastMessage.value = "Журнал очищен"
        }
    }

    // Settings
    fun setAutoSwitchEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.updateSettings { it.copy(autoSwitchEnabled = enabled) } }
    }

    fun setCheckIntervalSeconds(seconds: Int) {
        viewModelScope.launch { repository.updateSettings { it.copy(checkIntervalSeconds = seconds.coerceIn(5, 30)) } }
    }

    fun setLatencyThresholdMs(ms: Int) {
        viewModelScope.launch { repository.updateSettings { it.copy(latencyThresholdMs = ms.coerceIn(400, 3000)) } }
    }

    fun setProbeTimeoutMs(ms: Int) {
        viewModelScope.launch { repository.updateSettings { it.copy(probeTimeoutMs = ms.coerceIn(1000, 5000)) } }
    }

    fun setSwitchOnPageError(enabled: Boolean) {
        viewModelScope.launch { repository.updateSettings { it.copy(switchOnPageError = enabled) } }
    }

    fun setBlockWithoutTor(enabled: Boolean) {
        viewModelScope.launch { repository.updateSettings { it.copy(blockWithoutTor = enabled) } }
    }

    fun setEngineMode(mode: TorEngineMode) {
        viewModelScope.launch { repository.updateSettings { it.copy(engineMode = mode) } }
    }

    fun setExternalProxy(host: String, socksPort: Int, controlPort: Int) {
        viewModelScope.launch {
            repository.updateSettings {
                it.copy(
                    externalSocksHost = host.trim().ifBlank { "127.0.0.1" },
                    externalSocksPort = socksPort.coerceIn(1, 65535),
                    externalControlPort = controlPort.coerceIn(1, 65535)
                )
            }
            _toastMessage.value = "Настройки прокси сохранены"
        }
    }

    fun setSecurityLevel(level: SecurityLevel) {
        viewModelScope.launch { repository.updateSettings { it.copy(securityLevel = level) } }
    }

    fun setDesktopMode(enabled: Boolean) {
        viewModelScope.launch { repository.updateSettings { it.copy(desktopMode = enabled) } }
    }

    fun setClearOnExit(enabled: Boolean) {
        viewModelScope.launch { repository.updateSettings { it.copy(clearOnExit = enabled) } }
    }

    class Factory(
        private val repository: OnionRepository,
        private val torManager: TorManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, torManager) as T
        }
    }
}
