package com.example.device

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PermissionHealth(
    val recordAudio: Boolean = false,
    val postNotifications: Boolean = true,
    val bluetoothConnect: Boolean = true,
    val bluetoothScan: Boolean = true,
    val readPhoneState: Boolean = false,
    val readContacts: Boolean = false,
    val camera: Boolean = false,
    val notificationListener: Boolean = false,
    val accessibilityService: Boolean = false,
    val batteryOptimizationExempt: Boolean = false
)

data class DeviceTelemetry(
    val timeFormatted: String = "00:00:00",
    val dateFormatted: String = "STANDBY",
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val batteryTempCelsius: Float = 28.0f,
    val batteryHealthLabel: String = "Nominal",
    val wifiConnected: Boolean = false,
    val hasInternetConnection: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val deviceModel: String = "${Build.MANUFACTURER.uppercase()} ${Build.MODEL}",
    val androidRelease: String = "Android ${Build.VERSION.RELEASE}",
    val permissions: PermissionHealth = PermissionHealth()
) {
    fun toAiSummary(): String {
        val screenPart = if (JarvisAccessibilityBridge.isServiceActive()) {
            " | Screen: ${JarvisAccessibilityBridge.screenSnapshot.value.toCompactSummary()}"
        } else {
            ""
        }
        return "Time: $timeFormatted ($dateFormatted) | Battery: $batteryPercent% (${if (isCharging) "Charging" else "Discharging"}, ${batteryTempCelsius}°C) | Wi-Fi: ${if (wifiConnected) "Connected" else "Offline"} | Bluetooth: ${if (bluetoothEnabled) "On" else "Off"} | Device: $deviceModel ($androidRelease)$screenPart"
    }
}

class DeviceTelemetryMonitor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val dateFormatter = SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault())

    private val _telemetry = MutableStateFlow(DeviceTelemetry())
    val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

    private var batteryReceiverRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            updateBatteryFromIntent(intent)
        }
    }

    init {
        registerBatteryReceiver()
        refreshSystemSnapshot()
        startClockTicker()
    }

    private fun registerBatteryReceiver() {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = runCatching { context.registerReceiver(batteryReceiver, filter) }.getOrNull()
        batteryReceiverRegistered = true
        if (sticky != null) {
            updateBatteryFromIntent(sticky)
        }
    }

    private fun updateBatteryFromIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val percent = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else 100
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280)
        val healthInt = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_GOOD)
        val healthLabel = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Optimal"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheating"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "High Voltage"
            else -> "Nominal"
        }

        _telemetry.value = _telemetry.value.copy(
            batteryPercent = percent.coerceIn(0, 100),
            isCharging = charging,
            batteryTempCelsius = tempTenths / 10f,
            batteryHealthLabel = healthLabel
        )
    }

    private fun startClockTicker() {
        scope.launch {
            var tick = 0
            while (isActive) {
                val now = Date()
                val current = _telemetry.value
                _telemetry.value = current.copy(
                    timeFormatted = timeFormatter.format(now),
                    dateFormatted = dateFormatter.format(now).uppercase()
                )
                if (tick % 5 == 0) {
                    refreshSystemSnapshot()
                }
                tick++
                delay(1000L)
            }
        }
    }

    fun refreshSystemSnapshot() {
        val wifi = isWifiConnected()
        val internet = hasActiveInternet()
        val bt = isBluetoothOn()
        val perms = readPermissionHealth()
        _telemetry.value = _telemetry.value.copy(
            wifiConnected = wifi,
            hasInternetConnection = internet,
            bluetoothEnabled = bt,
            permissions = perms
        )
    }

    fun hasActiveInternet(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }

    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun isBluetoothOn(): Boolean {
        return runCatching {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            bm?.adapter?.isEnabled == true
        }.getOrDefault(false)
    }

    fun readPermissionHealth(): PermissionHealth {
        val mic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val btConnect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val btScan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val phoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        val contacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

        val cameraPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        val enabledListeners = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                .orEmpty()
        }.getOrDefault("")
        val listenerComponent = ComponentName(
            context,
            JarvisNotificationListenerService::class.java
        ).flattenToString()
        val notifListenerEnabled = enabledListeners.contains(listenerComponent) ||
            enabledListeners.contains(context.packageName)

        val enabledAcc = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
        }.getOrDefault("")
        val accComponent = ComponentName(
            context,
            JarvisAccessibilityService::class.java
        ).flattenToString()
        val accessibilityEnabled = JarvisAccessibilityBridge.isServiceActive() ||
            enabledAcc.contains(accComponent) ||
            enabledAcc.contains(JarvisAccessibilityService::class.java.simpleName)

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryExempt = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

        return PermissionHealth(
            recordAudio = mic,
            postNotifications = notif,
            bluetoothConnect = btConnect,
            bluetoothScan = btScan,
            readPhoneState = phoneState,
            readContacts = contacts,
            camera = cameraPerm,
            notificationListener = notifListenerEnabled,
            accessibilityService = accessibilityEnabled,
            batteryOptimizationExempt = batteryExempt
        )
    }

    fun release() {
        if (batteryReceiverRegistered) {
            runCatching { context.unregisterReceiver(batteryReceiver) }
            batteryReceiverRegistered = false
        }
    }
}
