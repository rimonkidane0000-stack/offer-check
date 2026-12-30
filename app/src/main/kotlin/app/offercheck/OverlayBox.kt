package app.offercheck

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import offercheck.core.Level
import offercheck.core.ParsedOffer
import offercheck.core.Rating
import offercheck.core.Settings
import offercheck.core.Warning
import java.util.Locale

/**
 * The small thumbs box in the top-left corner, and the full card that opens
 * under it when the box is tapped.
 */
class OverlayBox(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var box: View? = null
    private var card: View? = null
    private var shown: Triple<ParsedOffer, Rating, Settings>? = null

    val visible: Boolean get() = box != null

    fun show(offer: ParsedOffer, rating: Rating, settings: Settings) {
        val next = Triple(offer, rating, settings)
        if (box != null && shown == next) return
        hide()
        shown = next
        val v = buildBox(rating)
        v.setOnClickListener { toggleCard() }
        try {
            wm.addView(v, params(ViewGroup.LayoutParams.WRAP_CONTENT, dp(12), dp(40), Gravity.TOP or Gravity.START))
            box = v
        } catch (e: Exception) {
            box = null
        }
    }

    fun hide() {
        card?.let { runCatching { wm.removeView(it) } }
        box?.let { runCatching { wm.removeView(it) } }
        card = null
        box = null
        shown = null
    }

    private fun toggleCard() {
        val open = card
        if (open != null) {
            runCatching { wm.removeView(open) }
            card = null
            return
        }
        val (offer, rating, settings) = shown ?: return
        val v = buildCard(offer, rating, settings)
        v.setOnClickListener { toggleCard() }
        try {
            wm.addView(
                v,
                params(ViewGroup.LayoutParams.MATCH_PARENT, 0, dp(40 + 76 + 8), Gravity.TOP or Gravity.CENTER_HORIZONTAL),
            )
            card = v
        } catch (e: Exception) {
            card = null
        }
    }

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

    private fun buildBox(r: Rating): View {
        val (bg, fg) = colours(r.level)
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.minimumHeight = dp(76)
        row.setPadding(dp(14), dp(8), dp(16), dp(8))
        row.background = rounded(bg, 18f)
        row.contentDescription = "${r.level.label} offer. ${money(r.perKm)} per kilometre. Tap for details."

        val thumb = ImageView(ctx)
        thumb.setImageResource(R.drawable.ic_thumb)
        thumb.setColorFilter(fg)
        thumb.rotation = thumbRotation(r.level)
        row.addView(thumb, LinearLayout.LayoutParams(dp(42), dp(42)))

        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        val colLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        colLp.marginStart = dp(10)
        col.addView(label("${money(r.perKm)} /km", 22f, fg, bold = true))
        col.addView(label("keep ${money(r.keepPerKm)}", 14f, fg, bold = true))
        row.addView(col, colLp)
        return row
    }

    // ---- the full card ----

    private fun buildCard(offer: ParsedOffer, r: Rating, s: Settings): View {
        val (bg, fg) = colours(r.level)

        val outer = LinearLayout(ctx)
        outer.orientation = LinearLayout.VERTICAL
        outer.setPadding(dp(12), 0, dp(12), 0)

        val cardView = LinearLayout(ctx)
        cardView.orientation = LinearLayout.VERTICAL
        cardView.background = rounded(Color.parseColor("#17181C"), 22f)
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

        body.addView(line("Per km", "${money(r.perKm)}  (goal ${money(s.levels.perKm[1])})"))
        val hour = r.perHour
        body.addView(
            line(
                "Per hour",
                if (hour == null) "not shown" else "${whole(hour)}  (goal ${whole(s.levels.perHour[1])})",
            ),
        )
        body.addView(line("You keep after car costs", money(r.keepTotal)))
        val minutes = offer.totalMin
        val trip = if (minutes == null) "${km(offer.totalKm)} km" else "${minutes.toInt()} min · ${km(offer.totalKm)} km"
        body.addView(line("Whole trip", trip))

        for (w in r.warnings) {
            val text = when (w) {
                is Warning.LongPickup -> "Long pickup: ${km(w.pickupKm)} of the ${km(w.totalKm)} km are unpaid"
                is Warning.DeadEnd -> "Drop-off is in one of your dead-end areas (${w.area})"
                is Warning.MinutesMissing -> "No minutes shown, so this is rated on km only"
                is Warning.UnderLowestPay -> "Under your lowest pay of ${money(w.lowestPay)}"
            }
            val chip = label(text, 14f, Color.parseColor("#FFD98A"), bold = false)
            chip.background = rounded(Color.parseColor("#3A2A0A"), 12f)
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

    private fun colours(level: Level): Pair<Int, Int> = when (level) {
        Level.EXCELLENT -> Color.parseColor("#15803D") to Color.WHITE
        Level.GOOD -> Color.parseColor("#86D993") to Color.parseColor("#0B2E13")
        Level.FAIR -> Color.parseColor("#F5B400") to Color.parseColor("#1A1300")
        Level.BELOW_GOAL -> Color.parseColor("#F08A24") to Color.parseColor("#2A1400")
        Level.BAD -> Color.parseColor("#C62828") to Color.WHITE
    }

    /** Thumb up for the two green levels, sideways for fair, down for the two worst. */
    private fun thumbRotation(level: Level): Float = when (level) {
        Level.EXCELLENT, Level.GOOD -> 0f
        Level.FAIR -> 90f
        Level.BELOW_GOAL, Level.BAD -> 180f
    }

    private fun money(x: Double) = String.format(Locale.US, "$%.2f", x)
    private fun whole(x: Double) = String.format(Locale.US, "$%.0f", x)
    private fun km(x: Double) = String.format(Locale.US, "%.1f", x).removeSuffix(".0")

    private fun dpf(v: Float) = v * ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
}
