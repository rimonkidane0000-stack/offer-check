package app.offercheck.practice

import java.util.Locale

/** What kind of screen a practice button shows. */
enum class Kind { OFFER, TEXT_PAGE, UBER_MAP }

/**
 * One practice screen. The texts are written exactly as the real apps showed
 * them on 30 December 2026. To add a scenario, add one entry to a list below.
 */
data class Scenario(
    /** The words on the home screen button. */
    val title: String,
    /** What Offer Check should do, shown under the button. No "$", "km" or "min" in it: the Uber home screen is read from a picture. */
    val expect: String,
    val kind: Kind = Kind.OFFER,
    val pay: String = "",
    /** Small words next to the pay, e.g. "Incl. CA$1 bonus". */
    val payNote: String? = null,
    /** Lyft's "$19.58/hr est. rate for this ride". */
    val rateLine: String? = null,
    /** Lyft's "Add to queue" above the offer when a ride is already going. */
    val header: String? = null,
    val pickupLine: String = "",
    val pickupPlace: String = "",
    val tripLine: String = "",
    val tripPlace: String = "",
    val info: List<String> = emptyList(),
    val rider: String = "",
    val stars: String = "",
    val button: String = "",
    /** Uber's small label above the pay. */
    val product: String = "UberX",
    /** Uber: after this long, "Another driver matched to this request" covers the pickup line. 0 = never. */
    val takenAfterMs: Long = 0L,
    /** For a page that is not an offer: its lines, top to bottom. */
    val lines: List<String> = emptyList(),
) {
    private fun leg(line: String): Pair<Int, Double>? {
        val min = MIN_RE.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val km = KM_RE.find(line)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        return min to km
    }

    /** True when only the trip is shown (a scheduled ride), so the drive to the pickup is not counted. */
    val tripOnly: Boolean get() = leg(pickupLine) == null

    /**
     * The numbers Offer Check should show for this offer, worked out from the lines above.
     * @param pictureSafe for the Uber page, which Offer Check reads from a picture:
     * no "$", no unit words and no brackets, so the line cannot be taken for part of the offer.
     */
    fun answer(pictureSafe: Boolean): String {
        val legs = listOfNotNull(leg(pickupLine), leg(tripLine))
        val amount = pay.removePrefix("$").toDoubleOrNull()
        if (legs.isEmpty() || amount == null) return ""
        val minutes = legs.sumOf { it.first }
        val km = legs.sumOf { it.second }
        val perKm = String.format(Locale.US, "%.2f", amount / km)
        val perHour = String.format(Locale.US, "%.0f", amount / minutes * 60.0)
        val kmText = String.format(Locale.US, "%.1f", km)
        return if (pictureSafe) {
            "Answer: time $minutes, distance $kmText, pay per distance $perKm, pay per hour $perHour"
        } else {
            val start = if (tripOnly) "Correct answer after pressing the \$ button (TRIP ONLY)" else "Correct answer"
            "$start: $minutes min, $kmText km, \$$perKm per km, \$$perHour per hour"
        }
    }

    /**
     * Lyft only: the offer's texts in the order the real Lyft app hands them to
     * a screen reader. That is NOT the order they are drawn in: the trip lines
     * come first and the pay comes after them, although the pay is on top.
     */
    fun lyftHanded(): List<String> {
        val out = ArrayList<String>()
        out += "Map"
        out += "Reject ride"
        header?.let { out += it }
        out += pickupLine
        out += pickupPlace
        out += tripLine
        out += tripPlace
        out += info
        out += rider
        out += stars
        out += "Lyft"
        out += pay
        payNote?.let { out += it }
        rateLine?.let { out += it }
        out += button
        out += MAPLIBRE
        return out
    }

    companion object {
        private val MIN_RE = Regex("""(\d+)\s*mins?\b""")
        private val KM_RE = Regex("""(\d+(?:\.\d+)?)\s*km\b""")
        const val MAPLIBRE =
            "Showing a Map created with MapLibre. Scroll by dragging two fingers. Zoom by pinching two fingers."
    }
}

object Scenarios {

    private const val BOX = "A rating box should appear."
    private const val NO_BOX = "No box should appear."

