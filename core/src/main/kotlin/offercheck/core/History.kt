package offercheck.core

/**
 * One rated offer as it is kept for the Offers page. Numbers only: no rider
 * name and no address is ever stored here.
 */
data class SavedOffer(
    val app: SourceApp,
    /** When it was rated, in milliseconds since 1970 (the phone's clock). */
    val atMs: Long,
    val pay: Double,
    val pickupMin: Double?,
    val pickupKm: Double?,
    val totalMin: Double?,
    val totalKm: Double,
    val perKm: Double,
    val perHour: Double?,
    val keepTotal: Double,
    val keepPerKm: Double,
    val level: Level,
    val kmLevel: Level,
    val hourLevel: Level?,
    val stops: Int,
    val tripOnly: Boolean,
    val underLowestPay: Boolean,
) {
    val tripMin: Double? get() = if (totalMin != null && pickupMin != null) totalMin - pickupMin else if (pickupMin == null) totalMin else null
    val tripKm: Double get() = if (pickupKm != null) totalKm - pickupKm else totalKm

    companion object {
        fun of(offer: ParsedOffer, rating: Rating, atMs: Long) = SavedOffer(
            app = offer.app,
            atMs = atMs,
            pay = offer.pay,
            pickupMin = offer.pickupMin,
            pickupKm = offer.pickupKm,
            totalMin = offer.totalMin,
            totalKm = offer.totalKm,
            perKm = rating.perKm,
            perHour = rating.perHour,
            keepTotal = rating.keepTotal,
            keepPerKm = rating.keepPerKm,
            level = rating.level,
            kmLevel = rating.kmLevel,
            hourLevel = rating.hourLevel,
            stops = offer.stops,
            tripOnly = rating.warnings.any { it is Warning.TripOnly },
            underLowestPay = rating.warnings.any { it is Warning.UnderLowestPay },
        )
    }
}

/** The list behind the Offers page: newest first, never more than [CAP] offers. */
object History {
    const val CAP = 30

    /** The same offer is often read several times while it is on screen; within this time it counts once. */
    private const val SAME_OFFER_MS = 120_000L

    private fun same(a: SavedOffer, b: SavedOffer) =
        a.app == b.app && a.pay == b.pay && a.totalKm == b.totalKm && a.totalMin == b.totalMin &&
            kotlin.math.abs(a.atMs - b.atMs) <= SAME_OFFER_MS

    /** Puts a newly rated offer at the front. A repeat read of an offer already there replaces it. */
    fun add(list: List<SavedOffer>, offer: SavedOffer): List<SavedOffer> {
        val rest = list.filterNot { same(it, offer) }
        val kept = if (rest.size == list.size) offer else offer.copy(atMs = list.first { same(it, offer) }.atMs)
        return (listOf(kept) + rest).sortedByDescending { it.atMs }.take(CAP)
    }

    // ---- saving as text, one offer per line ----

    private const val SEP = "|"

    fun encode(o: SavedOffer): String = listOf(
        o.app.name, o.atMs, o.pay, o.pickupMin ?: "", o.pickupKm ?: "", o.totalMin ?: "", o.totalKm,
        o.perKm, o.perHour ?: "", o.keepTotal, o.keepPerKm, o.level.name, o.kmLevel.name,
        o.hourLevel?.name ?: "", o.stops, if (o.tripOnly) 1 else 0, if (o.underLowestPay) 1 else 0,
    ).joinToString(SEP)

    /** Null when the line is damaged or from a version this one cannot read; such a line is simply skipped. */
    fun decode(line: String): SavedOffer? = try {
        val f = line.split(SEP)
        if (f.size < 17) {
            null
        } else {
            SavedOffer(
                app = SourceApp.valueOf(f[0]),
                atMs = f[1].toLong(),
                pay = f[2].toDouble(),
                pickupMin = f[3].toDoubleOrNull(),
                pickupKm = f[4].toDoubleOrNull(),
                totalMin = f[5].toDoubleOrNull(),
                totalKm = f[6].toDouble(),
                perKm = f[7].toDouble(),
                perHour = f[8].toDoubleOrNull(),
                keepTotal = f[9].toDouble(),
                keepPerKm = f[10].toDouble(),
                level = Level.valueOf(f[11]),
                kmLevel = Level.valueOf(f[12]),
                hourLevel = if (f[13].isEmpty()) null else Level.valueOf(f[13]),
                stops = f[14].toInt(),
                tripOnly = f[15] == "1",
                underLowestPay = f[16] == "1",
            )
        }
    } catch (e: Exception) {
        null
    }

    fun encodeAll(list: List<SavedOffer>): String = list.joinToString("\n") { encode(it) }

    fun decodeAll(text: String): List<SavedOffer> =
        text.lineSequence().filter { it.isNotBlank() }.mapNotNull { decode(it) }
            .sortedByDescending { it.atMs }.take(CAP).toList()

    // ---- the numbers on the Offers page ----

    data class Tally(val met: Int, val of: Int)

    data class Summary(
        val total: Int,
        /** Offers rated Good or Excellent. */
        val worthIt: Int,
        val counts: Map<Level, Int>,
        /** Offers that reach the goal on pay per km, pay per hour and the lowest pay, all three. */
        val metAll: Int,
        val metPerKm: Int,
        val metPerHour: Int,
        val metLowestPay: Int,
        val goalPerKm: Double,
        val goalPerHour: Double,
        val lowestPay: Double?,
        val byApp: Map<SourceApp, Tally>,
    ) {
        val metAllPercent: Int get() = if (total == 0) 0 else Math.round(metAll * 100.0 / total).toInt()
    }

    /** Works out the page's numbers for the newest [take] offers, against the driver's goals as they are now. */
    fun summarise(list: List<SavedOffer>, take: Int, s: Settings): Summary {
        val shown = list.sortedByDescending { it.atMs }.take(take)
        val goalKm = s.levels.perKm[1]
        val goalHour = s.levels.perHour[1]
        fun km(o: SavedOffer) = o.perKm >= goalKm
        fun hour(o: SavedOffer) = o.perHour != null && o.perHour >= goalHour
        fun pay(o: SavedOffer) = s.lowestPay == null || o.pay >= s.lowestPay
        fun all(o: SavedOffer) = km(o) && hour(o) && pay(o)
        return Summary(
            total = shown.size,
            worthIt = shown.count { it.level.ordinal <= Level.GOOD.ordinal },
            counts = Level.values().associateWith { lv -> shown.count { it.level == lv } },
            metAll = shown.count { all(it) },
            metPerKm = shown.count { km(it) },
            metPerHour = shown.count { hour(it) },
            metLowestPay = shown.count { pay(it) },
            goalPerKm = goalKm,
            goalPerHour = goalHour,
            lowestPay = s.lowestPay,
            byApp = listOf(SourceApp.LYFT, SourceApp.UBER).associateWith { app ->
                val mine = shown.filter { it.app == app }
                Tally(mine.count { all(it) }, mine.size)
            },
        )
    }
}
