package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversation_sessions")
data class ConversationSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val languageHint: String = "AUTO"
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    val sender: String, // USER, JARVIS, SYSTEM
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val detectedLanguage: String = "EN",
    val attachedActionJson: String? = null,
    val actionSummary: String? = null,
    val actionStatus: String = "NONE" // NONE, PENDING_CONFIRMATION, EXECUTED, CANCELLED, FAILED
)

@Entity(tableName = "user_memories")
data class UserMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val category: String, // PREFERENCE, CONTACT_ALIAS, SMART_HOME, FACT
    val memoryKey: String,
    val memoryValue: String,
    val approvedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "automation_routines")
data class AutomationRoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String,
    val triggerType: String, // MANUAL, VOICE_PHRASE, SCHEDULED_TIME, BATTERY_LOW
    val triggerValue: String, // e.g., "good morning", "07:30", "20"
    val actionsJson: String, // JSON array of serialized JarvisAction objects
    val isEnabled: Boolean = true,
    val requiresConfirmation: Boolean = true,
    val lastRunAt: Long? = null
)

@Entity(tableName = "execution_logs")
data class ExecutionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val routineId: Long? = null,
    val actionType: String,
    val actionSummary: String,
    val status: String, // EXECUTED, CANCELLED, FAILED
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "smart_home_endpoints")
data class SmartHomeEndpointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val deviceName: String,
    val roomName: String,
    val webhookUrl: String,
    val httpMethod: String = "POST",
    val payloadJson: String = """{"state":"toggle"}"""
)
