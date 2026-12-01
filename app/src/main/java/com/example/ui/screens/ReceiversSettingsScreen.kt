package com.example.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ConnectionStatus
import com.example.data.model.CurrentChannelInfo
import com.example.data.model.DiscoveredDevice
import com.example.data.model.ReceiverProfile
import com.example.data.network.ScanProgress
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
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ReceiversSettingsScreen(
    connectionStatus: ConnectionStatus,
    savedReceivers: List<ReceiverProfile>,
    scanProgress: ScanProgress,
    currentReceiverChannel: CurrentChannelInfo? = null,
    channelCount: Int = 0,
    diagnosticNote: String = "",
    isRunningDiagnostics: Boolean = false,
    onRunDiagnostics: () -> Unit = {},
    onStartScan: () -> Unit,
    onOpenAddManual: () -> Unit,
    onConnectSaved: (ReceiverProfile) -> Unit,
    onConnectDiscovered: (DiscoveredDevice) -> Unit,
    onDisconnect: () -> Unit,
    onDeleteSaved: (ReceiverProfile) -> Unit,
    onGoToLiveTv: () -> Unit = {},
    onGoToRemote: () -> Unit = {},
    onGoToSignalMeter: () -> Unit = {},
    onOpenSettingsSheet: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Broadcast Hub Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(RoundedCornerShape(22.dp))
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_dish_hero),
                contentDescription = "بنر دیش ماهواره DishPro",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                ObsidianCanvas.copy(alpha = 0.25f),
                                ObsidianCanvas.copy(alpha = 0.94f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = ObsidianCanvas.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(
                            1.dp,
                            if (connectionStatus is ConnectionStatus.Connected) BroadcastEmerald else SlateBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (connectionStatus is ConnectionStatus.Connected) BroadcastEmerald
                                        else BroadcastAmber
                                    )
                            )
                            Text(
                                text = when (connectionStatus) {
                                    is ConnectionStatus.Connected ->
                                        "${connectionStatus.modelInfo.ifBlank { "G-MScreen" }} • ${connectionStatus.pingMs}ms"
                                    is ConnectionStatus.Connecting -> "در حال اتصال به ${connectionStatus.targetName}…"
                                    is ConnectionStatus.Error -> "عدم اتصال"
                                    ConnectionStatus.Disconnected -> "آماده اسکن شبکه"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }

                    Surface(
                        color = SlateCard.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenSettingsSheet() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null, tint = BroadcastEmerald, modifier = Modifier.size(16.dp))
                            Text("تنظیمات", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (connectionStatus is ConnectionStatus.Connected) {
                        val chName = currentReceiverChannel?.name?.takeIf { it.isNotBlank() }
                        Text(
                            text = if (chName != null) "در حال پخش: $chName" else "${connectionStatus.receiver.name} متصل شد",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${connectionStatus.receiver.ipAddress} • $channelCount شبکه دریافت شده",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BroadcastEmerald
                        )
                    } else {
                        Text(
                            text = "مرکز کنترل هوشمند رسیورهای GX و ALi",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "پخش زنده شبکه، ریموت کنترل کامل و سیگنال‌متر دقیق G-MScreen",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Quick Module Shortcuts when Connected
        if (connectionStatus is ConnectionStatus.Connected) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HubQuickShortcut(
                    title = "تلویزیون زنده",
                    icon = Icons.Default.LiveTv,
                    accent = BroadcastEmerald,
                    modifier = Modifier.weight(1f),
                    onClick = onGoToLiveTv
                )
                HubQuickShortcut(
                    title = "کنترل رسیور",
                    icon = Icons.Default.SettingsRemote,
                    accent = TelemetrySky,
                    modifier = Modifier.weight(1f),
                    onClick = onGoToRemote
                )
                HubQuickShortcut(
                    title = "دیش و سیگنال",
                    icon = Icons.Default.Sensors,
                    accent = BroadcastAmber,
                    modifier = Modifier.weight(1f),
                    onClick = onGoToSignalMeter
                )
            }
        }

        // Connection Error Banner
        if (connectionStatus is ConnectionStatus.Error) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = AlertCoral.copy(alpha = 0.14f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, AlertCoral.copy(alpha = 0.55f))
            ) {
                Text(
                    text = connectionStatus.messageFa,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AlertCoral,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        // VPN Active Warning
        if (scanProgress.isVpnActive) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = BroadcastAmber.copy(alpha = 0.14f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BroadcastAmber.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "هشدار: VPN گوشی روشن است. برای اتصال بدون خطا به رسیور داخل شبکه خانگی، VPN را موقتاً خاموش کنید.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BroadcastAmber,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Primary Actions: Wi-Fi Auto Radar + Manual IP Add
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onStartScan,
                enabled = !scanProgress.isScanning,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .testTag("lan_scan_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BroadcastEmerald,
                    contentColor = ObsidianCanvas
                )
            ) {
                Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (scanProgress.isScanning) "در حال اسکن…" else "اسکن رسیور در وای‌فای",
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = onOpenAddManual,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .testTag("add_receiver_manual_button"),
                border = BorderStroke(1.dp, BroadcastEmerald.copy(alpha = 0.65f))
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = BroadcastEmerald, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("افزودن دستی IP", color = BroadcastEmerald, fontWeight = FontWeight.SemiBold)
            }
        }

        // Wi-Fi Radar Results Card
        if (scanProgress.isScanning || scanProgress.devices.isNotEmpty() || scanProgress.localIp != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = SlateCard,
                shape = RoundedCornerShape(18.dp),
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
                        Text("رادار دستگاه‌های شبکه", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        if (scanProgress.localIp != null) {
                            Text(
                                text = "IP گوشی: ${scanProgress.localIp}",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetrySky
                            )
                        }
                    }

                    if (scanProgress.isScanning) {
                        LinearProgressIndicator(
                            progress = { scanProgress.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = BroadcastEmerald,
                            trackColor = ObsidianSurface
                        )
                    }

                    if (!scanProgress.isScanning && scanProgress.devices.isEmpty()) {
                        Text(
                            text = "رسیوری با پورت‌های 20000 / 8000 / 19620 / 80 / 554 پیدا نشد. مطمئن شوید گزینه G-MScreen یا Sat2IP در رسیور روشن است و برنامه رسمی G-MScreen بسته است.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    } else {
                        scanProgress.devices.forEach { dev ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onConnectDiscovered(dev) },
                                color = ObsidianSurface,
                                border = BorderStroke(1.dp, SlateBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(dev.hostLabel, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                        Text(
                                            text = "${dev.ipAddress}:${dev.openPort} • ${dev.latencyMs}ms",
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = BroadcastEmerald
                                        )
                                    }
                                    Surface(
                                        color = BroadcastEmerald.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(
                                            text = "اتصال",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = BroadcastEmerald,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Saved Receivers Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = SlateCard,
            shape = RoundedCornerShape(18.dp),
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
                    Icon(Icons.Default.Router, contentDescription = null, tint = BroadcastEmerald)
                    Text("رسیورهای ذخیره‌شده", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }

                if (savedReceivers.isEmpty()) {
                    Text(
                        text = "هنوز رسیوری ذخیره نشده است. برای شروع از دکمه «اسکن رسیور در وای‌فای» استفاده کنید.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                } else {
                    savedReceivers.forEach { rec ->
                        val isActive = (connectionStatus as? ConnectionStatus.Connected)?.receiver?.id == rec.id
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = if (isActive) SlateCardElevated else ObsidianSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (isActive) BroadcastEmerald else SlateBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (isActive) {
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = BroadcastEmerald,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Text(rec.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    }
                                    Text(
                                        text = "${rec.ipAddress}:${rec.controlPort} • ${rec.protocol.name}",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TelemetrySky
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isActive) {
                                        OutlinedButton(
                                            onClick = onDisconnect,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            border = BorderStroke(1.dp, AlertCoral.copy(alpha = 0.65f))
                                        ) {
                                            Text("قطع", color = AlertCoral)
                                        }
                                    } else {
                                        Button(
                                            onClick = { onConnectSaved(rec) },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = BroadcastEmerald,
                                                contentColor = ObsidianCanvas
                                            )
                                        ) {
                                            Icon(Icons.Default.CastConnected, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("اتصال", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    IconButton(onClick = { onDeleteSaved(rec) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "حذف", tint = TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // G-MScreen GX/ALi Single-Client Notice & One-Tap Protocol Tester
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = SlateCard,
            shape = RoundedCornerShape(18.dp),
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
                        Text("عیب‌یابی و تست پورت رسیور", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    OutlinedButton(
                        onClick = onRunDiagnostics,
                        enabled = !isRunningDiagnostics,
                        border = BorderStroke(1.dp, TelemetrySky.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = if (isRunningDiagnostics) "در حال تست…" else "تست پاسخ رسیور",
                            color = TelemetrySky
                        )
                    }
                }
                Text(
                    text = "نکته مهم: رسیورهای مدیااستار و استارست هم‌زمان فقط به یک برنامه G-MScreen اجازه اتصال می‌دهند. قبل از اتصال در DishPro برنامه رسمی G-MScreen را کامل ببندید.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                if (diagnosticNote.isNotBlank()) {
                    Surface(
                        color = ObsidianSurface,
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
    }
}

@Composable
private fun HubQuickShortcut(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(74.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() },
        color = SlateCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
