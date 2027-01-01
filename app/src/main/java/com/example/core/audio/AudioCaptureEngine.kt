package com.example.core.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

data class WaveformSnapshot(
    val normalizedAmplitude: Float = 0f,
    val bars: FloatArray = FloatArray(BAR_COUNT),
    val isCapturing: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WaveformSnapshot) return false
        return normalizedAmplitude == other.normalizedAmplitude &&
            isCapturing == other.isCapturing &&
            bars.contentEquals(other.bars)
    }

    override fun hashCode(): Int {
        var result = normalizedAmplitude.hashCode()
        result = 31 * result + bars.contentHashCode()
        result = 31 * result + isCapturing.hashCode()
        return result
    }

    companion object {
        const val BAR_COUNT = 22
    }
}

sealed class CaptureStartResult {
    data object Started : CaptureStartResult()
    data class Error(val message: String) : CaptureStartResult()
}

/**
 * Low-overhead 16 kHz mono PCM AudioRecord engine engineered for TinyASR.
 * - Zero recording unless explicitly started.
 * - Reusable read buffer (no per-frame allocation).
 * - Noise-floor gating + smooth exponential attack/decay envelope.
 * - Audio focus interruption handling for incoming calls or other recorders.
 */
class AudioCaptureEngine(
    context: Context,
    private val sensitivityProvider: () -> Float,
    private val onInterrupted: (String) -> Unit,
) {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val capturing = AtomicBoolean(false)

    private var audioRecord: AudioRecord? = null
    private var captureThread: Thread? = null
    private var focusRequest: AudioFocusRequest? = null

    private val pcmChunksLock = Any()
    private val recordedSamples = FloatChunkBuffer(initialCapacity = SAMPLE_RATE * 10)

    private val barHistory = FloatArray(WaveformSnapshot.BAR_COUNT)
    private var smoothedAmplitude = 0f
    private var captureStartMs = 0L

    private val _waveform = MutableStateFlow(WaveformSnapshot())
    val waveform: StateFlow<WaveformSnapshot> = _waveform.asStateFlow()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (capturing.get()) {
                stopAndDiscard()
                onInterrupted("Microphone interrupted by another app or incoming call.")
            }
        }
    }

    val isCapturing: Boolean
        get() = capturing.get()

    val currentDurationMs: Long
        get() = if (captureStartMs > 0L) (System.currentTimeMillis() - captureStartMs).coerceAtLeast(0L) else 0L

    @SuppressLint("MissingPermission")
    fun start(): CaptureStartResult {
        if (capturing.get()) return CaptureStartResult.Started

        val minBufBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufBytes == AudioRecord.ERROR || minBufBytes == AudioRecord.ERROR_BAD_VALUE) {
            return CaptureStartResult.Error("This device does not support 16 kHz mono PCM recording.")
        }

        val bufferSizeBytes = maxOf(minBufBytes * 2, READ_FRAME_SAMPLES * 2 * 4)

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSizeBytes,
            )
        } catch (t: Throwable) {
            return CaptureStartResult.Error("Could not initialize AudioRecord: ${t.message}")
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return CaptureStartResult.Error("Microphone is busy or unavailable.")
        }

        requestAudioFocus()
        synchronized(pcmChunksLock) {
            recordedSamples.clear()
        }
        barHistory.fill(0f)
        smoothedAmplitude = 0f
        captureStartMs = System.currentTimeMillis()

        try {
            record.startRecording()
        } catch (t: Throwable) {
            record.release()
            abandonAudioFocus()
            return CaptureStartResult.Error("Failed to start microphone capture: ${t.message}")
        }

        audioRecord = record
        capturing.set(true)
        _waveform.value = WaveformSnapshot(normalizedAmplitude = 0f, bars = FloatArray(WaveformSnapshot.BAR_COUNT), isCapturing = true)

        captureThread = Thread({
            val shortBuffer = ShortArray(READ_FRAME_SAMPLES)
            val floatScratch = FloatArray(READ_FRAME_SAMPLES)
            var frameCounter = 0

            while (capturing.get()) {
                val read = try {
                    record.read(shortBuffer, 0, shortBuffer.size)
                } catch (_: Throwable) {
                    AudioRecord.ERROR_INVALID_OPERATION
                }

                if (read > 0) {
                    var sumSquares = 0.0
                    for (i in 0 until read) {
                        val normalized = shortBuffer[i] / 32768.0f
                        floatScratch[i] = normalized
                        sumSquares += normalized * normalized
                    }

                    synchronized(pcmChunksLock) {
                        if (recordedSamples.size < MAX_SAMPLES) {
                            recordedSamples.append(floatScratch, read)
                        }
                    }

                    val rms = sqrt(sumSquares / read).toFloat()
                    val gated = if (rms < NOISE_FLOOR) 0f else (rms - NOISE_FLOOR) / (1f - NOISE_FLOOR)
                    // Perceptual curve keeps soft/normal speech (~0.02–0.08 RMS) visibly reactive without altering raw PCM
                    val perceptual = sqrt(gated * 10.5f).coerceIn(0f, 1.25f)
                    val scaled = (perceptual * sensitivityProvider()).coerceIn(0f, 1f)

                    // Crisp syllable attack and fluid decay
                    val alpha = if (scaled > smoothedAmplitude) 0.72f else 0.26f
                    smoothedAmplitude += alpha * (scaled - smoothedAmplitude)

                    // Shift bar ring history and emit snapshot on a light cadence (~25-30 Hz)
                    for (i in 0 until barHistory.lastIndex) {
                        barHistory[i] = barHistory[i + 1]
                    }
                    barHistory[barHistory.lastIndex] = smoothedAmplitude

                    frameCounter++
                    if (frameCounter >= 1) {
                        frameCounter = 0
                        _waveform.value = WaveformSnapshot(
                            normalizedAmplitude = smoothedAmplitude,
                            bars = barHistory.copyOf(),
                            isCapturing = true,
                        )
                    }
                } else if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE || read == AudioRecord.ERROR_DEAD_OBJECT) {
                    if (capturing.get()) {
                        stopInternal()
                        onInterrupted("Audio capture stopped unexpectedly (code $read).")
                    }
                    break
                }
            }
        }, "VoxFlow-AudioCapture").apply {
            priority = Thread.MAX_PRIORITY - 1
            start()
        }

        return CaptureStartResult.Started
    }

    /** Stops recording immediately, releases microphone hardware, and returns captured 16 kHz float PCM. */
    fun stopAndCollect(): FloatArray {
        stopInternal()
        return synchronized(pcmChunksLock) {
            val out = recordedSamples.toFloatArray()
            recordedSamples.clear()
            out
        }
    }

    /** Stops recording immediately, discards audio buffer, and releases microphone hardware. */
    fun stopAndDiscard() {
        stopInternal()
        synchronized(pcmChunksLock) {
            recordedSamples.clear()
        }
    }

    private fun stopInternal() {
        if (!capturing.getAndSet(false)) return
        val thread = captureThread
        captureThread = null
        val record = audioRecord
        audioRecord = null
        captureStartMs = 0L

        runCatching {
            if (record?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        }
        runCatching { thread?.join(350L) }
        runCatching { record?.release() }
        abandonAudioFocus()

        barHistory.fill(0f)
        smoothedAmplitude = 0f
        _waveform.value = WaveformSnapshot(isCapturing = false)
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE,
            )
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(focusChangeListener)
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val READ_FRAME_SAMPLES = 512 // 32 ms @ 16 kHz
        private const val MAX_SAMPLES = SAMPLE_RATE * 120 // 2 minutes max buffer guard
        private const val NOISE_FLOOR = 0.005f
    }
}

private class FloatChunkBuffer(initialCapacity: Int) {
    private var data = FloatArray(initialCapacity)
    var size: Int = 0
        private set

    fun append(src: FloatArray, count: Int) {
        val needed = size + count
        if (needed > data.size) {
            val newSize = maxOf(data.size * 2, needed)
            data = data.copyOf(newSize)
        }
        System.arraycopy(src, 0, data, size, count)
        size = needed
    }

    fun clear() {
        size = 0
    }

    fun toFloatArray(): FloatArray = data.copyOf(size)
}
