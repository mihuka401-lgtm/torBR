package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.model.AppSettings
import com.example.data.model.BookmarkEntity
import com.example.data.model.BridgeEntity
import com.example.data.model.BridgeHealthStatus
import com.example.data.model.BrowserTab
import com.example.data.model.SecurityLevel
import com.example.data.model.TorConnectionState
import com.example.tor.WatchdogUiState
import com.example.ui.components.FailoverBanner
import com.example.ui.components.QuickBridgeSheet
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.TorCircuitStrip
import com.example.ui.components.WatchdogCountdownRing
import com.example.ui.components.statusColorFor
import com.example.ui.components.statusLabelFor
import com.example.ui.theme.AmberSignal
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnionViolet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    activeTab: BrowserTab,
    tabs: List<BrowserTab>,
    bookmarks: List<BookmarkEntity>,
    activeBridge: BridgeEntity?,
    connectionState: TorConnectionState,
    watchdogState: WatchdogUiState,
    settings: AppSettings,
    allowBypassOnce: Boolean,
    onOpenUrl: (String) -> Unit,
    onGoHome: () -> Unit,
    onNewTab: () -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onConnectTor: () -> Unit,
    onDisconnectTor: () -> Unit,
    onBypassOnce: () -> Unit,
    onCheckNow: () -> Unit,
    onSwitchBridge: () -> Unit,
    onOpenBridgesScreen: () -> Unit,
    onToggleBookmark: (String, String) -> Unit,
    onNewIdentity: (onClearWebData: () -> Unit) -> Unit,
    onDismissFailover: () -> Unit,
    onWebPageStarted: (String, String) -> Unit,
    onWebPageFinished: (String, String, String?, Boolean, Boolean) -> Unit,
    onWebProgress: (String, Int) -> Unit,
    onWebError: (String, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var urlText by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var showQuickSheet by remember { mutableStateOf(false) }
    var showTabsSheet by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val isBookmarked = remember(bookmarks, activeTab.url) {
        activeTab.url.isNotBlank() && bookmarks.any { it.url == activeTab.url }
    }

    val isTorReady = connectionState is TorConnectionState.Connected && watchdogState.isProxyApplied
    val shouldShowGuard = activeTab.url.isNotBlank() && settings.blockWithoutTor && !isTorReady && !allowBypassOnce

    // Navigate back inside WebView before closing screen
    BackHandler(enabled = activeTab.url.isNotBlank()) {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onGoHome()
        }
    }

    val currentTabId by rememberUpdatedState(activeTab.id)
    val currentSecuritySettings by rememberUpdatedState(settings)

    // Apply security & UA settings whenever they change
    LaunchedEffect(webViewRef, settings.securityLevel, settings.desktopMode) {
        webViewRef?.let { wv ->
            configureWebViewSettings(wv, settings)
        }
    }

    // Load new target URL cleanly without double-loading on initial WebView creation
    LaunchedEffect(activeTab.id, activeTab.url, shouldShowGuard, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        val target = activeTab.url
        if (target.isNotBlank() && !shouldShowGuard && wv.tag != target) {
            wv.tag = target
            wv.loadUrl(target)
        }
    }

    val clearWebData: () -> Unit = {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        webViewRef?.apply {
            clearCache(true)
            clearHistory()
            clearFormData()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Omnibar & 10s Watchdog Pill
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Live 10s Bridge Pill Button
                    val pillColor = when {
                        connectionState is TorConnectionState.Connected && activeBridge != null ->
                            statusColorFor(activeBridge.parsedStatus)
                        connectionState is TorConnectionState.Connecting -> AmberSignal
                        connectionState is TorConnectionState.Error -> CoralAlert
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Surface(
                        onClick = { showQuickSheet = true },
                        color = pillColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, pillColor.copy(alpha = 0.42f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("bridge_status_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            WatchdogCountdownRing(
                                secondsRemaining = watchdogState.secondsRemaining,
                                intervalSeconds = watchdogState.intervalSeconds,
                                isEnabled = watchdogState.isEnabled,
                                isProbing = watchdogState.isProbing,
                                accentColor = pillColor,
                                size = 28.dp,
                                strokeWidth = 2.6.dp,
                                showSubtitle = false
                            )
                            Column {
                                Text(
                                    text = activeBridge?.countryCode ?: "TOR",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = activeBridge?.lastLatencyMs?.let { "${it}мс" } ?: if (watchdogState.isEnabled) "${watchdogState.secondsRemaining}с" else "—",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = pillColor
                                )
                            }
                        }
                    }

                    // Address / Search Field
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (activeTab.url.contains(".onion")) Icons.Rounded.Security
                                else if (activeTab.url.startsWith("https://")) Icons.Rounded.Lock
                                else Icons.Rounded.Search,
                                contentDescription = null,
                                tint = when {
                                    activeTab.url.contains(".onion") -> OnionViolet
                                    activeTab.url.startsWith("https://") -> EmeraldPulse
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (urlText.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.url_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = urlText,
                                    onValueChange = { urlText = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(OnionViolet),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(
                                        onGo = {
                                            focusManager.clearFocus()
                                            onOpenUrl(urlText)
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("address_bar_input")
                                )
                            }
                            if (urlText.isNotEmpty()) {
                                IconButton(
                                    onClick = { urlText = "" }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Очистить",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Bookmark button on active page or Tabs button
                    if (activeTab.url.isNotBlank()) {
                        IconButton(
                            onClick = { onToggleBookmark(activeTab.title, activeTab.url) },
                            modifier = Modifier.testTag("bookmark_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                contentDescription = if (isBookmarked) stringResource(R.string.bookmark_remove) else stringResource(R.string.bookmark_add),
                                tint = if (isBookmarked) OnionViolet else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Loading Progress Bar
                AnimatedVisibility(visible = activeTab.isLoading && activeTab.url.isNotBlank() && !shouldShowGuard) {
                    LinearProgressIndicator(
                        progress = { (activeTab.progress / 100f).coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp),
                        color = OnionViolet,
                        trackColor = Color.Transparent
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        // Main Content Area
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                activeTab.url.isBlank() -> {
                    BrowserStartPage(
                        activeBridge = activeBridge,
                        connectionState = connectionState,
                        watchdogState = watchdogState,
                        bookmarks = bookmarks,
                        securityLevel = settings.securityLevel,
                        onConnectToggle = {
                            if (connectionState is TorConnectionState.Connected || connectionState is TorConnectionState.Connecting) {
                                onDisconnectTor()
                            } else {
                                onConnectTor()
                            }
                        },
                        onSwitchBridge = onSwitchBridge,
                        onCheckNow = onCheckNow,
                        onNewIdentity = { onNewIdentity(clearWebData) },
                        onOpenUrl = onOpenUrl,
                        onOpenBridgesScreen = onOpenBridgesScreen
                    )
                }

                shouldShowGuard -> {
                    TorGuardOverlay(
                        activeBridge = activeBridge,
                        connectionState = connectionState,
                        watchdogState = watchdogState,
                        targetUrl = activeTab.url,
                        onConnect = onConnectTor,
                        onSwitchBridge = onSwitchBridge,
                        onBypassOnce = onBypassOnce,
                        onGoHome = onGoHome
                    )
                }

                else -> {
                    key(activeTab.id) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    configureWebViewSettings(this, currentSecuritySettings)
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                            if (!url.isNullOrBlank()) {
                                                onWebPageStarted(currentTabId, url)
                                            }
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            if (!url.isNullOrBlank() && view != null) {
                                                onWebPageFinished(
                                                    currentTabId,
                                                    url,
                                                    view.title,
                                                    view.canGoBack(),
                                                    view.canGoForward()
                                                )
                                            }
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?
                                        ) {
                                            if (request?.isForMainFrame == true) {
                                                val rawDesc = error?.description?.toString().orEmpty()
                                                onWebError(
                                                    currentTabId,
                                                    request.url?.toString().orEmpty(),
                                                    translateWebError(error?.errorCode ?: -1, rawDesc)
                                                )
                                            }
                                        }

                                        override fun onReceivedSslError(
                                            view: WebView?,
                                            handler: SslErrorHandler?,
                                            error: SslError?
                                        ) {
                                            // Never proceed past untrusted certificates!
                                            handler?.cancel()
                                            val sslReason = when (error?.primaryError) {
                                                SslError.SSL_DATE_INVALID, SslError.SSL_EXPIRED, SslError.SSL_NOTYETVALID ->
                                                    "Ошибка даты сертификата (проверьте дату и время на телефоне)"
                                                SslError.SSL_IDMISMATCH ->
                                                    "Сертификат не совпадает с адресом сайта (возможна подмена выходного узла)"
                                                SslError.SSL_UNTRUSTED ->
                                                    "Недоверенный сертификат (возможна фильтрация сети или плохой выходной узел)"
                                                else ->
                                                    "Ошибка защищённого соединения SSL/TLS — попробуйте сменить мост"
                                            }
                                            onWebError(currentTabId, error?.url.orEmpty(), sslReason)
                                        }

                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val scheme = request?.url?.scheme?.lowercase() ?: return true
                                            return scheme != "http" && scheme != "https"
                                        }
                                    }
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            onWebProgress(currentTabId, newProgress)
                                        }
                                    }
                                    webViewRef = this
                                }
                            },
                            update = { wv ->
                                webViewRef = wv
                            },
                            onRelease = { wv ->
                                wv.stopLoading()
                                wv.destroy()
                                if (webViewRef == wv) {
                                    webViewRef = null
                                }
                            }
                        )
                    }
                }
            }

            // Live Auto-Failover Toast Banner over top of browser viewport
            FailoverBanner(
                notice = watchdogState.lastFailover,
                onDismiss = onDismissFailover,
                modifier = Modifier.align(Alignment.TopCenter)
            )

            // Main-frame WebView error bar if any
            if (!shouldShowGuard && activeTab.errorText != null && activeTab.url.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = CoralAlert, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Ошибка загрузки: ${activeTab.errorText}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { webViewRef?.reload() }) {
                                    Text("Повторить", color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                                TextButton(onClick = onSwitchBridge) {
                                    Text("Сменить мост", color = OnionViolet)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Compact Browser Action Toolbar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val wv = webViewRef
                            if (wv != null && wv.canGoBack()) wv.goBack() else onGoHome()
                        },
                        enabled = activeTab.url.isNotBlank()
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                    IconButton(
                        onClick = { webViewRef?.goForward() },
                        enabled = activeTab.canGoForward
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = stringResource(R.string.cd_forward)
                        )
                    }
                    IconButton(
                        onClick = onGoHome,
                        modifier = Modifier.testTag("home_button")
                    ) {
                        Icon(
                            Icons.Rounded.Home,
                            contentDescription = stringResource(R.string.cd_home)
                        )
                    }
                    IconButton(
                        onClick = { onNewIdentity(clearWebData) },
                        modifier = Modifier.testTag("new_identity_button")
                    ) {
                        Icon(
                            Icons.Rounded.CleaningServices,
                            contentDescription = stringResource(R.string.new_identity),
                            tint = OnionViolet
                        )
                    }
                    IconButton(
                        onClick = { showTabsSheet = true },
                        modifier = Modifier.testTag("tabs_button")
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant),
                            color = Color.Transparent,
                            modifier = Modifier.size(22.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${tabs.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = {
                            val wv = webViewRef
                            if (activeTab.isLoading) wv?.stopLoading() else wv?.reload()
                        },
                        enabled = activeTab.url.isNotBlank()
                    ) {
                        Icon(
                            imageVector = if (activeTab.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                            contentDescription = if (activeTab.isLoading) stringResource(R.string.cd_stop) else stringResource(R.string.cd_reload)
                        )
                    }
                }
            }
        }
    }

    if (showQuickSheet) {
        QuickBridgeSheet(
            activeBridge = activeBridge,
            connectionState = connectionState,
            watchdogState = watchdogState,
            onDismiss = { showQuickSheet = false },
            onConnectToggle = {
                if (connectionState is TorConnectionState.Connected || connectionState is TorConnectionState.Connecting) {
                    onDisconnectTor()
                } else {
                    onConnectTor()
                }
            },
            onCheckNow = onCheckNow,
            onSwitchBridge = onSwitchBridge,
            onOpenBridgesScreen = onOpenBridgesScreen
        )
    }

    if (showTabsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTabsSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${stringResource(R.string.tabs_title)} (${tabs.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    FilledTonalButton(
                        onClick = {
                            onNewTab()
                            showTabsSheet = false
                        }
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.new_tab))
                    }
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        val isSelected = tab.id == activeTab.id
                        Surface(
                            onClick = {
                                onSelectTab(tab.id)
                                showTabsSheet = false
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) OnionViolet else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Language,
                                    contentDescription = null,
                                    tint = if (isSelected) OnionViolet else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tab.title.ifBlank { "Новая вкладка" },
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (tab.url.isNotBlank()) {
                                        Text(
                                            text = tab.url,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                IconButton(onClick = { onCloseTab(tab.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.cd_close_tab),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserStartPage(
    activeBridge: BridgeEntity?,
    connectionState: TorConnectionState,
    watchdogState: WatchdogUiState,
    bookmarks: List<BookmarkEntity>,
    securityLevel: SecurityLevel,
    onConnectToggle: () -> Unit,
    onSwitchBridge: () -> Unit,
    onCheckNow: () -> Unit,
    onNewIdentity: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenBridgesScreen: () -> Unit
) {
    val accent = when (connectionState) {
        is TorConnectionState.Connected -> activeBridge?.let { statusColorFor(it.parsedStatus) } ?: EmeraldPulse
        is TorConnectionState.Connecting -> AmberSignal
        is TorConnectionState.Error -> CoralAlert
        TorConnectionState.Disconnected -> OnionViolet
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Brand Header + Hero Tor Control Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    accent.copy(alpha = 0.14f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_launcher_art_1798606578317),
                                    contentDescription = stringResource(R.string.cd_logo),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                )
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "OnionPulse",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val statusText = when (connectionState) {
                                        is TorConnectionState.Connected -> "Tor активен · :${connectionState.socksPort}"
                                        is TorConnectionState.Connecting -> "${connectionState.progress}% · ${connectionState.summary}"
                                        is TorConnectionState.Error -> "Ошибка подключения"
                                        TorConnectionState.Disconnected -> "Ожидание подключения"
                                    }
                                    StatusPillBadge(text = statusText, color = accent)
                                }
                            }
                            WatchdogCountdownRing(
                                secondsRemaining = watchdogState.secondsRemaining,
                                intervalSeconds = watchdogState.intervalSeconds,
                                isEnabled = watchdogState.isEnabled,
                                isProbing = watchdogState.isProbing,
                                accentColor = accent,
                                size = 76.dp,
                                strokeWidth = 5.dp,
                                showSubtitle = false
                            )
                        }

                        if (connectionState is TorConnectionState.Connecting) {
                            LinearProgressIndicator(
                                progress = { (connectionState.progress / 100f).coerceIn(0.05f, 1f) },
                                color = AmberSignal,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(99.dp))
                            )
                        }

                        if (connectionState is TorConnectionState.Error) {
                            Text(
                                text = connectionState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = CoralAlert
                            )
                        }

                        TorCircuitStrip(activeBridge = activeBridge, connectionState = connectionState)

                        // Active Bridge Summary Row
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenBridgesScreen)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "АКТИВНЫЙ МОСТ · АВТОСМЕНА ${watchdogState.intervalSeconds}С",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = activeBridge?.name ?: "Нет моста",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = activeBridge?.let {
                                            "${it.address}:${it.port} · ${it.lastLatencyMs?.let { ms -> "$ms мс" } ?: statusLabelFor(it.parsedStatus)}"
                                        } ?: "Добавьте мост в разделе «Мосты»",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = activeBridge?.let { statusColorFor(it.parsedStatus) }
                                            ?: MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilledTonalButton(
                                    onClick = onSwitchBridge,
                                    modifier = Modifier.testTag("start_switch_bridge_button")
                                ) {
                                    Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Сменить")
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onConnectToggle,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (connectionState is TorConnectionState.Connected) CoralAlert else OnionViolet
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("connect_tor_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    when (connectionState) {
                                        is TorConnectionState.Connected -> "Отключить"
                                        is TorConnectionState.Connecting -> "Остановить"
                                        else -> "Подключить Tor"
                                    }
                                )
                            }
                            OutlinedButton(
                                onClick = onCheckNow,
                                modifier = Modifier.weight(0.9f)
                            ) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Пинг")
                            }
                        }
                    }
                }
            }
        }

        if (!watchdogState.isProxySupported) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = CoralAlert, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Ваш Android System WebView не поддерживает проксирование (PROXY_OVERRIDE). Обновите Android System WebView из Google Play.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        // Security Pill + Quick Identity
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Shield, null, tint = EmeraldPulse, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Защита", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(securityLevel.label, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                Surface(
                    onClick = onNewIdentity,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.CleaningServices, null, tint = OnionViolet, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Переключений", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${watchdogState.autoSwitchCount} авто", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }

        // Bookmarks Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Быстрые сайты",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${bookmarks.size} ссылок",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Bookmarks 2-column grid implemented with chunked rows inside LazyColumn
        items(bookmarks.chunked(2)) { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { bm ->
                    val isOnion = bm.url.contains(".onion")
                    Surface(
                        onClick = { onOpenUrl(bm.url) },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (isOnion) OnionViolet.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bookmark_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isOnion) OnionViolet.copy(alpha = 0.16f)
                                        else EmeraldPulse.copy(alpha = 0.12f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isOnion) Icons.Rounded.Security else Icons.Rounded.Language,
                                    contentDescription = null,
                                    tint = if (isOnion) OnionViolet else EmeraldPulse,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bm.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = bm.url.removePrefix("https://").removePrefix("http://").take(22),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TorGuardOverlay(
    activeBridge: BridgeEntity?,
    connectionState: TorConnectionState,
    watchdogState: WatchdogUiState,
    targetUrl: String,
    onConnect: () -> Unit,
    onSwitchBridge: () -> Unit,
    onBypassOnce: () -> Unit,
    onGoHome: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        WatchdogCountdownRing(
            secondsRemaining = watchdogState.secondsRemaining,
            intervalSeconds = watchdogState.intervalSeconds,
            isEnabled = watchdogState.isEnabled,
            isProbing = watchdogState.isProbing,
            accentColor = when (connectionState) {
                is TorConnectionState.Connecting -> AmberSignal
                is TorConnectionState.Error -> CoralAlert
                else -> OnionViolet
            },
            size = 124.dp,
            strokeWidth = 7.dp
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.tor_guard_title),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.tor_guard_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(
                text = targetUrl,
                style = MaterialTheme.typography.labelSmall,
                color = OnionViolet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        if (connectionState is TorConnectionState.Connecting) {
            Text(
                text = "${connectionState.progress}% · ${connectionState.summary}",
                style = MaterialTheme.typography.bodySmall,
                color = AmberSignal
            )
        } else if (connectionState is TorConnectionState.Error) {
            Text(
                text = connectionState.message,
                style = MaterialTheme.typography.bodySmall,
                color = CoralAlert,
                textAlign = TextAlign.Center
            )
        } else {
            Text(
                text = "Активный мост: ${activeBridge?.name ?: "—"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(22.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onConnect,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.connect_now))
            }
            FilledTonalButton(
                onClick = onSwitchBridge,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.switch_bridge_now))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextButton(onClick = onGoHome) {
                Text("На главную")
            }
            TextButton(onClick = onBypassOnce) {
                Text(
                    stringResource(R.string.load_anyway),
                    color = AmberSignal
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureWebViewSettings(webView: WebView, settings: AppSettings) {
    webView.settings.apply {
        javaScriptEnabled = settings.securityLevel.jsEnabled
        domStorageEnabled = settings.securityLevel != SecurityLevel.SAFEST
        allowFileAccess = false
        allowContentAccess = false
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        builtInZoomControls = true
        displayZoomControls = false
        useWideViewPort = settings.desktopMode
        loadWithOverviewMode = true
        if (settings.desktopMode) {
            userAgentString = "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"
        }
    }
    CookieManager.getInstance().setAcceptThirdPartyCookies(
        webView,
        settings.securityLevel == SecurityLevel.STANDARD
    )
}

private fun translateWebError(code: Int, rawDescription: String): String {
    val lower = rawDescription.lowercase()
    return when {
        "proxy" in lower || code == WebViewClient.ERROR_PROXY_AUTHENTICATION ->
            "Прокси Tor ещё не готов или недоступен ($rawDescription)"
        "ssl" in lower || "cert" in lower || code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ->
            "Ошибка SSL/TLS — попробуйте сменить мост или проверить время на телефоне"
        "name_not_resolved" in lower || code == WebViewClient.ERROR_HOST_LOOKUP ->
            "Не удалось определить адрес через Tor ($rawDescription)"
        "timed_out" in lower || code == WebViewClient.ERROR_TIMEOUT ->
            "Тайм-аут соединения через мост — переключите мост"
        "connection_refused" in lower || "connection_reset" in lower || "connection_closed" in lower || code == WebViewClient.ERROR_CONNECT ->
            "Соединение сброшено мостом или провайдером ($rawDescription)"
        rawDescription.isNotBlank() -> rawDescription
        else -> "Ошибка сети ($code)"
    }
}
