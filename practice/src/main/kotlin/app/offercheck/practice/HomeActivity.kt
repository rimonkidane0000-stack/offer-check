package app.offercheck.practice

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The driver's choices on the home screen, kept between visits. */
object Store {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("practice", Context.MODE_PRIVATE)

    fun popup(ctx: Context): Boolean = prefs(ctx).getBoolean("popup", false)
    fun delaySeconds(ctx: Context): Int = prefs(ctx).getInt("delay", 0)
    fun light(ctx: Context): Boolean = prefs(ctx).getBoolean("light", false)
    fun quiet(ctx: Context): Boolean = prefs(ctx).getBoolean("quiet", false)

    fun setPopup(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("popup", v).apply()
    fun setDelaySeconds(ctx: Context, v: Int) = prefs(ctx).edit().putInt("delay", v).apply()
    fun setLight(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("light", v).apply()
    fun setQuiet(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("quiet", v).apply()
}

/**
 * The home screen of a practice app: how and when to show, then one button
 * per practice screen.
 *
 * The whole screen sits in a HandedFrame with an empty list, so Offer Check
 * is handed none of its words and can never take this screen for an offer.
 * The Uber one can still be read from a picture, so no line on it starts with
 * a button word (Accept, Match, Add, Decline) or has "$" next to a distance.
 */
class HomeActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var pendingPage: Runnable? = null
    private var inFront = false
    private var status: TextView? = null
    private var permissionBox: View? = null

    private val uber: Boolean get() = Brand.isUber(this)
    private val accent: Int get() = Color.parseColor(if (uber) "#2E6FEE" else "#B9A7FF")
    private val onAccent: Int get() = if (uber) Color.WHITE else Color.parseColor("#15102B")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        refreshPermission()
    }

    override fun onPause() {
        inFront = false
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        pendingPage = null
        super.onDestroy()
    }

    // ---- the screen ----

    private fun build(): View {
        val root = HandedFrame(this, emptyList(), chatty = false)
        root.setBackgroundColor(BG)

        val page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL

        // The title and the message line stay put while the rest scrolls.
        val head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(20), dp(24), dp(20), dp(10))
        head.addView(Kit.text(this, Brand.name(this), 26f, Color.WHITE, bold = true))
        val line = Kit.text(this, "Pick how to show it, then tap a practice screen.", 15f, accent, bold = true)
        status = line
        head.addView(line, Kit.row(this, 8))
        page.addView(head)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(4), dp(20), dp(32))

        col.addView(
            Kit.text(
                this,
                "Shows practice ride offers, so Offer Check can be tested without waiting for a real one.",
                15f,
                DIM,
            ),
        )

        val box = permissionBox()
        permissionBox = box
        col.addView(box, Kit.row(this, 14))

        col.addView(heading("Show it"))
        col.addView(
            choice(listOf("In this app", "As a popup over other apps"), if (Store.popup(this)) 1 else 0) {
                Store.setPopup(this, it == 1)
            },
            Kit.row(this, 8),
        )

        col.addView(heading("Start after"))
        val delays = listOf(0, 3, 5, 10)
        col.addView(
            choice(listOf("Now", "3 s", "5 s", "10 s"), delays.indexOf(Store.delaySeconds(this)).coerceAtLeast(0)) {
                Store.setDelaySeconds(this, delays[it])
            },
            Kit.row(this, 8),
        )
        col.addView(note("A wait gives you time to switch to another app before a popup comes."), Kit.row(this, 6))

        if (uber) {
            col.addView(heading("Card colour"))
            col.addView(
                choice(listOf("Dark", "Light"), if (Store.light(this)) 1 else 0) { Store.setLight(this, it == 1) },
                Kit.row(this, 8),
            )
            col.addView(heading("Popup type"))
            col.addView(
                choice(listOf("Normal", "Quiet"), if (Store.quiet(this)) 1 else 0) { Store.setQuiet(this, it == 1) },
                Kit.row(this, 8),
            )
            col.addView(
                note(
                    "Quiet: the popup arrives without Android announcing a new window, which is harder " +
                        "for Offer Check to notice. A quiet popup cannot be tapped and closes by itself after 15 seconds.",
                ),
                Kit.row(this, 6),
            )
        }

        col.addView(heading("Practice screens"))
        val list = Scenarios.all(uber)
        for (i in list.indices) {
            val s = list[i]
            val extra = if (s.kind == Kind.OFFER) "" else " Always shown in this app."
            col.addView(bigButton(s.title, s.expect + extra, CARD, Color.WHITE) { startScenario(i) }, Kit.row(this, 10))
        }

