package app.offercheck

import android.content.Context
import offercheck.core.CarCost
import offercheck.core.Levels
import offercheck.core.Settings

/** Everything the driver sets, saved on the phone. Nothing here leaves the phone. */
object Prefs {
    private const val FILE = "offercheck"
    const val BOX_SECONDS_MIN = 1
    const val BOX_SECONDS_MAX = 15

    data class Extras(
        val gasPrice: Double = 1.02,
        val litresPer100: Double = 10.0,
        val wearPerKm: Double = 0.19,
        val voiceOn: Boolean = false,
        val bubbleOn: Boolean = true,
        val bubbleX: Int = -1,
        val bubbleY: Int = -1,
        /** How long the rating box stays on screen, in seconds. */
        val boxSeconds: Int = 8,
    ) {
        val carCostPerKm: Double get() = CarCost.perKm(gasPrice, litresPer100, wearPerKm)
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun num(ctx: Context, key: String, fallback: Double): Double =
        prefs(ctx).getString(key, null)?.toDoubleOrNull() ?: fallback

    fun extras(ctx: Context): Extras {
        val d = Extras()
        val p = prefs(ctx)
        return Extras(
            gasPrice = num(ctx, "gasPrice", d.gasPrice),
            litresPer100 = num(ctx, "litresPer100", d.litresPer100),
            wearPerKm = num(ctx, "wearPerKm", d.wearPerKm),
            voiceOn = p.getBoolean("voiceOn", d.voiceOn),
            bubbleOn = p.getBoolean("bubbleOn", d.bubbleOn),
            bubbleX = p.getInt("bubbleX", d.bubbleX),
            bubbleY = p.getInt("bubbleY", d.bubbleY),
            boxSeconds = p.getInt("boxSeconds", d.boxSeconds).coerceIn(BOX_SECONDS_MIN, BOX_SECONDS_MAX),
        )
    }

    fun saveExtras(ctx: Context, e: Extras) {
        prefs(ctx).edit()
            .putString("gasPrice", e.gasPrice.toString())
            .putString("litresPer100", e.litresPer100.toString())
            .putString("wearPerKm", e.wearPerKm.toString())
            .putBoolean("voiceOn", e.voiceOn)
            .putBoolean("bubbleOn", e.bubbleOn)
            .putInt("bubbleX", e.bubbleX)
            .putInt("bubbleY", e.bubbleY)
            .putInt("boxSeconds", e.boxSeconds.coerceIn(BOX_SECONDS_MIN, BOX_SECONDS_MAX))
            .apply()
    }

    fun settings(ctx: Context): Settings {
        val d = Settings()
        val p = prefs(ctx)
        val km = List(4) { i -> num(ctx, "km$i", d.levels.perKm[i]) }
        val hour = List(4) { i -> num(ctx, "hour$i", d.levels.perHour[i]) }
        val levels = try {
            Levels(km, hour)
        } catch (e: IllegalArgumentException) {
            d.levels
        }
        val lowestOn = p.getBoolean("lowestOn", true)
        val areas = (p.getString("deadEnds", "") ?: "")
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
        return Settings(
            levels = levels,
            carCostPerKm = extras(ctx).carCostPerKm,
            lowestPay = if (lowestOn) num(ctx, "lowestPay", 5.0) else null,
            longPickupShare = d.longPickupShare,
            longPickupMinKm = d.longPickupMinKm,
            deadEndAreas = areas,
        )
    }

    fun saveLevels(ctx: Context, levels: Levels) {
        val e = prefs(ctx).edit()
        for (i in 0 until 4) {
            e.putString("km$i", levels.perKm[i].toString())
            e.putString("hour$i", levels.perHour[i].toString())
        }
        e.apply()
    }

    fun saveLowestPay(ctx: Context, on: Boolean, amount: Double) {
        prefs(ctx).edit().putBoolean("lowestOn", on).putString("lowestPay", amount.toString()).apply()
    }

    fun lowestPayAmount(ctx: Context): Double = num(ctx, "lowestPay", 5.0)

    fun saveDeadEnds(ctx: Context, text: String) {
        prefs(ctx).edit().putString("deadEnds", text).apply()
    }

    fun deadEndsText(ctx: Context): String = prefs(ctx).getString("deadEnds", "") ?: ""

    /** How many offers the Offers page shows: 10, 20 or 30. */
    fun offersTake(ctx: Context): Int {
        val saved = prefs(ctx).getInt("offersTake", 10)
        return if (saved == 20 || saved == 30) saved else 10
    }

    fun saveOffersTake(ctx: Context, take: Int) {
        prefs(ctx).edit().putInt("offersTake", take).apply()
    }

    /** Re-reads the saved numbers and hands them to the running service. */
    fun refreshHub(ctx: Context) {
        Hub.settings = settings(ctx)
        Hub.extras = extras(ctx)
        Hub.service?.settingsChanged()
    }
}
