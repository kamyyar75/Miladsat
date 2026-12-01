package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.AddEditReceiverDialog
import com.example.ui.screens.ChannelsPlayerScreen
import com.example.ui.screens.QuickConnectModal
import com.example.ui.screens.ReceiverTopBar
import com.example.ui.screens.ReceiversSettingsScreen
import com.example.ui.screens.RemoteScreen
import com.example.ui.screens.SettingsAndDiagnosticsSheet
import com.example.ui.screens.SignalMeterScreen
import com.example.ui.theme.BroadcastEmerald
import com.example.ui.theme.DishProTheme
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.SatLinkViewModel

private sealed class NavDestination(
    val route: String,
    val labelFa: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    data object Hub : NavDestination(
        route = "hub",
        labelFa = "رسیور من",
        selectedIcon = Icons.Filled.Router,
        unselectedIcon = Icons.Outlined.Router,
        testTag = "nav_receivers"
    )
    data object LiveTv : NavDestination(
        route = "live_tv",
        labelFa = "تلویزیون زنده",
        selectedIcon = Icons.Filled.LiveTv,
        unselectedIcon = Icons.Outlined.LiveTv,
        testTag = "nav_channels"
    )
    data object Remote : NavDestination(
        route = "remote",
        labelFa = "کنترل",
        selectedIcon = Icons.Filled.SettingsRemote,
        unselectedIcon = Icons.Outlined.SettingsRemote,
        testTag = "nav_remote"
    )
    data object Finder : NavDestination(
        route = "finder",
        labelFa = "دیش و سیگنال",
        selectedIcon = Icons.Filled.Sensors,
        unselectedIcon = Icons.Outlined.Sensors,
        testTag = "nav_signal"
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DishProTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    DishProRootApp()
                }
            }
        }
    }
}

