package app.offercheck.practice

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * One practice offer while it is on screen: builds the card for this app's
 * brand, slides it in, runs the countdown and ends it after 15 seconds (or
 * when the button or the X is tapped). Used the same way by the in-app page
 * and by the popup, so both show exactly the same card.
 */
class OfferShow(
    private val ctx: Context,
    private val scenario: Scenario,
    private val light: Boolean,
    private val onEnd: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var card: OfferCard? = null
    private var startedAt = 0L
    private var takenShown = false
    private var ended = false

    private val tick = object : Runnable {
        override fun run() {
            if (ended) return
            val c = card ?: return
            val elapsed = SystemClock.uptimeMillis() - startedAt
            c.onProgress(1f - elapsed.toFloat() / SHOW_MS)
            val takenAt = scenario.takenAfterMs
            if (takenAt > 0 && !takenShown && elapsed >= takenAt) {
                takenShown = true
                c.showTaken()
            }
            val endAt = if (takenAt > 0) takenAt + TAKEN_NOTICE_MS else SHOW_MS
            if (elapsed >= endAt) {
                finish()
            } else {
                handler.postDelayed(this, TICK_MS)
            }
        }
    }

    /**
     * @param inApp true for the full page (map-coloured background, the card
     * at the bottom and the correct answer under it); false for the popup,
     * which is the card alone.
     */
    fun build(inApp: Boolean): View {
        val uber = Brand.isUber(ctx)
        val stamp = Kit.stamp()
        val c = if (uber) {
            UberCard.build(ctx, scenario, light, stamp) { finish() }
        } else {
            LyftCard.build(ctx, scenario, stamp) { finish() }
        }
        card = c
        // Starts below its place and is slid up in start().
        c.view.translationY = Kit.dpf(ctx, SLIDE_FROM_DP)

        // Lyft tells the reader about its countdown; Uber stays silent, like the real apps.
        val root = HandedFrame(ctx, c.handed, chatty = !uber)
        if (!inApp) {
            root.addView(c.view, FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
            return root
        }

        root.setBackgroundColor(Pages.mapColour(uber, light))
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.addView(c.view, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
        // The answer is only drawn. For Lyft it is not in the handed list; for
        // Uber it is worded so a picture reader cannot take it for trip details.
        val answer = Kit.text(ctx, scenario.answer(pictureSafe = uber), 12f, Color.parseColor("#C8C8C8"))
        answer.setBackgroundColor(Color.parseColor("#111111"))
        answer.setPadding(Kit.dp(ctx, 16), Kit.dp(ctx, 6), Kit.dp(ctx, 16), Kit.dp(ctx, 6))
        col.addView(answer, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
        root.addView(col, FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP, Gravity.BOTTOM))
        return root
    }

    /** Call right after the view from [build] has been put on screen. */
    fun start() {
        val c = card ?: return
        startedAt = SystemClock.uptimeMillis()
        try {
            c.view.animate()
                .translationY(0f)
                .setDuration(SLIDE_MS)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } catch (e: Exception) {
            c.view.translationY = 0f
        }
        handler.post(tick)
    }

    /** Stops the countdown without calling back. Safe to call twice. */
    fun stop() {
        ended = true
        handler.removeCallbacksAndMessages(null)
        try {
            card?.view?.animate()?.cancel()
        } catch (e: Exception) {
            // Nothing to cancel.
        }
    }

    private fun finish() {
        if (ended) return
        stop()
        onEnd()
    }

    companion object {
        const val SHOW_MS = 15000L
        private const val TAKEN_NOTICE_MS = 3000L
        private const val TICK_MS = 33L

        // The real cards slide up from the bottom edge rather than appearing at once.
        private const val SLIDE_MS = 250L
        private const val SLIDE_FROM_DP = 420f
    }
}
