package app.offercheck

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.TextView
import java.util.Locale

/** "Car cost": the gas price and what it makes a km cost, the lowest pay, and dead-end areas. */
class SettingsActivity : SlideScreen() {

    private var gasPrice = 0.0
    private var litres = 0.0
    private var wear = 0.0
    private var lowestPay = 0.0
    private lateinit var carCostLine: TextView
    private lateinit var lowestSwitch: Toggle
    private lateinit var areas: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extras = Prefs.extras(this)
        gasPrice = extras.gasPrice
        litres = extras.litresPer100
        wear = extras.wearPerKm
        lowestPay = Prefs.lowestPayAmount(this)

        val col = Ui.column(this)
        col.addView(Ui.header(this, "Car cost"))

        // --- car cost ---
        val car = Ui.card(this, padDp = 16)
        car.addView(Ui.caps(this, "Car cost per km"))
        car.addView(
            Ui.text(this, "Set today's gas price and the app works out the rest.", 14f, Ui.DIM),
            Ui.spaced(this, 6),
        )
        car.addView(
            Ui.stepper(this, "Gas price per litre", gasPrice, 0.01, 0.10, 0.50, 4.0, { Ui.money(it) }) {
                gasPrice = it
                showCarCost()
            },
            Ui.spaced(this, 8),
        )
        car.addView(
            Ui.stepper(this, "Litres per 100 km", litres, 0.1, 1.0, 3.0, 30.0, { String.format(Locale.US, "%.1f", it) }) {
                litres = it
                showCarCost()
            },
        )
        car.addView(
            Ui.stepper(this, "Wear per km", wear, 0.01, 0.05, 0.0, 1.0, { Ui.money(it) }, sub = "Tires, repairs, value") {
                wear = it
                showCarCost()
            },
        )
        carCostLine = Ui.text(this, "", 20f, Color.WHITE, bold = true)
        car.addView(carCostLine, Ui.spaced(this, 10))
        col.addView(car, Ui.spaced(this, 14))
        showCarCost()

        // --- lowest pay ---
        val lowest = Ui.card(this, padDp = 16)
        lowest.addView(Ui.caps(this, "Lowest pay I take"))
        val row = Ui.switchRow(this, "Rate anything under this as Bad") { }
        lowestSwitch = row.second
        lowestSwitch.set(Prefs.settings(this).lowestPay != null)
        lowest.addView(row.first, Ui.spaced(this, 4))
        lowest.addView(
            Ui.stepper(this, "Amount", lowestPay, 0.5, 5.0, 1.0, 100.0, { Ui.dollars(it) }) { lowestPay = it },
        )
        col.addView(lowest, Ui.spaced(this, 14))

        // --- dead-end areas ---
        val dead = Ui.card(this, padDp = 16)
        dead.addView(Ui.caps(this, "Dead-end areas"))
        val about = Ui.text(
            this,
            "Places you usually drive back from empty. One per line, for example Leduc or Fort Saskatchewan. " +
                "An offer that drops off there gets a warning on its card.",
            14f,
            Ui.DIM,
        )
        about.setLineSpacing(0f, 1.3f)
        dead.addView(about, Ui.spaced(this, 6))
        areas = EditText(this)
        areas.setText(Prefs.deadEndsText(this))
        areas.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS
        areas.minLines = 3
        areas.gravity = Gravity.TOP
        areas.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        areas.setTextColor(Color.WHITE)
        areas.setHintTextColor(Ui.LABEL)
        areas.hint = "One area per line"
        areas.background = Ui.outlined(this, Ui.CHIP, Ui.CHIP_LINE, 12f)
        areas.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12))
        dead.addView(areas, Ui.spaced(this, 10))
        col.addView(dead, Ui.spaced(this, 14))

        col.addView(Ui.pill(this, "Save") { save() }, Ui.spaced(this, 20))
        setContentView(Ui.scroll(this, col))
    }

    private fun showCarCost() {
        val cost = Prefs.Extras(gasPrice = gasPrice, litresPer100 = litres, wearPerKm = wear).carCostPerKm
        carCostLine.text = "Car cost: ${Ui.money(cost)} per km"
    }

    private fun save() {
        val old = Prefs.extras(this)
        Prefs.saveExtras(this, old.copy(gasPrice = gasPrice, litresPer100 = litres, wearPerKm = wear))
        Prefs.saveLowestPay(this, lowestSwitch.isOn, lowestPay)
        Prefs.saveDeadEnds(this, areas.text.toString())
        Prefs.refreshHub(this)
        Ui.toast(this, "Saved")
        finish()
    }
}
