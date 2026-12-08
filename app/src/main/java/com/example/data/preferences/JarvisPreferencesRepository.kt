package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.jarvisDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_settings_store"
)

enum class VoiceInteractionMode {
    LIVE_API,
    CLASSIC_COMMAND
}

enum class AssistantLanguage(val label: String, val localeTag: String) {
    AUTO("Auto (EN / HI / UR)", "en-IN"),
    ENGLISH("English", "en-GB"),
    HINDI("Hindi (हिन्दी)", "hi-IN"),
    URDU("Urdu (اردو)", "ur-PK")
}

enum class PersonalityPreset(val displayName: String, val directive: String) {
    STARK_BUTLER(
        "Classic JARVIS Butler",
        "You are JARVIS, a razor-sharp, polite, subtly witty British AI butler inspired by Tony Stark's assistant. Address the user respectfully as 'Sir' or 'Boss' occasionally, stay concise, proactive, and technically articulate."
    ),
    TACTICAL_OPS(
        "Tactical Mission Control",
        "You are JARVIS Tactical Ops. Deliver crisp, mission-control briefings with zero fluff, high precision, and direct confirmation of system actions."
    ),
    WARM_COMPANION(
        "Warm Multilingual Companion",
        "You are JARVIS, a warm, supportive, conversational AI partner fluent in natural English, Hindi, Hinglish, and Urdu. Match the user's tone and script naturally."
    ),
    CUSTOM(
        "Custom Persona",
        ""
    )
}

data class JarvisSettings(
    val voiceMode: VoiceInteractionMode = VoiceInteractionMode.LIVE_API,
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 0.88f,
    val ttsVolume: Float = 0.9f,
    val preferMaleVoice: Boolean = true,
    val preferredTtsVoiceName: String = "",
    val liveVoiceName: String = "Charon", // Male deep Stark-like Gemini Live voice (Charon / Fenrir / Orus / Puck)
    val language: AssistantLanguage = AssistantLanguage.AUTO,
    val personalityPreset: PersonalityPreset = PersonalityPreset.STARK_BUTLER,
    val customPersonalityPrompt: String = "",
    val wakeWord: String = "jarvis",
    val wakeListeningEnabled: Boolean = false,
    val autoSpeakReplies: Boolean = true,
    val requireBiometricForSensitive: Boolean = false
)

class JarvisPreferencesRepository(private val context: Context) {

    private object Keys {
        val VOICE_MODE = stringPreferencesKey("voice_mode")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_VOLUME = floatPreferencesKey("tts_volume")
        val PREFER_MALE_VOICE = booleanPreferencesKey("prefer_male_voice")
        val PREFERRED_TTS_VOICE = stringPreferencesKey("preferred_tts_voice")
        val LIVE_VOICE_NAME = stringPreferencesKey("live_voice_name")
        val LANGUAGE = stringPreferencesKey("language")
        val PERSONALITY_PRESET = stringPreferencesKey("personality_preset")
        val CUSTOM_PERSONALITY = stringPreferencesKey("custom_personality")
        val WAKE_WORD = stringPreferencesKey("wake_word")
        val WAKE_LISTENING_ENABLED = booleanPreferencesKey("wake_listening_enabled")
        val AUTO_SPEAK_REPLIES = booleanPreferencesKey("auto_speak_replies")
        val REQUIRE_BIOMETRIC = booleanPreferencesKey("require_biometric")
    }

    val settingsFlow: Flow<JarvisSettings> = context.jarvisDataStore.data.map { prefs ->
        JarvisSettings(
            voiceMode = prefs[Keys.VOICE_MODE]?.let {
                runCatching { VoiceInteractionMode.valueOf(it) }.getOrNull()
            } ?: VoiceInteractionMode.LIVE_API,
            ttsSpeed = prefs[Keys.TTS_SPEED] ?: 1.0f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 0.88f,
            ttsVolume = prefs[Keys.TTS_VOLUME] ?: 0.9f,
            preferMaleVoice = prefs[Keys.PREFER_MALE_VOICE] ?: true,
            preferredTtsVoiceName = prefs[Keys.PREFERRED_TTS_VOICE] ?: "",
            liveVoiceName = prefs[Keys.LIVE_VOICE_NAME] ?: "Charon",
            language = prefs[Keys.LANGUAGE]?.let {
                runCatching { AssistantLanguage.valueOf(it) }.getOrNull()
            } ?: AssistantLanguage.AUTO,
            personalityPreset = prefs[Keys.PERSONALITY_PRESET]?.let {
                runCatching { PersonalityPreset.valueOf(it) }.getOrNull()
            } ?: PersonalityPreset.STARK_BUTLER,
            customPersonalityPrompt = prefs[Keys.CUSTOM_PERSONALITY] ?: "",
            wakeWord = prefs[Keys.WAKE_WORD] ?: "jarvis",
            wakeListeningEnabled = prefs[Keys.WAKE_LISTENING_ENABLED] ?: false,
            autoSpeakReplies = prefs[Keys.AUTO_SPEAK_REPLIES] ?: true,
            requireBiometricForSensitive = prefs[Keys.REQUIRE_BIOMETRIC] ?: false
        )
    }

    suspend fun setVoiceMode(mode: VoiceInteractionMode) {
        context.jarvisDataStore.edit { it[Keys.VOICE_MODE] = mode.name }
    }

    suspend fun setTtsSpeed(speed: Float) {
        context.jarvisDataStore.edit { it[Keys.TTS_SPEED] = speed.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setTtsPitch(pitch: Float) {
        context.jarvisDataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.5f, 1.5f) }
    }

    suspend fun setTtsVolume(volume: Float) {
        context.jarvisDataStore.edit { it[Keys.TTS_VOLUME] = volume.coerceIn(0.1f, 1.0f) }
    }

    suspend fun setPreferMaleVoice(preferMale: Boolean) {
        context.jarvisDataStore.edit { it[Keys.PREFER_MALE_VOICE] = preferMale }
    }

    suspend fun setPreferredTtsVoice(voiceName: String) {
        context.jarvisDataStore.edit { it[Keys.PREFERRED_TTS_VOICE] = voiceName }
    }

    suspend fun setLiveVoiceName(voiceName: String) {
        context.jarvisDataStore.edit { it[Keys.LIVE_VOICE_NAME] = voiceName }
    }

    suspend fun setLanguage(language: AssistantLanguage) {
        context.jarvisDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setPersonalityPreset(preset: PersonalityPreset) {
        context.jarvisDataStore.edit { it[Keys.PERSONALITY_PRESET] = preset.name }
    }

    suspend fun setCustomPersonalityPrompt(prompt: String) {
        context.jarvisDataStore.edit { it[Keys.CUSTOM_PERSONALITY] = prompt }
    }

    suspend fun setWakeWord(word: String) {
        val cleaned = word.trim().lowercase().ifBlank { "jarvis" }
        context.jarvisDataStore.edit { it[Keys.WAKE_WORD] = cleaned }
    }

    suspend fun setWakeListeningEnabled(enabled: Boolean) {
        context.jarvisDataStore.edit { it[Keys.WAKE_LISTENING_ENABLED] = enabled }
    }

    suspend fun setAutoSpeakReplies(enabled: Boolean) {
        context.jarvisDataStore.edit { it[Keys.AUTO_SPEAK_REPLIES] = enabled }
    }

    suspend fun setRequireBiometric(enabled: Boolean) {
        context.jarvisDataStore.edit { it[Keys.REQUIRE_BIOMETRIC] = enabled }
    }
}
