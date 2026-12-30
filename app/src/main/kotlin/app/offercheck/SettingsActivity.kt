package app.offercheck

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/** "Car cost and more": the gas price box, lowest pay, and dead-end areas. */
class SettingsActivity : Activity() {

    private var gasPrice = 0.0
    private var litres = 0.0
    private var wear = 0.0
    private var lowestPay = 0.0
    private lateinit var carCostLine: TextView
    private lateinit var lowestSwitch: Switch
    private lateinit var areas: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extras = Prefs.extras(this)
        gasPrice = extras.gasPrice
        litres = extras.litresPer100
        wear = extras.wearPerKm
        lowestPay = Prefs.lowestPayAmount(this)

        val col = Ui.column(this)
        col.addView(Ui.text(this, "Car cost and more", 26f, bold = true))

        // --- car cost ---
        col.addView(Ui.text(this, "Car cost per km", 16f, bold = true), Ui.spaced(this, 20))
        col.addView(
            Ui.text(this, "Type today's gas price and the app works out the rest.", 14f, Ui.GREY),
            Ui.spaced(this, 6),
        )
        col.addView(
            Ui.stepper(this, "Gas price per litre", gasPrice, 0.01, 0.10, 0.50, 4.0, { Ui.money(it) }) {
                gasPrice = it
                showCarCost()
            },
            Ui.spaced(this, 8),
        )
        col.addView(
            Ui.stepper(this, "Litres per 100 km", litres, 0.1, 1.0, 3.0, 30.0, { String.format(Locale.US, "%.1f", it) }) {
                litres = it
                showCarCost()
            },
            Ui.spaced(this, 4),
        )
        col.addView(
            Ui.stepper(this, "Wear per km (tires, repairs, value)", wear, 0.01, 0.05, 0.0, 1.0, { Ui.money(it) }) {
                wear = it
                showCarCost()
            },
            Ui.spaced(this, 4),
        )
        carCostLine = Ui.text(this, "", 16f, Color.parseColor("#86D993"), bold = true)
        col.addView(carCostLine, Ui.spaced(this, 8))
        showCarCost()

        // --- lowest pay ---
        col.addView(Ui.text(this, "Lowest pay I take", 16f, bold = true), Ui.spaced(this, 24))
        lowestSwitch = Switch(this)
        lowestSwitch.text = "Rate anything under this as Bad"
        lowestSwitch.setTextColor(Ui.GREY)
        lowestSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        lowestSwitch.isChecked = Prefs.settings(this).lowestPay != null
        col.addView(lowestSwitch, Ui.spaced(this, 6))
        col.addView(
            Ui.stepper(this, "Amount", lowestPay, 0.5, 5.0, 1.0, 100.0, { Ui.dollars(it) }) { lowestPay = it },
            Ui.spaced(this, 4),
        )

        // --- dead-end areas ---
        col.addView(Ui.text(this, "Dead-end areas", 16f, bold = true), Ui.spaced(this, 24))
        col.addView(
            Ui.text(
                this,
                "Places you usually drive back from empty. One per line, for example Leduc or Fort Saskatchewan. " +
                    "An offer that drops off there gets a warning on its card.",
                14f,
                Ui.GREY,
            ),
            Ui.spaced(this, 6),
        )
        areas = EditText(this)
        areas.setText(Prefs.deadEndsText(this))
        areas.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS
        areas.minLines = 3
        areas.gravity = Gravity.TOP
        areas.setTextColor(Color.WHITE)
        areas.setHintTextColor(Ui.DIM)
        areas.hint = "One area per line"
        col.addView(areas, Ui.spaced(this, 6))

        col.addView(Ui.button(this, "Save") { save() }, Ui.spaced(this, 20))
        setContentView(Ui.scroll(this, col))
    }

    private fun showCarCost() {
        val cost = Prefs.Extras(gasPrice = gasPrice, litresPer100 = litres, wearPerKm = wear).carCostPerKm
        carCostLine.text = "Car cost: ${Ui.money(cost)} per km"
    }

    private fun save() {
        val old = Prefs.extras(this)
        Prefs.saveExtras(this, old.copy(gasPrice = gasPrice, litresPer100 = litres, wearPerKm = wear))
        Prefs.saveLowestPay(this, lowestSwitch.isChecked, lowestPay)
        Prefs.saveDeadEnds(this, areas.text.toString())
        Prefs.refreshHub(this)
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        finish()
    }
}
