package app.offercheck

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import offercheck.core.Level
import offercheck.core.SourceApp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.round

/**
 * The look of the app and the small helpers every screen uses. All screens are
 * built in code, with no layout files.
 *
 * Black background, white text. Colour is used only for the ratings and for
 * the green "on" state.
 */
object Ui {
    val BG: Int = Color.BLACK
    val CARD: Int = Color.parseColor("#121316")
    val LINE: Int = Color.parseColor("#2A2C31")
    val DIM: Int = Color.parseColor("#B8BCC4")
    val LABEL: Int = Color.parseColor("#A9AEB8")
    val SOFT: Int = Color.parseColor("#D0D3D9")
    val CHIP: Int = Color.parseColor("#1E2024")
    val CHIP_LINE: Int = Color.parseColor("#3A3D44")
    val PRESSED: Int = Color.parseColor("#2E3138")
    val GREEN: Int = Color.parseColor("#34C759")
    val NOTE_TEXT: Int = Color.parseColor("#FFD98A")
    val NOTE_BG: Int = Color.parseColor("#3A2A0A")

    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun dpf(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    /** Text sizes follow the phone's font size setting. */
    fun spf(ctx: Context, v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, ctx.resources.displayMetrics)

    // ---- text ----

    fun text(ctx: Context, value: String, sp: Float, colour: Int = Color.WHITE, bold: Boolean = false): TextView {
        val t = TextView(ctx)
        t.text = value
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(colour)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    /** The small grey label in capitals that sits over a value, e.g. LAST OFFER. */
    fun caps(ctx: Context, value: String): TextView {
        val t = text(ctx, value.uppercase(Locale.US), 12f, LABEL, bold = true)
        t.letterSpacing = 0.06f
        return t
    }

    // ---- shapes ----

    fun rounded(ctx: Context, colour: Int, radiusDp: Float): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(colour)
        d.cornerRadius = dpf(ctx, radiusDp)
        return d
    }

    fun outlined(ctx: Context, fill: Int, stroke: Int, radiusDp: Float): GradientDrawable {
        val d = rounded(ctx, fill, radiusDp)
        d.setStroke(dp(ctx, 1), stroke)
        return d
    }

    /**
     * A background that changes while a finger is on it, so every tap is seen.
     * The view has to be clickable for the pressed look to show.
     */
    fun pressable(ctx: Context, fill: Int, pressedFill: Int, radiusDp: Float, stroke: Int? = null): Drawable {
        val normal = if (stroke == null) rounded(ctx, fill, radiusDp) else outlined(ctx, fill, stroke, radiusDp)
        val down = if (stroke == null) rounded(ctx, pressedFill, radiusDp) else outlined(ctx, pressedFill, stroke, radiusDp)
        val states = StateListDrawable()
        states.addState(intArrayOf(android.R.attr.state_pressed), down)
        states.addState(intArrayOf(), normal)
        return states
    }

    /** The dark card most things sit in: 22dp corners and a thin border. Rows inside are clipped to its corners. */
    fun card(ctx: Context, padDp: Int = 18): LinearLayout {
        val c = LinearLayout(ctx)
        c.orientation = LinearLayout.VERTICAL
        c.background = outlined(ctx, CARD, LINE, 22f)
        c.clipToOutline = true
        val p = dp(ctx, padDp)
        c.setPadding(p, p, p, p)
        return c
    }

    fun divider(ctx: Context): View {
        val v = View(ctx)
        v.setBackgroundColor(LINE)
        v.layoutParams = LinearLayout.LayoutParams(MATCH, dp(ctx, 1))
        return v
    }

    // ---- layout ----

    fun spaced(ctx: Context, topDp: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(MATCH, WRAP)
        lp.topMargin = dp(ctx, topDp)
        return lp
    }

    fun wrapped(ctx: Context, topDp: Int = 0, startDp: Int = 0): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(WRAP, WRAP)
        lp.topMargin = dp(ctx, topDp)
        lp.marginStart = dp(ctx, startDp)
        return lp
    }

