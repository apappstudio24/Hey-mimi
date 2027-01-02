package com.mimi.app.studio.reply

interface ReplyEngine {
    suspend fun reply(input: String): String

    /** True when a flow is waiting for the user (question or confirmation). */
    suspend fun hasPendingFlow(): Boolean = false
}