        col.addView(heading("Lyft and Uber together"))
        col.addView(
            bigButton(
                "Both at once",
                "Shows this app's first offer and the first offer of ${Brand.otherName(this)} as popups at the same moment. " +
                    "Two boxes should appear.",
                accent,
                onAccent,
            ) { startBoth() },
            Kit.row(this, 10),
        )

        col.addView(
            bigButton(
                "Stop / clear",
                if (uber) "Removes any practice offer and the round Uber button." else "Removes any practice offer.",
                Color.parseColor("#3A1F22"),
                Color.WHITE,
            ) { clear() },
            Kit.row(this, 22),
        )

        val scroll = ScrollView(this)
        scroll.addView(col)
        page.addView(scroll, LinearLayout.LayoutParams(Kit.MATCH, 0, 1f))
        root.addView(page, FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH))
        return root
    }

    private fun heading(value: String): TextView {
        val t = Kit.text(this, value, 13f, DIM, bold = true)
        t.setPadding(0, dp(22), 0, 0)
        return t
    }

    private fun note(value: String): TextView = Kit.text(this, value, 13f, DIM)

    /** A row of options where exactly one is picked. */
    private fun choice(labels: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val items = ArrayList<TextView>()

        fun paint(picked: Int) {
            for (i in items.indices) {
                items[i].background = Kit.rounded(this, if (i == picked) accent else CARD, 12f)
                items[i].setTextColor(if (i == picked) onAccent else Color.WHITE)
            }
        }

        for (i in labels.indices) {
            val t = Kit.text(this, labels[i], 15f, Color.WHITE, bold = true)
            t.gravity = Gravity.CENTER
            t.minHeight = dp(48)
            t.setPadding(dp(8), dp(8), dp(8), dp(8))
            t.setOnClickListener {
                paint(i)
                onPick(i)
            }
            val lp = LinearLayout.LayoutParams(0, Kit.MATCH, 1f)
            if (i > 0) lp.marginStart = dp(8)
            row.addView(t, lp)
            items.add(t)
        }
        paint(selected)
        return row
    }

    /** A large button with a bold name and a smaller line saying what should happen. */
    private fun bigButton(title: String, detail: String, back: Int, ink: Int, onTap: () -> Unit): View {
        val b = LinearLayout(this)
        b.orientation = LinearLayout.VERTICAL
        b.background = Kit.rounded(this, back, 14f)
        b.setPadding(dp(16), dp(14), dp(16), dp(14))
        b.addView(Kit.text(this, title, 17f, ink, bold = true))
        val d = Kit.text(this, detail, 13f, ink)
        d.alpha = 0.8f
        b.addView(d, Kit.row(this, 4))
        b.setOnClickListener { onTap() }
        return b
    }

    private fun permissionBox(): View {
        val b = LinearLayout(this)
        b.orientation = LinearLayout.VERTICAL
        b.background = Kit.rounded(this, Color.parseColor("#3A2A0A"), 14f)
        b.setPadding(dp(16), dp(14), dp(16), dp(14))
        b.addView(
            Kit.text(
                this,
                "${Brand.name(this)} is not allowed to show over other apps yet. Popups need that. " +
                    "Tap the button, find ${Brand.name(this)} and switch it on, then come back.",
                14f,
                Color.parseColor("#FFD98A"),
            ),
        )
        val go = Kit.text(this, "Allow showing over other apps", 16f, Color.parseColor("#1A1300"), bold = true)
        go.gravity = Gravity.CENTER
        go.minHeight = dp(48)
        go.background = Kit.rounded(this, Color.parseColor("#F5B400"), 12f)
        go.setOnClickListener { openPermissionSettings() }
        b.addView(go, Kit.row(this, 10))
        return b
    }

    private fun refreshPermission() {
        permissionBox?.visibility = if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE
    }

    private fun openPermissionSettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            try {
                // Some phones only have the list of all apps.
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (e2: Exception) {
                say("Open the phone's Settings, search for \"display over other apps\" and allow ${Brand.name(this)}.")
            }
        }
    }

    private fun say(message: String) {
        status?.text = message
    }

    // ---- starting things ----

    private fun startScenario(index: Int) {
        val scenario = Scenarios.all(uber).getOrNull(index) ?: return
        cancelPendingPage()
        val seconds = Store.delaySeconds(this)
        if (Store.popup(this) && scenario.kind == Kind.OFFER) {
            if (!Settings.canDrawOverlays(this)) {
                refreshPermission()
                say("Popups are not allowed yet. Use the yellow button below first.")
                return
            }
            val at = SystemClock.uptimeMillis() + seconds * 1000L
            if (startOwnPopup(index, at, top = false)) {
                say(if (seconds == 0) "Popup is showing." else "Popup in $seconds seconds. Switch to another app now.")
            }
            return
        }
        if (seconds == 0) {
            openPage(index)
            return
        }
        say("Showing in $seconds seconds. Stay in this app.")
        val r = Runnable {
            pendingPage = null
            if (inFront) openPage(index) else say("Not shown, because this app was not in front. Choose popup to show over other apps.")
        }
        pendingPage = r
        handler.postDelayed(r, seconds * 1000L)
    }

    private fun openPage(index: Int) {
        try {
            startActivity(
                Intent(this, OfferActivity::class.java)
                    .putExtra(OfferActivity.EXTRA_SCENARIO, index)
                    .putExtra(OfferActivity.EXTRA_LIGHT, Store.light(this)),
            )
            say("Shown in this app.")
        } catch (e: Exception) {
            say("The practice screen could not be opened.")
        }
    }

    /** Asks this app's own popup service. Done while this screen is in front, which Android always allows. */
    private fun startOwnPopup(index: Int, showAt: Long, top: Boolean): Boolean = try {
        val i = Intent(this, PopupService::class.java)
            .setAction(PopupService.ACTION_SHOW)
            .putExtra(PopupService.EXTRA_SCENARIO, index)
            .putExtra(PopupService.EXTRA_SHOW_AT, showAt)
            .putExtra(PopupService.EXTRA_LIGHT, Store.light(this))
            .putExtra(PopupService.EXTRA_QUIET, Store.quiet(this))
            .putExtra(PopupService.EXTRA_TOP, top)
        startForegroundService(i)
        true
    } catch (e: Exception) {
        say("The popup could not be started. Close this app, open it again and try once more.")
        false
    }

    /**
     * This app's first offer and the other practice app's first offer, as
     * popups at the same moment. Both are told the same clock time now, while
     * this screen is in front, and each then waits by itself.
     */
    private fun startBoth() {
        cancelPendingPage()
        if (!Settings.canDrawOverlays(this)) {
            refreshPermission()
            say("Popups are not allowed yet. Use the yellow button below first.")
            return
        }
        val seconds = Store.delaySeconds(this)
        // The other app may have to be woken up first, so "now" becomes two seconds.
        val wait = maxOf(seconds * 1000L, MIN_BOTH_WAIT_MS)
        val at = SystemClock.uptimeMillis() + wait
        // The Lyft card goes to the top of the screen so the two do not cover each other.
        val problem = askOther(at, top = uber)
        val own = startOwnPopup(0, at, top = !uber)
        if (!own) return
        val whenText = if (seconds == 0) "about 2 seconds" else "$seconds seconds"
        say(
            if (problem == null) {
                "Both popups in $whenText. Switch to another app now. If ${Brand.otherName(this)} does not show, " +
                    "open it once and allow it to show over other apps."
            } else {
                "$problem Only this app's popup will show, in $whenText."
            },
        )
    }

    /** @return null when the other practice app took the request, otherwise what went wrong, in plain words. */
    private fun askOther(showAt: Long, top: Boolean): String? {
        val other = Brand.otherApp(this)
        val name = Brand.otherName(this)
        try {
            packageManager.getPackageInfo(other, 0)
        } catch (e: Exception) {
            return "$name is not installed on this phone."
        }
        return try {
            val i = Intent(PopupService.ACTION_SHOW)
                .setComponent(ComponentName(other, Brand.SERVICE_CLASS))
                .putExtra(PopupService.EXTRA_SCENARIO, 0)
                .putExtra(PopupService.EXTRA_SHOW_AT, showAt)
                .putExtra(PopupService.EXTRA_TOP, top)
            if (startForegroundService(i) == null) "$name could not be reached. Open it once, then try again." else null
        } catch (e: Exception) {
            "$name could not be started. Open it once, then try again."
        }
    }

    private fun clear() {
        cancelPendingPage()
        try {
            PopupService.running?.clearAll()
            OfferActivity.current?.finish()
        } catch (e: Exception) {
            // Nothing was showing.
        }
        say("Cleared.")
    }

    private fun cancelPendingPage() {
        pendingPage?.let { handler.removeCallbacks(it) }
        pendingPage = null
    }

    private fun dp(v: Int) = Kit.dp(this, v)

    private companion object {
        val BG: Int = Color.parseColor("#0E0F11")
        val CARD: Int = Color.parseColor("#1C1E23")
        val DIM: Int = Color.parseColor("#B8BCC4")
        const val MIN_BOTH_WAIT_MS = 2000L
    }
}
