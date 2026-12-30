package com.example

import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.MainDestination
import com.example.ui.MainViewModel
import com.example.ui.screens.BridgesScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.OnionPulseTheme

private data class NavItem(
    val destination: MainDestination,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val NAV_ITEMS = listOf(
    NavItem(MainDestination.BROWSER, R.string.nav_browser, Icons.Rounded.Language, Icons.Outlined.Language),
    NavItem(MainDestination.BRIDGES, R.string.nav_bridges, Icons.Rounded.Shield, Icons.Outlined.Shield),
    NavItem(MainDestination.LOGS, R.string.nav_logs, Icons.Rounded.History, Icons.Outlined.History),
    NavItem(MainDestination.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings)
)

class MainActivity : ComponentActivity() {
    @Volatile
    private var shouldClearOnExit = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as OnionPulseApp
        val factory = MainViewModel.Factory(
            repository = app.container.repository,
            torManager = app.container.torManager
        )
        setContent {
            OnionPulseTheme(darkTheme = true) {
                val vm: MainViewModel = viewModel(factory = factory)
                val settings by vm.settings.collectAsStateWithLifecycle()
                LaunchedEffect(settings.clearOnExit) {
                    shouldClearOnExit = settings.clearOnExit
                }
                OnionPulseRoot(viewModel = vm)
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations && shouldClearOnExit) {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
            }
        }
        super.onDestroy()
    }
}

@Composable
private fun OnionPulseRoot(viewModel: MainViewModel) {
    val destination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val bridges by viewModel.bridges.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val watchdogState by viewModel.watchdogState.collectAsStateWithLifecycle()
    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val allowBypassOnce by viewModel.allowBypassOnce.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    val activeBridge = bridges.firstOrNull { it.isActive } ?: bridges.firstOrNull()

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeToast()
    }

    // Back from secondary tabs returns to Browser
    BackHandler(enabled = destination != MainDestination.BROWSER) {
        viewModel.navigateTo(MainDestination.BROWSER)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = destination == item.destination
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(item.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag("nav_${item.destination.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = destination == item.destination
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(item.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag("nav_${item.destination.route}")
                            )
                        }
                    }
                }

                when (destination) {
                    MainDestination.BROWSER -> BrowserScreen(
                        activeTab = activeTab,
                        tabs = tabs,
                        bookmarks = bookmarks,
                        activeBridge = activeBridge,
                        connectionState = connectionState,
                        watchdogState = watchdogState,
                        settings = settings,
                        allowBypassOnce = allowBypassOnce,
                        onOpenUrl = { viewModel.openUrl(it) },
                        onGoHome = viewModel::goHome,
                        onNewTab = { viewModel.newTab() },
                        onSelectTab = viewModel::selectTab,
                        onCloseTab = viewModel::closeTab,
                        onConnectTor = viewModel::connectTor,
                        onDisconnectTor = viewModel::disconnectTor,
                        onBypassOnce = viewModel::bypassGuardOnce,
                        onCheckNow = viewModel::checkBridgeNow,
                        onSwitchBridge = viewModel::switchToNextBridge,
                        onOpenBridgesScreen = { viewModel.navigateTo(MainDestination.BRIDGES) },
                        onToggleBookmark = viewModel::toggleBookmark,
                        onNewIdentity = viewModel::requestNewIdentity,
                        onDismissFailover = viewModel::dismissFailoverBanner,
                        onWebPageStarted = viewModel::onWebPageStarted,
                        onWebPageFinished = viewModel::onWebPageFinished,
                        onWebProgress = viewModel::onWebProgress,
                        onWebError = viewModel::onWebError,
                        modifier = Modifier.weight(1f)
                    )

                    MainDestination.BRIDGES -> BridgesScreen(
                        bridges = bridges,
                        watchdogState = watchdogState,
                        settings = settings,
                        onToggleAutoSwitch = viewModel::setAutoSwitchEnabled,
                        onCheckNow = viewModel::checkBridgeNow,
                        onSwitchNext = viewModel::switchToNextBridge,
                        onSelectBridge = viewModel::selectBridge,
                        onProbeBridge = viewModel::probeBridge,
                        onDeleteBridge = viewModel::deleteBridge,
                        onAddBridge = viewModel::addBridgeFromInput,
                        onOpenBridgeDbInBrowser = { viewModel.openUrl("https://bridges.torproject.org/") },
                        modifier = Modifier.weight(1f)
                    )

                    MainDestination.LOGS -> LogsScreen(
                        logs = logs,
                        watchdogState = watchdogState,
                        onClearLogs = viewModel::clearLogs,
                        modifier = Modifier.weight(1f)
                    )

                    MainDestination.SETTINGS -> SettingsScreen(
                        settings = settings,
                        onAutoSwitchChange = viewModel::setAutoSwitchEnabled,
                        onIntervalChange = viewModel::setCheckIntervalSeconds,
                        onLatencyThresholdChange = viewModel::setLatencyThresholdMs,
                        onProbeTimeoutChange = viewModel::setProbeTimeoutMs,
                        onSwitchOnPageErrorChange = viewModel::setSwitchOnPageError,
                        onBlockWithoutTorChange = viewModel::setBlockWithoutTor,
                        onEngineModeChange = viewModel::setEngineMode,
                        onSaveExternalProxy = viewModel::setExternalProxy,
                        onSecurityLevelChange = viewModel::setSecurityLevel,
                        onDesktopModeChange = viewModel::setDesktopMode,
                        onClearOnExitChange = viewModel::setClearOnExit,
                        onBrowserDataCleared = {
                            viewModel.showToast("Куки, кэш и хранилище очищены")
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