@Composable
fun DishProRootApp(
    viewModel: SatLinkViewModel = viewModel()
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: NavDestination.Hub.route

    val connectionStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val savedReceivers by viewModel.savedReceivers.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val activeChannels by viewModel.activeChannels.collectAsStateWithLifecycle()
    val channels by viewModel.filteredChannels.collectAsStateWithLifecycle()
    val searchQuery by viewModel.channelSearchQuery.collectAsStateWithLifecycle()
    val channelFilter by viewModel.channelFilter.collectAsStateWithLifecycle()
    val isRefreshingChannels by viewModel.isRefreshingChannels.collectAsStateWithLifecycle()
    val signalTelemetry by viewModel.signalTelemetry.collectAsStateWithLifecycle()
    val signalHistory by viewModel.signalHistory.collectAsStateWithLifecycle()
    val signalErrorFa by viewModel.signalErrorFa.collectAsStateWithLifecycle()
    val selectedSatellite by viewModel.selectedSatellite.collectAsStateWithLifecycle()
    val transponders by viewModel.transpondersForSelectedSat.collectAsStateWithLifecycle()
    val selectedCity by viewModel.selectedCity.collectAsStateWithLifecycle()
    val targetAngles by viewModel.targetDishAngles.collectAsStateWithLifecycle()
    val compassReading by viewModel.compassReading.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val lastKeySent by viewModel.lastRemoteKeySent.collectAsStateWithLifecycle()
    val diagnosticNote by viewModel.diagnosticNote.collectAsStateWithLifecycle()
    val isRunningDiagnostics by viewModel.isRunningDiagnostics.collectAsStateWithLifecycle()
    val currentReceiverChannel by viewModel.currentReceiverChannel.collectAsStateWithLifecycle()

    var showQuickConnect by remember { mutableStateOf(false) }
    var showAddReceiverDialog by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(toastMessage) {
        val msg = toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    val destinations = remember {
        listOf(
            NavDestination.Hub,
            NavDestination.LiveTv,
            NavDestination.Remote,
            NavDestination.Finder
        )
    }

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = ObsidianCanvas,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = ObsidianSurface,
                        tonalElevation = 0.dp
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.labelFa
                                    )
                                },
                                label = {
                                    Text(
                                        text = dest.labelFa,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = BroadcastEmerald,
                                    selectedTextColor = BroadcastEmerald,
                                    indicatorColor = SlateCard,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = ObsidianSurface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.labelFa
                                    )
                                },
                                label = { Text(dest.labelFa) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = BroadcastEmerald,
                                    selectedTextColor = BroadcastEmerald,
                                    indicatorColor = SlateCard,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    ReceiverTopBar(
                        connectionStatus = connectionStatus,
                        playerState = playerState,
                        currentReceiverChannel = currentReceiverChannel,
                        onOpenQuickConnect = { showQuickConnect = true },
                        onOpenSettings = { showSettingsSheet = true },
                        onDisconnect = { viewModel.disconnectReceiver() }
                    )

                    Box(modifier = Modifier.weight(1f)) {
                        NavHost(
                            navController = navController,
                            startDestination = NavDestination.Hub.route
                        ) {
                            composable(NavDestination.Hub.route) {
                                ReceiversSettingsScreen(
                                    connectionStatus = connectionStatus,
                                    savedReceivers = savedReceivers,
                                    scanProgress = scanProgress,
                                    currentReceiverChannel = currentReceiverChannel,
                                    channelCount = activeChannels.size,
                                    diagnosticNote = diagnosticNote,
                                    isRunningDiagnostics = isRunningDiagnostics,
                                    onRunDiagnostics = viewModel::runProtocolDiagnostics,
                                    onStartScan = viewModel::startLanScan,
                                    onOpenAddManual = { showAddReceiverDialog = true },
                                    onConnectSaved = viewModel::connectToReceiver,
                                    onConnectDiscovered = viewModel::connectToDiscoveredDevice,
                                    onDisconnect = viewModel::disconnectReceiver,
                                    onDeleteSaved = viewModel::deleteReceiver,
                                    onGoToLiveTv = { navigateTo(NavDestination.LiveTv.route) },
                                    onGoToRemote = { navigateTo(NavDestination.Remote.route) },
                                    onGoToSignalMeter = { navigateTo(NavDestination.Finder.route) },
                                    onOpenSettingsSheet = { showSettingsSheet = true }
                                )
                            }
                            composable(NavDestination.LiveTv.route) {
                                ChannelsPlayerScreen(
                                    connectionStatus = connectionStatus,
                                    channels = channels,
                                    searchQuery = searchQuery,
                                    selectedFilter = channelFilter,
                                    isRefreshing = isRefreshingChannels,
                                    playerState = playerState,
                                    bufferProfile = settings.bufferProfile,
                                    lastStreamUrl = settings.lastStreamUrl,
                                    diagnosticNote = diagnosticNote,
                                    isRunningDiagnostics = isRunningDiagnostics,
                                    currentReceiverChannel = currentReceiverChannel,
                                    exoPlayerProvider = viewModel::getExoPlayer,
                                    onSearchChange = viewModel::updateChannelSearch,
                                    onFilterChange = viewModel::updateChannelFilter,
                                    onRefreshChannels = viewModel::refreshChannels,
                                    onPlayChannel = viewModel::zapAndPlayChannel,
                                    onZapOnly = viewModel::zapOnReceiverOnly,
                                    onToggleFavorite = viewModel::toggleChannelFavorite,
                                    onPlayDirectUrl = { url -> viewModel.playDirectStreamUrl(url) },
                                    onTogglePlayPause = viewModel::togglePlayPause,
                                    onToggleMute = viewModel::toggleMuteStream,
                                    onStopStream = viewModel::stopStream,
                                    onBufferProfileChange = viewModel::setBufferProfile,
                                    onWatchCurrentReceiverChannel = viewModel::watchCurrentReceiverChannel,
                                    onSwitchReceiverChannelDelta = viewModel::switchReceiverChannelDelta,
                                    onRunDiagnostics = viewModel::runProtocolDiagnostics,
                                    onOpenQuickConnect = { showQuickConnect = true }
                                )
                            }
                            composable(NavDestination.Remote.route) {
                                RemoteScreen(
                                    connectionStatus = connectionStatus,
                                    currentReceiverChannel = currentReceiverChannel,
                                    lastKeySent = lastKeySent,
                                    onSendKey = viewModel::sendRemoteKey,
                                    onOpenQuickConnect = { showQuickConnect = true }
                                )
                            }
                            composable(NavDestination.Finder.route) {
                                SignalMeterScreen(
                                    connectionStatus = connectionStatus,
                                    telemetry = signalTelemetry,
                                    history = signalHistory,
                                    signalErrorFa = signalErrorFa,
                                    diagnosticNote = diagnosticNote,
                                    isRunningDiagnostics = isRunningDiagnostics,
                                    beeperEnabled = settings.signalBeeperEnabled,
                                    rooftopMode = settings.rooftopHighContrast,
                                    selectedSatellite = selectedSatellite,
                                    transponders = transponders,
                                    selectedCity = selectedCity,
                                    targetAngles = targetAngles,
                                    compassReading = compassReading,
                                    onStartPolling = viewModel::startSignalPolling,
                                    onStopPolling = viewModel::stopSignalPolling,
                                    onToggleBeeper = viewModel::setSignalBeeperEnabled,
                                    onToggleRooftopMode = viewModel::setRooftopHighContrast,
                                    onSelectSatellite = viewModel::setSelectedSatellite,
                                    onTuneTransponder = viewModel::tuneTransponder,
                                    onAddCustomTransponder = viewModel::addCustomTransponder,
                                    onDeleteCustomTransponder = viewModel::deleteCustomTransponder,
                                    onSelectCity = viewModel::setSelectedCity,
                                    onRunDiagnostics = viewModel::runProtocolDiagnostics,
                                    onOpenQuickConnect = { showQuickConnect = true }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettingsSheet) {
        SettingsAndDiagnosticsSheet(
            settings = settings,
            diagnosticNote = diagnosticNote,
            isRunningDiagnostics = isRunningDiagnostics,
            onDismiss = { showSettingsSheet = false },
            onBufferProfileChange = viewModel::setBufferProfile,
            onAutoReconnectChange = viewModel::setAutoReconnect,
            onWifiLockChange = viewModel::setHighPerfWifiLock,
            onPollIntervalChange = viewModel::setSignalPollInterval,
            onRunDiagnostics = viewModel::runProtocolDiagnostics
        )
    }

    if (showQuickConnect) {
        QuickConnectModal(
            savedReceivers = savedReceivers,
            connectionStatus = connectionStatus,
            onDismiss = { showQuickConnect = false },
            onConnectSaved = viewModel::connectToReceiver,
            onOpenAddNew = { showAddReceiverDialog = true },
            onGoToScanner = {
                navigateTo(NavDestination.Hub.route)
                viewModel.startLanScan()
            }
        )
    }

    if (showAddReceiverDialog) {
        AddEditReceiverDialog(
            onDismiss = { showAddReceiverDialog = false },
            onSaveAndConnect = { name, ip, ctrlPort, strmPort, proto, streamUrl ->
                showAddReceiverDialog = false
                viewModel.saveAndConnectReceiver(name, ip, ctrlPort, strmPort, proto, streamUrl)
            }
        )
    }
}
