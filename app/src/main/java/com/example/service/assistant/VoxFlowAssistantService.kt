package com.example.service.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.VoxFlowApplication
import com.example.core.audio.AudioCaptureEngine
import com.example.core.audio.CaptureStartResult
import com.example.core.permissions.PermissionController
import com.example.core.speech.EngineStatus
import com.example.core.speech.TranscriptionResult
import com.example.core.storage.CompatibilityStatus
import com.example.core.storage.ModelFileType
import com.example.core.storage.ModelRecordEntity
import com.example.core.storage.TranscriptionMode
import com.example.service.accessibility.InsertionResult
import com.example.service.accessibility.TextInsertionController
import com.example.service.floating.FloatingModelMenuItem
import com.example.service.floating.FloatingOverlayController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * Single Foreground Service managing the VoxFlow floating assistant lifecycle.
 *
 * Battery & Android 14/15 FGS rules:
 * - START_NOT_STICKY so an explicitly stopped assistant never restarts silently.
 * - Idle / hidden: FOREGROUND_SERVICE_TYPE_SPECIAL_USE (never microphone), zero wake locks, zero polling.
 * - Recording: upgrades to FOREGROUND_SERVICE_TYPE_MICROPHONE strictly during explicit capture,
 *   then immediately downgrades back to SPECIAL_USE when finished or cancelled.
 */
