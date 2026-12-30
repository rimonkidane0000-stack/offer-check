package app.offercheck

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/** Part 1 screen: turn screen reading on, see a sample box, and see what failed to read. */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var lastRead: TextView
    private lateinit var failed: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(28), dp(20), dp(28))
        col.setBackgroundColor(Color.parseColor("#0E0F11"))

        col.addView(text("Offer Check", 26f, Color.WHITE, bold = true))
        col.addView(text("Build ${packageManager.getPackageInfo(packageName, 0).versionName}", 13f, GREY, bold = false))

        status = text("", 16f, Color.WHITE, bold = true)
        col.addView(status, spaced(20))

        col.addView(
            button("Turn on screen reading") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            spaced(12),
        )
        col.addView(
            text(
                "In the list that opens, tap Offer Check and switch it on. If Android says the setting is " +
                    "restricted, open this app's App info page, tap the three dots at the top right and " +
                    "choose Allow restricted settings, then try again.",
                14f,
                GREY,
                bold = false,
            ),
            spaced(8),
        )

        col.addView(
            button("Show a sample box") {
                val service = Hub.service
                if (service == null) {
                    Toast.makeText(this, "Turn on screen reading first", Toast.LENGTH_LONG).show()
                } else {
                    service.showSample()
                }
            },
            spaced(20),
        )
        col.addView(
            text("Shows the box for 8 seconds using a real offer from 30 December. Tap the box to open the full card.", 14f, GREY, bold = false),
            spaced(8),
        )

        val s = Hub.settings
        col.addView(text("Your numbers in this build", 16f, Color.WHITE, bold = true), spaced(24))
        col.addView(
            text(
                String.format(
                    Locale.US,
                    "Goal: $%.2f per km and $%.0f per hour\nCar cost: $%.2f per km\nLowest pay: $%.0f\n" +
                        "Changing these from inside the app comes in Part 2.",
                    s.levels.perKm[1],
                    s.levels.perHour[1],
                    s.carCostPerKm,
                    s.lowestPay ?: 0.0,
                ),
                14f,
                GREY,
                bold = false,
            ),
            spaced(8),
        )

        col.addView(text("Last offer read", 16f, Color.WHITE, bold = true), spaced(24))
        lastRead = text("", 14f, GREY, bold = false)
        col.addView(lastRead, spaced(8))

        col.addView(text("Offers it could not read", 16f, Color.WHITE, bold = true), spaced(24))
        failed = text("", 14f, GREY, bold = false)
        col.addView(failed, spaced(8))
        col.addView(
            button("Copy the last one") {
                val entry = Hub.lastFailed()
                if (entry == null) {
                    Toast.makeText(this, "Nothing to copy", Toast.LENGTH_SHORT).show()
                } else {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Offer Check", entry))
                    Toast.makeText(this, "Copied. It may contain a rider name and addresses.", Toast.LENGTH_LONG).show()
                }
            },
            spaced(8),
        )

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.parseColor("#0E0F11"))
        scroll.addView(col)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        val on = Hub.service != null
        status.text = if (on) "Screen reading is ON" else "Screen reading is OFF"
        status.setTextColor(if (on) Color.parseColor("#86D993") else Color.parseColor("#FF9A9A"))
        lastRead.text = Hub.lastRead ?: "None yet since the app started."
        val n = Hub.failedCount()
        failed.text = if (n == 0) {
            "None. Good."
        } else {
            "$n kept in memory (the last 5 at most). They are erased when the app stops."
        }
    }

    private fun text(value: String, sp: Float, colour: Int, bold: Boolean): TextView {
        val t = TextView(this)
        t.text = value
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(colour)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun button(label: String, onTap: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        b.setOnClickListener { onTap() }
        return b
    }

    private fun spaced(topDp: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(topDp)
        return lp
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private val GREY = Color.parseColor("#D0D3D9")
    }
}
