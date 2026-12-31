package app.offercheck

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import offercheck.core.History
import offercheck.core.Level
import offercheck.core.SavedOffer
import offercheck.core.SourceApp

/**
 * The Offers page: the last 10, 20 or 30 offers as a chart, how many were
 * worth it, which goals the others missed, and the list itself. Tapping an
 * offer opens it in detail.
 *
 * Every number on the page comes from [History.summarise]; nothing is worked
 * out a second time here.
 */
class OffersActivity : SlideScreen() {

    private var take = 10
    private lateinit var body: LinearLayout
    private val segments = ArrayList<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        take = Prefs.offersTake(this)

        val col = Ui.column(this)
        col.setPadding(Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 24))
        col.addView(
            Ui.header(
                this,
                "Offers",
                right = Ui.chipButton(this, "My levels") { Nav.open(this, Intent(this, LevelsActivity::class.java)) },
            ),
        )
        col.addView(segmented(), Ui.spaced(this, 14))
        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        col.addView(body, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        setContentView(Ui.scroll(this, col))
    }

    override fun onResume() {
        super.onResume()
        // The goals may have been changed on "My levels", and new offers may have come in.
        Prefs.refreshHub(this)
        fill()
    }

    /** Last 10 / Last 20 / Last 30. The choice is remembered. */
    private fun segmented(): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.background = Ui.rounded(this, Ui.CHIP, 26f)
        val pad = Ui.dp(this, 4)
        bar.setPadding(pad, pad, pad, pad)
        for (n in listOf(10, 20, 30)) {
            val seg = Ui.text(this, "Last $n", 15f, bold = true)
            seg.gravity = Gravity.CENTER
            seg.minHeight = Ui.dp(this, 44)
            seg.tag = n
            seg.isClickable = true
            seg.isFocusable = true
            seg.setOnClickListener {
                if (take != n) {
                    take = n
                    Prefs.saveOffersTake(this, n)
                    fill()
                }
            }
            segments.add(seg)
            val lp = LinearLayout.LayoutParams(0, Ui.WRAP, 1f)
            if (n != 10) lp.marginStart = pad
            bar.addView(seg, lp)
        }
        return bar
    }

    private fun paintSegments() {
        for (seg in segments) {
            val chosen = seg.tag == take
            seg.setTextColor(if (chosen) Color.BLACK else Color.WHITE)
            seg.background = if (chosen) {
                Ui.pressable(this, Color.WHITE, Ui.SOFT, 22f)
            } else {
                Ui.pressable(this, Color.TRANSPARENT, Ui.PRESSED, 22f)
            }
            seg.contentDescription = "Last ${seg.tag} offers" + if (chosen) ", chosen" else ""
        }
    }

    private fun fill() {
        paintSegments()
        body.removeAllViews()
        val all = try {
            HistoryStore.list(this)
        } catch (e: Exception) {
            emptyList()
        }
        val shown = all.take(take) // the list is kept newest first
        if (shown.isEmpty()) {
            body.addView(emptyCard(), Ui.spaced(this, 14))
        } else {
            val sum = History.summarise(all, take, Hub.settings)
            body.addView(chartCard(shown, sum), Ui.spaced(this, 14))
            body.addView(goalsCard(sum), Ui.spaced(this, 14))
            body.addView(listCard(shown), Ui.spaced(this, 14))
        }
        val foot = Ui.text(
            this,
            "Only your last ${History.CAP} offers are kept, on this phone only. No rider names.",
            12f,
            Ui.LABEL,
        )
        foot.gravity = Gravity.CENTER
        foot.setLineSpacing(0f, 1.3f)
        body.addView(foot, Ui.spaced(this, 16))
    }

    private fun emptyCard(): View {
        val card = Ui.card(this)
        card.addView(Ui.text(this, "No offers yet", 22f, bold = true))
        val line = Ui.text(
            this,
            "Offers will show up here as they come in while you drive. Each one is kept with its rating, " +
                "so you can look back at what you were sent.",
            15f,
            Ui.DIM,
        )
        line.setLineSpacing(0f, 1.3f)
        card.addView(line, Ui.spaced(this, 8))
        return card
    }

    /** "N of M worth it", the bar chart with the goal line, and the count for each answer. */
    private fun chartCard(shown: List<SavedOffer>, sum: History.Summary): View {
        val card = Ui.card(this)

        val head = Ui.row(this)
        head.gravity = Gravity.BOTTOM
        head.addView(Ui.text(this, "${sum.worthIt} of ${sum.total} worth it", 26f, bold = true), Ui.filling(this))
        head.addView(Ui.text(this, "Good or better", 14f, Ui.DIM), Ui.wrapped(this, 0, 8))
        card.addView(head)

        val chart = BarChartView(this)
        chart.set(shown.reversed().map { it.perKm to it.level }, sum.goalPerKm)
        chart.contentDescription = "Chart of pay per km for the last ${sum.total} offers. " +
            "${sum.metPerKm} reached your goal of ${Ui.money(sum.goalPerKm)} per km."
        card.addView(chart, LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 150)).also { it.topMargin = Ui.dp(this, 16) })

        card.addView(
            Ui.text(this, "Each bar is one offer's pay per km. Oldest on the left, newest on the right.", 12f, Ui.LABEL),
            Ui.spaced(this, 12),
        )

        val chips = FlowLayout(this, 8)
        for (level in Level.values()) {
            val chip = Ui.row(this)
            chip.background = Ui.rounded(this, Ui.CHIP, 20f)
            chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 9), Ui.dp(this, 14), Ui.dp(this, 9))
            val dot = View(this)
            val round = GradientDrawable()
            round.shape = GradientDrawable.OVAL
            round.setColor(LevelStyle.colours(level).first)
            dot.background = round
            chip.addView(dot, LinearLayout.LayoutParams(Ui.dp(this, 10), Ui.dp(this, 10)))
            chip.addView(Ui.text(this, "${level.label} ${sum.counts[level] ?: 0}", 14f, bold = true), Ui.wrapped(this, 0, 8))
            chips.addView(chip)
        }
        card.addView(chips, Ui.spaced(this, 14))
        return card
    }

    /** "X of M met all your goals", then each goal by itself, then the two apps. */
    private fun goalsCard(sum: History.Summary): View {
        val card = Ui.card(this)

        val head = Ui.row(this)
        val ring = RingView(this)
        ring.set(sum.metAllPercent)
        head.addView(ring, LinearLayout.LayoutParams(Ui.dp(this, 64), Ui.dp(this, 64)))
        val words = LinearLayout(this)
        words.orientation = LinearLayout.VERTICAL
        words.addView(Ui.text(this, "${sum.metAll} of ${sum.total} met all your goals", 18f, bold = true))
        val under = when {
            sum.metAll == sum.total -> "Every one of them"
            else -> "Which goals the others missed"
        }
        words.addView(Ui.text(this, under, 13f, Ui.DIM), Ui.wrapped(this, 4))
        head.addView(words, Ui.filling(this, 14))
        card.addView(head)

        card.addView(meter("Per km \u00B7 ${Ui.money(sum.goalPerKm)}", sum.metPerKm, sum.total), Ui.spaced(this, 16))
        card.addView(meter("Per hour \u00B7 ${Ui.dollars(sum.goalPerHour)}", sum.metPerHour, sum.total), Ui.spaced(this, 16))
        // With the lowest pay switched off there is no such goal to meet.
        val lowest = sum.lowestPay
        if (lowest != null) {
            card.addView(meter("Lowest pay \u00B7 ${Ui.dollars(lowest)}", sum.metLowestPay, sum.total), Ui.spaced(this, 16))
        }

        card.addView(Ui.text(this, "All goals met, by app", 15f, bold = true), Ui.spaced(this, 20))
        for (app in listOf(SourceApp.LYFT, SourceApp.UBER)) {
            val tally = sum.byApp[app] ?: History.Tally(0, 0)
            card.addView(meter(Ui.appName(app), tally.met, tally.of), Ui.spaced(this, 16))
        }

        val foot = Ui.text(this, "Counted against your goals as they are now.", 12f, Ui.LABEL)
        card.addView(foot, Ui.spaced(this, 16))
        return card
    }

    private fun meter(label: String, met: Int, of: Int): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val line = Ui.row(this)
        line.addView(Ui.text(this, label, 15f, Ui.SOFT), Ui.filling(this))
        line.addView(Ui.text(this, "$met / $of", 15f, bold = true))
        box.addView(line)
        val bar = MeterView(this)
        bar.set(met, of)
        box.addView(bar, LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 6)).also { it.topMargin = Ui.dp(this, 8) })
        box.contentDescription = "$label: $met of $of"
        return box
    }

    /** The offers themselves, newest first. */
    private fun listCard(shown: List<SavedOffer>): View {
        val card = Ui.card(this, padDp = 0)
        shown.forEachIndexed { i, offer ->
            if (i > 0) card.addView(Ui.divider(this))
            card.addView(offerRow(offer), LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        }
        return card
    }

    private fun offerRow(o: SavedOffer): View {
        val r = Ui.row(this)
        r.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14))
        r.background = Ui.pressable(this, Color.TRANSPARENT, Ui.CHIP, 0f)

        // The app's name in words on a white square. No logos.
        val badge = FrameLayout(this)
        badge.background = Ui.rounded(this, Color.WHITE, 14f)
        val name = Ui.text(this, Ui.appName(o.app), 13f, Color.BLACK, bold = true)
        badge.addView(name, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.gravity = Gravity.CENTER })
        r.addView(badge, LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)))

        val mid = LinearLayout(this)
        mid.orientation = LinearLayout.VERTICAL
        mid.addView(Ui.text(this, Ui.money(o.pay), 22f, bold = true))
        val trip = listOfNotNull(
            Ui.whenOf(this, o.atMs),
            Ui.km(o.totalKm),
            o.totalMin?.let { Ui.minutes(it) },
        ).joinToString(" \u00B7 ")
        mid.addView(Ui.text(this, trip, 13f, Ui.DIM), Ui.wrapped(this, 3))
        val notes = listOfNotNull(
            if (o.stops > 0) Words.stopCount(o.stops) else null,
            if (o.tripOnly) "Trip only" else null,
        )
        if (notes.isNotEmpty()) {
            mid.addView(Ui.text(this, notes.joinToString(" \u00B7 "), 12f, Ui.LABEL), Ui.wrapped(this, 3))
        }
        r.addView(mid, Ui.filling(this, 14))

        val end = LinearLayout(this)
        end.orientation = LinearLayout.VERTICAL
        end.gravity = Gravity.END
        end.addView(Ui.levelPill(this, o.level))
        end.addView(Ui.text(this, Ui.perKm(o.perKm), 13f, Ui.DIM), Ui.wrapped(this, 6))
        r.addView(end, Ui.wrapped(this, 0, 8))

        r.isClickable = true
        r.isFocusable = true
        r.contentDescription = "${Ui.appName(o.app)}, ${o.level.label}, ${Ui.money(o.pay)}, $trip. Opens the details."
        r.setOnClickListener { DetailActivity.open(this, o) }
        return r
    }
}
