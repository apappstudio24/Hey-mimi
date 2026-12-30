package com.mimi.app.studio.data

import kotlinx.coroutines.flow.Flow

class ChatRepository(private val dao: ChatMessageDao) {
    fun messages(conversationId: String = MAIN_CONVERSATION): Flow<List<ChatMessageEntity>> =
        dao.observeConversation(conversationId)

    suspend fun addMessage(
        role: String,
        text: String,
        conversationId: String = MAIN_CONVERSATION,
    ) {
        dao.insert(
            ChatMessageEntity(
                conversationId = conversationId,
                role = role,
                text = text,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun clear() = dao.clearAll()

    companion object {
        const val MAIN_CONVERSATION = "main"
    }
}
