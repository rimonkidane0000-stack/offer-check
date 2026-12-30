package app.offercheck

import offercheck.core.Settings

/**
 * Shared state between the screen-reading service and the app screen.
 * Everything here lives in memory only and is gone when the app stops.
 */
object Hub {
    @Volatile
    var service: OfferService? = null

    /** Part 1 uses the driver's agreed numbers. The settings screens come in Part 2. */
    @Volatile
    var settings: Settings = Settings()

    @Volatile
    var lastRead: String? = null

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
