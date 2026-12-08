package com.example.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GEMINI_LIVE_MODEL
import com.example.ai.JarvisAiBrain
import com.example.ai.JarvisCommandAction
import com.example.ai.JarvisLiveVoiceManager
import com.example.ai.LiveVoiceState
import com.example.ai.MemoryProposal
import com.example.data.JarvisRepository
import com.example.data.db.AutomationRoutineEntity
import com.example.data.db.ChatMessageEntity
import com.example.data.db.ConversationSessionEntity
import com.example.data.db.ExecutionLogEntity
import com.example.data.db.JarvisDatabase
import com.example.data.db.SmartHomeEndpointEntity
import com.example.data.db.UserMemoryEntity
import com.example.data.preferences.AssistantLanguage
import com.example.data.preferences.JarvisPreferencesRepository
import com.example.data.preferences.JarvisSettings
import com.example.data.preferences.PersonalityPreset
import com.example.data.preferences.VoiceInteractionMode
import com.example.device.ActionExecutionStatus
import com.example.device.CapturedNotification
import com.example.device.CommandExecutionOutcome
import com.example.device.ConnectivityController
import com.example.device.ConnectivityState
import com.example.device.DeviceTelemetry
import com.example.device.DeviceTelemetryMonitor
import com.example.device.HardwareSensorAndSimMonitor
import com.example.device.HardwareSensorAndSimState
import com.example.device.JarvisCommandExecutor
import com.example.device.NotificationInboxStore
import com.example.device.RoutineScheduler
import com.example.voice.JarvisVoiceService
import com.example.voice.SpeechAndTtsController
import com.example.voice.TtsVoiceOption
import com.example.voice.VoiceServiceBus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "JarvisViewModel"

enum class CoreVisualState {
    STANDBY,
    LISTENING,
    THINKING,
    SPEAKING,
    LIVE_CONNECTING,
    LIVE_ACTIVE,
    AWAITING_AUTH,
    ERROR
}

data class PendingActionConfirmation(
    val action: JarvisCommandAction,
    val sourceMessageId: Long? = null,
    val routineId: Long? = null
)

