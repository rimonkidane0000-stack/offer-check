package app.offercheck

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import offercheck.core.History
import offercheck.core.Level
import offercheck.core.SavedOffer
import offercheck.core.Settings
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round

/**
 * One offer in detail: its rating, the two numbers behind it, one sentence
 * saying which number decided, and the trip in parts.
 *
 * The rating words are the ones the offer got when it came in. The goal
 * figures next to them are the driver's goals as they are now, the same as on
 * the Offers page.
 */
class DetailActivity : SlideScreen() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val offer = try {
            intent?.getStringExtra(EXTRA)?.let { History.decode(it) }
        } catch (e: Exception) {
            null
        }
        if (offer == null) {
            // Nothing to show; go back rather than show an empty page.
            finish()
            return
        }
        Prefs.refreshHub(this)
        try {
            setContentView(Ui.scroll(this, build(offer, Hub.settings)))
        } catch (e: Exception) {
            finish()
        }
    }

    private fun build(o: SavedOffer, s: Settings): LinearLayout {
        val col = Ui.column(this)

        // The day and time as the title, and an X to close.
        val head = Ui.row(this)
        head.addView(Ui.text(this, Ui.dayAndTime(this, o.atMs), 22f, bold = true), Ui.filling(this))
        val close = IconView(this, IconView.CLOSE, Color.WHITE)
        close.contentDescription = "Close"
        close.background = Ui.pressable(this, Ui.CHIP, Ui.CHIP_LINE, 22f)
        close.isClickable = true
        close.isFocusable = true
        close.setOnClickListener { finish() }
        head.addView(close, LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)).also { it.marginStart = Ui.dp(this, 12) })
        col.addView(head)

        // The card, edged in the answer's colour.
        val card = Ui.card(this)
        card.background = Ui.outlined(this, Ui.CARD, LevelStyle.colours(o.level).first, 22f)

        val top = Ui.row(this)
        top.gravity = Gravity.TOP
        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        left.addView(Ui.text(this, Ui.appName(o.app), 14f, Ui.DIM))
        left.addView(Ui.levelPill(this, o.level, 16f), Ui.wrapped(this, 8))
        top.addView(left, Ui.filling(this))
        val pay = Ui.text(this, Ui.money(o.pay), 40f, bold = true)
        pay.includeFontPadding = false
        top.addView(pay)
        card.addView(top)

        // The two numbers, each with the answer it got by itself and the goal for it.
        val goalKm = s.levels.perKm[1]
        val goalHour = s.levels.perHour[1]
        val stats = LinearLayout(this)
        stats.orientation = LinearLayout.HORIZONTAL
        stats.addView(stat(Ui.perKm(o.perKm), o.kmLevel, "goal ${Ui.money(goalKm)}"), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val hour = o.perHour
        stats.addView(
            stat(if (hour == null) "Not shown" else Ui.perHour(hour), o.hourLevel, "goal ${Ui.dollars(goalHour)}"),
            LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(this, 12) },
        )
        card.addView(stats, Ui.spaced(this, 16))

        val why = Ui.text(this, verdict(o, s), 15f, Ui.SOFT)
        why.setLineSpacing(0f, 1.25f)
        card.addView(why, Ui.spaced(this, 14))

        val chips = FlowLayout(this, 8)
        chips.addView(Ui.chip(this, Ui.legs(o.totalMin, o.totalKm)))
        val pickupMin = o.pickupMin
        if (!o.tripOnly && pickupMin != null) chips.addView(Ui.chip(this, "${Ui.minutes(pickupMin)} pickup"))
        card.addView(chips, Ui.spaced(this, 14))

        if (o.stops > 0) card.addView(Ui.note(this, Words.stops(o.stops)), Ui.spaced(this, 12))
        if (o.tripOnly) card.addView(Ui.note(this, Words.TRIP_ONLY), Ui.spaced(this, 8))

        card.addView(Ui.divider(this).also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, 14) })
        val pickupKm = o.pickupKm
        if (pickupKm != null) card.addView(line("Pickup", Ui.legs(o.pickupMin, pickupKm)))
        card.addView(line("Trip", Ui.legs(o.tripMin, o.tripKm)))
        card.addView(line("Whole trip", Ui.legs(o.totalMin, o.totalKm)))
        card.addView(line("Pay that would meet your goals", Ui.money(payToMeetGoals(o, s))))
        card.addView(line("You keep after car costs", Ui.money(o.keepTotal)))
        card.addView(line("Per km after car costs", Ui.perKm(o.keepPerKm)))
        col.addView(card, Ui.spaced(this, 14))

        val foot = Ui.text(
            this,
            "The rating is the one this offer got when it came in. The goals shown are your goals as they are now.",
            12f,
            Ui.LABEL,
        )
        foot.setLineSpacing(0f, 1.3f)
        col.addView(foot, Ui.spaced(this, 14))
        return col
    }

    /** One of the two big numbers, with its own answer under it. */
    private fun stat(value: String, level: Level?, goal: String): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(Ui.text(this, value, 22f, bold = true))
        val under = Ui.row(this)
        if (level != null) {
            val (bg, fg) = LevelStyle.colours(level)
            val pill = Ui.text(this, level.label, 12f, fg, bold = true)
            pill.background = Ui.rounded(this, bg, 10f)
            pill.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3))
            pill.includeFontPadding = false
            under.addView(pill)
        }
        under.addView(Ui.text(this, goal, 12f, Ui.DIM), Ui.wrapped(this, 0, if (level != null) 8 else 0))
        box.addView(under, Ui.wrapped(this, 6))
        return box
    }

    private fun line(name: String, value: String): View {
        val r = Ui.row(this)
        r.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11))
        r.addView(Ui.text(this, name, 15f, Ui.DIM), Ui.filling(this))
        r.addView(Ui.text(this, value, 15f, bold = true), Ui.wrapped(this, 0, 12))
        return r
    }

    companion object {
        private const val EXTRA = "offer"

        fun open(from: Activity, offer: SavedOffer) {
            val intent = Intent(from, DetailActivity::class.java)
            intent.putExtra(EXTRA, History.encode(offer))
            Nav.open(from, intent)
        }

        /** "12% under your goal", "5% over your goal", or right at it. */
        private fun against(value: Double, goal: Double): String {
            if (goal <= 0.0) return "at your goal"
            val percent = round(abs(value / goal - 1.0) * 100.0).toInt()
            return when {
                value >= goal -> if (percent == 0) "right at your goal" else "$percent% over your goal"
                else -> if (percent == 0) "just under your goal" else "$percent% under your goal"
            }
        }

        /** One plain sentence: which number decided the rating, and how far it is from the goal. */
        fun verdict(o: SavedOffer, s: Settings): String {
            if (o.underLowestPay) {
                val lowest = s.lowestPay
                return if (lowest != null && o.pay < lowest) {
                    "It pays less than your lowest pay of ${Ui.dollars(lowest)}, so it is rated Bad whatever the other numbers are."
                } else {
                    "It paid less than your lowest pay at the time, so it was rated Bad whatever the other numbers were."
                }
            }
            val km = "Pay per km is ${against(o.perKm, s.levels.perKm[1])}"
            val hour = o.perHour
            val hourLevel = o.hourLevel
            if (hour == null || hourLevel == null) {
                return "$km. The offer showed no minutes, so it is rated on pay per km alone."
            }
            val perHour = "pay per hour is ${against(hour, s.levels.perHour[1])}"
            return when {
                o.kmLevel.ordinal > hourLevel.ordinal -> "$km. The lower of the two numbers decides the rating."
                hourLevel.ordinal > o.kmLevel.ordinal ->
                    "P${perHour.substring(1)}. The lower of the two numbers decides the rating."
                else -> "$km and $perHour. Both numbers give ${o.kmLevel.label}."
            }
        }

        /**
         * The smallest pay that would have met every goal for this trip: the
         * goal per km times the whole distance, the goal per hour times the
         * whole time, and the lowest pay if that is switched on. The largest of
         * the three, rounded up to the cent.
         */
        fun payToMeetGoals(o: SavedOffer, s: Settings): Double {
            var need = s.levels.perKm[1] * o.totalKm
            val minutes = o.totalMin
            if (minutes != null) need = maxOf(need, s.levels.perHour[1] * minutes / 60.0)
            val lowest = s.lowestPay
            if (lowest != null) need = maxOf(need, lowest)
            return ceil(need * 100.0 - 1e-6) / 100.0
        }
    }
}
