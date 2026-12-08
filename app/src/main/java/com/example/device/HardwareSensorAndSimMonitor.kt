package com.example.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.sqrt

data class SimRadioTelemetry(
    val simStateLabel: String = "Unknown",
    val carrierName: String = "Unavailable",
    val networkGeneration: String = "Unknown",
    val activeSimCount: Int = 0,
    val simSlotsSummary: String = "",
    val cellularDataActive: Boolean = false,
    val hasPhoneStatePermission: Boolean = false
)

data class PhysicalSensorTelemetry(
    val totalSensorsDetected: Int = 0,
    val accelerometerAvailable: Boolean = false,
    val gForce: Float = 1.0f,
    val lightAvailable: Boolean = false,
    val lightLux: Float = 0f,
    val proximityAvailable: Boolean = false,
    val isProximityNear: Boolean = false,
    val proximityCm: Float = 0f,
    val magnetometerAvailable: Boolean = false,
    val magneticFieldMicroTesla: Float = 0f,
    val gyroscopeAvailable: Boolean = false
)

data class HardwareSensorAndSimState(
    val sim: SimRadioTelemetry = SimRadioTelemetry(),
    val sensors: PhysicalSensorTelemetry = PhysicalSensorTelemetry(),
    val shakeToWakeEnabled: Boolean = false
) {
    fun toAiSummary(): String {
        val simPart = buildString {
            append("SIM: ${sim.simStateLabel}, Carrier: ${sim.carrierName}, Radio: ${sim.networkGeneration}")
            if (sim.simSlotsSummary.isNotBlank()) append(" (${sim.simSlotsSummary})")
            append(", Cellular Data: ${if (sim.cellularDataActive) "Active" else "Inactive"}")
        }
        val lightDesc = if (sensors.lightAvailable) "${sensors.lightLux.toInt()} lux" else "N/A"
        val proxDesc = if (sensors.proximityAvailable) {
            if (sensors.isProximityNear) "Near (${String.format("%.1f", sensors.proximityCm)}cm)" else "Clear"
        } else {
            "N/A"
        }
        val magDesc = if (sensors.magnetometerAvailable) "${sensors.magneticFieldMicroTesla.toInt()} µT" else "N/A"
        return "$simPart | Sensors (${sensors.totalSensorsDetected} total): G-Force=${String.format("%.2f", sensors.gForce)}g, Light=$lightDesc, Proximity=$proxDesc, Compass=$magDesc"
    }
}

/**
 * Connects Jarvis AI directly to the phone's real hardware sensors (SensorManager)
 * and SIM / cellular modem state (TelephonyManager & SubscriptionManager).
 * Never generates mock/simulated values; every field comes directly from Android hardware APIs.
 */
