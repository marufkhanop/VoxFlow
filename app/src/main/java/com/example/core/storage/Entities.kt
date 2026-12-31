package com.example.core.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class ModelFileType(val displayName: String) {
    SPEECH_MODEL("Speech Model"),
    VAD_MODEL("VAD Model"),
    RUNTIME_DEPENDENCY("Runtime Dependency"),
}

enum class CompatibilityStatus(val displayName: String) {
    COMPATIBLE("Compatible"),
    WARNING("Check Required"),
    INCOMPATIBLE("Incompatible"),
}

@Entity(tableName = "model_records")
data class ModelRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val fileName: String,
    val displayName: String,
    val modelType: String,
    val language: String,
    val formatVersion: String,
    val sizeBytes: Long,
    val importDateMs: Long,
    val sha256Checksum: String,
    val compatibilityStatus: String,
    val validationDetails: String,
    val localFilePath: String,
    val isActive: Boolean = false,
) {
    val parsedType: ModelFileType
        get() = runCatching { ModelFileType.valueOf(modelType) }.getOrDefault(ModelFileType.RUNTIME_DEPENDENCY)

    val parsedCompatibility: CompatibilityStatus
        get() = runCatching { CompatibilityStatus.valueOf(compatibilityStatus) }
            .getOrDefault(CompatibilityStatus.INCOMPATIBLE)
}

@Entity(tableName = "transcriptions")
data class TranscriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val text: String,
    val language: String,
    val modelName: String,
    val durationMs: Long,
    val insertedVia: String,
    val createdAtMs: Long,
)
