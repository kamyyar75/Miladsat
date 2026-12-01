package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AppSettings
import com.example.data.model.BufferProfile
import com.example.data.model.ConnectionStatus
import com.example.data.model.DiscoveredDevice
import com.example.data.model.ReceiverProfile
import com.example.data.network.ScanProgress
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightCanvas
import com.example.ui.theme.MidnightCard
import com.example.ui.theme.MidnightCardElevated
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReceiversSettingsScreen(
    connectionStatus: ConnectionStatus,
    savedReceivers: List<ReceiverProfile>,
    scanProgress: ScanProgress,
    settings: AppSettings,
    diagnosticNote: String = "",
    isRunningDiagnostics: Boolean = false,
    onRunDiagnostics: () -> Unit = {},
    onStartScan: () -> Unit,
    onOpenAddManual: () -> Unit,
    onConnectSaved: (ReceiverProfile) -> Unit,
    onConnectDiscovered: (DiscoveredDevice) -> Unit,
    onDisconnect: () -> Unit,
    onDeleteSaved: (ReceiverProfile) -> Unit,
    onBufferProfileChange: (BufferProfile) -> Unit,
    onAutoReconnectChange: (Boolean) -> Unit,
    onWifiLockChange: (Boolean) -> Unit,
    onPollIntervalChange: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Dish Illustration Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(RoundedCornerShape(20.dp))
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_dish_hero),
                contentDescription = "بنر دیش ماهواره",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, MidnightCanvas.copy(alpha = 0.92f))
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(14.dp)
            ) {
                Text(
                    text = "اتصال بی‌سیم به رسیور",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "پشتیبانی از G-MScreen، استارمکس، مدیااستار، انیگما۲ و لینک‌های مستقیم",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalCyan
                )
            }
        }

        if (connectionStatus is ConnectionStatus.Error) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = SignalCrimson.copy(alpha = 0.14f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.55f))
            ) {
                Text(
                    text = connectionStatus.messageFa,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalCrimson,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (scanProgress.isVpnActive) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = com.example.ui.theme.SignalAmber.copy(alpha = 0.14f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, com.example.ui.theme.SignalAmber.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "هشدار: VPN گوشی روشن است. اگر رسیور پیدا نمی‌شود یا وصل نمی‌شود، VPN را موقتاً خاموش کنید تا شبکه محلی وای‌فای باز شود.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = com.example.ui.theme.SignalAmber,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Action Row: Auto LAN Scan + Manual Add
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onStartScan,
                enabled = !scanProgress.isScanning,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("lan_scan_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalCyan,
                    contentColor = MidnightCanvas
                )
            ) {
                Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (scanProgress.isScanning) "در حال اسکن…" else "اسکن شبکه وای‌فای",
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = onOpenAddManual,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("add_receiver_manual_button"),
                border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.6f))
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = SignalCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("افزودن دستی IP", color = SignalCyan, fontWeight = FontWeight.SemiBold)
            }
        }

        // LAN Scan Progress & Results
        if (scanProgress.isScanning || scanProgress.devices.isNotEmpty() || scanProgress.localIp != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MidnightCard,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MidnightBorder)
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
                        Text("دستگاه‌های یافت‌شده در شبکه", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        if (scanProgress.localIp != null) {
                            Text(
                                text = "IP گوشی: ${scanProgress.localIp}",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalCyan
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
                            color = SignalCyan,
                            trackColor = MidnightSurface
                        )
                    }

                    if (!scanProgress.isScanning && scanProgress.devices.isEmpty()) {
                        Text(
                            text = "دستگاهی با پورت‌های رسیور (20000 / 80 / 554) در این وای‌فای یافت نشد. می‌توانید IP را دستی وارد کنید.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    } else {
                        scanProgress.devices.forEach { dev ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onConnectDiscovered(dev) },
                                color = MidnightSurface,
                                border = BorderStroke(1.dp, MidnightBorder)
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
                                            color = SignalEmerald
                                        )
                                    }
                                    Text(
                                        text = "اتصال",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = SignalCyan,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Saved Receivers List
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MidnightCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MidnightBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Router, contentDescription = null, tint = SignalCyan)
                    Text("رسیورهای ذخیره‌شده", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }

                if (savedReceivers.isEmpty()) {
                    Text(
                        text = "هنوز رسیوری ذخیره نشده است.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                } else {
                    savedReceivers.forEach { rec ->
                        val isActive = (connectionStatus as? ConnectionStatus.Connected)?.receiver?.id == rec.id
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = if (isActive) MidnightCardElevated else MidnightSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (isActive) SignalEmerald else MidnightBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    Text(
                                        text = "${rec.ipAddress}:${rec.controlPort} • ${rec.protocol.name}",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SignalCyan
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isActive) {
                                        OutlinedButton(
                                            onClick = onDisconnect,
                                            border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.6f))
                                        ) {
                                            Text("قطع", color = SignalCrimson)
                                        }
                                    } else {
                                        Button(
                                            onClick = { onConnectSaved(rec) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = SignalCyan,
                                                contentColor = MidnightCanvas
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

        // Anti-Freeze Streaming & Signal Polling Settings
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MidnightCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MidnightBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = SignalEmerald)
                    Text("تنظیمات پخش بدون قطع و وصلی", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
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
                                selectedContainerColor = SignalEmerald.copy(alpha = 0.2f),
                                selectedLabelColor = SignalEmerald
                            )
                        )
                    }
                }

                SettingsToggleRow(
                    title = "اتصال مجدد خودکار هنگام افت شبکه",
                    checked = settings.autoReconnect,
                    onCheckedChange = onAutoReconnectChange
                )

                SettingsToggleRow(
                    title = "قفل وای‌فای پرقدرت (جلوگیری از قطع جریان)",
                    checked = settings.highPerfWifiLock,
                    onCheckedChange = onWifiLockChange
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Sensors, contentDescription = null, tint = SignalCyan, modifier = Modifier.size(18.dp))
                    Text("سرعت به‌روزرسانی سیگنال‌متر", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(300L to "۳۰۰ms سریع", 450L to "۴۵۰ms استاندارد", 1000L to "۱۰۰۰ms نرمال").forEach { (ms, label) ->
                        FilterChip(
                            selected = settings.signalPollIntervalMs == ms,
                            onClick = { onPollIntervalChange(ms) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SignalCyan.copy(alpha = 0.2f),
                                selectedLabelColor = SignalCyan
                            )
                        )
                    }
                }
            }
        }

        // Protocol Diagnostics Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MidnightCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MidnightBorder)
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
                    Text("عیب‌یابی پروتکل رسیور", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    OutlinedButton(
                        onClick = onRunDiagnostics,
                        enabled = !isRunningDiagnostics,
                        border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = if (isRunningDiagnostics) "در حال تست…" else "تست فریم‌ها و پورت",
                            color = SignalCyan
                        )
                    }
                }
                if (diagnosticNote.isNotBlank()) {
                    Surface(
                        color = MidnightSurface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MidnightBorder)
                    ) {
                        Text(
                            text = diagnosticNote,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalCyan,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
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
            style = MaterialTheme.typography.bodyLarge,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MidnightCanvas,
                checkedTrackColor = SignalCyan
            )
        )
    }
}
