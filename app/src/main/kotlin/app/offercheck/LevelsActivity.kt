package app.offercheck

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import offercheck.core.Level
import offercheck.core.Levels

/**
 * "My levels": where each answer starts, per km and per hour. Set once.
 * An offer has to pass both numbers of a level to get that answer.
 */
class LevelsActivity : Activity() {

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
        col.addView(Ui.text(this, "My levels", 26f, bold = true))
        col.addView(
            Ui.text(
                this,
                "Set where each answer starts. You do this once. An offer has to pass both numbers to get " +
                    "that answer. Tap for small steps, press and hold for big steps.",
                14f,
                Ui.GREY,
            ),
            Ui.spaced(this, 8),
        )

        val names = listOf("Excellent, from", "Good, from (your goal)", "Fair, from", "Below goal, from")
        val levels = listOf(Level.EXCELLENT, Level.GOOD, Level.FAIR, Level.BELOW_GOAL)
        for (i in 0 until 4) {
            col.addView(levelCard(i, names[i], levels[i]), Ui.spaced(this, 10))
        }

        val bad = LinearLayout(this)
        bad.orientation = LinearLayout.HORIZONTAL
        bad.gravity = Gravity.CENTER_VERTICAL
        bad.background = Ui.rounded(this, Ui.CARD, 14f)
        bad.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12))
        bad.addView(chip(Level.BAD), LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28)))
        val badText = Ui.text(this, "Bad: anything under the Below goal numbers", 14f, Ui.GREY)
        val badLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        badLp.marginStart = Ui.dp(this, 12)
        bad.addView(badText, badLp)
        col.addView(bad, Ui.spaced(this, 10))

        col.addView(Ui.button(this, "Save my levels") { save() }, Ui.spaced(this, 20))
        setContentView(Ui.scroll(this, col))
    }

    private fun levelCard(i: Int, name: String, level: Level): View {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = Ui.rounded(this, Ui.CARD, 14f)
        card.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10))

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(chip(level), LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28)))
        val title = Ui.text(this, name, 15f, bold = true)
        val titleLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        titleLp.marginStart = Ui.dp(this, 12)
        head.addView(title, titleLp)
        card.addView(head)

        card.addView(
            Ui.stepper(this, "per km", km[i], 0.01, 0.10, 0.10, 5.0, { Ui.money(it) }) { km[i] = it },
            Ui.spaced(this, 6),
        )
        card.addView(
            Ui.stepper(this, "per hour", hour[i], 0.5, 5.0, 5.0, 150.0, { Ui.dollars(it) }) { hour[i] = it },
            Ui.spaced(this, 4),
        )
        return card
    }

    private fun chip(level: Level): View {
        val v = View(this)
        v.background = Ui.rounded(this, LevelStyle.colours(level).first, 8f)
        return v
    }

    private fun save() {
        val levels = try {
            Levels(km.toList(), hour.toList())
        } catch (e: IllegalArgumentException) {
            Toast.makeText(
                this,
                "Not saved: a level can't start above the one over it. Check the order from Excellent down.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        Prefs.saveLevels(this, levels)
        Prefs.refreshHub(this)
        Toast.makeText(this, "Levels saved", Toast.LENGTH_SHORT).show()
        finish()
    }
}
