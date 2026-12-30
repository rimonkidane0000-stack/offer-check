package app.offercheck.practice

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/** The practice screens that are NOT offers. Offer Check must show no box on any of them. */
object Pages {

    fun mapColour(uber: Boolean, light: Boolean): Int = when {
        !uber -> Color.parseColor("#232A3B")
        light -> Color.parseColor("#E4E9EC")
        else -> Color.parseColor("#27313A")
    }

    fun build(ctx: Context, s: Scenario, onClose: () -> Unit): View =
        if (s.kind == Kind.UBER_MAP) uberMap(ctx, s, onClose) else textPage(ctx, s, onClose)

    /**
     * A Lyft page with money and distances on it but no offer, e.g. the home
     * page with suggested scheduled rides. The reader is handed exactly these
     * lines, each as its own line.
     */
    private fun textPage(ctx: Context, s: Scenario, onClose: () -> Unit): View {
        val root = HandedFrame(ctx, s.lines, chatty = true)
        root.setBackgroundColor(Color.parseColor("#12111F"))

        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(Kit.dp(ctx, 20), Kit.dp(ctx, 20), Kit.dp(ctx, 20), Kit.dp(ctx, 20))

        val top = LinearLayout(ctx)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        val hint = Kit.text(ctx, "Practice page with no offer. Tap the X or press back to close.", 13f, Color.parseColor("#B9B6C9"))
        top.addView(hint, LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
        val cross = CrossView(ctx, Color.WHITE, Color.parseColor("#3A3757"))
        cross.setOnClickListener { onClose() }
        top.addView(cross, LinearLayout.LayoutParams(Kit.dp(ctx, 40), Kit.dp(ctx, 40)))
        col.addView(top)

        for (line in s.lines) {
            val money = line.startsWith("$")
            val caps = line == line.uppercase() && line.any { it.isLetter() }
            val t = when {
                line == "Go Online" -> Kit.text(ctx, line, 18f, Color.parseColor("#15102B"), bold = true).apply {
                    gravity = Gravity.CENTER
                    background = Kit.rounded(ctx, Color.parseColor("#B9A7FF"), 26f)
                    setPadding(0, Kit.dp(ctx, 14), 0, Kit.dp(ctx, 14))
                }
                caps -> Kit.text(ctx, line, 12f, Color.parseColor("#B9A7FF"), bold = true)
                money -> Kit.text(ctx, line, 22f, Color.WHITE, bold = true)
                else -> Kit.text(ctx, line, 16f, Color.WHITE)
            }
            col.addView(t, Kit.row(ctx, if (caps) 18 else 8))
        }

        val scroll = ScrollView(ctx)
        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH))
        return root
    }

    /**
     * Uber's map with no offer: the earnings total in a black pill at the top,
     * street names, one distance label on the map and the white "You're
     * online" panel at the bottom. The pill and the distance together look a
     * little like an offer ("$10.33" and "0.1 km") and must not be rated.
     * Nothing here is handed to a screen reader; it can only be read from a picture.
     */
    private fun uberMap(ctx: Context, s: Scenario, onClose: () -> Unit): View {
        val root = HandedFrame(ctx, emptyList(), chatty = false)
        root.setBackgroundColor(Color.parseColor("#E4E9EC"))
        val m = ctx.resources.displayMetrics
        val w = m.widthPixels
        val h = m.heightPixels
        val road = Color.WHITE

        fun strip(left: Float, top: Float, width: Float, height: Float) {
            val v = View(ctx)
            v.setBackgroundColor(road)
            val lp = FrameLayout.LayoutParams((w * width).toInt(), (h * height).toInt(), Gravity.TOP or Gravity.START)
            lp.leftMargin = (w * left).toInt()
            lp.topMargin = (h * top).toInt()
            root.addView(v, lp)
        }

        fun label(value: String, left: Float, top: Float, chip: Boolean = false) {
            val t = Kit.text(ctx, value, 14f, Color.parseColor(if (chip) "#000000" else "#4A4F55"), bold = chip)
            if (chip) {
                t.background = Kit.rounded(ctx, Color.WHITE, 6f)
                t.setPadding(Kit.dp(ctx, 8), Kit.dp(ctx, 4), Kit.dp(ctx, 8), Kit.dp(ctx, 4))
            }
            val lp = FrameLayout.LayoutParams(Kit.WRAP, Kit.WRAP, Gravity.TOP or Gravity.START)
            lp.leftMargin = (w * left).toInt()
            lp.topMargin = (h * top).toInt()
            root.addView(t, lp)
        }

        strip(0f, 0.26f, 1f, 0.022f)
        strip(0f, 0.52f, 1f, 0.03f)
        strip(0.30f, 0f, 0.05f, 1f)
        strip(0.74f, 0f, 0.04f, 1f)

        label("118 Ave NW", 0.40f, 0.225f)
        label("82 St NW", 0.06f, 0.36f)
        label("0.1 km", 0.44f, 0.44f, chip = true)
        label("Yellowhead Trail NW", 0.38f, 0.485f)
        label("Fort Rd NW", 0.80f, 0.62f)

        val pill = Kit.text(ctx, s.pay, 20f, Color.WHITE, bold = true)
        pill.background = Kit.rounded(ctx, Color.BLACK, 24f)
        pill.setPadding(Kit.dp(ctx, 22), Kit.dp(ctx, 10), Kit.dp(ctx, 22), Kit.dp(ctx, 10))
        val pillLp = FrameLayout.LayoutParams(Kit.WRAP, Kit.WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        pillLp.topMargin = Kit.dp(ctx, 16)
        root.addView(pill, pillLp)

        val panel = Kit.text(ctx, "You're online", 20f, Color.BLACK, bold = true)
        panel.gravity = Gravity.CENTER
        panel.setBackgroundColor(Color.WHITE)
        root.addView(panel, FrameLayout.LayoutParams(Kit.MATCH, Kit.dp(ctx, 96), Gravity.BOTTOM))

        // A drawn X (not a letter) to close the page; the back button works too.
        val cross = CrossView(ctx, Color.WHITE, Color.parseColor("#55606A"))
        cross.setOnClickListener { onClose() }
        val crossLp = FrameLayout.LayoutParams(Kit.dp(ctx, 40), Kit.dp(ctx, 40), Gravity.TOP or Gravity.END)
        crossLp.topMargin = Kit.dp(ctx, 14)
        crossLp.rightMargin = Kit.dp(ctx, 14)
        root.addView(cross, crossLp)
        return root
    }
}
