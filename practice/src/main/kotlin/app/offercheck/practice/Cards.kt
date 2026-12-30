package app.offercheck.practice

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * One practice offer card, ready to be put on a page or in a popup.
 * @param view the card as drawn.
 * @param handed what a screen reader is to be told, line by line (empty for Uber).
 * @param onProgress called with the share of time left, 1 down to 0.
 * @param showTaken Uber only: covers the pickup line with "Another driver matched to this request".
 */
class OfferCard(
    val view: View,
    val handed: List<String>,
    val onProgress: (Float) -> Unit,
    val showTaken: () -> Unit,
)

/** Lyft's offer: dark card, pink and lilac accents, a big rounded lilac button. */
object LyftCard {
    private val CARD = Color.parseColor("#1B1930")
    private val GREY = Color.parseColor("#B9B6C9")
    private val LILAC = Color.parseColor("#B9A7FF")
    private val PINK = Color.parseColor("#FF37C7")
    private val TRACK = Color.parseColor("#3A3757")
    private val INK = Color.parseColor("#15102B")

    fun build(ctx: Context, s: Scenario, stamp: String, onClose: () -> Unit): OfferCard {
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(Kit.dp(ctx, 18), Kit.dp(ctx, 12), Kit.dp(ctx, 18), Kit.dp(ctx, 16))
        val bg = GradientDrawable()
        bg.setColor(CARD)
        val r = Kit.dpf(ctx, 24f)
        bg.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        col.background = bg
        // Taps on the card must not fall through to the app underneath a popup.
        col.isClickable = true

        // Top line: when it was shown, and the X ("Reject ride" on the real app).
        val top = LinearLayout(ctx)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        // On the right, so Offer Check's own boxes (top left of the screen) never sit on it.
        val shown = Kit.text(ctx, stamp, 12f, GREY)
        shown.gravity = Gravity.END
        shown.setPadding(0, 0, Kit.dp(ctx, 12), 0)
        top.addView(shown, LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
        val cross = CrossView(ctx, Color.WHITE, TRACK)
        cross.setOnClickListener { onClose() }
        top.addView(cross, LinearLayout.LayoutParams(Kit.dp(ctx, 36), Kit.dp(ctx, 36)))
        col.addView(top)

        s.header?.let { col.addView(Kit.text(ctx, it, 14f, LILAC, bold = true), Kit.item(ctx, 0)) }

        // The pay is drawn on top, although it is handed over after the trip lines.
        val payRow = LinearLayout(ctx)
        payRow.orientation = LinearLayout.HORIZONTAL
        payRow.gravity = Gravity.BOTTOM
        payRow.addView(Kit.text(ctx, s.pay, 40f, Color.WHITE, bold = true))
        s.payNote?.let {
            val note = Kit.text(ctx, it, 14f, LILAC, bold = true)
            val lp = LinearLayout.LayoutParams(Kit.WRAP, Kit.WRAP)
            lp.marginStart = Kit.dp(ctx, 10)
            lp.bottomMargin = Kit.dp(ctx, 6)
            payRow.addView(note, lp)
        }
        col.addView(payRow, Kit.item(ctx, 2))
        s.rateLine?.let { col.addView(Kit.text(ctx, it, 15f, GREY), Kit.item(ctx, 4)) }

        val bar = BarView(ctx, TRACK, PINK)
        col.addView(bar, Kit.row(ctx, 10, Kit.dp(ctx, 4)))

        col.addView(Kit.text(ctx, s.pickupLine, 18f, Color.WHITE, bold = true), Kit.item(ctx, 12))
        col.addView(place(ctx, s.pickupPlace), Kit.row(ctx, 3))
        col.addView(Kit.text(ctx, s.tripLine, 18f, Color.WHITE, bold = true), Kit.item(ctx, 10))
        col.addView(place(ctx, s.tripPlace), Kit.row(ctx, 3))

        for (line in s.info) col.addView(Kit.text(ctx, line, 14f, LILAC), Kit.item(ctx, 6))

        val who = LinearLayout(ctx)
        who.orientation = LinearLayout.HORIZONTAL
        who.gravity = Gravity.CENTER_VERTICAL
        who.addView(Kit.text(ctx, s.rider, 15f, Color.WHITE, bold = true))
        val stars = Kit.text(ctx, "\u2605 ${s.stars}", 15f, GREY)
        val starsLp = LinearLayout.LayoutParams(Kit.WRAP, Kit.WRAP)
        starsLp.marginStart = Kit.dp(ctx, 10)
        who.addView(stars, starsLp)
        col.addView(who, Kit.item(ctx, 8))

        val button = Kit.text(ctx, s.button, 20f, INK, bold = true)
        button.gravity = Gravity.CENTER
        button.background = Kit.rounded(ctx, LILAC, 28f)
        button.setOnClickListener { onClose() }
        col.addView(button, Kit.row(ctx, 14, Kit.dp(ctx, 56)))

        return OfferCard(col, s.lyftHanded(), { bar.left = it }, {})
    }

    private fun place(ctx: Context, value: String) = Kit.text(ctx, value, 15f, GREY).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
}

/**
 * Uber's offer card: a small "UberX" label, the big pay, the rider's rating,
 * two trip lines written "4 min (1.5 km)" with their addresses, and one wide
 * button with the countdown sliding across it. Text sizes follow the real
 * card on a 1080 x 2340 phone, so a picture reader sees it the same way.
 */
object UberCard {
    private val BLUE = Color.parseColor("#2E6FEE")
    private val BLUE_SPENT = Color.parseColor("#1D4BA8")

