package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ConnectionStatus
import com.example.data.model.RemoteKey
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightCanvas
import com.example.ui.theme.MidnightCard
import com.example.ui.theme.MidnightCardElevated
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.RemoteBlueKey
import com.example.ui.theme.RemoteGreenKey
import com.example.ui.theme.RemoteRedKey
import com.example.ui.theme.RemoteYellowKey
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun RemoteScreen(
    connectionStatus: ConnectionStatus,
    lastKeySent: String?,
    onSendKey: (RemoteKey) -> Unit,
    onOpenQuickConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var remoteModeTab by remember { mutableIntStateOf(0) } // 0 = Main D-Pad, 1 = Numpad & Colors

    fun pressKey(key: RemoteKey) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onSendKey(key)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = 520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Connection prompt or error banner if not connected
            if (connectionStatus !is ConnectionStatus.Connected) {
                val isError = connectionStatus is ConnectionStatus.Error
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenQuickConnect() },
                    color = if (isError) SignalCrimson.copy(alpha = 0.12f) else MidnightCard,
                    border = BorderStroke(
                        1.dp,
                        if (isError) SignalCrimson.copy(alpha = 0.55f) else SignalCyan.copy(alpha = 0.35f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (connectionStatus is ConnectionStatus.Error) {
                                connectionStatus.messageFa
                            } else {
                                "برای ارسال فرمان، به رسیور متصل شوید"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isError) SignalCrimson else TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "اتصال",
                            style = MaterialTheme.typography.labelLarge,
                            color = SignalCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Top Power + Utility Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RemoteRoundAction(
                    icon = Icons.Default.PowerSettingsNew,
                    label = "پاور",
                    tint = SignalCrimson,
                    containerColor = SignalCrimson.copy(alpha = 0.16f),
                    borderColor = SignalCrimson.copy(alpha = 0.5f),
                    tag = "remote_power_button",
                    onClick = { pressKey(RemoteKey.POWER) }
                )

                if (lastKeySent != null) {
                    Surface(
                        color = MidnightCard,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, MidnightBorder)
                    ) {
                        Text(
                            text = "ارسال شد: $lastKeySent",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalCyan,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    Text(
                        text = "کنترل از راه دور",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextSecondary
                    )
                }

                RemoteRoundAction(
                    icon = Icons.AutoMirrored.Filled.VolumeOff,
                    label = "بی‌صدا",
                    tint = TextPrimary,
                    containerColor = MidnightCard,
                    borderColor = MidnightBorder,
                    tag = "remote_mute_button",
                    onClick = { pressKey(RemoteKey.MUTE) }
                )
            }

            // Quick Utility Strip: TV/Radio, Info, Audio, Sub, Sat, Fav
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RemoteCompactChip("TV/R", Icons.Default.Tv, Modifier.weight(1f)) { pressKey(RemoteKey.TV_RADIO) }
                RemoteCompactChip("اطلاعات", Icons.Default.Info, Modifier.weight(1f)) { pressKey(RemoteKey.INFO) }
                RemoteCompactChip("صدا", Icons.Default.MusicNote, Modifier.weight(1f)) { pressKey(RemoteKey.AUDIO) }
                RemoteCompactChip("زیرنویس", Icons.Default.ClosedCaption, Modifier.weight(1f)) { pressKey(RemoteKey.SUBTITLE) }
            }

            // Segmented Switch: Main Pad vs Numpad & Color Keys
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = remoteModeTab == 0,
                    onClick = { remoteModeTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = SignalCyan.copy(alpha = 0.18f),
                        activeContentColor = SignalCyan,
                        inactiveContainerColor = MidnightCard,
                        inactiveContentColor = TextSecondary
                    )
                ) {
                    Text("جهت‌ها و صدا/شبکه")
                }
                SegmentedButton(
                    selected = remoteModeTab == 1,
                    onClick = { remoteModeTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = SignalCyan.copy(alpha = 0.18f),
                        activeContentColor = SignalCyan,
                        inactiveContainerColor = MidnightCard,
                        inactiveContentColor = TextSecondary
                    )
                ) {
                    Text("اعداد و کلیدهای رنگی")
                }
            }

            if (remoteModeTab == 0) {
                // Main Ergonomic D-Pad + VOL / CH Rockers
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // VOL Rocker
                    RockerPill(
                        topLabel = "+",
                        centerLabel = "VOL",
                        bottomLabel = "-",
                        topIcon = Icons.Default.Add,
                        bottomIcon = Icons.Default.Remove,
                        onTop = { pressKey(RemoteKey.VOL_UP) },
                        onBottom = { pressKey(RemoteKey.VOL_DOWN) },
                        topTag = "remote_vol_up",
                        bottomTag = "remote_vol_down"
                    )

                    // Circular Tactile D-Pad
                    TactileDPad(
                        onUp = { pressKey(RemoteKey.UP) },
                        onDown = { pressKey(RemoteKey.DOWN) },
                        onLeft = { pressKey(RemoteKey.LEFT) },
                        onRight = { pressKey(RemoteKey.RIGHT) },
                        onOk = { pressKey(RemoteKey.OK) }
                    )

                    // CH Rocker
                    RockerPill(
                        topLabel = "+",
                        centerLabel = "CH",
                        bottomLabel = "-",
                        topIcon = Icons.Default.KeyboardArrowUp,
                        bottomIcon = Icons.Default.KeyboardArrowDown,
                        onTop = { pressKey(RemoteKey.CH_UP) },
                        onBottom = { pressKey(RemoteKey.CH_DOWN) },
                        topTag = "remote_ch_up",
                        bottomTag = "remote_ch_down"
                    )
                }

                // Menu / Back / Exit / EPG Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RemotePillButton(
                        text = "منو",
                        icon = Icons.Default.Menu,
                        accent = SignalCyan,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("remote_menu_button"),
                        onClick = { pressKey(RemoteKey.MENU) }
                    )
                    RemotePillButton(
                        text = "برگشت",
                        icon = Icons.AutoMirrored.Filled.Undo,
                        accent = TextPrimary,
                        modifier = Modifier.weight(1f),
                        onClick = { pressKey(RemoteKey.RECALL) }
                    )
                    RemotePillButton(
                        text = "خروج",
                        icon = null,
                        accent = SignalCrimson,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("remote_exit_button"),
                        onClick = { pressKey(RemoteKey.EXIT) }
                    )
                }
            } else {
                // Numeric 0-9 Keypad
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val rows = listOf(
                        listOf(RemoteKey.NUM_1, RemoteKey.NUM_2, RemoteKey.NUM_3),
                        listOf(RemoteKey.NUM_4, RemoteKey.NUM_5, RemoteKey.NUM_6),
                        listOf(RemoteKey.NUM_7, RemoteKey.NUM_8, RemoteKey.NUM_9)
                    )
                    rows.forEach { rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowKeys.forEach { k ->
                                NumpadButton(
                                    label = k.labelFa,
                                    modifier = Modifier.weight(1f),
                                    onClick = { pressKey(k) }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        NumpadButton("EPG", Modifier.weight(1f)) { pressKey(RemoteKey.EPG) }
                        NumpadButton("0", Modifier.weight(1f)) { pressKey(RemoteKey.NUM_0) }
                        NumpadButton("FAV", Modifier.weight(1f)) { pressKey(RemoteKey.FAV) }
                    }
                }
            }

            // Color Function Keys (Red, Green, Yellow, Blue)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ColorFunctionKey("قرمز", RemoteRedKey, Modifier.weight(1f)) { pressKey(RemoteKey.RED) }
                ColorFunctionKey("سبز", RemoteGreenKey, Modifier.weight(1f)) { pressKey(RemoteKey.GREEN) }
                ColorFunctionKey("زرد", RemoteYellowKey, Modifier.weight(1f)) { pressKey(RemoteKey.YELLOW) }
                ColorFunctionKey("آبی", RemoteBlueKey, Modifier.weight(1f)) { pressKey(RemoteKey.BLUE) }
            }

            // Media Transport + Sat/Fav Strip
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MidnightCard,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MidnightBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TransportIconBtn(Icons.Default.FastRewind, "عقب") { pressKey(RemoteKey.REWIND) }
                    TransportIconBtn(Icons.Default.PlayArrow, "پخش/مکث", tint = SignalCyan) { pressKey(RemoteKey.PLAY_PAUSE) }
                    TransportIconBtn(Icons.Default.Stop, "توقف") { pressKey(RemoteKey.STOP) }
                    TransportIconBtn(Icons.Default.FastForward, "جلو") { pressKey(RemoteKey.FAST_FORWARD) }
                    TransportIconBtn(Icons.Default.FiberManualRecord, "ضبط", tint = SignalCrimson) { pressKey(RemoteKey.RECORD) }
                    TransportIconBtn(Icons.Default.SatelliteAlt, "ماهواره", tint = SignalCyan) { pressKey(RemoteKey.SAT) }
                    TransportIconBtn(Icons.Default.Star, "علاقه") { pressKey(RemoteKey.FAV) }
                }
            }
        }
    }
}

