package app.offercheck

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import offercheck.core.Level
import kotlin.math.max
import kotlin.math.min

/**
 * The app's own switch, drawn to match the rest of the screen: a white track
 * with a black knob when on, a dark track with a grey knob when off. The big
 * one (the "Checking offers" switch) is green when on.
 */
class Toggle(ctx: Context, private val big: Boolean) : View(ctx) {

    var isOn: Boolean = false
        private set

    /** Told the new state after the driver flips the switch. */
    var onChange: ((Boolean) -> Unit)? = null

    /** When set, a tap calls this and the switch does not flip by itself. */
    var onTap: (() -> Unit)? = null

    private var pos = 0f
    private var mover: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    private val trackW = Ui.dpf(ctx, if (big) 68f else 56f)
    private val trackH = Ui.dpf(ctx, if (big) 44f else 32f)
    private val knob = Ui.dpf(ctx, if (big) 36f else 26f)
    private val inset = Ui.dpf(ctx, if (big) 4f else 3f)

    private val onTrack = if (big) Ui.GREEN else Color.WHITE
    private val onKnob = if (big) Color.WHITE else Color.BLACK
    private val offTrack = Ui.LINE
    private val offKnob = Ui.LABEL

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { flip() }
    }

    fun flip() {
        val tap = onTap
        if (tap != null) {
            tap()
            return
        }
        set(!isOn, animate = true)
        onChange?.invoke(isOn)
    }

    /** Puts the switch in a state without telling [onChange]. */
    fun set(on: Boolean, animate: Boolean = false) {
        isOn = on
        val target = if (on) 1f else 0f
        mover?.cancel()
        mover = null
        if (!animate || !isAttachedToWindow || pos == target) {
            pos = target
            invalidate()
            return
        }
        // Android shortens or skips this by itself when animations are switched off.
        val a = ValueAnimator.ofFloat(pos, target)
        a.duration = 150
        a.addUpdateListener {
            pos = it.animatedValue as Float
            invalidate()
        }
        mover = a
        a.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Never smaller than a 44dp target, whatever the track's own height.
        setMeasuredDimension((trackW + 0.5f).toInt(), max(trackH, Ui.dpf(context, 44f)).toInt())
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        mover?.cancel()
        mover = null
        pos = if (isOn) 1f else 0f
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val top = (height - trackH) / 2f
        val dim = if (isPressed) 0.6f else 1f
        paint.style = Paint.Style.FILL
        paint.color = blend(offTrack, onTrack, pos)
        paint.alpha = (255 * dim).toInt()
        box.set(0f, top, trackW, top + trackH)
        canvas.drawRoundRect(box, trackH / 2f, trackH / 2f, paint)

        val travel = trackW - 2 * inset - knob
        val cx = inset + knob / 2f + travel * pos
        paint.color = blend(offKnob, onKnob, pos)
        paint.alpha = (255 * dim).toInt()
        canvas.drawCircle(cx, height / 2f, knob / 2f, paint)
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = isOn
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        fun mix(x: Int, y: Int) = (x + (y - x) * u + 0.5f).toInt()
        return Color.rgb(
            mix(Color.red(a), Color.red(b)),
            mix(Color.green(a), Color.green(b)),
            mix(Color.blue(a), Color.blue(b)),
        )
    }
}

/** The three small line drawings the screens use: back, forward and close. */
class IconView(ctx: Context, private val kind: Int, colour: Int) : View(ctx) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colour
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        // Drawn on a 24-unit grid in the middle of the view, whatever the view's size.
        val size = min(min(width, height).toFloat(), Ui.dpf(context, 24f))
        val u = size / 24f
        val ox = (width - size) / 2f
        val oy = (height - size) / 2f
        line.strokeWidth = 2.4f * u
        path.reset()
        when (kind) {
            BACK -> {
                path.moveTo(ox + 15 * u, oy + 5 * u)
                path.lineTo(ox + 8 * u, oy + 12 * u)
                path.lineTo(ox + 15 * u, oy + 19 * u)
            }
            NEXT -> {
                path.moveTo(ox + 9 * u, oy + 5 * u)
                path.lineTo(ox + 16 * u, oy + 12 * u)
                path.lineTo(ox + 9 * u, oy + 19 * u)
            }
            else -> {
                path.moveTo(ox + 6 * u, oy + 6 * u)
                path.lineTo(ox + 18 * u, oy + 18 * u)
                path.moveTo(ox + 18 * u, oy + 6 * u)
                path.lineTo(ox + 6 * u, oy + 18 * u)
            }
        }
        canvas.drawPath(path, line)
    }

    companion object {
        const val BACK = 0
        const val NEXT = 1
        const val CLOSE = 2
    }
}

