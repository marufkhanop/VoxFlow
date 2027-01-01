package com.example.service.floating

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.example.R
import com.example.core.audio.WaveformSnapshot
import com.example.core.storage.PreferencesRepository
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

enum class OverlayVisualMode {
    HIDDEN,
    IDLE_BUBBLE,
    RECORDING_PILL,
    PROCESSING,
    TRANSCRIPT_BOX,
    ERROR,
}

/**
 * Pure bounds-clamping and position persistence math shared across all overlay states.
 */
object OverlayPositionMath {
    data class SafeBounds(
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int,
    ) {
        val width: Int get() = (maxX - minX).coerceAtLeast(0)
        val height: Int get() = (maxY - minY).coerceAtLeast(0)
    }

    fun clamp(x: Int, y: Int, viewWidth: Int, viewHeight: Int, bounds: SafeBounds): Pair<Int, Int> {
        val upperX = (bounds.maxX - viewWidth).coerceAtLeast(bounds.minX)
        val upperY = (bounds.maxY - viewHeight).coerceAtLeast(bounds.minY)
        return x.coerceIn(bounds.minX, upperX) to y.coerceIn(bounds.minY, upperY)
    }

    fun resolvePosition(
        savedX: Int,
        savedY: Int,
        savedXFraction: Float,
        savedYFraction: Float,
        viewWidth: Int,
        viewHeight: Int,
        bounds: SafeBounds,
        defaultX: Int,
        defaultY: Int,
    ): Pair<Int, Int> {
        val travelX = (bounds.width - viewWidth).coerceAtLeast(0)
        val travelY = (bounds.height - viewHeight).coerceAtLeast(0)
        val rawX = when {
            savedX >= 0 -> savedX
            savedXFraction >= 0f -> bounds.minX + (savedXFraction.coerceIn(0f, 1f) * travelX).roundToInt()
            else -> defaultX
        }
        val rawY = when {
            savedY >= 0 -> savedY
            savedYFraction >= 0f -> bounds.minY + (savedYFraction.coerceIn(0f, 1f) * travelY).roundToInt()
            else -> defaultY
        }
        return clamp(rawX, rawY, viewWidth, viewHeight, bounds)
    }

    fun toFractions(x: Int, y: Int, viewWidth: Int, viewHeight: Int, bounds: SafeBounds): Pair<Float, Float> {
        val travelX = (bounds.width - viewWidth).coerceAtLeast(1)
        val travelY = (bounds.height - viewHeight).coerceAtLeast(1)
        val fx = ((x - bounds.minX).toFloat() / travelX.toFloat()).coerceIn(0f, 1f)
        val fy = ((y - bounds.minY).toFloat() / travelY.toFloat()).coerceIn(0f, 1f)
        return fx to fy
    }
}

/**
 * Container that lets child buttons receive short taps while intercepting drags that exceed
 * [touchSlop] anywhere inside the container so the whole floating window moves smoothly.
 * Moving the finger cancels child press states so Cancel / Confirm / Copy / Close never misfire.
 */
private class DraggableInterceptLinearLayout(
    context: Context,
    private val touchSlop: Int,
    private val onDragStart: (rawX: Float, rawY: Float) -> Unit,
    private val onDragMove: (dx: Float, dy: Float) -> Unit,
    private val onDragEnd: () -> Unit,
    private val isDragEnabled: () -> Boolean,
) : LinearLayout(context) {
    private var downRawX = 0f
    private var downRawY = 0f
    private var isDragging = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isDragEnabled()) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                isDragging = false
                onDragStart(ev.rawX, ev.rawY)
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                    isDragging = true
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isDragEnabled()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                isDragging = false
                onDragStart(event.rawX, event.rawY)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    isDragging = true
                }
                if (isDragging) {
                    onDragMove(dx, dy)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    isDragging = false
                    onDragEnd()
                }
                return true
            }
        }
        return false
    }
}

/**
 * Native WindowManager floating overlay (`TYPE_APPLICATION_OVERLAY`).
 *
 * Unified free-position coordinate system shared across IDLE_BUBBLE, RECORDING_PILL,
 * PROCESSING, ERROR, and TRANSCRIPT_BOX — zero edge snapping, clamped strictly within
 * safe system-bar / cutout bounds, and persisted via [PreferencesRepository].
 *
 * All transitions use one restrained easing curve `cubic-bezier(0.22, 1, 0.36, 1)` and
 * automatically respect system reduced-motion settings.
 */
