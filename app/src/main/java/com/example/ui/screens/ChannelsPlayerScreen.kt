package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.model.BufferProfile
import com.example.data.model.ChannelItem
import com.example.data.model.ConnectionStatus
import com.example.data.model.CurrentChannelInfo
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
import com.example.ui.viewmodel.ChannelFilter
import java.util.Locale

@Composable
fun ChannelsPlayerScreen(
    connectionStatus: ConnectionStatus,
    channels: List<ChannelItem>,
    searchQuery: String,
    selectedFilter: ChannelFilter,
    isRefreshing: Boolean,
    playerState: StreamPlayerState,
    bufferProfile: BufferProfile,
    lastStreamUrl: String,
    diagnosticNote: String = "",
    isRunningDiagnostics: Boolean = false,
    currentReceiverChannel: CurrentChannelInfo? = null,
    exoPlayerProvider: () -> ExoPlayer,
    onSearchChange: (String) -> Unit,
    onFilterChange: (ChannelFilter) -> Unit,
    onRefreshChannels: () -> Unit,
    onPlayChannel: (ChannelItem) -> Unit,
    onZapOnly: (ChannelItem) -> Unit,
    onToggleFavorite: (ChannelItem) -> Unit,
    onPlayDirectUrl: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleMute: () -> Unit,
    onStopStream: () -> Unit,
    onBufferProfileChange: (BufferProfile) -> Unit,
    onWatchCurrentReceiverChannel: () -> Unit = {},
    onSwitchReceiverChannelDelta: (Int) -> Unit = {},
    onRunDiagnostics: () -> Unit = {},
    onOpenQuickConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFullscreen by remember { mutableStateOf(false) }
    var showDirectUrlBar by remember { mutableStateOf(false) }
    var directUrlInput by remember(lastStreamUrl) { mutableStateOf(lastStreamUrl) }
    var resizeModeIndex by remember { mutableIntStateOf(0) } // 0=Fit, 1=Zoom, 2=Fill

    if (isFullscreen) {
        val context = LocalContext.current
        DisposableEffect(Unit) {
            val activity = context as? Activity
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            onDispose {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        Dialog(
            onDismissRequest = { isFullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            BackHandler { isFullscreen = false }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                VideoViewport(
                    playerState = playerState,
                    bufferProfile = bufferProfile,
                    exoPlayerProvider = exoPlayerProvider,
                    resizeModeIndex = resizeModeIndex,
                    isFullscreen = true,
                    onToggleFullscreen = { isFullscreen = false },
                    onTogglePlayPause = onTogglePlayPause,
                    onToggleMute = onToggleMute,
                    onStopStream = onStopStream,
                    onCycleResizeMode = { resizeModeIndex = (resizeModeIndex + 1) % 3 },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        VideoViewport(
            playerState = playerState,
            bufferProfile = bufferProfile,
            exoPlayerProvider = exoPlayerProvider,
            resizeModeIndex = resizeModeIndex,
            isFullscreen = false,
            currentReceiverChannel = currentReceiverChannel,
            isConnected = connectionStatus is ConnectionStatus.Connected,
            onWatchCurrentReceiverChannel = onWatchCurrentReceiverChannel,
            onToggleFullscreen = { isFullscreen = true },
            onTogglePlayPause = onTogglePlayPause,
            onToggleMute = onToggleMute,
            onStopStream = onStopStream,
            onCycleResizeMode = { resizeModeIndex = (resizeModeIndex + 1) % 3 },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        )

        if (connectionStatus is ConnectionStatus.Connected) {
            CurrentReceiverChannelStrip(
                currentChannel = currentReceiverChannel,
                onWatchCurrent = onWatchCurrentReceiverChannel,
                onPrevChannel = { onSwitchReceiverChannelDelta(-1) },
                onNextChannel = { onSwitchReceiverChannelDelta(1) }
            )
        }

        // Anti-Freeze Buffer Profile Strip + Direct Stream URL Toggle
        Surface(
            color = ObsidianSurface,
            border = BorderStroke(1.dp, SlateBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(BufferProfile.entries) { profile ->
                        FilterChip(
                            selected = bufferProfile == profile,
                            onClick = { onBufferProfileChange(profile) },
                            label = {
                                Text(
                                    text = profile.titleFa,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BroadcastEmerald.copy(alpha = 0.2f),
                                selectedLabelColor = BroadcastEmerald
                            )
                        )
                    }
                    item {
                        FilterChip(
                            selected = showDirectUrlBar,
                            onClick = { showDirectUrlBar = !showDirectUrlBar },
                            leadingIcon = {
                                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("پخش لینک مستقیم") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetrySky.copy(alpha = 0.2f),
                                selectedLabelColor = TelemetrySky
                            )
                        )
                    }
                }

                AnimatedVisibility(visible = showDirectUrlBar) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = directUrlInput,
                            onValueChange = { directUrlInput = it },
                            placeholder = { Text("http://192.168.1.50:8085/player.1 یا rtsp://...") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("direct_stream_url_input")
                        )
                        Button(
                            onClick = { onPlayDirectUrl(directUrlInput) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BroadcastEmerald,
                                contentColor = ObsidianCanvas
                            ),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("play_direct_url_button")
                        ) {
                            Text("پخش", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Channel Search & Filter Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("جستجوی نام یا شماره شبکه…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "پاک کردن")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("channel_search_input")
                )

                Surface(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !isRefreshing) { onRefreshChannels() }
                        .testTag("refresh_channels_button"),
                    color = SlateCard,
                    border = BorderStroke(1.dp, SlateBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = BroadcastEmerald)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "به‌روزرسانی لیست شبکه‌ها", tint = BroadcastEmerald)
                        }
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    ChannelFilterChip("همه", selectedFilter == ChannelFilter.ALL) {
                        onFilterChange(ChannelFilter.ALL)
                    }
                }
                item {
                    ChannelFilterChip("HD / 4K", selectedFilter == ChannelFilter.HD) {
                        onFilterChange(ChannelFilter.HD)
                    }
                }
                item {
                    ChannelFilterChip("رادیو", selectedFilter == ChannelFilter.RADIO) {
                        onFilterChange(ChannelFilter.RADIO)
                    }
                }
                item {
                    ChannelFilterChip("علاقه‌مندی‌ها", selectedFilter == ChannelFilter.FAVORITES) {
                        onFilterChange(ChannelFilter.FAVORITES)
                    }
                }
            }
        }

        // Channel List or Empty State
        if (channels.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(color = BroadcastEmerald)
                        Text(
                            text = "در حال دریافت لیست شبکه‌ها از رسیور…",
                            style = MaterialTheme.typography.bodyLarge,
                            color = BroadcastEmerald
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.LiveTv,
                            contentDescription = null,
                            tint = BroadcastEmerald.copy(alpha = 0.65f),
                            modifier = Modifier.size(46.dp)
                        )
                        Text(
                            text = if (connectionStatus is ConnectionStatus.Connected) {
                                "لیست شبکه‌ای از رسیور دریافت نشد یا مطابق فیلتر نبود."
                            } else {
                                "برای دریافت خودکار شبکه‌ها به رسیور متصل شوید، یا از بالا «پخش لینک مستقیم» را بزنید."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextSecondary
                        )
                        if (diagnosticNote.isNotBlank() && connectionStatus is ConnectionStatus.Connected) {
                            Text(
                                text = diagnosticNote,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = BroadcastAmber
                            )
                        }
                        if (connectionStatus is ConnectionStatus.Connected) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onRefreshChannels,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BroadcastEmerald,
                                        contentColor = ObsidianCanvas
                                    )
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("دریافت مجدد شبکه‌ها", fontWeight = FontWeight.Bold)
                                }
                                Button(
                                    onClick = onRunDiagnostics,
                                    enabled = !isRunningDiagnostics,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SlateCardElevated,
                                        contentColor = BroadcastAmber
                                    )
                                ) {
                                    Text(if (isRunningDiagnostics) "در حال تست…" else "تست پاسخ رسیور")
                                }
                            }
                        } else {
                            Button(
                                onClick = onOpenQuickConnect,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BroadcastEmerald,
                                    contentColor = ObsidianCanvas
                                )
                            ) {
                                Text("اتصال به رسیور", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(channels, key = { it.id }) { ch ->
                    val isCurrentlyPlaying = playerState.currentUrl.isNotBlank() &&
                        (playerState.currentUrl == ch.streamUrl || playerState.currentTitle.endsWith(ch.name))
                    ChannelRowCard(
                        channel = ch,
                        isPlaying = isCurrentlyPlaying,
                        onPlayOnPhone = { onPlayChannel(ch) },
                        onZapTv = { onZapOnly(ch) },
                        onToggleFavorite = { onToggleFavorite(ch) }
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoViewport(
    playerState: StreamPlayerState,
    bufferProfile: BufferProfile,
    exoPlayerProvider: () -> ExoPlayer,
    resizeModeIndex: Int,
    isFullscreen: Boolean,
    currentReceiverChannel: CurrentChannelInfo? = null,
    isConnected: Boolean = false,
    onWatchCurrentReceiverChannel: () -> Unit = {},
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleMute: () -> Unit,
    onStopStream: () -> Unit,
    onCycleResizeMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val resizeMode = when (resizeModeIndex) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (playerState.currentUrl.isNotBlank()) {
            val exoPlayer = remember(playerState.currentUrl, bufferProfile) { exoPlayerProvider() }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        player = exoPlayer
                        this.resizeMode = resizeMode
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    view.resizeMode = resizeMode
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.LiveTv,
                    contentDescription = null,
                    tint = BroadcastEmerald.copy(alpha = 0.75f),
                    modifier = Modifier.size(38.dp)
                )
                Text(
                    text = if (currentReceiverChannel != null && currentReceiverChannel.name.isNotBlank()) {
                        "در حال پخش روی تلویزیون: ${currentReceiverChannel.name}"
                    } else {
                        "شبکه‌ای در حال پخش نیست"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isConnected) {
                    Button(
                        onClick = onWatchCurrentReceiverChannel,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BroadcastEmerald,
                            contentColor = ObsidianCanvas
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("viewport_watch_current_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("پخش همین شبکه روی گوشی", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text(
                        text = "با لمس هر شبکه، روی پورت‌های ۸۰۸۵ و ۵۵۴ به‌صورت خودکار پخش می‌شود",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }

        if (playerState.currentUrl.isNotBlank()) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val liveDotColor = when (playerState.status) {
                        StreamPlaybackStatus.PLAYING -> BroadcastEmerald
                        StreamPlaybackStatus.BUFFERING, StreamPlaybackStatus.RECONNECTING -> BroadcastAmber
                        StreamPlaybackStatus.ERROR -> AlertCoral
                        StreamPlaybackStatus.IDLE -> TextMuted
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(liveDotColor)
                    )
                    Text(
                        text = playerState.currentTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (playerState.videoHeight > 0) {
                        Surface(
                            color = TelemetrySky.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "${playerState.videoHeight}p",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetrySky,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Surface(
                        color = BroadcastEmerald.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "BUF %.1fs", playerState.bufferedSeconds),
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = BroadcastEmerald,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        if (playerState.status == StreamPlaybackStatus.BUFFERING ||
            playerState.status == StreamPlaybackStatus.RECONNECTING
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BroadcastEmerald.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp, color = BroadcastEmerald)
                    Text(
                        text = if (playerState.status == StreamPlaybackStatus.RECONNECTING) {
                            "تست جریان بعدی (#${playerState.reconnectAttempt})…"
                        } else {
                            "در حال بافر پایدار…"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }
            }
        } else if (playerState.status == StreamPlaybackStatus.ERROR && playerState.errorMessageFa != null) {
            Surface(
                color = AlertCoral.copy(alpha = 0.88f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Text(
                    text = playerState.errorMessageFa,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (playerState.currentUrl.isNotBlank()) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onTogglePlayPause) {
                        Icon(
                            imageVector = if (playerState.status == StreamPlaybackStatus.PLAYING)
                                Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "پخش/مکث",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onStopStream) {
                        Icon(Icons.Default.Stop, contentDescription = "توقف پخش", tint = Color.White)
                    }
                    IconButton(onClick = onToggleMute) {
                        Icon(
                            imageVector = if (playerState.isMuted)
                                Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "صدا",
                            tint = Color.White
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCycleResizeMode) {
                        Icon(Icons.Default.AspectRatio, contentDescription = "نسبت تصویر", tint = Color.White)
                    }
                    IconButton(onClick = onToggleFullscreen) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = if (isFullscreen) "خروج از تمام‌صفحه" else "تمام‌صفحه",
                            tint = BroadcastEmerald
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentReceiverChannelStrip(
    currentChannel: CurrentChannelInfo?,
    onWatchCurrent: () -> Unit,
    onPrevChannel: () -> Unit,
    onNextChannel: () -> Unit
) {
    Surface(
        color = SlateCardElevated,
        border = BorderStroke(1.dp, BroadcastEmerald.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("current_receiver_channel_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Tv,
                contentDescription = null,
                tint = BroadcastEmerald,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                val titleText = when {
                    currentChannel == null -> "در حال پخش روی تلویزیون"
                    currentChannel.number > 0 && currentChannel.name.isNotBlank() ->
                        "${currentChannel.number} • ${currentChannel.name}"
                    currentChannel.name.isNotBlank() -> currentChannel.name
                    currentChannel.programId.isNotBlank() -> "شبکه #${currentChannel.programId}"
                    else -> "در حال پخش روی تلویزیون"
                }
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOfNotNull(
                    currentChannel?.satellite?.takeIf { it.isNotBlank() },
                    currentChannel?.transponder?.takeIf { it.isNotBlank() }
                ).joinToString(" • ").ifBlank { "همگام با شبکه فعلی رسیور" }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onPrevChannel,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("prev_channel_button")
            ) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = "شبکه قبلی",
                    tint = TextPrimary
                )
            }

            IconButton(
                onClick = onNextChannel,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("next_channel_button")
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "شبکه بعدی",
                    tint = TextPrimary
                )
            }

            Button(
                onClick = onWatchCurrent,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BroadcastEmerald,
                    contentColor = ObsidianCanvas
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("watch_current_channel_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("پخش", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ChannelFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = BroadcastEmerald.copy(alpha = 0.2f),
            selectedLabelColor = BroadcastEmerald
        )
    )
}

@Composable
private fun ChannelRowCard(
    channel: ChannelItem,
    isPlaying: Boolean,
    onPlayOnPhone: () -> Unit,
    onZapTv: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onPlayOnPhone() }
            .testTag("channel_card_${channel.number}"),
        color = if (isPlaying) SlateCardElevated else SlateCard,
        border = BorderStroke(1.dp, if (isPlaying) BroadcastEmerald else SlateBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = if (isPlaying) BroadcastEmerald.copy(alpha = 0.2f) else ObsidianSurface,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "%03d", channel.number),
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    color = if (isPlaying) BroadcastEmerald else TextSecondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (channel.isHd) {
                        Icon(
                            imageVector = Icons.Default.Hd,
                            contentDescription = "HD",
                            tint = TelemetrySky,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (channel.isRadio) {
                        Icon(
                            imageVector = Icons.Default.Radio,
                            contentDescription = "رادیو",
                            tint = BroadcastEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (channel.isScrambled) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "کدگذاری شده",
                            tint = BroadcastAmber,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                val subText = listOf(channel.satellite, channel.transponder)
                    .filter { it.isNotBlank() }
                    .joinToString(" • ")
                if (subText.isNotBlank()) {
                    Text(
                        text = subText,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(onClick = onZapTv) {
                Icon(
                    imageVector = Icons.Default.Cast,
                    contentDescription = "تغییر شبکه در تلویزیون",
                    tint = TextSecondary
                )
            }

            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (channel.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = "علاقه‌مندی",
                    tint = if (channel.isFavorite) BroadcastAmber else TextSecondary
                )
            }
        }
    }
}
