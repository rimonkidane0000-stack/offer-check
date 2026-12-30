package app.offercheck

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import offercheck.core.Level
import java.util.Locale
import kotlin.math.round

/** Small helpers shared by the app's screens. All screens are built in code, with no layout files. */
object Ui {
    val BG: Int = Color.parseColor("#0E0F11")
    val CARD: Int = Color.parseColor("#17181C")
    val GREY: Int = Color.parseColor("#D0D3D9")
    val DIM: Int = Color.parseColor("#B8BCC4")

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun dpf(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    fun text(ctx: Context, value: String, sp: Float, colour: Int = Color.WHITE, bold: Boolean = false): TextView {
        val t = TextView(ctx)
        t.text = value
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(colour)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    fun button(ctx: Context, label: String, onTap: () -> Unit): Button {
        val b = Button(ctx)
        b.text = label
        b.isAllCaps = false
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        b.setOnClickListener { onTap() }
        return b
    }

    fun spaced(ctx: Context, topDp: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(ctx, topDp)
        return lp
    }

    fun column(ctx: Context): LinearLayout {
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(ctx, 20), dp(ctx, 28), dp(ctx, 20), dp(ctx, 28))
        col.setBackgroundColor(BG)
        return col
    }

    fun scroll(ctx: Context, col: LinearLayout): ScrollView {
        val s = ScrollView(ctx)
        s.setBackgroundColor(BG)
        s.addView(col)
        return s
    }

    fun rounded(ctx: Context, colour: Int, radiusDp: Float): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(colour)
        d.cornerRadius = dpf(ctx, radiusDp)
        return d
    }

    fun money(x: Double): String = String.format(Locale.US, "$%.2f", x)

    fun dollars(x: Double): String =
        if (x == round(x)) String.format(Locale.US, "$%.0f", x) else String.format(Locale.US, "$%.2f", x)

    fun round2(x: Double): Double = round(x * 100.0) / 100.0

    /**
     * One line with a name, a minus button, the value and a plus button.
     * A tap moves by [step]; press and hold moves by [bigStep].
     */
    fun stepper(
        ctx: Context,
        label: String,
        initial: Double,
        step: Double,
        bigStep: Double,
        min: Double,
        max: Double,
        format: (Double) -> String,
        onChange: (Double) -> Unit,
    ): LinearLayout {
        var value = initial
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL

        row.addView(
            text(ctx, label, 14f, DIM),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )

        val shown = text(ctx, format(value), 17f, Color.WHITE, bold = true)
        shown.gravity = Gravity.CENTER

        fun move(by: Double) {
            value = round2((value + by).coerceIn(min, max))
            shown.text = format(value)
            onChange(value)
        }

        val minus = Button(ctx)
        minus.text = "−"
        minus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        minus.contentDescription = "Lower $label"
        minus.setOnClickListener { move(-step) }
        minus.setOnLongClickListener { move(-bigStep); true }

        val plus = Button(ctx)
        plus.text = "+"
        plus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        plus.contentDescription = "Raise $label"
        plus.setOnClickListener { move(step) }
        plus.setOnLongClickListener { move(bigStep); true }

        row.addView(minus, LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 48)))
        row.addView(shown, LinearLayout.LayoutParams(dp(ctx, 84), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(plus, LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 48)))
        return row
    }
}

/** Colours and thumb direction for each answer. Background first, then the text colour on it. */
object LevelStyle {
    fun colours(level: Level): Pair<Int, Int> = when (level) {
        Level.EXCELLENT -> Color.parseColor("#15803D") to Color.WHITE
        Level.GOOD -> Color.parseColor("#86D993") to Color.parseColor("#0B2E13")
        Level.FAIR -> Color.parseColor("#F5B400") to Color.parseColor("#1A1300")
        Level.BELOW_GOAL -> Color.parseColor("#F08A24") to Color.parseColor("#2A1400")
        Level.BAD -> Color.parseColor("#C62828") to Color.WHITE
    }

    /** Thumb up for the two green levels, sideways for fair, down for the two worst. */
    fun thumbRotation(level: Level): Float = when (level) {
        Level.EXCELLENT, Level.GOOD -> 0f
        Level.FAIR -> 90f
        Level.BELOW_GOAL, Level.BAD -> 180f
    }
}
