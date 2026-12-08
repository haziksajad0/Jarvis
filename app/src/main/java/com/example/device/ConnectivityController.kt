package com.example.device

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BluetoothDeviceInfo(
    val name: String,
    val address: String,
    val isBonded: Boolean,
    val isConnected: Boolean,
    val categoryLabel: String
)

data class ConnectivityState(
    val wifiEnabled: Boolean = false,
    val wifiConnected: Boolean = false,
    val wifiStatusLabel: String = "Checking Wi-Fi...",
    val bluetoothSupported: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val hasBluetoothConnect: Boolean = false,
    val hasBluetoothScan: Boolean = false,
    val isScanningBluetooth: Boolean = false,
    val pairedDevices: List<BluetoothDeviceInfo> = emptyList(),
    val discoveredDevices: List<BluetoothDeviceInfo> = emptyList(),
    val lastStatusMessage: String = ""
)

/**
 * Real Android 12–15 Wi-Fi & Bluetooth connectivity controller.
 * - Wi-Fi: Reads real transport state, launches native Android Internet Connectivity panel,
 *   and connects to specific SSID + password networks via Settings.ACTION_WIFI_ADD_NETWORKS (API 30+).
 * - Bluetooth: Reads real bonded devices + live A2DP/Headset profile connections, scans nearby
 *   devices via BluetoothAdapter.startDiscovery() with BLUETOOTH_SCAN (neverForLocation),
 *   initiates real pairing via createBond(), and launches official Android Bluetooth enable/settings flows.
 */
class ConnectivityController(private val context: Context) {

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager?.adapter
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager: ConnectivityManager? =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _state = MutableStateFlow(ConnectivityState())
    val state: StateFlow<ConnectivityState> = _state.asStateFlow()

    private val discoveredByAddress = linkedMapOf<String, BluetoothDeviceInfo>()
    private val connectedAddresses = mutableSetOf<String>()

    private var a2dpProxy: BluetoothProfile? = null
    private var headsetProxy: BluetoothProfile? = null
    private var receiverRegistered = false

