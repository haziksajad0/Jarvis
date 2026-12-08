package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.components.ActionAuthorizationDialog
import com.example.ui.components.MemoryApprovalDialog
import com.example.ui.screens.CommsScreen
import com.example.ui.screens.CoreHudScreen
import com.example.ui.screens.RoutinesScreen
import com.example.ui.screens.SystemsScreen
import com.example.viewmodel.JarvisViewModel

const val ROUTE_CORE = "core_hud"
const val ROUTE_COMMS = "comms_chat"
const val ROUTE_ROUTINES = "routines_hub"
const val ROUTE_SYSTEMS = "systems_settings"

private data class JarvisNavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun JarvisApp(
    viewModel: JarvisViewModel = viewModel()
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val connectivityState by viewModel.connectivityState.collectAsStateWithLifecycle()
    val hardwareState by viewModel.hardwareState.collectAsStateWithLifecycle()
    val coreState by viewModel.coreVisualState.collectAsStateWithLifecycle()
    val amplitude by viewModel.reactorAmplitude.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val lastModel by viewModel.lastActiveModel.collectAsStateWithLifecycle()
    val voiceServiceRunning by viewModel.voiceServiceRunning.collectAsStateWithLifecycle()
    val microphoneActive by viewModel.isMicrophoneActive.collectAsStateWithLifecycle()
    val voiceServiceLabel by viewModel.voiceServiceLabel.collectAsStateWithLifecycle()
    val recentLogs by viewModel.recentLogs.collectAsStateWithLifecycle()
    val capturedNotifications by viewModel.capturedNotifications.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val messages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val isThinking by viewModel.isThinking.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val isListeningStt by viewModel.isListeningStt.collectAsStateWithLifecycle()
    val liveVoiceState by viewModel.liveVoiceState.collectAsStateWithLifecycle()
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val smartHomeEndpoints by viewModel.smartHomeEndpoints.collectAsStateWithLifecycle()
    val availableTtsVoices by viewModel.availableTtsVoices.collectAsStateWithLifecycle()
    val pendingAction by viewModel.pendingAction.collectAsStateWithLifecycle()
    val pendingMemory by viewModel.pendingMemory.collectAsStateWithLifecycle()
    val banner by viewModel.banner.collectAsStateWithLifecycle()

    val runtimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    val requestMicPermissions = {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        runtimePermissionsLauncher.launch(perms)
    }

    val requestBluetoothPermissions = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runtimePermissionsLauncher.launch(
                arrayOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN
                )
            )
        } else {
            viewModel.refreshPermissions()
        }
    }

    val requestPhoneStatePermission = {
        runtimePermissionsLauncher.launch(arrayOf(Manifest.permission.READ_PHONE_STATE))
    }

    val requestAllRuntimePermissions = {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
        }.toTypedArray()
        runtimePermissionsLauncher.launch(perms)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(banner) {
        val current = banner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = current.message,
            duration = SnackbarDuration.Short
        )
        viewModel.dismissBanner()
    }

    val destinations = remember {
        listOf(
            JarvisNavDestination(ROUTE_CORE, R.string.nav_core, Icons.Filled.Hub, Icons.Outlined.Hub, "nav_core"),
            JarvisNavDestination(ROUTE_COMMS, R.string.nav_comms, Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline, "nav_comms"),
            JarvisNavDestination(ROUTE_ROUTINES, R.string.nav_routines, Icons.Filled.Bolt, Icons.Outlined.Bolt, "nav_routines"),
            JarvisNavDestination(ROUTE_SYSTEMS, R.string.nav_systems, Icons.Filled.Tune, Icons.Outlined.Tune, "nav_systems")
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_CORE

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Subtle holographic HUD grid backdrop
        Image(
            painter = painterResource(id = R.drawable.img_hud_backdrop_1796652185400),
            contentDescription = stringResource(R.string.cd_hud_backdrop),
            contentScale = ContentScale.Crop,
            alpha = 0.55f,
            modifier = Modifier.fillMaxSize()
        )

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = {
                    SnackbarHost(hostState = snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            tonalElevation = 4.dp
                        ) {
                            destinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(dest.labelRes),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    modifier = Modifier.testTag(dest.testTag),
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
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
                    if (useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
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
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_CORE,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 720.dp)
                        ) {
                            composable(ROUTE_CORE) {
                                CoreHudScreen(
                                    telemetry = telemetry,
                                    hardwareState = hardwareState,
                                    settings = settings,
                                    coreState = coreState,
                                    amplitude = amplitude,
                                    partialTranscript = partialTranscript,
                                    activeModelName = lastModel,
                                    voiceServiceRunning = voiceServiceRunning,
                                    microphoneActive = microphoneActive,
                                    voiceServiceLabel = voiceServiceLabel,
                                    recentLogs = recentLogs,
                                    notifications = capturedNotifications,
                                    onCoreClick = {
                                        if (!telemetry.permissions.recordAudio) {
                                            requestMicPermissions()
                                        } else {
                                            viewModel.handleCoreButtonPress()
                                        }
                                    },
                                    onStopVoice = viewModel::stopAllVoiceActivity,
                                    onVoiceModeChange = viewModel::setVoiceMode,
                                    onQuickAction = viewModel::executeQuickAction,
                                    onRequestMicPermission = requestMicPermissions,
                                    onOpenComms = { navigateTo(ROUTE_COMMS) }
                                )
                            }

                            composable(ROUTE_COMMS) {
                                CommsScreen(
                                    sessions = sessions,
                                    activeSessionId = activeSessionId,
                                    messages = messages,
                                    isThinking = isThinking,
                                    streamingReply = streamingReply,
                                    isListeningStt = isListeningStt,
                                    liveVoiceState = liveVoiceState,
                                    onSelectSession = viewModel::selectSession,
                                    onNewSession = viewModel::startNewSession,
                                    onDeleteSession = viewModel::deleteSession,
                                    onSendPrompt = viewModel::sendUserPrompt,
                                    onVoiceCommandClick = {
                                        if (!telemetry.permissions.recordAudio) {
                                            requestMicPermissions()
                                        } else if (isListeningStt) {
                                            viewModel.stopAllVoiceActivity()
                                        } else {
                                            viewModel.startClassicVoiceCapture()
                                        }
                                    },
                                    onToggleLiveVoice = {
                                        if (!telemetry.permissions.recordAudio) {
                                            requestMicPermissions()
                                        } else {
                                            viewModel.toggleLiveVoiceSession()
                                        }
                                    }
                                )
                            }

                            composable(ROUTE_ROUTINES) {
                                RoutinesScreen(
                                    routines = routines,
                                    recentLogs = recentLogs,
                                    onRunRoutine = viewModel::executeRoutine,
                                    onToggleRoutine = viewModel::toggleRoutineEnabled,
                                    onDeleteRoutine = viewModel::deleteRoutine,
                                    onCreateRoutine = viewModel::createRoutine
                                )
                            }

                            composable(ROUTE_SYSTEMS) {
                                SystemsScreen(
                                    settings = settings,
                                    telemetry = telemetry,
                                    connectivityState = connectivityState,
                                    hardwareState = hardwareState,
                                    memories = memories,
                                    smartHomeEndpoints = smartHomeEndpoints,
                                    availableTtsVoices = availableTtsVoices,
                                    onConnectWifi = viewModel::connectToWifiNetwork,
                                    onOpenWifiPanel = viewModel::openWifiConnectivityPanel,
                                    onEnableBluetooth = {
                                        if (!connectivityState.hasBluetoothConnect) {
                                            requestBluetoothPermissions()
                                        } else {
                                            viewModel.requestEnableBluetooth()
                                        }
                                    },
                                    onOpenBluetoothSettings = viewModel::openBluetoothSettings,
                                    onScanBluetooth = {
                                        if (!connectivityState.hasBluetoothScan || !connectivityState.hasBluetoothConnect) {
                                            requestBluetoothPermissions()
                                        } else if (connectivityState.isScanningBluetooth) {
                                            viewModel.stopBluetoothScan()
                                        } else {
                                            viewModel.startBluetoothScan()
                                        }
                                    },
                                    onConnectBluetoothDevice = { addressOrName ->
                                        if (!connectivityState.hasBluetoothConnect) {
                                            requestBluetoothPermissions()
                                        } else {
                                            viewModel.pairOrConnectBluetoothDevice(addressOrName)
                                        }
                                    },
                                    onToggleShakeToWake = viewModel::setShakeToWakeEnabled,
                                    onRequestSimPermission = requestPhoneStatePermission,
                                    onSpeedChange = viewModel::setTtsSpeed,
                                    onPitchChange = viewModel::setTtsPitch,
                                    onVolumeChange = viewModel::setTtsVolume,
                                    onPreferMaleChange = viewModel::setPreferMaleVoice,
                                    onSelectTtsVoice = viewModel::setPreferredTtsVoice,
                                    onSelectLiveVoice = viewModel::setLiveVoiceName,
                                    onSelectLanguage = viewModel::setLanguage,
                                    onSelectPersonality = viewModel::setPersonalityPreset,
                                    onCustomPersonalityChange = viewModel::setCustomPersonalityPrompt,
                                    onWakeWordChange = viewModel::setWakeWord,
                                    onToggleWakeListening = { enable ->
                                        if (enable && !telemetry.permissions.recordAudio) {
                                            requestMicPermissions()
                                        } else {
                                            viewModel.setWakeListeningEnabled(enable)
                                        }
                                    },
                                    onToggleAutoSpeak = viewModel::setAutoSpeakReplies,
                                    onToggleBiometric = viewModel::setRequireBiometric,
                                    onTestVoice = viewModel::testJarvisVoice,
                                    onAddMemory = viewModel::addManualMemory,
                                    onDeleteMemory = viewModel::deleteMemory,
                                    onAddSmartHome = viewModel::addSmartHomeEndpoint,
                                    onDeleteSmartHome = viewModel::deleteSmartHomeEndpoint,
                                    onRequestPermissions = requestAllRuntimePermissions,
                                    onClearHistory = viewModel::clearAllConversations,
                                    onWipeAllData = viewModel::wipeAllLocalData,
                                    onShowMessage = { msg -> viewModel.showBanner(msg) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Global Sensitive Action Authorization Gate
    pendingAction?.let { pending ->
        ActionAuthorizationDialog(
            pending = pending,
            onApprove = viewModel::approvePendingAction,
            onCancel = viewModel::cancelPendingAction
        )
    }

    // Global User-Approved Memory Proposal Dialog
    pendingMemory?.let { proposal ->
        MemoryApprovalDialog(
            proposal = proposal,
            onApprove = viewModel::approvePendingMemory,
            onDismiss = viewModel::dismissPendingMemory
        )
    }
}
