package com.example.service.floating

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.R
import com.example.core.storage.AnimationIntensity
import com.example.core.storage.PreferencesRepository
import kotlin.math.roundToInt

/**
 * Lightweight immutable item displayed inside the floating bubble's press-and-hold model menu.
 */
data class FloatingModelMenuItem(
    val id: Long,
    val label: String,
    val isActive: Boolean,
)

/**
 * Pure anchor-placement math for the compact popup menu so it always blooms
 * right beside the collapsed bubble without clipping off-screen or behind system bars.
 */
object OverlayModelMenuMath {
    data class Placement(
        val x: Int,
        val y: Int,
        val openAbove: Boolean,
        val alignEnd: Boolean,
    )

    fun computePlacement(
        anchorX: Int,
        anchorY: Int,
        anchorWidth: Int,
        anchorHeight: Int,
        menuWidth: Int,
        menuHeight: Int,
        gapPx: Int,
        bounds: OverlayPositionMath.SafeBounds,
    ): Placement {
        val spaceBelow = bounds.maxY - (anchorY + anchorHeight + gapPx)
        val spaceAbove = (anchorY - gapPx) - bounds.minY
        val openAbove = spaceBelow < menuHeight && spaceAbove >= spaceBelow

        val rawY = if (openAbove) {
            anchorY - gapPx - menuHeight
        } else {
            anchorY + anchorHeight + gapPx
        }

        val alignEnd = (anchorX + menuWidth > bounds.maxX) ||
            (anchorX + anchorWidth / 2 > bounds.minX + bounds.width / 2)

        val rawX = if (alignEnd) {
            anchorX + anchorWidth - menuWidth
        } else {
            anchorX
        }

        val clamped = OverlayPositionMath.clamp(rawX, rawY, menuWidth, menuHeight, bounds)
        return Placement(
            x = clamped.first,
            y = clamped.second,
            openAbove = openAbove,
            alignEnd = alignEnd,
        )
    }
}

/**
 * Dedicated lightweight WindowManager popup menu anchored to the collapsed floating bubble.
 *
 * Uses a separate non-focusable `FLAG_WATCH_OUTSIDE_TOUCH` overlay window so:
 * - The microphone bubble never shifts or jumps when the menu opens/closes.
 * - Tapping anywhere outside closes the menu smoothly without stealing keyboard focus.
 * - Selection immediately dismisses the menu back into the bubble and notifies [onSelectModel].
 */
