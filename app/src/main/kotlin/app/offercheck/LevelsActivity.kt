package app.offercheck

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import offercheck.core.Level
import offercheck.core.Levels

/**
 * "My levels": where each answer starts, per km and per hour. Set once.
 * An offer has to pass both numbers of a level to get that answer.
 */
class LevelsActivity : SlideScreen() {

    private val km = DoubleArray(4)
    private val hour = DoubleArray(4)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val current = Prefs.settings(this).levels
        for (i in 0 until 4) {
            km[i] = current.perKm[i]
            hour[i] = current.perHour[i]
        }

        val col = Ui.column(this)
        col.addView(Ui.header(this, "My levels"))
        val intro = Ui.text(
            this,
            "Set where each answer starts. You do this once. An offer has to pass both numbers to get " +
                "that answer. Tap for small steps, press and hold for big steps.",
            14f,
            Ui.DIM,
        )
        intro.setLineSpacing(0f, 1.3f)
        col.addView(intro, Ui.spaced(this, 10))

        val names = listOf("Excellent, from", "Good, from (your goal)", "Fair, from", "Below goal, from")
        val levels = listOf(Level.EXCELLENT, Level.GOOD, Level.FAIR, Level.BELOW_GOAL)
        for (i in 0 until 4) {
            col.addView(levelCard(i, names[i], levels[i]), Ui.spaced(this, 12))
        }

        val bad = Ui.card(this, padDp = 16)
        bad.orientation = LinearLayout.HORIZONTAL
        bad.gravity = android.view.Gravity.CENTER_VERTICAL
        bad.addView(swatch(Level.BAD), LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28)))
        bad.addView(Ui.text(this, "Bad: anything under the Below goal numbers", 14f, Ui.DIM), Ui.filling(this, 12))
        col.addView(bad, Ui.spaced(this, 12))

        col.addView(Ui.pill(this, "Save my levels") { save() }, Ui.spaced(this, 20))
        setContentView(Ui.scroll(this, col))
    }

    private fun levelCard(i: Int, name: String, level: Level): View {
        val card = Ui.card(this, padDp = 16)

        val head = Ui.row(this)
        head.addView(swatch(level), LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28)))
        head.addView(Ui.text(this, name, 16f, bold = true), Ui.filling(this, 12))
        card.addView(head)

        card.addView(
            Ui.stepper(this, "Per km", km[i], 0.01, 0.10, 0.10, 5.0, { Ui.money(it) }) { km[i] = it },
            Ui.spaced(this, 6),
        )
        card.addView(
            Ui.stepper(this, "Per hour", hour[i], 0.5, 5.0, 5.0, 150.0, { Ui.dollars(it) }) { hour[i] = it },
            Ui.spaced(this, 0),
        )
        return card
    }

    /** A small square in the answer's colour. */
    private fun swatch(level: Level): View {
        val v = View(this)
        v.background = Ui.rounded(this, LevelStyle.colours(level).first, 8f)
        return v
    }

    private fun save() {
        val levels = try {
            Levels(km.toList(), hour.toList())
        } catch (e: IllegalArgumentException) {
            Ui.toast(
                this,
                "Not saved: a level can't start above the one over it. Check the order from Excellent down.",
                long = true,
            )
            return
        }
        Prefs.saveLevels(this, levels)
        Prefs.refreshHub(this)
        Ui.toast(this, "Levels saved")
        finish()
    }
}
