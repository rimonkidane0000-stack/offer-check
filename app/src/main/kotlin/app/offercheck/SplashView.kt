package app.offercheck

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.min

/**
 * The loading screen, "the flip": the W starts upside-down and red, flips
 * upright with a small overshoot, turns white, its last stroke turns green,
 * and then the name fades up. About 1.1 seconds, then [onDone] is called.
 *
 * It can never hold the driver up: a tap skips it, a clock ends it even if
 * the animation never runs, and any error while drawing ends it at once.
 * [onDone] is called exactly once.
 */
class SplashView(ctx: Context, private val onDone: () -> Unit) : View(ctx) {

    private var t = 0f
    private var finished = false
    private var runner: ValueAnimator? = null
    private val giveUp = Runnable { finish() }

    private val stroke = Logo.strokePaint()
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        textSize = Ui.spf(ctx, 40f)
        letterSpacing = -0.02f
    }
    private val tagline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.DIM
        textAlign = Paint.Align.CENTER
        textSize = Ui.spf(ctx, 15f)
    }
    private val overshoot = OvershootInterpolator(1.6f)

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        contentDescription = "Worth It. Know before you accept."
        setOnClickListener { finish() }
    }

    fun start() {
        if (finished) return
        if (Ui.animationsOff(context)) {
            // "Remove animations" is on: show the finished logo for a moment and move on.
            t = 1f
            invalidate()
            postDelayed(giveUp, STILL_MS)
            return
        }
        try {
            val a = ValueAnimator.ofFloat(0f, 1f)
            a.duration = RUN_MS
            a.interpolator = LinearInterpolator()
            a.addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
            a.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    finish()
                }
            })
            runner = a
            a.start()
        } catch (e: Exception) {
            finish()
            return
        }
        postDelayed(giveUp, LIMIT_MS)
    }

    private fun finish() {
        if (finished) return
        finished = true
        removeCallbacks(giveUp)
        val a = runner
        runner = null
        try {
            a?.removeAllListeners()
            a?.cancel()
        } catch (e: Exception) {
            // Nothing to stop.
        }
        onDone()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(giveUp)
        runner?.removeAllListeners()
        runner?.cancel()
        runner = null
        super.onDetachedFromWindow()
    }

    /** How far along a part of the animation is: 0 before [from], 1 after [to]. */
    private fun part(from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)

    private fun easeOut(x: Float): Float = 1f - (1f - x) * (1f - x)

    private fun blend(a: Int, b: Int, x: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * x + 0.5f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * x + 0.5f).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * x + 0.5f).toInt(),
    )

    override fun onDraw(canvas: Canvas) {
        try {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val logo = min(Ui.dpf(context, 200f), w * 0.55f)
            val gap = Ui.dpf(context, 26f)
            val between = Ui.dpf(context, 10f)
            val titleH = title.descent() - title.ascent()
            val taglineH = tagline.descent() - tagline.ascent()
            val top = (h - (logo + gap + titleH + between + taglineH)) / 2f

            // The flip, with a little overshoot past upright before it settles.
            val turn = 180f * (1f - overshoot.getInterpolation(part(0.10f, 0.50f)))
            val wColour = blend(Logo.RED, Color.WHITE, easeOut(part(0.16f, 0.48f)))
            val tickColour = blend(Logo.RED, Logo.GREEN, easeOut(part(0.40f, 0.62f)))
            Logo.draw(canvas, (w - logo) / 2f, top, logo, stroke, wColour, tickColour, turn)

            // The name and the line under it fade in and slide up a little.
            val show = easeOut(part(0.58f, 0.80f))
            if (show > 0f) {
                val rise = (1f - show) * Ui.dpf(context, 10f)
                title.alpha = (255 * show).toInt()
                tagline.alpha = (255 * show).toInt()
                val titleBase = top + logo + gap - title.ascent() + rise
                canvas.drawText("Worth It", w / 2f, titleBase, title)
                canvas.drawText(
                    "Know before you accept.",
                    w / 2f,
                    titleBase + title.descent() + between - tagline.ascent(),
                    tagline,
                )
            }
        } catch (e: Exception) {
            post { finish() }
        }
    }

    private companion object {
        const val RUN_MS = 1100L
        const val STILL_MS = 350L
        const val LIMIT_MS = 2500L
    }
}