@Composable
private fun TactileDPad(
    onUp: () -> Unit,
    onDown: () -> Unit,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    onOk: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(204.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(MidnightCardElevated, MidnightCard, MidnightSurface)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        // Outer subtle ring border
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(1.5.dp, MidnightBorder)
        ) {}

        // Up
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp)
                .size(56.dp)
                .clip(CircleShape)
                .clickable { onUp() }
                .testTag("remote_dpad_up"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "بالا", tint = TextPrimary, modifier = Modifier.size(30.dp))
        }

        // Down
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 6.dp)
                .size(56.dp)
                .clip(CircleShape)
                .clickable { onDown() }
                .testTag("remote_dpad_down"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "پایین", tint = TextPrimary, modifier = Modifier.size(30.dp))
        }

        // Left
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 6.dp)
                .size(56.dp)
                .clip(CircleShape)
                .clickable { onLeft() }
                .testTag("remote_dpad_left"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "چپ", tint = TextPrimary, modifier = Modifier.size(30.dp))
        }

        // Right
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 6.dp)
                .size(56.dp)
                .clip(CircleShape)
                .clickable { onRight() }
                .testTag("remote_dpad_right"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "راست", tint = TextPrimary, modifier = Modifier.size(30.dp))
        }

        // Center OK
        Surface(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .clickable { onOk() }
                .testTag("remote_dpad_ok"),
            shape = CircleShape,
            color = SignalCyan.copy(alpha = 0.18f),
            border = BorderStroke(2.dp, SignalCyan)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "OK",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = SignalCyan
                )
            }
        }
    }
}

