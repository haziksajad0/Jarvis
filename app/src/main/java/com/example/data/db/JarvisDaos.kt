package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversation_sessions ORDER BY updatedAt DESC")
    fun observeSessions(): Flow<List<ConversationSessionEntity>>

    @Query("SELECT * FROM conversation_sessions ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestSession(): ConversationSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ConversationSessionEntity): Long

    @Query("UPDATE conversation_sessions SET title = :title, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateSessionMeta(sessionId: Long, title: String, updatedAt: Long)

    @Query("DELETE FROM conversation_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    @Query("DELETE FROM conversation_sessions")
    suspend fun deleteAllSessions()

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY timestamp ASC, id ASC")
    fun observeMessages(sessionId: Long): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentMessages(sessionId: Long, limit: Int): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("UPDATE chat_messages SET actionStatus = :status WHERE id = :messageId")
    suspend fun updateMessageActionStatus(messageId: Long, status: String)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun clearSessionMessages(sessionId: Long)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM user_memories ORDER BY approvedAt DESC")
    fun observeMemories(): Flow<List<UserMemoryEntity>>

    @Query("SELECT * FROM user_memories ORDER BY approvedAt DESC")
    suspend fun getAllMemoriesSync(): List<UserMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: UserMemoryEntity): Long

    @Query("DELETE FROM user_memories WHERE id = :id")
    suspend fun deleteMemory(id: Long)

    @Query("DELETE FROM user_memories")
    suspend fun deleteAllMemories()
}

@Dao
interface RoutineDao {
    @Query("SELECT * FROM automation_routines ORDER BY id ASC")
    fun observeRoutines(): Flow<List<AutomationRoutineEntity>>

    @Query("SELECT * FROM automation_routines")
    suspend fun getAllRoutinesSync(): List<AutomationRoutineEntity>

    @Query("SELECT * FROM automation_routines WHERE id = :id")
    suspend fun getRoutineById(id: Long): AutomationRoutineEntity?

    @Query("SELECT COUNT(*) FROM automation_routines")
    suspend fun countRoutines(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoutine(routine: AutomationRoutineEntity): Long

    @Update
    suspend fun updateRoutine(routine: AutomationRoutineEntity)

    @Query("UPDATE automation_routines SET isEnabled = :enabled WHERE id = :id")
    suspend fun setRoutineEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE automation_routines SET lastRunAt = :timestamp WHERE id = :id")
    suspend fun updateLastRunAt(id: Long, timestamp: Long)

    @Query("DELETE FROM automation_routines WHERE id = :id")
    suspend fun deleteRoutine(id: Long)
}

@Dao
interface ExecutionLogDao {
    @Query("SELECT * FROM execution_logs ORDER BY timestamp DESC LIMIT 50")
    fun observeRecentLogs(): Flow<List<ExecutionLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ExecutionLogEntity): Long

    @Query("DELETE FROM execution_logs")
    suspend fun clearLogs()
}

@Dao
interface SmartHomeDao {
    @Query("SELECT * FROM smart_home_endpoints ORDER BY roomName ASC, deviceName ASC")
    fun observeEndpoints(): Flow<List<SmartHomeEndpointEntity>>

    @Query("SELECT * FROM smart_home_endpoints")
    suspend fun getAllEndpointsSync(): List<SmartHomeEndpointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEndpoint(endpoint: SmartHomeEndpointEntity): Long

    @Query("DELETE FROM smart_home_endpoints WHERE id = :id")
    suspend fun deleteEndpoint(id: Long)

    @Query("DELETE FROM smart_home_endpoints")
    suspend fun deleteAllEndpoints()
}
