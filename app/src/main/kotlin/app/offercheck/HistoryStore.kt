package app.offercheck

import android.content.Context
import offercheck.core.History
import offercheck.core.SavedOffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The last 30 rated offers, kept on the phone for the Offers page. Numbers
 * only: the list never holds a rider's name or an address.
 *
 * It has its own small file, apart from the driver's settings, so nothing
 * that goes wrong here can touch his levels or car cost. The service and the
 * screens run in the same process and share the copy held in memory.
 */
object HistoryStore {
    private const val FILE = "worthit_offers"
    private const val KEY = "list"

    private val lock = Any()
    private var cached: List<SavedOffer>? = null

    // One background thread, so saving never holds up the screen-reading service.
    private val worker: ExecutorService by lazy { Executors.newSingleThreadExecutor() }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Newest first. Never fails: a damaged or missing file gives an empty list. */
    fun list(ctx: Context): List<SavedOffer> = synchronized(lock) {
        val have = cached
        if (have != null) return@synchronized have
        val read = try {
            History.decodeAll(prefs(ctx).getString(KEY, "") ?: "")
        } catch (e: Exception) {
            emptyList()
        }
        cached = read
        read
    }

    /** Reads the file ahead of time, off the main thread, so the first offer is not slowed down by it. */
    fun warmUp(ctx: Context) {
        val app = ctx.applicationContext
        try {
            worker.execute {
                try {
                    list(app)
                } catch (e: Exception) {
                    // Read again on first use.
                }
            }
        } catch (e: Exception) {
            // Same.
        }
    }

    /**
     * Puts a newly rated offer in the list and saves it, all on the background
     * thread. [replacing] is an earlier read of the same offer that turned out
     * to be slightly wrong; it is taken out so the offer is listed once.
     */
    fun record(ctx: Context, offer: SavedOffer, replacing: SavedOffer? = null) {
        val app = ctx.applicationContext
        try {
            worker.execute {
                try {
                    synchronized(lock) {
                        val before = list(app)
                        val base = if (replacing == null) before else before.filterNot { it == replacing }
                        val next = History.add(base, offer)
                        cached = next
                        prefs(app).edit().putString(KEY, History.encodeAll(next)).apply()
                    }
                } catch (e: Exception) {
                    // An offer that could not be saved is simply missing from the list.
                }
            }
        } catch (e: Exception) {
            // The worker refused the job; nothing to do.
        }
    }
}
