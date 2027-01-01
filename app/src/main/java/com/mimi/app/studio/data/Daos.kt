package com.mimi.app.studio.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatMessageDao {
    @Query(
        "SELECT * FROM chat_messages WHERE conversation_id = :conversationId " +
            "ORDER BY created_at ASC, id ASC",
    )
    fun observeConversation(conversationId: String): Flow<List<ChatMessageEntity>>

    @Insert
    suspend fun insert(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages")
    suspend fun clearAll()
}

@Dao
interface MemoryDao {
    @Insert
    suspend fun insert(memory: MemoryEntity): Long

    @Query("DELETE FROM memories")
    suspend fun clearAll()
}

@Dao
interface ReminderDao {
    @Insert
    suspend fun insert(reminder: ReminderEntity): Long

    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE enabled = 1 ORDER BY time_epoch ASC")
    suspend fun enabled(): List<ReminderEntity>

    @Query("UPDATE reminders SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE reminders SET time_epoch = :time WHERE id = :id")
    suspend fun updateTime(id: Long, time: Long)

    @Query("DELETE FROM reminders")
    suspend fun clearAll()
}

@Dao
interface BehaviorRuleDao {
    @Insert
    suspend fun insert(rule: BehaviorRuleEntity): Long

    @Query("SELECT * FROM behavior_rules WHERE enabled = 1")
    suspend fun enabled(): List<BehaviorRuleEntity>

    @Query("DELETE FROM behavior_rules")
    suspend fun clearAll()
}

@Dao
interface PendingActionDao {
    @Insert
    suspend fun insert(action: PendingActionEntity): Long

    @Query("SELECT * FROM pending_actions WHERE kind = :kind ORDER BY updated_at DESC, id DESC LIMIT 1")
    suspend fun latestByKind(kind: String): PendingActionEntity?

    @Query("DELETE FROM pending_actions WHERE kind = :kind")
    suspend fun clearByKind(kind: String)

    @Query("DELETE FROM pending_actions")
    suspend fun clearAll()
}

@Dao
interface LogDao {
    @Insert
    suspend fun insert(log: LogEntity): Long

    @Query("SELECT * FROM logs ORDER BY created_at DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<LogEntity>>

    @Query("SELECT * FROM logs WHERE level = :level ORDER BY created_at DESC, id DESC LIMIT :limit")
    fun observeByLevel(level: String, limit: Int): Flow<List<LogEntity>>

    @Query("DELETE FROM logs")
    suspend fun clearAll()
}
