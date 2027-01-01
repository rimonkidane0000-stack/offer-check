package offercheck.core

/**
 * Tidies text that was read from a picture of the screen. A picture reader
 * sometimes mixes up characters that look alike, for example it read
 * "1.1 km" as "1.l km" on a real Uber offer, which made a whole leg vanish.
 */
object PictureText {

    /** A number, possibly with look-alike letters in it, that is not part of a word. */
    private val numberLike = Regex("""(?<![A-Za-z])[0-9lI|Oo]+(?:[.,][0-9lI|Oo]+)?(?![A-Za-z])""")

    private val minutesWord = Regex("""\b(?:mins?|minutes?|hrs?|hours?)\b""", RegexOption.IGNORE_CASE)
    private val numberWithDistance =
        Regex("""\d(?:[.,]\d{1,2})?\s*(?:km|kilomet(?:er|re)s?|mi|miles?)\b""", RegexOption.IGNORE_CASE)
    private val distanceWord = Regex("""\b(?:km|kilomet(?:er|re)s?|mi|miles?)\b""", RegexOption.IGNORE_CASE)

    /** Puts 1 and 0 back where l, I, | or O were read inside a number. Words are left alone. */
    fun clean(text: String): String = numberLike.replace(text) { m ->
        val v = m.value
        if (v.none { it.isDigit() }) {
            v
        } else {
            v.map {
                when (it) {
                    'l', 'I', '|' -> '1'
                    'O', 'o' -> '0'
                    else -> it
                }
            }.joinToString("")
        }
    }

    /**
     * True when every distance on the screen has a readable number in front of
     * it. If one does not, part of the trip would be left out and the rating
     * would look far better than it is, so the offer must not be rated.
     */
    fun legsComplete(text: String): Boolean {
        val distances = distanceWord.findAll(text).count()
        val readable = numberWithDistance.findAll(text).count()
        return distances > 0 && distances == readable && minutesWord.containsMatchIn(text)
    }

    private val goneWords = Regex("""another driver|matched to|no longer available""", RegexOption.IGNORE_CASE)

    /** True when the app is saying the offer was taken by someone else, so there is nothing left to rate. */
    fun offerGone(text: String): Boolean = goneWords.containsMatchIn(text)

    private val uberLeg = Regex("""\d{1,3}\s*mins?\s*\(\s*\d{1,3}(?:[.,]\d{1,2})?\s*km\s*\)""", RegexOption.IGNORE_CASE)

    /**
     * True when the text has Uber's own way of writing a trip, "4 min (1.5 km)",
     * at least twice. Lyft writes "4 mins - 1.5 km" with no brackets, so this
     * tells an Uber offer apart even when Android will not say whose window it is.
     */
    fun looksLikeUber(text: String): Boolean = uberLeg.findAll(text).count() >= 2

    /**
     * Cuts whole-screen text down to just the Uber offer: three lines above its
     * first trip line (the pay sits there) to a few lines below its last one
     * (the drop-off and the button). Whatever another app shows above or below
     * the popup is left out, so its numbers cannot leak into the rating.
     */
    fun uberBlock(text: String): String {
        val lines = text.lines()
        val first = lines.indexOfFirst { uberLeg.containsMatchIn(it) }
        val last = lines.indexOfLast { uberLeg.containsMatchIn(it) }
        if (first < 0) return text
        val from = (first - 3).coerceAtLeast(0)
        val to = (last + 4).coerceAtMost(lines.size - 1)
        return lines.subList(from, to + 1).joinToString("\n")
    }

    private val uberLegParts =
        Regex("""(\d{1,3})(\s*mins?\s*\(?\s*)(\d{2,3})(\s*km\b)""", RegexOption.IGNORE_CASE)

    /**
     * Uber always writes a distance with one decimal ("7.7 km", "3.0 km"). A
     * picture reader sometimes loses the point and reads "77 km", which on a
     * real offer turned 33.5 km into 102.8 km. When a distance has no point
     * and could not be driven in the minutes beside it (over 110 km/h), the
     * point is put back before the last digit.
     */
    fun fixUberDistances(text: String): String = uberLegParts.replace(text) { m ->
        val min = m.groupValues[1].toDouble()
        val raw = m.groupValues[3]
        val km = raw.toDouble()
        if (min > 0 && km / min * 60.0 > 110.0) {
            m.groupValues[1] + m.groupValues[2] + raw.dropLast(1) + "." + raw.last() + m.groupValues[4]
        } else {
            m.value
        }
    }

    private val anyLeg = Regex("""\d{1,3}\s*mins?\s*\(?\s*\d{1,3}(?:[.,]\d{1,2})?\s*km""", RegexOption.IGNORE_CASE)

    /**
     * How many "N min (X km)" lines the text has. One Uber offer has exactly
     * two: the drive to the pickup and the trip. More than two means two offer
     * cards were on screen at once (Trip Radar while a card slides away), and
     * adding them up gave a real $28.42 offer 75 minutes instead of 41.
     */
    fun uberLegCount(text: String): Int = anyLeg.findAll(text).count()

    private val loneStop = Regex("""(?m)^(\s*)[lI|](\s+stops?\b)""")

    /** "1 stop" read as "l stop" or "I stop" is put right, so the stop is not lost. */
    fun fixStopLine(text: String): String = loneStop.replace(text) { it.groupValues[1] + "1" + it.groupValues[2] }

    /**
     * True when the minutes cannot be right for the distance: some part of the
     * trip of 2 km or more would need an average above 110 km/h. A picture
     * reader sometimes drops a digit ("13 mins" read as "3 mins"), which makes
     * the pay per hour look far better than it is.
     */
    fun speedLooksWrong(o: ParsedOffer): Boolean {
        fun tooFast(km: Double?, min: Double?) = km != null && min != null && min > 0 && km >= 2.0 && km / min * 60.0 > 110.0
        val pickupKm = o.pickupKm
        val pickupMin = o.pickupMin
        val totalMin = o.totalMin
        if (pickupKm == null || pickupMin == null || totalMin == null) return tooFast(o.totalKm, totalMin)
        return tooFast(pickupKm, pickupMin) || tooFast(o.totalKm - pickupKm, totalMin - pickupMin)
    }
}
