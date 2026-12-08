package com.example.data

import com.example.data.db.AutomationRoutineEntity
import com.example.data.db.ChatMessageEntity
import com.example.data.db.ConversationSessionEntity
import com.example.data.db.ExecutionLogEntity
import com.example.data.db.JarvisDatabase
import com.example.data.db.SmartHomeEndpointEntity
import com.example.data.db.UserMemoryEntity
import com.example.data.preferences.JarvisPreferencesRepository
import kotlinx.coroutines.flow.Flow

class JarvisRepository(
    private val database: JarvisDatabase,
    val preferences: JarvisPreferencesRepository
) {
    private val conversationDao = database.conversationDao()
    private val memoryDao = database.memoryDao()
    private val routineDao = database.routineDao()
    private val logDao = database.executionLogDao()
    private val smartHomeDao = database.smartHomeDao()

    val sessionsFlow: Flow<List<ConversationSessionEntity>> = conversationDao.observeSessions()
    val memoriesFlow: Flow<List<UserMemoryEntity>> = memoryDao.observeMemories()
    val routinesFlow: Flow<List<AutomationRoutineEntity>> = routineDao.observeRoutines()
    val recentLogsFlow: Flow<List<ExecutionLogEntity>> = logDao.observeRecentLogs()
    val smartHomeEndpointsFlow: Flow<List<SmartHomeEndpointEntity>> = smartHomeDao.observeEndpoints()

    fun observeMessages(sessionId: Long): Flow<List<ChatMessageEntity>> =
        conversationDao.observeMessages(sessionId)

    suspend fun ensureDefaultData(): Long {
        seedStarterRoutinesIfEmpty()
        val latest = conversationDao.getLatestSession()
        return if (latest != null) {
            latest.id
        } else {
            createNewSession("Primary Command Channel")
        }
    }

    suspend fun createNewSession(title: String = "New Command Channel"): Long {
        return conversationDao.insertSession(
            ConversationSessionEntity(title = title)
        )
    }

    suspend fun addMessage(
        sessionId: Long,
        sender: String,
        text: String,
        detectedLanguage: String = "EN",
        attachedActionJson: String? = null,
        actionSummary: String? = null,
        actionStatus: String = "NONE"
    ): Long {
        val now = System.currentTimeMillis()
        val msgId = conversationDao.insertMessage(
            ChatMessageEntity(
                sessionId = sessionId,
                sender = sender,
                text = text,
                timestamp = now,
                detectedLanguage = detectedLanguage,
                attachedActionJson = attachedActionJson,
                actionSummary = actionSummary,
                actionStatus = actionStatus
            )
        )
        if (sender == "USER") {
            val shortTitle = text.trim().take(34).ifBlank { "Voice Command" }
            conversationDao.updateSessionMeta(sessionId, shortTitle, now)
        }
        return msgId
    }

    suspend fun updateMessageActionStatus(messageId: Long, status: String) {
        conversationDao.updateMessageActionStatus(messageId, status)
    }

    suspend fun getRecentMessages(sessionId: Long, limit: Int = 14): List<ChatMessageEntity> =
        conversationDao.getRecentMessages(sessionId, limit).reversed()

    suspend fun deleteSession(sessionId: Long) = conversationDao.deleteSession(sessionId)

    suspend fun clearAllConversations(): Long {
        conversationDao.deleteAllSessions()
        return createNewSession("Primary Command Channel")
    }

    suspend fun getAllMemoriesSync(): List<UserMemoryEntity> = memoryDao.getAllMemoriesSync()

    suspend fun saveMemory(category: String, key: String, value: String): Long =
        memoryDao.insertMemory(
            UserMemoryEntity(
                category = category,
                memoryKey = key,
                memoryValue = value
            )
        )

    suspend fun deleteMemory(id: Long) = memoryDao.deleteMemory(id)

    suspend fun clearAllMemories() = memoryDao.deleteAllMemories()

    suspend fun getAllRoutinesSync(): List<AutomationRoutineEntity> = routineDao.getAllRoutinesSync()

    suspend fun getRoutineById(id: Long): AutomationRoutineEntity? = routineDao.getRoutineById(id)

    suspend fun saveRoutine(routine: AutomationRoutineEntity): Long = routineDao.insertRoutine(routine)

    suspend fun setRoutineEnabled(id: Long, enabled: Boolean) = routineDao.setRoutineEnabled(id, enabled)

    suspend fun markRoutineExecuted(id: Long) = routineDao.updateLastRunAt(id, System.currentTimeMillis())

    suspend fun deleteRoutine(id: Long) = routineDao.deleteRoutine(id)

    suspend fun logExecution(
        actionType: String,
        summary: String,
        status: String,
        routineId: Long? = null
    ) {
        logDao.insertLog(
            ExecutionLogEntity(
                routineId = routineId,
                actionType = actionType,
                actionSummary = summary,
                status = status
            )
        )
    }

    suspend fun clearLogs() = logDao.clearLogs()

    suspend fun getAllSmartHomeEndpointsSync(): List<SmartHomeEndpointEntity> =
        smartHomeDao.getAllEndpointsSync()

    suspend fun saveSmartHomeEndpoint(endpoint: SmartHomeEndpointEntity): Long =
        smartHomeDao.insertEndpoint(endpoint)

    suspend fun deleteSmartHomeEndpoint(id: Long) = smartHomeDao.deleteEndpoint(id)

    suspend fun wipeAllLocalData(): Long {
        conversationDao.deleteAllSessions()
        memoryDao.deleteAllMemories()
        logDao.clearLogs()
        smartHomeDao.deleteAllEndpoints()
        return createNewSession("Primary Command Channel")
    }

    private suspend fun seedStarterRoutinesIfEmpty() {
        if (routineDao.countRoutines() > 0) return
        val starterRoutines = listOf(
            AutomationRoutineEntity(
                name = "Morning Briefing",
                description = "Reads recent notifications and launches your Calendar agenda.",
                triggerType = "VOICE_PHRASE",
                triggerValue = "good morning",
                actionsJson = """[{"type":"READ_NOTIFICATIONS","summary":"Read recent notifications"},{"type":"OPEN_APP","target":"Calendar","summary":"Open Calendar"}]""",
                isEnabled = true,
                requiresConfirmation = false
            ),
            AutomationRoutineEntity(
                name = "Commute & Navigation",
                description = "Resumes media playback and opens Google Maps.",
                triggerType = "VOICE_PHRASE",
                triggerValue = "commute mode",
                actionsJson = """[{"type":"MEDIA_CONTROL","target":"PLAY_PAUSE","summary":"Resume media playback"},{"type":"OPEN_MAPS","target":"Home","summary":"Launch Google Maps"}]""",
                isEnabled = true,
                requiresConfirmation = false
            ),
            AutomationRoutineEntity(
                name = "Night Wind-Down",
                description = "Sets a 07:00 AM alarm and lowers media volume for sleep.",
                triggerType = "SCHEDULED_TIME",
                triggerValue = "22:30",
                actionsJson = """[{"type":"SET_VOLUME","target":"MEDIA","value":"20","summary":"Set media volume to 20%"},{"type":"SET_ALARM","target":"07:00","value":"Wake Up","summary":"Prepare 07:00 AM alarm"}]""",
                isEnabled = false,
                requiresConfirmation = true
            ),
            AutomationRoutineEntity(
                name = "Power Conservation Alert",
                description = "Opens Wi-Fi / connectivity controls when battery drops below 20%.",
                triggerType = "BATTERY_LOW",
                triggerValue = "20",
                actionsJson = """[{"type":"OPEN_SETTINGS_PANEL","target":"WIFI","summary":"Open Connectivity Panel"}]""",
                isEnabled = true,
                requiresConfirmation = false
            )
        )
        starterRoutines.forEach { routineDao.insertRoutine(it) }
    }
}