data class JarvisUiBanner(
    val message: String,
    val isError: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = JarvisRepository(
        database = JarvisDatabase.getInstance(appContext),
        preferences = JarvisPreferencesRepository(appContext)
    )
    private val aiBrain = JarvisAiBrain()
    private val liveVoiceManager = JarvisLiveVoiceManager()
    private val speechController = SpeechAndTtsController(appContext)
    private val telemetryMonitor = DeviceTelemetryMonitor(appContext)
    private val connectivityController = ConnectivityController(appContext)
    private val hardwareMonitor = HardwareSensorAndSimMonitor(appContext)
    private val commandExecutor = JarvisCommandExecutor(appContext, connectivityController, hardwareMonitor)
    private val routineScheduler = RoutineScheduler(appContext)

    val settings: StateFlow<JarvisSettings> = repository.preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), JarvisSettings())

    val telemetry: StateFlow<DeviceTelemetry> = telemetryMonitor.telemetry
    val connectivityState: StateFlow<ConnectivityState> = connectivityController.state
    val hardwareState: StateFlow<HardwareSensorAndSimState> = hardwareMonitor.state
    val liveVoiceState: StateFlow<LiveVoiceState> = liveVoiceManager.state
    val isListeningStt: StateFlow<Boolean> = speechController.isListening
    val isSpeakingTts: StateFlow<Boolean> = speechController.isSpeaking
    val partialTranscript: StateFlow<String> = speechController.partialTranscript
    val availableTtsVoices: StateFlow<List<TtsVoiceOption>> = speechController.availableVoices
    val voiceServiceRunning: StateFlow<Boolean> = VoiceServiceBus.serviceRunning
    val voiceServiceLabel: StateFlow<String> = VoiceServiceBus.activeModeLabel
    val capturedNotifications: StateFlow<List<CapturedNotification>> = NotificationInboxStore.notifications

    val isMicrophoneActive: StateFlow<Boolean> = combine(
        speechController.isListening,
        VoiceServiceBus.microphoneActive,
        liveVoiceState
    ) { sttListening, serviceMic, live ->
        sttListening || serviceMic || live is LiveVoiceState.Active
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val sessions: StateFlow<List<ConversationSessionEntity>> = repository.sessionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<UserMemoryEntity>> = repository.memoriesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val routines: StateFlow<List<AutomationRoutineEntity>> = repository.routinesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentLogs: StateFlow<List<ExecutionLogEntity>> = repository.recentLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val smartHomeEndpoints: StateFlow<List<SmartHomeEndpointEntity>> = repository.smartHomeEndpointsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeSessionId = MutableStateFlow<Long?>(null)
    val activeSessionId: StateFlow<Long?> = _activeSessionId.asStateFlow()

    val activeMessages: StateFlow<List<ChatMessageEntity>> = _activeSessionId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeMessages(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _streamingReply = MutableStateFlow("")
    val streamingReply: StateFlow<String> = _streamingReply.asStateFlow()

    private val _lastActiveModel = MutableStateFlow("gemini-4-hydrogen")
    val lastActiveModel: StateFlow<String> = _lastActiveModel.asStateFlow()

    private val _pendingAction = MutableStateFlow<PendingActionConfirmation?>(null)
    val pendingAction: StateFlow<PendingActionConfirmation?> = _pendingAction.asStateFlow()

    private val _pendingMemory = MutableStateFlow<MemoryProposal?>(null)
    val pendingMemory: StateFlow<MemoryProposal?> = _pendingMemory.asStateFlow()

    private val _banner = MutableStateFlow<JarvisUiBanner?>(null)
    val banner: StateFlow<JarvisUiBanner?> = _banner.asStateFlow()

    val reactorAmplitude: StateFlow<Float> = combine(
        speechController.rmsAmplitude,
        liveVoiceManager.liveAmplitude,
        _isThinking,
        speechController.isSpeaking
    ) { sttAmp, liveAmp, thinking, speaking ->
        when {
            liveAmp > 0f -> liveAmp
            sttAmp > 0f -> sttAmp
            speaking -> 0.55f
            thinking -> 0.35f
            else -> 0.08f
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.08f)

    val coreVisualState: StateFlow<CoreVisualState> = combine(
        liveVoiceState,
        isListeningStt,
        _isThinking,
        isSpeakingTts,
        _pendingAction
    ) { live, listening, thinking, speaking, pending ->
        when {
            pending != null -> CoreVisualState.AWAITING_AUTH
            live is LiveVoiceState.Error -> CoreVisualState.ERROR
            live is LiveVoiceState.Active -> CoreVisualState.LIVE_ACTIVE
            live is LiveVoiceState.Connecting -> CoreVisualState.LIVE_CONNECTING
            listening -> CoreVisualState.LISTENING
            thinking -> CoreVisualState.THINKING
            speaking -> CoreVisualState.SPEAKING
            else -> CoreVisualState.STANDBY
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CoreVisualState.STANDBY)

    private var batteryAlertTriggeredForCycle = false

    init {
        viewModelScope.launch {
            val sessionId = repository.ensureDefaultData()
            _activeSessionId.value = sessionId
            // Never claim wake-word service is running on cold launch if the FGS isn't running
            if (!VoiceServiceBus.serviceRunning.value) {
                repository.preferences.setWakeListeningEnabled(false)
            }
        }
        observeVoiceServiceBus()
        observeBatteryRoutines()
        observeShakeWakeTrigger()
    }

    private fun observeShakeWakeTrigger() {
        viewModelScope.launch {
            hardwareMonitor.shakeWakeEvents.collect {
                showBanner("Phone shake detected — waking Jarvis voice...")
                if (telemetry.value.permissions.recordAudio) {
                    startClassicVoiceCapture()
                } else {
                    showBanner("Shake detected, but Microphone permission is required.", isError = true)
                }
            }
        }
    }

    private fun observeVoiceServiceBus() {
        viewModelScope.launch {
            VoiceServiceBus.wakeCommandEvents.collect { command ->
                showBanner("Wake-word detected: \"$command\"")
                sendUserPrompt(command)
            }
        }
        viewModelScope.launch {
            VoiceServiceBus.stopRequestedEvents.collect {
                speechController.stopListening()
                speechController.stopSpeaking()
                if (liveVoiceState.value is LiveVoiceState.Active ||
                    liveVoiceState.value is LiveVoiceState.Connecting
                ) {
                    liveVoiceManager.stopLiveConversation()
                }
                repository.preferences.setWakeListeningEnabled(false)
                showBanner("Microphone service stopped.")
            }
        }
        viewModelScope.launch {
            VoiceServiceBus.serviceErrorEvents.collect { err ->
                repository.preferences.setWakeListeningEnabled(false)
                showBanner(err, isError = true)
            }
        }
    }

    private fun observeBatteryRoutines() {
        viewModelScope.launch {
            telemetry.collect { snap ->
                if (snap.batteryPercent > 25) {
                    batteryAlertTriggeredForCycle = false
                } else if (!snap.isCharging && !batteryAlertTriggeredForCycle) {
                    val lowBattRoutines = repository.getAllRoutinesSync().filter {
                        it.isEnabled && it.triggerType == "BATTERY_LOW"
                    }
                    val triggered = lowBattRoutines.firstOrNull { r ->
                        val threshold = r.triggerValue.filter { it.isDigit() }.toIntOrNull() ?: 20
                        snap.batteryPercent <= threshold
                    }
                    if (triggered != null) {
                        batteryAlertTriggeredForCycle = true
                        showBanner("Battery at ${snap.batteryPercent}% — Routine \"${triggered.name}\" ready.")
                    }
                }
            }
        }
    }

    fun refreshPermissions() {
        telemetryMonitor.refreshSystemSnapshot()
        connectivityController.refreshState()
        hardwareMonitor.refreshSimTelemetry()
    }

    fun setShakeToWakeEnabled(enabled: Boolean) {
        hardwareMonitor.setShakeToWakeEnabled(enabled)
        showBanner(
            if (enabled) "Physical Shake-to-Wake sensor enabled. Shake your phone to talk to Jarvis."
            else "Physical Shake-to-Wake sensor disabled."
        )
    }

    private fun logAndReportConnectivity(actionType: String, outcome: CommandExecutionOutcome) {
        viewModelScope.launch {
            repository.logExecution(
                actionType = actionType,
                summary = outcome.message,
                status = outcome.status.displayLabel
            )
            showBanner(outcome.message, isError = !outcome.success)
            telemetryMonitor.refreshSystemSnapshot()
            connectivityController.refreshState()
        }
    }

    fun connectToWifiNetwork(ssid: String, password: String) {
        val outcome = connectivityController.connectToWifiNetwork(ssid, password)
        logAndReportConnectivity("CONNECT_WIFI", outcome)
    }

    fun openWifiConnectivityPanel() {
        val outcome = connectivityController.openWifiConnectivityPanel()
        logAndReportConnectivity("OPEN_WIFI_PANEL", outcome)
    }

    fun requestEnableBluetooth() {
        val outcome = connectivityController.requestEnableBluetooth()
        logAndReportConnectivity("ENABLE_BLUETOOTH", outcome)
    }

    fun openBluetoothSettings() {
        val outcome = connectivityController.openBluetoothSettings()
        logAndReportConnectivity("OPEN_BLUETOOTH_SETTINGS", outcome)
    }

    fun startBluetoothScan() {
        val outcome = connectivityController.startBluetoothScan()
        logAndReportConnectivity("SCAN_BLUETOOTH", outcome)
    }

    fun stopBluetoothScan() {
        connectivityController.stopBluetoothScan()
        showBanner("Bluetooth scan stopped.")
    }

    fun pairOrConnectBluetoothDevice(queryOrAddress: String) {
        val outcome = connectivityController.pairOrConnectBluetoothDevice(queryOrAddress)
        logAndReportConnectivity("CONNECT_BLUETOOTH", outcome)
    }

    fun dismissBanner() {
        _banner.value = null
    }

    fun showBanner(message: String, isError: Boolean = false) {
        _banner.value = JarvisUiBanner(message = message, isError = isError)
    }

    fun selectSession(sessionId: Long) {
        _activeSessionId.value = sessionId
    }

    fun startNewSession() {
        viewModelScope.launch {
            val id = repository.createNewSession("New Command Channel")
            _activeSessionId.value = id
            showBanner("New local conversation channel initialized.")
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            repository.deleteSession(sessionId)
            if (_activeSessionId.value == sessionId) {
                val next = repository.ensureDefaultData()
                _activeSessionId.value = next
            }
        }
    }

    fun handleCoreButtonPress() {
        when (settings.value.voiceMode) {
            VoiceInteractionMode.LIVE_API -> toggleLiveVoiceSession()
            VoiceInteractionMode.CLASSIC_COMMAND -> {
                if (isListeningStt.value) {
                    speechController.stopListening()
                } else if (isSpeakingTts.value) {
                    speechController.stopSpeaking()
                } else {
                    startClassicVoiceCapture()
                }
            }
        }
    }

    fun toggleLiveVoiceSession() {
        viewModelScope.launch {
            val current = liveVoiceState.value
            if (current is LiveVoiceState.Active || current is LiveVoiceState.Connecting) {
                liveVoiceManager.stopLiveConversation()
                if (!settings.value.wakeListeningEnabled) {
                    JarvisVoiceService.stop(appContext)
                }
                showBanner("Gemini Live link terminated.")
            } else {
                telemetryMonitor.refreshSystemSnapshot()
                if (!telemetry.value.permissions.recordAudio) {
                    showBanner("PERMISSION REQUIRED: Grant Microphone permission for Live Voice.", isError = true)
                    return@launch
                }
                if (!telemetryMonitor.hasActiveInternet()) {
                    showBanner("No internet connection. Connect to Wi-Fi or 5G to use Gemini Live Voice.", isError = true)
                    return@launch
                }
                speechController.stopListening()
                speechController.stopSpeaking()
                val fgsStarted = JarvisVoiceService.startLiveIndicator(appContext)
                if (!fgsStarted) {
                    showBanner("Android blocked starting the foreground microphone service.", isError = true)
                    return@launch
                }
                val memoriesList = repository.getAllMemoriesSync()
                val sysInstruction = aiBrain.buildLiveSystemInstruction(
                    settings = settings.value,
                    memories = memoriesList,
                    deviceContextSummary = "${telemetry.value.toAiSummary()} | ${hardwareState.value.toAiSummary()}"
                )
                _lastActiveModel.value = GEMINI_LIVE_MODEL
                liveVoiceManager.startLiveConversation(
                    voiceName = settings.value.liveVoiceName,
                    systemInstruction = sysInstruction
                )
                val postState = liveVoiceManager.state.value
                if (postState is LiveVoiceState.Error) {
                    JarvisVoiceService.stop(appContext)
                    showBanner(postState.message, isError = true)
                } else if (postState is LiveVoiceState.Active) {
                    showBanner("Gemini Live Voice ($GEMINI_LIVE_MODEL) connected.")
                }
            }
        }
    }

    fun startClassicVoiceCapture() {
        telemetryMonitor.refreshSystemSnapshot()
        if (!telemetry.value.permissions.recordAudio) {
            showBanner("PERMISSION REQUIRED: Grant Microphone permission to speak commands.", isError = true)
            return
        }
        viewModelScope.launch {
            if (liveVoiceState.value is LiveVoiceState.Active) {
                liveVoiceManager.stopLiveConversation()
                JarvisVoiceService.stop(appContext)
            }
            speechController.startListening(
                language = settings.value.language,
                onResult = { transcript ->
                    sendUserPrompt(transcript)
                },
                onError = { errMsg ->
                    showBanner(errMsg, isError = true)
                }
            )
        }
    }

    fun stopAllVoiceActivity() {
        viewModelScope.launch {
            speechController.stopListening()
            speechController.stopSpeaking()
            if (liveVoiceState.value is LiveVoiceState.Active ||
                liveVoiceState.value is LiveVoiceState.Connecting
            ) {
                liveVoiceManager.stopLiveConversation()
            }
            repository.preferences.setWakeListeningEnabled(false)
            JarvisVoiceService.stop(appContext)
        }
    }

    fun sendUserPrompt(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank() || _isThinking.value) return

        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: repository.ensureDefaultData().also {
                _activeSessionId.value = it
            }

            val matchingRoutine = repository.getAllRoutinesSync().firstOrNull { routine ->
                routine.isEnabled &&
                    routine.triggerType == "VOICE_PHRASE" &&
                    routine.triggerValue.isNotBlank() &&
                    trimmed.contains(routine.triggerValue, ignoreCase = true)
            }

            repository.addMessage(
                sessionId = sessionId,
                sender = "USER",
                text = trimmed
            )

            if (matchingRoutine != null) {
                val summary = executeRoutineInternal(matchingRoutine)
                repository.addMessage(
                    sessionId = sessionId,
                    sender = "JARVIS",
                    text = summary.message,
                    actionSummary = matchingRoutine.name,
                    actionStatus = summary.status.displayLabel
                )
                if (settings.value.autoSpeakReplies) {
                    speechController.speak(summary.message, settings.value)
                }
                return@launch
            }

            if (!telemetryMonitor.hasActiveInternet()) {
                val offlineMsg = "No internet connection detected. Connect to Wi-Fi or mobile data to query Gemini AI."
                repository.addMessage(
                    sessionId = sessionId,
                    sender = "SYSTEM",
                    text = offlineMsg,
                    actionStatus = ActionExecutionStatus.FAILED.displayLabel
                )
                showBanner(offlineMsg, isError = true)
                if (settings.value.autoSpeakReplies) {
                    speechController.speak(offlineMsg, settings.value)
                }
                return@launch
            }

            _isThinking.value = true
            _streamingReply.value = ""
            try {
                val history = repository.getRecentMessages(sessionId, limit = 12).dropLast(1)
                val mems = repository.getAllMemoriesSync()
                val smartDevices = repository.getAllSmartHomeEndpointsSync()

                val turn = aiBrain.processCommandTurn(
                    userMessage = trimmed,
                    historyMessages = history,
                    settings = settings.value,
                    memories = mems,
                    smartHomeDevices = smartDevices,
                    deviceContextSummary = "${telemetry.value.toAiSummary()} | ${hardwareState.value.toAiSummary()}",
                    onStreamProgress = { partial ->
                        _streamingReply.value = partial
                    }
                )

                _lastActiveModel.value = turn.modelUsed
                val action = turn.commandAction
                val initialStatus = when {
                    action == null -> "NONE"
                    action.requiresUserConfirmation -> "PENDING_CONFIRMATION"
                    else -> "PENDING"
                }

                val assistantMsgId = repository.addMessage(
                    sessionId = sessionId,
                    sender = "JARVIS",
                    text = turn.replyText,
                    detectedLanguage = turn.detectedLanguage,
                    attachedActionJson = action?.toJsonString(),
                    actionSummary = action?.summary,
                    actionStatus = initialStatus
                )

                var spokenText = turn.replyText
                if (action != null) {
                    if (action.requiresUserConfirmation) {
                        _pendingAction.value = PendingActionConfirmation(
                            action = action,
                            sourceMessageId = assistantMsgId
                        )
                    } else {
                        val outcome = commandExecutor.execute(action, smartDevices)
                        val realStatusLabel = outcome.status.displayLabel
                        repository.updateMessageActionStatus(assistantMsgId, realStatusLabel)
                        repository.logExecution(
                            actionType = action.type.name,
                            summary = outcome.message,
                            status = realStatusLabel
                        )
                        showBanner(outcome.message, isError = !outcome.success)
                        if (!outcome.spokenFeedback.isNullOrBlank()) {
                            spokenText = outcome.spokenFeedback
                        } else if (!outcome.success) {
                            spokenText = outcome.message
                        }
                    }
                }

                if (turn.memoryProposal != null) {
                    _pendingMemory.value = turn.memoryProposal
                }

                if (settings.value.autoSpeakReplies && liveVoiceState.value !is LiveVoiceState.Active) {
                    speechController.speak(
                        text = spokenText,
                        settings = settings.value,
                        detectedLanguageCode = turn.detectedLanguage
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI turn timed out", e)
                val err = "Gemini request timed out after fallback attempt. Check your internet connection and try again."
                repository.addMessage(sessionId = sessionId, sender = "SYSTEM", text = err)
                showBanner(err, isError = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI turn failed", e)
                val err = e.localizedMessage ?: "AI processing failed."
                repository.addMessage(sessionId = sessionId, sender = "SYSTEM", text = "Error: $err")
                showBanner(err, isError = true)
            } finally {
                _isThinking.value = false
                _streamingReply.value = ""
            }
        }
    }

    fun approvePendingAction() {
        val pending = _pendingAction.value ?: return
        _pendingAction.value = null
        viewModelScope.launch {
            val endpoints = repository.getAllSmartHomeEndpointsSync()
            val outcome = commandExecutor.execute(pending.action, endpoints)
            val realStatus = outcome.status.displayLabel
            pending.sourceMessageId?.let {
                repository.updateMessageActionStatus(it, realStatus)
            }
            repository.logExecution(
                actionType = pending.action.type.name,
                summary = outcome.message,
                status = realStatus,
                routineId = pending.routineId
            )
            showBanner(outcome.message, isError = !outcome.success)
        }
    }

    fun cancelPendingAction() {
        val pending = _pendingAction.value ?: return
        _pendingAction.value = null
        viewModelScope.launch {
            val cancelLabel = ActionExecutionStatus.CANCELLED.displayLabel
            pending.sourceMessageId?.let {
                repository.updateMessageActionStatus(it, cancelLabel)
            }
            repository.logExecution(
                actionType = pending.action.type.name,
                summary = "User cancelled: ${pending.action.summary}",
                status = cancelLabel,
                routineId = pending.routineId
            )
            showBanner("Action cancelled by user.")
        }
    }

    fun approvePendingMemory() {
        val proposal = _pendingMemory.value ?: return
        _pendingMemory.value = null
        viewModelScope.launch {
            repository.saveMemory(proposal.category, proposal.key, proposal.value)
            showBanner("Saved preference: ${proposal.key}")
        }
    }

    fun dismissPendingMemory() {
        _pendingMemory.value = null
    }

    fun addManualMemory(category: String, key: String, value: String) {
        if (key.isBlank() || value.isBlank()) return
        viewModelScope.launch {
            repository.saveMemory(category, key.trim(), value.trim())
            showBanner("Memory stored locally.")
        }
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch {
            repository.deleteMemory(id)
        }
    }

    fun executeQuickAction(action: JarvisCommandAction) {
        if (action.requiresUserConfirmation) {
            _pendingAction.value = PendingActionConfirmation(action = action)
            return
        }
        viewModelScope.launch {
            val endpoints = repository.getAllSmartHomeEndpointsSync()
            val outcome = commandExecutor.execute(action, endpoints)
            repository.logExecution(
                actionType = action.type.name,
                summary = outcome.message,
                status = outcome.status.displayLabel
            )
            showBanner(outcome.message, isError = !outcome.success)
            if (!outcome.spokenFeedback.isNullOrBlank() && settings.value.autoSpeakReplies) {
                speechController.speak(outcome.spokenFeedback, settings.value)
            }
        }
    }

    fun executeRoutine(routine: AutomationRoutineEntity) {
        viewModelScope.launch {
            val summary = executeRoutineInternal(routine)
            showBanner(summary.message, isError = summary.status != ActionExecutionStatus.EXECUTED)
        }
    }

    private data class RoutineSummary(
        val status: ActionExecutionStatus,
        val message: String
    )

    private suspend fun executeRoutineInternal(routine: AutomationRoutineEntity): RoutineSummary {
        val actions = JarvisCommandAction.listFromJsonArrayString(routine.actionsJson)
        if (actions.isEmpty()) {
            return RoutineSummary(
                ActionExecutionStatus.FAILED,
                "Routine \"${routine.name}\" has no actions configured."
            )
        }
        val endpoints = repository.getAllSmartHomeEndpointsSync()
        val statuses = mutableListOf<ActionExecutionStatus>()
        var queuedConfirmation = false

        for (action in actions) {
            if (action.requiresUserConfirmation || routine.requiresConfirmation) {
                _pendingAction.value = PendingActionConfirmation(
                    action = action,
                    routineId = routine.id
                )
                queuedConfirmation = true
                break
            } else {
                val outcome = commandExecutor.execute(action, endpoints)
                statuses.add(outcome.status)
                repository.logExecution(
                    actionType = action.type.name,
                    summary = "[${routine.name}] ${outcome.message}",
                    status = outcome.status.displayLabel,
                    routineId = routine.id
                )
            }
        }
        repository.markRoutineExecuted(routine.id)

        if (queuedConfirmation) {
            return RoutineSummary(
                ActionExecutionStatus.EXECUTED,
                "Routine \"${routine.name}\" requires your authorization to continue."
            )
        }

        val executedCount = statuses.count { it == ActionExecutionStatus.EXECUTED }
        val permCount = statuses.count { it == ActionExecutionStatus.PERMISSION_REQUIRED }
        val missingCount = statuses.count { it == ActionExecutionStatus.APPLICATION_NOT_INSTALLED }
        val failedCount = statuses.count { it == ActionExecutionStatus.FAILED }

        return when {
            permCount > 0 -> RoutineSummary(
                ActionExecutionStatus.PERMISSION_REQUIRED,
                "${routine.name}: $executedCount executed, $permCount permission required."
            )
            missingCount > 0 -> RoutineSummary(
                ActionExecutionStatus.APPLICATION_NOT_INSTALLED,
                "${routine.name}: $executedCount executed, $missingCount app(s) not installed."
            )
            failedCount > 0 -> RoutineSummary(
                ActionExecutionStatus.FAILED,
                "${routine.name}: $executedCount executed, $failedCount failed."
            )
            else -> RoutineSummary(
                ActionExecutionStatus.EXECUTED,
                "Executed routine \"${routine.name}\" ($executedCount/${statuses.size} steps)."
            )
        }
    }

    fun toggleRoutineEnabled(routine: AutomationRoutineEntity, enabled: Boolean) {
        viewModelScope.launch {
            repository.setRoutineEnabled(routine.id, enabled)
            routineScheduler.syncRoutineSchedule(routine.copy(isEnabled = enabled))
        }
    }

    fun createRoutine(
        name: String,
        description: String,
        triggerType: String,
        triggerValue: String,
        actions: List<JarvisCommandAction>,
        requiresConfirmation: Boolean
    ) {
        if (name.isBlank() || actions.isEmpty()) return
        viewModelScope.launch {
            val entity = AutomationRoutineEntity(
                name = name.trim(),
                description = description.trim().ifBlank { actions.joinToString(", ") { it.summary } },
                triggerType = triggerType,
                triggerValue = triggerValue.trim(),
                actionsJson = JarvisCommandAction.listToJsonArrayString(actions),
                isEnabled = true,
                requiresConfirmation = requiresConfirmation
            )
            val newId = repository.saveRoutine(entity)
            routineScheduler.syncRoutineSchedule(entity.copy(id = newId))
            showBanner("Created automation routine \"$name\".")
        }
    }

    fun deleteRoutine(routineId: Long) {
        viewModelScope.launch {
            routineScheduler.cancelRoutineSchedule(routineId)
            repository.deleteRoutine(routineId)
            showBanner("Routine deleted.")
        }
    }

    fun addSmartHomeEndpoint(deviceName: String, roomName: String, webhookUrl: String) {
        if (deviceName.isBlank() || webhookUrl.isBlank()) return
        viewModelScope.launch {
            repository.saveSmartHomeEndpoint(
                SmartHomeEndpointEntity(
                    deviceName = deviceName.trim(),
                    roomName = roomName.trim().ifBlank { "Home" },
                    webhookUrl = webhookUrl.trim()
                )
            )
            showBanner("Registered smart-home endpoint: $deviceName")
        }
    }

    fun deleteSmartHomeEndpoint(id: Long) {
        viewModelScope.launch { repository.deleteSmartHomeEndpoint(id) }
    }

    // Settings Mutations
    fun setVoiceMode(mode: VoiceInteractionMode) = viewModelScope.launch {
        if (mode == VoiceInteractionMode.CLASSIC_COMMAND && liveVoiceState.value is LiveVoiceState.Active) {
            liveVoiceManager.stopLiveConversation()
            if (!settings.value.wakeListeningEnabled) JarvisVoiceService.stop(appContext)
        }
        repository.preferences.setVoiceMode(mode)
    }

    fun setTtsSpeed(speed: Float) = viewModelScope.launch { repository.preferences.setTtsSpeed(speed) }
    fun setTtsPitch(pitch: Float) = viewModelScope.launch { repository.preferences.setTtsPitch(pitch) }
    fun setTtsVolume(volume: Float) = viewModelScope.launch { repository.preferences.setTtsVolume(volume) }
    fun setPreferMaleVoice(prefer: Boolean) = viewModelScope.launch { repository.preferences.setPreferMaleVoice(prefer) }
    fun setPreferredTtsVoice(name: String) = viewModelScope.launch { repository.preferences.setPreferredTtsVoice(name) }
    fun setLiveVoiceName(name: String) = viewModelScope.launch { repository.preferences.setLiveVoiceName(name) }
    fun setLanguage(lang: AssistantLanguage) = viewModelScope.launch { repository.preferences.setLanguage(lang) }
    fun setPersonalityPreset(preset: PersonalityPreset) = viewModelScope.launch { repository.preferences.setPersonalityPreset(preset) }
    fun setCustomPersonalityPrompt(prompt: String) = viewModelScope.launch { repository.preferences.setCustomPersonalityPrompt(prompt) }
    fun setWakeWord(word: String) = viewModelScope.launch { repository.preferences.setWakeWord(word) }
    fun setAutoSpeakReplies(enabled: Boolean) = viewModelScope.launch { repository.preferences.setAutoSpeakReplies(enabled) }
    fun setRequireBiometric(enabled: Boolean) = viewModelScope.launch { repository.preferences.setRequireBiometric(enabled) }

    fun setWakeListeningEnabled(enabled: Boolean) = viewModelScope.launch {
        telemetryMonitor.refreshSystemSnapshot()
        if (enabled && !telemetry.value.permissions.recordAudio) {
            repository.preferences.setWakeListeningEnabled(false)
            showBanner("PERMISSION REQUIRED: Microphone permission is required for visible wake-word listening.", isError = true)
            return@launch
        }
        if (enabled) {
            val started = JarvisVoiceService.startWakeWordListening(appContext, settings.value.wakeWord)
            repository.preferences.setWakeListeningEnabled(started)
            if (started) {
                showBanner("Starting visible wake-word foreground service...")
            } else {
                showBanner("Android blocked starting wake-word foreground service.", isError = true)
            }
        } else {
            repository.preferences.setWakeListeningEnabled(false)
            if (liveVoiceState.value !is LiveVoiceState.Active) {
                JarvisVoiceService.stop(appContext)
            }
            showBanner("Wake-word listening stopped.")
        }
    }

    fun testJarvisVoice() {
        val sample = when (settings.value.language) {
            AssistantLanguage.HINDI -> "नमस्ते सर, जार्विस के सभी सिस्टम पूरी तरह से ऑनलाइन हैं।"
            AssistantLanguage.URDU -> "السلام علیکم سر، جاروس کے تمام سسٹمز آن لائن ہیں۔"
            else -> "All primary systems are online and operating at peak efficiency, Sir."
        }
        val code = when (settings.value.language) {
            AssistantLanguage.HINDI -> "HI"
            AssistantLanguage.URDU -> "UR"
            else -> "EN"
        }
        speechController.speak(sample, settings.value, code)
    }

    fun clearAllConversations() = viewModelScope.launch {
        val freshId = repository.clearAllConversations()
        _activeSessionId.value = freshId
        showBanner("All conversation history cleared.")
    }

    fun wipeAllLocalData() = viewModelScope.launch {
        val freshId = repository.wipeAllLocalData()
        _activeSessionId.value = freshId
        showBanner("All local chats, memories, logs, and smart-home endpoints wiped.")
    }

    override fun onCleared() {
        super.onCleared()
        speechController.release()
        telemetryMonitor.release()
        connectivityController.release()
        hardwareMonitor.release()
    }
}
