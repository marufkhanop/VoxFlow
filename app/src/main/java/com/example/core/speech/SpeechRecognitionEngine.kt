package com.example.core.speech

import kotlinx.coroutines.flow.StateFlow

sealed class EngineStatus {
    data object Uninitialized : EngineStatus()
    data class NativeLibraryMissing(val reason: String, val supportedAbis: String) : EngineStatus()
    data class SafeModeRecovered(val inflightMarker: String) : EngineStatus()
    data object ReadyNoModel : EngineStatus()
    data class LoadingModel(val modelName: String) : EngineStatus()
    data class Ready(
        val engineVersion: String,
        val loadedModelName: String,
        val loadedModelPath: String,
        val language: String,
        val vadLoaded: Boolean,
        val vadPath: String?,
        val availableLanguages: List<String> = emptyList(),
        val selectedLanguage: String = "",
    ) : EngineStatus()
    data class Transcribing(val modelName: String) : EngineStatus()
    data class Error(val message: String) : EngineStatus()

    val isModelLoaded: Boolean get() = this is Ready || this is Transcribing
    val isBusy: Boolean get() = this is LoadingModel || this is Transcribing
}

sealed class TranscriptionResult {
    data class Success(
        val text: String,
        val language: String,
        val modelName: String,
        val inferenceTimeMs: Long,
    ) : TranscriptionResult()

    data class Failure(
        val message: String,
        val recoverable: Boolean = true,
    ) : TranscriptionResult()
}

interface SpeechRecognitionEngine {
    val status: StateFlow<EngineStatus>

    suspend fun initialize(): EngineStatus

    suspend fun loadModel(
        modelPath: String,
        modelName: String,
        language: String,
        vadPath: String?,
    ): Result<Unit>

    suspend fun setSelectedLanguage(languageCode: String)

    suspend fun unloadModel()

    suspend fun transcribe(pcm16kMonoFloat: FloatArray): TranscriptionResult

    suspend fun release()

    fun getEngineStatus(): EngineStatus
}
