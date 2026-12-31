package app.offercheck

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import offercheck.core.SavedOffer

/**
 * The home screen: whether offers are being checked, the last offer, the
 * driver's numbers, the options, and (at the bottom) the help for when
 * something looks wrong.
 *
 * On a cold start from the launcher the loading screen plays on top of it
 * first. It is a view inside this screen rather than a screen of its own, so
 * the launcher keeps pointing at the same place as in every earlier build and
 * there is no second screen to get stuck on.
 */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val refresh = Runnable { showState() }

    private lateinit var root: FrameLayout
    private var splash: View? = null

    private lateinit var statusDot: View
    private lateinit var statusWord: TextView
    private lateinit var statusLine: TextView
    private lateinit var statusSwitch: Toggle
    private lateinit var lastOffer: LinearLayout
    private lateinit var miniBars: MiniBars
    private lateinit var levelsValue: TextView
    private lateinit var levelsLine: TextView
    private lateinit var carValue: TextView
    private lateinit var carLine: TextView
    private lateinit var voiceSwitch: Toggle
    private lateinit var bubbleSwitch: Toggle
    private lateinit var readInfo: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.darkWindow(this)
        Prefs.refreshHub(this)

        root = FrameLayout(this)
        root.setBackgroundColor(Ui.BG)
        root.addView(Ui.scroll(this, build()), FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        setContentView(root)

        // Only when the app is opened fresh from its icon. Coming back from
        // another screen, or Android rebuilding this one, goes straight home.
        val fromLauncher = intent?.action == Intent.ACTION_MAIN
        // Plays each time the home screen is opened fresh from the launcher icon. The
        // app's process stays alive for the screen reader, so "once per process"
        // would mean the driver sees it once and never again.
        if (savedInstanceState == null && fromLauncher) {
            splashShown = true
            startSplash()
        }
        splashShown = true
    }

    // ---- the loading screen ----

    private fun startSplash() {
        try {
            val view = SplashView(this) { endSplash() }
            splash = view
            root.addView(view, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
            view.start()
        } catch (e: Exception) {
            removeSplash()
        }
    }

    /** The loading screen is done: fade it away to show the home screen under it. */
    private fun endSplash() {
        val view = splash ?: return
        if (Ui.animationsOff(this)) {
            removeSplash()
            return
        }
        try {
            view.isClickable = false
            view.animate().alpha(0f).setDuration(200).start()
        } catch (e: Exception) {
            // Removed without the fade, just below.
        }
        // By the clock, so a fade that never runs cannot leave it covering the screen.
        handler.postDelayed({ removeSplash() }, 230)
    }

    private fun removeSplash() {
        val view = splash ?: return
        splash = null
        try {
            root.removeView(view)
        } catch (e: Exception) {
            view.visibility = View.GONE
        }
    }

    // ---- the screen ----

    private fun build(): LinearLayout {
        val col = Ui.column(this)
        col.setPadding(Ui.dp(this, 20), Ui.dp(this, 28), Ui.dp(this, 20), Ui.dp(this, 28))

        // Logo, name and the line under it.
        val top = Ui.row(this)
        top.addView(LogoView(this), LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)))
        val names = LinearLayout(this)
        names.orientation = LinearLayout.VERTICAL
        names.addView(Ui.text(this, "Worth It", 26f, bold = true))
        names.addView(Ui.text(this, "Know before you accept.", 12f, Ui.LABEL))
        top.addView(names, Ui.filling(this, 12))
        col.addView(top)

        col.addView(statusCard(), Ui.spaced(this, 18))
        col.addView(offersCard(), Ui.spaced(this, 14))
        col.addView(tiles(), Ui.spaced(this, 14))
        col.addView(optionsCard(), Ui.spaced(this, 14))

        col.addView(
            Ui.pill(this, "Show a sample box") {
                val service = Hub.service
                if (service == null) {
                    Ui.toast(this, "Turn on offer checking first", long = true)
                } else {
                    try {
                        service.showSample()
                    } catch (e: Exception) {
                        Ui.toast(this, "The sample could not be shown")
                    }
                }
            },
            Ui.spaced(this, 14),
        )

        addHelp(col)
        return col
    }

    /** "Checking offers" with ON or OFF. The switch shows the state; Android's own settings change it. */
    private fun statusCard(): View {
        val card = Ui.card(this)
        val head = Ui.row(this)

        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        val state = Ui.row(this)
        statusDot = View(this)
        state.addView(statusDot, LinearLayout.LayoutParams(Ui.dp(this, 10), Ui.dp(this, 10)))
        statusWord = Ui.text(this, "", 13f, Ui.LABEL, bold = true)
        state.addView(statusWord, Ui.wrapped(this, 0, 8))
        left.addView(state)
        left.addView(Ui.text(this, "Checking offers", 22f, bold = true), Ui.wrapped(this, 4))
        head.addView(left, Ui.filling(this))

        statusSwitch = Toggle(this, big = true)
        // An app cannot switch its own screen reading on or off. Android only
        // lets the driver do that, so the switch opens the place where he can.
        statusSwitch.onTap = { openAccessibility() }
        head.addView(statusSwitch, Ui.wrapped(this, 0, 12))
        card.addView(head)

        statusLine = Ui.text(this, "", 13f, Ui.DIM)
        statusLine.setLineSpacing(0f, 1.25f)
        card.addView(statusLine, Ui.spaced(this, 12))
        return card
    }

    private fun openAccessibility() {
        val on = Hub.service != null
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Ui.toast(
                this,
                if (on) "To stop checking, turn Worth It off in this list" else "Find Worth It in this list and turn it on",
                long = true,
            )
        } catch (e: Exception) {
            Ui.toast(this, "Open Android's Settings, then Accessibility, then Worth It", long = true)
        }
    }

    /** The last offer (opens its details) and the way into the Offers page. */
    private fun offersCard(): View {
        val card = Ui.card(this, padDp = 0)

        lastOffer = Ui.row(this)
        lastOffer.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14))
        lastOffer.background = Ui.pressable(this, Color.TRANSPARENT, Ui.CHIP, 0f)
        card.addView(lastOffer, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        card.addView(Ui.divider(this))

        val all = Ui.row(this)
        all.minimumHeight = Ui.dp(this, 56)
        all.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0)
        all.background = Ui.pressable(this, Color.TRANSPARENT, Ui.CHIP, 0f)
        all.addView(Ui.text(this, "See all offers", 15f, bold = true), Ui.filling(this))
        miniBars = MiniBars(this)
        all.addView(miniBars, LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 26)))
        val arrow = IconView(this, IconView.NEXT, Ui.DIM)
        val arrowLp = LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20))
        arrowLp.marginStart = Ui.dp(this, 12)
        all.addView(arrow, arrowLp)
        all.isClickable = true
        all.isFocusable = true
        all.setOnClickListener { Nav.open(this, Intent(this, OffersActivity::class.java)) }
        card.addView(all, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        return card
    }

    private fun showLastOffer(list: List<SavedOffer>) {
        lastOffer.removeAllViews()
        val newest = list.firstOrNull()
        lastOffer.addView(
            Bits.thumbBadge(this, newest?.level),
            LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)),
        )
        val words = LinearLayout(this)
        words.orientation = LinearLayout.VERTICAL
        words.addView(Ui.caps(this, "Last offer"))
        if (newest == null) {
            words.addView(Ui.text(this, "No offers yet", 17f, bold = true), Ui.wrapped(this, 3))
            words.addView(Ui.text(this, "Your next offer will show here.", 13f, Ui.DIM), Ui.wrapped(this, 3))
            lastOffer.addView(words, Ui.filling(this, 14))
            // Nothing to open yet. (Clearing the listener makes the row clickable again, so that is undone after.)
            lastOffer.setOnClickListener(null)
            lastOffer.isClickable = false
            lastOffer.isFocusable = false
            return
        }
        words.addView(
            Ui.text(this, "${Ui.appName(newest.app)} \u00B7 ${newest.level.label} \u00B7 ${Ui.money(newest.pay)}", 17f, bold = true),
            Ui.wrapped(this, 3),
        )
        val hour = newest.perHour
        val numbers = listOfNotNull(
            Ui.perKm(newest.perKm),
            hour?.let { Ui.perHour(it) },
            Ui.whenOf(this, newest.atMs),
        ).joinToString(" \u00B7 ")
        words.addView(Ui.text(this, numbers, 13f, Ui.DIM), Ui.wrapped(this, 3))
        lastOffer.addView(words, Ui.filling(this, 14))
        lastOffer.addView(
            IconView(this, IconView.NEXT, Ui.DIM),
            LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)),
        )
        lastOffer.isClickable = true
        lastOffer.isFocusable = true
        lastOffer.setOnClickListener { DetailActivity.open(this, newest) }
    }

    /** "My levels" and "Car cost": the driver's own numbers, each opening the screen that changes them. */
    private fun tiles(): View {
        val pair = LinearLayout(this)
        pair.orientation = LinearLayout.HORIZONTAL

        fun tile(label: String, onTap: () -> Unit): Triple<LinearLayout, TextView, TextView> {
            val t = LinearLayout(this)
            t.orientation = LinearLayout.VERTICAL
            t.minimumHeight = Ui.dp(this, 104)
            t.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16))
            t.background = Ui.pressable(this, Ui.CARD, Ui.CHIP, 22f, Ui.LINE)
            t.addView(Ui.caps(this, label))
            val value = Ui.text(this, "", 22f, bold = true)
            t.addView(value, Ui.wrapped(this, 6))
            val line = Ui.text(this, "", 13f, Ui.DIM)
            t.addView(line, Ui.wrapped(this, 6))
            t.isClickable = true
            t.isFocusable = true
            t.setOnClickListener { onTap() }
            return Triple(t, value, line)
        }

        val levels = tile("My levels") { Nav.open(this, Intent(this, LevelsActivity::class.java)) }
        levelsValue = levels.second
        levelsLine = levels.third
        pair.addView(levels.first, LinearLayout.LayoutParams(0, Ui.MATCH, 1f))

        val car = tile("Car cost") { Nav.open(this, Intent(this, SettingsActivity::class.java)) }
        carValue = car.second
        carLine = car.third
        val carLp = LinearLayout.LayoutParams(0, Ui.MATCH, 1f)
        carLp.marginStart = Ui.dp(this, 12)
        pair.addView(car.first, carLp)
        return pair
    }

    private fun optionsCard(): View {
        val card = Ui.card(this, padDp = 0)
        val side = 16

        val seconds = Ui.stepper(
            this,
            "Box stays on screen",
            Prefs.extras(this).boxSeconds.toDouble(),
            1.0,
            1.0,
            Prefs.BOX_SECONDS_MIN.toDouble(),
            Prefs.BOX_SECONDS_MAX.toDouble(),
            { "${it.toInt()} s" },
            sub = "1 to 15 seconds",
            labelColour = Color.WHITE,
            valueWidthDp = 52,
        ) { value ->
            Prefs.saveExtras(this, Prefs.extras(this).copy(boxSeconds = value.toInt()))
            Prefs.refreshHub(this)
        }
        seconds.minimumHeight = Ui.dp(this, 64)
        seconds.setPadding(Ui.dp(this, side), 0, Ui.dp(this, side), 0)
        card.addView(seconds)
        card.addView(Ui.divider(this))

        val voice = Ui.switchRow(this, "Read the answer out loud", side) { on ->
            Prefs.saveExtras(this, Prefs.extras(this).copy(voiceOn = on))
            Prefs.refreshHub(this)
        }
        voiceSwitch = voice.second
        card.addView(voice.first)
        card.addView(Ui.divider(this))

        val bubble = Ui.switchRow(this, "Floating \$ button", side) { on ->
            Prefs.saveExtras(this, Prefs.extras(this).copy(bubbleOn = on))
            Prefs.refreshHub(this)
        }
        bubbleSwitch = bubble.second
        card.addView(bubble.first)
        return card
    }

    /** The rarely needed things, kept quiet at the bottom: copying what the app read, and the build number. */
    private fun addHelp(col: LinearLayout) {
        col.addView(Ui.caps(this, "Something wrong?"), Ui.spaced(this, 30))
        col.addView(
            Ui.text(this, "These copy what the app read, so the mistake can be found and fixed.", 13f, Ui.DIM),
            Ui.spaced(this, 6),
        )
        col.addView(Ui.link(this, "Wrong rating? Copy what it read") { copy(Hub.lastRatedText) }, Ui.wrapped(this, 6))
        col.addView(Ui.link(this, "Copy the last offer it could not read") { copy(Hub.lastFailed()) }, Ui.wrapped(this))
        col.addView(
            Ui.link(this, "Copy the Uber log") {
                copy(
                    (Hub.lastMoneyScreen["UBER"] ?: "(no Uber screen with a price yet)") +
                        "\n\n--- Uber log ---\n" + Hub.uberLogText(),
                )
            },
            Ui.wrapped(this),
        )
        col.addView(
            Ui.link(this, "Copy the last Lyft screen with a price") { copy(Hub.lastMoneyScreen["LYFT"]) },
            Ui.wrapped(this),
        )
        readInfo = Ui.text(this, "", 12f, Ui.LABEL)
        readInfo.setLineSpacing(0f, 1.3f)
        col.addView(readInfo, Ui.spaced(this, 10))
        col.addView(
            Ui.text(
                this,
                "Copied text is what was on the Lyft or Uber screen, so it may contain a rider's name and " +
                    "addresses. It stays in memory only and is erased when the app stops.",
                12f,
                Ui.LABEL,
            ).also { it.setLineSpacing(0f, 1.3f) },
            Ui.spaced(this, 8),
        )
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (e: Exception) {
            "?"
        }
        col.addView(Ui.text(this, "Build $version", 12f, Ui.LABEL), Ui.spaced(this, 14))
    }

    // ---- keeping it up to date ----

    override fun onResume() {
        super.onResume()
        Prefs.refreshHub(this)
        showState()
        // Coming back from Android's settings, the service connects a moment
        // after this screen is shown, so look again shortly.
        handler.removeCallbacks(refresh)
        handler.postDelayed(refresh, 600)
        handler.postDelayed(refresh, 2000)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun showState() {
        val on = Hub.service != null
        val dot = GradientDrawable()
        dot.shape = GradientDrawable.OVAL
        dot.setColor(if (on) Ui.GREEN else Ui.LABEL)
        statusDot.background = dot
        statusWord.text = if (on) "ON" else "OFF"
        statusWord.setTextColor(if (on) Ui.GREEN else Ui.LABEL)
        statusSwitch.set(on, animate = true)
        statusSwitch.contentDescription =
            if (on) "Checking offers is on. Opens Android's Accessibility settings." else "Checking offers is off. Opens Android's Accessibility settings."
        statusLine.text = if (on) {
            "Lyft and Uber. The box shows in the top-left corner when an offer comes in."
        } else {
            "Checking is off. Tap the switch to open Android's Accessibility settings, then turn on Worth It there."
        }

        val s = Hub.settings
        val extras = Hub.extras
        levelsValue.text = Ui.perKm(s.levels.perKm[1])
        levelsLine.text = "Goal \u00B7 ${Ui.dollars(s.levels.perHour[1])} /hour"
        carValue.text = Ui.perKm(s.carCostPerKm)
        val lowest = s.lowestPay
        val deadEnds = s.deadEndAreas.size
        carLine.text = "Gas at ${Ui.money(extras.gasPrice)} /L\nLowest pay " +
            (if (lowest == null) "off" else Ui.dollars(lowest)) +
            (if (deadEnds == 0) "" else if (deadEnds == 1) "\n1 dead-end area" else "\n$deadEnds dead-end areas")

        if (voiceSwitch.isOn != extras.voiceOn) voiceSwitch.set(extras.voiceOn)
        if (bubbleSwitch.isOn != extras.bubbleOn) bubbleSwitch.set(extras.bubbleOn)

        val offers = try {
            HistoryStore.list(this)
        } catch (e: Exception) {
            emptyList()
        }
        showLastOffer(offers)
        // The newest four offers as small bars, oldest first, the same way the Offers page draws them.
        val few = offers.take(4).reversed()
        val tallest = (few.maxOfOrNull { it.perKm } ?: 0.0).coerceAtLeast(0.01)
        miniBars.set(few.map { (it.perKm / tallest).toFloat() to LevelStyle.colours(it.level).first })

        val uberChars = Hub.lastScanChars["UBER"]
        val lyftChars = Hub.lastScanChars["LYFT"]
        val uberNote = if (Hub.lastScanChars["UBER hidden"] == 1) " (marked hidden)" else ""
        val lyftNote = if (Hub.lastScanChars["LYFT hidden"] == 1) " (marked hidden)" else ""
        val failed = Hub.failedCount()
        readInfo.text =
            "Lyft: " + (if (lyftChars == null) "nothing read yet" else "$lyftChars characters on its last screen$lyftNote") +
            "\nUber: " + (if (uberChars == null) "nothing read yet" else "$uberChars characters on its last screen$uberNote") +
            "\nOffers it could not read: " + (if (failed == 0) "none" else "$failed kept in memory (the last 5 at most)")
    }

    private fun copy(text: String?) {
        if (text == null) {
            Ui.toast(this, "Nothing to copy yet")
            return
        }
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Worth It", text))
            Ui.toast(this, "Copied. It may contain a rider name and addresses.", long = true)
        } catch (e: Exception) {
            Ui.toast(this, "Could not copy")
        }
    }

    private companion object {
        /** The loading screen has played since the app was started. Lives as long as the app's process. */
        var splashShown = false
    }
}
