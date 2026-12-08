package com.example.voice

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.JarvisWakeUnlockActivity
import com.example.MainActivity
import com.example.R
import com.example.ai.JarvisActionType
import com.example.ai.JarvisAiBrain
import com.example.ai.JarvisCommandAction
import com.example.data.JarvisRepository
import com.example.data.db.JarvisDatabase
import com.example.data.preferences.JarvisPreferencesRepository
import com.example.device.ActionExecutionStatus
import com.example.device.ConnectivityController
import com.example.device.JarvisAccessibilityBridge
import com.example.device.JarvisCommandExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "JarvisVoiceService"
private const val VOICE_CHANNEL_ID = "jarvis_voice_channel"
private const val ACTION_ALERT_CHANNEL_ID = "jarvis_background_action_channel"
private const val VOICE_NOTIFICATION_ID = 1001
private const val ACTION_PROMPT_NOTIFICATION_ID = 1009

object VoiceServiceBus {
    @Volatile
    var isUiForegroundActive: Boolean = false
        private set

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    private val _microphoneActive = MutableStateFlow(false)
    val microphoneActive: StateFlow<Boolean> = _microphoneActive.asStateFlow()

    private val _activeModeLabel = MutableStateFlow("Inactive")
    val activeModeLabel: StateFlow<String> = _activeModeLabel.asStateFlow()

    private val _wakeCommandEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val wakeCommandEvents: SharedFlow<String> = _wakeCommandEvents.asSharedFlow()

    private val _stopRequestedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val stopRequestedEvents: SharedFlow<Unit> = _stopRequestedEvents.asSharedFlow()

    private val _serviceErrorEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val serviceErrorEvents: SharedFlow<String> = _serviceErrorEvents.asSharedFlow()

    fun setUiForeground(active: Boolean) {
        isUiForegroundActive = active
    }

    internal fun updateRunning(running: Boolean, micActive: Boolean, modeLabel: String) {
        _serviceRunning.value = running
        _microphoneActive.value = micActive
        _activeModeLabel.value = modeLabel
    }

    internal fun updateMicActive(micActive: Boolean) {
        _microphoneActive.value = micActive
    }

    internal fun emitWakeCommand(commandText: String) {
        _wakeCommandEvents.tryEmit(commandText)
    }

    internal fun emitStopRequested() {
        _stopRequestedEvents.tryEmit(Unit)
    }

    internal fun emitServiceError(message: String) {
        _serviceErrorEvents.tryEmit(message)
    }
}

