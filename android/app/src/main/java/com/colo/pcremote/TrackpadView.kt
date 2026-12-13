package com.colo.pcremote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * One finger drag  -> move mouse
 * One finger tap   -> left click
 * Two finger tap   -> right click
 * Two finger drag  -> scroll
 */
@SuppressLint("ViewConstructor")
class TrackpadView(context: Context, private val conn: Connection) : View(context) {

    companion object {
        const val SENSITIVITY = 1.0f     // base PC pixels per phone pixel
        const val ACCELERATION = 0.08f   // extra gain per phone pixel of speed per event
        const val MAX_EXTRA_GAIN = 2.0f
        const val SCROLL_STEP_PX = 40f   // finger travel per scroll "click"
        const val TAP_MAX_MS = 250L
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var lastX = 0f
    private var lastY = 0f
    private var resetPosition = false
    private var downTime = 0L
    private var maxPointers = 0
    private var travel = 0f
    private var remX = 0f
    private var remY = 0f
    private var scrollAcc = 0f

    init {
        setBackgroundColor(Color.rgb(28, 28, 32))
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downTime = ev.eventTime
                maxPointers = 1
                travel = 0f
                scrollAcc = 0f
                lastX = ev.x
                lastY = ev.y
                resetPosition = false
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                maxPointers = maxOf(maxPointers, ev.pointerCount)
                resetPosition = true // finger count changed: avoid a jump
            }
            MotionEvent.ACTION_MOVE -> {
                var cx = 0f
                var cy = 0f
                for (i in 0 until ev.pointerCount) { cx += ev.getX(i); cy += ev.getY(i) }
                cx /= ev.pointerCount
                cy /= ev.pointerCount
                if (resetPosition) {
                    lastX = cx; lastY = cy; resetPosition = false
                    return true
                }
                val dx = cx - lastX
                val dy = cy - lastY
                lastX = cx
                lastY = cy
                travel += hypot(dx, dy)
                if (travel < touchSlop) return true

                if (ev.pointerCount == 1) moveMouse(dx, dy) else scroll(dy)
            }
            MotionEvent.ACTION_UP -> {
                val isTap = travel < touchSlop && ev.eventTime - downTime < TAP_MAX_MS
                if (isTap) {
                    conn.send(if (maxPointers >= 2) "C right" else "C left")
                    performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                }
            }
        }
        return true
    }

    private fun moveMouse(dx: Float, dy: Float) {
        val speed = hypot(dx, dy)
        val gain = SENSITIVITY * (1f + min(speed * ACCELERATION, MAX_EXTRA_GAIN))
        remX += dx * gain
        remY += dy * gain
        val ix = remX.toInt()
        val iy = remY.toInt()
        remX -= ix
        remY -= iy
        if (ix != 0 || iy != 0) conn.send("M $ix $iy")
    }

    private fun scroll(dy: Float) {
        // "Natural" scrolling: content follows the fingers.
        scrollAcc += dy
        while (abs(scrollAcc) >= SCROLL_STEP_PX) {
            val step = if (scrollAcc > 0) 1 else -1
            conn.send("S $step")
            scrollAcc -= step * SCROLL_STEP_PX
        }
    }
}
