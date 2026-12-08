package com.example.ai

import org.json.JSONArray
import org.json.JSONObject

enum class JarvisActionType(val requiresConfirmation: Boolean) {
    NONE(false),
    OPEN_APP(false),
    SET_VOLUME(false),
    OPEN_SETTINGS_PANEL(false),
    CONNECT_WIFI(false),
    TOGGLE_BLUETOOTH(false),
    CONNECT_BLUETOOTH(false),
    SCAN_BLUETOOTH(false),
    SET_ALARM(false),
    SET_TIMER(false),
    SET_REMINDER(false),
    MAKE_CALL(true),
    PREPARE_SMS(true),
    SEND_WHATSAPP(true),
    SEND_EMAIL(true),
    OPEN_MAPS(false),
    CREATE_CALENDAR_EVENT(false),
    SEARCH_YOUTUBE(false),
    OPEN_INSTAGRAM(false),
    OPEN_CAMERA(false),
    OPEN_CONTACTS(false),
    MEDIA_CONTROL(false),
    READ_NOTIFICATIONS(false),
    NAVIGATE_SCREEN(false),
    READ_CURRENT_SCREEN(false),
    CLICK_ON_SCREEN(true),
    SCROLL_SCREEN(false),
    READ_HARDWARE_SENSORS(false),
    SMART_HOME_CONTROL(true);

    companion object {
        fun fromString(raw: String?): JarvisActionType {
            if (raw.isNullOrBlank()) return NONE
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: NONE
        }
    }
}

data class JarvisCommandAction(
    val type: JarvisActionType,
    val target: String = "",
    val value: String = "",
    val extra: String = "",
    val summary: String = ""
) {
    val requiresUserConfirmation: Boolean
        get() = type.requiresConfirmation

    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.name)
        put("target", target)
        put("value", value)
        put("extra", extra)
        put("summary", summary)
    }

    fun toJsonString(): String = toJson().toString()

    companion object {
        fun fromJson(obj: JSONObject?): JarvisCommandAction? {
            if (obj == null) return null
            val type = JarvisActionType.fromString(obj.optString("type"))
            if (type == JarvisActionType.NONE) return null
            return JarvisCommandAction(
                type = type,
                target = obj.optString("target", "").trim(),
                value = obj.optString("value", "").trim(),
                extra = obj.optString("extra", "").trim(),
                summary = obj.optString("summary", "").trim()
                    .ifBlank { "${type.name.replace('_', ' ')}: ${obj.optString("target", "")}" }
            )
        }

        fun fromJsonString(raw: String?): JarvisCommandAction? {
            if (raw.isNullOrBlank()) return null
            return runCatching { fromJson(JSONObject(raw)) }.getOrNull()
        }

        fun listFromJsonArrayString(raw: String?): List<JarvisCommandAction> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(raw)
                buildList {
                    for (i in 0 until array.length()) {
                        fromJson(array.optJSONObject(i))?.let { add(it) }
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun listToJsonArrayString(actions: List<JarvisCommandAction>): String {
            val array = JSONArray()
            actions.forEach { array.put(it.toJson()) }
            return array.toString()
        }
    }
}

data class MemoryProposal(
    val category: String,
    val key: String,
    val value: String
)

data class JarvisAiTurnResult(
    val replyText: String,
    val detectedLanguage: String,
    val commandAction: JarvisCommandAction?,
    val memoryProposal: MemoryProposal?,
    val modelUsed: String
)
