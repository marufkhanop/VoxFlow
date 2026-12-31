package com.example.core.storage

import kotlinx.coroutines.flow.Flow

class HistoryRepository(
    private val dao: TranscriptionDao,
) {
    val allTranscriptions: Flow<List<TranscriptionEntity>> = dao.observeAll()

    fun search(query: String): Flow<List<TranscriptionEntity>> {
        return if (query.isBlank()) dao.observeAll() else dao.search(query.trim())
    }

    suspend fun record(
        text: String,
        language: String,
        modelName: String,
        durationMs: Long,
        insertedVia: String,
    ) {
        if (text.isBlank()) return
        dao.insert(
            TranscriptionEntity(
                text = text,
                language = language,
                modelName = modelName,
                durationMs = durationMs,
                insertedVia = insertedVia,
                createdAtMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun clearAll() = dao.clearAll()
}