class HardwareSensorAndSimMonitor(private val context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val subscriptionManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
    private val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _state = MutableStateFlow(HardwareSensorAndSimState())
    val state: StateFlow<HardwareSensorAndSimState> = _state.asStateFlow()

    private val _shakeWakeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val shakeWakeEvents: SharedFlow<Unit> = _shakeWakeEvents.asSharedFlow()

    private var lastShakeTimeMs = 0L
    private var lastUiUpdateMs = 0L
    private var proximityMaxRange = 5f
    private var listenersRegistered = false

    init {
        registerHardwareSensors()
        refreshSimTelemetry()
    }

    private fun registerHardwareSensors() {
        val sm = sensorManager ?: return
        val allSensors = runCatching { sm.getSensorList(Sensor.TYPE_ALL) }.getOrDefault(emptyList())
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val light = sm.getDefaultSensor(Sensor.TYPE_LIGHT)
        val prox = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        proximityMaxRange = prox?.maximumRange ?: 5f

        _state.value = _state.value.copy(
            sensors = _state.value.sensors.copy(
                totalSensorsDetected = allSensors.size,
                accelerometerAvailable = accel != null,
                lightAvailable = light != null,
                proximityAvailable = prox != null,
                magnetometerAvailable = mag != null,
                gyroscopeAvailable = gyro != null
            )
        )

        runCatching {
            accel?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            light?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
            prox?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
            mag?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
            listenersRegistered = true
        }
    }

    fun setShakeToWakeEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(shakeToWakeEnabled = enabled)
    }

    fun hasReadPhoneStatePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun refreshSimTelemetry() {
        val tm = telephonyManager
        val hasPerm = hasReadPhoneStatePermission()

        val simStateInt = runCatching { tm?.simState ?: TelephonyManager.SIM_STATE_UNKNOWN }
            .getOrDefault(TelephonyManager.SIM_STATE_UNKNOWN)
        val simStateLabel = when (simStateInt) {
            TelephonyManager.SIM_STATE_READY -> "SIM Ready"
            TelephonyManager.SIM_STATE_ABSENT -> "No SIM Card"
            TelephonyManager.SIM_STATE_PIN_REQUIRED -> "SIM PIN Locked"
            TelephonyManager.SIM_STATE_PUK_REQUIRED -> "SIM PUK Locked"
            TelephonyManager.SIM_STATE_NETWORK_LOCKED -> "Network Locked"
            TelephonyManager.SIM_STATE_NOT_READY -> "SIM Not Ready"
            TelephonyManager.SIM_STATE_PERM_DISABLED -> "SIM Disabled"
            else -> "Unknown"
        }

        val rawCarrier = runCatching {
            tm?.networkOperatorName?.takeIf { it.isNotBlank() }
                ?: tm?.simOperatorName?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: if (simStateInt == TelephonyManager.SIM_STATE_ABSENT) "No SIM" else "Unknown Carrier"

        val activeNetwork = runCatching { connectivityManager?.activeNetwork }.getOrNull()
        val caps = runCatching {
            activeNetwork?.let { connectivityManager?.getNetworkCapabilities(it) }
        }.getOrNull()
        val cellularActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

        val networkGen = if (hasPerm && tm != null) {
            val type = runCatching { tm.dataNetworkType }.getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)
            networkTypeToLabel(type)
        } else if (cellularActive) {
            "Cellular Active (Grant Phone State for 5G/LTE)"
        } else if (!hasPerm) {
            "Grant Phone State"
        } else {
            "Offline"
        }

        var activeSimCount = if (simStateInt == TelephonyManager.SIM_STATE_READY) 1 else 0
        var slotsSummary = ""
        if (hasPerm && subscriptionManager != null) {
            runCatching {
                val activeSubs = subscriptionManager?.activeSubscriptionInfoList.orEmpty()
                activeSimCount = activeSubs.size
                if (activeSubs.isNotEmpty()) {
                    slotsSummary = activeSubs.joinToString(" • ") { info ->
                        val slot = info.simSlotIndex + 1
                        val label = info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                            ?: info.displayName?.toString()?.takeIf { it.isNotBlank() }
                            ?: "Carrier"
                        "SIM $slot: $label"
                    }
                }
            }
        }

        _state.value = _state.value.copy(
            sim = SimRadioTelemetry(
                simStateLabel = simStateLabel,
                carrierName = rawCarrier,
                networkGeneration = networkGen,
                activeSimCount = activeSimCount,
                simSlotsSummary = slotsSummary,
                cellularDataActive = cellularActive,
                hasPhoneStatePermission = hasPerm
            )
        )
    }

    private fun networkTypeToLabel(networkType: Int): String {
        return when (networkType) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
            TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
            TelephonyManager.NETWORK_TYPE_HSPAP,
            TelephonyManager.NETWORK_TYPE_HSPA,
            TelephonyManager.NETWORK_TYPE_HSDPA,
            TelephonyManager.NETWORK_TYPE_HSUPA,
            TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
            TelephonyManager.NETWORK_TYPE_EDGE,
            TelephonyManager.NETWORK_TYPE_GPRS,
            TelephonyManager.NETWORK_TYPE_GSM -> "2G"
            TelephonyManager.NETWORK_TYPE_IWLAN -> "Wi-Fi Calling"
            else -> "Standby"
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        val now = System.currentTimeMillis()
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val gx = event.values[0] / SensorManager.GRAVITY_EARTH
                val gy = event.values[1] / SensorManager.GRAVITY_EARTH
                val gz = event.values[2] / SensorManager.GRAVITY_EARTH
                val gForce = sqrt(gx * gx + gy * gy + gz * gz)

                // Physical shake-to-wake trigger (>2.35g, debounced every 2.5s)
                if (_state.value.shakeToWakeEnabled && gForce > 2.35f && now - lastShakeTimeMs > 2500L) {
                    lastShakeTimeMs = now
                    _shakeWakeEvents.tryEmit(Unit)
                }

                if (now - lastUiUpdateMs >= 350L) {
                    lastUiUpdateMs = now
                    _state.value = _state.value.copy(
                        sensors = _state.value.sensors.copy(gForce = gForce)
                    )
                }
            }
            Sensor.TYPE_LIGHT -> {
                val lux = event.values[0].coerceAtLeast(0f)
                _state.value = _state.value.copy(
                    sensors = _state.value.sensors.copy(lightLux = lux)
                )
            }
            Sensor.TYPE_PROXIMITY -> {
                val cm = event.values[0].coerceAtLeast(0f)
                val near = cm < proximityMaxRange.coerceAtMost(5f)
                _state.value = _state.value.copy(
                    sensors = _state.value.sensors.copy(
                        proximityCm = cm,
                        isProximityNear = near
                    )
                )
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                val mx = event.values[0]
                val my = event.values[1]
                val mz = event.values[2]
                val mag = sqrt(mx * mx + my * my + mz * mz)
                _state.value = _state.value.copy(
                    sensors = _state.value.sensors.copy(magneticFieldMicroTesla = mag)
                )
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun release() {
        if (listenersRegistered) {
            runCatching { sensorManager?.unregisterListener(this) }
            listenersRegistered = false
        }
    }
}
