package com.example.feature

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.VoxFlowApplication
import com.example.core.permissions.PermissionController
import com.example.core.permissions.PermissionSnapshot
import com.example.core.speech.EngineStatus
import com.example.core.storage.AnimationIntensity
import com.example.core.storage.ImportResult
import com.example.core.storage.ModelFileType
import com.example.core.storage.ModelRecordEntity
import com.example.core.storage.TranscriptionEntity
import com.example.core.storage.TranscriptionMode
import com.example.core.storage.VoxFlowSettings
import com.example.service.assistant.AssistantSnapshot
import com.example.service.assistant.AssistantStateHolder
import com.example.service.assistant.VoxFlowAssistantService
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VoxFlowViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as VoxFlowApplication).container
    private val appContext = application.applicationContext

    val settings: StateFlow<VoxFlowSettings> = container.preferences.settings
    val engineStatus: StateFlow<EngineStatus> = container.speechEngine.status
    val assistantState: StateFlow<AssistantSnapshot> = AssistantStateHolder.state

    val models: StateFlow<List<ModelRecordEntity>> = container.modelRepository.models
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val transcriptions: StateFlow<List<TranscriptionEntity>> = combine(
        container.historyRepository.allTranscriptions,
        _searchQuery,
    ) { items, query ->
        if (query.isBlank()) {
            items
        } else {
            val q = query.trim().lowercase()
            items.filter {
                it.text.lowercase().contains(q) ||
                    it.modelName.lowercase().contains(q) ||
                    it.language.lowercase().contains(q)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _permissions = MutableStateFlow(PermissionController.getSnapshot(appContext))
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            val status = container.speechEngine.initialize()
            refreshPermissions()
            if (status is EngineStatus.ReadyNoModel) {
                val activeSpeech = container.modelRepository.getActiveSpeechModel()
                val activeVad = container.modelRepository.getActiveVadModel()
                if (activeSpeech != null && activeVad != null) {
                    attemptLoadIntoEngine(activeSpeech)
                }
            }
        }
    }

    fun refreshPermissions() {
        _permissions.value = PermissionController.getSnapshot(appContext)
    }

    fun startFloatingAssistant(moveToBackground: () -> Unit) {
        val perms = PermissionController.getSnapshot(appContext)
        _permissions.value = perms
        if (!perms.overlayGranted) {
            emitMessage("Grant \"Display over other apps\" permission first.")
            return
        }
        VoxFlowAssistantService.startWithBubble(appContext)
        moveToBackground()
    }

    fun activateNotificationOnly() {
        val perms = PermissionController.getSnapshot(appContext)
        _permissions.value = perms
        if (!perms.notificationsGranted && perms.notificationsRequired) {
            emitMessage("Grant Notification permission to use the persistent control bar.")
            return
        }
        VoxFlowAssistantService.startHiddenNotification(appContext)
        emitMessage("VoxFlow is ready in your notifications.")
    }

    fun showBubble() {
        val perms = PermissionController.getSnapshot(appContext)
        _permissions.value = perms
        if (!perms.overlayGranted) {
            emitMessage("Grant \"Display over other apps\" permission to show the bubble.")
            return
        }
        VoxFlowAssistantService.showBubble(appContext)
    }

    fun stopAssistant() {
        VoxFlowAssistantService.stopAssistant(appContext)
        emitMessage("VoxFlow assistant stopped.")
    }

    fun importFile(uri: Uri, expectedCategory: ModelFileType?) {
        if (_isImporting.value) return
        viewModelScope.launch {
            _isImporting.value = true
            when (val result = container.modelRepository.importFromUri(uri, expectedCategory)) {
                is ImportResult.Success -> {
                    emitMessage("Imported ${result.record.fileName} (${result.record.parsedCompatibility.displayName}).")
                }
                is ImportResult.Duplicate -> {
                    emitMessage("Already imported as ${result.existing.fileName}.")
                }
                is ImportResult.Failure -> {
                    emitMessage(result.message)
                }
            }
            _isImporting.value = false
        }
    }

    fun replaceModelFile(existing: ModelRecordEntity, uri: Uri) {
        if (_isImporting.value) return
        viewModelScope.launch {
            _isImporting.value = true
            when (val result = container.modelRepository.replaceModel(existing, uri)) {
                is ImportResult.Success -> {
                    emitMessage("Replaced with ${result.record.fileName}.")
                    if (result.record.isActive && result.record.parsedType == ModelFileType.SPEECH_MODEL) {
                        attemptLoadIntoEngine(result.record)
                    }
                }
                is ImportResult.Duplicate -> emitMessage("Selected file matches existing ${result.existing.fileName}.")
                is ImportResult.Failure -> emitMessage(result.message)
            }
            _isImporting.value = false
        }
    }

    fun activateModel(record: ModelRecordEntity) {
        viewModelScope.launch {
            if (engineStatus.value.isBusy) {
                emitMessage("Wait for active transcription or loading to finish before switching.")
                return@launch
            }
            val result = container.modelRepository.activateModel(record)
            result.onSuccess { activated ->
                when (activated.parsedType) {
                    ModelFileType.SPEECH_MODEL -> attemptLoadIntoEngine(activated)
                    ModelFileType.VAD_MODEL -> {
                        val activeSpeech = container.modelRepository.getActiveSpeechModel()
                        if (activeSpeech != null) {
                            attemptLoadIntoEngine(activeSpeech)
                        } else {
                            emitMessage("${activated.displayName} set as active VAD model. Now activate a .tzf speech model.")
                        }
                    }
                    else -> emitMessage("${activated.displayName} set as active ${activated.parsedType.displayName.lowercase()}.")
                }
            }.onFailure { err ->
                emitMessage(err.message ?: "Could not activate file.")
            }
        }
    }

    fun deactivateModel(record: ModelRecordEntity) {
        viewModelScope.launch {
            if (engineStatus.value.isBusy) {
                emitMessage("Cannot unload while inference is running.")
                return@launch
            }
            container.modelRepository.deactivateModel(record)
            if (record.parsedType == ModelFileType.SPEECH_MODEL) {
                container.speechEngine.unloadModel()
            }
            emitMessage("Deactivated ${record.displayName}.")
        }
    }

    private suspend fun attemptLoadIntoEngine(model: ModelRecordEntity) {
        val activeVad = container.modelRepository.getActiveVadModel()
        val loadResult = container.speechEngine.loadModel(
            modelPath = model.localFilePath,
            modelName = model.displayName,
            language = model.language,
            vadPath = activeVad?.localFilePath,
        )
        loadResult.onSuccess {
            emitMessage("Loaded ${model.displayName} into TinyASR.")
        }.onFailure { err ->
            emitMessage("Saved as active model. ${err.message ?: "Engine could not load it yet."}")
        }
    }

    fun deleteModel(record: ModelRecordEntity) {
        viewModelScope.launch {
            val result = container.modelRepository.deleteModel(record, isInferenceRunning = engineStatus.value.isBusy)
            result.onSuccess {
                if (record.isActive && record.parsedType == ModelFileType.SPEECH_MODEL) {
                    container.speechEngine.unloadModel()
                }
                emitMessage("Deleted ${record.fileName}.")
            }.onFailure { err ->
                emitMessage(err.message ?: "Could not delete file.")
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun deleteTranscription(id: Long) {
        viewModelScope.launch {
            container.historyRepository.deleteById(id)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            container.historyRepository.clearAll()
            emitMessage("History cleared.")
        }
    }

    fun selectModelLanguage(languageCode: String) {
        viewModelScope.launch {
            container.speechEngine.setSelectedLanguage(languageCode)
            emitMessage("Recognition language set to $languageCode")
        }
    }

    fun setThemeMode(mode: ThemeMode) = container.preferences.setThemeMode(mode)
    fun setTranscriptionMode(mode: TranscriptionMode) = container.preferences.setTranscriptionMode(mode)
    fun setBubbleSizeDp(sizeDp: Float) = container.preferences.setBubbleSizeDp(sizeDp)
    fun resetBubblePosition() {
        container.preferences.resetBubblePosition()
        emitMessage("Bubble position reset")
    }
    fun setAnimationIntensity(intensity: AnimationIntensity) = container.preferences.setAnimationIntensity(intensity)
    fun setWaveformSensitivity(sensitivity: Float) = container.preferences.setWaveformSensitivity(sensitivity)
    fun setHapticFeedback(enabled: Boolean) = container.preferences.setHapticFeedback(enabled)
    fun setAudioFeedback(enabled: Boolean) = container.preferences.setAudioFeedback(enabled)
    fun setSaveHistory(enabled: Boolean) = container.preferences.setSaveHistory(enabled)
    fun setClipboardFallback(enabled: Boolean) = container.preferences.setClipboardFallback(enabled)

    private fun emitMessage(message: String) {
        _events.tryEmit(message)
    }
}
