package com.example.ai

import android.util.Log
import com.example.data.db.ChatMessageEntity
import com.example.data.db.SmartHomeEndpointEntity
import com.example.data.db.UserMemoryEntity
import com.example.data.preferences.AssistantLanguage
import com.example.data.preferences.JarvisSettings
import com.example.data.preferences.PersonalityPreset
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "JarvisAiBrain"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class JarvisAiBrain {

    private val responseSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "reply" to Schema.string(
                    description = "Natural, helpful response in the user's language (English, Hindi, or Urdu)."
                ),
                "language" to Schema.enumeration(
                    values = listOf("EN", "HI", "UR"),
                    description = "Primary language code of the reply."
                ),
                "actionType" to Schema.enumeration(
                    values = JarvisActionType.entries.map { it.name },
                    description = "Phone or app command to execute, or NONE for conversational answers."
                ),
                "actionTarget" to Schema.string(
                    description = "Primary target: app name, phone number, email, contact, time HH:mm, seconds, destination, query, volume channel, settings panel, or smart-home device name."
                ),
                "actionValue" to Schema.string(
                    description = "Secondary parameter: message text, alarm/timer label, email subject, volume 0-100/UP/DOWN/MUTE, media command, or smart-home state."
                ),
                "actionExtra" to Schema.string(
                    description = "Optional extra field such as email body or calendar details."
                ),
                "actionSummary" to Schema.string(
                    description = "Short human-readable summary of the action."
                ),
                "memoryCategory" to Schema.enumeration(
                    values = listOf("NONE", "PREFERENCE", "CONTACT_ALIAS", "SMART_HOME", "FACT"),
                    description = "Set if the user explicitly asked Jarvis to remember a preference or fact; otherwise NONE."
                ),
                "memoryKey" to Schema.string(
                    description = "Short title for the remembered preference."
                ),
                "memoryValue" to Schema.string(
                    description = "Value of the preference to remember."
                )
            ),
            optionalProperties = listOf(
                "actionTarget",
                "actionValue",
                "actionExtra",
                "actionSummary",
                "memoryCategory",
                "memoryKey",
                "memoryValue"
            )
        )
    }

    private fun buildSystemInstruction(
        settings: JarvisSettings,
        memories: List<UserMemoryEntity>,
        smartHomeDevices: List<SmartHomeEndpointEntity>,
        deviceContextSummary: String
    ): Content {
        val persona = when (settings.personalityPreset) {
            PersonalityPreset.CUSTOM -> settings.customPersonalityPrompt.ifBlank {
                PersonalityPreset.STARK_BUTLER.directive
            }
            else -> settings.personalityPreset.directive
        }

        val languageRule = when (settings.language) {
            AssistantLanguage.AUTO ->
                "Detect whether the user writes or speaks in English, Hindi (Devanagari or Hinglish), or Urdu (Urdu script or Roman Urdu), and reply naturally in that same language."
            AssistantLanguage.ENGLISH -> "Respond in clear, natural English."
            AssistantLanguage.HINDI -> "Respond in natural Hindi (हिन्दी or friendly Hinglish if the user uses Roman script)."
            AssistantLanguage.URDU -> "Respond in natural Urdu (اردو or Roman Urdu matching the user)."
        }

        val memoryBlock = if (memories.isEmpty()) {
            "No user memories saved yet."
        } else {
            memories.joinToString("\n") { "- [${it.category}] ${it.memoryKey}: ${it.memoryValue}" }
        }

        val smartHomeBlock = if (smartHomeDevices.isEmpty()) {
            "No custom smart-home webhooks registered (can still launch Google Home or Mi Home)."
        } else {
            smartHomeDevices.joinToString("\n") { "- ${it.deviceName} (${it.roomName})" }
        }

        val prompt = buildString {
            appendLine(persona)
            appendLine()
            appendLine("LANGUAGE DIRECTIVE:")
            appendLine(languageRule)
            appendLine()
            appendLine("DEVICE CONTEXT:")
            appendLine(deviceContextSummary)
            appendLine()
            appendLine("USER-APPROVED MEMORIES:")
            appendLine(memoryBlock)
            appendLine()
            appendLine("REGISTERED SMART HOME DEVICES:")
            appendLine(smartHomeBlock)
            appendLine()
            appendLine("COMMAND DISPATCH RULES:")
            appendLine("- Only populate actionType (other than NONE) when the user genuinely asks to perform an action on the phone or an integrated app.")
            appendLine("- Supported actions: OPEN_APP, SET_VOLUME (target=MEDIA|RING|ALARM, value=0..100|UP|DOWN|MUTE), OPEN_SETTINGS_PANEL (target=WIFI|BLUETOOTH|VOLUME|DISPLAY|GENERAL), CONNECT_WIFI (target=wifi_ssid_or_empty, value=password_optional), TOGGLE_BLUETOOTH, CONNECT_BLUETOOTH (target=device_name_or_empty), SCAN_BLUETOOTH, SET_ALARM (target=HH:mm, value=label), SET_TIMER (target=seconds, value=label), SET_REMINDER (target=minutes, value=text), MAKE_CALL (target=phone_number_or_contact_name), PREPARE_SMS (target=number_or_contact_name, value=message), SEND_WHATSAPP (target=number_or_contact_name, value=message), SEND_EMAIL (target=email, value=subject, extra=body), OPEN_MAPS (target=place, value=NAVIGATE|SEARCH), CREATE_CALENDAR_EVENT (target=title, value=notes), SEARCH_YOUTUBE (target=query), OPEN_INSTAGRAM (target=username_or_home), OPEN_CAMERA (target=PHOTO|VIDEO), OPEN_CONTACTS, MEDIA_CONTROL (target=PLAY_PAUSE|NEXT|PREVIOUS), READ_NOTIFICATIONS, NAVIGATE_SCREEN (target=BACK|HOME|RECENTS|NOTIFICATIONS|QUICK_SETTINGS|SCREENSHOT), READ_CURRENT_SCREEN, CLICK_ON_SCREEN (target=visible_button_or_text), SCROLL_SCREEN (target=DOWN|UP), READ_HARDWARE_SENSORS, SMART_HOME_CONTROL (target=device_or_app, value=state).")
            appendLine("- For sensitive actions (MAKE_CALL, PREPARE_SMS, SEND_WHATSAPP, SEND_EMAIL, CLICK_ON_SCREEN, SMART_HOME_CONTROL), acknowledge in your reply that you are presenting an authorization confirmation first.")
            appendLine("- If the user says 'remember that...' or shares a clear personal preference, populate memoryCategory, memoryKey, and memoryValue so the app can ask for their approval to save it.")
            appendLine("- Keep spoken replies concise (1 to 3 crisp sentences) unless the user asks for detailed explanation.")
        }
        return content { text(prompt) }
    }

    private fun createStructuredModel(
        modelName: String,
        thinkingLevel: ThinkingLevel,
        systemInstruction: Content
    ): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = responseSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    this.thinkingLevel = thinkingLevel
                }
            },
            systemInstruction = systemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    suspend fun processCommandTurn(
        userMessage: String,
        historyMessages: List<ChatMessageEntity>,
        settings: JarvisSettings,
        memories: List<UserMemoryEntity>,
        smartHomeDevices: List<SmartHomeEndpointEntity>,
        deviceContextSummary: String,
        onStreamProgress: (String) -> Unit
    ): JarvisAiTurnResult {
        val sysInstruction = buildSystemInstruction(
            settings = settings,
            memories = memories,
            smartHomeDevices = smartHomeDevices,
            deviceContextSummary = deviceContextSummary
        )

        val primaryModel by lazy {
            createStructuredModel(
                modelName = PRIMARY_MODEL_NAME,
                thinkingLevel = ThinkingLevel.LOW,
                systemInstruction = sysInstruction
            )
        }

        val fallbackModel by lazy {
            createStructuredModel(
                modelName = FALLBACK_MODEL_NAME,
                thinkingLevel = ThinkingLevel.MINIMAL,
                systemInstruction = sysInstruction
            )
        }

        val chatHistory = historyMessages.mapNotNull { msg ->
            when (msg.sender) {
                "USER" -> content("user") { text(msg.text) }
                "JARVIS" -> content("model") { text(msg.text) }
                else -> null
            }
        }

        var usedModel = PRIMARY_MODEL_NAME
        val rawJson = try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                streamChatJson(primaryModel, chatHistory, userMessage, onStreamProgress)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model $PRIMARY_MODEL_NAME timed out; failing over to $FALLBACK_MODEL_NAME", e)
            usedModel = FALLBACK_MODEL_NAME
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamChatJson(fallbackModel, chatHistory, userMessage, onStreamProgress)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over to $FALLBACK_MODEL_NAME", e)
            usedModel = FALLBACK_MODEL_NAME
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamChatJson(fallbackModel, chatHistory, userMessage, onStreamProgress)
            }
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }

        return parseStructuredTurn(rawJson, usedModel)
    }

    private suspend fun streamChatJson(
        model: GenerativeModel,
        history: List<Content>,
        userMessage: String,
        onStreamProgress: (String) -> Unit
    ): String {
        val chat = model.startChat(history = history)
        val buffer = StringBuilder()
        chat.sendMessageStream(userMessage).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
                extractPartialReplyPreview(buffer.toString())?.let { preview ->
                    onStreamProgress(preview)
                }
            }
        }
        return buffer.toString()
    }

    private fun extractPartialReplyPreview(partialJson: String): String? {
        val marker = "\"reply\""
        val keyIdx = partialJson.indexOf(marker)
        if (keyIdx < 0) return null
        val colonIdx = partialJson.indexOf(':', keyIdx + marker.length)
        if (colonIdx < 0) return null
        val openQuoteIdx = partialJson.indexOf('"', colonIdx + 1)
        if (openQuoteIdx < 0) return null
        val sb = StringBuilder()
        var i = openQuoteIdx + 1
        var escaped = false
        while (i < partialJson.length) {
            val ch = partialJson[i]
            if (escaped) {
                when (ch) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    else -> sb.append(ch)
                }
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '"') {
                break
            } else {
                sb.append(ch)
            }
            i++
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    private fun parseStructuredTurn(rawJson: String, modelUsed: String): JarvisAiTurnResult {
        val json = JSONObject(rawJson)
        val reply = json.optString("reply", "").trim()
            .ifBlank { "Systems standing by, Sir. How may I assist?" }
        val lang = json.optString("language", "EN").uppercase()

        val actionType = JarvisActionType.fromString(json.optString("actionType", "NONE"))
        val action = if (actionType != JarvisActionType.NONE) {
            val target = json.optString("actionTarget", "").trim()
            val value = json.optString("actionValue", "").trim()
            val extra = json.optString("actionExtra", "").trim()
            val summary = json.optString("actionSummary", "").trim()
                .ifBlank { "${actionType.name.replace('_', ' ')} ${target}".trim() }
            JarvisCommandAction(
                type = actionType,
                target = target,
                value = value,
                extra = extra,
                summary = summary
            )
        } else {
            null
        }

        val memCat = json.optString("memoryCategory", "NONE").uppercase()
        val memKey = json.optString("memoryKey", "").trim()
        val memVal = json.optString("memoryValue", "").trim()
        val memoryProposal = if (memCat != "NONE" && memKey.isNotBlank() && memVal.isNotBlank()) {
            MemoryProposal(category = memCat, key = memKey, value = memVal)
        } else {
            null
        }

        return JarvisAiTurnResult(
            replyText = reply,
            detectedLanguage = lang,
            commandAction = action,
            memoryProposal = memoryProposal,
            modelUsed = modelUsed
        )
    }

    fun buildLiveSystemInstruction(
        settings: JarvisSettings,
        memories: List<UserMemoryEntity>,
        deviceContextSummary: String
    ): Content {
        val persona = when (settings.personalityPreset) {
            PersonalityPreset.CUSTOM -> settings.customPersonalityPrompt.ifBlank {
                PersonalityPreset.STARK_BUTLER.directive
            }
            else -> settings.personalityPreset.directive
        }
        val languageLine = when (settings.language) {
            AssistantLanguage.AUTO -> "Fluently understand and respond in English, Hindi, or Urdu matching the user's spoken language."
            AssistantLanguage.ENGLISH -> "Speak naturally in concise British-inspired English."
            AssistantLanguage.HINDI -> "Speak naturally in conversational Hindi."
            AssistantLanguage.URDU -> "Speak naturally in polite conversational Urdu."
        }
        val memorySummary = if (memories.isEmpty()) {
            "None recorded."
        } else {
            memories.joinToString("; ") { "${it.memoryKey}=${it.memoryValue}" }
        }
        return content {
            text(
                """
                $persona
                You are operating in real-time Gemini Live Voice mode on the user's Android 15 smartphone (POCO M6 5G).
                $languageLine
                Keep voice replies crisp, engaging, and natural for spoken dialogue.
                Live Device Telemetry: $deviceContextSummary
                Remembered Preferences: $memorySummary
                """.trimIndent()
            )
        }
    }
}