    /** Takes the room that is left in a row. */
    fun filling(ctx: Context, startDp: Int = 0): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(0, WRAP, 1f)
        lp.marginStart = dp(ctx, startDp)
        return lp
    }

    fun column(ctx: Context): LinearLayout {
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(ctx, 16), dp(ctx, 24), dp(ctx, 16), dp(ctx, 28))
        col.setBackgroundColor(BG)
        return col
    }

    fun row(ctx: Context): LinearLayout {
        val r = LinearLayout(ctx)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        return r
    }

    fun scroll(ctx: Context, col: LinearLayout): ScrollView {
        val s = ScrollView(ctx)
        s.setBackgroundColor(BG)
        s.isFillViewport = true
        s.addView(col, ViewGroup.LayoutParams(MATCH, WRAP))
        return s
    }

    /** Black behind everything, including the bars at the top and bottom of the phone. */
    fun darkWindow(a: Activity) {
        try {
            a.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(BG))
            a.window.statusBarColor = BG
            a.window.navigationBarColor = BG
        } catch (e: Exception) {
            // The theme already asks for black; this is only a second go at it.
        }
    }

    /** True when the driver switched animations off in Android's settings ("Remove animations"). */
    fun animationsOff(ctx: Context): Boolean = try {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    } catch (e: Exception) {
        false
    }

    // ---- things to tap ----

    /** The white pill: the main button of a screen. */
    fun pill(ctx: Context, label: String, onTap: () -> Unit): TextView {
        val b = text(ctx, label, 16f, Color.BLACK, bold = true)
        b.gravity = Gravity.CENTER
        b.minHeight = dp(ctx, 54)
        b.background = pressable(ctx, Color.WHITE, SOFT, 27f)
        b.setPadding(dp(ctx, 20), 0, dp(ctx, 20), 0)
        b.isClickable = true
        b.isFocusable = true
        b.setOnClickListener { onTap() }
        return b
    }

    /** A small grey rounded button, e.g. "My levels" at the top of the Offers page. */
    fun chipButton(ctx: Context, label: String, onTap: () -> Unit): TextView {
        val b = text(ctx, label, 14f, Color.WHITE, bold = true)
        b.gravity = Gravity.CENTER
        b.minHeight = dp(ctx, 44)
        b.background = pressable(ctx, CHIP, PRESSED, 22f)
        b.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0)
        b.isClickable = true
        b.isFocusable = true
        b.setOnClickListener { onTap() }
        return b
    }

    /** A quiet line of text to tap, for the things that are rarely needed. */
    fun link(ctx: Context, label: String, onTap: () -> Unit): TextView {
        val b = text(ctx, label, 14f, DIM)
        b.gravity = Gravity.CENTER_VERTICAL
        b.minHeight = dp(ctx, 48)
        b.paintFlags = b.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        b.background = pressable(ctx, Color.TRANSPARENT, CHIP, 12f)
        b.setPadding(dp(ctx, 8), 0, dp(ctx, 8), 0)
        b.isClickable = true
        b.isFocusable = true
        b.setOnClickListener { onTap() }
        return b
    }

    /** A grey info chip that is not tapped, e.g. "16 min · 8.0 km". */
    fun chip(ctx: Context, label: String): TextView {
        val c = text(ctx, label, 14f)
        c.background = rounded(ctx, CHIP, 18f)
        c.setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8))
        return c
    }

    /** The rounded label with an answer on it, in that answer's colour. */
    fun levelPill(ctx: Context, level: Level, sp: Float = 14f): TextView {
        val (bg, fg) = LevelStyle.colours(level)
        val p = text(ctx, level.label, sp, fg, bold = true)
        p.background = rounded(ctx, bg, 20f)
        p.setPadding(dp(ctx, 14), dp(ctx, 7), dp(ctx, 14), dp(ctx, 7))
        p.includeFontPadding = false
        return p
    }

    /** A yellow note line, the same look as the warnings on the on-screen card. */
    fun note(ctx: Context, message: String): TextView {
        val n = text(ctx, message, 14f, NOTE_TEXT)
        n.background = rounded(ctx, NOTE_BG, 12f)
        n.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
        return n
    }

    /** The top of a screen: a back arrow, the title, and optionally something on the right. */
    fun header(a: Activity, title: String, sp: Float = 28f, right: View? = null): LinearLayout {
        val r = row(a)
        val back = IconView(a, IconView.BACK, Color.WHITE)
        back.contentDescription = "Back"
        back.background = pressable(a, Color.TRANSPARENT, CHIP, 22f)
        back.isClickable = true
        back.isFocusable = true
        back.setOnClickListener { a.finish() }
        r.addView(back, LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)))
        r.addView(text(a, title, sp, bold = true), filling(a, 8))
        if (right != null) r.addView(right, wrapped(a, 0, 8))
        return r
    }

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
        sub: String? = null,
        labelColour: Int = DIM,
        valueWidthDp: Int = 78,
        onChange: (Double) -> Unit,
    ): LinearLayout {
        var value = initial
        val r = row(ctx)
        r.minimumHeight = dp(ctx, 56)

        val names = LinearLayout(ctx)
        names.orientation = LinearLayout.VERTICAL
        names.addView(text(ctx, label, 15f, labelColour))
        if (sub != null) names.addView(text(ctx, sub, 12f, LABEL))
        r.addView(names, filling(ctx))

        val shown = text(ctx, format(value), 18f, Color.WHITE, bold = true)
        shown.gravity = Gravity.CENTER

        fun move(by: Double) {
            value = round2((value + by).coerceIn(min, max))
            shown.text = format(value)
            onChange(value)
        }

        fun key(sign: String, about: String, by: Double, bigBy: Double): TextView {
            val k = text(ctx, sign, 22f, Color.WHITE, bold = true)
            k.gravity = Gravity.CENTER
            k.includeFontPadding = false
            k.background = pressable(ctx, CHIP, CHIP_LINE, 12f, CHIP_LINE)
            k.contentDescription = about
            k.isClickable = true
            k.isFocusable = true
            k.setOnClickListener { move(by) }
            k.setOnLongClickListener { move(bigBy); true }
            return k
        }

        r.addView(key("\u2212", "Lower $label", -step, -bigStep), LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44)))
        r.addView(shown, LinearLayout.LayoutParams(dp(ctx, valueWidthDp), WRAP))
        r.addView(key("+", "Raise $label", step, bigStep), LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44)))
        return r
    }

    /** One line with a name and a switch. Tapping anywhere on the line flips the switch. */
    fun switchRow(ctx: Context, label: String, sidePadDp: Int = 0, onChange: (Boolean) -> Unit): Pair<LinearLayout, Toggle> {
        val r = row(ctx)
        r.minimumHeight = dp(ctx, 56)
        r.setPadding(dp(ctx, sidePadDp), 0, dp(ctx, sidePadDp), 0)
        r.background = pressable(ctx, Color.TRANSPARENT, CHIP, 0f)
        r.addView(text(ctx, label, 15f), filling(ctx))
        val toggle = Toggle(ctx, big = false)
        toggle.contentDescription = label
        toggle.onChange = onChange
        r.addView(toggle, wrapped(ctx, 0, 12))
        r.isClickable = true
        r.setOnClickListener { toggle.flip() }
        return r to toggle
    }

    fun toast(ctx: Context, message: String, long: Boolean = false) {
        try {
            Toast.makeText(ctx, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            // A message that cannot be shown is not worth a crash.
        }
    }

    // ---- numbers and times as words ----

    fun money(x: Double): String = (if (x < 0) "-" else "") + String.format(Locale.US, "$%.2f", Math.abs(x))

    fun dollars(x: Double): String =
        if (x == round(x)) String.format(Locale.US, "$%.0f", x) else (if (x < 0) "-" else "") + String.format(Locale.US, "$%.2f", Math.abs(x))

    fun round2(x: Double): Double = round(x * 100.0) / 100.0

    fun perKm(x: Double): String = "${money(x)} /km"

    fun perHour(x: Double): String = "${dollars(round(x))} /hour"

    fun km(x: Double): String = String.format(Locale.US, "%.1f km", x)

    fun minutes(x: Double): String = "${round(x).toInt()} min"

    /** "16 min · 8.0 km", or just the distance when the offer showed no minutes. */
    fun legs(min: Double?, kilometres: Double): String =
        if (min == null) km(kilometres) else "${minutes(min)} \u00B7 ${km(kilometres)}"

    fun appName(app: SourceApp): String = when (app) {
        SourceApp.LYFT -> "Lyft"
        SourceApp.UBER -> "Uber"
        SourceApp.UNKNOWN -> "Offer"
    }

    /** "3:41 PM", or "15:41" when the phone is set to the 24-hour clock. */
    fun timeOf(ctx: Context, atMs: Long): String = try {
        DateFormat.getTimeFormat(ctx).format(Date(atMs))
    } catch (e: Exception) {
        ""
    }

    /** The time for today's offers; the day as well for older ones, e.g. "Dec 29, 3:41 PM". */
    fun whenOf(ctx: Context, atMs: Long): String {
        val then = Calendar.getInstance().apply { timeInMillis = atMs }
        val now = Calendar.getInstance()
        val sameDay = then.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        if (sameDay) return timeOf(ctx, atMs)
        return SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(atMs)) + ", " + timeOf(ctx, atMs)
    }

    /** "Wed, Dec 30 · 3:41 PM" */
    fun dayAndTime(ctx: Context, atMs: Long): String =
        SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(atMs)) + " \u00B7 " + timeOf(ctx, atMs)
}

