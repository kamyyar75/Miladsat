package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.AppDatabase
import com.example.data.local.AppSettings
import com.example.data.local.ChannelEntity
import com.example.data.local.ReceiverEntity
import com.example.data.local.TransponderEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.BufferProfile
import com.example.data.model.ChannelItem
import com.example.data.model.CityLocation
import com.example.data.model.ConnectionStatus
import com.example.data.model.DiscoveredDevice
import com.example.data.model.DishAlignmentAngles
import com.example.data.model.ReceiverProfile
import com.example.data.model.ReceiverProtocol
import com.example.data.model.RemoteKey
import com.example.data.model.SatelliteCatalog
import com.example.data.model.SatelliteInfo
import com.example.data.model.SignalTelemetry
import com.example.data.model.TransponderItem
import com.example.data.network.DirectStreamClient
import com.example.data.network.Enigma2ProtocolClient
import com.example.data.network.GmScreenProtocolClient
import com.example.data.network.LanScanner
import com.example.data.network.ReceiverClientRouter
import com.example.data.network.ScanProgress
import com.example.data.network.WifiNetworkHelper
import com.example.hardware.CompassReading
import com.example.hardware.CompassSensorManager
import com.example.hardware.SignalAudioBeeper
import com.example.hardware.StreamPlayerManager
import com.example.hardware.StreamPlayerState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ChannelFilter {
    ALL,
    FAVORITES,
    HD
}

class SatLinkViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val receiverDao = db.receiverDao()
    private val transponderDao = db.transponderDao()
    private val channelDao = db.channelDao()
    private val prefsRepo = UserPreferencesRepository(application)

    private val wifiHelper = WifiNetworkHelper(application)
    private val gmScreenClient = GmScreenProtocolClient(wifiHelper)
    private val protocolClient = ReceiverClientRouter(
        gmScreenClient = gmScreenClient,
        enigma2Client = Enigma2ProtocolClient(wifiHelper),
        directStreamClient = DirectStreamClient()
    )
    private val lanScanner = LanScanner(application, wifiHelper)
    private val compassManager = CompassSensorManager(application)
    private val audioBeeper = SignalAudioBeeper()
    private val playerManager = StreamPlayerManager(application, viewModelScope)

    val settings: StateFlow<AppSettings> = prefsRepo.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AppSettings()
    )

    val savedReceivers: StateFlow<List<ReceiverProfile>> = receiverDao.observeAll()
        .map { list -> list.map { it.toModel() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _connectionStatus = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Disconnected)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _scanProgress = MutableStateFlow(ScanProgress())
    val scanProgress: StateFlow<ScanProgress> = _scanProgress.asStateFlow()

    private val _signalTelemetry = MutableStateFlow(SignalTelemetry())
    val signalTelemetry: StateFlow<SignalTelemetry> = _signalTelemetry.asStateFlow()

    private val _signalHistory = MutableStateFlow<List<SignalTelemetry>>(emptyList())
    val signalHistory: StateFlow<List<SignalTelemetry>> = _signalHistory.asStateFlow()

    private val _signalErrorFa = MutableStateFlow<String?>(null)
    val signalErrorFa: StateFlow<String?> = _signalErrorFa.asStateFlow()

    private val _isSignalPollingActive = MutableStateFlow(false)
    val isSignalPollingActive: StateFlow<Boolean> = _isSignalPollingActive.asStateFlow()

    private val _channelSearchQuery = MutableStateFlow("")
    val channelSearchQuery: StateFlow<String> = _channelSearchQuery.asStateFlow()

    private val _channelFilter = MutableStateFlow(ChannelFilter.ALL)
    val channelFilter: StateFlow<ChannelFilter> = _channelFilter.asStateFlow()

    private val _isRefreshingChannels = MutableStateFlow(false)
    val isRefreshingChannels: StateFlow<Boolean> = _isRefreshingChannels.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _lastRemoteKeySent = MutableStateFlow<String?>(null)
    val lastRemoteKeySent: StateFlow<String?> = _lastRemoteKeySent.asStateFlow()

    private val _diagnosticNote = MutableStateFlow("")
    val diagnosticNote: StateFlow<String> = _diagnosticNote.asStateFlow()

    private val _isRunningDiagnostics = MutableStateFlow(false)
    val isRunningDiagnostics: StateFlow<Boolean> = _isRunningDiagnostics.asStateFlow()

    val playerState: StateFlow<StreamPlayerState> = playerManager.state

    val compassReading: StateFlow<CompassReading> = compassManager.observeOrientation()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CompassReading())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val activeChannels: StateFlow<List<ChannelItem>> = _connectionStatus
        .flatMapLatest { status ->
            val receiverId = (status as? ConnectionStatus.Connected)?.receiver?.id
            if (receiverId != null) {
                channelDao.observeByReceiver(receiverId).map { list -> list.map { it.toModel() } }
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredChannels: StateFlow<List<ChannelItem>> = combine(
        activeChannels,
        _channelSearchQuery,
        _channelFilter
    ) { channels, query, filter ->
        channels.filter { ch ->
            val matchesFilter = when (filter) {
                ChannelFilter.ALL -> true
                ChannelFilter.FAVORITES -> ch.isFavorite
                ChannelFilter.HD -> ch.isHd
            }
            val q = query.trim()
            val matchesQuery = q.isBlank() ||
                ch.name.contains(q, ignoreCase = true) ||
                ch.number.toString().contains(q) ||
                ch.satellite.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val transpondersForSelectedSat: StateFlow<List<TransponderItem>> = settings
        .flatMapLatest { st ->
            transponderDao.observeBySatellite(st.selectedSatelliteId).map { custom ->
                val defaults = SatelliteCatalog.defaultTransponders.filter { it.satelliteId == st.selectedSatelliteId }
                defaults + custom.map { it.toModel() }
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            SatelliteCatalog.defaultTransponders.filter { it.satelliteId == "yahsat_52e" }
        )

    val selectedSatellite: StateFlow<SatelliteInfo> = settings
        .map { st ->
            SatelliteCatalog.satellites.find { it.id == st.selectedSatelliteId }
                ?: SatelliteCatalog.satellites.first()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SatelliteCatalog.satellites.first())

    val selectedCity: StateFlow<CityLocation> = settings
        .map { st ->
            SatelliteCatalog.cities.find { it.nameFa == st.selectedCityName }
                ?: SatelliteCatalog.cities.first()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SatelliteCatalog.cities.first())

    val targetDishAngles: StateFlow<DishAlignmentAngles> = combine(
        selectedCity,
        selectedSatellite
    ) { city, sat ->
        SatelliteCatalog.calculateAlignment(city.latitude, city.longitude, sat.orbitalDegreesEast)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        SatelliteCatalog.calculateAlignment(35.6892, 51.3890, 52.5)
    )

    private var scanJob: Job? = null
    private var signalPollJob: Job? = null

    init {
        viewModelScope.launch {
            settings.collect { st ->
                playerManager.updateSettings(
                    bufferProfile = st.bufferProfile,
                    autoReconnect = st.autoReconnect,
                    highPerfWifiLock = st.highPerfWifiLock
                )
                if (st.signalBeeperEnabled && _isSignalPollingActive.value) {
                    audioBeeper.start(viewModelScope)
                } else {
                    audioBeeper.stop()
                }
            }
        }
    }

    fun getExoPlayer(): ExoPlayer = playerManager.getOrCreatePlayer(settings.value.bufferProfile)

    fun clearToast() {
        _toastMessage.value = null
    }

    fun startLanScan() {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            lanScanner.scanLan().collect { progress ->
                _scanProgress.value = progress
            }
        }
    }

    fun saveAndConnectReceiver(
        name: String,
        ip: String,
        controlPort: Int,
        streamPort: Int,
        protocol: ReceiverProtocol,
        streamUrlOverride: String = "",
        existingId: Long = 0L
    ) {
        viewModelScope.launch {
            val cleanIp = ip.trim()
            val cleanName = name.trim().ifBlank { "رسیور $cleanIp" }
            val entity = ReceiverEntity(
                id = existingId,
                name = cleanName,
                ipAddress = cleanIp,
                controlPort = controlPort,
                streamPort = streamPort,
                protocolName = protocol.name,
                streamUrlOverride = streamUrlOverride.trim(),
                lastConnectedAt = System.currentTimeMillis()
            )
            val savedId = receiverDao.insert(entity)
            val profile = entity.copy(id = if (existingId > 0) existingId else savedId).toModel()
            connectToReceiver(profile)
        }
    }

    fun connectToDiscoveredDevice(device: DiscoveredDevice) {
        saveAndConnectReceiver(
            name = device.hostLabel,
            ip = device.ipAddress,
            controlPort = device.openPort,
            streamPort = device.guessedProtocol.defaultStreamPort,
            protocol = ReceiverProtocol.AUTO_DETECT
        )
    }

    fun connectToReceiver(profile: ReceiverProfile) {
        viewModelScope.launch {
            _connectionStatus.value = ConnectionStatus.Connecting(profile.name)
            val start = System.currentTimeMillis()
            val probeResult = protocolClient.connectAndProbe(profile)
            val rtt = (System.currentTimeMillis() - start).coerceAtLeast(1L)

            probeResult.onSuccess { modelInfo ->
                val updated = profile.copy(lastConnectedAt = System.currentTimeMillis())
                receiverDao.update(ReceiverEntity.fromModel(updated))
                prefsRepo.setLastReceiverId(updated.id)
                _connectionStatus.value = ConnectionStatus.Connected(
                    receiver = updated,
                    modelInfo = modelInfo,
                    pingMs = rtt
                )
                _toastMessage.value = "اتصال به ${updated.name} ($modelInfo) برقرار شد"
                refreshChannels()
            }.onFailure { err ->
                val vpnOn = wifiHelper.isVpnActive()
                val wifiOn = wifiHelper.isWifiConnected()
                val reasonFa = buildConnectionErrorMessage(profile, err, wifiOn, vpnOn)
                _connectionStatus.value = ConnectionStatus.Error(reasonFa)
                _toastMessage.value = reasonFa
            }
        }
    }

    private fun buildConnectionErrorMessage(
        profile: ReceiverProfile,
        err: Throwable,
        wifiOn: Boolean,
        vpnOn: Boolean
    ): String {
        val raw = err.localizedMessage ?: err::class.java.simpleName
        val base = when {
            !wifiOn -> "وای‌فای گوشی وصل نیست. گوشی و رسیور را به یک مودم متصل کنید."
            raw.contains("ECONNREFUSED", ignoreCase = true) || raw.contains("refused", ignoreCase = true) ->
                "رسیور پاسخ نداد (پورت ${profile.controlPort} بسته است). در منوی رسیور بخش Network/Mobile App گزینه G-MScreen را روشن کنید."
            raw.contains("Timeout", ignoreCase = true) || raw.contains("timed out", ignoreCase = true) ->
                "پاسخی از ${profile.ipAddress}:${profile.controlPort} دریافت نشد (Timeout). آدرس IP رسیور را چک کنید."
            else ->
                "اتصال به ${profile.ipAddress}:${profile.controlPort} برقرار نشد ($raw)"
        }
        return if (vpnOn) {
            "$base\nتوجه: VPN گوشی روشن است و ممکن است مسیر وای‌فای به رسیور را ببندد؛ VPN را موقتاً خاموش کنید."
        } else {
            base
        }
    }

    fun disconnectReceiver() {
        stopSignalPolling()
        viewModelScope.launch { protocolClient.disconnect() }
        _connectionStatus.value = ConnectionStatus.Disconnected
        _signalTelemetry.value = SignalTelemetry()
        _signalHistory.value = emptyList()
        _diagnosticNote.value = ""
    }

    fun runProtocolDiagnostics() {
        val targetProfile = (_connectionStatus.value as? ConnectionStatus.Connected)?.receiver
            ?: savedReceivers.value.firstOrNull()
            ?: run {
                _toastMessage.value = "ابتدا یک رسیور اضافه یا انتخاب کنید"
                return
            }
        viewModelScope.launch {
            _isRunningDiagnostics.value = true
            _diagnosticNote.value = "در حال تست پورت‌ها و فریم‌های رسیور ${targetProfile.ipAddress}…"
            val report = gmScreenClient.runDiagnostics(targetProfile)
            _diagnosticNote.value = report
            _isRunningDiagnostics.value = false
        }
    }

    fun deleteReceiver(profile: ReceiverProfile) {
        viewModelScope.launch {
            if ((_connectionStatus.value as? ConnectionStatus.Connected)?.receiver?.id == profile.id) {
                disconnectReceiver()
            }
            channelDao.clearForReceiver(profile.id)
            receiverDao.delete(ReceiverEntity.fromModel(profile))
        }
    }

    fun refreshChannels() {
        val connected = _connectionStatus.value as? ConnectionStatus.Connected ?: return
        viewModelScope.launch {
            _isRefreshingChannels.value = true
            protocolClient.fetchChannels(connected.receiver).onSuccess { list ->
                _diagnosticNote.value = gmScreenClient.lastDiagnosticNote
                if (list.isNotEmpty()) {
                    val existingFavs = activeChannels.value.filter { it.isFavorite }.map { it.id }.toSet()
                    val entities = list.map { ch ->
                        ChannelEntity.fromModel(
                            connected.receiver.id,
                            ch.copy(isFavorite = ch.id in existingFavs)
                        )
                    }
                    channelDao.upsertAll(entities)
                    _toastMessage.value = "${list.size} شبکه دریافت شد"
                } else {
                    _toastMessage.value = "لیست شبکه‌ای از رسیور دریافت نشد"
                }
            }.onFailure { err ->
                _diagnosticNote.value = gmScreenClient.lastDiagnosticNote
                _toastMessage.value = "خطا در دریافت لیست شبکه‌ها: ${err.localizedMessage ?: "نامشخص"}"
            }
            _isRefreshingChannels.value = false
        }
    }

    fun updateChannelSearch(query: String) {
        _channelSearchQuery.value = query
    }

    fun updateChannelFilter(filter: ChannelFilter) {
        _channelFilter.value = filter
    }

    fun toggleChannelFavorite(channel: ChannelItem) {
        val receiverId = (_connectionStatus.value as? ConnectionStatus.Connected)?.receiver?.id ?: return
        viewModelScope.launch {
            channelDao.setFavorite("${receiverId}_${channel.id}", !channel.isFavorite)
        }
    }

    fun zapAndPlayChannel(channel: ChannelItem) {
        val connected = _connectionStatus.value as? ConnectionStatus.Connected
        if (connected == null) {
            if (channel.streamUrl.isNotBlank()) {
                playDirectStreamUrl(channel.streamUrl, channel.name)
            } else {
                _toastMessage.value = "ابتدا به رسیور متصل شوید"
            }
            return
        }
        viewModelScope.launch {
            val result = protocolClient.zapChannel(connected.receiver, channel)
            result.onSuccess { streamUrl ->
                prefsRepo.setLastStreamUrl(streamUrl)
                playerManager.playStream(streamUrl, "${channel.number} • ${channel.name}")
            }.onFailure {
                // If socket zap failed but channel already carries a direct stream URL, attempt direct play
                if (channel.streamUrl.isNotBlank()) {
                    playerManager.playStream(channel.streamUrl, "${channel.number} • ${channel.name}")
                } else {
                    _toastMessage.value = "خطا در تعویض یا دریافت جریان شبکه"
                }
            }
        }
    }

    fun zapOnReceiverOnly(channel: ChannelItem) {
        val connected = _connectionStatus.value as? ConnectionStatus.Connected ?: run {
            _toastMessage.value = "ابتدا به رسیور متصل شوید"
            return
        }
        viewModelScope.launch {
            protocolClient.zapChannel(connected.receiver, channel).onSuccess {
                _toastMessage.value = "شبکه تلویزیون به ${channel.name} تغییر یافت"
            }.onFailure {
                _toastMessage.value = "ارسال فرمان تغییر شبکه ناموفق بود"
            }
        }
    }

    fun playDirectStreamUrl(url: String, title: String = "پخش زنده مستقیم") {
        val clean = url.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            prefsRepo.setLastStreamUrl(clean)
            playerManager.playStream(clean, title)
        }
    }

    fun togglePlayPause() = playerManager.togglePlayPause()

    fun toggleMuteStream() = playerManager.toggleMute()

    fun stopStream() = playerManager.stop()

    fun sendRemoteKey(key: RemoteKey) {
        val connected = _connectionStatus.value as? ConnectionStatus.Connected ?: run {
            _toastMessage.value = "برای ارسال فرمان، ابتدا به رسیور متصل شوید"
            return
        }
        _lastRemoteKeySent.value = key.labelFa
        viewModelScope.launch {
            protocolClient.sendRemoteKey(connected.receiver, key).onFailure { err ->
                _toastMessage.value = "خطا در ارسال دکمه ${key.labelFa}: ${err.localizedMessage ?: "قطع ارتباط"}"
            }
        }
    }

    fun startSignalPolling() {
        if (signalPollJob?.isActive == true) return
        _isSignalPollingActive.value = true
        if (settings.value.signalBeeperEnabled) {
            audioBeeper.start(viewModelScope)
        }
        signalPollJob = viewModelScope.launch {
            while (isActive) {
                val connected = _connectionStatus.value as? ConnectionStatus.Connected
                if (connected != null) {
                    protocolClient.fetchSignal(connected.receiver).onSuccess { telemetry ->
                        _signalTelemetry.value = telemetry
                        _signalErrorFa.value = null
                        audioBeeper.updateTelemetry(telemetry.qualityPercent, telemetry.isLocked)
                        val updatedHistory = (_signalHistory.value + telemetry).takeLast(60)
                        _signalHistory.value = updatedHistory
                    }.onFailure { err ->
                        _signalErrorFa.value = err.localizedMessage ?: "عدم دریافت تله‌متری سیگنال"
                        audioBeeper.updateTelemetry(0, false)
                    }
                } else {
                    _signalErrorFa.value = null
                    audioBeeper.updateTelemetry(0, false)
                }
                delay(settings.value.signalPollIntervalMs.coerceIn(250L, 2000L))
            }
        }
    }

    fun stopSignalPolling() {
        _isSignalPollingActive.value = false
        signalPollJob?.cancel()
        signalPollJob = null
        audioBeeper.stop()
    }

    fun tuneTransponder(tp: TransponderItem) {
        val connected = _connectionStatus.value as? ConnectionStatus.Connected ?: run {
            _toastMessage.value = "برای ارسال فرکانس به رسیور، ابتدا متصل شوید"
            return
        }
        viewModelScope.launch {
            protocolClient.tuneTransponder(connected.receiver, tp).onSuccess {
                _toastMessage.value = "فرکانس ${tp.formatted} به رسیور ارسال شد"
            }.onFailure { err ->
                _toastMessage.value = "خطا در ارسال فرکانس: ${err.localizedMessage ?: "نامشخص"}"
            }
        }
    }

    fun addCustomTransponder(
        satelliteId: String,
        frequencyMhz: Int,
        polarization: String,
        symbolRateKbps: Int,
        noteFa: String
    ) {
        viewModelScope.launch {
            transponderDao.insert(
                TransponderEntity(
                    satelliteId = satelliteId,
                    frequencyMhz = frequencyMhz,
                    polarization = polarization.uppercase(),
                    symbolRateKbps = symbolRateKbps,
                    noteFa = noteFa
                )
            )
            _toastMessage.value = "فرکانس $frequencyMhz $polarization $symbolRateKbps ذخیره شد"
        }
    }

    fun deleteCustomTransponder(tp: TransponderItem) {
        if (!tp.isCustom || tp.id <= 0L) return
        viewModelScope.launch {
            transponderDao.delete(
                TransponderEntity(
                    id = tp.id,
                    satelliteId = tp.satelliteId,
                    frequencyMhz = tp.frequencyMhz,
                    polarization = tp.polarization,
                    symbolRateKbps = tp.symbolRateKbps,
                    fec = tp.fec,
                    noteFa = tp.noteFa
                )
            )
        }
    }

    fun setBufferProfile(profile: BufferProfile) {
        viewModelScope.launch { prefsRepo.setBufferProfile(profile) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoReconnect(enabled) }
    }

    fun setHighPerfWifiLock(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHighPerfWifiLock(enabled) }
    }

    fun setSignalPollInterval(intervalMs: Long) {
        viewModelScope.launch { prefsRepo.setSignalPollIntervalMs(intervalMs) }
    }

    fun setSignalBeeperEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setSignalBeeperEnabled(enabled) }
    }

    fun setRooftopHighContrast(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setRooftopHighContrast(enabled) }
    }

    fun setSelectedCity(cityName: String) {
        viewModelScope.launch { prefsRepo.setSelectedCity(cityName) }
    }

    fun setSelectedSatellite(satId: String) {
        viewModelScope.launch { prefsRepo.setSelectedSatellite(satId) }
    }

    override fun onCleared() {
        super.onCleared()
        stopSignalPolling()
        audioBeeper.release()
        playerManager.release()
    }
}
