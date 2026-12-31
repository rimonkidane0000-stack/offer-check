package offercheck.core

enum class SourceApp { LYFT, UBER, UNKNOWN }

/**
 * One offer as read from the screen. Holds numbers only, plus the drop-off
 * text which is used in memory for the dead-end check and is never saved.
 */
data class ParsedOffer(
    val app: SourceApp,
    val pay: Double,
    val pickupMin: Double?,
    val pickupKm: Double?,
    val totalMin: Double?,
    val totalKm: Double,
    val dropOffText: String?,
    /** Extra stops on the way, as the offer states them ("Ride has 1 stop"). Waiting there is not in the minutes. */
    val stops: Int = 0,
)

sealed class ParseResult {
    data class Ok(val offer: ParsedOffer) : ParseResult()
    data class Unreadable(val reason: String) : ParseResult()
}

/**
 * Reads an offer "by meaning": it looks for a dollar amount and for
 * time-and-distance pairs anywhere in the text, so it does not depend on
 * where Lyft or Uber place things on the screen.
 */
object OfferParser {

    private const val KM_PER_MILE = 1.609344

    private val moneyRe = Regex(
        """(\+\s*)?\$\s?(\d{1,4}(?:[.,]\d{1,2})?)(\s*/\s*(?:hr|h|hour|km|mi|mile)\b)?""",
        RegexOption.IGNORE_CASE,
    )

    private const val DUR =
        """(?:(\d{1,2})\s*(?:hrs?|hours?|h)\b\s*(?:(\d{1,2})\s*(?:mins?|minutes?)\b)?|(\d{1,3})\s*(?:mins?|minutes?)\b)"""
    private const val DIST =
        """(\d{1,3}(?:[.,]\d{1,2})?)\s*(km|kilomet(?:er|re)s?|mi|miles?)\b"""

    /** "4 mins · 1.6 km", "2 min (0.2 km)", "1 hr 5 min - 62 km" */
    private val legRe = Regex(DUR + """\s*[^0-9A-Za-z$/]{0,5}\s*""" + DIST, RegexOption.IGNORE_CASE)
    private val durOnlyRe = Regex(DUR, RegexOption.IGNORE_CASE)
    private val distOnlyRe = Regex("""(?<![/\d.,])""" + DIST, RegexOption.IGNORE_CASE)

    private val stopWords = Regex(
        """^(accept|decline|open app|match|verified|you gave|uberx?|lyft|\$|\d+(\.\d+)?$)""",
        RegexOption.IGNORE_CASE,
    )

    private val offerButtons = setOf("accept", "decline", "open app", "match")

    /**
     * True when the screen has a button an offer has: a line that is exactly
     * "Accept", "Decline", "Open app" or "Match". A sentence that merely
     * contains one of those words ("Accept your next ride to get it") does not
     * count. Used by auto-check so the map, a trip in progress or an earnings
     * page is not rated as if it were an offer.
     */
    fun looksLikeOffer(text: String): Boolean = text.lineSequence().any { raw ->
        val line = raw.trim().lowercase()
        if (line in offerButtons) return@any true
        // With a ride already going, the button for the next one says "Add"
        // instead of "Accept". A button is short; a sentence is not.
        val words = line.split(Regex("""\s+"""))
        words.size <= 3 && words[0] in buttonFirstWords
    }

    private val buttonFirstWords = setOf("accept", "add", "match", "decline")

    /** In strict mode the pay must sit this close before the first time-and-distance line. */
    private const val MAX_PAY_GAP = 300

    private data class Leg(val minutes: Double?, val km: Double, val start: Int, val end: Int)

    /**
     * @param strict used by auto-check: the pay has to sit close to the trip
     * details, just before or just after them, the way a real offer is. The tap
     * button uses the relaxed mode so it can also read reservations.
     */
    fun parse(rawText: String, hint: SourceApp = SourceApp.UNKNOWN, strict: Boolean = false): ParseResult {
        val text = rawText.replace('\u00A0', ' ').replace('\u202F', ' ')

        var legs = legRe.findAll(text).mapNotNull { m ->
            val minutes = minutesOf(m.groupValues[1], m.groupValues[2], m.groupValues[3])
            val km = kmOf(m.groupValues[4], m.groupValues[5]) ?: return@mapNotNull null
            Leg(minutes, km, m.range.first, m.range.last + 1)
        }.toList()

        if (legs.isEmpty()) legs = looseLegs(text)
        if (legs.isEmpty()) return ParseResult.Unreadable("no time or distance found")

        val pay = findPay(text, legs.first().start, legs.last().end, strict)
            ?: return ParseResult.Unreadable(
                if (strict) "no pay amount next to the trip details" else "no pay amount found",
            )

        val totalKm = legs.sumOf { it.km }
        val totalMin = if (legs.all { it.minutes != null }) legs.sumOf { it.minutes!! } else null

        if (pay < 1.0 || pay > 500.0) return ParseResult.Unreadable("pay looks wrong: $pay")
        if (totalKm < 0.1 || totalKm > 500.0) return ParseResult.Unreadable("distance looks wrong: $totalKm")
        if (totalMin != null && (totalMin < 1.0 || totalMin > 600.0)) {
            return ParseResult.Unreadable("time looks wrong: $totalMin")
        }

        val hasPickup = legs.size >= 2
        val last = legs.last()
        val nextStart = text.length
        val dropOff = placeAfter(text, last.end, nextStart)

        return ParseResult.Ok(
            ParsedOffer(
                app = if (hint != SourceApp.UNKNOWN) hint else detectApp(text),
                pay = pay,
                pickupMin = if (hasPickup) legs.first().minutes else null,
                pickupKm = if (hasPickup) legs.first().km else null,
                totalMin = totalMin,
                totalKm = totalKm,
                dropOffText = dropOff,
                stops = stopsIn(text),
            ),
        )
    }