/** Colours and thumb direction for each answer. Background first, then the text colour on it. */
object LevelStyle {
    fun colours(level: Level): Pair<Int, Int> = when (level) {
        Level.EXCELLENT -> Color.parseColor("#18803B") to Color.WHITE
        Level.GOOD -> Color.parseColor("#86D993") to Color.parseColor("#0B2A12")
        Level.FAIR -> Color.parseColor("#F5B400") to Color.parseColor("#1A1300")
        Level.BELOW_GOAL -> Color.parseColor("#F08A24") to Color.parseColor("#1F1000")
        Level.BAD -> Color.parseColor("#C62828") to Color.WHITE
    }

    /** Thumb up for the two green levels, sideways for fair, down for the two worst. */
    fun thumbRotation(level: Level): Float = when (level) {
        Level.EXCELLENT, Level.GOOD -> 0f
        Level.FAIR -> 90f
        Level.BELOW_GOAL, Level.BAD -> 180f
    }
}

/** Sentences that are shown in more than one place, so they always read the same. */
object Words {
    const val TRIP_ONLY = "Trip only. The drive to the pickup is not counted, so the real numbers are lower."

    fun stopCount(n: Int): String = if (n == 1) "1 stop" else "$n stops"

    fun stops(n: Int): String = "${stopCount(n)}. Waiting time is not counted, so the pay per hour will be lower."
}