class VoxFlowAssistantService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var overlayController: FloatingOverlayController
    private lateinit var audioEngine: AudioCaptureEngine
    private lateinit var insertionController: TextInsertionController
    private var isForegroundStarted = false
    private var cachedSpeechModels: List<ModelRecordEntity> = emptyList()
    private var activeModelSwitchJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as VoxFlowApplication).container
        insertionController = TextInsertionController(this)

        audioEngine = AudioCaptureEngine(
            context = this,
            sensitivityProvider = { container.preferences.settings.value.waveformSensitivity },
            onInterrupted = { reason ->
                serviceScope.launch {
                    downgradeForegroundNotification(getString(R.string.notification_desc_ready))
                    overlayController.showError(reason)
                    AssistantStateHolder.update {
                        it.copy(phase = AssistantPhase.ERROR, lastError = reason)
                    }
                }
            },
        )

        overlayController = FloatingOverlayController(
            context = this,
            preferences = container.preferences,
            onStartRecording = { beginRecording() },
            onCancelRecording = { cancelRecording() },
            onConfirmRecording = { finishAndTranscribe() },
            onHideBubble = { hideBubbleKeepServiceAlive() },
            onCloseTranscriptBox = { returnToIdleFromTranscriptBox() },
            onSelectModel = { modelId -> switchModelFromBubble(modelId) },
        )

        createNotificationChannel()

        serviceScope.launch {
            audioEngine.waveform.collectLatest { snap ->
                if (snap.isCapturing) {
                    overlayController.updateWaveform(snap)
                }
            }
        }

        // Keep the press-and-hold bubble menu automatically synced with all imported compatible speech models
        serviceScope.launch {
            container.modelRepository.models
                .map { allModels ->
                    allModels
                        .filter { record ->
                            record.parsedType == ModelFileType.SPEECH_MODEL &&
                                record.parsedCompatibility != CompatibilityStatus.INCOMPATIBLE &&
                                File(record.localFilePath).exists()
                        }
                        .sortedBy { it.displayName.lowercase(Locale.ROOT) }
                }
                .flowOn(Dispatchers.IO)
                .collectLatest { speechModels ->
                    cachedSpeechModels = speechModels
                    overlayController.updateModelMenuItems(
                        speechModels.map { record ->
                            FloatingModelMenuItem(
                                id = record.id,
                                label = record.displayName,
                                isActive = record.isActive,
                            )
                        },
                    )
                }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::overlayController.isInitialized) {
            overlayController.onConfigurationChanged()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_WITH_BUBBLE -> {
                promoteForeground(useMicrophone = false, description = getString(R.string.notification_desc_ready))
                if (PermissionController.getSnapshot(this).overlayGranted) {
                    overlayController.showIdle()
                    AssistantStateHolder.update {
                        it.copy(
                            phase = AssistantPhase.ACTIVE_IDLE,
                            lastStatusMessage = "Floating assistant is active.",
                            lastError = null,
                        )
                    }
                } else {
                    AssistantStateHolder.update {
                        it.copy(
                            phase = AssistantPhase.ACTIVE_HIDDEN,
                            lastError = "Overlay permission required to display the bubble.",
                        )
                    }
                }
            }

            ACTION_START_HIDDEN -> {
                promoteForeground(useMicrophone = false, description = getString(R.string.notification_desc_ready))
                overlayController.hide()
                AssistantStateHolder.update {
                    it.copy(
                        phase = AssistantPhase.ACTIVE_HIDDEN,
                        lastStatusMessage = "Ready in notification. Tap Show Bubble anytime.",
                        lastError = null,
                    )
                }
            }

            ACTION_SHOW_BUBBLE -> {
                if (!isForegroundStarted) {
                    promoteForeground(useMicrophone = false, description = getString(R.string.notification_desc_ready))
                }
                if (PermissionController.getSnapshot(this).overlayGranted) {
                    if (!overlayController.isVisible) {
                        overlayController.showIdle()
                    }
                    AssistantStateHolder.update {
                        it.copy(phase = AssistantPhase.ACTIVE_IDLE, lastError = null)
                    }
                } else {
                    AssistantStateHolder.update {
                        it.copy(
                            phase = AssistantPhase.ACTIVE_HIDDEN,
                            lastError = "Enable Display over other apps in Permissions & Setup.",
                        )
                    }
                }
            }

            ACTION_HIDE_BUBBLE -> {
                hideBubbleKeepServiceAlive()
            }

            ACTION_STOP_ASSISTANT -> {
                shutdownCompletely()
            }
        }
        return START_NOT_STICKY
    }

    private fun beginRecording() {
        val perms = PermissionController.getSnapshot(this)
        if (!perms.microphoneGranted) {
            overlayController.showError("Microphone permission required")
            AssistantStateHolder.update {
                it.copy(phase = AssistantPhase.ERROR, lastError = "Microphone permission is denied. Enable it in Permissions & Setup.")
            }
            return
        }

        val promoted = promoteForeground(
            useMicrophone = true,
            description = getString(R.string.notification_desc_recording),
        )
        if (!promoted) {
            overlayController.showError("Open VoxFlow once to allow mic capture")
            AssistantStateHolder.update {
                it.copy(phase = AssistantPhase.ERROR, lastError = "Android restricted background microphone start. Open VoxFlow and try again.")
            }
            return
        }

        when (val result = audioEngine.start()) {
            is CaptureStartResult.Started -> {
                overlayController.showRecording()
                AssistantStateHolder.update {
                    it.copy(phase = AssistantPhase.RECORDING, lastError = null)
                }
            }

            is CaptureStartResult.Error -> {
                downgradeForegroundNotification(getString(R.string.notification_desc_ready))
                overlayController.showError(result.message)
                AssistantStateHolder.update {
                    it.copy(phase = AssistantPhase.ERROR, lastError = result.message)
                }
            }
        }
    }

    private fun cancelRecording() {
        audioEngine.stopAndDiscard()
        downgradeForegroundNotification(getString(R.string.notification_desc_ready))
        overlayController.showIdle()
        AssistantStateHolder.update {
            it.copy(phase = AssistantPhase.ACTIVE_IDLE, lastStatusMessage = "Recording discarded.")
        }
    }

    private fun returnToIdleFromTranscriptBox() {
        overlayController.showIdle()
        AssistantStateHolder.update {
            it.copy(phase = AssistantPhase.ACTIVE_IDLE)
        }
    }

    private fun switchModelFromBubble(modelId: Long) {
        val target = cachedSpeechModels.firstOrNull { it.id == modelId } ?: return
        val container = (application as VoxFlowApplication).container
        val currentStatus = container.speechEngine.getEngineStatus()

        if (activeModelSwitchJob?.isActive == true || currentStatus.isBusy) {
            overlayController.showTransientMessage("Finish current task before switching")
            return
        }

        if (target.isActive &&
            currentStatus is EngineStatus.Ready &&
            currentStatus.loadedModelPath == target.localFilePath
        ) {
            overlayController.showTransientMessage("${target.displayName} active")
            return
        }

        activeModelSwitchJob?.cancel()
        activeModelSwitchJob = serviceScope.launch {
            val activatedResult = container.modelRepository.activateModel(target)
            activatedResult.onSuccess { activated ->
                if (container.speechEngine.getEngineStatus() is EngineStatus.Uninitialized) {
                    container.speechEngine.initialize()
                }
                val activeVad = container.modelRepository.getActiveVadModel()
                val loadResult = container.speechEngine.loadModel(
                    modelPath = activated.localFilePath,
                    modelName = activated.displayName,
                    language = activated.language,
                    vadPath = activeVad?.localFilePath,
                )
                loadResult.onSuccess {
                    overlayController.showTransientMessage("Switched to ${activated.displayName}")
                    AssistantStateHolder.update {
                        it.copy(lastStatusMessage = "Switched to ${activated.displayName}.", lastError = null)
                    }
                }.onFailure { err ->
                    overlayController.showTransientMessage(err.message ?: "Could not load ${activated.displayName}")
                }
            }.onFailure { err ->
                overlayController.showTransientMessage(err.message ?: "Could not switch model")
            }
        }
    }

    private fun finishAndTranscribe() {
        val durationMs = audioEngine.currentDurationMs
        val samples = audioEngine.stopAndCollect()
        downgradeForegroundNotification(getString(R.string.notification_desc_processing))
        overlayController.showProcessing()
        AssistantStateHolder.update { it.copy(phase = AssistantPhase.PROCESSING) }

        val container = (application as VoxFlowApplication).container
        serviceScope.launch {
            // Wait if a quick model switch from the bubble menu is still finishing
            activeModelSwitchJob?.join()
            if (container.speechEngine.getEngineStatus() is EngineStatus.Uninitialized) {
                container.speechEngine.initialize()
            }
            val activeSpeech = container.modelRepository.getActiveSpeechModel()
            val status = container.speechEngine.getEngineStatus()
            val loadedPath = (status as? EngineStatus.Ready)?.loadedModelPath
            if (activeSpeech != null && (!status.isModelLoaded || loadedPath != activeSpeech.localFilePath)) {
                val activeVad = container.modelRepository.getActiveVadModel()
                if (activeVad != null) {
                    container.speechEngine.loadModel(
                        modelPath = activeSpeech.localFilePath,
                        modelName = activeSpeech.displayName,
                        language = activeSpeech.language,
                        vadPath = activeVad.localFilePath,
                    )
                }
            }
            val result = container.speechEngine.transcribe(samples)
            when (result) {
                is TranscriptionResult.Success -> {
                    val settings = container.preferences.settings.value
                    when (settings.transcriptionMode) {
                        TranscriptionMode.TRANSCRIPT_BOX -> {
                            if (settings.saveHistoryEnabled) {
                                container.historyRepository.record(
                                    text = result.text,
                                    language = result.language,
                                    modelName = result.modelName,
                                    durationMs = durationMs,
                                    insertedVia = "Transcript Box",
                                )
                            }
                            AssistantStateHolder.update {
                                it.copy(
                                    phase = AssistantPhase.TRANSCRIPT_BOX,
                                    lastTranscription = result.text,
                                    lastStatusMessage = "Transcribed in ${result.inferenceTimeMs} ms (Transcript Box)",
                                    lastError = null,
                                )
                            }
                            downgradeForegroundNotification(getString(R.string.notification_desc_ready))
                            overlayController.showTranscriptBox(result.text)
                            return@launch
                        }

                        TranscriptionMode.DIRECT_INSERTION -> {
                            val insertOutcome = insertionController.insert(
                                text = result.text,
                                allowClipboardFallback = settings.clipboardFallbackEnabled,
                            )
                            val insertedViaLabel = when (insertOutcome) {
                                is InsertionResult.InsertedDirectly -> "Accessibility"
                                is InsertionResult.CopiedToClipboard -> {
                                    overlayController.showTransientMessage(insertOutcome.reason)
                                    "Clipboard"
                                }
                                is InsertionResult.Failed -> {
                                    overlayController.showTransientMessage(insertOutcome.reason)
                                    "History only"
                                }
                            }

                            if (settings.saveHistoryEnabled) {
                                container.historyRepository.record(
                                    text = result.text,
                                    language = result.language,
                                    modelName = result.modelName,
                                    durationMs = durationMs,
                                    insertedVia = insertedViaLabel,
                                )
                            }

                            AssistantStateHolder.update {
                                it.copy(
                                    phase = AssistantPhase.ACTIVE_IDLE,
                                    lastTranscription = result.text,
                                    lastStatusMessage = "Transcribed in ${result.inferenceTimeMs} ms ($insertedViaLabel)",
                                    lastError = null,
                                )
                            }
                            downgradeForegroundNotification(getString(R.string.notification_desc_ready))
                            overlayController.showIdle()
                        }
                    }
                }

                is TranscriptionResult.Failure -> {
                    downgradeForegroundNotification(getString(R.string.notification_desc_ready))
                    overlayController.showError(result.message)
                    AssistantStateHolder.update {
                        it.copy(
                            phase = AssistantPhase.ERROR,
                            lastError = result.message,
                        )
                    }
                }
            }
        }
    }

    private fun hideBubbleKeepServiceAlive() {
        audioEngine.stopAndDiscard()
        overlayController.hide()
        promoteForeground(useMicrophone = false, description = getString(R.string.notification_desc_ready))
        AssistantStateHolder.update {
            it.copy(
                phase = AssistantPhase.ACTIVE_HIDDEN,
                lastStatusMessage = "Bubble hidden. Restore anytime from the notification.",
            )
        }
    }

    private fun shutdownCompletely() {
        audioEngine.stopAndDiscard()
        overlayController.hide()
        AssistantStateHolder.reset()
        isForegroundStarted = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun promoteForeground(useMicrophone: Boolean, description: String): Boolean {
        val notification = buildNotification(description)
        return try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                if (useMicrophone) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (useMicrophone) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            } else {
                0
            }

            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            isForegroundStarted = true
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun downgradeForegroundNotification(description: String) {
        if (!isForegroundStarted) return
        promoteForeground(useMicrophone = false, description = description)
    }

    private fun buildNotification(description: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val showBubbleIntent = PendingIntent.getService(
            this,
            REQ_SHOW_BUBBLE,
            Intent(this, VoxFlowAssistantService::class.java).setAction(ACTION_SHOW_BUBBLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            REQ_STOP,
            Intent(this, VoxFlowAssistantService::class.java).setAction(ACTION_STOP_ASSISTANT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_voxflow_notif)
            .setContentTitle(getString(R.string.notification_title_ready))
            .setContentText(description)
            .setSubText(getString(R.string.app_name))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.notification_action_show_bubble), showBubbleIntent)
            .addAction(0, getString(R.string.notification_action_stop), stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        audioEngine.stopAndDiscard()
        overlayController.hide()
        AssistantStateHolder.reset()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "voxflow_assistant_channel"
        private const val NOTIFICATION_ID = 4102

        const val ACTION_START_WITH_BUBBLE = "com.example.voxflow.ACTION_START_WITH_BUBBLE"
        const val ACTION_START_HIDDEN = "com.example.voxflow.ACTION_START_HIDDEN"
        const val ACTION_SHOW_BUBBLE = "com.example.voxflow.ACTION_SHOW_BUBBLE"
        const val ACTION_HIDE_BUBBLE = "com.example.voxflow.ACTION_HIDE_BUBBLE"
        const val ACTION_STOP_ASSISTANT = "com.example.voxflow.ACTION_STOP_ASSISTANT"

        private const val REQ_OPEN_APP = 1001
        private const val REQ_SHOW_BUBBLE = 1002
        private const val REQ_STOP = 1003

        fun startWithBubble(context: Context) {
            val intent = Intent(context, VoxFlowAssistantService::class.java).setAction(ACTION_START_WITH_BUBBLE)
            ContextCompat.startForegroundService(context, intent)
        }

        fun startHiddenNotification(context: Context) {
            val intent = Intent(context, VoxFlowAssistantService::class.java).setAction(ACTION_START_HIDDEN)
            ContextCompat.startForegroundService(context, intent)
        }

        fun showBubble(context: Context) {
            val intent = Intent(context, VoxFlowAssistantService::class.java).setAction(ACTION_SHOW_BUBBLE)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopAssistant(context: Context) {
            val intent = Intent(context, VoxFlowAssistantService::class.java).setAction(ACTION_STOP_ASSISTANT)
            context.startService(intent)
        }
    }
}
