package app.offercheck

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/**
 * A short message this app draws itself, near the bottom of the screen.
 * Android can hide ordinary pop-up messages from an app that is not in
 * front, so the floating button could look as if it did nothing.
 */
class Notice(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private val remove = Runnable { hide() }

    fun show(message: String, forMs: Long = 3000) {
        hide()
        val v = TextView(ctx)
        v.text = message
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        v.setTextColor(Color.WHITE)
        v.gravity = Gravity.CENTER
        val pad = Ui.dp(ctx, 14)
        v.setPadding(pad, pad, pad, pad)
        val bg = GradientDrawable()
        bg.cornerRadius = Ui.dpf(ctx, 14f)
        bg.setColor(Color.parseColor("#F217181C"))
        bg.setStroke(Ui.dp(ctx, 1), Color.parseColor("#8A8F99"))
        v.background = bg

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        )
        p.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        p.y = Ui.dp(ctx, 140)
        try {
            wm.addView(v, p)
            view = v
            handler.postDelayed(remove, forMs)
        } catch (e: Exception) {
            view = null
        }
    }

    fun hide() {
        handler.removeCallbacks(remove)
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }
}
