package com.example.ai

import android.annotation.SuppressLint
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sin

private const val TAG = "JarvisLiveVoice"
const val GEMINI_LIVE_MODEL = "gemini-4-live"

sealed interface LiveVoiceState {
    data object Disconnected : LiveVoiceState
    data object Connecting : LiveVoiceState
    data class Active(val voiceName: String, val connectedAtMs: Long) : LiveVoiceState
    data class Error(val message: String) : LiveVoiceState
}

@OptIn(PublicPreviewAPI::class)
class JarvisLiveVoiceManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeSession: LiveSession? = null
    private var pulseJob: Job? = null

    private val _state = MutableStateFlow<LiveVoiceState>(LiveVoiceState.Disconnected)
    val state: StateFlow<LiveVoiceState> = _state.asStateFlow()

    private val _liveAmplitude = MutableStateFlow(0f)
    val liveAmplitude: StateFlow<Float> = _liveAmplitude.asStateFlow()

    @SuppressLint("MissingPermission")
    suspend fun startLiveConversation(
        voiceName: String,
        systemInstruction: Content
    ) {
        if (_state.value is LiveVoiceState.Connecting || _state.value is LiveVoiceState.Active) {
            return
        }
        _state.value = LiveVoiceState.Connecting
        try {
            val safeVoice = voiceName.ifBlank { "Charon" }
            val liveModel = Firebase.ai.liveModel(
                modelName = GEMINI_LIVE_MODEL,
                generationConfig = liveGenerationConfig {
                    responseModality = ResponseModality.AUDIO
                    speechConfig = SpeechConfig(voice = Voice(safeVoice))
                },
                systemInstruction = systemInstruction
            )

            val session = kotlinx.coroutines.withTimeout(20_000L) {
                liveModel.connect()
            }
            activeSession = session
            session.startAudioConversation()
            _state.value = LiveVoiceState.Active(
                voiceName = safeVoice,
                connectedAtMs = System.currentTimeMillis()
            )
            startHarmonicPulse()
            Log.d(TAG, "Gemini Live session ($GEMINI_LIVE_MODEL) active with voice $safeVoice")
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Log.e(TAG, "Timed out connecting to Gemini Live API", e)
            cleanupSession()
            _state.value = LiveVoiceState.Error("Timed out connecting to Gemini Live. Check your internet connection.")
        } catch (e: CancellationException) {
            cleanupSession()
            throw e
        } catch (e: SecurityException) {
            Log.e(TAG, "Microphone permission denied for Gemini Live API", e)
            cleanupSession()
            _state.value = LiveVoiceState.Error("Microphone permission is required for Live Voice.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to establish Gemini Live API session", e)
            cleanupSession()
            _state.value = LiveVoiceState.Error(
                e.localizedMessage ?: "Could not connect to Gemini Live ($GEMINI_LIVE_MODEL)."
            )
        }
    }

    suspend fun stopLiveConversation() {
        cleanupSession()
        _state.value = LiveVoiceState.Disconnected
    }

    private fun startHarmonicPulse() {
        pulseJob?.cancel()
        pulseJob = scope.launch {
            var phase = 0.0
            while (isActive && _state.value is LiveVoiceState.Active) {
                phase += 0.22
                val level = ((sin(phase) + sin(phase * 2.3) * 0.45) * 0.35 + 0.55).toFloat()
                    .coerceIn(0.15f, 0.95f)
                _liveAmplitude.value = level
                delay(65L)
            }
            _liveAmplitude.value = 0f
        }
    }

    private suspend fun cleanupSession() {
        pulseJob?.cancel()
        pulseJob = null
        _liveAmplitude.value = 0f
        val session = activeSession
        activeSession = null
        if (session != null) {
            runCatching { session.stopAudioConversation() }
            runCatching { session.close() }
        }
    }
}
