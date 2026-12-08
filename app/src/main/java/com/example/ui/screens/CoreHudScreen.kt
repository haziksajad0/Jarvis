package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.GEMINI_LIVE_MODEL
import com.example.ai.JarvisActionType
import com.example.ai.JarvisCommandAction
import com.example.data.db.ExecutionLogEntity
import com.example.data.preferences.JarvisSettings
import com.example.data.preferences.VoiceInteractionMode
import com.example.device.CapturedNotification
import com.example.device.DeviceTelemetry
import com.example.device.HardwareSensorAndSimState
import com.example.ui.components.ArcReactorCore
import com.example.ui.components.HudGlassCard
import com.example.ui.components.HudStatusDot
import com.example.ui.theme.CriticalCrimson
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.ReactorCyan
import com.example.ui.theme.TacticalAmber
import com.example.viewmodel.CoreVisualState

private data class QuickHudAction(
    val label: String,
    val icon: ImageVector,
    val testTag: String,
    val action: JarvisCommandAction
)

@Composable
fun CoreHudScreen(
    telemetry: DeviceTelemetry,
    hardwareState: HardwareSensorAndSimState,
    settings: JarvisSettings,
    coreState: CoreVisualState,
    amplitude: Float,
    partialTranscript: String,
    activeModelName: String,
    voiceServiceRunning: Boolean,
    microphoneActive: Boolean,
    voiceServiceLabel: String,
    recentLogs: List<ExecutionLogEntity>,
    notifications: List<CapturedNotification>,
    onCoreClick: () -> Unit,
    onStopVoice: () -> Unit,
    onVoiceModeChange: (VoiceInteractionMode) -> Unit,
    onQuickAction: (JarvisCommandAction) -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenComms: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusText = when (coreState) {
        CoreVisualState.STANDBY -> stringResource(R.string.status_standby)
        CoreVisualState.LISTENING -> stringResource(R.string.status_listening)
        CoreVisualState.THINKING -> stringResource(R.string.status_thinking)
        CoreVisualState.SPEAKING -> stringResource(R.string.status_speaking)
        CoreVisualState.LIVE_CONNECTING -> stringResource(R.string.status_live_connecting)
        CoreVisualState.LIVE_ACTIVE -> stringResource(R.string.status_live_active)
        CoreVisualState.AWAITING_AUTH -> stringResource(R.string.status_awaiting_auth)
        CoreVisualState.ERROR -> "LINK INTERRUPTED"
    }

    val modeSubtitle = if (settings.voiceMode == VoiceInteractionMode.LIVE_API) {
        "LIVE DUPLEX • $GEMINI_LIVE_MODEL (${settings.liveVoiceName})"
    } else {
        "COMMAND ENGINE • $activeModelName (${settings.language.label})"
    }

    val quickActions = listOf(
        QuickHudAction(
            "WhatsApp",
            Icons.Default.Chat,
            "quick_whatsapp",
            JarvisCommandAction(JarvisActionType.OPEN_APP, target = "WhatsApp", summary = "Open WhatsApp")
        ),
        QuickHudAction(
            "Instagram",
            Icons.Default.CameraAlt,
            "quick_instagram",
            JarvisCommandAction(JarvisActionType.OPEN_APP, target = "Instagram", summary = "Open Instagram")
        ),
        QuickHudAction(
            "Maps",
            Icons.Default.Map,
            "quick_maps",
            JarvisCommandAction(JarvisActionType.OPEN_APP, target = "Google Maps", summary = "Open Google Maps")
        ),
        QuickHudAction(
            "YouTube",
            Icons.Default.VideoLibrary,
            "quick_youtube",
            JarvisCommandAction(JarvisActionType.OPEN_APP, target = "YouTube", summary = "Open YouTube")
        ),
        QuickHudAction(
            "Camera",
            Icons.Default.CameraAlt,
            "quick_camera",
            JarvisCommandAction(JarvisActionType.OPEN_CAMERA, target = "PHOTO", summary = "Open Camera")
        ),
        QuickHudAction(
            "Contacts",
            Icons.Default.Contacts,
            "quick_contacts",
            JarvisCommandAction(JarvisActionType.OPEN_CONTACTS, summary = "Open Contacts")
        ),
        QuickHudAction(
            "Alerts",
            Icons.Default.NotificationsActive,
            "quick_notifications",
            JarvisCommandAction(JarvisActionType.READ_NOTIFICATIONS, summary = "Read notifications")
        ),
        QuickHudAction(
            "Calendar",
            Icons.Default.Event,
            "quick_calendar",
            JarvisCommandAction(JarvisActionType.CREATE_CALENDAR_EVENT, target = "Quick Event", summary = "Create Calendar event")
        ),
        QuickHudAction(
            "Media",
            Icons.Default.PlayArrow,
            "quick_media",
            JarvisCommandAction(JarvisActionType.MEDIA_CONTROL, target = "PLAY_PAUSE", summary = "Toggle Media Playback")
        ),
        QuickHudAction(
            "Wi-Fi",
            Icons.Default.SettingsInputAntenna,
            "quick_wifi",
            JarvisCommandAction(JarvisActionType.CONNECT_WIFI, summary = "Open Wi-Fi Connectivity")
        ),
        QuickHudAction(
            "Bluetooth",
            Icons.Default.Bluetooth,
            "quick_bluetooth",
            JarvisCommandAction(JarvisActionType.CONNECT_BLUETOOTH, summary = "Connect Bluetooth Device")
        ),
        QuickHudAction(
            "Smart Home",
            Icons.Default.Home,
            "quick_smarthome",
            JarvisCommandAction(JarvisActionType.OPEN_APP, target = "Google Home", summary = "Open Smart Home")
        )
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Telemetry Header: Clock + Device Status
        item {
            HudGlassCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = ReactorCyan.copy(alpha = 0.35f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "J.A.R.V.I.S. // OS 15",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = telemetry.timeFormatted,
                            style = MaterialTheme.typography.displayMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = telemetry.dateFormatted,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        HudStatusDot(
                            color = when {
                                microphoneActive -> EmeraldOnline
                                voiceServiceRunning -> TacticalAmber
                                else -> ReactorCyan
                            },
                            label = when {
                                microphoneActive -> "MIC ACTIVE"
                                voiceServiceRunning -> "SVC STANDBY"
                                else -> "MIC IDLE"
                            }
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = telemetry.deviceModel.take(18),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = telemetry.androidRelease,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = "${hardwareState.sim.carrierName.take(12)} • ${hardwareState.sim.networkGeneration.take(10)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hardwareState.sim.simStateLabel == "SIM Ready") EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Battery & Radio Telemetry Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val battColor = when {
                        telemetry.batteryPercent <= 20 -> CriticalCrimson
                        telemetry.isCharging -> EmeraldOnline
                        else -> ReactorCyan
                    }
                    Icon(
                        imageVector = if (telemetry.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                        contentDescription = "Battery level",
                        tint = battColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "POWER ${telemetry.batteryPercent}% • ${String.format("%.1f", telemetry.batteryTempCelsius)}°C",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (telemetry.isCharging) "CHARGING" else telemetry.batteryHealthLabel.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = battColor
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { telemetry.batteryPercent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp),
                            color = battColor,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Wifi,
                        contentDescription = "Wi-Fi connectivity",
                        tint = if (telemetry.wifiConnected) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(22.dp)
                            .clickable {
                                onQuickAction(
                                    JarvisCommandAction(JarvisActionType.CONNECT_WIFI, summary = "Open Wi-Fi Connectivity")
                                )
                            }
                    )
                    Icon(
                        imageVector = Icons.Default.Bluetooth,
                        contentDescription = "Bluetooth connectivity",
                        tint = if (telemetry.bluetoothEnabled) ReactorCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(22.dp)
                            .clickable {
                                onQuickAction(
                                    JarvisCommandAction(JarvisActionType.CONNECT_BLUETOOTH, summary = "Open Bluetooth Control")
                                )
                            }
                    )
                }
            }
        }

        // Permission Prompt Banner if Microphone isn't granted yet
        if (!telemetry.permissions.recordAudio) {
            item {
                HudGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = TacticalAmber.copy(alpha = 0.6f),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "MICROPHONE AUTHORIZATION NEEDED",
                                style = MaterialTheme.typography.labelMedium,
                                color = TacticalAmber
                            )
                            Text(
                                text = "Grant audio access to enable Gemini Live Voice and speech commands.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onRequestMicPermission,
                            modifier = Modifier.testTag("grant_mic_button")
                        ) {
                            Text("Enable")
                        }
                    }
                }
            }
        }

        // Dual Voice Mode Selector + Central Arc Reactor Core
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = settings.voiceMode == VoiceInteractionMode.LIVE_API,
                        onClick = { onVoiceModeChange(VoiceInteractionMode.LIVE_API) },
                        label = { Text(stringResource(R.string.mode_live_voice)) },
                        modifier = Modifier.testTag("mode_live_voice_chip"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    FilterChip(
                        selected = settings.voiceMode == VoiceInteractionMode.CLASSIC_COMMAND,
                        onClick = { onVoiceModeChange(VoiceInteractionMode.CLASSIC_COMMAND) },
                        label = { Text(stringResource(R.string.mode_command)) },
                        modifier = Modifier.testTag("mode_command_chip"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                ArcReactorCore(
                    visualState = coreState,
                    amplitude = amplitude,
                    statusLabel = statusText,
                    modeSubtitle = modeSubtitle,
                    onCoreClick = onCoreClick
                )

                AnimatedVisibility(visible = partialTranscript.isNotBlank()) {
                    Text(
                        text = "\"$partialTranscript\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                AnimatedVisibility(
                    visible = coreState == CoreVisualState.LIVE_ACTIVE ||
                        coreState == CoreVisualState.LISTENING ||
                        coreState == CoreVisualState.SPEAKING
                ) {
                    Button(
                        onClick = onStopVoice,
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .testTag("stop_voice_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.StopCircle,
                            contentDescription = stringResource(R.string.cd_stop_voice),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Terminate Audio Link")
                    }
                }

                if (voiceServiceRunning) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Foreground Service: $voiceServiceLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldOnline
                    )
                }
            }
        }

        // Quick Tactical Command Matrix
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "QUICK CONTROL MATRIX",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "OPEN COMMS >",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .testTag("open_comms_link")
                            .clickable(onClick = onOpenComms)
                            .padding(vertical = 4.dp, horizontal = 6.dp)
                    )
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(quickActions) { qa ->
                        Surface(
                            modifier = Modifier
                                .testTag(qa.testTag)
                                .clickable { onQuickAction(qa.action) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(86.dp)
                                    .padding(vertical = 12.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = qa.icon,
                                    contentDescription = qa.label,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = qa.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Recent Activity & Buffered Notifications Summary
        item {
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "TELEMETRY & ACTION LOG",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (notifications.isNotEmpty()) {
                    Text(
                        text = "Buffered Notifications (${notifications.size}): ${notifications.first().appLabel} — ${notifications.first().title}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
                if (recentLogs.isEmpty()) {
                    Text(
                        text = "No actions executed yet. Tap the Arc Reactor Core or ask JARVIS to open an app, set an alarm, or message a contact.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    recentLogs.take(4).forEach { log ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "• ${log.actionSummary}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = log.status,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (log.status) {
                                    "EXECUTED" -> EmeraldOnline
                                    "CANCELLED", "PERMISSION REQUIRED", "APPLICATION NOT INSTALLED" -> TacticalAmber
                                    else -> CriticalCrimson
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