    /** Times and distances that are not side by side, e.g. split by the picture reader. */
    private fun looseLegs(text: String): List<Leg> {
        val durs = durOnlyRe.findAll(text).toList()
        val dists = distOnlyRe.findAll(text).toList()
        if (dists.isEmpty()) return emptyList()
        return dists.mapIndexedNotNull { i, d ->
            val km = kmOf(d.groupValues[1], d.groupValues[2]) ?: return@mapIndexedNotNull null
            val minutes = if (durs.size == dists.size) {
                val g = durs[i].groupValues
                minutesOf(g[1], g[2], g[3])
            } else {
                null
            }
            Leg(minutes, km, d.range.first, d.range.last + 1)
        }
    }

    private val stopsRe = Regex("""\b(\d{1,2})\s+stops?\b""", RegexOption.IGNORE_CASE)
    private val manyStopsRe = Regex("""\bmultiple\s+stops\b""", RegexOption.IGNORE_CASE)

    /** How many extra stops the offer mentions: "Ride has 1 stop" gives 1, "Multiple stops" gives 2, nothing gives 0. */
    fun stopsIn(text: String): Int {
        stopsRe.find(text)?.let { return it.groupValues[1].toInt().coerceIn(0, 9) }
        return if (manyStopsRe.containsMatchIn(text)) 2 else 0
    }

    private fun findPay(text: String, firstLegStart: Int, lastLegEnd: Int, strict: Boolean): Double? {
        val amounts = moneyRe.findAll(text)
            .filter { it.groupValues[1].isEmpty() && it.groupValues[3].isEmpty() }
            .mapNotNull { m -> num(m.groupValues[2])?.let { it to m.range.first } }
            .toList()
        if (amounts.isEmpty()) return null
        if (strict) {
            val near = amounts.filter { it.second < firstLegStart && firstLegStart - it.second <= MAX_PAY_GAP }
            if (near.isNotEmpty()) return near.maxOf { it.first }
            // Lyft's own screen hands over the trip lines first and the pay
            // after them, even though the pay is drawn on top.
            val after = amounts.filter { it.second >= lastLegEnd && it.second - lastLegEnd <= MAX_PAY_GAP }
            return if (after.isEmpty()) null else after.maxOf { it.first }
        }
        val beforeLegs = amounts.filter { it.second < firstLegStart }
        return (if (beforeLegs.isNotEmpty()) beforeLegs else amounts).maxOf { it.first }
    }

    private fun placeAfter(text: String, from: Int, until: Int): String? {
        val lines = text.substring(from, until).lines().map { it.trim(' ', ')', '(', '·', '•', '▪', '-') }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty() || stopWords.containsMatchIn(lines[0])) return null
        val first = lines[0]
        val second = lines.getOrNull(1)
        val joined = if (first.endsWith(",") && second != null && !stopWords.containsMatchIn(second)) {
            "$first $second"
        } else {
            first
        }
        return joined.take(120)
    }

    private fun minutesOf(hours: String, minsAfterHours: String, minsAlone: String): Double? {
        if (minsAlone.isNotEmpty()) return minsAlone.toDoubleOrNull()
        if (hours.isEmpty()) return null
        val h = hours.toDoubleOrNull() ?: return null
        return h * 60 + (minsAfterHours.toDoubleOrNull() ?: 0.0)
    }

    private fun kmOf(value: String, unit: String): Double? {
        val n = num(value) ?: return null
        return if (unit.lowercase().startsWith("mi")) n * KM_PER_MILE else n
    }

    private fun num(s: String): Double? = s.replace(',', '.').toDoubleOrNull()

    private fun detectApp(text: String): SourceApp {
        val t = text.lowercase()
        return when {
            "lyft" in t -> SourceApp.LYFT
            "uber" in t -> SourceApp.UBER
            else -> SourceApp.UNKNOWN
        }
    }
}