    private val profileListener = object : BluetoothProfile.ServiceListener {
        @SuppressLint("MissingPermission")
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile == BluetoothProfile.A2DP) a2dpProxy = proxy
            if (profile == BluetoothProfile.HEADSET) headsetProxy = proxy
            refreshConnectedProfiles()
            refreshState()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) a2dpProxy = null
            if (profile == BluetoothProfile.HEADSET) headsetProxy = null
            refreshConnectedProfiles()
            refreshState()
        }
    }

    private val btReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    if (!hasBluetoothConnectPermission()) return
                    val device: BluetoothDevice? =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        }
                    if (device != null) {
                        val address = device.address ?: return
                        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
                            ?: "Bluetooth Device ($address)"
                        val bonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
                        if (!bonded) {
                            discoveredByAddress[address] = BluetoothDeviceInfo(
                                name = name,
                                address = address,
                                isBonded = false,
                                isConnected = false,
                                categoryLabel = classifyDevice(device)
                            )
                            _state.value = _state.value.copy(
                                discoveredDevices = discoveredByAddress.values.toList()
                            )
                        }
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _state.value = _state.value.copy(
                        isScanningBluetooth = false,
                        lastStatusMessage = if (discoveredByAddress.isEmpty()) {
                            "Bluetooth scan finished. No new unpaired devices found nearby."
                        } else {
                            "Bluetooth scan finished. Found ${discoveredByAddress.size} nearby device(s)."
                        }
                    )
                }
                BluetoothAdapter.ACTION_STATE_CHANGED,
                BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                BluetoothDevice.ACTION_ACL_CONNECTED,
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    refreshConnectedProfiles()
                    refreshState()
                }
            }
        }
    }

    init {
        registerReceivers()
        bindBluetoothProfiles()
        refreshState()
    }

    private fun registerReceivers() {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                btReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }
    }

    private fun bindBluetoothProfiles() {
        val adapter = bluetoothAdapter ?: return
        runCatching {
            adapter.getProfileProxy(context, profileListener, BluetoothProfile.A2DP)
            adapter.getProfileProxy(context, profileListener, BluetoothProfile.HEADSET)
        }
    }

    fun hasBluetoothConnectPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasBluetoothScanPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    private fun refreshConnectedProfiles() {
        connectedAddresses.clear()
        if (!hasBluetoothConnectPermission()) return
        runCatching {
            a2dpProxy?.connectedDevices?.forEach { it.address?.let { addr -> connectedAddresses.add(addr) } }
            headsetProxy?.connectedDevices?.forEach { it.address?.let { addr -> connectedAddresses.add(addr) } }
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshState() {
        val wifiEnabled = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)
        val wifiCaps = runCatching {
            val active = connectivityManager?.activeNetwork ?: return@runCatching null
            connectivityManager.getNetworkCapabilities(active)
        }.getOrNull()
        val wifiConnected = wifiCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val hasInternet = wifiCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

        val wifiLabel = when {
            wifiConnected && hasInternet -> "Connected to Wi-Fi (Internet Ready)"
            wifiConnected -> "Connected to Wi-Fi (Local / No Internet)"
            wifiEnabled -> "Wi-Fi On (Not Connected)"
            else -> "Wi-Fi Off"
        }

        val adapter = bluetoothAdapter
        val btSupported = adapter != null
        val btEnabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        val hasConnect = hasBluetoothConnectPermission()
        val hasScan = hasBluetoothScanPermission()

        refreshConnectedProfiles()

        val paired = if (btSupported && btEnabled && hasConnect) {
            runCatching {
                adapter?.bondedDevices.orEmpty().map { dev ->
                    val addr = dev.address.orEmpty()
                    val name = dev.name?.takeIf { it.isNotBlank() } ?: "Paired Device ($addr)"
                    BluetoothDeviceInfo(
                        name = name,
                        address = addr,
                        isBonded = true,
                        isConnected = connectedAddresses.contains(addr),
                        categoryLabel = classifyDevice(dev)
                    )
                }.sortedWith(compareByDescending<BluetoothDeviceInfo> { it.isConnected }.thenBy { it.name.lowercase() })
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        _state.value = _state.value.copy(
            wifiEnabled = wifiEnabled,
            wifiConnected = wifiConnected,
            wifiStatusLabel = wifiLabel,
            bluetoothSupported = btSupported,
            bluetoothEnabled = btEnabled,
            hasBluetoothConnect = hasConnect,
            hasBluetoothScan = hasScan,
            pairedDevices = paired
        )
    }

    /**
     * Connects to a specific Wi-Fi network using Android's official Save & Connect dialog
     * (Settings.ACTION_WIFI_ADD_NETWORKS on Android 11–15), or opens the native Internet
     * Connectivity panel when no SSID is provided.
     */
    fun connectToWifiNetwork(ssid: String, password: String): CommandExecutionOutcome {
        val cleanSsid = ssid.trim()
        if (cleanSsid.isBlank()) {
            return openWifiConnectivityPanel()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return try {
                val suggestionBuilder = WifiNetworkSuggestion.Builder()
                    .setSsid(cleanSsid)
                if (password.isNotBlank()) {
                    suggestionBuilder.setWpa2Passphrase(password)
                }
                val suggestion = suggestionBuilder.build()
                val bundle = Bundle().apply {
                    putParcelableArrayList(
                        Settings.EXTRA_WIFI_NETWORK_LIST,
                        arrayListOf(suggestion)
                    )
                }
                val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS).apply {
                    putExtras(bundle)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                val msg = "Opened Android Wi-Fi Save & Connect dialog for \"$cleanSsid\"."
                _state.value = _state.value.copy(lastStatusMessage = msg)
                CommandExecutionOutcome(
                    status = ActionExecutionStatus.EXECUTED,
                    message = msg,
                    spokenFeedback = "Please confirm saving and connecting to $cleanSsid on screen."
                )
            } catch (e: Exception) {
                // Fallback to Wi-Fi settings if OEM omits ACTION_WIFI_ADD_NETWORKS
                val fallback = openWifiConnectivityPanel()
                CommandExecutionOutcome(
                    status = fallback.status,
                    message = "Opened Wi-Fi settings for \"$cleanSsid\" (${e.localizedMessage ?: "system fallback"})."
                )
            }
        }

        return openWifiConnectivityPanel()
    }

    fun openWifiConnectivityPanel(): CommandExecutionOutcome {
        val primary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

        val launched = runCatching {
            context.startActivity(primary)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            }.getOrDefault(false)
        }

        return if (launched) {
            val msg = "Opened Android Wi-Fi & Internet connectivity panel."
            _state.value = _state.value.copy(lastStatusMessage = msg)
            CommandExecutionOutcome(ActionExecutionStatus.EXECUTED, msg)
        } else {
            CommandExecutionOutcome(ActionExecutionStatus.FAILED, "Could not open Android Wi-Fi settings.")
        }
    }

    fun requestEnableBluetooth(): CommandExecutionOutcome {
        if (bluetoothAdapter == null) {
            return CommandExecutionOutcome(ActionExecutionStatus.FAILED, "Bluetooth hardware is not available on this device.")
        }
        if (!hasBluetoothConnectPermission()) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "BLUETOOTH_CONNECT permission is required on Android 12–15 to enable Bluetooth.",
                spokenFeedback = "Please grant Bluetooth permission in Systems settings first."
            )
        }
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            val msg = "Opened Android Bluetooth activation prompt."
            _state.value = _state.value.copy(lastStatusMessage = msg)
            CommandExecutionOutcome(ActionExecutionStatus.EXECUTED, msg)
        }.getOrElse {
            openBluetoothSettings()
        }
    }

    fun openBluetoothSettings(): CommandExecutionOutcome {
        return runCatching {
            context.startActivity(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            val msg = "Opened Android Bluetooth settings."
            _state.value = _state.value.copy(lastStatusMessage = msg)
            CommandExecutionOutcome(ActionExecutionStatus.EXECUTED, msg)
        }.getOrElse {
            CommandExecutionOutcome(ActionExecutionStatus.FAILED, "Could not open Bluetooth settings.")
        }
    }

    @SuppressLint("MissingPermission")
    fun startBluetoothScan(): CommandExecutionOutcome {
        val adapter = bluetoothAdapter
            ?: return CommandExecutionOutcome(ActionExecutionStatus.FAILED, "Bluetooth hardware is not supported on this device.")

        if (!hasBluetoothScanPermission() || !hasBluetoothConnectPermission()) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "BLUETOOTH_SCAN and BLUETOOTH_CONNECT permissions are required to scan nearby Bluetooth devices.",
                spokenFeedback = "Please grant Bluetooth Scan and Connect permissions first."
            )
        }

        if (!adapter.isEnabled) {
            requestEnableBluetooth()
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.FAILED,
                message = "Bluetooth is currently OFF. Enable Bluetooth first, then scan again."
            )
        }

        return try {
            if (adapter.isDiscovering) {
                adapter.cancelDiscovery()
            }
            discoveredByAddress.clear()
            val started = adapter.startDiscovery()
            _state.value = _state.value.copy(
                isScanningBluetooth = started,
                discoveredDevices = emptyList(),
                lastStatusMessage = if (started) "Scanning for nearby Bluetooth devices..." else "Android declined Bluetooth scan."
            )
            if (started) {
                CommandExecutionOutcome(
                    status = ActionExecutionStatus.EXECUTED,
                    message = "Started scanning for nearby Bluetooth devices."
                )
            } else {
                CommandExecutionOutcome(
                    status = ActionExecutionStatus.FAILED,
                    message = "Bluetooth discovery could not start."
                )
            }
        } catch (e: SecurityException) {
            CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "Bluetooth scan permission denied: ${e.localizedMessage ?: "Permission required"}."
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(
                status = ActionExecutionStatus.FAILED,
                message = "Bluetooth scan failed: ${e.localizedMessage ?: "Unknown error"}."
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBluetoothScan() {
        if (hasBluetoothScanPermission()) {
            runCatching {
                if (bluetoothAdapter?.isDiscovering == true) {
                    bluetoothAdapter?.cancelDiscovery()
                }
            }
        }
        _state.value = _state.value.copy(isScanningBluetooth = false)
    }

    @SuppressLint("MissingPermission")
    fun pairOrConnectBluetoothDevice(queryOrAddress: String): CommandExecutionOutcome {
        val adapter = bluetoothAdapter
            ?: return CommandExecutionOutcome(ActionExecutionStatus.FAILED, "Bluetooth is not supported on this device.")

        if (!hasBluetoothConnectPermission()) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "BLUETOOTH_CONNECT permission is required to connect to Bluetooth devices.",
                spokenFeedback = "Please grant Bluetooth permission first."
            )
        }

        if (!adapter.isEnabled) {
            return requestEnableBluetooth()
        }

        val query = queryOrAddress.trim()
        if (query.isBlank()) {
            return openBluetoothSettings()
        }

        refreshState()

        // 1. Check already-paired devices first
        val pairedMatch = _state.value.pairedDevices.firstOrNull {
            it.address.equals(query, ignoreCase = true) ||
                it.name.equals(query, ignoreCase = true) ||
                it.name.lowercase().contains(query.lowercase())
        }
        if (pairedMatch != null) {
            if (pairedMatch.isConnected) {
                val msg = "${pairedMatch.name} is already connected via Bluetooth."
                _state.value = _state.value.copy(lastStatusMessage = msg)
                return CommandExecutionOutcome(ActionExecutionStatus.EXECUTED, msg, msg)
            }
            // Android 12–15 requires system Bluetooth UI to switch/connect A2DP/Headset audio profiles
            val opened = openBluetoothSettings()
            val msg = "Found paired device \"${pairedMatch.name}\". Opened Bluetooth settings to complete audio connection."
            _state.value = _state.value.copy(lastStatusMessage = msg)
            return CommandExecutionOutcome(
                status = opened.status,
                message = msg,
                spokenFeedback = "Tap ${pairedMatch.name} in Bluetooth settings to connect."
            )
        }

        // 2. Check discovered unpaired devices and trigger real Android pairing (createBond)
        val discoveredMatch = _state.value.discoveredDevices.firstOrNull {
            it.address.equals(query, ignoreCase = true) ||
                it.name.equals(query, ignoreCase = true) ||
                it.name.lowercase().contains(query.lowercase())
        }
        if (discoveredMatch != null) {
            return try {
                stopBluetoothScan()
                val remote = adapter.getRemoteDevice(discoveredMatch.address)
                val bondingStarted = remote.createBond()
                if (bondingStarted) {
                    val msg = "Initiated Bluetooth pairing with \"${discoveredMatch.name}\". Confirm the pairing prompt."
                    _state.value = _state.value.copy(lastStatusMessage = msg)
                    CommandExecutionOutcome(
                        status = ActionExecutionStatus.EXECUTED,
                        message = msg,
                        spokenFeedback = "Pairing with ${discoveredMatch.name}. Please confirm on screen."
                    )
                } else {
                    CommandExecutionOutcome(
                        status = ActionExecutionStatus.FAILED,
                        message = "Could not start pairing with \"${discoveredMatch.name}\"."
                    )
                }
            } catch (e: Exception) {
                CommandExecutionOutcome(
                    status = ActionExecutionStatus.FAILED,
                    message = "Bluetooth pairing error: ${e.localizedMessage ?: "Unknown error"}."
                )
            }
        }

        // 3. Direct MAC address fallback
        if (BluetoothAdapter.checkBluetoothAddress(query.uppercase())) {
            return try {
                stopBluetoothScan()
                val remote = adapter.getRemoteDevice(query.uppercase())
                if (remote.createBond()) {
                    CommandExecutionOutcome(
                        ActionExecutionStatus.EXECUTED,
                        "Initiated Bluetooth pairing with $query."
                    )
                } else {
                    openBluetoothSettings()
                }
            } catch (e: Exception) {
                CommandExecutionOutcome(ActionExecutionStatus.FAILED, "Bluetooth connect failed: ${e.localizedMessage}")
            }
        }

        // Device not found yet -> start scan if permitted, or open Bluetooth settings
        if (hasBluetoothScanPermission()) {
            startBluetoothScan()
            val msg = "\"$query\" was not in paired devices. Started scanning nearby Bluetooth devices."
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.EXECUTED,
                message = msg,
                spokenFeedback = "I didn't see $query in paired devices, so I started scanning nearby Bluetooth devices."
            )
        }
        return openBluetoothSettings()
    }

    @SuppressLint("MissingPermission")
    private fun classifyDevice(device: BluetoothDevice): String {
        val major = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
        return when (major) {
            BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio"
            BluetoothClass.Device.Major.PHONE -> "Phone"
            BluetoothClass.Device.Major.COMPUTER -> "Computer"
            BluetoothClass.Device.Major.WEARABLE -> "Wearable"
            BluetoothClass.Device.Major.PERIPHERAL -> "Peripheral"
            else -> "Bluetooth"
        }
    }

    fun release() {
        stopBluetoothScan()
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(btReceiver) }
            receiverRegistered = false
        }
        val adapter = bluetoothAdapter
        if (adapter != null) {
            runCatching { a2dpProxy?.let { adapter.closeProfileProxy(BluetoothProfile.A2DP, it) } }
            runCatching { headsetProxy?.let { adapter.closeProfileProxy(BluetoothProfile.HEADSET, it) } }
        }
    }
}