class JarvisVoiceService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var wakeRecognizer: SpeechRecognizer? = null
    private var isWakeModeActive = false
    private var isProcessingBackgroundCommand = false
    private var wakeWord = "jarvis"
    private var restartRunnable: Runnable? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null

    private val aiBrain by lazy { JarvisAiBrain() }
    private val repository by lazy {
        JarvisRepository(
            database = JarvisDatabase.getInstance(applicationContext),
            preferences = JarvisPreferencesRepository(applicationContext)
        )
    }
    private val connectivityController by lazy { ConnectivityController(applicationContext) }
    private val commandExecutor by lazy { JarvisCommandExecutor(applicationContext, connectivityController) }
    private val backgroundTts by lazy { SpeechAndTtsController(applicationContext) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopWakeListening()
                VoiceServiceBus.updateRunning(false, false, "Stopped")
                VoiceServiceBus.emitStopRequested()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START_LIVE_INDICATOR -> {
                if (!hasMicPermission()) {
                    VoiceServiceBus.updateRunning(false, false, "Mic permission required")
                    VoiceServiceBus.emitServiceError("Microphone permission is required for Live Voice.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                stopWakeListening()
                val notification = buildNotification(
                    title = "JARVIS Live Voice Active",
                    content = "Microphone active for Gemini Live audio. Tap Stop to end."
                )
                if (!startMicForeground(notification)) {
                    VoiceServiceBus.updateRunning(false, false, "Foreground start blocked")
                    VoiceServiceBus.emitServiceError("Android 15 blocked starting the microphone foreground service.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                VoiceServiceBus.updateRunning(true, true, "Gemini Live Mic Active")
                return START_NOT_STICKY
            }

            ACTION_START_WAKE_WORD -> {
                if (!hasMicPermission()) {
                    VoiceServiceBus.updateRunning(false, false, "Mic permission required")
                    VoiceServiceBus.emitServiceError("Microphone permission is required for wake-word listening.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                    VoiceServiceBus.updateRunning(false, false, "Speech recognizer unavailable")
                    VoiceServiceBus.emitServiceError("Android Speech Recognition service is not available on this device.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                wakeWord = intent.getStringExtra(EXTRA_WAKE_WORD)?.trim()?.lowercase().orEmpty()
                    .ifBlank { "jarvis" }
                val notification = buildNotification(
                    title = "JARVIS Background Voice Active",
                    content = "Listening for \"$wakeWord\" even when app is closed or screen sleeps."
                )
                if (!startMicForeground(notification)) {
                    VoiceServiceBus.updateRunning(false, false, "Foreground start blocked")
                    VoiceServiceBus.emitServiceError("Android 15 blocked starting wake-word microphone service.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                VoiceServiceBus.updateRunning(true, false, "Background Wake Active (\"$wakeWord\")")
                acquirePartialWakeLock()
                startWakeListeningLoop()
                // Android 15 prohibits background restarts of microphone FGS via START_STICKY
                return START_NOT_STICKY
            }
        }
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout reached for type $fgsType; stopping cleanly")
        stopWakeListening()
        VoiceServiceBus.updateRunning(false, false, "Stopped by Android power policy")
        VoiceServiceBus.emitStopRequested()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquirePartialWakeLock() {
        runCatching {
            if (cpuWakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JarvisAI::WakeWordCpuLock").apply {
                setReferenceCounted(false)
                // Cap at 6 hours per session for battery safety; re-acquired when user restarts service
                acquire(6 * 60 * 60 * 1000L)
            }
            cpuWakeLock = lock
        }
    }

    private fun releasePartialWakeLock() {
        runCatching {
            if (cpuWakeLock?.isHeld == true) {
                cpuWakeLock?.release()
            }
            cpuWakeLock = null
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun startMicForeground(notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    VOICE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(VOICE_NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Unable to start foreground microphone service", e)
            false
        }
    }

    private fun startWakeListeningLoop() {
        isWakeModeActive = true
        mainHandler.post { beginSingleWakeListenCycle() }
    }

    private fun beginSingleWakeListenCycle() {
        if (!isWakeModeActive || !hasMicPermission()) return
        if (isProcessingBackgroundCommand) {
            scheduleNextWakeCycle(delayMs = 1200L)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopWakeListening()
            VoiceServiceBus.updateRunning(false, false, "Recognizer unavailable")
            VoiceServiceBus.emitServiceError("Speech recognition service became unavailable.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        runCatching { wakeRecognizer?.destroy() }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext)
        wakeRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                VoiceServiceBus.updateMicActive(true)
            }

            override fun onBeginningOfSpeech() {
                VoiceServiceBus.updateMicActive(true)
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                VoiceServiceBus.updateMicActive(false)
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onError(error: Int) {
                VoiceServiceBus.updateMicActive(false)
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    stopWakeListening()
                    VoiceServiceBus.updateRunning(false, false, "Mic permission revoked")
                    VoiceServiceBus.emitStopRequested()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return
                }
                scheduleNextWakeCycle(delayMs = 1300L)
            }

            override fun onResults(results: Bundle?) {
                VoiceServiceBus.updateMicActive(false)
                val spoken = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (spoken.isNotBlank() && spoken.lowercase().contains(wakeWord)) {
                    val remainder = spoken.lowercase()
                        .substringAfter(wakeWord)
                        .trim()
                        .ifBlank { "Status report" }
                    if (VoiceServiceBus.isUiForegroundActive) {
                        VoiceServiceBus.emitWakeCommand(remainder)
                    } else {
                        executeStandaloneBackgroundCommand(remainder)
                    }
                }
                scheduleNextWakeCycle(delayMs = 950L)
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2000L)
        }
        runCatching { recognizer.startListening(intent) }.onFailure {
            VoiceServiceBus.updateMicActive(false)
            scheduleNextWakeCycle(delayMs = 2000L)
        }
    }

    /**
     * Executes voice commands completely standalone when MainActivity is closed, minimized,
     * or when the phone screen is off/locked.
     */
    private fun executeStandaloneBackgroundCommand(commandText: String) {
        if (isProcessingBackgroundCommand) return
        isProcessingBackgroundCommand = true
        updateNotificationText("Processing: \"$commandText\"...")

        serviceScope.launch {
            try {
                val settings = repository.preferences.settingsFlow.first()
                val sessionId = repository.ensureDefaultData()
                repository.addMessage(sessionId = sessionId, sender = "USER", text = commandText)

                if (!hasInternetConnection()) {
                    val offlineMsg = "I heard \"$commandText\", but your phone has no active internet connection."
                    repository.addMessage(sessionId = sessionId, sender = "JARVIS", text = offlineMsg)
                    repository.logExecution("BACKGROUND_VOICE", offlineMsg, ActionExecutionStatus.FAILED.displayLabel)
                    if (settings.autoSpeakReplies) {
                        backgroundTts.speak(offlineMsg, settings)
                    }
                    updateNotificationText("Listening for \"$wakeWord\" (offline).")
                    return@launch
                }

                val history = repository.getRecentMessages(sessionId, limit = 10)
                val memories = repository.getAllMemoriesSync()
                val smartHome = repository.getAllSmartHomeEndpointsSync()
                val screenContext = if (JarvisAccessibilityBridge.isServiceActive()) {
                    "Active screen: ${JarvisAccessibilityBridge.screenSnapshot.value.toCompactSummary()}"
                } else {
                    "App running in background foreground voice service."
                }

                val turn = aiBrain.processCommandTurn(
                    userMessage = commandText,
                    historyMessages = history,
                    settings = settings,
                    memories = memories,
                    smartHomeDevices = smartHome,
                    deviceContextSummary = screenContext,
                    onStreamProgress = {}
                )

                val action = turn.commandAction
                if (action == null) {
                    repository.addMessage(
                        sessionId = sessionId,
                        sender = "JARVIS",
                        text = turn.replyText,
                        detectedLanguage = turn.detectedLanguage
                    )
                    if (settings.autoSpeakReplies) {
                        backgroundTts.speak(turn.replyText, settings, turn.detectedLanguage)
                    }
                    updateNotificationText("Replied: ${turn.replyText.take(60)}")
                    return@launch
                }

                if (action.requiresUserConfirmation) {
                    repository.addMessage(
                        sessionId = sessionId,
                        sender = "JARVIS",
                        text = "${turn.replyText}\n\n[Authorization Required: ${action.summary}]",
                        detectedLanguage = turn.detectedLanguage,
                        attachedActionJson = action.toJsonString(),
                        actionSummary = action.summary,
                        actionStatus = "PENDING_CONFIRMATION"
                    )
                    if (settings.autoSpeakReplies) {
                        backgroundTts.speak("Please confirm ${action.summary} on your screen.", settings, turn.detectedLanguage)
                    }
                    postActionTapNotification(
                        title = "Confirm Jarvis Action",
                        body = action.summary,
                        launchIntent = Intent(this@JarvisVoiceService, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                    )
                    return@launch
                }

                val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                val isLocked = km?.isKeyguardLocked == true
                val requiresUnlockedScreen = action.type in setOf(
                    JarvisActionType.OPEN_APP,
                    JarvisActionType.OPEN_INSTAGRAM,
                    JarvisActionType.OPEN_CAMERA,
                    JarvisActionType.OPEN_MAPS,
                    JarvisActionType.OPEN_CONTACTS,
                    JarvisActionType.SEARCH_YOUTUBE,
                    JarvisActionType.CREATE_CALENDAR_EVENT,
                    JarvisActionType.CONNECT_WIFI,
                    JarvisActionType.OPEN_SETTINGS_PANEL,
                    JarvisActionType.SET_ALARM,
                    JarvisActionType.SET_TIMER
                )

                if (isLocked && requiresUnlockedScreen) {
                    val unlockMsg = "Phone is locked. Unlock with Fingerprint, Face, or PIN to ${action.summary}."
                    repository.logExecution(
                        actionType = action.type.name,
                        summary = unlockMsg,
                        status = "UNLOCK REQUIRED"
                    )
                    if (settings.autoSpeakReplies) {
                        backgroundTts.speak("Please unlock your phone so I can ${action.summary}.", settings, turn.detectedLanguage)
                    }
                    val unlockIntent = JarvisWakeUnlockActivity.createIntent(this@JarvisVoiceService, action)
                    val launched = runCatching {
                        startActivity(unlockIntent)
                        true
                    }.getOrDefault(false)
                    if (!launched) {
                        postActionTapNotification(
                            title = "Unlock to Run: ${action.summary}",
                            body = "Tap to unlock your phone and let Jarvis execute this command.",
                            launchIntent = unlockIntent
                        )
                    }
                    updateNotificationText("Waiting for unlock: ${action.summary}")
                    return@launch
                }

                val outcome = commandExecutor.execute(action, smartHome)
                if (requiresUnlockedScreen) {
                    // Provide an instant high-priority notification handoff if Android throttled background launch
                    postActionTapNotification(
                        title = "Jarvis: ${action.summary}",
                        body = "Tap if Android held the background app launch.",
                        launchIntent = JarvisWakeUnlockActivity.createIntent(this@JarvisVoiceService, action)
                    )
                }
                repository.addMessage(
                    sessionId = sessionId,
                    sender = "JARVIS",
                    text = turn.replyText,
                    detectedLanguage = turn.detectedLanguage,
                    attachedActionJson = action.toJsonString(),
                    actionSummary = action.summary,
                    actionStatus = outcome.status.displayLabel
                )
                repository.logExecution(
                    actionType = action.type.name,
                    summary = "[Background] ${outcome.message}",
                    status = outcome.status.displayLabel
                )
                if (settings.autoSpeakReplies) {
                    backgroundTts.speak(outcome.spokenFeedback ?: turn.replyText, settings, turn.detectedLanguage)
                }
                updateNotificationText("${outcome.status.displayLabel}: ${action.summary}")
            } catch (e: Exception) {
                Log.e(TAG, "Standalone background command failed", e)
                val errMsg = "Background command failed: ${e.localizedMessage ?: "Network or AI error"}"
                runCatching {
                    repository.logExecution("BACKGROUND_VOICE", errMsg, ActionExecutionStatus.FAILED.displayLabel)
                }
                updateNotificationText("Listening for \"$wakeWord\".")
            } finally {
                isProcessingBackgroundCommand = false
            }
        }
    }

    private fun hasInternetConnection(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun updateNotificationText(content: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val notification = buildNotification(
            title = "JARVIS Background Voice Active",
            content = content
        )
        runCatching { nm.notify(VOICE_NOTIFICATION_ID, notification) }
    }

    private fun postActionTapNotification(title: String, body: String, launchIntent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val pending = PendingIntent.getActivity(
            this,
            909,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, ACTION_ALERT_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { nm.notify(ACTION_PROMPT_NOTIFICATION_ID, notification) }
    }

    private fun scheduleNextWakeCycle(delayMs: Long) {
        if (!isWakeModeActive) return
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable { beginSingleWakeListenCycle() }
        restartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun stopWakeListening() {
        isWakeModeActive = false
        releasePartialWakeLock()
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
        mainHandler.post {
            runCatching { wakeRecognizer?.cancel() }
            runCatching { wakeRecognizer?.destroy() }
            wakeRecognizer = null
        }
        VoiceServiceBus.updateMicActive(false)
    }

    override fun onDestroy() {
        stopWakeListening()
        serviceScope.cancel()
        runCatching { backgroundTts.release() }
        runCatching { connectivityController.release() }
        VoiceServiceBus.updateRunning(false, false, "Inactive")
        super.onDestroy()
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    VOICE_CHANNEL_ID,
                    getString(R.string.voice_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.voice_channel_desc)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    ACTION_ALERT_CHANNEL_ID,
                    "Jarvis Background Commands",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Prompts to unlock or authorize background voice commands."
                }
            )
        }
    }

    private fun buildNotification(title: String, content: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, JarvisVoiceService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, VOICE_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, "Stop", stopPending)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        const val ACTION_START_LIVE_INDICATOR = "com.example.voice.START_LIVE"
        const val ACTION_START_WAKE_WORD = "com.example.voice.START_WAKE"
        const val ACTION_STOP = "com.example.voice.STOP"
        const val EXTRA_WAKE_WORD = "extra_wake_word"

        fun startLiveIndicator(context: Context): Boolean {
            return runCatching {
                val intent = Intent(context, JarvisVoiceService::class.java).apply {
                    action = ACTION_START_LIVE_INDICATOR
                }
                ContextCompat.startForegroundService(context, intent)
                true
            }.onFailure { e ->
                Log.e(TAG, "Failed to start Live indicator foreground service", e)
                VoiceServiceBus.updateRunning(false, false, "Start failed")
            }.getOrDefault(false)
        }

        fun startWakeWordListening(context: Context, wakeWord: String): Boolean {
            return runCatching {
                val intent = Intent(context, JarvisVoiceService::class.java).apply {
                    action = ACTION_START_WAKE_WORD
                    putExtra(EXTRA_WAKE_WORD, wakeWord)
                }
                ContextCompat.startForegroundService(context, intent)
                true
            }.onFailure { e ->
                Log.e(TAG, "Failed to start wake-word foreground service", e)
                VoiceServiceBus.updateRunning(false, false, "Start failed")
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, JarvisVoiceService::class.java))
            }
            VoiceServiceBus.updateRunning(false, false, "Inactive")
        }
    }
}
