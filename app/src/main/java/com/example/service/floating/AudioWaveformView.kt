package com.example.service.floating

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Lightweight, zero-allocation continuous flowing wave visualization driven by real
 * microphone RMS levels. Renders three layered smooth bezier wave ribbons tapered
 * cleanly toward the Cancel and Confirm buttons, reacting immediately and clearly
 * to conversational speech volume.
 */
class AudioWaveformView(context: Context) : View(context) {
    private val sampleCount = 52
    private val targetEnvelope = FloatArray(sampleCount)
    private val displayedEnvelope = FloatArray(sampleCount)

    private val primaryPath = Path()
    private val secondaryPath = Path()
    private val tertiaryPath = Path()

    private val density = resources.displayMetrics.density

    private val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(145, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tertiaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(78, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.3f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private var phase = 0f
    private var targetEnergy = 0f
    private var smoothEnergy = 0f
    private var lastFrameMs = 0L
    private var isActive = false

    fun updateBars(samples: FloatArray, liveAmplitude: Float = 0f) {
        val len = samples.size
        if (len == 0 && liveAmplitude <= 0f) {
            targetEnvelope.fill(0f)
            targetEnergy = 0f
        } else if (len == 0) {
            val clampedLive = liveAmplitude.coerceIn(0f, 1f)
            targetEnvelope.fill(clampedLive)
            targetEnergy = clampedLive
        } else {
            var sum = 0f
            var peak = 0f
            for (i in 0 until sampleCount) {
                val srcPos = (i.toFloat() / (sampleCount - 1)) * (len - 1)
                val i0 = srcPos.toInt().coerceIn(0, len - 1)
                val i1 = (i0 + 1).coerceIn(0, len - 1)
                val frac = srcPos - i0
                val interpolated = (samples[i0] * (1f - frac) + samples[i1] * frac).coerceIn(0f, 1f)
                targetEnvelope[i] = interpolated
                sum += interpolated
                if (interpolated > peak) peak = interpolated
            }
            val avg = sum / sampleCount
            val live = liveAmplitude.coerceIn(0f, 1f)
            // Combine live instantaneous voice level with recent peak & average so every syllable bounces immediately
            targetEnergy = max(live, max(peak * 0.88f, avg * 1.15f)).coerceIn(0f, 1f)
        }
        if (!isActive) {
            isActive = true
            lastFrameMs = SystemClock.uptimeMillis()
            postInvalidateOnAnimation()
        }
    }

    fun reset() {
        targetEnvelope.fill(0f)
        displayedEnvelope.fill(0f)
        targetEnergy = 0f
        smoothEnergy = 0f
        phase = 0f
        lastFrameMs = 0L
        isActive = false
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isActive) {
            lastFrameMs = SystemClock.uptimeMillis()
            postInvalidateOnAnimation()
        }
    }

    override fun onDetachedFromWindow() {
        isActive = false
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = SystemClock.uptimeMillis()
        val dtSec = if (lastFrameMs == 0L) 0.016f else ((now - lastFrameMs).coerceIn(1L, 64L) / 1000f)
        lastFrameMs = now

        val animate = ValueAnimator.areAnimatorsEnabled()

        // Fast attack so voice hits pop immediately, smooth release for silky settling
        val energyRate = if (targetEnergy > smoothEnergy) 0.48f else 0.18f
        smoothEnergy += (targetEnergy - smoothEnergy) * energyRate
        if (abs(smoothEnergy) < 0.002f && targetEnergy == 0f) smoothEnergy = 0f

        // Traveling phase speeds up noticeably when speaking
        if (animate && isActive) {
            phase += dtSec * (4.4f + smoothEnergy * 13.5f)
            if (phase > TWO_PI * 1000f) phase -= TWO_PI * 1000f
        }

        // Smooth per-point microphone envelope
        for (i in 0 until sampleCount) {
            val diff = targetEnvelope[i] - displayedEnvelope[i]
            val rate = if (diff > 0f) 0.50f else 0.20f
            val next = displayedEnvelope[i] + diff * rate
            displayedEnvelope[i] = if (abs(targetEnvelope[i] - next) < 0.004f) targetEnvelope[i] else next
        }

        val centerY = h / 2f
        val maxAmp = (h * 0.48f) - primaryPaint.strokeWidth * 0.65f
        if (maxAmp <= 0f) return

        // Restrained breathing wave when silent so speaking contrast is dramatic and unmistakable
        val idleBreath = if (animate) 0.11f else 0.07f
        val baseAmp = max(idleBreath, 0.08f + smoothEnergy * 0.96f).coerceIn(0f, 1.04f)

        buildWavePath(tertiaryPath, w, centerY, maxAmp, baseAmp * 0.58f, freq = 1.9f, phaseOffset = -phase * 0.80f + 1.1f, sign = -1f)
        buildWavePath(secondaryPath, w, centerY, maxAmp, baseAmp * 0.80f, freq = 2.5f, phaseOffset = phase * 0.92f + 0.6f, sign = 1f)
        buildWavePath(primaryPath, w, centerY, maxAmp, baseAmp, freq = 3.0f, phaseOffset = phase, sign = 1f)

        canvas.drawPath(tertiaryPath, tertiaryPaint)
        canvas.drawPath(secondaryPath, secondaryPaint)
        canvas.drawPath(primaryPath, primaryPaint)

        if (isActive && visibility == VISIBLE) {
            postInvalidateOnAnimation()
        }
    }

    private fun buildWavePath(
        out: Path,
        width: Float,
        centerY: Float,
        maxAmp: Float,
        ampScale: Float,
        freq: Float,
        phaseOffset: Float,
        sign: Float,
    ) {
        out.reset()
        val dx = width / (sampleCount - 1)
        var prevX = 0f
        var prevY = centerY

        for (i in 0 until sampleCount) {
            val t = i.toFloat() / (sampleCount - 1)
            val x = i * dx

            // Broad smooth window so waves bounce tall across the middle yet taper cleanly at both buttons
            val windowSin = sin(PI * t).toFloat().coerceAtLeast(0f)
            val envelopeWindow = windowSin.pow(1.1f)

            val localMic = displayedEnvelope[i]
            val combinedAmp = (ampScale * 0.72f + localMic * 0.34f).coerceIn(0f, 1.0f) * envelopeWindow * maxAmp

            val waveVal = sin(t * TWO_PI * freq - phaseOffset)
            val harmonic = 0.22f * sin(t * TWO_PI * (freq * 1.85f) + phaseOffset * 1.35f)
            // Normalize wave + harmonic (max ~1.22) so loud voice cleanly reaches full crest without clipping
            val normalizedWave = (waveVal + harmonic) / 1.22f
            val y = centerY + normalizedWave * combinedAmp * sign

            if (i == 0) {
                out.moveTo(x, y)
            } else {
                val midX = (prevX + x) * 0.5f
                val midY = (prevY + y) * 0.5f
                out.quadTo(prevX, prevY, midX, midY)
            }
            prevX = x
            prevY = y
        }
        out.lineTo(width, centerY)
    }

    private companion object {
        const val TWO_PI = (PI * 2.0).toFloat()
    }
}
