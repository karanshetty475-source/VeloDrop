package com.example.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.network.PeerDevice
import com.example.core.network.TransferSessionState
import com.example.data.DeviceKind
import com.example.ui.components.IncomingOfferDialog
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LiveTransferScreen
import com.example.ui.screens.NearbyDevicesScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.QrPairingScreen
import com.example.ui.screens.ReceiveFilesScreen
import com.example.ui.screens.SendFilesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.TransferCompleteScreen
import com.example.viewmodel.AlterSendViewModel

object Routes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val SEND = "send"
    const val DEVICES = "devices"
    const val QR = "qr"
    const val RECEIVE = "receive"
    const val TRANSFER = "transfer"
    const val COMPLETE = "complete"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
}

private data class TopLevelDest(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val topLevelDestinations = listOf(
    TopLevelDest(Routes.HOME, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home),
    TopLevelDest(Routes.DEVICES, R.string.nav_devices, Icons.Rounded.Devices, Icons.Outlined.Devices),
    TopLevelDest(Routes.HISTORY, R.string.nav_history, Icons.Rounded.History, Icons.Outlined.History),
    TopLevelDest(Routes.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings),
)

@Composable
fun AlterSendRoot(viewModel: AlterSendViewModel) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showChrome = currentRoute in topLevelDestinations.map { it.route }

    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val peers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val isDiscovering by viewModel.isDiscovering.collectAsStateWithLifecycle()
    val isReceiving by viewModel.isReceiving.collectAsStateWithLifecycle()
    val listeningPort by viewModel.listeningPort.collectAsStateWithLifecycle()
    val localIp by viewModel.localIp.collectAsStateWithLifecycle()
    val selectedFiles by viewModel.selectedFiles.collectAsStateWithLifecycle()
    val pairingInfo by viewModel.pairingInfo.collectAsStateWithLifecycle()
    val pendingInvite by viewModel.pendingScannedInvite.collectAsStateWithLifecycle()
    val transferState by viewModel.transferState.collectAsStateWithLifecycle()
    val recentHistory by viewModel.recentHistory.collectAsStateWithLifecycle()
    val filteredHistory by viewModel.filteredHistory.collectAsStateWithLifecycle()
    val historyFilter by viewModel.historyFilter.collectAsStateWithLifecycle()
    val trustedDevices by viewModel.trustedDevices.collectAsStateWithLifecycle()
    val uiMessage by viewModel.uiMessage.collectAsStateWithLifecycle()
    val lastCompleted by viewModel.lastCompletedSummary.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiMessage) {
        uiMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearUiMessage()
        }
    }

    // Drive navigation from the real transfer state machine
    LaunchedEffect(transferState) {
        when (transferState) {
            is TransferSessionState.Connecting,
            is TransferSessionState.Transferring,
            is TransferSessionState.Verifying,
            -> {
                if (currentRoute != Routes.TRANSFER && currentRoute != Routes.SPLASH) {
                    navController.navigate(Routes.TRANSFER) { launchSingleTop = true }
                }
            }
            is TransferSessionState.WaitingForApproval -> {
                val waiting = transferState as TransferSessionState.WaitingForApproval
                if (!waiting.isReceiver && currentRoute != Routes.TRANSFER) {
                    navController.navigate(Routes.TRANSFER) { launchSingleTop = true }
                }
            }
            is TransferSessionState.Completed -> {
                if (currentRoute != Routes.COMPLETE && currentRoute != Routes.SPLASH) {
                    navController.navigate(Routes.COMPLETE) {
                        popUpTo(Routes.HOME) { saveState = false }
                        launchSingleTop = true
                    }
                }
            }
            else -> Unit
        }
    }

    fun navigateTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 720.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showChrome && !useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = backStack?.destination?.hierarchy?.any { it.route == dest.route } == true
                                val destLabel = stringResource(dest.labelRes)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = destLabel,
                                        )
                                    },
                                    label = { Text(destLabel) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag("nav_${dest.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (showChrome && useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = backStack?.destination?.hierarchy?.any { it.route == dest.route } == true
                            val destLabel = stringResource(dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTab(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = destLabel,
                                    )
                                },
                                label = { Text(destLabel) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.SPLASH,
                    ) {
                        composable(Routes.SPLASH) {
                            SplashScreen(
                                onFinished = {
                                    val next = if (prefs.onboardingCompleted) Routes.HOME else Routes.ONBOARDING
                                    navController.navigate(next) {
                                        popUpTo(Routes.SPLASH) { inclusive = true }
                                    }
                                },
                            )
                        }

                        composable(Routes.ONBOARDING) {
                            OnboardingScreen(
                                onFinish = {
                                    viewModel.completeOnboarding()
                                    navController.navigate(Routes.HOME) {
                                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                                    }
                                },
                            )
                        }

                        composable(Routes.HOME) {
                            HomeScreen(
                                prefs = prefs,
                                localIp = localIp,
                                isDiscovering = isDiscovering,
                                isReceiving = isReceiving,
                                nearbyPeers = peers,
                                recentHistory = recentHistory,
                                shortFingerprint = viewModel.shortFingerprint(),
                                onSendFiles = { navController.navigate(Routes.SEND) },
                                onReceiveFiles = { navController.navigate(Routes.RECEIVE) },
                                onOpenDevices = { navigateTab(Routes.DEVICES) },
                                onOpenQrPairing = { navController.navigate(Routes.QR) },
                                onOpenHistory = { navigateTab(Routes.HISTORY) },
                                onOpenSettings = { navigateTab(Routes.SETTINGS) },
                                onPeerClick = { peer ->
                                    if (selectedFiles.isEmpty()) {
                                        navController.navigate(Routes.SEND)
                                    } else {
                                        viewModel.sendToPeer(peer)
                                    }
                                },
                            )
                        }

                        composable(Routes.SEND) {
                            SendFilesScreen(
                                selectedFiles = selectedFiles,
                                onAddUris = viewModel::addFilesFromUris,
                                onAddFolder = viewModel::addFolderTree,
                                onRemoveFile = viewModel::removeSelectedFile,
                                onClearAll = viewModel::clearSelectedFiles,
                                onSelectRecipient = { navigateTab(Routes.DEVICES) },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Routes.DEVICES) {
                            NearbyDevicesScreen(
                                peers = peers,
                                isDiscovering = isDiscovering,
                                stagedFileCount = selectedFiles.size,
                                stagedTotalBytes = selectedFiles.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                                localIp = localIp,
                                onStartDiscovery = viewModel::startDiscovery,
                                onRefreshDiscovery = viewModel::refreshDiscovery,
                                onStopDiscovery = viewModel::stopDiscovery,
                                onOpenQrPairing = { navController.navigate(Routes.QR) },
                                onPeerSelected = { peer ->
                                    if (selectedFiles.isEmpty()) {
                                        navController.navigate(Routes.SEND)
                                    } else {
                                        viewModel.sendToPeer(peer)
                                    }
                                },
                                onManualConnect = { host, port, code ->
                                    val peer = viewModel.confirmManualOrQrConnect(host, port, code)
                                    if (peer != null) {
                                        if (selectedFiles.isEmpty()) {
                                            navController.navigate(Routes.SEND)
                                        } else {
                                            viewModel.sendToPeer(peer)
                                        }
                                    }
                                },
                            )
                        }

                        composable(Routes.QR) {
                            QrPairingScreen(
                                deviceName = prefs.deviceName,
                                pairingInfo = pairingInfo,
                                pendingInvite = pendingInvite,
                                onEnsureInvite = viewModel::rotatePairingInvite,
                                onRotateInvite = viewModel::rotatePairingInvite,
                                onQrScanned = viewModel::handleQrPayload,
                                onConfirmInvite = { invite ->
                                    viewModel.dismissScannedInvite()
                                    val peer = PeerDevice(
                                        id = "qr-${invite.sessionId}",
                                        name = invite.deviceName,
                                        host = invite.host,
                                        port = invite.port,
                                        kind = invite.kind,
                                        fingerprint = invite.fingerprint,
                                        isManualInvite = true,
                                    )
                                    if (selectedFiles.isEmpty()) {
                                        navController.navigate(Routes.SEND)
                                    } else {
                                        viewModel.sendToPeer(peer)
                                    }
                                },
                                onDismissInvite = viewModel::dismissScannedInvite,
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Routes.RECEIVE) {
                            ReceiveFilesScreen(
                                deviceName = prefs.deviceName,
                                localIp = localIp,
                                listeningPort = listeningPort,
                                isReceiving = isReceiving,
                                pairingInfo = pairingInfo,
                                autoAcceptTrustedOnly = prefs.autoAcceptTrustedOnly,
                                onToggleReceive = viewModel::setReceiveMode,
                                onRotateCode = viewModel::rotatePairingInvite,
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Routes.TRANSFER) {
                            LiveTransferScreen(
                                state = transferState,
                                localDeviceName = prefs.deviceName,
                                onTogglePause = viewModel::togglePauseTransfer,
                                onCancel = viewModel::cancelTransfer,
                                onDismissToHome = {
                                    viewModel.resetTransferState()
                                    navigateTab(Routes.HOME)
                                },
                            )
                        }

                        composable(Routes.COMPLETE) {
                            val summary = lastCompleted
                            if (summary != null) {
                                TransferCompleteScreen(
                                    summary = summary,
                                    onOpenFile = { viewModel.openFile(summary.lastFileUri, summary.primaryMimeType) },
                                    onShareAgain = {
                                        viewModel.resetTransferState()
                                        navController.navigate(Routes.SEND)
                                    },
                                    onReturnHome = {
                                        viewModel.resetTransferState()
                                        viewModel.clearSelectedFiles()
                                        navigateTab(Routes.HOME)
                                    },
                                )
                            } else {
                                LaunchedEffect(Unit) { navigateTab(Routes.HOME) }
                            }
                        }

                        composable(Routes.HISTORY) {
                            HistoryScreen(
                                records = filteredHistory,
                                filter = historyFilter,
                                onFilterChange = viewModel::setHistoryFilter,
                                onDeleteItem = viewModel::deleteHistoryItem,
                                onClearAll = viewModel::clearHistory,
                                onOpenRecord = { rec ->
                                    if (!rec.lastFileUri.isNullOrBlank()) {
                                        viewModel.openFile(rec.lastFileUri, rec.primaryMimeType)
                                    }
                                },
                            )
                        }

                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                prefs = prefs,
                                systemDeviceName = viewModel.systemDeviceName,
                                localFingerprint = viewModel.localFingerprint,
                                trustedDevices = trustedDevices,
                                onUpdateDeviceName = viewModel::updateDeviceName,
                                onResetDeviceName = viewModel::resetDeviceNameToSystem,
                                onUpdateAvatarId = viewModel::updateAvatarId,
                                onUpdateTheme = viewModel::updateThemeMode,
                                onToggleAutoAcceptTrusted = viewModel::updateAutoAcceptTrustedOnly,
                                onUpdateChunkSizeKb = viewModel::updateChunkSizeKb,
                                onUpdateDownloadFolder = viewModel::updateDownloadTree,
                                onRemoveTrustedDevice = viewModel::removeTrustedDevice,
                            )
                        }
                    }
                }
            }
        }
    }

    // Explicit receiver approval gate — never auto-accepts unknown senders
    val waiting = transferState as? TransferSessionState.WaitingForApproval
    if (waiting != null && waiting.isReceiver && waiting.incomingOffer != null) {
        IncomingOfferDialog(
            offer = waiting.incomingOffer,
            onAccept = { trust -> viewModel.respondToIncomingOffer(accept = true, trustSender = trust) },
            onDecline = { viewModel.respondToIncomingOffer(accept = false, trustSender = false) },
        )
    }
}
