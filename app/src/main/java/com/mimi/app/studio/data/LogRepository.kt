package com.mimi.app.studio.data

import kotlinx.coroutines.flow.Flow

object LogLevels {
    const val INFO = "INFO"
    const val WARN = "WARN"
    const val ERROR = "ERROR"
    const val FILTER_ALL = "ALL"
    val filters = listOf(FILTER_ALL, INFO, WARN, ERROR)
}

class LogRepository(private val dao: LogDao) {
    suspend fun log(level: String, tag: String, message: String) {
        dao.insert(
            LogEntity(
                level = level,
                tag = tag,
                message = message,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    fun recent(): Flow<List<LogEntity>> = dao.observeRecent(MAX_ROWS)

    fun byLevel(level: String): Flow<List<LogEntity>> = dao.observeByLevel(level, MAX_ROWS)

    suspend fun clear() = dao.clearAll()

    companion object {
        const val MAX_ROWS = 200
    }
}
