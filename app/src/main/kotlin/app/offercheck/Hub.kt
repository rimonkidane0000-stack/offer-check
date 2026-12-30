package app.offercheck

import offercheck.core.Settings

/**
 * Shared state between the screen-reading service and the app screens.
 * The diagnostic texts here live in memory only and are gone when the app stops.
 */
object Hub {
    @Volatile
    var service: OfferService? = null

    @Volatile
    var settings: Settings = Settings()

    @Volatile
    var extras: Prefs.Extras = Prefs.Extras()

    /** One-line summary of the last offer that got a rating. */
    @Volatile
    var lastRead: String? = null

    /** The raw screen text behind the last rating, so a wrong rating can be reported. */
    @Volatile
    var lastRatedText: String? = null

    /** How much text the last scan got from each app, e.g. "UBER" to 0 when Uber exposes nothing. */
    val lastScanChars = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** The last screen from each app that had both a dollar amount and a distance on it. */
    val lastMoneyScreen = java.util.concurrent.ConcurrentHashMap<String, String>()

    private const val KEEP = 5
    private val failed = ArrayDeque<String>()

    /** An offer-looking screen that could not be read, kept so it can be fixed fast. */
    @Synchronized
    fun noteUnreadable(app: String, reason: String, text: String) {
        val entry = "$app: $reason\n---\n$text"
        if (failed.lastOrNull() == entry) return
        failed.addLast(entry)
        while (failed.size > KEEP) failed.removeFirst()
    }

    @Synchronized
    fun failedCount(): Int = failed.size

    @Synchronized
    fun lastFailed(): String? = failed.lastOrNull()
}
