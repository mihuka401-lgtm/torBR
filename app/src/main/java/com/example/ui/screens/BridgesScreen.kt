package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AppSettings
import com.example.data.model.BridgeEntity
import com.example.data.model.BridgeHealthStatus
import com.example.tor.WatchdogUiState
import com.example.ui.components.AddBridgeDialog
import com.example.ui.components.LatencySparkline
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.WatchdogCountdownRing
import com.example.ui.components.statusColorFor
import com.example.ui.components.statusLabelFor
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnionViolet

private enum class BridgeFilter(val label: String) {
    ALL("Все"),
    HEALTHY("Исправные"),
    SLOW("Медленные"),
    FAILED("Ошибки"),
    CUSTOM("Мои")
}

@Composable
fun BridgesScreen(
    bridges: List<BridgeEntity>,
    watchdogState: WatchdogUiState,
    settings: AppSettings,
    onToggleAutoSwitch: (Boolean) -> Unit,
    onCheckNow: () -> Unit,
    onSwitchNext: () -> Unit,
    onSelectBridge: (Long) -> Unit,
    onProbeBridge: (Long) -> Unit,
    onDeleteBridge: (BridgeEntity) -> Unit,
    onAddBridge: (rawLine: String, name: String, countryCode: String, onError: (String) -> Unit, onSuccess: () -> Unit) -> Unit,
    onOpenBridgeDbInBrowser: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(BridgeFilter.ALL) }
    var showAddDialog by remember { mutableStateOf(false) }

    val activeBridge = bridges.firstOrNull { it.isActive }
    val filtered = remember(bridges, selectedFilter) {
        when (selectedFilter) {
            BridgeFilter.ALL -> bridges
            BridgeFilter.HEALTHY -> bridges.filter { it.parsedStatus == BridgeHealthStatus.HEALTHY }
            BridgeFilter.SLOW -> bridges.filter { it.parsedStatus == BridgeHealthStatus.SLOW }
            BridgeFilter.FAILED -> bridges.filter { it.parsedStatus == BridgeHealthStatus.FAILED }
            BridgeFilter.CUSTOM -> bridges.filter { it.isCustom }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Page Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.watchdog_title),
                            style = MaterialTheme.typography.headlineLarge
                        )
                        Text(
                            text = if (watchdogState.isEnabled) {
                                "Проверка каждые ${watchdogState.intervalSeconds} с · порог ${settings.latencyThresholdMs} мс"
                            } else {
                                stringResource(R.string.watchdog_paused)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = watchdogState.isEnabled,
                        onCheckedChange = onToggleAutoSwitch,
                        modifier = Modifier.testTag("watchdog_toggle_switch")
                    )
                }
            }

            // Hero Radar Card with 10s Ring + Sparkline
            item {
                val accent = activeBridge?.let { statusColorFor(it.parsedStatus) } ?: OnionViolet
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            WatchdogCountdownRing(
                                secondsRemaining = watchdogState.secondsRemaining,
                                intervalSeconds = watchdogState.intervalSeconds,
                                isEnabled = watchdogState.isEnabled,
                                isProbing = watchdogState.isProbing,
                                accentColor = accent,
                                size = 104.dp,
                                strokeWidth = 7.dp
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = activeBridge?.name ?: "Мост не выбран",
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = activeBridge?.let { "${it.address}:${it.port}" } ?: "—",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    MetricMini(
                                        label = "Пинг",
                                        value = activeBridge?.lastLatencyMs?.let { "${it} мс" } ?: "—"
                                    )
                                    MetricMini(
                                        label = "Успех",
                                        value = activeBridge?.let {
                                            if (it.successCount + it.failCount == 0) "—" else "${it.successRatePercent}%"
                                        } ?: "—"
                                    )
                                    MetricMini(
                                        label = "Смен",
                                        value = "${watchdogState.autoSwitchCount}"
                                    )
                                }
                            }
                        }

                        LatencySparkline(
                            samples = watchdogState.latencyHistory,
                            thresholdMs = settings.latencyThresholdMs
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onCheckNow,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("check_bridge_now_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.check_now))
                            }
                            FilledTonalButton(
                                onClick = onSwitchNext,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("next_bridge_button")
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.next_bridge))
                            }
                        }
                    }
                }
            }

            // BridgeDB Helper Button
            item {
                OutlinedButton(
                    onClick = onOpenBridgeDbInBrowser,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.OpenInBrowser, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.get_bridges_official))
                }
            }

            // Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(BridgeFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.label) }
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "В этой категории нет мостов",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Нажмите «+» чтобы добавить свой мост obfs4 или vanilla.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { bridge ->
                    BridgeRowCard(
                        bridge = bridge,
                        onSelect = { onSelectBridge(bridge.id) },
                        onProbe = { onProbeBridge(bridge.id) },
                        onDelete = { onDeleteBridge(bridge) }
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            containerColor = OnionViolet,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_bridge_fab")
        ) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.add_bridge))
        }
    }

    if (showAddDialog) {
        AddBridgeDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { rawLine, name, country, onError ->
                onAddBridge(
                    rawLine,
                    name,
                    country,
                    onError
                ) {
                    showAddDialog = false
                }
            }
        )
    }
}

@Composable
private fun MetricMini(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun BridgeRowCard(
    bridge: BridgeEntity,
    onSelect: () -> Unit,
    onProbe: () -> Unit,
    onDelete: () -> Unit
) {
    val statusColor = statusColorFor(bridge.parsedStatus)
    val inCooldown = bridge.cooldownUntil > System.currentTimeMillis()

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(16.dp),
        color = if (bridge.isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (bridge.isActive) 1.5.dp else 1.dp,
            color = if (bridge.isActive) OnionViolet else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bridge_item_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (bridge.isActive) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = stringResource(R.string.cd_pin_bridge),
                tint = if (bridge.isActive) EmeraldPulse else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = bridge.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    StatusPillBadge(
                        text = bridge.lastLatencyMs?.let { "$it мс" } ?: statusLabelFor(bridge.parsedStatus),
                        color = statusColor
                    )
                }
                Text(
                    text = "${bridge.address}:${bridge.port} · ${bridge.parsedType.label}" +
                        if (bridge.isCustom) " · свой" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (bridge.lastError != null) {
                    Text(
                        text = bridge.lastError + if (inCooldown) " (пауза)" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onProbe) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.check_now),
                    modifier = Modifier.size(20.dp)
                )
            }
            if (bridge.isCustom) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete_bridge),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
