package com.example.core.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ModelDao {
    @Query("SELECT * FROM model_records ORDER BY isActive DESC, importDateMs DESC")
    fun observeAll(): Flow<List<ModelRecordEntity>>

    @Query("SELECT * FROM model_records")
    suspend fun getAll(): List<ModelRecordEntity>

    @Query("SELECT * FROM model_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ModelRecordEntity?

    @Query("SELECT * FROM model_records WHERE sha256Checksum = :checksum LIMIT 1")
    suspend fun findByChecksum(checksum: String): ModelRecordEntity?

    @Query("SELECT * FROM model_records WHERE modelType = :type AND isActive = 1 LIMIT 1")
    suspend fun getActiveByType(type: String): ModelRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: ModelRecordEntity): Long

    @Query("UPDATE model_records SET isActive = 0 WHERE modelType = :type")
    suspend fun deactivateAllOfType(type: String)

    @Query("UPDATE model_records SET isActive = 1 WHERE id = :id")
    suspend fun activateById(id: Long)

    @Query("UPDATE model_records SET isActive = 0 WHERE id = :id")
    suspend fun deactivateById(id: Long)

    @Query("DELETE FROM model_records WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TranscriptionDao {
    @Query("SELECT * FROM transcriptions ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<TranscriptionEntity>>

    @Query("SELECT * FROM transcriptions WHERE text LIKE '%' || :query || '%' OR modelName LIKE '%' || :query || '%' ORDER BY createdAtMs DESC")
    fun search(query: String): Flow<List<TranscriptionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: TranscriptionEntity): Long

    @Query("DELETE FROM transcriptions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM transcriptions")
    suspend fun clearAll()
}