    val lyft: List<Scenario> = listOf(
        Scenario(
            title = "1. Offer with Accept",
            expect = BOX,
            pay = "$5.55",
            payNote = "Incl. CA$1 bonus",
            rateLine = "$19.58/hr est. rate for this ride",
            pickupLine = "4 mins \u2022 1.1 km",
            pickupPlace = "152A Ave NW & 92 St NW, Edmonton",
            tripLine = "13 mins \u2022 6.5 km",
            tripPlace = "127 St NW & 167 Ave NW, Edmonton",
            info = listOf("Priority Mode ride"),
            rider = "joy",
            stars = "5.0",
            button = "Accept",
        ),
        Scenario(
            title = "2. Offer with Add (already on a ride)",
            expect = BOX,
            header = "Add to queue",
            pay = "$6.01",
            rateLine = "$18.03/hr est. rate for this ride",
            pickupLine = "4 mins \u2022 1 km",
            pickupPlace = "137 Ave NW & 64 St NW, Edmonton",
            tripLine = "16 mins \u2022 8.1 km",
            tripPlace = "101 St NW & 106 Ave NW, Edmonton",
            info = listOf("Priority Mode ride"),
            rider = "Sitana",
            stars = "5.0",
            button = "Add",
        ),
        Scenario(
            title = "3. Scheduled ride (Reserve)",
            expect = "No box by itself. Press the floating button of Offer Check: a box marked TRIP ONLY should appear.",
            pay = "$7.05",
            payNote = "Incl. $0.90 bonus",
            pickupLine = "Today \u00B7 2:45PM",
            pickupPlace = "140 Ave NW & 63 St NW",
            tripLine = "9 mins \u2022 4.1 km",
            tripPlace = "119 Ave NW & Wayne Gretzky Dr NW",
            rider = "Lily",
            stars = "4.9",
            button = "Reserve",
        ),
        Scenario(
            title = "4. Short ride under $5",
            expect = BOX,
            pay = "$4.20",
            rateLine = "$19.38/hr est. rate for this ride",
            pickupLine = "5 mins \u2022 1.6 km",
            pickupPlace = "150 Ave NW & 95A St NW, Edmonton",
            tripLine = "8 mins \u2022 3.8 km",
            tripPlace = "140 Ave NW & 66 St NW, Edmonton",
            info = listOf("Priority Mode ride", "You gave them 5 stars on last ride"),
            rider = "Helen",
            stars = "5.0",
            button = "Accept",
        ),
        Scenario(
            title = "5. Home page, no offer",
            expect = NO_BOX,
            kind = Kind.TEXT_PAGE,
            lines = listOf(
                "You're offline",
                "You won't receive any ride requests",
                "Priority Mode",
                "Earnings Goal",
                "$36 of $1,400",
                "SUGGESTED SCHEDULED RIDE",
                "$12.11 Lyft ride",
                "19 mins \u2022 10.9 km",
                "2:30 p.m.",
                "SUGGESTED SCHEDULED RIDE",
                "$9.12 Lyft ride",
                "14 mins \u2022 7 km",
                "View all 27 opportunities",
                "Go Online",
                "$36.21",
                "Messages",
            ),
        ),
        Scenario(
            title = "6. Bonus banner, no offer",
            expect = NO_BOX,
            kind = Kind.TEXT_PAGE,
            lines = listOf(
                "You unlocked a 10% bonus",
                "Accept your next ride to get it",
                "10% Turbo",
                "Unlocked",
                "Scheduled ride",
                "45 min \u00B7 82 km",
                "You're online",
                "Earnings Goal",
                "$25.40",
            ),
        ),
    )

    // Titles here never put a button word (Accept, Match) at the start of a
    // line, because Offer Check reads the Uber home screen from a picture too.
    val uber: List<Scenario> = listOf(
        Scenario(
            title = "1. Offer with the blue button (Accept)",
            expect = BOX,
            pay = "$7.84",
            stars = "4.89",
            pickupLine = "4 min (1.5 km)",
            pickupPlace = "EXPO Centre, Entrance 3",
            tripLine = "12 mins (6.5 km)",
            tripPlace = "4135 41A St NW, Northeast Edmonton, Edmonton",
            button = "Accept",
        ),
        Scenario(
            title = "2. Offer with the grey button (Match)",
            expect = BOX,
            pay = "$3.89",
            stars = "4.93",
            pickupLine = "4 min (1.1 km)",
            pickupPlace = "14225 94 St NW, Edmonton",
            tripLine = "3 mins (1.1 km)",
            tripPlace = "9499 137 Ave NW, Edmonton",
            button = "Match",
        ),
        Scenario(
            title = "3. Longer offer (Accept)",
            expect = BOX,
            pay = "$7.70",
            stars = "4.94",
            pickupLine = "3 min (1.5 km)",
            pickupPlace = "8309 83 St NW, Glengarry, Edmonton",
            tripLine = "15 mins (6.8 km)",
            tripPlace = "13730 NW 140 St, Edmonton",
            button = "Accept",
        ),
        Scenario(
            title = "4. Offer that another driver takes",
            expect = "A box should appear, then go away when the grey notice covers the offer.",
            pay = "$3.89",
            stars = "4.93",
            pickupLine = "4 min (1.1 km)",
            pickupPlace = "14225 94 St NW, Edmonton",
            tripLine = "3 mins (1.1 km)",
            tripPlace = "9499 137 Ave NW, Edmonton",
            button = "Match",
            takenAfterMs = 4000L,
        ),
        Scenario(
            title = "5. Map, no offer",
            expect = "No box should appear. The floating button of Offer Check should say there is nothing to rate.",
            kind = Kind.UBER_MAP,
            pay = "$10.33",
        ),
    )

    fun all(uber: Boolean): List<Scenario> = if (uber) this.uber else lyft
}
