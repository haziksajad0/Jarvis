package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.db.SmartHomeEndpointEntity
import com.example.data.db.UserMemoryEntity
import com.example.data.preferences.AssistantLanguage
import com.example.data.preferences.JarvisSettings
import com.example.data.preferences.PersonalityPreset
import com.example.device.BluetoothDeviceInfo
import com.example.device.ConnectivityState
import com.example.device.DeviceTelemetry
import com.example.device.HardwareSensorAndSimState
import com.example.ui.components.DeviceAuthHelper
import com.example.ui.components.HudGlassCard
import com.example.ui.theme.CriticalCrimson
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.ReactorCyan
import com.example.ui.theme.TacticalAmber
import com.example.voice.TtsVoiceOption

@Composable
fun SystemsScreen(
    settings: JarvisSettings,
    telemetry: DeviceTelemetry,
    connectivityState: ConnectivityState,
    hardwareState: HardwareSensorAndSimState,
    memories: List<UserMemoryEntity>,
    smartHomeEndpoints: List<SmartHomeEndpointEntity>,
    availableTtsVoices: List<TtsVoiceOption>,
    onConnectWifi: (String, String) -> Unit,
    onOpenWifiPanel: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onScanBluetooth: () -> Unit,
    onConnectBluetoothDevice: (String) -> Unit,
    onToggleShakeToWake: (Boolean) -> Unit,
    onRequestSimPermission: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onPreferMaleChange: (Boolean) -> Unit,
    onSelectTtsVoice: (String) -> Unit,
    onSelectLiveVoice: (String) -> Unit,
    onSelectLanguage: (AssistantLanguage) -> Unit,
    onSelectPersonality: (PersonalityPreset) -> Unit,
    onCustomPersonalityChange: (String) -> Unit,
    onWakeWordChange: (String) -> Unit,
    onToggleWakeListening: (Boolean) -> Unit,
    onToggleAutoSpeak: (Boolean) -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onTestVoice: () -> Unit,
    onAddMemory: (String, String, String) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onAddSmartHome: (String, String, String) -> Unit,
    onDeleteSmartHome: (Long) -> Unit,
    onRequestPermissions: () -> Unit,
    onClearHistory: () -> Unit,
    onWipeAllData: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showAddMemoryDialog by remember { mutableStateOf(false) }
    var showAddSmartHomeDialog by remember { mutableStateOf(false) }
    var showWipeConfirmDialog by remember { mutableStateOf(false) }
    var showWifiConnectDialog by remember { mutableStateOf(false) }
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var showNotificationDisclosure by remember { mutableStateOf(false) }
    var wakeWordDraft by remember(settings.wakeWord) { mutableStateOf(settings.wakeWord) }
    var customPersonaDraft by remember(settings.customPersonalityPrompt) {
        mutableStateOf(settings.customPersonalityPrompt)
    }

    val liveMaleVoices = listOf("Charon", "Fenrir", "Orus", "Puck")

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "SYSTEMS & SECURITY",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Wi-Fi & Bluetooth connections, voice synthesis, Gemini Live persona, approved memories, smart-home webhooks, and Android 15 privacy controls.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Real Wi-Fi & Bluetooth Connectivity Hub
        item {
            HudGlassCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = ReactorCyan.copy(alpha = 0.45f)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Wifi,
                        contentDescription = null,
                        tint = if (connectivityState.wifiConnected) EmeraldOnline else ReactorCyan
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "WI-FI & BLUETOOTH CONNECTIVITY",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                // Wi-Fi Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Wi-Fi Network",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = connectivityState.wifiStatusLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (connectivityState.wifiConnected) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showWifiConnectDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("connect_wifi_ssid_button")
                    ) {
                        Text("Connect Wi-Fi")
                    }
                    OutlinedButton(
                        onClick = onOpenWifiPanel,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_wifi_panel_button")
                    ) {
                        Text("Wi-Fi Panel")
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Bluetooth Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = if (connectivityState.isScanningBluetooth) Icons.Default.BluetoothSearching else Icons.Default.Bluetooth,
                            contentDescription = null,
                            tint = if (connectivityState.bluetoothEnabled) ReactorCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = "Bluetooth Devices",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when {
                                    !connectivityState.bluetoothSupported -> "Bluetooth unavailable on this device"
                                    !connectivityState.bluetoothEnabled -> "Bluetooth is Off"
                                    connectivityState.isScanningBluetooth -> "Scanning nearby Bluetooth devices..."
                                    else -> "Bluetooth On • ${connectivityState.pairedDevices.size} paired"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (connectivityState.bluetoothEnabled) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (connectivityState.isScanningBluetooth) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = ReactorCyan
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = if (connectivityState.bluetoothEnabled) onScanBluetooth else onEnableBluetooth,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bluetooth_primary_action_button")
                    ) {
                        Text(
                            when {
                                !connectivityState.bluetoothEnabled -> "Enable BT"
                                connectivityState.isScanningBluetooth -> "Stop Scan"
                                else -> "Scan Nearby"
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenBluetoothSettings,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_bluetooth_settings_button")
                    ) {
                        Text("BT Settings")
                    }
                }

                if (connectivityState.pairedDevices.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "PAIRED DEVICES (${connectivityState.pairedDevices.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    connectivityState.pairedDevices.take(6).forEach { dev ->
                        BluetoothDeviceRow(
                            device = dev,
                            actionLabel = if (dev.isConnected) "Connected" else "Connect",
                            onAction = { onConnectBluetoothDevice(dev.address) }
                        )
                    }
                }

                if (connectivityState.discoveredDevices.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "NEARBY DISCOVERED (${connectivityState.discoveredDevices.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = TacticalAmber
                    )
                    connectivityState.discoveredDevices.take(6).forEach { dev ->
                        BluetoothDeviceRow(
                            device = dev,
                            actionLabel = "Pair",
                            onAction = { onConnectBluetoothDevice(dev.address) }
                        )
                    }
                }

                if (connectivityState.lastStatusMessage.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = connectivityState.lastStatusMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Real SIM Card & Physical Hardware Sensors Panel
        item {
            val sim = hardwareState.sim
            val sensors = hardwareState.sensors
            HudGlassCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = EmeraldOnline.copy(alpha = 0.4f)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.SimCard,
                        contentDescription = null,
                        tint = EmeraldOnline
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "SIM CARD & HARDWARE SENSORS",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "${sim.simStateLabel} • ${sim.carrierName} (${sim.networkGeneration})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = buildString {
                        if (sim.simSlotsSummary.isNotBlank()) {
                            append(sim.simSlotsSummary)
                        } else {
                            append("Active SIMs: ${sim.activeSimCount}")
                        }
                        append(" • Mobile Data: ${if (sim.cellularDataActive) "Active" else "Standby"}")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!sim.hasPhoneStatePermission) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onRequestSimPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("grant_sim_permission_button")
                    ) {
                        Text("Grant SIM & 5G Radio Access")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Sensors,
                        contentDescription = null,
                        tint = ReactorCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "LIVE DEVICE SENSORS (${sensors.totalSensorsDetected} HARDWARE SENSORS)",
                        style = MaterialTheme.typography.labelMedium,
                        color = ReactorCyan
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Accelerometer: ${if (sensors.accelerometerAvailable) String.format("%.2f g", sensors.gForce) else "N/A"}  •  Light: ${if (sensors.lightAvailable) "${sensors.lightLux.toInt()} lux" else "N/A"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Proximity: ${if (sensors.proximityAvailable) (if (sensors.isProximityNear) "Near (${String.format("%.1f", sensors.proximityCm)} cm)" else "Clear") else "N/A"}  •  Compass: ${if (sensors.magnetometerAvailable) "${sensors.magneticFieldMicroTesla.toInt()} µT" else "N/A"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Shake Phone to Wake Jarvis", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Uses your phone's physical accelerometer sensor to trigger Jarvis voice listening.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = hardwareState.shakeToWakeEnabled,
                        onCheckedChange = onToggleShakeToWake,
                        modifier = Modifier.testTag("shake_to_wake_switch")
                    )
                }
            }
        }

        // Voice System Controls
        item {
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.RecordVoiceOver,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "VOICE & LANGUAGE ENGINE",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                Text("Language Support (EN / HI / UR)", style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AssistantLanguage.entries) { lang ->
                        FilterChip(
                            selected = settings.language == lang,
                            onClick = { onSelectLanguage(lang) },
                            label = { Text(lang.label) },
                            modifier = Modifier.testTag("lang_chip_${lang.name.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Gemini Live API Voice (Male Profiles)", style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(liveMaleVoices) { voice ->
                        FilterChip(
                            selected = settings.liveVoiceName.equals(voice, ignoreCase = true),
                            onClick = { onSelectLiveVoice(voice) },
                            label = { Text(voice) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Prefer Male Android TTS Voice", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.preferMaleVoice,
                        onCheckedChange = onPreferMaleChange
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-Speak Command Replies", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.autoSpeakReplies,
                        onCheckedChange = onToggleAutoSpeak
                    )
                }

                if (availableTtsVoices.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("On-Device TTS Voice Selection", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableTtsVoices.take(8)) { opt ->
                            FilterChip(
                                selected = settings.preferredTtsVoiceName == opt.name,
                                onClick = { onSelectTtsVoice(opt.name) },
                                label = { Text(opt.displayLabel) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Speech Speed: ${String.format("%.2fx", settings.ttsSpeed)}",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = settings.ttsSpeed,
                    onValueChange = onSpeedChange,
                    valueRange = 0.5f..2.0f,
                    modifier = Modifier.testTag("tts_speed_slider")
                )

                Text(
                    text = "Voice Pitch: ${String.format("%.2f", settings.ttsPitch)}",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = settings.ttsPitch,
                    onValueChange = onPitchChange,
                    valueRange = 0.6f..1.4f
                )

                Text(
                    text = "Voice Volume: ${(settings.ttsVolume * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = settings.ttsVolume,
                    onValueChange = onVolumeChange,
                    valueRange = 0.1f..1.0f,
                    modifier = Modifier.testTag("tts_volume_slider")
                )

                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onTestVoice,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("test_voice_button")
                ) {
                    Text("Test JARVIS Voice Output")
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Background Wake-Word Service", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Keeps listening when Jarvis is closed or the screen sleeps (with visible mic notification). If locked, Jarvis wakes the screen for Fingerprint/Face/PIN unlock and then executes your command.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.wakeListeningEnabled,
                        onCheckedChange = onToggleWakeListening,
                        modifier = Modifier.testTag("wake_listening_switch")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = wakeWordDraft,
                        onValueChange = { wakeWordDraft = it },
                        label = { Text("Wake Word") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { onWakeWordChange(wakeWordDraft) }) {
                        Text("Apply")
                    }
                }
            }
        }

        // Custom Personality
        item {
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Psychology,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "ASSISTANT PERSONALITY",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PersonalityPreset.entries) { preset ->
                        FilterChip(
                            selected = settings.personalityPreset == preset,
                            onClick = { onSelectPersonality(preset) },
                            label = { Text(preset.displayName) }
                        )
                    }
                }
                if (settings.personalityPreset == PersonalityPreset.CUSTOM) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customPersonaDraft,
                        onValueChange = { customPersonaDraft = it },
                        label = { Text("Custom Personality Instructions") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(onClick = {
                        onCustomPersonalityChange(customPersonaDraft)
                        onShowMessage("Custom personality saved.")
                    }) {
                        Text("Save Persona")
                    }
                }
            }
        }

        // Approved User Memories
        item {
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "APPROVED MEMORIES (${memories.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedButton(
                        onClick = { showAddMemoryDialog = true },
                        modifier = Modifier.testTag("add_memory_button")
                    ) {
                        Text("Add")
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (memories.isEmpty()) {
                    Text(
                        text = "No personal preferences saved. Tell JARVIS \"Remember that...\" or tap Add.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    memories.forEach { mem ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${mem.memoryKey} (${mem.category})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = mem.memoryValue,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(onClick = { onDeleteMemory(mem.id) }) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Delete memory",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Smart Home Endpoints
        item {
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "SMART HOME ENDPOINTS",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedButton(onClick = { showAddSmartHomeDialog = true }) {
                        Text("Add")
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Register local Home Assistant / IoT webhooks or launch Google Home & Mi Home directly.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                smartHomeEndpoints.forEach { ep ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${ep.deviceName} • ${ep.roomName}", style = MaterialTheme.typography.titleMedium)
                            Text(
                                ep.webhookUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteSmartHome(ep.id) }) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Remove smart home endpoint"
                            )
                        }
                    }
                }
            }
        }

        // Permissions & POCO M6 5G / Android 15 Battery Reliability
        item {
            val perms = telemetry.permissions
            HudGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "ANDROID 15 PERMISSIONS & BATTERY",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                PermissionRow(
                    title = "Microphone",
                    detail = "Voice commands, Gemini Live audio, and visible wake-word service",
                    granted = perms.recordAudio
                )
                PermissionRow(
                    title = "Notifications",
                    detail = "Visible foreground mic notification and scheduled reminders",
                    granted = perms.postNotifications
                )
                PermissionRow(
                    title = "Notification Reader Access",
                    detail = "Read incoming device notifications aloud on request",
                    granted = perms.notificationListener
                )
                PermissionRow(
                    title = "Accessibility Service (Assistive Control)",
                    detail = "Understand visible screen, navigate Home/Back/Recents, and perform authorized taps",
                    granted = perms.accessibilityService
                )
                PermissionRow(
                    title = "Contacts",
                    detail = "Resolve contact names when preparing calls or messages",
                    granted = perms.readContacts
                )
                PermissionRow(
                    title = "SIM & Cellular Radio State",
                    detail = "Read real SIM card readiness, carrier name, dual-SIM slots, and 5G/4G radio type",
                    granted = perms.readPhoneState
                )
                PermissionRow(
                    title = "Camera",
                    detail = "Authorize and launch camera capture intents",
                    granted = perms.camera
                )
                PermissionRow(
                    title = "Bluetooth Connect",
                    detail = "Read paired devices, enable Bluetooth, and pair devices on Android 12–15",
                    granted = perms.bluetoothConnect
                )
                PermissionRow(
                    title = "Bluetooth Scan",
                    detail = "Discover nearby Bluetooth devices without requiring GPS location",
                    granted = perms.bluetoothScan
                )
                PermissionRow(
                    title = "Background Services (POCO / HyperOS Battery)",
                    detail = "Disable battery restriction so voice listening keeps working when screen turns off",
                    granted = perms.batteryOptimizationExempt
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onRequestPermissions,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("request_runtime_perms_button")
                    ) {
                        Text("Grant Runtime")
                    }
                    OutlinedButton(
                        onClick = { showAccessibilityDisclosure = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_accessibility_settings_button")
                    ) {
                        Text("Accessibility")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showNotificationDisclosure = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_notif_listener_settings_button")
                    ) {
                        Text("Notif Access")
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_battery_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.BatteryAlert,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Battery")
                    }
                }
            }
        }

        // Security & Privacy Controls
        item {
            HudGlassCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = CriticalCrimson.copy(alpha = 0.4f)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = CriticalCrimson
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "PRIVACY & SECURITY",
                        style = MaterialTheme.typography.labelLarge,
                        color = CriticalCrimson
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "AI inference is secured via Firebase AI Logic & App Check (zero hardcoded API keys). All conversations & memories remain locally in Room Database on your device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Require Biometric / PIN for Data Wipe", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Uses Android device credentials before destructive privacy actions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.requireBiometricForSensitive,
                        onCheckedChange = onToggleBiometric
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onClearHistory,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("clear_history_button")
                    ) {
                        Text("Clear Chats")
                    }
                    Button(
                        onClick = { showWipeConfirmDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wipe_all_data_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = CriticalCrimson
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Wipe Local DB")
                    }
                }
            }
        }
    }

    if (showAddMemoryDialog) {
        AddMemoryDialog(
            onDismiss = { showAddMemoryDialog = false },
            onSave = { cat, key, value ->
                onAddMemory(cat, key, value)
                showAddMemoryDialog = false
            }
        )
    }

    if (showAddSmartHomeDialog) {
        AddSmartHomeDialog(
            onDismiss = { showAddSmartHomeDialog = false },
            onSave = { name, room, url ->
                onAddSmartHome(name, room, url)
                showAddSmartHomeDialog = false
            }
        )
    }

    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Accessibility Service Disclosure") },
            text = {
                Text(
                    "Jarvis AI uses the Android AccessibilityService API solely when you ask Jarvis to read the current screen, navigate Android screens (Back, Home, Recents, Notifications), scroll, or tap a visible button after your confirmation. Jarvis does not collect, store off-device, or share your screen content, passwords, or personal data, and you can disable this service at any time in Android Settings."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAccessibilityDisclosure = false
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        }
                    },
                    modifier = Modifier.testTag("agree_accessibility_disclosure_button")
                ) {
                    Text("Agree & Open Settings")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showAccessibilityDisclosure = false }) {
                    Text("Decline")
                }
            }
        )
    }

    if (showNotificationDisclosure) {
        AlertDialog(
            onDismissRequest = { showNotificationDisclosure = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Notification Access Disclosure") },
            text = {
                Text(
                    "Jarvis AI uses Android Notification Listener access solely to read your recent incoming notifications aloud when you explicitly ask. Notification summaries remain in temporary local memory on your phone and are never sold or uploaded without your voice/text request."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNotificationDisclosure = false
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        }
                    },
                    modifier = Modifier.testTag("agree_notif_disclosure_button")
                ) {
                    Text("Agree & Open Settings")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showNotificationDisclosure = false }) {
                    Text("Decline")
                }
            }
        )
    }

    if (showWifiConnectDialog) {
        ConnectWifiDialog(
            onDismiss = { showWifiConnectDialog = false },
            onConnect = { ssid, password ->
                onConnectWifi(ssid, password)
                showWifiConnectDialog = false
            }
        )
    }

    if (showWipeConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showWipeConfirmDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Wipe All Local Data?", color = CriticalCrimson) },
            text = {
                Text("This permanently deletes all conversation sessions, approved memories, execution logs, and smart-home webhooks stored on this phone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeConfirmDialog = false
                        DeviceAuthHelper.authenticateIfRequired(
                            context = context,
                            requireAuth = settings.requireBiometricForSensitive,
                            title = "Authorize JARVIS Privacy Wipe",
                            subtitle = "Confirm identity to erase local Room database",
                            onAuthorized = onWipeAllData,
                            onDenied = onShowMessage
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CriticalCrimson,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Erase Everything")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showWipeConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun PermissionRow(title: String, detail: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            contentDescription = if (granted) "Granted" else "Not granted",
            tint = if (granted) EmeraldOnline else TacticalAmber,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun AddMemoryDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var category by remember { mutableStateOf("PREFERENCE") }
    var key by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    val categories = listOf("PREFERENCE", "CONTACT_ALIAS", "FACT", "SMART_HOME")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Store User Memory") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("Title (e.g., Preferred Name)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("Details") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(category, key, value) },
                enabled = key.isNotBlank() && value.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AddSmartHomeDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("Living Room") }
    var url by remember { mutableStateOf("https://home.example.com/api/webhook/") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Add Smart Home Webhook") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Device Name (e.g., Desk Lamp)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Room") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Webhook URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, room, url) },
                enabled = name.isNotBlank() && url.isNotBlank()
            ) {
                Text("Register")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun BluetoothDeviceRow(
    device: BluetoothDeviceInfo,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${device.categoryLabel} • ${if (device.isConnected) "Connected" else if (device.isBonded) "Paired" else "Unpaired"}",
                style = MaterialTheme.typography.labelSmall,
                color = if (device.isConnected) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(onClick = onAction) {
            Text(actionLabel)
        }
    }
}

@Composable
private fun ConnectWifiDialog(
    onDismiss: () -> Unit,
    onConnect: (String, String) -> Unit
) {
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Connect to Wi-Fi Network") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter your Wi-Fi network name (SSID) and password. Android will open its secure Save & Connect prompt.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = ssid,
                    onValueChange = { ssid = it },
                    label = { Text("Wi-Fi Name (SSID)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wifi_ssid_input")
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password (leave blank if open)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wifi_password_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConnect(ssid, password) },
                enabled = ssid.isNotBlank(),
                modifier = Modifier.testTag("confirm_wifi_connect_button")
            ) {
                Text("Connect")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
