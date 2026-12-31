package com.example.service.floating

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.max

/**
 * Lightweight Canvas-based audio-reactive waveform driven strictly by real microphone RMS levels.
 * Zero allocations in onDraw() and smooth frame-to-frame interpolation.
 */
class AudioWaveformView(context: Context) : View(context) {
    private val barCount = 20
    private val displayedBars = FloatArray(barCount)
    private val targetBars = FloatArray(barCount)

    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val inactivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#54545C")
        style = Paint.Style.FILL
    }

    private var animating = false

    fun updateBars(samples: FloatArray) {
        val len = samples.size
        if (len == 0) {
            targetBars.fill(0f)
        } else {
            for (i in 0 until barCount) {
                val srcIndex = ((i.toFloat() / (barCount - 1)) * (len - 1)).toInt().coerceIn(0, len - 1)
                targetBars[i] = samples[srcIndex].coerceIn(0f, 1f)
            }
        }
        if (!animating) {
            animating = true
            postInvalidateOnAnimation()
        }
    }

    fun reset() {
        displayedBars.fill(0f)
        targetBars.fill(0f)
        animating = false
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val slotWidth = w / barCount
        val barWidth = max(2.2f * resources.displayMetrics.density, slotWidth * 0.48f)
        val cornerRadius = barWidth / 2f
        val minBarHeight = barWidth * 1.15f
        val maxBarHeight = h * 0.82f
        val centerY = h / 2f

        var needsMoreFrames = false
        for (i in 0 until barCount) {
            val target = targetBars[i]
            val current = displayedBars[i]
            val diff = target - current
            val next = if (kotlin.math.abs(diff) < 0.01f) target else current + diff * 0.36f
            displayedBars[i] = next
            if (kotlin.math.abs(target - next) >= 0.01f) {
                needsMoreFrames = true
            }

            // Subtle symmetrical taper so bars feel centered and musical like iOS dictation
            val distFromCenter = kotlin.math.abs((i - (barCount - 1) / 2f) / ((barCount - 1) / 2f))
            val taper = 1f - (distFromCenter * 0.32f)
            val barHeight = minBarHeight + (maxBarHeight - minBarHeight) * (next * taper)

            val cx = slotWidth * i + slotWidth / 2f
            val left = cx - barWidth / 2f
            val right = cx + barWidth / 2f
            val top = centerY - barHeight / 2f
            val bottom = centerY + barHeight / 2f

            val paint = if (next > 0.06f) activePaint else inactivePaint
            canvas.drawRoundRect(left, top, right, bottom, cornerRadius, cornerRadius, paint)
        }

        if (needsMoreFrames) {
            postInvalidateOnAnimation()
        } else {
            animating = false
        }
    }
}
