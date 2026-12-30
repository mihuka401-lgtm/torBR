package com.example.ui.screens

import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AppSettings
import com.example.data.model.SecurityLevel
import com.example.data.model.TorEngineMode
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnionViolet
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onAutoSwitchChange: (Boolean) -> Unit,
    onIntervalChange: (Int) -> Unit,
    onLatencyThresholdChange: (Int) -> Unit,
    onProbeTimeoutChange: (Int) -> Unit,
    onSwitchOnPageErrorChange: (Boolean) -> Unit,
    onBlockWithoutTorChange: (Boolean) -> Unit,
    onEngineModeChange: (TorEngineMode) -> Unit,
    onSaveExternalProxy: (String, Int, Int) -> Unit,
    onSecurityLevelChange: (SecurityLevel) -> Unit,
    onDesktopModeChange: (Boolean) -> Unit,
    onClearOnExitChange: (Boolean) -> Unit,
    onBrowserDataCleared: () -> Unit,
    modifier: Modifier = Modifier
) {
    var socksHost by remember(settings.externalSocksHost) { mutableStateOf(settings.externalSocksHost) }
    var socksPort by remember(settings.externalSocksPort) { mutableStateOf(settings.externalSocksPort.toString()) }
    var controlPort by remember(settings.externalControlPort) { mutableStateOf(settings.externalControlPort.toString()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineLarge
                )
                Text(
                    text = "Параметры автопереключения, Tor и приватности",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Watchdog Section
        item {
            SettingsCard(title = stringResource(R.string.section_watchdog)) {
                SwitchRow(
                    title = "Автопереключение мостов",
                    subtitle = "Автоматически менять мост при плохом пинге или сбое",
                    checked = settings.autoSwitchEnabled,
                    onCheckedChange = onAutoSwitchChange,
                    testTag = "settings_auto_switch"
                )
                SliderRow(
                    title = "Интервал проверки",
                    valueLabel = "${settings.checkIntervalSeconds} сек",
                    value = settings.checkIntervalSeconds.toFloat(),
                    valueRange = 5f..30f,
                    steps = 24,
                    onValueChange = { onIntervalChange(it.roundToInt()) }
                )
                SliderRow(
                    title = "Порог плохого пинга",
                    valueLabel = "${settings.latencyThresholdMs} мс",
                    value = settings.latencyThresholdMs.toFloat(),
                    valueRange = 400f..3000f,
                    steps = 12,
                    onValueChange = { onLatencyThresholdChange((it / 100f).roundToInt() * 100) }
                )
                SliderRow(
                    title = "Тайм-аут проверки",
                    valueLabel = "${settings.probeTimeoutMs} мс",
                    value = settings.probeTimeoutMs.toFloat(),
                    valueRange = 1000f..5000f,
                    steps = 7,
                    onValueChange = { onProbeTimeoutChange((it / 500f).roundToInt() * 500) }
                )
                SwitchRow(
                    title = "Переключать при ошибке сайта",
                    subtitle = "Если страница не загрузилась — перейти к другому мосту",
                    checked = settings.switchOnPageError,
                    onCheckedChange = onSwitchOnPageErrorChange
                )
            }
        }

        // Tor Engine Section
        item {
            SettingsCard(title = stringResource(R.string.section_tor)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    TorEngineMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index, TorEngineMode.entries.size),
                            selected = settings.engineMode == mode,
                            onClick = { onEngineModeChange(mode) },
                            label = {
                                Text(
                                    text = if (mode == TorEngineMode.EMBEDDED) "Встроенный" else "Orbot / SOCKS",
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }

                if (settings.engineMode == TorEngineMode.EXTERNAL_PROXY) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = socksHost,
                        onValueChange = { socksHost = it },
                        label = { Text("SOCKS5 Хост") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = socksPort,
                            onValueChange = { socksPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("SOCKS5 Порт") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = controlPort,
                            onValueChange = { controlPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("Control Порт") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            onSaveExternalProxy(
                                socksHost,
                                socksPort.toIntOrNull() ?: 9050,
                                controlPort.toIntOrNull() ?: 9051
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Сохранить адрес прокси")
                    }
                }

                SwitchRow(
                    title = "Блокировать трафик без Tor",
                    subtitle = "Запрещать загрузку страниц, пока туннель Tor не готов",
                    checked = settings.blockWithoutTor,
                    onCheckedChange = onBlockWithoutTorChange
                )
            }
        }

        // Browser Privacy Section
        item {
            SettingsCard(title = stringResource(R.string.section_privacy)) {
                Text(
                    text = "Уровень безопасности",
                    style = MaterialTheme.typography.titleMedium
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SecurityLevel.entries.forEach { level ->
                        Surface(
                            onClick = { onSecurityLevelChange(level) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (settings.securityLevel == level) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                            border = BorderStroke(
                                1.dp,
                                if (settings.securityLevel == level) OnionViolet
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = settings.securityLevel == level,
                                    onClick = { onSecurityLevelChange(level) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(level.label, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        level.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                SwitchRow(
                    title = "Режим «Компьютер»",
                    subtitle = "Использовать desktop User-Agent",
                    checked = settings.desktopMode,
                    onCheckedChange = onDesktopModeChange
                )
                SwitchRow(
                    title = "Очищать при закрытии",
                    subtitle = "Автоматически удалять cookies и хранилище сайтов",
                    checked = settings.clearOnExit,
                    onCheckedChange = onClearOnExitChange
                )
                OutlinedButton(
                    onClick = {
                        CookieManager.getInstance().removeAllCookies(null)
                        CookieManager.getInstance().flush()
                        WebStorage.getInstance().deleteAllData()
                        onBrowserDataCleared()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.CleaningServices, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.clear_browser_data))
                }
            }
        }

        // Info Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = OnionViolet,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.section_about),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Встроенный клиент Tor поддерживает прямые Vanilla-мосты без внешних библиотек. Для обфусцированных мостов obfs4/webtunnel/snowflake можно подключить Orbot в режиме «Внешний прокси».",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = OnionViolet
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps
        )
    }
}