class FloatingModelMenuController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val preferences: PreferencesRepository,
    private val onSelectModel: (Long) -> Unit,
    private val onDismissed: () -> Unit,
) {
    private val easeOutCurve = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var hostView: FrameLayout? = null
    private var menuCard: LinearLayout? = null
    private var isShowing = false
    private var isDismissing = false

    val isVisible: Boolean get() = isShowing && hostView != null

    @SuppressLint("ClickableViewAccessibility")
    fun show(
        items: List<FloatingModelMenuItem>,
        anchorX: Int,
        anchorY: Int,
        anchorWidth: Int,
        anchorHeight: Int,
        bounds: OverlayPositionMath.SafeBounds,
    ) {
        dismiss(animate = false, notifyCallback = false)

        val cardMinWidth = dp(148f)
        val cardMaxWidth = dp(224f).coerceAtMost((bounds.width - dp(24f)).coerceAtLeast(cardMinWidth))
        val maxListHeight = dp(232f)

        val outer = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    dismiss(animate = true, notifyCallback = true)
                    true
                } else {
                    false
                }
            }
        }

        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16f).toFloat()
            setColor(Color.parseColor("#F5161618"))
            setStroke(dp(1f), Color.parseColor("#383842"))
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            elevation = dp(12f).toFloat()
            minimumWidth = cardMinWidth
            contentDescription = context.getString(R.string.overlay_cd_model_menu)
            setPadding(dp(6f), dp(8f), dp(6f), dp(6f))
        }

        // Quiet micro-header
        val header = TextView(context).apply {
            text = context.getString(R.string.overlay_model_menu_title)
            setTextColor(Color.parseColor("#8C8C96"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.08f
            setPadding(dp(10f), dp(2f), dp(10f), dp(6f))
        }
        card.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        val divider = View(context).apply {
            setBackgroundColor(Color.parseColor("#26262D"))
        }
        card.addView(
            divider,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f)).apply {
                marginStart = dp(8f)
                marginEnd = dp(8f)
                bottomMargin = dp(4f)
            },
        )

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        if (items.isEmpty()) {
            val emptyView = TextView(context).apply {
                text = context.getString(R.string.overlay_model_menu_empty)
                setTextColor(Color.parseColor("#9A9AA4"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(10f), dp(12f), dp(10f), dp(12f))
            }
            listContainer.addView(emptyView)
        } else {
            items.forEachIndexed { index, item ->
                val row = buildMenuRow(item, index == items.lastIndex)
                listContainer.addView(
                    row,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        if (index < items.lastIndex) bottomMargin = dp(2f)
                    },
                )
            }
        }

        val scrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(
                listContainer,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        // Pre-measure cleanly so popup dimensions and placement are exact on frame 0
        listContainer.measure(
            MeasureSpec.makeMeasureSpec(cardMaxWidth - dp(12f), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val desiredListHeight = listContainer.measuredHeight.coerceAtMost(maxListHeight)
        card.addView(
            scrollView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                desiredListHeight,
            ),
        )

        card.measure(
            MeasureSpec.makeMeasureSpec(cardMaxWidth, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val menuW = card.measuredWidth.coerceIn(cardMinWidth, cardMaxWidth)
        val menuH = card.measuredHeight.coerceAtLeast(dp(64f))

        // Add slight outer shadow pad so elevation never gets clipped by WindowManager surface
        val shadowPad = dp(8f)
        outer.addView(
            card,
            FrameLayout.LayoutParams(menuW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(shadowPad, shadowPad, shadowPad, shadowPad)
            },
        )

        val placement = OverlayModelMenuMath.computePlacement(
            anchorX = anchorX,
            anchorY = anchorY,
            anchorWidth = anchorWidth,
            anchorHeight = anchorHeight,
            menuWidth = menuW,
            menuHeight = menuH,
            gapPx = dp(8f),
            bounds = bounds,
        )

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (placement.x - shadowPad).coerceAtLeast(0)
            y = (placement.y - shadowPad).coerceAtLeast(0)
        }

        hostView = outer
        menuCard = card
        isDismissing = false

        val added = runCatching {
            windowManager.addView(outer, params)
            true
        }.getOrDefault(false)

        if (!added) {
            hostView = null
            menuCard = null
            isShowing = false
            return
        }

        isShowing = true

        card.pivotX = if (placement.alignEnd) menuW.toFloat() else 0f
        card.pivotY = if (placement.openAbove) menuH.toFloat() else 0f

        if (ValueAnimator.areAnimatorsEnabled()) {
            val offsetY = if (placement.openAbove) dp(8f).toFloat() else -dp(8f).toFloat()
            card.alpha = 0f
            card.scaleX = 0.88f
            card.scaleY = 0.88f
            card.translationY = offsetY
            card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(enterDurationMs())
                .setInterpolator(easeOutCurve)
                .start()
        } else {
            card.alpha = 1f
            card.scaleX = 1f
            card.scaleY = 1f
            card.translationY = 0f
        }
    }

    fun dismiss(animate: Boolean = true, notifyCallback: Boolean = false) {
        val outer = hostView ?: return
        val card = menuCard
        if (isDismissing && animate) return

        if (!animate || card == null || !ValueAnimator.areAnimatorsEnabled()) {
            card?.animate()?.cancel()
            removeWindow(outer)
            if (notifyCallback) onDismissed()
            return
        }

        isDismissing = true
        val offsetY = if (card.pivotY > 0f) dp(6f).toFloat() else -dp(6f).toFloat()
        card.animate().cancel()
        card.animate()
            .alpha(0f)
            .scaleX(0.90f)
            .scaleY(0.90f)
            .translationY(offsetY)
            .setDuration(exitDurationMs())
            .setInterpolator(easeOutCurve)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (hostView === outer) {
                        removeWindow(outer)
                        if (notifyCallback) onDismissed()
                    }
                }

                override fun onAnimationCancel(animation: Animator) {
                    if (hostView === outer) {
                        removeWindow(outer)
                    }
                }
            })
            .start()
    }

    private fun removeWindow(view: FrameLayout) {
        isShowing = false
        isDismissing = false
        hostView = null
        menuCard = null
        runCatching { windowManager.removeView(view) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildMenuRow(item: FloatingModelMenuItem, isLast: Boolean): LinearLayout {
        val normalBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(11f).toFloat()
            setColor(if (item.isActive) Color.parseColor("#2A2A33") else Color.TRANSPARENT)
        }
        val pressedBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(11f).toFloat()
            setColor(Color.parseColor("#383844"))
        }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48f)
            background = normalBg
            isClickable = true
            isFocusable = false
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            contentDescription = if (item.isActive) "${item.label}, active" else item.label
        }

        val labelView = TextView(context).apply {
            text = item.label
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(if (item.isActive) Color.WHITE else Color.parseColor("#D4D4DC"))
            typeface = Typeface.create(
                if (item.isActive) "sans-serif-medium" else "sans-serif",
                Typeface.NORMAL,
            )
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10f)
            }
        }
        row.addView(labelView)

        val checkIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_overlay_check)
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = if (item.isActive) View.VISIBLE else View.INVISIBLE
            layoutParams = LinearLayout.LayoutParams(dp(16f), dp(16f))
        }
        row.addView(checkIcon)

        row.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.background = pressedBg
                    if (ValueAnimator.areAnimatorsEnabled()) {
                        v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(65L).setInterpolator(easeOutCurve).start()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.background = normalBg
                    if (ValueAnimator.areAnimatorsEnabled()) {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(110L).setInterpolator(easeOutCurve).start()
                    } else {
                        v.scaleX = 1f
                        v.scaleY = 1f
                    }
                }
            }
            false
        }

        row.setOnClickListener { view ->
            if (preferences.settings.value.hapticFeedbackEnabled) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            dismiss(animate = true, notifyCallback = false)
            onSelectModel(item.id)
        }

        return row
    }

    private fun enterDurationMs(): Long = when (preferences.settings.value.animationIntensity) {
        AnimationIntensity.CALM -> 210L
        AnimationIntensity.BALANCED -> 165L
        AnimationIntensity.SNAPPY -> 125L
    }

    private fun exitDurationMs(): Long = when (preferences.settings.value.animationIntensity) {
        AnimationIntensity.CALM -> 160L
        AnimationIntensity.BALANCED -> 125L
        AnimationIntensity.SNAPPY -> 95L
    }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics).roundToInt()
}
