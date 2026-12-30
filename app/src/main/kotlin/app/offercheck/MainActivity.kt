package app.offercheck

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** The app's first screen: status, the driver's numbers, the switches and the diagnostics. */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var numbers: TextView
    private lateinit var lastRead: TextView
    private lateinit var failed: TextView
    private lateinit var seen: TextView
    private lateinit var voiceSwitch: Switch
    private lateinit var bubbleSwitch: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.refreshHub(this)

        val col = Ui.column(this)
        col.addView(Ui.text(this, "Offer Check", 26f, bold = true))
        col.addView(
            Ui.text(this, "Build ${packageManager.getPackageInfo(packageName, 0).versionName}", 13f, Ui.GREY),
        )

        status = Ui.text(this, "", 16f, bold = true)
        col.addView(status, Ui.spaced(this, 20))
        col.addView(
            Ui.button(this, "Turn on screen reading") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            Ui.spaced(this, 8),
        )
        col.addView(
            Ui.button(this, "Show a sample box") {
                val service = Hub.service
                if (service == null) {
                    Toast.makeText(this, "Turn on screen reading first", Toast.LENGTH_LONG).show()
                } else {
                    service.showSample()
                }
            },
            Ui.spaced(this, 8),
        )

        // --- the driver's numbers ---
        col.addView(Ui.text(this, "Your numbers", 16f, bold = true), Ui.spaced(this, 24))
        numbers = Ui.text(this, "", 14f, Ui.GREY)
        col.addView(numbers, Ui.spaced(this, 6))
        col.addView(
            Ui.button(this, "My levels") { startActivity(Intent(this, LevelsActivity::class.java)) },
            Ui.spaced(this, 8),
        )
        col.addView(
            Ui.button(this, "Car cost and more") { startActivity(Intent(this, SettingsActivity::class.java)) },
            Ui.spaced(this, 8),
        )

        // --- switches ---
        col.addView(Ui.text(this, "Options", 16f, bold = true), Ui.spaced(this, 24))
        voiceSwitch = switch("Read the answer out loud")
        voiceSwitch.setOnCheckedChangeListener { _, on ->
            val now = Prefs.extras(this).copy(voiceOn = on)
            Prefs.saveExtras(this, now)
            Prefs.refreshHub(this)
        }
        col.addView(voiceSwitch, Ui.spaced(this, 6))
        bubbleSwitch = switch("Floating button for checking by hand")
        bubbleSwitch.setOnCheckedChangeListener { _, on ->
            val now = Prefs.extras(this).copy(bubbleOn = on)
            Prefs.saveExtras(this, now)
            Prefs.refreshHub(this)
        }
        col.addView(bubbleSwitch, Ui.spaced(this, 6))

        // --- diagnostics ---
        col.addView(Ui.text(this, "Last offer read", 16f, bold = true), Ui.spaced(this, 24))
        lastRead = Ui.text(this, "", 14f, Ui.GREY)
        col.addView(lastRead, Ui.spaced(this, 6))
        col.addView(
            Ui.button(this, "Wrong rating? Copy what it read") {
                copy(Hub.lastRatedText)
            },
            Ui.spaced(this, 8),
        )

        col.addView(Ui.text(this, "Offers it could not read", 16f, bold = true), Ui.spaced(this, 24))
        failed = Ui.text(this, "", 14f, Ui.GREY)
        col.addView(failed, Ui.spaced(this, 6))
        col.addView(Ui.button(this, "Copy the last one") { copy(Hub.lastFailed()) }, Ui.spaced(this, 8))

        col.addView(Ui.text(this, "What each app let it read", 16f, bold = true), Ui.spaced(this, 24))
        seen = Ui.text(this, "", 14f, Ui.GREY)
        col.addView(seen, Ui.spaced(this, 6))
        col.addView(
            Ui.button(this, "Copy the Uber log") {
                copy((Hub.lastMoneyScreen["UBER"] ?: "(no Uber screen with a price yet)") + "\n\n--- Uber log ---\n" + Hub.uberLogText())
            },
            Ui.spaced(this, 8),
        )
        col.addView(
            Ui.button(this, "Copy the last Lyft screen with a price") { copy(Hub.lastMoneyScreen["LYFT"]) },
            Ui.spaced(this, 8),
        )
        col.addView(
            Ui.text(
                this,
                "Copied text is what was on the Lyft or Uber screen, so it may contain a rider's name and " +
                    "addresses. It stays in memory only and is erased when the app stops.",
                13f,
                Ui.DIM,
            ),
            Ui.spaced(this, 8),
        )

        setContentView(Ui.scroll(this, col))
    }

    override fun onResume() {
        super.onResume()
        Prefs.refreshHub(this)
        val on = Hub.service != null
        status.text = if (on) "Screen reading is ON" else "Screen reading is OFF"
        status.setTextColor(if (on) Color.parseColor("#86D993") else Color.parseColor("#FF9A9A"))

        val s = Hub.settings
        val lowest = s.lowestPay
        numbers.text = "Goal: ${Ui.money(s.levels.perKm[1])} per km and ${Ui.dollars(s.levels.perHour[1])} per hour\n" +
            "Car cost: ${Ui.money(s.carCostPerKm)} per km\n" +
            "Lowest pay: " + (if (lowest == null) "off" else Ui.dollars(lowest)) + "\n" +
            "Dead-end areas: " + (if (s.deadEndAreas.isEmpty()) "none" else s.deadEndAreas.joinToString(", "))

        val extras = Hub.extras
        if (voiceSwitch.isChecked != extras.voiceOn) voiceSwitch.isChecked = extras.voiceOn
        if (bubbleSwitch.isChecked != extras.bubbleOn) bubbleSwitch.isChecked = extras.bubbleOn

        lastRead.text = Hub.lastRead ?: "None yet since the app started."
        val uberChars = Hub.lastScanChars["UBER"]
        val lyftChars = Hub.lastScanChars["LYFT"]
        val uberNote = if (Hub.lastScanChars["UBER hidden"] == 1) " (marked hidden)" else ""
        val lyftNote = if (Hub.lastScanChars["LYFT hidden"] == 1) " (marked hidden)" else ""
        seen.text = "Uber: " + (if (uberChars == null) "nothing scanned yet" else "$uberChars characters on its last screen$uberNote") +
            "\nLyft: " + (if (lyftChars == null) "nothing scanned yet" else "$lyftChars characters on its last screen$lyftNote")
        val n = Hub.failedCount()
        failed.text = if (n == 0) "None. Good." else "$n kept in memory (the last 5 at most)."
    }

    private fun switch(label: String): Switch {
        val s = Switch(this)
        s.text = label
        s.setTextColor(Ui.GREY)
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        return s
    }

    private fun copy(text: String?) {
        if (text == null) {
            Toast.makeText(this, "Nothing to copy yet", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Offer Check", text))
        Toast.makeText(this, "Copied. It may contain a rider name and addresses.", Toast.LENGTH_LONG).show()
    }
}
