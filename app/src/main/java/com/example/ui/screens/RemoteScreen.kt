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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ConnectionStatus
import com.example.data.model.CurrentChannelInfo
import com.example.data.model.RemoteKey
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.BroadcastAmber
import com.example.ui.theme.BroadcastEmerald
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.RemoteBlueKey
import com.example.ui.theme.RemoteGreenKey
import com.example.ui.theme.RemoteRedKey
import com.example.ui.theme.RemoteYellowKey
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateCardElevated
import com.example.ui.theme.TelemetrySky
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun RemoteScreen(
    connectionStatus: ConnectionStatus,
    currentReceiverChannel: CurrentChannelInfo? = null,
    lastKeySent: String?,
    onSendKey: (RemoteKey) -> Unit,
    onOpenQuickConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var remoteModeTab by remember { mutableIntStateOf(0) } // 0 = D-Pad, 1 = 0-9 Keypad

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
            if (connectionStatus !is ConnectionStatus.Connected) {
                val isError = connectionStatus is ConnectionStatus.Error
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenQuickConnect() },
                    color = if (isError) AlertCoral.copy(alpha = 0.12f) else SlateCard,
                    border = BorderStroke(
                        1.dp,
                        if (isError) AlertCoral.copy(alpha = 0.55f) else BroadcastEmerald.copy(alpha = 0.4f)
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
                                "برای ارسال فرمان به تلویزیون، ابتدا رسیور را متصل کنید"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isError) AlertCoral else TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "اتصال",
                            style = MaterialTheme.typography.labelLarge,
                            color = BroadcastEmerald,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                // Live TV Sync Banner at top of Remote Deck
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = SlateCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, BroadcastEmerald.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tv,
                            contentDescription = null,
                            tint = BroadcastEmerald,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            val chLabel = when {
                                currentReceiverChannel == null -> "کنترل زنده ${connectionStatus.receiver.name}"
                                currentReceiverChannel.number > 0 && currentReceiverChannel.name.isNotBlank() ->
                                    "${currentReceiverChannel.number} • ${currentReceiverChannel.name}"
                                currentReceiverChannel.name.isNotBlank() -> currentReceiverChannel.name
                                else -> "کنترل زنده ${connectionStatus.receiver.name}"
                            }
                            Text(
                                text = chLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (lastKeySent != null) "آخرین فرمان: $lastKeySent" else "همگام با رسیور روی تلویزیون",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (lastKeySent != null) BroadcastEmerald else TextSecondary
                            )
                        }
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
                    tint = AlertCoral,
                    containerColor = AlertCoral.copy(alpha = 0.16f),
                    borderColor = AlertCoral.copy(alpha = 0.55f),
                    tag = "remote_power_button",
                    onClick = { pressKey(RemoteKey.POWER) }
                )

                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SlateBorder)
                ) {
                    Text(
                        text = if (lastKeySent != null) "ارسال شد: $lastKeySent" else "کنترل استودیو DishPro",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (lastKeySent != null) BroadcastEmerald else TextSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }

                RemoteRoundAction(
                    icon = Icons.AutoMirrored.Filled.VolumeOff,
                    label = "بی‌صدا",
                    tint = BroadcastAmber,
                    containerColor = SlateCard,
                    borderColor = SlateBorder,
                    tag = "remote_mute_button",
                    onClick = { pressKey(RemoteKey.MUTE) }
                )
            }

            // Quick Utility Strip: TV/R, Info, Audio, Sub
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RemoteCompactChip("TV/R", Icons.Default.Tv, Modifier.weight(1f)) { pressKey(RemoteKey.TV_RADIO) }
                RemoteCompactChip("اطلاعات", Icons.Default.Info, Modifier.weight(1f)) { pressKey(RemoteKey.INFO) }
                RemoteCompactChip("صدا", Icons.Default.MusicNote, Modifier.weight(1f)) { pressKey(RemoteKey.AUDIO) }
                RemoteCompactChip("زیرنویس", Icons.Default.ClosedCaption, Modifier.weight(1f)) { pressKey(RemoteKey.SUBTITLE) }
            }

            // Segmented Switch: Main Pad vs Numpad
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = remoteModeTab == 0,
                    onClick = { remoteModeTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = BroadcastEmerald.copy(alpha = 0.2f),
                        activeContentColor = BroadcastEmerald,
                        inactiveContainerColor = SlateCard,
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
                        activeContainerColor = BroadcastEmerald.copy(alpha = 0.2f),
                        activeContentColor = BroadcastEmerald,
                        inactiveContainerColor = SlateCard,
                        inactiveContentColor = TextSecondary
                    )
                ) {
                    Text("شماره‌گیر 0-9 و کلیدها")
                }
            }

            if (remoteModeTab == 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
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

                    TactileDPad(
                        onUp = { pressKey(RemoteKey.UP) },
                        onDown = { pressKey(RemoteKey.DOWN) },
                        onLeft = { pressKey(RemoteKey.LEFT) },
                        onRight = { pressKey(RemoteKey.RIGHT) },
                        onOk = { pressKey(RemoteKey.OK) }
                    )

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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RemotePillButton(
                        text = "منو",
                        icon = Icons.Default.Menu,
                        accent = BroadcastEmerald,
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
                        accent = AlertCoral,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("remote_exit_button"),
                        onClick = { pressKey(RemoteKey.EXIT) }
                    )
                }
            } else {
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

            // Color Function Keys
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ColorFunctionKey("قرمز", RemoteRedKey, Modifier.weight(1f)) { pressKey(RemoteKey.RED) }
                ColorFunctionKey("سبز", RemoteGreenKey, Modifier.weight(1f)) { pressKey(RemoteKey.GREEN) }
                ColorFunctionKey("زرد", RemoteYellowKey, Modifier.weight(1f)) { pressKey(RemoteKey.YELLOW) }
                ColorFunctionKey("آبی", RemoteBlueKey, Modifier.weight(1f)) { pressKey(RemoteKey.BLUE) }
            }

            // Transport & Sat/Fav Strip
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = SlateCard,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, SlateBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TransportIconBtn(Icons.Default.FastRewind, "عقب") { pressKey(RemoteKey.REWIND) }
                    TransportIconBtn(Icons.Default.PlayArrow, "پخش/مکث", tint = BroadcastEmerald) { pressKey(RemoteKey.PLAY_PAUSE) }
                    TransportIconBtn(Icons.Default.Stop, "توقف") { pressKey(RemoteKey.STOP) }
                    TransportIconBtn(Icons.Default.FastForward, "جلو") { pressKey(RemoteKey.FAST_FORWARD) }
                    TransportIconBtn(Icons.Default.FiberManualRecord, "ضبط", tint = AlertCoral) { pressKey(RemoteKey.RECORD) }
                    TransportIconBtn(Icons.Default.SatelliteAlt, "ماهواره", tint = TelemetrySky) { pressKey(RemoteKey.SAT) }
                    TransportIconBtn(Icons.Default.Star, "علاقه", tint = BroadcastAmber) { pressKey(RemoteKey.FAV) }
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
                    colors = listOf(SlateCardElevated, SlateCard, ObsidianSurface)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(1.5.dp, SlateBorder)
        ) {}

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

        Surface(
            modifier = Modifier
                .size(78.dp)
                .clip(CircleShape)
                .clickable { onOk() }
                .testTag("remote_dpad_ok"),
            shape = CircleShape,
            color = BroadcastEmerald.copy(alpha = 0.18f),
            border = BorderStroke(2.dp, BroadcastEmerald)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "OK",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = BroadcastEmerald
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
        color = SlateCard,
        border = BorderStroke(1.dp, SlateBorder)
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
                color = BroadcastEmerald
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
        color = SlateCard,
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, tint = BroadcastEmerald, modifier = Modifier.size(16.dp))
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
            containerColor = SlateCard,
            contentColor = accent
        ),
        border = BorderStroke(1.dp, SlateBorder)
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
        color = SlateCard,
        border = BorderStroke(1.dp, SlateBorder)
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
