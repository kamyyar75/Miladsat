package com.example.hardware

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.example.data.model.BufferProfile
import com.example.data.network.WifiNetworkHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class StreamPlaybackStatus {
    IDLE,
    BUFFERING,
    PLAYING,
    RECONNECTING,
    ERROR
}

data class StreamPlayerState(
    val currentUrl: String = "",
    val currentTitle: String = "",
    val status: StreamPlaybackStatus = StreamPlaybackStatus.IDLE,
    val isMuted: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val bufferedSeconds: Float = 0f,
    val reconnectAttempt: Int = 0,
    val errorMessageFa: String? = null
)

@OptIn(UnstableApi::class)
class StreamPlayerManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val wifiHelper: WifiNetworkHelper = WifiNetworkHelper(context)
) {
    private val _state = MutableStateFlow(StreamPlayerState())
    val state: StateFlow<StreamPlayerState> = _state.asStateFlow()

    private var player: ExoPlayer? = null
    private var currentBufferProfile = BufferProfile.ANTI_FREEZE
    private var autoReconnectEnabled = true
    private var highPerfWifiLockEnabled = true

    private var wifiLock: WifiManager.WifiLock? = null
    private var reconnectJob: Job? = null
    private var statsJob: Job? = null

    fun getOrCreatePlayer(profile: BufferProfile = currentBufferProfile): ExoPlayer {
        val existing = player
        if (existing != null && profile == currentBufferProfile) {
            return existing
        }
        val wasPlayingUrl = _state.value.currentUrl
        val wasPlayingTitle = _state.value.currentTitle
        val wasMuted = _state.value.isMuted

        currentBufferProfile = profile
        releasePlayerOnly()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                profile.minBufferMs,
                profile.maxBufferMs,
                profile.bufferForPlaybackMs,
                profile.bufferAfterRebufferMs
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val httpFactory = WifiOkHttpDataSource.Factory(
            wifiHelper = wifiHelper,
            userAgent = "SatLink-STB-Player/1.0"
        )

        val extractorsFactory = DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setConstantBitrateSeekingEnabled(true)

        val resilientErrorPolicy = object : DefaultLoadErrorHandlingPolicy(6) {
            override fun getMinimumLoadableRetryCount(dataType: Int): Int = 8
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(context, extractorsFactory)
            .setDataSourceFactory(httpFactory)
            .setLoadErrorHandlingPolicy(resilientErrorPolicy)

        val newPlayer = ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                playWhenReady = true
                volume = if (wasMuted) 0f else 1f
                addListener(playerListener)
            }

        player = newPlayer
        startStatsMonitor()

        if (wasPlayingUrl.isNotBlank()) {
            playStream(wasPlayingUrl, wasPlayingTitle)
        }
        return newPlayer
    }

    fun updateSettings(
        bufferProfile: BufferProfile,
        autoReconnect: Boolean,
        highPerfWifiLock: Boolean
    ) {
        autoReconnectEnabled = autoReconnect
        highPerfWifiLockEnabled = highPerfWifiLock
        if (!highPerfWifiLockEnabled) {
            releaseWifiLock()
        } else if (_state.value.status == StreamPlaybackStatus.PLAYING) {
            acquireWifiLock()
        }
        if (bufferProfile != currentBufferProfile && player != null) {
            getOrCreatePlayer(bufferProfile)
        } else {
            currentBufferProfile = bufferProfile
        }
    }

    fun playStream(url: String, title: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        reconnectJob?.cancel()

        val exo = getOrCreatePlayer(currentBufferProfile)
        acquireWifiLock()

        _state.value = _state.value.copy(
            currentUrl = cleanUrl,
            currentTitle = title,
            status = StreamPlaybackStatus.BUFFERING,
            reconnectAttempt = 0,
            errorMessageFa = null
        )

        val mediaItem = MediaItem.Builder()
            .setUri(cleanUrl)
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setMaxPlaybackSpeed(1.04f)
                    .setMinPlaybackSpeed(0.96f)
                    .build()
            )
            .build()

        exo.setMediaItem(mediaItem)
        exo.prepare()
        exo.playWhenReady = true
    }

    fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) {
            exo.pause()
        } else {
            exo.play()
        }
    }

    fun toggleMute() {
        val nextMuted = !_state.value.isMuted
        player?.volume = if (nextMuted) 0f else 1f
        _state.value = _state.value.copy(isMuted = nextMuted)
    }

    fun stop() {
        reconnectJob?.cancel()
        player?.stop()
        player?.clearMediaItems()
        releaseWifiLock()
        _state.value = StreamPlayerState(isMuted = _state.value.isMuted)
    }

    private fun scheduleReconnect() {
        val url = _state.value.currentUrl
        val title = _state.value.currentTitle
        if (!autoReconnectEnabled || url.isBlank()) return

        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val nextAttempt = _state.value.reconnectAttempt + 1
            if (nextAttempt > 10) {
                _state.value = _state.value.copy(
                    status = StreamPlaybackStatus.ERROR,
                    errorMessageFa = "اتصال پس از ۱۰ تلاش برقرار نشد. آدرس یا وضعیت شبکه را بررسی کنید."
                )
                return@launch
            }
            _state.value = _state.value.copy(
                status = StreamPlaybackStatus.RECONNECTING,
                reconnectAttempt = nextAttempt,
                errorMessageFa = null
            )
            val delayMs = (1200L * nextAttempt).coerceAtMost(6000L)
            delay(delayMs)
            val exo = getOrCreatePlayer(currentBufferProfile)
            exo.setMediaItem(MediaItem.fromUri(url))
            exo.prepare()
            exo.playWhenReady = true
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (_state.value.currentUrl.isNotBlank()) {
                        _state.value = _state.value.copy(status = StreamPlaybackStatus.BUFFERING)
                    }
                }
                Player.STATE_READY -> {
                    _state.value = _state.value.copy(
                        status = StreamPlaybackStatus.PLAYING,
                        reconnectAttempt = 0,
                        errorMessageFa = null
                    )
                }
                Player.STATE_ENDED -> {
                    if (_state.value.currentUrl.isNotBlank() && autoReconnectEnabled) {
                        scheduleReconnect()
                    } else {
                        _state.value = _state.value.copy(status = StreamPlaybackStatus.IDLE)
                    }
                }
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _state.value = _state.value.copy(
                videoWidth = videoSize.width,
                videoHeight = videoSize.height
            )
        }

        override fun onPlayerError(error: PlaybackException) {
            if (autoReconnectEnabled && _state.value.currentUrl.isNotBlank()) {
                scheduleReconnect()
            } else {
                _state.value = _state.value.copy(
                    status = StreamPlaybackStatus.ERROR,
                    errorMessageFa = "خطا در پخش جریان: ${error.errorCodeName}"
                )
            }
        }
    }

    private fun startStatsMonitor() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (true) {
                val exo = player
                if (exo != null && _state.value.currentUrl.isNotBlank()) {
                    val bufferedMs = (exo.bufferedPosition - exo.currentPosition).coerceAtLeast(0L)
                    _state.value = _state.value.copy(bufferedSeconds = bufferedMs / 1000f)
                }
                delay(500L)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        if (!highPerfWifiLockEnabled) return
        if (wifiLock == null) {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm?.createWifiLock(mode, "SatLink:StreamWifiLock")?.apply {
                setReferenceCounted(false)
            }
        }
        runCatching {
            if (wifiLock?.isHeld == false) wifiLock?.acquire()
        }
    }

    private fun releaseWifiLock() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
    }

    private fun releasePlayerOnly() {
        statsJob?.cancel()
        player?.removeListener(playerListener)
        player?.release()
        player = null
    }

    fun release() {
        reconnectJob?.cancel()
        releaseWifiLock()
        releasePlayerOnly()
    }
}