/**
 * The "W tick": a white W drawn as one stroke, whose last stroke rises in
 * green. Drawn on a 120-unit grid, the same numbers as the launcher icon.
 */
object Logo {
    val GREEN: Int = Color.parseColor("#34C759")
    val RED: Int = Color.parseColor("#C62828")

    private val w = Path().apply {
        moveTo(20f, 42f)
        lineTo(38f, 88f)
        lineTo(56f, 56f)
        lineTo(72f, 88f)
    }
    private val tick = Path().apply {
        moveTo(72f, 88f)
        lineTo(100f, 28f)
    }

    fun strokePaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 12f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** @param turn degrees the whole logo is turned about its middle; 180 is upside-down. */
    fun draw(canvas: Canvas, left: Float, top: Float, size: Float, paint: Paint, wColour: Int, tickColour: Int, turn: Float) {
        val saved = canvas.save()
        canvas.translate(left, top)
        canvas.scale(size / 120f, size / 120f)
        canvas.rotate(turn, 60f, 60f)
        paint.color = wColour
        canvas.drawPath(w, paint)
        paint.color = tickColour
        canvas.drawPath(tick, paint)
        canvas.restoreToCount(saved)
    }
}

/** The logo as it sits at the top of the home screen: in its black rounded square with a thin edge. */
class LogoView(ctx: Context) : View(ctx) {
    private val stroke = Logo.strokePaint()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Ui.CHIP_LINE
    }
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val u = size / 120f
        edge.strokeWidth = 3f * u
        box.set(1.5f * u, 1.5f * u, size - 1.5f * u, size - 1.5f * u)
        canvas.drawRoundRect(box, 27f * u, 27f * u, edge)
        Logo.draw(canvas, 0f, 0f, size, stroke, Color.WHITE, Logo.GREEN, 0f)
    }
}

/** Lays its children out in a line and starts a new line when one does not fit, like words in a paragraph. */
class FlowLayout(ctx: Context, gapDp: Int) : ViewGroup(ctx) {
    private val gap = Ui.dp(ctx, gapDp)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limit = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE
        } else {
            MeasureSpec.getSize(widthMeasureSpec)
        }
        var x = 0
        var y = 0
        var lineHeight = 0
        var widest = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            child.measure(
                MeasureSpec.makeMeasureSpec(if (limit == Int.MAX_VALUE) 0 else limit, if (limit == Int.MAX_VALUE) MeasureSpec.UNSPECIFIED else MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            if (x > 0 && x + child.measuredWidth > limit) {
                x = 0
                y += lineHeight + gap
                lineHeight = 0
            }
            x += child.measuredWidth + gap
            lineHeight = max(lineHeight, child.measuredHeight)
            widest = max(widest, x - gap)
        }
        val width = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) limit else min(widest, limit)
        setMeasuredDimension(width, resolveSize(y + lineHeight, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val limit = r - l
        var x = 0
        var y = 0
        var lineHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            if (x > 0 && x + child.measuredWidth > limit) {
                x = 0
                y += lineHeight + gap
                lineHeight = 0
            }
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
            x += child.measuredWidth + gap
            lineHeight = max(lineHeight, child.measuredHeight)
        }
    }
}

/** Small drawn pieces that are made of ordinary views. */
object Bits {
    /** The rounded square with a thumb in it, in the answer's colour. With no level it is a quiet grey one. */
    fun thumbBadge(ctx: Context, level: Level?): View {
        val holder = FrameLayout(ctx)
        val thumb = ImageView(ctx)
        thumb.setImageResource(R.drawable.ic_thumb)
        if (level == null) {
            holder.background = Ui.rounded(ctx, Ui.CHIP, 15f)
            thumb.setColorFilter(Ui.LABEL)
        } else {
            val (bg, fg) = LevelStyle.colours(level)
            holder.background = Ui.rounded(ctx, bg, 15f)
            thumb.setColorFilter(fg)
            thumb.rotation = LevelStyle.thumbRotation(level)
        }
        val lp = FrameLayout.LayoutParams(Ui.dp(ctx, 28), Ui.dp(ctx, 28))
        lp.gravity = Gravity.CENTER
        holder.addView(thumb, lp)
        return holder
    }
}

/**
 * The chart on the Offers page: one bar per offer, oldest on the left. A
 * bar's height is that offer's pay per km and its colour is the offer's
 * answer. The dashed white line is the driver's goal per km.
 */
