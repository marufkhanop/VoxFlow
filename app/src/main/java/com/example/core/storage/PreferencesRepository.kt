package com.example.core.storage

import android.content.Context
import android.content.SharedPreferences
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AnimationIntensity(val label: String, val dampingRatio: Float) {
    CALM("Calm", 0.92f),
    BALANCED("Balanced", 0.72f),
    SNAPPY("Snappy", 0.58f),
}

enum class TranscriptionMode(val label: String, val description: String) {
    DIRECT_INSERTION(
        label = "Direct Insertion",
        description = "Attempts to insert the transcription into the currently focused text field.",
    ),
    TRANSCRIPT_BOX(
        label = "Transcript Box",
        description = "Displays the transcription in a floating selectable text box for manual copying.",
    ),
}

data class VoxFlowSettings(
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val transcriptionMode: TranscriptionMode = TranscriptionMode.DIRECT_INSERTION,
    val bubbleSizeDp: Float = 52f,
    val bubbleX: Int = -1,
    val bubbleY: Int = -1,
    val bubbleXFraction: Float = -1f,
    val bubbleYFraction: Float = -1f,
    val animationIntensity: AnimationIntensity = AnimationIntensity.BALANCED,
    val waveformSensitivity: Float = 1.2f,
    val hapticFeedbackEnabled: Boolean = true,
    val audioFeedbackEnabled: Boolean = false,
    val saveHistoryEnabled: Boolean = true,
    val clipboardFallbackEnabled: Boolean = true,
    val selectedModelLanguage: String? = null,
    val nativeInflightMarker: String? = null,
)

class PreferencesRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("voxflow_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<VoxFlowSettings> = _settings.asStateFlow()

    private fun loadSettings(): VoxFlowSettings {
        val themeName = prefs.getString(KEY_THEME, ThemeMode.LIGHT.name)
        val modeName = prefs.getString(KEY_TRANSCRIPTION_MODE, TranscriptionMode.DIRECT_INSERTION.name)
        val animName = prefs.getString(KEY_ANIM, AnimationIntensity.BALANCED.name)
        return VoxFlowSettings(
            themeMode = runCatching { ThemeMode.valueOf(themeName ?: "") }.getOrDefault(ThemeMode.LIGHT),
            transcriptionMode = runCatching { TranscriptionMode.valueOf(modeName ?: "") }
                .getOrDefault(TranscriptionMode.DIRECT_INSERTION),
            bubbleSizeDp = prefs.getFloat(KEY_BUBBLE_SIZE, 52f).coerceIn(44f, 68f),
            bubbleX = prefs.getInt(KEY_BUBBLE_X, -1),
            bubbleY = prefs.getInt(KEY_BUBBLE_Y, -1),
            bubbleXFraction = prefs.getFloat(KEY_BUBBLE_X_FRAC, -1f),
            bubbleYFraction = prefs.getFloat(KEY_BUBBLE_Y_FRAC, -1f),
            animationIntensity = runCatching { AnimationIntensity.valueOf(animName ?: "") }
                .getOrDefault(AnimationIntensity.BALANCED),
            waveformSensitivity = prefs.getFloat(KEY_WAVE_SENS, 1.2f).coerceIn(0.6f, 2.4f),
            hapticFeedbackEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            audioFeedbackEnabled = prefs.getBoolean(KEY_AUDIO_FEEDBACK, false),
            saveHistoryEnabled = prefs.getBoolean(KEY_SAVE_HISTORY, true),
            clipboardFallbackEnabled = prefs.getBoolean(KEY_CLIPBOARD_FALLBACK, true),
            selectedModelLanguage = prefs.getString(KEY_MODEL_LANG, null),
            nativeInflightMarker = prefs.getString(KEY_NATIVE_INFLIGHT, null),
        )
    }

    fun setThemeMode(mode: ThemeMode) = update {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        it.copy(themeMode = mode)
    }

    fun setTranscriptionMode(mode: TranscriptionMode) = update {
        prefs.edit().putString(KEY_TRANSCRIPTION_MODE, mode.name).apply()
        it.copy(transcriptionMode = mode)
    }

    fun setBubbleSizeDp(sizeDp: Float) = update {
        val clamped = sizeDp.coerceIn(44f, 68f)
        prefs.edit().putFloat(KEY_BUBBLE_SIZE, clamped).apply()
        it.copy(bubbleSizeDp = clamped)
    }

    /**
     * Persists exact free-position overlay coordinates and normalized ratios
     * so the bubble stays exactly where released and survives rotation/resizes.
     */
    fun setBubblePosition(x: Int, y: Int, xFraction: Float, yFraction: Float) = update {
        val fx = xFraction.coerceIn(0f, 1f)
        val fy = yFraction.coerceIn(0f, 1f)
        prefs.edit()
            .putInt(KEY_BUBBLE_X, x)
            .putInt(KEY_BUBBLE_Y, y)
            .putFloat(KEY_BUBBLE_X_FRAC, fx)
            .putFloat(KEY_BUBBLE_Y_FRAC, fy)
            .apply()
        it.copy(bubbleX = x, bubbleY = y, bubbleXFraction = fx, bubbleYFraction = fy)
    }

    fun resetBubblePosition() = update {
        prefs.edit()
            .putInt(KEY_BUBBLE_X, -1)
            .putInt(KEY_BUBBLE_Y, -1)
            .putFloat(KEY_BUBBLE_X_FRAC, -1f)
            .putFloat(KEY_BUBBLE_Y_FRAC, -1f)
            .apply()
        it.copy(bubbleX = -1, bubbleY = -1, bubbleXFraction = -1f, bubbleYFraction = -1f)
    }

    fun setAnimationIntensity(intensity: AnimationIntensity) = update {
        prefs.edit().putString(KEY_ANIM, intensity.name).apply()
        it.copy(animationIntensity = intensity)
    }

    fun setWaveformSensitivity(sensitivity: Float) = update {
        val clamped = sensitivity.coerceIn(0.6f, 2.4f)
        prefs.edit().putFloat(KEY_WAVE_SENS, clamped).apply()
        it.copy(waveformSensitivity = clamped)
    }

    fun setHapticFeedback(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_HAPTICS, enabled).apply()
        it.copy(hapticFeedbackEnabled = enabled)
    }

    fun setAudioFeedback(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_AUDIO_FEEDBACK, enabled).apply()
        it.copy(audioFeedbackEnabled = enabled)
    }

    fun setSaveHistory(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_SAVE_HISTORY, enabled).apply()
        it.copy(saveHistoryEnabled = enabled)
    }

    fun setClipboardFallback(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_CLIPBOARD_FALLBACK, enabled).apply()
        it.copy(clipboardFallbackEnabled = enabled)
    }

    fun setSelectedModelLanguage(languageCode: String?) = update {
        val editor = prefs.edit()
        if (languageCode.isNullOrBlank()) editor.remove(KEY_MODEL_LANG) else editor.putString(KEY_MODEL_LANG, languageCode)
        editor.apply()
        it.copy(selectedModelLanguage = languageCode?.takeIf { c -> c.isNotBlank() })
    }

    /** Synchronously records an inflight native call marker (commit()) to detect native crashes across restarts. */
    fun setNativeInflightMarkerSync(marker: String?) {
        val editor = prefs.edit()
        if (marker == null) editor.remove(KEY_NATIVE_INFLIGHT) else editor.putString(KEY_NATIVE_INFLIGHT, marker)
        editor.commit()
        _settings.value = _settings.value.copy(nativeInflightMarker = marker)
    }

    private fun update(block: (VoxFlowSettings) -> VoxFlowSettings) {
        _settings.value = block(_settings.value)
    }

    companion object {
        private const val KEY_THEME = "theme_mode"
        private const val KEY_TRANSCRIPTION_MODE = "transcription_mode"
        private const val KEY_BUBBLE_SIZE = "bubble_size_dp"
        private const val KEY_BUBBLE_X = "bubble_x"
        private const val KEY_BUBBLE_Y = "bubble_y"
        private const val KEY_BUBBLE_X_FRAC = "bubble_x_frac"
        private const val KEY_BUBBLE_Y_FRAC = "bubble_y_frac"
        private const val KEY_ANIM = "anim_intensity"
        private const val KEY_WAVE_SENS = "wave_sensitivity"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_AUDIO_FEEDBACK = "audio_feedback"
        private const val KEY_SAVE_HISTORY = "save_history"
        private const val KEY_CLIPBOARD_FALLBACK = "clipboard_fallback"
        private const val KEY_MODEL_LANG = "selected_model_language"
        private const val KEY_NATIVE_INFLIGHT = "native_inflight_marker"
    }
}
