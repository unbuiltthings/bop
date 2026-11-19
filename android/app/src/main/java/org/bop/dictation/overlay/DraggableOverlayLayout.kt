package org.bop.dictation.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

@SuppressLint("ViewConstructor")
class DraggableOverlayLayout(
    context: Context,
    private val windowManager: WindowManager,
    private val layoutParams: WindowManager.LayoutParams,
    private val onClick: () -> Unit,
    private val onPositionChanged: (Int, Int) -> Unit
) : FrameLayout(context) {

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isDragging = false
    private var positionedOnce = false
    private var snappedRight = true
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val density = resources.displayMetrics.density
    private val edgeMargin = (16 * density).toInt()
    private val bottomMargin = (72 * density).toInt()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        if (!positionedOnce) {
            val noSavedPosition = layoutParams.x < 0 || layoutParams.y < 0
            if (noSavedPosition) {
                // Thumb-friendly default: right edge, a little below the middle.
                layoutParams.x = maxX()
                layoutParams.y = (screenHeight() * 0.68f).toInt().coerceIn(minY(), maxY())
                snappedRight = true
            } else {
                layoutParams.x = layoutParams.x.coerceIn(0, maxX())
                layoutParams.y = layoutParams.y.coerceIn(minY(), maxY())
                snappedRight = layoutParams.x + width / 2 >= screenWidth() / 2
            }
            positionedOnce = true
        } else {
            // Keep the anchored edge stable when the pill's measured size changes.
            layoutParams.x = if (snappedRight) maxX() else edgeMargin.coerceIn(0, maxX())
            layoutParams.y = layoutParams.y.coerceIn(minY(), maxY())
        }

        applyPosition()
    }

    private fun applyPosition() {
        try {
            windowManager.updateViewLayout(this, layoutParams)
        } catch (_: Exception) {
        }
    }

    private fun screenWidth(): Int = resources.displayMetrics.widthPixels
    private fun screenHeight(): Int = resources.displayMetrics.heightPixels

    private fun maxX(): Int = (screenWidth() - width - edgeMargin).coerceAtLeast(0)
    private fun maxY(): Int = (screenHeight() - height - bottomMargin).coerceAtLeast(0)
    private fun minY(): Int = (24 * density).toInt()

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                initialX = layoutParams.x
                initialY = layoutParams.y
                initialTouchX = event.rawX
                initialTouchY = event.rawY
                isDragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.rawX - initialTouchX)
                val dy = abs(event.rawY - initialTouchY)
                if (!isDragging && (dx > touchSlop || dy > touchSlop)) {
                    isDragging = true
                    return true // Intercept from ComposeView so drag works smoothly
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
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - initialTouchX).toInt()
                val dy = (event.rawY - initialTouchY).toInt()
                layoutParams.x = (initialX + dx).coerceIn(0, maxX())
                layoutParams.y = (initialY + dy).coerceIn(minY(), maxY())
                applyPosition()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!isDragging) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                } else {
                    snapToNearestEdge()
                }
                isDragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (isDragging) snapToNearestEdge()
                isDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun snapToNearestEdge() {
        val targetX = if (layoutParams.x + width / 2 < screenWidth() / 2) {
            edgeMargin
        } else {
            maxX()
        }.coerceIn(0, maxX())
        snappedRight = targetX > edgeMargin
        val targetY = layoutParams.y.coerceIn(minY(), maxY())

        ValueAnimator.ofInt(layoutParams.x, targetX).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                layoutParams.x = it.animatedValue as Int
                layoutParams.y = targetY
                applyPosition()
            }
            doOnEnd { onPositionChanged(layoutParams.x, layoutParams.y) }
            start()
        }
    }

    private inline fun ValueAnimator.doOnEnd(crossinline action: () -> Unit) {
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                action()
            }
        })
    }
}
