package com.example.core.speech

import android.os.Build

/**
 * Direct JNI bindings to the real upstream TinyASR v10 C API
 * (`third_party/tinyasr/include/tinyasr.h`, `tinylid.h`,
 * https://github.com/dkaraush/tinyasr, Apache-2.0).
 *
 * Supports TZF1–TZF7 (Zipformer and Zapformer, including Bangla `bn.tzf`,
 * `gu-bn-pa-si-or-as.tzf`, `ar.tzf`, `hi-mr-ur.tzf`, `en-ru-uk.tzf`, etc.),
 * Silero VAD v5 and v6, low-RAM streaming load via `tinyasr_load_file`,
 * and optional `tinylid.bin` automatic language identification.
 */
object TinyAsrNativeBridge {
    private const val LIBRARY_NAME = "tinyasr_jni"

    val loadError: String?
    val isNativeLibraryLoaded: Boolean

    init {
        var error: String? = null
        val loaded = try {
            System.loadLibrary(LIBRARY_NAME)
            true
        } catch (t: UnsatisfiedLinkError) {
            error = t.message ?: "lib$LIBRARY_NAME.so unavailable for ABI (${Build.SUPPORTED_ABIS.joinToString()})"
            false
        } catch (t: SecurityException) {
            error = t.message ?: "Security restriction loading lib$LIBRARY_NAME.so"
            false
        }
        isNativeLibraryLoaded = loaded
        loadError = error
    }

    /** Returns the TinyASR library version (10 reads TZF1..TZF7 + Silero VAD v5/v6 + Zapformer). */
    external fun nativeVersion(): Int

    /** Returns the last native load/inference error message, or null. */
    external fun nativeGetLastError(): String?

    /** Loads any `.tzf` pack and `silero_vad.onnx` directly from disk; returns handle or 0 on failure. */
    external fun nativeLoadPaths(modelPath: String, vadPath: String, threads: Int): Long

    external fun nativeFree(models: Long)
    external fun nativeChunkMs(models: Long): Int
    external fun nativeLangCount(models: Long): Int
    external fun nativeLang(models: Long, index: Int): String?

    external fun nativePinFast(): Int
    external fun nativeSetThreads(models: Long, threads: Int)
    external fun nativeSetParaFile(models: Long, paraPath: String?): Boolean

    // --- Streaming session API (v10: single language per session) ---
    external fun nativeSessionNew(models: Long, lang: String?, beam: Int, lowCpu: Boolean): Long
    external fun nativeSessionPush(session: Long, pcm: FloatArray, n: Int): String?
    external fun nativeSessionFinish(session: Long): String?
    external fun nativeSessionLang(session: Long): String?
    external fun nativeSessionFree(session: Long)

    // --- Chunked full-context file API (v10: push -> finish -> drain next) ---
    external fun nativeFileNew(models: Long, lang: String?, beam: Int): Long
    external fun nativeFilePush(file: Long, pcm: FloatArray, n: Int)
    external fun nativeFileFinish(file: Long)
    external fun nativeFileNext(file: Long): String?
    external fun nativeFileLang(file: Long): String?
    external fun nativeFileProgress(file: Long): Float
    external fun nativeFileFree(file: Long)

    // --- Optional tinylid automatic language identification ---
    external fun nativeLidLoad(lidPath: String, vadPath: String?): Long
    external fun nativeLidDetect(lid: Long, pcm: FloatArray, n: Int, candidates: String?): String?
    external fun nativeLidFree(lid: Long)

    fun supportedAbisSummary(): String = Build.SUPPORTED_ABIS.joinToString(", ")
}
