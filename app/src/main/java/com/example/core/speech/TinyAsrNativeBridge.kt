package com.example.core.speech

import android.os.Build

/**
 * Direct JNI bindings to the real TinyASR C API (`third_party/tinyasr/include/tinyasr.h`,
 * https://github.com/dkaraush/tinyasr, GPL-3.0-or-later), built via CMake from
 * `app/src/main/cpp/tinyasr_jni.c` and `app/src/main/cpp/prebuilt/arm64-v8a/libtinyasr.a`
 * following https://github.com/ampl0/tinyasr.
 *
 * Every call for a single loaded models pointer MUST run on the same dedicated thread
 * while a session or file pass is active. [TinyAsrSpeechEngine] enforces this.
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

    /** Returns the TinyASR format generation version (6 reads TZF1..TZF6). */
    external fun nativeVersion(): Int

    /** Returns the last native load error message, or null. */
    external fun nativeGetLastError(): String?

    /** Loads a `.tzf` pack and `silero_vad.onnx`; returns opaque handle or 0 on failure. */
    external fun nativeLoadPaths(modelPath: String, vadPath: String, threads: Int): Long

    external fun nativeFree(models: Long)
    external fun nativeChunkMs(models: Long): Int
    external fun nativeLangCount(models: Long): Int
    external fun nativeLang(models: Long, index: Int): String?

    /** Pins the calling thread to the big cores; returns count (0: unknown). */
    external fun nativePinFast(): Int
    external fun nativeSetThreads(models: Long, threads: Int)

    // --- Streaming session API ---
    external fun nativeSessionNew(models: Long, langs: String?, startLang: String?, beam: Int): Long
    external fun nativeSessionPush(session: Long, pcm: FloatArray, n: Int): String?
    external fun nativeSessionFinish(session: Long): String?
    external fun nativeSessionLang(session: Long): String?
    external fun nativeSessionFree(session: Long)

    // --- Whole-utterance / file API (full-context beam pass) ---
    external fun nativeFileNew(models: Long, pcm: FloatArray, n: Int, langs: String?, beam: Int): Long
    external fun nativeFileNext(file: Long): String?
    external fun nativeFileLang(file: Long): String?
    external fun nativeFileProgress(file: Long): Float
    external fun nativeFileFree(file: Long)

    fun supportedAbisSummary(): String = Build.SUPPORTED_ABIS.joinToString(", ")
}