class FloatingOverlayController(
    private val context: Context,
    private val preferences: PreferencesRepository,
    private val onStartRecording: () -> Unit,
    private val onCancelRecording: () -> Unit,
    private val onConfirmRecording: () -> Unit,
    private val onHideBubble: () -> Unit,
    private val onCloseTranscriptBox: () -> Unit,
    private val onSelectModel: (Long) -> Unit = {},
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong()
    private val easeOutCurve = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var lastMenuDismissUptimeMs = 0L
    private val modelMenuController = FloatingModelMenuController(
        context = context,
        windowManager = windowManager,
        preferences = preferences,
        onSelectModel = { modelId ->
            lastMenuDismissUptimeMs = SystemClock.uptimeMillis()
            onSelectModel(modelId)
        },
        onDismissed = {
            lastMenuDismissUptimeMs = SystemClock.uptimeMillis()
        },
    )
    private var availableModels: List<FloatingModelMenuItem> = emptyList()

    private var rootContainer: FrameLayout? = null
    private var bubbleCluster: FrameLayout? = null
    private var capsule: FrameLayout? = null
    private var pillBackground: GradientDrawable? = null
    private var bubbleContent: FrameLayout? = null
    private var recordingRow: LinearLayout? = null
    private var processingView: ProgressBar? = null
    private var closeBadgeWrapper: FrameLayout? = null
    private var transcriptPanel: LinearLayout? = null
    private var transcriptTextView: TextView? = null
    private var waveformView: AudioWaveformView? = null
    private var feedbackBanner: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var morphAnimator: ValueAnimator? = null

    private var mode: OverlayVisualMode = OverlayVisualMode.HIDDEN
    private var isAttached = false

    // Single unified floating position shared across every overlay state
    private var currentX: Int = -1
    private var currentY: Int = -1

    // Drag gesture state reused without allocations during ACTION_MOVE
    private var dragOriginX: Int = 0
    private var dragOriginY: Int = 0
    private var dragSafeBounds: OverlayPositionMath.SafeBounds = OverlayPositionMath.SafeBounds(0, 0, 0, 0)
    private var dragViewWidth: Int = 0
    private var dragViewHeight: Int = 0

    // Padding reserved around the idle bubble inside bubbleCluster so the upper-right close button is never clipped
    private val closeSlotTopPadPx: Int get() = dp(12f)
    private val closeSlotEndPadPx: Int get() = dp(12f)

    val currentMode: OverlayVisualMode get() = mode
    val isVisible: Boolean get() = isAttached && mode != OverlayVisualMode.HIDDEN

    fun updateModelMenuItems(items: List<FloatingModelMenuItem>) = mainHandler.post {
        availableModels = items
    }

    fun showIdle() = mainHandler.post {
        mainHandler.removeCallbacks(errorRecoverRunnable)
        ensureAttached()
        transitionTo(OverlayVisualMode.IDLE_BUBBLE)
    }

    fun showRecording() = mainHandler.post {
        mainHandler.removeCallbacks(errorRecoverRunnable)
        modelMenuController.dismiss(animate = false)
        ensureAttached()
        transitionTo(OverlayVisualMode.RECORDING_PILL)
    }

    fun showProcessing() = mainHandler.post {
        mainHandler.removeCallbacks(errorRecoverRunnable)
        modelMenuController.dismiss(animate = false)
        ensureAttached()
        transitionTo(OverlayVisualMode.PROCESSING)
    }

    fun showTranscriptBox(text: String) = mainHandler.post {
        mainHandler.removeCallbacks(errorRecoverRunnable)
        modelMenuController.dismiss(animate = false)
        ensureAttached()
        transcriptTextView?.text = text
        transitionTo(OverlayVisualMode.TRANSCRIPT_BOX)
    }

    fun showError(message: String) = mainHandler.post {
        modelMenuController.dismiss(animate = false)
        ensureAttached()
        transitionTo(OverlayVisualMode.ERROR)
        showTransientMessage(message)
        mainHandler.removeCallbacks(errorRecoverRunnable)
        mainHandler.postDelayed(errorRecoverRunnable, 2200L)
    }

    fun updateWaveform(snapshot: WaveformSnapshot) = mainHandler.post {
        if (mode == OverlayVisualMode.RECORDING_PILL) {
            waveformView?.updateBars(snapshot.bars, snapshot.normalizedAmplitude)
        }
    }

    fun showTransientMessage(message: String) = mainHandler.post {
        val banner = feedbackBanner ?: return@post
        banner.text = message
        banner.visibility = View.VISIBLE
        if (animationsEnabled()) {
            banner.alpha = 0f
            banner.animate()
                .alpha(1f)
                .setDuration(140L)
                .setInterpolator(easeOutCurve)
                .start()
        } else {
            banner.alpha = 1f
        }
        mainHandler.removeCallbacks(hideBannerRunnable)
        mainHandler.postDelayed(hideBannerRunnable, 2400L)
    }

    fun onConfigurationChanged() = mainHandler.post {
        if (!isAttached) return@post
        modelMenuController.dismiss(animate = false)
        val params = layoutParams ?: return@post
        val root = rootContainer ?: return@post
        val settings = preferences.settings.value
        val bounds = computeSafeBounds()
        val (viewW, viewH) = currentActiveDimensions(dp(settings.bubbleSizeDp), bounds)

        val resolved = OverlayPositionMath.resolvePosition(
            savedX = -1,
            savedY = -1,
            savedXFraction = settings.bubbleXFraction,
            savedYFraction = settings.bubbleYFraction,
            viewWidth = viewW,
            viewHeight = viewH,
            bounds = bounds,
            defaultX = currentX,
            defaultY = currentY,
        )
        currentX = resolved.first
        currentY = resolved.second
        params.x = currentX
        params.y = currentY
        if (mode == OverlayVisualMode.TRANSCRIPT_BOX) {
            val panelWidth = transcriptWidthPx(bounds)
            transcriptPanel?.layoutParams = transcriptPanel?.layoutParams?.apply {
                width = panelWidth
            }
        }
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    fun hide() = mainHandler.post {
        mainHandler.removeCallbacks(hideBannerRunnable)
        mainHandler.removeCallbacks(errorRecoverRunnable)
        modelMenuController.dismiss(animate = false)
        morphAnimator?.cancel()
        morphAnimator = null
        waveformView?.reset()
        rootContainer?.let { view ->
            if (isAttached) {
                runCatching { windowManager.removeView(view) }
            }
        }
        rootContainer = null
        bubbleCluster = null
        capsule = null
        pillBackground = null
        bubbleContent = null
        recordingRow = null
        processingView = null
        closeBadgeWrapper = null
        transcriptPanel = null
        transcriptTextView = null
        waveformView = null
        feedbackBanner = null
        layoutParams = null
        isAttached = false
        mode = OverlayVisualMode.HIDDEN
    }

    private val hideBannerRunnable = Runnable {
        val banner = feedbackBanner ?: return@Runnable
        if (animationsEnabled()) {
            banner.animate()
                .alpha(0f)
                .setDuration(160L)
                .setInterpolator(easeOutCurve)
                .withEndAction { banner.visibility = View.GONE }
                .start()
        } else {
            banner.visibility = View.GONE
        }
    }

    private val errorRecoverRunnable = Runnable {
        if (isAttached && mode == OverlayVisualMode.ERROR) {
            transitionTo(OverlayVisualMode.IDLE_BUBBLE)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureAttached() {
        if (isAttached && rootContainer != null) return

        val settings = preferences.settings.value
        val bubblePx = dp(settings.bubbleSizeDp)
        val bounds = computeSafeBounds()

        // Container holding both the capsule AND the elevated close button without clipping or overlap
        val cluster = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        bubbleCluster = cluster

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = bubblePx / 2f
            setColor(Color.parseColor("#161618"))
            setStroke(dp(1f), Color.parseColor("#34343B"))
        }
        pillBackground = bg

        val capsuleView = FrameLayout(context).apply {
            background = bg
            elevation = dp(6f).toFloat()
            layoutParams = FrameLayout.LayoutParams(bubblePx, bubblePx, Gravity.BOTTOM or Gravity.START).apply {
                topMargin = closeSlotTopPadPx
                marginEnd = closeSlotEndPadPx
            }
        }
        capsule = capsuleView

        // 1) IDLE BUBBLE (microphone glyph)
        val micContainer = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            contentDescription = context.getString(R.string.overlay_cd_mic_bubble)
        }
        val micIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_voxflow_notif)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val iconSize = (bubblePx * 0.48f).roundToInt()
            layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
        }
        micContainer.addView(micIcon)
        bubbleContent = micContainer

        // 2) RECORDING PILL (Cancel, Waveform, Confirm) — entire pill is freely draggable
        val recRow = DraggableInterceptLinearLayout(
            context = context,
            touchSlop = touchSlop,
            onDragStart = { _, _ -> beginDragSession() },
            onDragMove = { dx, dy -> performDragMove(dx, dy) },
            onDragEnd = { finishDragSession() },
            isDragEnabled = { mode == OverlayVisualMode.RECORDING_PILL },
        ).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(4f), 0, dp(4f), 0)
            contentDescription = context.getString(R.string.overlay_cd_drag_recording)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }

        val cancelBtn = ImageButton(context).apply {
            background = null
            setImageResource(R.drawable.ic_overlay_cancel)
            clearColorFilter()
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.overlay_cd_cancel)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
            attachPressScale(this)
            setOnClickListener {
                triggerHaptic(it)
                onCancelRecording()
            }
        }

        val wave = AudioWaveformView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40f), 1f).apply {
                marginStart = dp(2f)
                marginEnd = dp(2f)
            }
        }
        waveformView = wave

        val confirmBtn = ImageButton(context).apply {
            background = null
            setImageResource(R.drawable.ic_overlay_confirm)
            clearColorFilter()
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.overlay_cd_confirm)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
            attachPressScale(this)
            setOnClickListener {
                triggerHaptic(it)
                onConfirmRecording()
            }
        }

        recRow.addView(cancelBtn)
        recRow.addView(wave)
        recRow.addView(confirmBtn)
        recordingRow = recRow

        // 3) PROCESSING INDICATOR
        val spinner = ProgressBar(context).apply {
            isIndeterminate = true
            visibility = View.GONE
            indeterminateTintList = ColorStateList.valueOf(Color.WHITE)
            contentDescription = context.getString(R.string.overlay_cd_processing)
            layoutParams = FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.CENTER)
        }
        processingView = spinner

        capsuleView.addView(micContainer)
        capsuleView.addView(recRow)
        capsuleView.addView(spinner)

        // Elevated close button wrapper positioned cleanly near upper-right rim (never hidden behind bubble)
        val closeTouchWrapper = FrameLayout(context).apply {
            elevation = dp(10f).toFloat()
            isClickable = true
            isFocusable = false
            contentDescription = context.getString(R.string.overlay_cd_hide)
            layoutParams = FrameLayout.LayoutParams(dp(34f), dp(34f), Gravity.TOP or Gravity.END).apply {
                topMargin = 0
                marginEnd = 0
            }
            setOnClickListener {
                triggerHaptic(it)
                onHideBubble()
            }
        }

        val closeCircle = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#2A2A31"))
                setStroke(dp(1.2f), Color.parseColor("#54545E"))
            }
            layoutParams = FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.TOP or Gravity.END)
        }
        val closeGlyph = ImageView(context).apply {
            setImageResource(R.drawable.ic_overlay_close)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(dp(12f), dp(12f), Gravity.CENTER)
        }
        closeCircle.addView(closeGlyph)
        closeTouchWrapper.addView(closeCircle)
        closeBadgeWrapper = closeTouchWrapper

        cluster.addView(capsuleView)
        cluster.addView(closeTouchWrapper)
        closeTouchWrapper.bringToFront()

        // 4) TRANSCRIPT BOX — draggable strictly via dedicated header (text area stays purely selectable/scrollable)
        val panelMaxWidth = transcriptWidthPx(bounds)
        val panelMaxHeight = min((bounds.height * 0.42f).roundToInt(), dp(256f))

        val transcriptBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            elevation = dp(10f).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16f).toFloat()
                setColor(Color.parseColor("#161618"))
                setStroke(dp(1f), Color.parseColor("#34343B"))
            }
            layoutParams = FrameLayout.LayoutParams(panelMaxWidth, FrameLayout.LayoutParams.WRAP_CONTENT)
        }

        val headerDragContainer = DraggableInterceptLinearLayout(
            context = context,
            touchSlop = touchSlop,
            onDragStart = { _, _ -> beginDragSession() },
            onDragMove = { dx, dy -> performDragMove(dx, dy) },
            onDragEnd = { finishDragSession() },
            isDragEnabled = { mode == OverlayVisualMode.TRANSCRIPT_BOX },
        ).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = false
            contentDescription = context.getString(R.string.overlay_cd_drag_transcript)
        }

        // Subtle centered drag handle bar so users immediately recognize the movable header
        val dragHandle = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(2f).toFloat()
                setColor(Color.parseColor("#4D4D57"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(32f), dp(4f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(8f)
            }
        }

        val boxHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), 0, dp(4f), dp(2f))
        }
        val boxTitle = TextView(context).apply {
            text = context.getString(R.string.overlay_transcript_title)
            setTextColor(Color.parseColor("#A4A4AE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val copyBtn = ImageButton(context).apply {
            background = null
            setImageResource(R.drawable.ic_overlay_copy)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.overlay_cd_copy_transcript)
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
            setOnClickListener {
                val text = transcriptTextView?.text?.toString().orEmpty()
                if (text.isNotEmpty()) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("VoxFlow transcript", text))
                    triggerHaptic(it)
                    showTransientMessage(context.getString(R.string.overlay_transcript_copied))
                }
            }
        }
        val closeBoxBtn = ImageButton(context).apply {
            background = null
            setImageResource(R.drawable.ic_overlay_close)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(R.string.overlay_cd_close_transcript)
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
            setOnClickListener {
                triggerHaptic(it)
                onCloseTranscriptBox()
            }
        }
        boxHeaderRow.addView(boxTitle)
        boxHeaderRow.addView(copyBtn)
        boxHeaderRow.addView(closeBoxBtn)

        headerDragContainer.addView(dragHandle)
        headerDragContainer.addView(boxHeaderRow)

        val divider = View(context).apply {
            setBackgroundColor(Color.parseColor("#2A2A31"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f))
        }

        val scrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
                if (bottom - top > panelMaxHeight) {
                    v.layoutParams = v.layoutParams.apply { height = panelMaxHeight }
                }
            }
        }

        val bodyText = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setLineSpacing(0f, 1.35f)
            setPadding(dp(16f), dp(12f), dp(16f), dp(16f))
            setTextIsSelectable(true)
            isFocusable = true
            isFocusableInTouchMode = true
            highlightColor = Color.parseColor("#440A66C2")
        }
        transcriptTextView = bodyText
        scrollView.addView(bodyText)

        transcriptBox.addView(headerDragContainer)
        transcriptBox.addView(divider)
        transcriptBox.addView(scrollView)
        transcriptPanel = transcriptBox

        // Transient feedback pill
        val banner = TextView(context).apply {
            visibility = View.GONE
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            maxWidth = dp(260f)
            elevation = dp(10f).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10f).toFloat()
                setColor(Color.parseColor("#EB161618"))
                setStroke(dp(1f), Color.parseColor("#34343B"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(8f)
            }
        }
        feedbackBanner = banner

        val outerLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            clipChildren = false
            clipToPadding = false
            addView(
                cluster,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                transcriptBox,
                LinearLayout.LayoutParams(
                    panelMaxWidth,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(banner)
        }

        val container = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            addView(outerLayout)
        }

        // Attach free-position drag & tap listener on capsule for IDLE_BUBBLE, PROCESSING, and ERROR
        attachFreeDragAndTapListener(capsuleView)

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val clusterW = bubblePx + closeSlotEndPadPx
        val clusterH = bubblePx + closeSlotTopPadPx
        val defaultX = bounds.maxX - clusterW - dp(12f)
        val defaultY = bounds.minY + (bounds.height * 0.34f).roundToInt()

        val resolved = OverlayPositionMath.resolvePosition(
            savedX = settings.bubbleX,
            savedY = settings.bubbleY,
            savedXFraction = settings.bubbleXFraction,
            savedYFraction = settings.bubbleYFraction,
            viewWidth = clusterW,
            viewHeight = clusterH,
            bounds = bounds,
            defaultX = defaultX,
            defaultY = defaultY,
        )
        currentX = resolved.first
        currentY = resolved.second

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            baseNonFocusableFlags(),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = currentX
            y = currentY
        }

        layoutParams = params
        rootContainer = container
        try {
            windowManager.addView(container, params)
            isAttached = true
        } catch (_: Throwable) {
            isAttached = false
        }
    }

    private fun beginDragSession() {
        val params = layoutParams ?: return
        dragOriginX = params.x
        dragOriginY = params.y
        dragSafeBounds = computeSafeBounds()
        val bubblePx = dp(preferences.settings.value.bubbleSizeDp)
        val dims = currentActiveDimensions(bubblePx, dragSafeBounds)
        dragViewWidth = dims.first
        dragViewHeight = dims.second
    }

    private fun performDragMove(dx: Float, dy: Float) {
        val params = layoutParams ?: return
        val root = rootContainer ?: return
        val bounds = dragSafeBounds
        val maxX = (bounds.maxX - dragViewWidth).coerceAtLeast(bounds.minX)
        val maxY = (bounds.maxY - dragViewHeight).coerceAtLeast(bounds.minY)
        val nextX = (dragOriginX + dx.roundToInt()).coerceIn(bounds.minX, maxX)
        val nextY = (dragOriginY + dy.roundToInt()).coerceIn(bounds.minY, maxY)
        if (nextX == params.x && nextY == params.y) return
        params.x = nextX
        params.y = nextY
        currentX = nextX
        currentY = nextY
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun finishDragSession() {
        val params = layoutParams ?: return
        val clamped = OverlayPositionMath.clamp(
            x = params.x,
            y = params.y,
            viewWidth = dragViewWidth,
            viewHeight = dragViewHeight,
            bounds = dragSafeBounds,
        )
        currentX = clamped.first
        currentY = clamped.second
        params.x = currentX
        params.y = currentY
        val fractions = OverlayPositionMath.toFractions(
            x = currentX,
            y = currentY,
            viewWidth = dragViewWidth,
            viewHeight = dragViewHeight,
            bounds = dragSafeBounds,
        )
        preferences.setBubblePosition(currentX, currentY, fractions.first, fractions.second)
    }

    /**
     * Free-position dragging with zero edge snapping on the capsule itself.
     * Supports tap-to-record, long-press dynamic model switcher menu, and drag-anywhere
     * in IDLE_BUBBLE / PROCESSING / ERROR.
     * (RECORDING_PILL dragging is intercepted by [recordingRow] so taps on Cancel/Confirm stay crisp.)
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachFreeDragAndTapListener(targetCapsule: View) {
        var touchDownX = 0f
        var touchDownY = 0f
        var isDragging = false
        var longPressTriggered = false
        var menuWasOpenOnDown = false

        val longPressRunnable = Runnable {
            if (!isDragging && mode == OverlayVisualMode.IDLE_BUBBLE && isAttached) {
                longPressTriggered = true
                if (animationsEnabled()) {
                    targetCapsule.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(120L)
                        .setInterpolator(easeOutCurve)
                        .start()
                } else {
                    targetCapsule.scaleX = 1f
                    targetCapsule.scaleY = 1f
                }
                if (preferences.settings.value.hapticFeedbackEnabled) {
                    targetCapsule.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                openModelMenuFromBubble()
            }
        }

        targetCapsule.setOnTouchListener { view, event ->
            val canDrag = mode == OverlayVisualMode.IDLE_BUBBLE ||
                mode == OverlayVisualMode.PROCESSING ||
                mode == OverlayVisualMode.ERROR
            if (!canDrag) return@setOnTouchListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchDownX = event.rawX
                    touchDownY = event.rawY
                    isDragging = false
                    longPressTriggered = false
                    menuWasOpenOnDown = modelMenuController.isVisible ||
                        (SystemClock.uptimeMillis() - lastMenuDismissUptimeMs < 220L)
                    if (modelMenuController.isVisible) {
                        modelMenuController.dismiss(animate = true, notifyCallback = true)
                    }
                    beginDragSession()
                    if (mode == OverlayVisualMode.IDLE_BUBBLE) {
                        mainHandler.removeCallbacks(longPressRunnable)
                        if (!menuWasOpenOnDown) {
                            mainHandler.postDelayed(longPressRunnable, longPressTimeoutMs)
                        }
                        if (animationsEnabled()) {
                            view.animate()
                                .scaleX(0.94f)
                                .scaleY(0.94f)
                                .setDuration(90L)
                                .setInterpolator(easeOutCurve)
                                .start()
                        }
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchDownX
                    val dy = event.rawY - touchDownY
                    if (!isDragging && !longPressTriggered && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                    if (isDragging) {
                        performDragMove(dx, dy)
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (animationsEnabled()) {
                        view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(140L)
                            .setInterpolator(easeOutCurve)
                            .start()
                    } else {
                        view.scaleX = 1f
                        view.scaleY = 1f
                    }
                    if (isDragging) {
                        finishDragSession()
                    } else if (
                        !longPressTriggered &&
                        !menuWasOpenOnDown &&
                        event.actionMasked == MotionEvent.ACTION_UP &&
                        mode == OverlayVisualMode.IDLE_BUBBLE
                    ) {
                        triggerHaptic(view)
                        onStartRecording()
                    }
                    isDragging = false
                    longPressTriggered = false
                    menuWasOpenOnDown = false
                    true
                }

                else -> false
            }
        }
    }

    private fun openModelMenuFromBubble() {
        val params = layoutParams ?: return
        val bubblePx = dp(preferences.settings.value.bubbleSizeDp)
        val bounds = computeSafeBounds()
        // Anchor precisely to the circular microphone bubble inside bubbleCluster (below closeSlotTopPadPx)
        val anchorX = params.x
        val anchorY = params.y + closeSlotTopPadPx
        modelMenuController.show(
            items = availableModels,
            anchorX = anchorX,
            anchorY = anchorY,
            anchorWidth = bubblePx,
            anchorHeight = bubblePx,
            bounds = bounds,
        )
    }

    private fun transitionTo(next: OverlayVisualMode) {
        val cap = capsule ?: return
        val bg = pillBackground ?: return
        val params = layoutParams ?: return
        val root = rootContainer ?: return
        val cluster = bubbleCluster ?: return
        val box = transcriptPanel ?: return
        val closeWrap = closeBadgeWrapper ?: return
        val settings = preferences.settings.value
        val bubblePx = dp(settings.bubbleSizeDp)
        val bounds = computeSafeBounds()
        val animate = animationsEnabled()

        // Toggle focusability ONLY when Transcript Box is active so native long-press text selection works
        val desiredFlags = if (next == OverlayVisualMode.TRANSCRIPT_BOX) {
            focusableTranscriptFlags()
        } else {
            baseNonFocusableFlags()
        }
        if (params.flags != desiredFlags) {
            params.flags = desiredFlags
            runCatching { windowManager.updateViewLayout(root, params) }
        }

        if (next == OverlayVisualMode.TRANSCRIPT_BOX) {
            morphAnimator?.cancel()
            waveformView?.reset()
            cluster.visibility = View.GONE
            closeWrap.visibility = View.GONE

            val boxWidth = transcriptWidthPx(bounds)
            val estBoxHeight = min((bounds.height * 0.36f).roundToInt(), dp(220f))
            box.layoutParams = box.layoutParams.apply { width = boxWidth }
            box.visibility = View.VISIBLE

            val clamped = OverlayPositionMath.clamp(
                x = if (currentX >= 0) currentX else params.x,
                y = if (currentY >= 0) currentY else params.y,
                viewWidth = boxWidth,
                viewHeight = estBoxHeight,
                bounds = bounds,
            )
            currentX = clamped.first
            currentY = clamped.second
            params.x = currentX
            params.y = currentY
            runCatching { windowManager.updateViewLayout(root, params) }

            if (animate) {
                box.alpha = 0f
                box.scaleX = 0.96f
                box.scaleY = 0.96f
                box.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(200L)
                    .setInterpolator(easeOutCurve)
                    .start()
            } else {
                box.alpha = 1f
                box.scaleX = 1f
                box.scaleY = 1f
            }
            mode = next
            return
        }

        // Transitioning to IDLE_BUBBLE / RECORDING_PILL / PROCESSING / ERROR
        if (box.visibility == View.VISIBLE) {
            box.animate().cancel()
            box.visibility = View.GONE
        }
        cluster.visibility = View.VISIBLE

        val targetWidth = when (next) {
            OverlayVisualMode.IDLE_BUBBLE -> bubblePx
            OverlayVisualMode.RECORDING_PILL -> dp(228f)
            OverlayVisualMode.PROCESSING -> dp(84f)
            OverlayVisualMode.ERROR -> dp(64f)
            else -> return
        }
        val targetHeight = when (next) {
            OverlayVisualMode.IDLE_BUBBLE -> bubblePx
            OverlayVisualMode.RECORDING_PILL -> dp(54f)
            OverlayVisualMode.PROCESSING -> dp(48f)
            OverlayVisualMode.ERROR -> dp(48f)
            else -> return
        }

        val showIdle = next == OverlayVisualMode.IDLE_BUBBLE
        bubbleContent?.visibility = if (showIdle || next == OverlayVisualMode.ERROR) View.VISIBLE else View.GONE
        recordingRow?.visibility = if (next == OverlayVisualMode.RECORDING_PILL) View.VISIBLE else View.GONE
        processingView?.visibility = if (next == OverlayVisualMode.PROCESSING) View.VISIBLE else View.GONE

        // Smoothly show/hide close button strictly for IDLE_BUBBLE
        if (showIdle) {
            closeWrap.visibility = View.VISIBLE
            closeWrap.bringToFront()
            if (animate) {
                closeWrap.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(150L)
                    .setInterpolator(easeOutCurve)
                    .start()
            } else {
                closeWrap.alpha = 1f
                closeWrap.scaleX = 1f
                closeWrap.scaleY = 1f
            }
        } else {
            closeWrap.animate().cancel()
            if (animate) {
                closeWrap.animate()
                    .alpha(0f)
                    .scaleX(0.85f)
                    .scaleY(0.85f)
                    .setDuration(100L)
                    .setInterpolator(easeOutCurve)
                    .withEndAction {
                        if (mode != OverlayVisualMode.IDLE_BUBBLE) {
                            closeWrap.visibility = View.GONE
                        }
                    }
                    .start()
            } else {
                closeWrap.visibility = View.GONE
            }
        }

        // Remove close-button outer margin when expanded into pill/processing so layout sits flush
        val capLp = cap.layoutParams as FrameLayout.LayoutParams
        capLp.topMargin = if (showIdle) closeSlotTopPadPx else 0
        capLp.marginEnd = if (showIdle) closeSlotEndPadPx else 0
        cap.layoutParams = capLp

        if (next != OverlayVisualMode.RECORDING_PILL) {
            waveformView?.reset()
        }

        val startWidth = cap.layoutParams.width.takeIf { it > 0 } ?: bubblePx
        val startHeight = cap.layoutParams.height.takeIf { it > 0 } ?: bubblePx
        val startX = params.x
        val startY = params.y

        val targetOuterW = if (showIdle) targetWidth + closeSlotEndPadPx else targetWidth
        val targetOuterH = if (showIdle) targetHeight + closeSlotTopPadPx else targetHeight
        val anchorX = if (currentX >= 0) currentX else startX
        val anchorY = if (currentY >= 0) currentY else startY
        val clamped = OverlayPositionMath.clamp(
            x = anchorX,
            y = anchorY,
            viewWidth = targetOuterW,
            viewHeight = targetOuterH,
            bounds = bounds,
        )
        val desiredX = clamped.first
        val desiredY = clamped.second
        currentX = desiredX
        currentY = desiredY

        morphAnimator?.cancel()
        if (!animate) {
            cap.layoutParams = cap.layoutParams.apply {
                width = targetWidth
                height = targetHeight
            }
            bg.cornerRadius = targetHeight / 2f
            params.x = desiredX
            params.y = desiredY
            if (isAttached) {
                runCatching { windowManager.updateViewLayout(root, params) }
            }
            mode = next
            return
        }

        val durationMs = when (settings.animationIntensity) {
            com.example.core.storage.AnimationIntensity.CALM -> 240L
            com.example.core.storage.AnimationIntensity.BALANCED -> 190L
            com.example.core.storage.AnimationIntensity.SNAPPY -> 145L
        }

        morphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = easeOutCurve
            addUpdateListener { anim ->
                val f = (anim.animatedValue as Float).coerceIn(0f, 1f)
                val w = (startWidth + (targetWidth - startWidth) * f).roundToInt().coerceAtLeast(dp(44f))
                val h = (startHeight + (targetHeight - startHeight) * f).roundToInt().coerceAtLeast(dp(44f))
                cap.layoutParams = cap.layoutParams.apply {
                    width = w
                    height = h
                }
                bg.cornerRadius = h / 2f
                params.x = (startX + (desiredX - startX) * f).roundToInt()
                params.y = (startY + (desiredY - startY) * f).roundToInt()
                if (isAttached) {
                    runCatching { windowManager.updateViewLayout(root, params) }
                }
            }
            start()
        }

        mode = next
    }

    private fun currentActiveDimensions(
        bubblePx: Int,
        bounds: OverlayPositionMath.SafeBounds,
    ): Pair<Int, Int> {
        return when (mode) {
            OverlayVisualMode.IDLE_BUBBLE, OverlayVisualMode.HIDDEN ->
                (bubblePx + closeSlotEndPadPx) to (bubblePx + closeSlotTopPadPx)

            OverlayVisualMode.RECORDING_PILL -> {
                val w = capsule?.width?.takeIf { it > 0 } ?: dp(228f)
                val h = capsule?.height?.takeIf { it > 0 } ?: dp(54f)
                w to h
            }

            OverlayVisualMode.PROCESSING -> {
                val w = capsule?.width?.takeIf { it > 0 } ?: dp(84f)
                val h = capsule?.height?.takeIf { it > 0 } ?: dp(48f)
                w to h
            }

            OverlayVisualMode.ERROR -> {
                val w = capsule?.width?.takeIf { it > 0 } ?: dp(64f)
                val h = capsule?.height?.takeIf { it > 0 } ?: dp(48f)
                w to h
            }

            OverlayVisualMode.TRANSCRIPT_BOX -> {
                val w = transcriptPanel?.width?.takeIf { it > 0 } ?: transcriptWidthPx(bounds)
                val h = transcriptPanel?.height?.takeIf { it > 0 } ?: dp(160f)
                w to h
            }
        }
    }

    private fun transcriptWidthPx(bounds: OverlayPositionMath.SafeBounds): Int =
        min((bounds.width - dp(24f)).coerceAtLeast(dp(200f)), dp(312f))

    private fun computeSafeBounds(): OverlayPositionMath.SafeBounds {
        val pad = dp(8f)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val raw = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            OverlayPositionMath.SafeBounds(
                minX = raw.left + insets.left + pad,
                minY = raw.top + insets.top + pad,
                maxX = (raw.right - insets.right - pad).coerceAtLeast(raw.left + insets.left + pad + 1),
                maxY = (raw.bottom - insets.bottom - pad).coerceAtLeast(raw.top + insets.top + pad + 1),
            )
        } else {
            val dm = context.resources.displayMetrics
            OverlayPositionMath.SafeBounds(
                minX = pad,
                minY = dp(24f),
                maxX = (dm.widthPixels - pad).coerceAtLeast(pad + 1),
                maxY = (dm.heightPixels - dp(24f)).coerceAtLeast(dp(24f) + 1),
            )
        }
    }

    private fun animationsEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

    private fun baseNonFocusableFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun focusableTranscriptFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    @SuppressLint("ClickableViewAccessibility")
    private fun attachPressScale(button: View) {
        button.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> if (animationsEnabled()) {
                    v.animate()
                        .scaleX(0.88f)
                        .scaleY(0.88f)
                        .setDuration(75L)
                        .setInterpolator(easeOutCurve)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (animationsEnabled()) {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(140L)
                        .setInterpolator(easeOutCurve)
                        .start()
                } else {
                    v.scaleX = 1f
                    v.scaleY = 1f
                }
            }
            false // Never consume — let click listener and parent drag interceptor run normally
        }
    }

    private fun triggerHaptic(view: View) {
        if (preferences.settings.value.hapticFeedbackEnabled) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics).roundToInt()
}
