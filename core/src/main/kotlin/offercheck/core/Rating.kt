package offercheck.core

import kotlin.math.abs
import kotlin.math.round

/** Best first. The order matters: a higher ordinal is a worse answer. */
enum class Level(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    BELOW_GOAL("Below goal"),
    BAD("Bad"),
}

/**
 * Where each answer starts. Four numbers each, highest first:
 * Excellent, Good (the driver's goal), Fair, Below goal. Anything under the
 * last number is Bad.
 */
data class Levels(
    val perKm: List<Double> = listOf(1.25, 0.99, 0.90, 0.80),
    val perHour: List<Double> = listOf(31.0, 25.0, 22.5, 20.0),
) {
    init {
        require(perKm.size == 4 && perHour.size == 4) { "each list needs 4 numbers" }
        require(isDescending(perKm) && isDescending(perHour)) { "a level cannot start above the one over it" }
    }

    private fun isDescending(xs: List<Double>) = xs.zipWithNext().all { (a, b) -> a >= b }
}

data class Settings(
    val levels: Levels = Levels(),
    val carCostPerKm: Double = 0.29,
    /** Offers paying less than this are Bad. Null turns the check off. */
    val lowestPay: Double? = 5.0,
    /** Warn when at least this share of the driving is the unpaid pickup. */
    val longPickupShare: Double = 0.40,
    val longPickupMinKm: Double = 1.5,
    /** Area names the driver marked as places he usually drives back from empty. */
    val deadEndAreas: List<String> = emptyList(),
)

sealed class Warning {
    data class LongPickup(val pickupKm: Double, val totalKm: Double) : Warning()
    data class DeadEnd(val area: String) : Warning()
    object MinutesMissing : Warning()
    data class UnderLowestPay(val lowestPay: Double) : Warning()

    /** Only the trip itself was shown (a scheduled ride): the drive to the pickup is not in the numbers. */
    object TripOnly : Warning()

    /** The ride has extra stops. Waiting at them is not in the offer's minutes, so the real pay per hour is lower. */
    data class Stops(val count: Int) : Warning()
}

data class Rating(
    val level: Level,
    val perKm: Double,
    val perHour: Double?,
    val keepPerKm: Double,
    val keepTotal: Double,
    val kmLevel: Level,
    val hourLevel: Level?,
    val warnings: List<Warning>,
)

object Rater {

    fun rate(offer: ParsedOffer, s: Settings = Settings()): Rating {
        val perKm = round2(offer.pay / offer.totalKm)
        val perHour = offer.totalMin?.let { round(offer.pay / it * 60.0) }

        val kmLevel = levelFor(perKm, s.levels.perKm)
        val hourLevel = perHour?.let { levelFor(it, s.levels.perHour) }

        // The answer is the lower of the two: an offer has to pass both numbers.
        var level = if (hourLevel != null && hourLevel.ordinal > kmLevel.ordinal) hourLevel else kmLevel

        val warnings = mutableListOf<Warning>()
        if (offer.pickupKm == null) warnings += Warning.TripOnly
        if (offer.stops > 0) warnings += Warning.Stops(offer.stops)
        if (s.lowestPay != null && offer.pay < s.lowestPay) {
            level = Level.BAD
            warnings += Warning.UnderLowestPay(s.lowestPay)
        }
        val pickupKm = offer.pickupKm
        if (pickupKm != null && pickupKm >= s.longPickupMinKm &&
            pickupKm / offer.totalKm >= s.longPickupShare
        ) {
            warnings += Warning.LongPickup(round1(pickupKm), round1(offer.totalKm))
        }
        val drop = offer.dropOffText?.lowercase()
        if (drop != null) {
            s.deadEndAreas.firstOrNull { it.isNotBlank() && drop.contains(it.trim().lowercase()) }
                ?.let { warnings += Warning.DeadEnd(it.trim()) }
        }
        if (perHour == null) warnings += Warning.MinutesMissing

        return Rating(
            level = level,
            perKm = perKm,
            perHour = perHour,
            keepPerKm = round2(perKm - s.carCostPerKm),
            keepTotal = round2(offer.pay - offer.totalKm * s.carCostPerKm),
            kmLevel = kmLevel,
            hourLevel = hourLevel,
            warnings = warnings,
        )
    }

    fun levelFor(value: Double, cuts: List<Double>): Level {
        val i = cuts.indexOfFirst { value >= it - 1e-9 }
        return if (i == -1) Level.BAD else Level.values()[i]
    }

    /** What the voice says, e.g. "Good. 1 dollar 9 a kilometre." */
    fun spoken(r: Rating): String {
        val cents = round(r.perKm * 100).toInt()
        val dollars = cents / 100
        val rest = cents % 100
        val amount = when {
            dollars == 0 -> "$rest cents"
            rest == 0 -> "$dollars dollar" + if (dollars == 1) "" else "s"
            else -> "$dollars dollar" + (if (dollars == 1) "" else "s") + " $rest"
        }
        return "${r.level.label}. $amount a kilometre."
    }

    fun round2(x: Double) = round(x * 100.0) / 100.0
    fun round1(x: Double) = round(x * 10.0) / 10.0
}

object CarCost {
    /** Gas for one km plus wear. 1.02 dollars a litre at 10 L per 100 km and 0.19 wear gives 0.29. */
    fun perKm(pricePerLitre: Double, litresPer100Km: Double, wearPerKm: Double): Double =
        Rater.round2(pricePerLitre * litresPer100Km / 100.0 + wearPerKm)
}

data class TakenRide(val perKm: Double, val perHour: Double?)

data class GoalSuggestion(val avgPerKm: Double, val avgPerHour: Double?, val currentGoalPerKm: Double)

object GoalAdvisor {
    const val RIDES_NEEDED = 10
    private const val MIN_DIFFERENCE = 0.03

    /**
     * The simple version the driver asked for: the average of the last 10 rides
     * he took. Returns nothing when there are fewer than 10 rides or when the
     * average is already about the same as his goal. It only suggests.
     */
    fun suggest(taken: List<TakenRide>, levels: Levels): GoalSuggestion? {
        if (taken.size < RIDES_NEEDED) return null
        val last = taken.takeLast(RIDES_NEEDED)
        val avgKm = Rater.round2(last.map { it.perKm }.average())
        val hours = last.mapNotNull { it.perHour }
        val avgHour = if (hours.isEmpty()) null else round(hours.average())
        val goal = levels.perKm[1]
        if (abs(avgKm - goal) < MIN_DIFFERENCE) return null
        return GoalSuggestion(avgKm, avgHour, goal)
    }
}
