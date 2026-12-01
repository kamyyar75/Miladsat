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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.data.local.AppSettings
import com.example.data.model.BufferProfile
import com.example.data.model.ConnectionStatus
import com.example.data.model.CurrentChannelInfo
import com.example.data.model.ReceiverProfile
import com.example.data.model.ReceiverProtocol
import com.example.hardware.StreamPlaybackStatus
import com.example.hardware.StreamPlayerState
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.BroadcastAmber
import com.example.ui.theme.BroadcastEmerald
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateCardElevated
import com.example.ui.theme.TelemetrySky
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ReceiverTopBar(
    connectionStatus: ConnectionStatus,
    playerState: StreamPlayerState,
    currentReceiverChannel: CurrentChannelInfo? = null,
    onOpenQuickConnect: () -> Unit,
    onOpenSettings: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotColor by animateColorAsState(
        targetValue = when (connectionStatus) {
            is ConnectionStatus.Connected -> BroadcastEmerald
            is ConnectionStatus.Connecting -> BroadcastAmber
            is ConnectionStatus.Error -> AlertCoral
            ConnectionStatus.Disconnected -> TextMuted
        },
        label = "dishpro_status_dot"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ObsidianSurface,
        tonalElevation = 0.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Branded DishPro Crest + Dynamic Subtitle
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        BroadcastEmerald.copy(alpha = 0.22f),
                                        TelemetrySky.copy(alpha = 0.14f)
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SatelliteAlt,
                            contentDescription = "DishPro",
                            tint = BroadcastEmerald,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DishPro",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        val subtitleText = when {
                            playerState.status == StreamPlaybackStatus.PLAYING ||
                                playerState.status == StreamPlaybackStatus.BUFFERING ->
                                "پخش زنده: ${playerState.currentTitle}"
                            connectionStatus is ConnectionStatus.Connected &&
                                !currentReceiverChannel?.name.isNullOrBlank() ->
                                "روی تلویزیون: ${currentReceiverChannel?.name}"
                            connectionStatus is ConnectionStatus.Connected ->
                                "${connectionStatus.modelInfo.ifBlank { "G-MScreen" }} • آماده"
                            else -> "کنترل و پخش زنده GX / ALi"
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (playerState.status == StreamPlaybackStatus.PLAYING) BroadcastEmerald else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Connection Status Pill
                Surface(
                    modifier = Modifier
                        .testTag("connection_status_pill")
                        .clip(RoundedCornerShape(50))
                        .clickable { onOpenQuickConnect() },
                    shape = RoundedCornerShape(50),
                    color = SlateCard,
                    border = BorderStroke(1.dp, dotColor.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (connectionStatus is ConnectionStatus.Connecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 2.dp,
                                color = BroadcastAmber
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }

                        val statusText = when (connectionStatus) {
                            is ConnectionStatus.Connected ->
                                "${connectionStatus.receiver.name} (${connectionStatus.pingMs}ms)"
                            is ConnectionStatus.Connecting -> "در حال اتصال…"
                            is ConnectionStatus.Error -> "خطا"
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

                // Settings & Diagnostics Modal Trigger
                Surface(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpenSettings() }
                        .testTag("open_settings_sheet_button"),
                    shape = RoundedCornerShape(12.dp),
                    color = SlateCard,
                    border = BorderStroke(1.dp, SlateBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "تنظیمات و عیب‌یابی",
                            tint = BroadcastEmerald,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(SlateBorder)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsAndDiagnosticsSheet(
    settings: AppSettings,
    diagnosticNote: String,
    isRunningDiagnostics: Boolean,
    onDismiss: () -> Unit,
    onBufferProfileChange: (BufferProfile) -> Unit,
    onAutoReconnectChange: (Boolean) -> Unit,
    onWifiLockChange: (Boolean) -> Unit,
    onPollIntervalChange: (Long) -> Unit,
    onRunDiagnostics: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SlateCard,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "تنظیمات استریم و عیب‌یابی DishPro",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "بستن", tint = TextSecondary)
                }
            }

            // Streaming Buffer Profile
            Surface(
                color = ObsidianSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, SlateBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Speed, contentDescription = null, tint = BroadcastEmerald)
                        Text("موتور بافر و ضد قطع و وصلی", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BufferProfile.entries.forEach { profile ->
                            FilterChip(
                                selected = settings.bufferProfile == profile,
                                onClick = { onBufferProfileChange(profile) },
                                label = { Text(profile.titleFa) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = BroadcastEmerald.copy(alpha = 0.2f),
                                    selectedLabelColor = BroadcastEmerald
                                )
                            )
                        }
                    }

                    DishProToggleRow(
                        title = "اتصال مجدد و تست خودکار پورت استریم",
                        checked = settings.autoReconnect,
                        onCheckedChange = onAutoReconnectChange
                    )

                    DishProToggleRow(
                        title = "قفل وای‌فای با تاخیر کم (Low-Latency Lock)",
                        checked = settings.highPerfWifiLock,
                        onCheckedChange = onWifiLockChange
                    )
                }
            }

            // Signal Polling Cadence
            Surface(
                color = ObsidianSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, SlateBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Sensors, contentDescription = null, tint = BroadcastAmber)
                        Text("سرعت به‌روزرسانی سیگنال‌متر", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            300L to "۳۰۰ms سریع",
                            450L to "۴۵۰ms استاندارد",
                            1000L to "۱۰۰۰ms نرمال"
                        ).forEach { (ms, label) ->
                            FilterChip(
                                selected = settings.signalPollIntervalMs == ms,
                                onClick = { onPollIntervalChange(ms) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = BroadcastAmber.copy(alpha = 0.2f),
                                    selectedLabelColor = BroadcastAmber
                                )
                            )
                        }
                    }
                }
            }

            // Raw Protocol Diagnostics
            Surface(
                color = ObsidianSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, SlateBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Terminal, contentDescription = null, tint = TelemetrySky)
                            Text("تست پورت و پروتکل رسیور", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Button(
                            onClick = onRunDiagnostics,
                            enabled = !isRunningDiagnostics,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TelemetrySky,
                                contentColor = ObsidianCanvas
                            )
                        ) {
                            Text(
                                text = if (isRunningDiagnostics) "در حال تست…" else "اجرای تست",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (diagnosticNote.isNotBlank()) {
                        Surface(
                            color = ObsidianCanvas,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SlateBorder)
                        ) {
                            Text(
                                text = diagnosticNote,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = BroadcastEmerald,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DishProToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianCanvas,
                checkedTrackColor = BroadcastEmerald
            )
        )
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
        containerColor = SlateCard,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Router, contentDescription = null, tint = BroadcastEmerald)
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
                    text = "پروتکل رسیور (مدیااستار GX / استارست ALi / انیگما۲):",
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
                                        ReceiverProtocol.GMSCREEN_TCP -> "G-MScreen (GX / ALi)"
                                        ReceiverProtocol.ENIGMA2_OPENWEBIF -> "Enigma2"
                                        ReceiverProtocol.DIRECT_STREAM -> "پخش مستقیم"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BroadcastEmerald.copy(alpha = 0.2f),
                                selectedLabelColor = BroadcastEmerald
                            )
                        )
                    }
                }

                Text(
                    text = selectedProtocol.descriptionFa,
                    style = MaterialTheme.typography.bodyMedium,
                    color = BroadcastEmerald.copy(alpha = 0.9f)
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("نام رسیور (اختیاری)") },
                    placeholder = { Text("مثلاً مدیااستار MS-V600") },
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
                        supportingText = ipError?.let { msg -> { Text(msg, color = AlertCoral) } },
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
                    placeholder = { Text("http://192.168.1.50:8085/player.1 یا rtsp://...") },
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
                    containerColor = BroadcastEmerald,
                    contentColor = ObsidianCanvas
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
        containerColor = SlateCard,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("اتصال سریع به رسیور", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "بستن", tint = TextSecondary)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (connectionStatus is ConnectionStatus.Error) {
                    Surface(
                        color = AlertCoral.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AlertCoral.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = connectionStatus.messageFa,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AlertCoral,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (savedReceivers.isEmpty()) {
                    Text(
                        text = "هنوز رسیوری ذخیره نشده است. اسکن وای‌فای را بزنید یا آدرس IP رسیور را وارد کنید.",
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
                            color = if (isActive) SlateCardElevated else ObsidianSurface,
                            border = BorderStroke(
                                1.dp,
                                if (isActive) BroadcastEmerald else SlateBorder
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
                                        color = BroadcastEmerald
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.CastConnected,
                                    contentDescription = null,
                                    tint = if (isActive) BroadcastEmerald else TextSecondary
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
                        border = BorderStroke(1.dp, BroadcastEmerald.copy(alpha = 0.55f))
                    ) {
                        Icon(Icons.Default.Sensors, contentDescription = null, tint = BroadcastEmerald, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("اسکن وای‌فای", color = BroadcastEmerald)
                    }
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenAddNew()
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BroadcastEmerald,
                            contentColor = ObsidianCanvas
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
