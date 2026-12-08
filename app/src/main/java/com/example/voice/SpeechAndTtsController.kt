package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.preferences.AssistantLanguage
import com.example.data.preferences.JarvisSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "SpeechAndTts"

data class TtsVoiceOption(
    val name: String,
    val displayLabel: String,
    val localeTag: String,
    val isLikelyMale: Boolean
)

class SpeechAndTtsController(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _rmsAmplitude = MutableStateFlow(0f)
    val rmsAmplitude: StateFlow<Float> = _rmsAmplitude.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<TtsVoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<TtsVoiceOption>> = _availableVoices.asStateFlow()

    private val _isTtsReady = MutableStateFlow(false)
    val isTtsReady: StateFlow<Boolean> = _isTtsReady.asStateFlow()

    private data class PendingSpeech(
        val text: String,
        val settings: JarvisSettings,
        val langCode: String
    )
    private var pendingSpeech: PendingSpeech? = null

    private var onFinalResultCallback: ((String) -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null

    init {
        initTts()
    }

    private fun initTts() {
        textToSpeech = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                _isTtsReady.value = true
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _isSpeaking.value = false
                    }
                })
                refreshAvailableVoices()
                pendingSpeech?.let { queued ->
                    pendingSpeech = null
                    speak(queued.text, queued.settings, queued.langCode)
                }
            } else {
                ttsReady = false
                _isTtsReady.value = false
                Log.e(TAG, "TextToSpeech initialization failed with status $status")
            }
        }
    }

    private fun refreshAvailableVoices() {
        val tts = textToSpeech ?: return
        val voices = runCatching { tts.voices.orEmpty() }.getOrDefault(emptyList())
        val supportedLangs = setOf("en", "hi", "ur")
        val filtered = voices
            .filter { v -> v.locale != null && v.locale.language in supportedLangs }
            .map { v ->
                val lower = v.name.lowercase()
                val likelyMale = lower.contains("male") ||
                    lower.contains("-m-") ||
                    lower.contains("gbr-network") ||
                    lower.contains("en-gb-x-gbb") ||
                    lower.contains("en-gb-x-gbd") ||
                    lower.contains("en-us-x-iom") ||
                    lower.contains("en-us-x-tpd") ||
                    lower.contains("hi-in-x-hid") ||
                    lower.contains("ur-pk-x-urm")
                val tag = v.locale.toLanguageTag()
                val genderTag = if (likelyMale) "Male" else "Standard"
                TtsVoiceOption(
                    name = v.name,
                    displayLabel = "${v.locale.displayLanguage} (${v.locale.country}) • $genderTag • ${v.name.takeLast(8)}",
                    localeTag = tag,
                    isLikelyMale = likelyMale
                )
            }
            .sortedWith(compareByDescending<TtsVoiceOption> { it.isLikelyMale }.thenBy { it.localeTag })
            .take(24)
        _availableVoices.value = filtered
    }

    fun startListening(
        language: AssistantLanguage,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        onFinalResultCallback = onResult
        onErrorCallback = onError

        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("Android Speech Recognition is unavailable on this device.")
                return@post
            }
            stopSpeaking()
            destroyRecognizerInternal()

            val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                    _partialTranscript.value = ""
                }

                override fun onBeginningOfSpeech() {
                    _isListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                    _rmsAmplitude.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _isListening.value = false
                    _rmsAmplitude.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _rmsAmplitude.value = 0f
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Network issue during speech recognition."
                        SpeechRecognizer.ERROR_NO_MATCH -> "I didn't catch that. Please try speaking again."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is currently busy."
                        else -> "Speech recognition error ($error)."
                    }
                    onErrorCallback?.invoke(msg)
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _rmsAmplitude.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val transcript = matches?.firstOrNull()?.trim().orEmpty()
                    _partialTranscript.value = transcript
                    if (transcript.isNotBlank()) {
                        onFinalResultCallback?.invoke(transcript)
                    } else {
                        onErrorCallback?.invoke("No speech recognized.")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.localeTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            }
            try {
                recognizer.startListening(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start listening", e)
                _isListening.value = false
                onError("Unable to start voice recognition: ${e.localizedMessage}")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            _isListening.value = false
            _rmsAmplitude.value = 0f
            runCatching { speechRecognizer?.stopListening() }
            destroyRecognizerInternal()
        }
    }

    fun speak(
        text: String,
        settings: JarvisSettings,
        detectedLanguageCode: String = "EN"
    ) {
        if (text.isBlank()) return
        val tts = textToSpeech
        if (!ttsReady || tts == null) {
            pendingSpeech = PendingSpeech(text, settings, detectedLanguageCode)
            return
        }

        tts.setSpeechRate(settings.ttsSpeed.coerceIn(0.5f, 2.0f))
        tts.setPitch(settings.ttsPitch.coerceIn(0.5f, 1.5f))

        val targetLocale = when (detectedLanguageCode.uppercase()) {
            "HI" -> Locale.forLanguageTag("hi-IN")
            "UR" -> Locale.forLanguageTag("ur-PK")
            else -> if (settings.language == AssistantLanguage.ENGLISH) {
                Locale.UK
            } else {
                Locale.forLanguageTag(settings.language.localeTag)
            }
        }

        val allVoices = runCatching { tts.voices.orEmpty() }.getOrDefault(emptyList())
        val explicitVoice = settings.preferredTtsVoiceName.takeIf { it.isNotBlank() }?.let { chosen ->
            allVoices.firstOrNull { it.name == chosen }
        }

        if (explicitVoice != null && detectedLanguageCode == "EN") {
            tts.voice = explicitVoice
        } else {
            val langMatches = allVoices.filter {
                it.locale?.language.equals(targetLocale.language, ignoreCase = true)
            }
            val selected = if (settings.preferMaleVoice) {
                langMatches.firstOrNull { v ->
                    val n = v.name.lowercase()
                    n.contains("male") || n.contains("gbb") || n.contains("gbd") ||
                        n.contains("iom") || n.contains("hid") || n.contains("urm")
                } ?: langMatches.firstOrNull()
            } else {
                langMatches.firstOrNull()
            }
            if (selected != null) {
                tts.voice = selected
            } else {
                tts.language = targetLocale
            }
        }

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, settings.ttsVolume.coerceIn(0.1f, 1.0f))
        }
        val utteranceId = UUID.randomUUID().toString()
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    fun stopSpeaking() {
        runCatching { textToSpeech?.stop() }
        _isSpeaking.value = false
    }

    private fun destroyRecognizerInternal() {
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
    }

    fun release() {
        mainHandler.post { destroyRecognizerInternal() }
        runCatching {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        }
        textToSpeech = null
        ttsReady = false
    }
}
