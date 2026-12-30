package app.offercheck.practice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Which of the two practice apps this is. Decided from the package name, the same way Offer Check does it. */
object Brand {
    const val LYFT_APP = "app.offercheck.practice.lyft"
    const val UBER_APP = "app.offercheck.practice.uber"
    const val SERVICE_CLASS = "app.offercheck.practice.PopupService"

    fun isUber(ctx: Context): Boolean = ctx.packageName.contains("uber")
    fun name(ctx: Context): String = if (isUber(ctx)) "Practice Uber" else "Practice Lyft"
    fun otherApp(ctx: Context): String = if (isUber(ctx)) LYFT_APP else UBER_APP
    fun otherName(ctx: Context): String = if (isUber(ctx)) "Practice Lyft" else "Practice Uber"
}

/** Small helpers shared by the screens. Every screen is built in code, with no layout files. */
object Kit {
    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun dpf(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    fun text(ctx: Context, value: String, sp: Float, colour: Int, bold: Boolean = false): TextView {
        val t = TextView(ctx)
        t.text = value
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(colour)
        t.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        t.includeFontPadding = false
        return t
    }

    fun rounded(ctx: Context, colour: Int, radiusDp: Float): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(colour)
        d.cornerRadius = dpf(ctx, radiusDp)
        return d
    }

    /** A full-width row in a column, with a gap above it. */
    fun row(ctx: Context, topDp: Int, height: Int = WRAP): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(MATCH, height)
        lp.topMargin = dp(ctx, topDp)
        return lp
    }

    /** A wrap-content item in a column, with a gap above it. */
    fun item(ctx: Context, topDp: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(WRAP, WRAP)
        lp.topMargin = dp(ctx, topDp)
        return lp
    }

    /**
     * "shown at 43.2": the moment a practice offer was put on screen, on the
     * same clock and in the same form as Offer Check's own log, so the two can
     * be compared to see how long the rating box took.
     */
    fun stamp(): String {
        val t = SystemClock.uptimeMillis() % 100000
        return "shown at ${t / 1000}.${(t % 1000) / 100}"
    }
}

/** A drawn X for closing. It is a drawing, not a letter, so a picture reader cannot take it for text. */
class CrossView(ctx: Context, colour: Int, private val disc: Int) : View(ctx) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colour
        style = Paint.Style.STROKE
        strokeWidth = Kit.dpf(ctx, 2.5f)
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = disc }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawCircle(w / 2, h / 2, minOf(w, h) / 2, fill)
        val a = minOf(w, h) * 0.32f
        canvas.drawLine(w / 2 - a / 2, h / 2 - a / 2, w / 2 + a / 2, h / 2 + a / 2, line)
        canvas.drawLine(w / 2 + a / 2, h / 2 - a / 2, w / 2 - a / 2, h / 2 + a / 2, line)
    }
}

/** Lyft's thin countdown line under the pay. Redrawn, never re-laid-out, so it costs nothing. */
class BarView(ctx: Context, private val track: Int, private val bar: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    /** 1 = full time left, 0 = time is up. */
    var left: Float = 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        paint.color = track
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(box, r, r, paint)
        paint.color = bar
        box.set(0f, 0f, width * left, height.toFloat())
        canvas.drawRoundRect(box, r, r, paint)
    }
}

/**
 * Uber's wide button. A second, differently shaded block covers the part of
 * the time that is left; its right edge slides from the right end to the left
 * and crosses the word on the button, exactly the thing that makes the word
 * hard to read from a picture on the real app.
 */
class CountdownButton(
    ctx: Context,
    private val label: String,
    private val spent: Int,
    private val remaining: Int,
    textColour: Int,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColour
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f, ctx.resources.displayMetrics)
    }
    private val shape = Path()
    private val box = RectF()
    private val radius = Kit.dpf(ctx, 8f)

    /** 1 = full time left, 0 = time is up. */
    var left: Float = 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        box.set(0f, 0f, w.toFloat(), h.toFloat())
        shape.reset()
        shape.addRoundRect(box, radius, radius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipPath(shape)
        paint.color = spent
        canvas.drawRect(box, paint)
        paint.color = remaining
        canvas.drawRect(0f, 0f, width * left, height.toFloat(), paint)
        canvas.restore()
        val y = height / 2f - (words.descent() + words.ascent()) / 2f
        canvas.drawText(label, width / 2f, y, words)
    }
}

/** The small square with a folded-map drawing that sits left of Uber's Match button. A drawing only, no text. */
class MapSquare(ctx: Context, private val back: Int, ink: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        style = Paint.Style.STROKE
        strokeWidth = Kit.dpf(ctx, 2f)
        strokeJoin = Paint.Join.ROUND
    }
    private val box = RectF()
    private val radius = Kit.dpf(ctx, 8f)
    private val fold = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.color = back
        box.set(0f, 0f, w, h)
        canvas.drawRoundRect(box, radius, radius, paint)
        // A map folded in three.
        val l = w * 0.28f
        val r = w * 0.72f
        val t = h * 0.32f
        val b = h * 0.68f
        val step = (r - l) / 3f
        val tilt = h * 0.06f
        fold.reset()
        fold.moveTo(l, t + tilt)
        fold.lineTo(l + step, t - tilt)
        fold.lineTo(l + 2 * step, t + tilt)
        fold.lineTo(r, t - tilt)
        fold.lineTo(r, b - tilt)
        fold.lineTo(l + 2 * step, b + tilt)
        fold.lineTo(l + step, b - tilt)
        fold.lineTo(l, b + tilt)
        fold.close()
        canvas.drawPath(fold, line)
        canvas.drawLine(l + step, t - tilt, l + step, b - tilt, line)
        canvas.drawLine(l + 2 * step, t + tilt, l + 2 * step, b + tilt, line)
    }
}
