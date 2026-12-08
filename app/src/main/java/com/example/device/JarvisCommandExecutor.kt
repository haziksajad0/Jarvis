package com.example.device

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.ai.JarvisActionType
import com.example.ai.JarvisCommandAction
import com.example.data.db.SmartHomeEndpointEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class ActionExecutionStatus(val displayLabel: String) {
    EXECUTED("EXECUTED"),
    FAILED("FAILED"),
    PERMISSION_REQUIRED("PERMISSION REQUIRED"),
    APPLICATION_NOT_INSTALLED("APPLICATION NOT INSTALLED"),
    CANCELLED("CANCELLED")
}

data class CommandExecutionOutcome(
    val status: ActionExecutionStatus,
    val message: String,
    val spokenFeedback: String? = null
) {
    val success: Boolean get() = status == ActionExecutionStatus.EXECUTED
}

data class InstalledAppInfo(
    val label: String,
    val packageName: String
)

class JarvisCommandExecutor(
    private val context: Context,
    private val connectivityController: ConnectivityController? = null,
    private val hardwareMonitor: HardwareSensorAndSimMonitor? = null
) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val knownAppPackages: Map<String, List<String>> = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "instagram" to listOf("com.instagram.android"),
        "insta" to listOf("com.instagram.android"),
        "gmail" to listOf("com.google.android.gm"),
        "google maps" to listOf("com.google.android.apps.maps"),
        "maps" to listOf("com.google.android.apps.maps"),
        "calendar" to listOf("com.google.android.calendar", "com.android.calendar"),
        "youtube" to listOf("com.google.android.youtube"),
        "yt" to listOf("com.google.android.youtube"),
        "youtube music" to listOf("com.google.android.apps.youtube.music"),
        "spotify" to listOf("com.spotify.music"),
        "telegram" to listOf("org.telegram.messenger"),
        "google home" to listOf("com.google.android.apps.chromecast.app"),
        "mi home" to listOf("com.xiaomi.smarthome"),
        "clock" to listOf("com.google.android.deskclock", "com.android.deskclock"),
        "calculator" to listOf("com.miui.calculator", "com.google.android.calculator"),
        "contacts" to listOf("com.google.android.contacts", "com.android.contacts"),
        "messages" to listOf("com.google.android.apps.messaging", "com.android.mms"),
        "settings" to listOf("com.android.settings")
    )

    fun detectInstalledApps(): List<InstalledAppInfo> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    launcherIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            }
        }.getOrDefault(emptyList())

        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = runCatching { info.loadLabel(pm).toString().trim() }
                    .getOrDefault(pkg)
                InstalledAppInfo(label = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun isPackageInstalled(packageName: String): Boolean {
        val pm = context.packageManager
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    fun findInstalledPackage(candidates: List<String>): String? {
        return candidates.firstOrNull { isPackageInstalled(it) }
    }

    fun isNotificationListenerEnabled(): Boolean {
        val enabledListeners = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                .orEmpty()
        }.getOrDefault("")
        val listenerComponent = ComponentName(
            context,
            JarvisNotificationListenerService::class.java
        ).flattenToString()
        return enabledListeners.contains(listenerComponent) ||
            enabledListeners.contains(context.packageName)
    }

    suspend fun execute(
        action: JarvisCommandAction,
        smartHomeEndpoints: List<SmartHomeEndpointEntity>
    ): CommandExecutionOutcome {
        return when (action.type) {
            JarvisActionType.NONE -> CommandExecutionOutcome(
                ActionExecutionStatus.EXECUTED,
                "No device action requested."
            )
            JarvisActionType.OPEN_APP -> openInstalledApp(action.target)
            JarvisActionType.SET_VOLUME -> adjustVolume(action.target, action.value)
            JarvisActionType.OPEN_SETTINGS_PANEL -> openSettingsPanel(action.target)
            JarvisActionType.CONNECT_WIFI -> connectivityController?.connectToWifiNetwork(action.target, action.value)
                ?: openSettingsPanel("WIFI")
            JarvisActionType.TOGGLE_BLUETOOTH -> connectivityController?.requestEnableBluetooth()
                ?: openBluetoothControl()
            JarvisActionType.CONNECT_BLUETOOTH -> connectivityController?.pairOrConnectBluetoothDevice(action.target)
                ?: openBluetoothControl()
            JarvisActionType.SCAN_BLUETOOTH -> connectivityController?.startBluetoothScan()
                ?: openBluetoothControl()
            JarvisActionType.SET_ALARM -> setAlarm(action.target, action.value)
            JarvisActionType.SET_TIMER -> setTimer(action.target, action.value)
            JarvisActionType.SET_REMINDER -> scheduleReminder(action.target, action.value)
            JarvisActionType.MAKE_CALL -> initiatePhoneCall(action.target)
            JarvisActionType.PREPARE_SMS -> prepareSms(action.target, action.value)
            JarvisActionType.SEND_WHATSAPP -> openWhatsAppMessage(action.target, action.value)
            JarvisActionType.SEND_EMAIL -> openEmailCompose(action.target, action.value, action.extra)
            JarvisActionType.OPEN_MAPS -> openGoogleMaps(action.target, action.value)
            JarvisActionType.CREATE_CALENDAR_EVENT -> createCalendarEvent(action.target, action.value)
            JarvisActionType.SEARCH_YOUTUBE -> openYouTubeSearch(action.target)
            JarvisActionType.OPEN_INSTAGRAM -> openInstagram(action.target)
            JarvisActionType.OPEN_CAMERA -> openCamera(action.target)
            JarvisActionType.OPEN_CONTACTS -> openContacts()
            JarvisActionType.MEDIA_CONTROL -> controlMediaPlayback(action.target)
            JarvisActionType.READ_NOTIFICATIONS -> readRecentNotifications()
            JarvisActionType.NAVIGATE_SCREEN -> navigateScreen(action.target)
            JarvisActionType.READ_CURRENT_SCREEN -> readCurrentScreen()
            JarvisActionType.CLICK_ON_SCREEN -> clickVisibleScreenElement(action.target)
            JarvisActionType.SCROLL_SCREEN -> scrollCurrentScreen(action.target)
            JarvisActionType.READ_HARDWARE_SENSORS -> readHardwareSensorsAndSim()
            JarvisActionType.SMART_HOME_CONTROL -> executeSmartHome(
                action.target,
                action.value,
                smartHomeEndpoints
            )
        }
    }

    private fun canResolveIntent(intent: Intent): Boolean {
        val pm = context.packageManager
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0)) != null
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(intent, 0) != null
            }
        }.getOrDefault(false)
    }

    private fun launchVerifiedIntent(
        intent: Intent,
        successMessage: String,
        missingAppMessage: String
    ): CommandExecutionOutcome {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!canResolveIntent(intent)) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
                message = missingAppMessage,
                spokenFeedback = missingAppMessage
            )
        }
        return try {
            context.startActivity(intent)
            CommandExecutionOutcome(
                status = ActionExecutionStatus.EXECUTED,
                message = successMessage
            )
        } catch (e: SecurityException) {
            CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "Android security policy blocked this launch: ${e.localizedMessage ?: "Permission required"}."
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(
                status = ActionExecutionStatus.FAILED,
                message = "Failed to launch intent: ${e.localizedMessage ?: "Unknown error"}."
            )
        }
    }

    private fun launchPackageByName(packageName: String, displayName: String): CommandExecutionOutcome {
        if (!isPackageInstalled(packageName)) {
            val msg = "$displayName is not installed on this device."
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
                message = msg,
                spokenFeedback = msg
            )
        }
        val pm = context.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(packageName)
            ?: return CommandExecutionOutcome(
                status = ActionExecutionStatus.FAILED,
                message = "$displayName is installed but has no launchable activity."
            )
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            val resolvedLabel = runCatching {
                val appInfo = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault(displayName)
            CommandExecutionOutcome(
                status = ActionExecutionStatus.EXECUTED,
                message = "Opened $resolvedLabel."
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(
                status = ActionExecutionStatus.FAILED,
                message = "Could not start $displayName: ${e.localizedMessage ?: "Launch error"}."
            )
        }
    }

    private fun openInstalledApp(appQuery: String): CommandExecutionOutcome {
        val raw = appQuery.trim()
        val query = raw.lowercase()
        if (query.isBlank()) {
            return CommandExecutionOutcome(
                ActionExecutionStatus.FAILED,
                "Please specify which application to open."
            )
        }

        if (query.contains("camera")) {
            return openCamera("PHOTO")
        }
        if (query == "settings" || query == "device settings") {
            return launchVerifiedIntent(
                intent = Intent(Settings.ACTION_SETTINGS),
                successMessage = "Opened Android Settings.",
                missingAppMessage = "System Settings app not found."
            )
        }

        // 1. Check explicitly mapped popular apps first (guaranteed visible via <queries>)
        val knownMatch = knownAppPackages.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { query == it.key || query.contains(it.key) }

        if (knownMatch != null) {
            val installedPkg = findInstalledPackage(knownMatch.value)
            if (installedPkg != null) {
                return launchPackageByName(installedPkg, raw)
            }
            // Fall through to launcher query in case OEM uses another package name (e.g., Xiaomi Calendar)
        }

        // 2. Search all visible launcher applications discovered via PackageManager
        val installedApps = detectInstalledApps()
        val exactMatch = installedApps.firstOrNull { it.label.equals(raw, ignoreCase = true) }
        val partialMatch = exactMatch
            ?: installedApps.firstOrNull {
                it.label.lowercase().contains(query) ||
                    query.contains(it.label.lowercase()) ||
                    it.packageName.lowercase().contains(query)
            }

        if (partialMatch != null) {
            return launchPackageByName(partialMatch.packageName, partialMatch.label)
        }

        val missingMsg = "\"$raw\" is not installed on this device."
        return CommandExecutionOutcome(
            status = ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
            message = missingMsg,
            spokenFeedback = missingMsg
        )
    }

    private fun adjustVolume(channel: String, levelSpec: String): CommandExecutionOutcome {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return CommandExecutionOutcome(ActionExecutionStatus.FAILED, "AudioManager unavailable.")

        val stream = when (channel.uppercase()) {
            "RING", "RINGER" -> AudioManager.STREAM_RING
            "ALARM" -> AudioManager.STREAM_ALARM
            "CALL", "VOICE" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }

        val maxVol = audioManager.getStreamMaxVolume(stream).coerceAtLeast(1)
        val upperSpec = levelSpec.trim().uppercase()
        val channelName = channel.ifBlank { "media" }.lowercase()

        return try {
            when {
                upperSpec == "UP" || upperSpec == "INCREASE" -> {
                    audioManager.adjustStreamVolume(
                        stream,
                        AudioManager.ADJUST_RAISE,
                        AudioManager.FLAG_SHOW_UI
                    )
                    CommandExecutionOutcome(
                        ActionExecutionStatus.EXECUTED,
                        "Increased $channelName volume."
                    )
                }
                upperSpec == "DOWN" || upperSpec == "DECREASE" -> {
                    audioManager.adjustStreamVolume(
                        stream,
                        AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI
                    )
                    CommandExecutionOutcome(
                        ActionExecutionStatus.EXECUTED,
                        "Lowered $channelName volume."
                    )
                }
                upperSpec == "MUTE" || upperSpec == "SILENT" -> {
                    audioManager.setStreamVolume(stream, 0, AudioManager.FLAG_SHOW_UI)
                    CommandExecutionOutcome(
                        ActionExecutionStatus.EXECUTED,
                        "Muted $channelName audio."
                    )
                }
                else -> {
                    val percent = upperSpec.filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 100)
                        ?: 50
                    val targetIdx = ((percent / 100f) * maxVol).toInt().coerceIn(0, maxVol)
                    audioManager.setStreamVolume(stream, targetIdx, AudioManager.FLAG_SHOW_UI)
                    CommandExecutionOutcome(
                        ActionExecutionStatus.EXECUTED,
                        "Set $channelName volume to $percent%."
                    )
                }
            }
        } catch (_: SecurityException) {
            CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "Do Not Disturb policy permission is required to modify $channelName volume."
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(
                status = ActionExecutionStatus.FAILED,
                message = "Failed to adjust volume: ${e.localizedMessage ?: "Unknown error"}."
            )
        }
    }

    private fun openSettingsPanel(panelType: String): CommandExecutionOutcome {
        val target = panelType.uppercase()
        val primaryIntent = when {
            target.contains("WIFI") || target.contains("INTERNET") -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                } else {
                    Intent(Settings.ACTION_WIFI_SETTINGS)
                }
            }
            target.contains("BLUETOOTH") -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            target.contains("VOLUME") || target.contains("SOUND") -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_VOLUME)
                } else {
                    Intent(Settings.ACTION_SOUND_SETTINGS)
                }
            }
            target.contains("DISPLAY") || target.contains("BRIGHT") -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            target.contains("DND") -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }

        if (canResolveIntent(primaryIntent)) {
            return launchVerifiedIntent(
                intent = primaryIntent,
                successMessage = "Opened ${panelType.ifBlank { "System" }} settings.",
                missingAppMessage = "Settings panel is unavailable on this device."
            )
        }

        // Fallback for OEM ROMs (such as HyperOS) where Settings.Panel may not resolve
        val fallbackIntent = when {
            target.contains("WIFI") || target.contains("INTERNET") -> Intent(Settings.ACTION_WIFI_SETTINGS)
            target.contains("VOLUME") || target.contains("SOUND") -> Intent(Settings.ACTION_SOUND_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }
        return launchVerifiedIntent(
            intent = fallbackIntent,
            successMessage = "Opened ${panelType.ifBlank { "System" }} settings.",
            missingAppMessage = "Settings app is unavailable on this device."
        )
    }

    private fun openBluetoothControl(): CommandExecutionOutcome {
        val hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED

        if (!hasBtPerm) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "BLUETOOTH_CONNECT permission is required on Android 12–15 to control Bluetooth.",
                spokenFeedback = "Please grant Bluetooth permission in Systems settings first, Sir."
            )
        }

        val enableIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
        if (canResolveIntent(enableIntent)) {
            return launchVerifiedIntent(
                intent = enableIntent,
                successMessage = "Opened Android Bluetooth activation prompt.",
                missingAppMessage = "Bluetooth control is unavailable on this device."
            )
        }
        return launchVerifiedIntent(
            intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
            successMessage = "Opened Bluetooth settings.",
            missingAppMessage = "Bluetooth settings are unavailable on this device."
        )
    }

    private fun setAlarm(timeTarget: String, label: String): CommandExecutionOutcome {
        val parts = timeTarget.split(":")
        val hour = parts.getOrNull(0)?.filter { it.isDigit() }?.toIntOrNull()?.coerceIn(0, 23) ?: 7
        val minute = parts.getOrNull(1)?.filter { it.isDigit() }?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val alarmLabel = label.ifBlank { "Jarvis Alarm" }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, alarmLabel)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val formatted = String.format("%02d:%02d", hour, minute)
        return launchVerifiedIntent(
            intent = intent,
            successMessage = "Prepared alarm for $formatted ($alarmLabel).",
            missingAppMessage = "No Clock app supporting alarms is installed on this device."
        )
    }

    private fun setTimer(secondsStr: String, label: String): CommandExecutionOutcome {
        val seconds = secondsStr.filter { it.isDigit() }.toIntOrNull()?.coerceAtLeast(1) ?: 60
        val timerLabel = label.ifBlank { "Jarvis Timer" }
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, timerLabel)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        return launchVerifiedIntent(
            intent = intent,
            successMessage = "Started timer for ${seconds}s ($timerLabel).",
            missingAppMessage = "No Clock app supporting timers is installed on this device."
        )
    }

    private fun scheduleReminder(delayMinutesStr: String, reminderText: String): CommandExecutionOutcome {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "POST_NOTIFICATIONS permission is required on Android 13–15 so reminders can alert you.",
                spokenFeedback = "Please grant Notifications permission first so I can alert you for reminders."
            )
        }

        val minutes = delayMinutesStr.filter { it.isDigit() }.toLongOrNull()?.coerceAtLeast(1L) ?: 10L
        val title = reminderText.ifBlank { "Scheduled Jarvis Reminder" }
        return try {
            val data = Data.Builder()
                .putString(RoutineWorker.KEY_TITLE, "JARVIS Reminder")
                .putString(RoutineWorker.KEY_MESSAGE, title)
                .build()
            val request = OneTimeWorkRequestBuilder<RoutineWorker>()
                .setInitialDelay(minutes, TimeUnit.MINUTES)
                .setInputData(data)
                .addTag("jarvis_reminder")
                .build()
            WorkManager.getInstance(context).enqueue(request)
            CommandExecutionOutcome(
                status = ActionExecutionStatus.EXECUTED,
                message = "Scheduled reminder \"$title\" in $minutes minute(s)."
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(
                status = ActionExecutionStatus.FAILED,
                message = "Could not schedule reminder: ${e.localizedMessage ?: "WorkManager error"}."
            )
        }
    }

    private fun resolveTargetPhoneOrContact(rawTarget: String): Triple<ActionExecutionStatus?, String, String> {
        val trimmed = rawTarget.trim()
        val digitsOnly = trimmed.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (digitsOnly.count { it.isDigit() } >= 3) {
            return Triple(null, digitsOnly, trimmed)
        }
        // Treat as contact name and look up via ContactsContract
        return when (val lookup = ContactsLookupHelper.lookupPhoneByName(context, trimmed)) {
            is ContactLookupResult.Found -> {
                val cleaned = lookup.match.phoneNumber.filter { it.isDigit() || it == '+' }
                Triple(null, cleaned, "${lookup.match.displayName} ($cleaned)")
            }
            ContactLookupResult.PermissionRequired -> Triple(
                ActionExecutionStatus.PERMISSION_REQUIRED,
                "",
                "READ_CONTACTS permission is required to look up \"$trimmed\" in your Contacts."
            )
            is ContactLookupResult.NotFound -> Triple(
                ActionExecutionStatus.FAILED,
                "",
                "No contact named \"${lookup.query}\" with a phone number was found."
            )
        }
    }

    private fun initiatePhoneCall(target: String): CommandExecutionOutcome {
        val (errStatus, phone, display) = resolveTargetPhoneOrContact(target)
        if (errStatus != null || phone.isBlank()) {
            return CommandExecutionOutcome(
                status = errStatus ?: ActionExecutionStatus.FAILED,
                message = display.ifBlank { "No valid phone number provided for \"$target\"." }
            )
        }
        val uri = Uri.parse("tel:$phone")
        return launchVerifiedIntent(
            intent = Intent(Intent.ACTION_DIAL, uri),
            successMessage = "Opened phone dialer for $display.",
            missingAppMessage = "No Phone dialer app is installed on this device."
        )
    }

    private fun prepareSms(recipient: String, body: String): CommandExecutionOutcome {
        val (errStatus, phone, display) = if (recipient.isBlank()) {
            Triple(null, "", "new draft")
        } else {
            resolveTargetPhoneOrContact(recipient)
        }
        if (errStatus != null) {
            return CommandExecutionOutcome(status = errStatus, message = display)
        }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).apply {
            putExtra("sms_body", body)
        }
        return launchVerifiedIntent(
            intent = intent,
            successMessage = "Prepared SMS draft to $display.",
            missingAppMessage = "No SMS messaging application is installed."
        )
    }

    private fun openWhatsAppMessage(recipient: String, body: String): CommandExecutionOutcome {
        val waPkg = findInstalledPackage(listOf("com.whatsapp", "com.whatsapp.w4b"))
            ?: return CommandExecutionOutcome(
                status = ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
                message = "WhatsApp is not installed on this device.",
                spokenFeedback = "WhatsApp is not installed on this device, Sir."
            )

        var resolvedDigits = recipient.filter { it.isDigit() }
        if (resolvedDigits.length < 7 && recipient.isNotBlank()) {
            when (val lookup = ContactsLookupHelper.lookupPhoneByName(context, recipient)) {
                is ContactLookupResult.Found -> {
                    resolvedDigits = lookup.match.phoneNumber.filter { it.isDigit() }
                }
                ContactLookupResult.PermissionRequired -> {
                    return CommandExecutionOutcome(
                        status = ActionExecutionStatus.PERMISSION_REQUIRED,
                        message = "READ_CONTACTS permission is required to find \"$recipient\" for WhatsApp."
                    )
                }
                is ContactLookupResult.NotFound -> Unit
            }
        }

        val encodedText = URLEncoder.encode(body, "UTF-8")
        if (resolvedDigits.length >= 7) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$resolvedDigits?text=$encodedText")).apply {
                setPackage(waPkg)
            }
            if (canResolveIntent(intent)) {
                return launchVerifiedIntent(
                    intent = intent,
                    successMessage = "Opened WhatsApp message draft for +$resolvedDigits.",
                    missingAppMessage = "WhatsApp could not open this chat."
                )
            }
        }
        if (body.isNotBlank()) {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, body)
                setPackage(waPkg)
            }
            if (canResolveIntent(shareIntent)) {
                return launchVerifiedIntent(
                    intent = shareIntent,
                    successMessage = "Opened WhatsApp share composer.",
                    missingAppMessage = "WhatsApp composer unavailable."
                )
            }
        }
        return launchPackageByName(waPkg, "WhatsApp")
    }

    private fun openEmailCompose(recipient: String, subject: String, body: String): CommandExecutionOutcome {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${Uri.encode(recipient)}")
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        return launchVerifiedIntent(
            intent = intent,
            successMessage = "Opened email composer for ${recipient.ifBlank { "new draft" }}.",
            missingAppMessage = "No email application (such as Gmail) is installed."
        )
    }

    private fun openGoogleMaps(destination: String, mode: String): CommandExecutionOutcome {
        val mapsPkg = "com.google.android.apps.maps"
        if (!isPackageInstalled(mapsPkg)) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
                message = "Google Maps is not installed on this device.",
                spokenFeedback = "Google Maps is not installed on this device, Sir."
            )
        }

        val cleanDest = destination.trim()
        if (cleanDest.isBlank()) {
            return launchPackageByName(mapsPkg, "Google Maps")
        }

        val encoded = Uri.encode(cleanDest)
        val uri = if (mode.equals("NAVIGATE", ignoreCase = true)) {
            Uri.parse("google.navigation:q=$encoded")
        } else {
            Uri.parse("geo:0,0?q=$encoded")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(mapsPkg)
        }
        return launchVerifiedIntent(
            intent = intent,
            successMessage = "Launched Google Maps for \"$cleanDest\".",
            missingAppMessage = "Google Maps cannot handle this map query."
        )
    }

    private fun createCalendarEvent(title: String, notes: String): CommandExecutionOutcome {
        val startMillis = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1)
        val endMillis = startMillis + TimeUnit.HOURS.toMillis(1)
        val eventTitle = title.ifBlank { "Jarvis Scheduled Event" }
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, eventTitle)
            putExtra(CalendarContract.Events.DESCRIPTION, notes)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
        }
        return launchVerifiedIntent(
            intent = intent,
            successMessage = "Opened Calendar event composer for \"$eventTitle\".",
            missingAppMessage = "No Calendar application is installed on this device."
        )
    }

    private fun openYouTubeSearch(query: String): CommandExecutionOutcome {
        val ytPkg = "com.google.android.youtube"
        if (!isPackageInstalled(ytPkg)) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
                message = "YouTube is not installed on this device.",
                spokenFeedback = "YouTube is not installed on this device, Sir."
            )
        }

        val clean = query.trim()
        if (clean.isBlank()) {
            return launchPackageByName(ytPkg, "YouTube")
        }

        val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(ytPkg)
            putExtra("query", clean)
        }
        if (canResolveIntent(searchIntent)) {
            return launchVerifiedIntent(
                intent = searchIntent,
                successMessage = "Searching YouTube for \"$clean\".",
                missingAppMessage = "YouTube search handler unavailable."
            )
        }

        val viewIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(clean)}")
        ).apply {
            setPackage(ytPkg)
        }
        return launchVerifiedIntent(
            intent = viewIntent,
            successMessage = "Opened YouTube search for \"$clean\".",
            missingAppMessage = "YouTube is not installed on this device."
        )
    }

    private fun openInstagram(target: String): CommandExecutionOutcome {
        val igPkg = "com.instagram.android"
        if (!isPackageInstalled(igPkg)) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
                message = "Instagram is not installed on this device.",
                spokenFeedback = "Instagram is not installed on this device, Sir."
            )
        }

        val clean = target.trim().removePrefix("@")
        if (clean.isBlank() || clean.equals("home", ignoreCase = true)) {
            return launchPackageByName(igPkg, "Instagram")
        }

        val profileIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.instagram.com/$clean/")
        ).apply {
            setPackage(igPkg)
        }
        return launchVerifiedIntent(
            intent = profileIntent,
            successMessage = "Opened Instagram (@$clean).",
            missingAppMessage = "Instagram could not open @$clean."
        )
    }

    private fun openCamera(mode: String): CommandExecutionOutcome {
        val action = if (mode.equals("VIDEO", ignoreCase = true)) {
            MediaStore.INTENT_ACTION_VIDEO_CAMERA
        } else {
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        }
        val cameraIntent = Intent(action)
        if (canResolveIntent(cameraIntent)) {
            return launchVerifiedIntent(
                intent = cameraIntent,
                successMessage = "Launched system Camera (${mode.ifBlank { "PHOTO" }}).",
                missingAppMessage = "No Camera application is installed on this device."
            )
        }

        // OEM fallback for POCO/Xiaomi stock camera or Google Camera
        val oemCameraPkg = findInstalledPackage(
            listOf("com.android.camera", "com.google.android.GoogleCamera")
        )
        if (oemCameraPkg != null) {
            return launchPackageByName(oemCameraPkg, "Camera")
        }

        return CommandExecutionOutcome(
            status = ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
            message = "No Camera application found on this device.",
            spokenFeedback = "I could not find a Camera app on this device."
        )
    }

    private fun openContacts(): CommandExecutionOutcome {
        val viewContacts = Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
        if (canResolveIntent(viewContacts)) {
            return launchVerifiedIntent(
                intent = viewContacts,
                successMessage = "Opened Contacts.",
                missingAppMessage = "No Contacts application is installed."
            )
        }
        val pkg = findInstalledPackage(listOf("com.google.android.contacts", "com.android.contacts"))
        return if (pkg != null) {
            launchPackageByName(pkg, "Contacts")
        } else {
            CommandExecutionOutcome(
                status = ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
                message = "No Contacts application is installed on this device."
            )
        }
    }

    private fun navigateScreen(direction: String): CommandExecutionOutcome {
        if (!JarvisAccessibilityBridge.isServiceActive()) {
            val msg = "Accessibility permission is required to navigate Android screens. Enable 'Jarvis Assistive Control' in Systems > Permissions."
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = msg,
                spokenFeedback = "Please enable Jarvis Accessibility Service in Android Settings first, Sir."
            )
        }
        val (ok, detail) = JarvisAccessibilityBridge.performNavigation(direction)
        return CommandExecutionOutcome(
            status = if (ok) ActionExecutionStatus.EXECUTED else ActionExecutionStatus.FAILED,
            message = detail
        )
    }

    private fun readCurrentScreen(): CommandExecutionOutcome {
        if (!JarvisAccessibilityBridge.isServiceActive()) {
            val msg = "Accessibility permission is required to read the active screen. Enable 'Jarvis Assistive Control' in Android Accessibility Settings."
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = msg,
                spokenFeedback = "Please enable Jarvis Accessibility Service before I can read the screen."
            )
        }
        val snapshot = JarvisAccessibilityBridge.readCurrentScreenNow()
            ?: return CommandExecutionOutcome(
                status = ActionExecutionStatus.FAILED,
                message = "Android did not return an active window to inspect."
            )
        val summary = snapshot.toCompactSummary()
        return CommandExecutionOutcome(
            status = ActionExecutionStatus.EXECUTED,
            message = summary,
            spokenFeedback = summary.take(220)
        )
    }

    private fun clickVisibleScreenElement(targetLabel: String): CommandExecutionOutcome {
        if (!JarvisAccessibilityBridge.isServiceActive()) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "Accessibility permission is required to interact with screen elements."
            )
        }
        val (ok, detail) = JarvisAccessibilityBridge.clickVisibleElement(targetLabel)
        return CommandExecutionOutcome(
            status = if (ok) ActionExecutionStatus.EXECUTED else ActionExecutionStatus.FAILED,
            message = detail
        )
    }

    private fun scrollCurrentScreen(direction: String): CommandExecutionOutcome {
        if (!JarvisAccessibilityBridge.isServiceActive()) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = "Accessibility permission is required to scroll Android screens."
            )
        }
        val (ok, detail) = JarvisAccessibilityBridge.scrollCurrentScreen(direction)
        return CommandExecutionOutcome(
            status = if (ok) ActionExecutionStatus.EXECUTED else ActionExecutionStatus.FAILED,
            message = detail
        )
    }

    private fun readHardwareSensorsAndSim(): CommandExecutionOutcome {
        val monitor = hardwareMonitor ?: HardwareSensorAndSimMonitor(context)
        return try {
            monitor.refreshSimTelemetry()
            val summary = monitor.state.value.toAiSummary()
            CommandExecutionOutcome(
                status = ActionExecutionStatus.EXECUTED,
                message = summary,
                spokenFeedback = summary.take(220)
            )
        } finally {
            if (hardwareMonitor == null) {
                monitor.release()
            }
        }
    }

    private fun controlMediaPlayback(command: String): CommandExecutionOutcome {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return CommandExecutionOutcome(ActionExecutionStatus.FAILED, "AudioManager unavailable.")
        val keyCode = when (command.uppercase()) {
            "NEXT", "SKIP" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "PREVIOUS", "PREV", "BACK" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "STOP" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        return try {
            val now = SystemClock.uptimeMillis()
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
            val label = command.ifBlank { "PLAY_PAUSE" }.uppercase()
            val detail = if (audioManager.isMusicActive) {
                "Sent media command ($label) to active player."
            } else {
                "Dispatched media key ($label) to last active media session."
            }
            CommandExecutionOutcome(ActionExecutionStatus.EXECUTED, detail)
        } catch (e: Exception) {
            CommandExecutionOutcome(
                ActionExecutionStatus.FAILED,
                "Media playback control failed: ${e.localizedMessage ?: "Unknown error"}."
            )
        }
    }

    private fun readRecentNotifications(): CommandExecutionOutcome {
        if (!isNotificationListenerEnabled()) {
            val msg = "Notification Reader access is not granted. Enable 'Jarvis Notification Reader' in Android Notification Access settings."
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.PERMISSION_REQUIRED,
                message = msg,
                spokenFeedback = "I need Notification Access permission before I can read your notifications, Sir."
            )
        }

        val items = NotificationInboxStore.notifications.value
        if (items.isEmpty()) {
            return CommandExecutionOutcome(
                status = ActionExecutionStatus.EXECUTED,
                message = "Notification access is active. No new notifications captured yet.",
                spokenFeedback = "You have no new notifications right now, Sir."
            )
        }
        val topThree = items.take(3)
        val summary = topThree.joinToString(" | ") { "${it.appLabel}: ${it.title} — ${it.text}" }
        val spoken = topThree.joinToString(". ") {
            "From ${it.appLabel}, ${it.title}: ${it.text.take(80)}"
        }
        return CommandExecutionOutcome(
            status = ActionExecutionStatus.EXECUTED,
            message = "Read ${topThree.size} notification(s): $summary",
            spokenFeedback = "You have ${items.size} recent notifications. $spoken"
        )
    }

    private suspend fun executeSmartHome(
        target: String,
        stateValue: String,
        endpoints: List<SmartHomeEndpointEntity>
    ): CommandExecutionOutcome {
        val lowerTarget = target.lowercase()
        val matchedEndpoint = endpoints.firstOrNull { ep ->
            ep.deviceName.lowercase().contains(lowerTarget) ||
                lowerTarget.contains(ep.deviceName.lowercase()) ||
                ep.roomName.lowercase().contains(lowerTarget)
        }

        if (matchedEndpoint != null) {
            return withContext(Dispatchers.IO) {
                try {
                    val bodyPayload = if (stateValue.isNotBlank()) {
                        """{"device":"${matchedEndpoint.deviceName}","state":"$stateValue"}"""
                    } else {
                        matchedEndpoint.payloadJson
                    }
                    val reqBuilder = Request.Builder().url(matchedEndpoint.webhookUrl)
                    if (matchedEndpoint.httpMethod.equals("GET", ignoreCase = true)) {
                        reqBuilder.get()
                    } else {
                        reqBuilder.post(bodyPayload.toRequestBody("application/json".toMediaType()))
                    }
                    httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        if (resp.isSuccessful) {
                            CommandExecutionOutcome(
                                ActionExecutionStatus.EXECUTED,
                                "Smart home command delivered to ${matchedEndpoint.deviceName} (HTTP ${resp.code})."
                            )
                        } else {
                            CommandExecutionOutcome(
                                ActionExecutionStatus.FAILED,
                                "${matchedEndpoint.deviceName} returned HTTP ${resp.code}."
                            )
                        }
                    }
                } catch (e: Exception) {
                    CommandExecutionOutcome(
                        ActionExecutionStatus.FAILED,
                        "Smart home webhook failed for ${matchedEndpoint.deviceName}: ${e.localizedMessage}"
                    )
                }
            }
        }

        val preferredApp = if (lowerTarget.contains("mi")) "Mi Home" else "Google Home"
        return openInstalledApp(preferredApp)
    }
}
