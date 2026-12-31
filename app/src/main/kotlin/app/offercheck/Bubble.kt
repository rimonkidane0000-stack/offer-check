package app.offercheck

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs

/**
 * The small round button that floats on screen. Drag it anywhere; tap it to
 * check whatever Lyft or Uber is showing right now, for example a reservation.
 *
 * White with a black "$" and a black ring, so it stands out on a map by day
 * and by night. It turns light blue while a finger is on it or dragging it.
 */
class Bubble(private val ctx: Context, private val onTap: () -> Unit) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: View? = null

    val visible: Boolean get() = view != null

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (view != null) return
        // The window is a little bigger than the button, to leave room for its shadow.
        val pad = Ui.dp(ctx, SHADOW_DP)
        val circle = Ui.dp(ctx, SIZE_DP)
        val size = circle + 2 * pad
        val v = Face(ctx, circle.toFloat())
        v.contentDescription = "Check what is on screen"

        val p = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        p.gravity = Gravity.TOP or Gravity.START
        // The saved spot is where the button itself sits, as it always was.
        val saved = Hub.extras
        p.x = ((if (saved.bubbleX >= 0) saved.bubbleX else Ui.dp(ctx, 12)) - pad).coerceAtLeast(0)
        p.y = ((if (saved.bubbleY >= 0) saved.bubbleY else Ui.dp(ctx, 360)) - pad).coerceAtLeast(0)

        val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        val backToWhite = Runnable { v.setHeld(false) }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = p.x
                    startY = p.y
                    dragged = false
                    v.removeCallbacks(backToWhite)
                    v.setHeld(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (dragged || abs(dx) > slop || abs(dy) > slop) {
                        dragged = true
                        p.x = (startX + dx).toInt().coerceAtLeast(0)
                        p.y = (startY + dy).toInt().coerceAtLeast(0)
                        runCatching { wm.updateViewLayout(v, p) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragged) {
                        v.setHeld(false)
                        val now = Hub.extras.copy(bubbleX = p.x + pad, bubbleY = p.y + pad)
                        Hub.extras = now
                        Prefs.saveExtras(ctx, now)
                    } else {
                        // A quick tap would be over before the blue could be seen, so it stays a moment.
                        v.postDelayed(backToWhite, TAP_FLASH_MS)
                        onTap()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.setHeld(false)
                    true
                }
                else -> false
            }
        }

        try {
            wm.addView(v, p)
            view = v
        } catch (e: Exception) {
            view = null
        }
    }

    fun hide() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }

    /** The button as it is drawn: a soft shadow, the filled circle, the black ring and the "$". */
    private class Face(ctx: Context, private val circle: Float) : View(ctx) {
        private var held = false
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.BLACK
            strokeWidth = Ui.dpf(ctx, RING_DP)
        }
        private val sign = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            // Sized with the button, not with the phone's font setting, so it always fits the circle.
            textSize = circle * 0.48f
        }
        private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
        private var shadowFor = 0

        fun setHeld(now: Boolean) {
            if (held == now) return
            held = now
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = circle / 2f

            // The shadow: black fading to nothing just outside the circle, a touch lower than the button.
            val reach = width / 2f
            if (shadowFor != width && reach > 0f) {
                val inner = (r * 0.92f / reach).coerceIn(0f, 0.98f)
                shadow.shader = RadialGradient(
                    cx,
                    cy + Ui.dpf(context, 1.5f),
                    reach,
                    intArrayOf(Color.argb(120, 0, 0, 0), Color.argb(120, 0, 0, 0), Color.TRANSPARENT),
                    floatArrayOf(0f, inner, 1f),
                    Shader.TileMode.CLAMP,
                )
                shadowFor = width
            }
            if (shadow.shader != null) canvas.drawCircle(cx, cy + Ui.dpf(context, 1.5f), reach, shadow)

            fill.color = if (held) HELD else RESTING
            canvas.drawCircle(cx, cy, r, fill)
            canvas.drawCircle(cx, cy, r - ring.strokeWidth / 2f, ring)
            canvas.drawText("$", cx, cy - (sign.ascent() + sign.descent()) / 2f, sign)
        }
    }

    private companion object {
        const val SIZE_DP = 56
        const val SHADOW_DP = 6
        const val RING_DP = 3f
        const val TAP_FLASH_MS = 180L
        val RESTING: Int = Color.WHITE
        val HELD: Int = Color.parseColor("#9DBBFF")
    }
}