class BarChartView(ctx: Context) : View(ctx) {
    private var values: List<Pair<Double, Level>> = emptyList()
    private var goal = 0.0

    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = Ui.dpf(ctx, 2f)
        pathEffect = DashPathEffect(floatArrayOf(Ui.dpf(ctx, 6f), Ui.dpf(ctx, 4f)), 0f)
    }
    private val amount = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textSize = Ui.spf(ctx, 14f)
    }
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.DIM
        textSize = Ui.spf(ctx, 12f)
    }
    private val box = RectF()
    private val line = Path()

    /** @param offers pay per km and answer of each offer, oldest first. */
    fun set(offers: List<Pair<Double, Level>>, goalPerKm: Double) {
        values = offers
        goal = goalPerKm
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (values.isEmpty() || goal <= 0.0) return
        val h = height.toFloat()
        val labelW = max(amount.measureText(Ui.money(goal)), word.measureText("goal")) + Ui.dpf(context, 10f)
        val chartW = width - labelW
        if (chartW <= 0f || h <= 0f) return

        // The tallest bar fills the chart. One freak offer (a short hop paying
        // many dollars a km) is cut off at two and a half times the goal, so
        // it cannot squash all the other bars flat.
        val tallest = values.maxOf { it.first }
        val top = max(goal * 1.25, min(tallest, goal * 2.5))
        val room = h - Ui.dpf(context, 2f)

        val n = values.size
        val slots = max(n, 10) // a few offers do not turn into a few very fat bars
        val gap = Ui.dpf(context, if (slots <= 10) 6f else if (slots <= 20) 4f else 3f)
        val barW = (chartW - gap * (slots - 1)) / slots
        val radius = min(Ui.dpf(context, 8f), barW / 2f)
        for (i in 0 until n) {
            val (value, level) = values[i]
            val barH = max(Ui.dpf(context, 4f), (min(value, top) / top).toFloat() * room)
            val left = i * (barW + gap)
            bar.color = LevelStyle.colours(level).first
            box.set(left, h - barH, left + barW, h)
            canvas.drawRoundRect(box, radius, radius, bar)
        }

        val y = h - (goal / top).toFloat() * room
        line.reset()
        line.moveTo(0f, y)
        line.lineTo(chartW, y)
        canvas.drawPath(line, dash)

        // The goal's value and the word "goal", next to the line and kept inside the chart.
        val x = chartW + Ui.dpf(context, 10f)
        val amountH = amount.descent() - amount.ascent()
        val wordH = word.descent() - word.ascent()
        val blockTop = (y - amountH / 2f).coerceIn(0f, max(0f, h - amountH - wordH))
        canvas.drawText(Ui.money(goal), x, blockTop - amount.ascent(), amount)
        canvas.drawText("goal", x, blockTop + amountH - word.ascent(), word)
    }
}

/** A ring that is filled as far as a percentage, with the percentage written in the middle. */
class RingView(ctx: Context) : View(ctx) {
    private var percent = 0
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Ui.LINE
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val box = RectF()

    fun set(value: Int) {
        percent = value.coerceIn(0, 100)
        contentDescription = "$percent percent"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val thick = size * 6f / 64f
        track.strokeWidth = thick
        arc.strokeWidth = thick
        val r = size / 2f - thick / 2f - 1f
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawCircle(cx, cy, r, track)
        if (percent > 0) {
            box.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(box, -90f, 360f * percent / 100f, false, arc)
        }
        label.textSize = size * 15f / 64f
        canvas.drawText("$percent%", cx, cy - (label.ascent() + label.descent()) / 2f, label)
    }
}

/** A thin bar filled as far as "met out of total". */
class MeterView(ctx: Context) : View(ctx) {
    private var fraction = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    fun set(met: Int, of: Int) {
        fraction = if (of <= 0) 0f else (met.toFloat() / of).coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        paint.color = Ui.LINE
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(box, r, r, paint)
        if (fraction > 0f) {
            paint.color = Color.WHITE
            box.set(0f, 0f, max(height.toFloat(), width * fraction), height.toFloat())
            canvas.drawRoundRect(box, r, r, paint)
        }
    }
}

/** The few small bars on the home screen's "See all offers" line: the newest offers, oldest first. */
class MiniBars(ctx: Context) : View(ctx) {
    private var bars: List<Pair<Float, Int>> = emptyList()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    /** @param items for each bar its height from 0 to 1 and its colour. */
    fun set(items: List<Pair<Float, Int>>) {
        bars = items
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val barW = Ui.dpf(context, 8f)
        val gap = Ui.dpf(context, 4f)
        val r = Ui.dpf(context, 3f)
        val h = height.toFloat()
        var x = width - (bars.size * barW + (bars.size - 1).coerceAtLeast(0) * gap)
        for ((share, colour) in bars) {
            val barH = max(Ui.dpf(context, 8f), h * share.coerceIn(0f, 1f))
            paint.color = colour
            box.set(x, h - barH, x + barW, h)
            canvas.drawRoundRect(box, r, r, paint)
            x += barW + gap
        }
    }
}
