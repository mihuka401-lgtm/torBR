package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BridgeEntity
import com.example.data.model.BridgeHealthStatus
import com.example.data.model.FailoverNotice
import com.example.data.model.LatencySample
import com.example.data.model.TorConnectionState
import com.example.tor.WatchdogUiState
import com.example.ui.theme.AmberSignal
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnionViolet

@Composable
fun statusColorFor(status: BridgeHealthStatus): Color = when (status) {
    BridgeHealthStatus.HEALTHY -> EmeraldPulse
    BridgeHealthStatus.SLOW -> AmberSignal
    BridgeHealthStatus.FAILED -> CoralAlert
    BridgeHealthStatus.CHECKING -> OnionViolet
    BridgeHealthStatus.UNKNOWN -> Color(0xFF7A869E)
}

@Composable
fun statusLabelFor(status: BridgeHealthStatus): String = when (status) {
    BridgeHealthStatus.HEALTHY -> "Исправен"
    BridgeHealthStatus.SLOW -> "Медленный"
    BridgeHealthStatus.FAILED -> "Ошибка"
    BridgeHealthStatus.CHECKING -> "Проверка…"
    BridgeHealthStatus.UNKNOWN -> "Ожидание"
}

@Composable
fun WatchdogCountdownRing(
    secondsRemaining: Int,
    intervalSeconds: Int,
    isEnabled: Boolean,
    isProbing: Boolean,
    accentColor: Color,
    size: Dp = 112.dp,
    strokeWidth: Dp = 7.dp,
    showSubtitle: Boolean = true,
    modifier: Modifier = Modifier
) {
    val safeInterval = intervalSeconds.coerceAtLeast(1)
    val rawProgress = if (!isEnabled) 0f else if (isProbing) 1f else (secondsRemaining.toFloat() / safeInterval.toFloat())
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "countdown_arc"
    )
    val trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val activeColor = if (isEnabled) accentColor else MaterialTheme.colorScheme.onSurfaceVariant

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(activeColor.copy(alpha = 0.55f), activeColor, activeColor)
                ),
                startAngle = -90f,
                sweepAngle = animatedProgress * 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when {
                    !isEnabled -> "II"
                    isProbing -> "•••"
                    else -> "${secondsRemaining}с"
                },
                style = if (size >= 80.dp) {
                    MaterialTheme.typography.headlineMedium
                } else {
                    MaterialTheme.typography.labelMedium
                },
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (showSubtitle && size >= 80.dp) {
                Text(
                    text = if (isProbing) "проверка" else if (isEnabled) "до проверки" else "на паузе",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun LatencySparkline(
    samples: List<LatencySample>,
    thresholdMs: Int,
    modifier: Modifier = Modifier
) {
    val lineColor = OnionViolet
    val goodColor = EmeraldPulse
    val badColor = CoralAlert
    val thresholdColor = AmberSignal.copy(alpha = 0.65f)
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        if (samples.isEmpty()) {
            Text(
                text = "Ожидание первых замеров задержки (интервал 10 с)…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val maxVal = maxOf(thresholdMs * 1.25f, samples.maxOf { it.latencyMs }.toFloat(), 600f)

                // Grid lines
                drawLine(gridColor, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1f)
                drawLine(gridColor, Offset(0f, h), Offset(w, h), strokeWidth = 1f)

                // Dashed threshold line
                val thresholdY = h - (thresholdMs / maxVal).coerceIn(0.05f, 0.95f) * h
                drawLine(
                    color = thresholdColor,
                    start = Offset(0f, thresholdY),
                    end = Offset(w, thresholdY),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )

                val stepX = if (samples.size <= 1) w else w / (samples.size - 1).coerceAtLeast(1)
                val path = Path()
                val fillPath = Path()

                samples.forEachIndexed { idx, sample ->
                    val x = if (samples.size == 1) w / 2f else idx * stepX
                    val y = h - (sample.latencyMs / maxVal).coerceIn(0.04f, 0.96f) * h
                    if (idx == 0) {
                        path.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        path.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    if (idx == samples.lastIndex) {
                        fillPath.lineTo(x, h)
                        fillPath.close()
                    }
                }

                if (samples.size > 1) {
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(lineColor.copy(alpha = 0.28f), Color.Transparent)
                        )
                    )
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(width = 4f, cap = StrokeCap.Round)
                    )
                }

                samples.forEachIndexed { idx, sample ->
                    val x = if (samples.size == 1) w / 2f else idx * stepX
                    val y = h - (sample.latencyMs / maxVal).coerceIn(0.04f, 0.96f) * h
                    drawCircle(
                        color = if (sample.isBad) badColor else goodColor,
                        radius = 5.5f,
                        center = Offset(x, y)
                    )
                }
            }
            Text(
                text = "порог ${thresholdMs} мс",
                style = MaterialTheme.typography.labelSmall,
                color = AmberSignal,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
    }
}

@Composable
fun TorCircuitStrip(
    activeBridge: BridgeEntity?,
    connectionState: TorConnectionState,
    modifier: Modifier = Modifier
) {
    val active = connectionState is TorConnectionState.Connected
    val connecting = connectionState is TorConnectionState.Connecting
    val dotColor = when {
        active -> EmeraldPulse
        connecting -> AmberSignal
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    val nodes = listOf(
        "Вы",
        activeBridge?.countryCode ?: "Мост",
        "Guard",
        "Exit"
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        nodes.forEachIndexed { index, label ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            if (index == 1) OnionViolet.copy(alpha = 0.22f)
                            else dotColor.copy(alpha = 0.14f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (index == 1) OnionViolet else dotColor)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (index == 1) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (index < nodes.lastIndex) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(2.dp)
                        .padding(horizontal = 4.dp)
                        .background(dotColor.copy(alpha = if (active) 0.55f else 0.22f))
                )
            }
        }
    }
}

