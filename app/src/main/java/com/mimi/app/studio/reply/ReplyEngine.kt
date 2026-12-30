package com.mimi.app.studio.reply

interface ReplyEngine {
    suspend fun reply(input: String): String
}
