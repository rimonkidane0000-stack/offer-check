package app.offercheck

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/**
 * The small round button that floats on screen. Drag it anywhere; tap it to
 * check whatever Lyft or Uber is showing right now, for example a reservation.
 */
class Bubble(private val ctx: Context, private val onTap: () -> Unit) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: View? = null

    val visible: Boolean get() = view != null

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (view != null) return
        val size = Ui.dp(ctx, 56)
        val v = TextView(ctx)
        v.text = "$"
        v.gravity = Gravity.CENTER
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        v.typeface = Typeface.DEFAULT_BOLD
        v.setTextColor(Color.WHITE)
        v.contentDescription = "Check what is on screen"
        val bg = GradientDrawable()
        bg.shape = GradientDrawable.OVAL
        bg.setColor(IDLE)
        bg.setStroke(Ui.dp(ctx, 2), Color.WHITE)
        v.background = bg

        val p = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        p.gravity = Gravity.TOP or Gravity.START
        val saved = Hub.extras
        p.x = if (saved.bubbleX >= 0) saved.bubbleX else Ui.dp(ctx, 12)
        p.y = if (saved.bubbleY >= 0) saved.bubbleY else Ui.dp(ctx, 360)

        val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = p.x
                    startY = p.y
                    dragged = false
                    bg.setColor(PRESSED)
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
                    v.postDelayed({ bg.setColor(IDLE) }, 250)
                    if (dragged) {
                        val now = Hub.extras.copy(bubbleX = p.x, bubbleY = p.y)
                        Hub.extras = now
                        Prefs.saveExtras(ctx, now)
                    } else {
                        onTap()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    bg.setColor(IDLE)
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

    private companion object {
        val IDLE: Int = Color.parseColor("#2F6FED")
        val PRESSED: Int = Color.parseColor("#9DBBFF")
    }
}