@Composable
fun FailoverBanner(
    notice: FailoverNotice?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = notice != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        if (notice != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, OnionViolet.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        tint = OnionViolet,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Мост переключён → ${notice.toBridge}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${notice.fromBridge} · ${notice.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Закрыть",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatusPillBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(99.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickBridgeSheet(
    activeBridge: BridgeEntity?,
    connectionState: TorConnectionState,
    watchdogState: WatchdogUiState,
    onDismiss: () -> Unit,
    onConnectToggle: () -> Unit,
    onCheckNow: () -> Unit,
    onSwitchBridge: () -> Unit,
    onOpenBridgesScreen: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeBridge?.name ?: "Мост не выбран",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = activeBridge?.let { "${it.address}:${it.port} · ${it.parsedType.label}" } ?: "—",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                WatchdogCountdownRing(
                    secondsRemaining = watchdogState.secondsRemaining,
                    intervalSeconds = watchdogState.intervalSeconds,
                    isEnabled = watchdogState.isEnabled,
                    isProbing = watchdogState.isProbing,
                    accentColor = activeBridge?.let { statusColorFor(it.parsedStatus) } ?: OnionViolet,
                    size = 64.dp,
                    strokeWidth = 5.dp,
                    showSubtitle = false
                )
            }

            TorCircuitStrip(activeBridge = activeBridge, connectionState = connectionState)

            if (connectionState is TorConnectionState.Error) {
                Surface(
                    color = CoralAlert.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = CoralAlert, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = connectionState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = CoralAlert
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onConnectToggle,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_connect_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (connectionState is TorConnectionState.Connected) CoralAlert else OnionViolet
                    )
                ) {
                    Icon(
                        imageVector = if (connectionState is TorConnectionState.Connected) Icons.Rounded.PowerSettingsNew else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when (connectionState) {
                            is TorConnectionState.Connected -> "Отключить"
                            is TorConnectionState.Connecting -> "Стоп"
                            else -> "Подключить"
                        }
                    )
                }
                FilledTonalButton(
                    onClick = onSwitchBridge,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_switch_bridge_button")
                ) {
                    Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Сменить")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCheckNow,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Проверить")
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenBridgesScreen()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Shield, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Все мосты")
                }
            }
        }
    }
}

@Composable
fun AddBridgeDialog(
    onDismiss: () -> Unit,
    onAdd: (rawLine: String, name: String, countryCode: String, onError: (String) -> Unit) -> Unit
) {
    var line by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Добавить мост Tor") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Вставьте IP:ПОРТ или строку Bridge obfs4 / webtunnel / vanilla из bridges.torproject.org.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = line,
                    onValueChange = {
                        line = it
                        error = null
                    },
                    label = { Text("Строка моста или IP:ПОРТ") },
                    placeholder = { Text("45.66.35.11:443 или obfs4 …") },
                    minLines = 2,
                    maxLines = 4,
                    isError = error != null,
                    supportingText = error?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_bridge_line_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Название") },
                        singleLine = true,
                        modifier = Modifier.weight(1.7f)
                    )
                    OutlinedTextField(
                        value = country,
                        onValueChange = { country = it.take(2).uppercase() },
                        label = { Text("Код") },
                        placeholder = { Text("DE") },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onAdd(line, name, country) { msg -> error = msg }
                },
                modifier = Modifier.testTag("confirm_add_bridge_button")
            ) {
                Text("Добавить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}
