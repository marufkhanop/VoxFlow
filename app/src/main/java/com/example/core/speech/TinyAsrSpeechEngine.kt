package com.example.core.speech

import com.example.core.storage.PreferencesRepository
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors

/**
 * Thread-safe, offline-only [SpeechRecognitionEngine] backed by the real upstream
 * TinyASR Rust static library (`libtinyasr.a`) through [TinyAsrNativeBridge].
 *
 * All native calls execute on one dedicated worker thread (`VoxFlow-TinyASR`)
 * because the tinyasr C API requires thread affinity per loaded models handle.
 */
class TinyAsrSpeechEngine(
    private val preferences: PreferencesRepository,
) : SpeechRecognitionEngine {

    private val nativeDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "VoxFlow-TinyASR").apply {
            priority = Thread.NORM_PRIORITY
            isDaemon = true
        }
    }.asCoroutineDispatcher()

    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Uninitialized)
    override val status: StateFlow<EngineStatus> = _status.asStateFlow()

    @Volatile
    private var modelHandle: Long = 0L

    @Volatile
    private var loadedModelName: String = ""

    @Volatile
    private var loadedModelPath: String = ""

    @Volatile
    private var loadedLanguageSummary: String = ""

    @Volatile
    private var loadedVadPath: String? = null

    @Volatile
    private var engineVersion: String = "Unavailable"

    @Volatile
    private var supportedLanguages: List<String> = emptyList()

    override fun getEngineStatus(): EngineStatus = _status.value

    override suspend fun initialize(): EngineStatus = withContext(nativeDispatcher) {
        val previousInflight = preferences.settings.value.nativeInflightMarker
        if (!TinyAsrNativeBridge.isNativeLibraryLoaded) {
            val missing = EngineStatus.NativeLibraryMissing(
                reason = TinyAsrNativeBridge.loadError
                    ?: "Native TinyASR library (libtinyasr_jni.so) could not be loaded for this device ABI.",
                supportedAbis = TinyAsrNativeBridge.supportedAbisSummary(),
            )
            _status.value = missing
            return@withContext missing
        }

        if (previousInflight != null) {
            preferences.setNativeInflightMarkerSync(null)
            val safeMode = EngineStatus.SafeModeRecovered(previousInflight)
            _status.value = safeMode
            return@withContext safeMode
        }

        val version = runCatching { TinyAsrNativeBridge.nativeVersion() }
            .getOrElse {
                val err = EngineStatus.Error("TinyASR initialization failed: ${it.message}")
                _status.value = err
                return@withContext err
            }
        engineVersion = "TinyASR v$version (TZF1–TZF$version)"
        val ready = EngineStatus.ReadyNoModel
        _status.value = ready
        ready
    }

    override suspend fun loadModel(
        modelPath: String,
        modelName: String,
        language: String,
        vadPath: String?,
    ): Result<Unit> = withContext(nativeDispatcher) {
        val modelFile = File(modelPath)
        if (!modelFile.exists() || modelFile.length() == 0L) {
            val msg = "Model file not found on disk: $modelName"
            _status.value = EngineStatus.Error(msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }

        if (!TinyAsrNativeBridge.isNativeLibraryLoaded) {
            val msg = "Native libtinyasr_jni.so is unavailable on this ABI (${TinyAsrNativeBridge.supportedAbisSummary()})."
            _status.value = EngineStatus.NativeLibraryMissing(
                reason = msg,
                supportedAbis = TinyAsrNativeBridge.supportedAbisSummary(),
            )
            return@withContext Result.failure(UnsatisfiedLinkError(msg))
        }

        val validVad = vadPath?.takeIf { File(it).exists() && File(it).length() > 0L }
        if (validVad == null) {
            val msg = "Import and activate silero_vad.onnx in Models before loading \"$modelName\"."
            _status.value = EngineStatus.Error(msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }

        // Unload any previously resident pack cleanly before loading the next one.
        unloadInternal()

        _status.value = EngineStatus.LoadingModel(modelName)
        preferences.setNativeInflightMarkerSync("load:$modelName")
        try {
            val handle = TinyAsrNativeBridge.nativeLoadPaths(
                modelPath = modelFile.absolutePath,
                vadPath = validVad,
                threads = 0, // Auto-selects big cores (clamped 1..4) in nativeLoadPaths
            )
            if (handle == 0L) {
                val nativeErr = runCatching { TinyAsrNativeBridge.nativeGetLastError() }.getOrNull()
                val msg = nativeErr ?: "TinyASR rejected model \"$modelName\"."
                _status.value = EngineStatus.Error(msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            // Read actual language codes directly from the loaded .tzf model header
            val langCount = TinyAsrNativeBridge.nativeLangCount(handle)
            val realLangs = buildList {
                for (i in 0 until langCount) {
                    TinyAsrNativeBridge.nativeLang(handle, i)?.takeIf { it.isNotBlank() }?.let(::add)
                }
            }
            supportedLanguages = realLangs
            val langSummary = if (realLangs.isNotEmpty()) realLangs.joinToString(", ") else language

            modelHandle = handle
            loadedModelName = modelName
            loadedModelPath = modelFile.absolutePath
            loadedLanguageSummary = langSummary
            loadedVadPath = validVad

            _status.value = EngineStatus.Ready(
                engineVersion = engineVersion,
                loadedModelName = modelName,
                loadedModelPath = modelFile.absolutePath,
                language = langSummary,
                vadLoaded = true,
                vadPath = validVad,
            )
            Result.success(Unit)
        } catch (t: Throwable) {
            val msg = "Native model load error: ${t.message ?: t::class.simpleName}"
            _status.value = EngineStatus.Error(msg)
            Result.failure(t)
        } finally {
            preferences.setNativeInflightMarkerSync(null)
        }
    }

    override suspend fun unloadModel() = withContext(nativeDispatcher) {
        unloadInternal()
        if (TinyAsrNativeBridge.isNativeLibraryLoaded) {
            _status.value = EngineStatus.ReadyNoModel
        }
    }

    /**
     * Runs real full-context offline inference using `tinyasr_file_new` + `tinyasr_file_next`
     * (beam width 4, matching upstream TinyASR best accuracy for recorded utterances).
     */
    override suspend fun transcribe(pcm16kMonoFloat: FloatArray): TranscriptionResult =
        withContext(nativeDispatcher) {
            if (pcm16kMonoFloat.isEmpty()) {
                return@withContext TranscriptionResult.Failure("Recording is empty. Speak closer to the microphone and try again.")
            }

            if (!TinyAsrNativeBridge.isNativeLibraryLoaded) {
                return@withContext TranscriptionResult.Failure(
                    message = "Native libtinyasr_jni.so unavailable for ABI (${TinyAsrNativeBridge.supportedAbisSummary()}). Install on an ARM64 Android device.",
                    recoverable = false,
                )
            }

            val handle = modelHandle
            if (handle == 0L) {
                return@withContext TranscriptionResult.Failure(
                    message = "No TinyASR model loaded. Import and activate both a .tzf model and silero_vad.onnx.",
                )
            }

            _status.value = EngineStatus.Transcribing(loadedModelName)
            preferences.setNativeInflightMarkerSync("transcribe:$loadedModelName")
            val startMs = System.currentTimeMillis()
            var fileHandle = 0L
            try {
                fileHandle = TinyAsrNativeBridge.nativeFileNew(
                    models = handle,
                    pcm = pcm16kMonoFloat,
                    n = pcm16kMonoFloat.size,
                    langs = null, // Let model search its own language(s)
                    beam = DEFAULT_BEAM,
                )
                if (fileHandle == 0L) {
                    return@withContext TranscriptionResult.Failure("tinyasr_file_new failed to initialize inference pass.")
                }

                val sb = StringBuilder()
                var detectedLang = loadedLanguageSummary
                while (true) {
                    val pieceJson = TinyAsrNativeBridge.nativeFileNext(fileHandle) ?: break
                    val pieceText = parseWordsJson(pieceJson)
                    if (pieceText.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(pieceText)
                    }
                    TinyAsrNativeBridge.nativeFileLang(fileHandle)?.takeIf { it.isNotBlank() }?.let {
                        detectedLang = it
                    }
                }

                val finalText = sb.toString().trim()
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)

                _status.value = EngineStatus.Ready(
                    engineVersion = engineVersion,
                    loadedModelName = loadedModelName,
                    loadedModelPath = loadedModelPath,
                    language = loadedLanguageSummary,
                    vadLoaded = loadedVadPath != null,
                    vadPath = loadedVadPath,
                )

                if (finalText.isEmpty()) {
                    TranscriptionResult.Failure("No speech was detected in the recording.")
                } else {
                    TranscriptionResult.Success(
                        text = finalText,
                        language = detectedLang,
                        modelName = loadedModelName,
                        inferenceTimeMs = elapsed,
                    )
                }
            } catch (t: Throwable) {
                val nativeErr = runCatching { TinyAsrNativeBridge.nativeGetLastError() }.getOrNull()
                val msg = nativeErr ?: t.message ?: "TinyASR inference failed."
                _status.value = EngineStatus.Error(msg)
                TranscriptionResult.Failure(msg)
            } finally {
                if (fileHandle != 0L) {
                    runCatching { TinyAsrNativeBridge.nativeFileFree(fileHandle) }
                }
                preferences.setNativeInflightMarkerSync(null)
            }
        }

    override suspend fun release() = withContext(nativeDispatcher) {
        unloadInternal()
        if (TinyAsrNativeBridge.isNativeLibraryLoaded) {
            _status.value = EngineStatus.Uninitialized
        }
    }

    private fun unloadInternal() {
        val handle = modelHandle
        if (handle != 0L && TinyAsrNativeBridge.isNativeLibraryLoaded) {
            runCatching { TinyAsrNativeBridge.nativeFree(handle) }
        }
        modelHandle = 0L
        loadedModelName = ""
        loadedModelPath = ""
        loadedLanguageSummary = ""
        loadedVadPath = null
        supportedLanguages = emptyList()
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        private const val DEFAULT_BEAM = 4

        /**
         * Joins a `tinyasr_file_next` JSON word array `[{"text":"...","start":..,"end":..,"join":..}]`,
         * matching upstream `ampl0/tinyasr` `Transcript.join()`.
         */
        internal fun parseWordsJson(json: String?): String {
            if (json.isNullOrBlank() || json.length <= 2) return ""
            val arr = runCatching { JSONArray(json) }.getOrNull() ?: return ""
            val sb = StringBuilder()
            for (i in 0 until arr.length()) {
                val word = arr.optJSONObject(i) ?: continue
                val token = word.optString("text")
                if (token.isEmpty()) continue
                if (sb.isNotEmpty() && !word.optBoolean("join", false)) {
                    sb.append(' ')
                }
                sb.append(token)
            }
            return sb.toString()
        }
    }
}
