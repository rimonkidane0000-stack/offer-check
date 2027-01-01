package app.offercheck

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import offercheck.core.ParsedOffer
import offercheck.core.Rating
import offercheck.core.Settings
import offercheck.core.Warning
import java.util.Locale

/**
 * One small thumbs box in the top-left corner, and the full card that opens
 * when the box is tapped. There is one of these per app (Lyft, Uber), so two
 * offers at once show as two boxes stacked one under the other.
 *
 * The box keeps its own time. It is told once how long to stay, fades in,
 * stays exactly that long and fades out, whether or not the offer is still
 * on screen. An open card holds it a little longer; see [toggleCard].
 *
 * @param visibleBoxes how many boxes are on screen right now, so the card can
 * open underneath all of them.
 */
class OverlayBox(private val ctx: Context, private val visibleBoxes: () -> Int) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

    /** The box's window. The box itself is the one view inside it, so it can fade without the window blinking. */
    private var holder: FrameLayout? = null
    private var boxParams: WindowManager.LayoutParams? = null
    private var card: View? = null
    private var shown: Triple<ParsedOffer, Rating, Settings>? = null
    private var slot = 0
    private var wantedSlot = 0

    /** The box's time is over. Only an open card can still be keeping it up. */
    private var timeUp = false

    /** The box is fading out and counts as gone. */
    private var leaving = false

    /** Called after the box has left the screen by itself, so the other box can move up. */
    var onHidden: (() -> Unit)? = null

    private val timeIsUp = Runnable {
        timeUp = true
        if (card == null) fadeOut()
    }
    private val cardTooLong = Runnable { closeCard() }
    private val removeAfterFade = Runnable { remove(tell = true) }

    val visible: Boolean get() = holder != null && !leaving

    /** 0 is the top position, 1 is the one under it. */
    fun setSlot(newSlot: Int) {
        wantedSlot = newSlot
        // The box does not jump away from under an open card; it moves when the card closes.
        if (card == null) applySlot()
    }

    private fun applySlot() {
        if (slot == wantedSlot) return
        slot = wantedSlot
        val v = holder ?: return
        val p = boxParams ?: return
        p.y = slotY(slot)
        runCatching { wm.updateViewLayout(v, p) }
    }

    /**
     * Puts the box up for [forMs] from now. If a box is already up, its
     * content is swapped in place (no blink) and its time starts again.
     */
    fun show(offer: ParsedOffer, rating: Rating, settings: Settings, forMs: Long) {
        val next = Triple(offer, rating, settings)
        handler.removeCallbacks(timeIsUp)
        timeUp = false
        handler.postDelayed(timeIsUp, forMs.coerceAtLeast(500L))

        val up = holder
        if (up != null) {
            if (leaving) {
                // It was on its way out: bring it straight back.
                leaving = false
                handler.removeCallbacks(removeAfterFade)
                up.getChildAt(0)?.let {
                    it.animate().cancel()
                    it.alpha = 1f
                }
            }
            if (shown != next) runCatching { setContent(up, next) }
            return
        }

        val window = FrameLayout(ctx)
        val p = params(ViewGroup.LayoutParams.WRAP_CONTENT, dp(12), slotY(slot), Gravity.TOP or Gravity.START)
        try {
            setContent(window, next)
            wm.addView(window, p)
            holder = window
            boxParams = p
            fadeIn(window.getChildAt(0))
        } catch (e: Exception) {
            holder = null
            boxParams = null
            shown = null
            handler.removeCallbacks(timeIsUp)
        }
    }

    /** Swaps what the box says, for a corrected read of the same offer. The box's time is not changed. */
    fun update(offer: ParsedOffer, rating: Rating, settings: Settings) {
        val up = holder ?: return
        if (leaving) return
        val next = Triple(offer, rating, settings)
        if (shown != next) runCatching { setContent(up, next) }
        // Swapping the content closes an open card. If the card was all that
        // kept the box up past its time, the box leaves now.
        if (timeUp && card == null) fadeOut()
    }

    /** Takes the box and its card down at once, with no fade. Used when the service stops. */
    fun hide() {
        remove(tell = false)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setContent(window: FrameLayout, next: Triple<ParsedOffer, Rating, Settings>) {
        // An open card belongs to the old content.
        removeCard()
        val v = buildBox(next.second, next.first.app.name)
        v.setOnClickListener { toggleCard() }
        // The colour goes a little see-through under the finger, so the tap is seen.
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.background?.alpha = 170
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.background?.alpha = 255
            }
            false
        }
        window.removeAllViews()
        window.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        shown = next
    }

    private fun fadeIn(v: View?) {
        if (v == null || Ui.animationsOff(ctx)) return
        try {
            v.alpha = 0f
            v.animate().alpha(1f).setDuration(FADE_IN_MS).start()
        } catch (e: Exception) {
            v.alpha = 1f
        }
    }

    private fun fadeOut() {
        val up = holder ?: return
        if (leaving) return
        removeCard()
        val v = up.getChildAt(0)
        if (v == null || Ui.animationsOff(ctx)) {
            remove(tell = true)
            return
        }
        leaving = true
        try {
            v.animate().alpha(0f).setDuration(FADE_OUT_MS).start()
        } catch (e: Exception) {
            // Taken down without the fade, just below.
        }
        // Taken down by the clock rather than by the animation, so a fade that
        // never runs cannot leave the box stuck on screen.
        handler.postDelayed(removeAfterFade, FADE_OUT_MS + 30L)
    }

    private fun remove(tell: Boolean) {
        handler.removeCallbacks(timeIsUp)
        handler.removeCallbacks(removeAfterFade)
        removeCard()
        val up = holder
        if (up != null) {
            runCatching { up.getChildAt(0)?.animate()?.cancel() }
            runCatching { wm.removeView(up) }
        }
        holder = null
        boxParams = null
        shown = null
        timeUp = false
        leaving = false
        applySlot()
        if (tell && up != null) runCatching { onHidden?.invoke() }
    }

    private fun removeCard() {
        handler.removeCallbacks(cardTooLong)
        card?.let { runCatching { wm.removeView(it) } }
        card = null
    }

    /** Closes the card. If the box was only being kept up by it, the box goes too. */
    private fun closeCard() {
        if (card == null) return
        removeCard()
        applySlot()
        if (timeUp) fadeOut()
    }

    /**
     * Tapping the box opens the card; tapping the box or the card again closes
     * it. While the card is open the box stays, even past its own time, until
     * the card is closed or [CARD_MAX_MS] have passed, whichever comes first.
     */
    private fun toggleCard() {
        if (leaving) return
        if (card != null) {
            closeCard()
            return
        }
        val (offer, rating, settings) = shown ?: return
        try {
            val v = buildCard(offer, rating, settings)
            v.setOnClickListener { closeCard() }
            val below = slotY(visibleBoxes().coerceAtLeast(slot + 1))
            wm.addView(v, params(ViewGroup.LayoutParams.MATCH_PARENT, 0, below, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            card = v
            fadeIn((v as? ViewGroup)?.getChildAt(0))
            handler.postDelayed(cardTooLong, CARD_MAX_MS)
        } catch (e: Exception) {
            card = null
        }
    }

    private fun slotY(index: Int): Int = dp(40) + index * dp(BOX_HEIGHT + 8)

    private fun params(width: Int, x: Int, y: Int, gravity: Int): WindowManager.LayoutParams {
        val p = WindowManager.LayoutParams(
            width,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        p.gravity = gravity
        p.x = x
        p.y = y
        return p
    }

    // ---- the box ----

    private fun buildBox(r: Rating, appName: String): View {
        val (bg, fg) = LevelStyle.colours(r.level)
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.minimumHeight = dp(BOX_HEIGHT)
        row.setPadding(dp(14), dp(6), dp(16), dp(6))
        row.background = rounded(bg, 18f)
        row.contentDescription = "$appName, ${r.level.label} offer. ${money(r.perKm)} per kilometre. Tap for details."

        val thumb = ImageView(ctx)
        thumb.setImageResource(R.drawable.ic_thumb)
        thumb.setColorFilter(fg)
        thumb.rotation = LevelStyle.thumbRotation(r.level)
        row.addView(thumb, LinearLayout.LayoutParams(dp(42), dp(42)))

        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        val colLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        colLp.marginStart = dp(10)
        // The app's name, so it is clear which offer this is when Lyft and Uber both show one.
        // A trip-only offer and extra stops both change what the numbers mean, so they go right beside the name.
        var top = appName
        if (r.warnings.any { it is Warning.TripOnly }) top += " \u00B7 TRIP ONLY"
        r.warnings.firstNotNullOfOrNull { it as? Warning.Stops }?.let {
            top += " \u00B7 " + Words.stopCount(it.count).uppercase(Locale.US)
        }
        col.addView(label(top, 11f, fg, bold = true))
        col.addView(label("${money(r.perKm)} /km", 22f, fg, bold = true))
        col.addView(label("keep ${money(r.keepPerKm)}", 14f, fg, bold = true))
        row.addView(col, colLp)
        return row
    }

    // ---- the full card ----

    private fun buildCard(offer: ParsedOffer, r: Rating, s: Settings): View {
        val (bg, fg) = LevelStyle.colours(r.level)

        val outer = LinearLayout(ctx)
        outer.orientation = LinearLayout.VERTICAL
        outer.setPadding(dp(12), 0, dp(12), 0)

        val cardView = LinearLayout(ctx)
        cardView.orientation = LinearLayout.VERTICAL
        cardView.background = rounded(Color.parseColor("#121316"), 22f).also {
            it.setStroke(dp(1), Color.parseColor("#2A2C31"))
        }
        cardView.clipToOutline = true

        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(16), dp(12), dp(16), dp(12))
        head.background = roundedTop(bg, 22f)
        val headLeft = LinearLayout(ctx)
        headLeft.orientation = LinearLayout.VERTICAL
        headLeft.addView(label("${offer.app.name} OFFER", 12f, fg, bold = true))
        headLeft.addView(label(r.level.label, 32f, fg, bold = true))
        head.addView(headLeft, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(label(money(offer.pay), 32f, fg, bold = true))
        cardView.addView(head)

        val body = LinearLayout(ctx)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(16), dp(12), dp(16), dp(14))

        // Each line says which level that number reached, so it is clear which one decided the answer.
        body.addView(line("Per km", "${money(r.perKm)}  (${r.kmLevel.label})"))
        val hour = r.perHour
        val hourLevel = r.hourLevel
        body.addView(
            line(
                "Per hour",
                if (hour == null || hourLevel == null) "not shown" else "${whole(hour)}  (${hourLevel.label})",
            ),
        )
        body.addView(line("You keep after car costs", money(r.keepTotal)))
        val minutes = offer.totalMin
        val trip = if (minutes == null) "${km(offer.totalKm)} km" else "${minutes.toInt()} min · ${km(offer.totalKm)} km"
        body.addView(line("Whole trip", trip))
        body.addView(
            line("Your goal", "${money(s.levels.perKm[1])} per km, ${whole(s.levels.perHour[1])} per hour"),
        )

        for (w in r.warnings) {
            val text = when (w) {
                is Warning.LongPickup -> "Long pickup: ${km(w.pickupKm)} of the ${km(w.totalKm)} km are unpaid"
                is Warning.DeadEnd -> "Drop-off is in one of your dead-end areas (${w.area})"
                is Warning.MinutesMissing -> "No reliable minutes, so this is rated on pay per km only"
                is Warning.UnderLowestPay -> "Under your lowest pay of ${money(w.lowestPay)}"
                is Warning.TripOnly -> Words.TRIP_ONLY
                is Warning.Stops -> Words.stops(w.count)
            }
            val chip = label(text, 14f, Ui.NOTE_TEXT, bold = false)
            chip.background = rounded(Ui.NOTE_BG, 12f)
            chip.setPadding(dp(12), dp(10), dp(12), dp(10))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(8)
            body.addView(chip, lp)
        }

        cardView.addView(body)
        outer.addView(
            cardView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        return outer
    }

    private fun line(name: String, value: String): View {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, dp(4), 0, dp(4))
        row.addView(
            label(name, 15f, Color.parseColor("#B8BCC4"), bold = false),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        row.addView(label(value, 15f, Color.WHITE, bold = true))
        return row
    }

    // ---- small helpers ----

    private fun label(text: String, sp: Float, colour: Int, bold: Boolean): TextView {
        val t = TextView(ctx)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(colour)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        t.includeFontPadding = false
        return t
    }

    private fun rounded(colour: Int, radiusDp: Float): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(colour)
        d.cornerRadius = dpf(radiusDp)
        return d
    }

    private fun roundedTop(colour: Int, radiusDp: Float): GradientDrawable {
        val r = dpf(radiusDp)
        val d = GradientDrawable()
        d.setColor(colour)
        d.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        return d
    }

    private fun money(x: Double) = (if (x < 0) "-" else "") + String.format(Locale.US, "$%.2f", Math.abs(x))
    private fun whole(x: Double) = String.format(Locale.US, "$%.0f", x)
    private fun km(x: Double) = String.format(Locale.US, "%.1f", x).removeSuffix(".0")

    private fun dpf(v: Float) = v * ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val BOX_HEIGHT = 80
        const val FADE_IN_MS = 150L
        const val FADE_OUT_MS = 200L
        const val CARD_MAX_MS = 10_000L
    }
}
