package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ConnectionStatus
import com.example.data.model.ReceiverProfile
import com.example.data.model.ReceiverProtocol
import com.example.hardware.StreamPlaybackStatus
import com.example.hardware.StreamPlayerState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightCanvas
import com.example.ui.theme.MidnightCard
import com.example.ui.theme.MidnightCardElevated
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ReceiverTopBar(
    connectionStatus: ConnectionStatus,
    playerState: StreamPlayerState,
    onOpenQuickConnect: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotColor by animateColorAsState(
        targetValue = when (connectionStatus) {
            is ConnectionStatus.Connected -> SignalEmerald
            is ConnectionStatus.Connecting -> SignalAmber
            is ConnectionStatus.Error -> SignalCrimson
            ConnectionStatus.Disconnected -> TextMuted
        },
        label = "status_dot"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MidnightSurface,
        tonalElevation = 2.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(SignalCyan.copy(alpha = 0.22f), SignalEmerald.copy(alpha = 0.16f))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SatelliteAlt,
                            contentDescription = "SatLink",
                            tint = SignalCyan,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "SatLink",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        if (playerState.status == StreamPlaybackStatus.PLAYING ||
                            playerState.status == StreamPlaybackStatus.BUFFERING
                        ) {
                            Text(
                                text = "در حال پخش: ${playerState.currentTitle}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = "کنترل و سیگنال‌متر رسیور",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }

                // Connection Status Pill
                Surface(
                    modifier = Modifier
                        .testTag("connection_status_pill")
                        .clip(RoundedCornerShape(50))
                        .clickable { onOpenQuickConnect() },
                    shape = RoundedCornerShape(50),
                    color = MidnightCard,
                    border = BorderStroke(1.dp, dotColor.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (connectionStatus is ConnectionStatus.Connecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 2.dp,
                                color = SignalAmber
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }

                        val statusText = when (connectionStatus) {
                            is ConnectionStatus.Connected ->
                                "${connectionStatus.receiver.name} (${connectionStatus.pingMs}ms)"
                            is ConnectionStatus.Connecting -> "در حال اتصال…"
                            is ConnectionStatus.Error -> "خطای اتصال"
                            ConnectionStatus.Disconnected -> "اتصال به رسیور"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (connectionStatus is ConnectionStatus.Connected) {
                            Icon(
                                imageVector = Icons.Default.LinkOff,
                                contentDescription = "قطع اتصال",
                                tint = TextSecondary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onDisconnect() }
                            )
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MidnightBorder)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddEditReceiverDialog(
    initialIp: String = "",
    initialPort: Int = 20000,
    initialProtocol: ReceiverProtocol = ReceiverProtocol.AUTO_DETECT,
    onDismiss: () -> Unit,
    onSaveAndConnect: (
        name: String,
        ip: String,
        controlPort: Int,
        streamPort: Int,
        protocol: ReceiverProtocol,
        streamUrlOverride: String
    ) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var ipAddress by remember { mutableStateOf(initialIp.ifBlank { "192.168.1." }) }
    var selectedProtocol by remember { mutableStateOf(initialProtocol) }
    var controlPortText by remember { mutableStateOf(initialPort.toString()) }
    var streamPortText by remember { mutableStateOf(initialProtocol.defaultStreamPort.toString()) }
    var streamUrlOverride by remember { mutableStateOf("") }
    var ipError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightCard,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Router, contentDescription = null, tint = SignalCyan)
                Text("اتصال به رسیور جدید", style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "پروتکل رسیور را انتخاب کنید:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ReceiverProtocol.entries.forEach { proto ->
                        FilterChip(
                            selected = selectedProtocol == proto,
                            onClick = {
                                selectedProtocol = proto
                                controlPortText = proto.defaultPort.toString()
                                streamPortText = proto.defaultStreamPort.toString()
                            },
                            label = {
                                Text(
                                    text = when (proto) {
                                        ReceiverProtocol.AUTO_DETECT -> "همه رسیورها (خودکار)"
                                        ReceiverProtocol.GMSCREEN_TCP -> "G-MScreen"
                                        ReceiverProtocol.ENIGMA2_OPENWEBIF -> "Enigma2"
                                        ReceiverProtocol.DIRECT_STREAM -> "پخش مستقیم"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SignalCyan.copy(alpha = 0.2f),
                                selectedLabelColor = SignalCyan
                            )
                        )
                    }
                }

                Text(
                    text = selectedProtocol.descriptionFa,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalCyan.copy(alpha = 0.85f)
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("نام رسیور (اختیاری)") },
                    placeholder = { Text("مثلاً استارمکس پذیرایی") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("receiver_name_input")
                )

                if (selectedProtocol != ReceiverProtocol.DIRECT_STREAM) {
                    OutlinedTextField(
                        value = ipAddress,
                        onValueChange = {
                            ipAddress = it
                            ipError = null
                        },
                        label = { Text("آدرس IP رسیور") },
                        placeholder = { Text("192.168.1.50") },
                        isError = ipError != null,
                        supportingText = ipError?.let { msg -> { Text(msg, color = SignalCrimson) } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("receiver_ip_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = controlPortText,
                            onValueChange = { controlPortText = it.filter(Char::isDigit) },
                            label = { Text("پورت کنترل") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = streamPortText,
                            onValueChange = { streamPortText = it.filter(Char::isDigit) },
                            label = { Text("پورت پخش") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedTextField(
                    value = streamUrlOverride,
                    onValueChange = { streamUrlOverride = it },
                    label = {
                        Text(
                            if (selectedProtocol == ReceiverProtocol.DIRECT_STREAM)
                                "آدرس استریم یا لیست M3U"
                            else "لینک استریم سفارشی (اختیاری)"
                        )
                    },
                    placeholder = { Text("rtsp://192.168.1.50:554/stream یا .m3u") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("receiver_stream_url_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanIp = ipAddress.trim()
                    if (selectedProtocol != ReceiverProtocol.DIRECT_STREAM && cleanIp.isBlank()) {
                        ipError = "آدرس IP را وارد کنید"
                        return@Button
                    }
                    if (selectedProtocol == ReceiverProtocol.DIRECT_STREAM && streamUrlOverride.isBlank()) {
                        ipError = "آدرس استریم را وارد کنید"
                        return@Button
                    }
                    val ctrlPort = controlPortText.toIntOrNull() ?: selectedProtocol.defaultPort
                    val strmPort = streamPortText.toIntOrNull() ?: selectedProtocol.defaultStreamPort
                    onSaveAndConnect(
                        name,
                        if (cleanIp.isBlank()) "stream-host" else cleanIp,
                        ctrlPort,
                        strmPort,
                        selectedProtocol,
                        streamUrlOverride
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalCyan,
                    contentColor = MidnightCanvas
                ),
                modifier = Modifier.testTag("confirm_add_receiver_button")
            ) {
                Text("ذخیره و اتصال", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف", color = TextSecondary)
            }
        }
    )
}

@Composable
fun QuickConnectModal(
    savedReceivers: List<ReceiverProfile>,
    connectionStatus: ConnectionStatus,
    onDismiss: () -> Unit,
    onConnectSaved: (ReceiverProfile) -> Unit,
    onOpenAddNew: () -> Unit,
    onGoToScanner: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightCard,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("انتخاب رسیور", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "بستن", tint = TextSecondary)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (connectionStatus is ConnectionStatus.Error) {
                    Surface(
                        color = SignalCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = connectionStatus.messageFa,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SignalCrimson,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (savedReceivers.isEmpty()) {
                    Text(
                        text = "هنوز رسیوری ذخیره نشده است. می‌توانید رسیورهای هم‌شبکه را اسکن کنید یا IP را دستی وارد نمایید.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                } else {
                    savedReceivers.forEach { rec ->
                        val isActive = (connectionStatus as? ConnectionStatus.Connected)?.receiver?.id == rec.id
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onConnectSaved(rec)
                                    onDismiss()
                                },
                            color = if (isActive) MidnightCardElevated else MidnightSurface,
                            border = BorderStroke(
                                1.dp,
                                if (isActive) SignalEmerald else MidnightBorder
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rec.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "${rec.ipAddress}:${rec.controlPort}",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = SignalCyan
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.CastConnected,
                                    contentDescription = null,
                                    tint = if (isActive) SignalEmerald else TextSecondary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onGoToScanner()
                        },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Default.Sensors, contentDescription = null, tint = SignalCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("اسکن وای‌فای", color = SignalCyan)
                    }
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenAddNew()
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalCyan,
                            contentColor = MidnightCanvas
                        )
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("افزودن IP", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {}
    )
}