@Composable
private fun RockerPill(
    topLabel: String,
    centerLabel: String,
    bottomLabel: String,
    topIcon: ImageVector,
    bottomIcon: ImageVector,
    onTop: () -> Unit,
    onBottom: () -> Unit,
    topTag: String,
    bottomTag: String
) {
    Surface(
        modifier = Modifier
            .width(62.dp)
            .height(176.dp),
        shape = RoundedCornerShape(32.dp),
        color = MidnightCard,
        border = BorderStroke(1.dp, MidnightBorder)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clickable { onTop() }
                    .testTag(topTag),
                contentAlignment = Alignment.Center
            ) {
                Icon(topIcon, contentDescription = "$centerLabel $topLabel", tint = TextPrimary)
            }

            Text(
                text = centerLabel,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                color = SignalCyan
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clickable { onBottom() }
                    .testTag(bottomTag),
                contentAlignment = Alignment.Center
            ) {
                Icon(bottomIcon, contentDescription = "$centerLabel $bottomLabel", tint = TextPrimary)
            }
        }
    }
}

@Composable
private fun RemoteRoundAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    containerColor: Color,
    borderColor: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(52.dp)
            .clip(CircleShape)
            .clickable { onClick() }
            .testTag(tag),
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun RemoteCompactChip(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = MidnightCard,
        border = BorderStroke(1.dp, MidnightBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, tint = SignalCyan, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1)
        }
    }
}

@Composable
private fun RemotePillButton(
    text: String,
    icon: ImageVector?,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 10.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MidnightCard,
            contentColor = accent
        ),
        border = BorderStroke(1.dp, MidnightBorder)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun NumpadButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        color = MidnightCard,
        border = BorderStroke(1.dp, MidnightBorder)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ColorFunctionKey(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.65f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
        }
    }
}

@Composable
private fun TransportIconBtn(
    icon: ImageVector,
    description: String,
    tint: Color = TextPrimary,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(44.dp)
            .clip(CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(22.dp))
    }
}