/**
 * Moving between screens: a new screen slides in from the right, and going
 * back slides it out again. Android itself skips these when the driver has
 * animations switched off.
 */
object Nav {
    fun open(from: Activity, intent: Intent) {
        try {
            from.startActivity(intent)
            if (Build.VERSION.SDK_INT < 34) {
                if (Ui.animationsOff(from)) {
                    oldTransition(from, 0, 0)
                } else {
                    oldTransition(from, R.anim.slide_in_right, R.anim.slide_out_left)
                }
            }
        } catch (e: Exception) {
            Ui.toast(from, "That screen could not be opened")
        }
    }

    /** Called when a sliding screen is created. From Android 14 the screen itself says how it comes and goes. */
    fun slides(a: Activity) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                a.overrideActivityTransition(
                    Activity.OVERRIDE_TRANSITION_OPEN, R.anim.slide_in_right, R.anim.slide_out_left,
                )
                a.overrideActivityTransition(
                    Activity.OVERRIDE_TRANSITION_CLOSE, R.anim.slide_in_left, R.anim.slide_out_right,
                )
            } catch (e: Exception) {
                // The plain system animation is used instead.
            }
        }
    }

    /** Called right after a sliding screen is closed, for Android 13 and older. */
    fun closed(a: Activity) {
        if (Build.VERSION.SDK_INT < 34) {
            try {
                if (Ui.animationsOff(a)) {
                    oldTransition(a, 0, 0)
                } else {
                    oldTransition(a, R.anim.slide_in_left, R.anim.slide_out_right)
                }
            } catch (e: Exception) {
                // The plain system animation is used instead.
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun oldTransition(a: Activity, enter: Int, exit: Int) = a.overridePendingTransition(enter, exit)
}

/** A screen that is opened from another one: black, slides in from the right and back out. */
abstract class SlideScreen : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.darkWindow(this)
        Nav.slides(this)
    }

    override fun finish() {
        super.finish()
        Nav.closed(this)
    }
}