    fun build(ctx: Context, s: Scenario, light: Boolean, stamp: String, onClose: () -> Unit): OfferCard {
        val card = if (light) Color.WHITE else Color.parseColor("#000000")
        val ink = if (light) Color.BLACK else Color.WHITE
        val dim = if (light) Color.parseColor("#5E5E5E") else Color.parseColor("#AFAFAF")
        val chip = if (light) Color.parseColor("#EEEEEE") else Color.parseColor("#2B2B2B")

        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(Kit.dp(ctx, 16), Kit.dp(ctx, 10), Kit.dp(ctx, 16), Kit.dp(ctx, 16))
        val bg = Kit.rounded(ctx, card, 16f)
        bg.setStroke(Kit.dp(ctx, 1), chip)
        col.background = bg
        col.isClickable = true

        // No "$", "min" or "km" in this line, so it cannot be taken for part of the offer.
        col.addView(Kit.text(ctx, stamp, 12f, dim))

        val top = LinearLayout(ctx)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        val product = Kit.text(ctx, s.product, 14f, ink, bold = true)
        product.background = Kit.rounded(ctx, chip, 8f)
        product.setPadding(Kit.dp(ctx, 10), Kit.dp(ctx, 6), Kit.dp(ctx, 10), Kit.dp(ctx, 6))
        top.addView(product)
        top.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        val cross = CrossView(ctx, ink, chip)
        cross.setOnClickListener { onClose() }
        top.addView(cross, LinearLayout.LayoutParams(Kit.dp(ctx, 36), Kit.dp(ctx, 36)))
        col.addView(top, Kit.row(ctx, 4))

        col.addView(Kit.text(ctx, s.pay, 44f, ink, bold = true), Kit.item(ctx, 4))

        val stars = Kit.text(ctx, "\u2605 ${s.stars}", 14f, ink, bold = true)
        stars.background = Kit.rounded(ctx, chip, 8f)
        stars.setPadding(Kit.dp(ctx, 8), Kit.dp(ctx, 4), Kit.dp(ctx, 8), Kit.dp(ctx, 4))
        col.addView(stars, Kit.item(ctx, 6))

        // The trip lines, with room for the "taken" notice to be laid over the pickup line.
        val legs = LinearLayout(ctx)
        legs.orientation = LinearLayout.VERTICAL
        legs.addView(Kit.text(ctx, s.pickupLine, 20f, ink, bold = true), Kit.item(ctx, 2))
        legs.addView(Kit.text(ctx, s.pickupPlace, 18f, dim).apply { maxLines = 2 }, Kit.row(ctx, 2))
        legs.addView(Kit.text(ctx, s.tripLine, 20f, ink, bold = true), Kit.item(ctx, 12))
        legs.addView(Kit.text(ctx, s.tripPlace, 18f, dim).apply { maxLines = 2 }, Kit.row(ctx, 2))

        val notice = Kit.text(ctx, "Another driver matched to this request", 15f, Color.WHITE, bold = true)
        notice.gravity = Gravity.CENTER_VERTICAL
        notice.background = Kit.rounded(ctx, Color.parseColor(if (light) "#1F1F1F" else "#3D3D3D"), 10f)
        notice.setPadding(Kit.dp(ctx, 12), 0, Kit.dp(ctx, 12), 0)
        notice.visibility = View.GONE

        val legsBox = FrameLayout(ctx)
        legsBox.addView(legs, FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
        // Tall enough to hide the whole pickup line and its address, as on the real app.
        legsBox.addView(notice, FrameLayout.LayoutParams(Kit.MATCH, Kit.dp(ctx, 54), Gravity.TOP))
        col.addView(legsBox, Kit.row(ctx, 12))

        val grey = s.button.equals("Match", ignoreCase = true)
        val button = if (grey) {
            CountdownButton(ctx, s.button, Color.parseColor("#B8B8B8"), Color.parseColor("#E6E6E6"), Color.BLACK)
        } else {
            CountdownButton(ctx, s.button, BLUE_SPENT, BLUE, Color.WHITE)
        }
        button.setOnClickListener { onClose() }

        val buttons = LinearLayout(ctx)
        buttons.orientation = LinearLayout.HORIZONTAL
        if (grey) {
            val map = MapSquare(ctx, chip, ink)
            val lp = LinearLayout.LayoutParams(Kit.dp(ctx, 56), Kit.dp(ctx, 56))
            lp.marginEnd = Kit.dp(ctx, 8)
            buttons.addView(map, lp)
        }
        buttons.addView(button, LinearLayout.LayoutParams(0, Kit.dp(ctx, 56), 1f))
        col.addView(buttons, Kit.row(ctx, 16))

        // The real card floats with a little space around it.
        val outer = FrameLayout(ctx)
        outer.setPadding(Kit.dp(ctx, 8), 0, Kit.dp(ctx, 8), Kit.dp(ctx, 8))
        outer.addView(col, FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP))

        return OfferCard(outer, emptyList(), { button.left = it }, { notice.visibility = View.VISIBLE })
    }
}
