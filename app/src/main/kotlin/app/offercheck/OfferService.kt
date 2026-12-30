package app.offercheck

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import offercheck.core.OfferParser
import offercheck.core.ParseResult
import offercheck.core.ParsedOffer
import offercheck.core.Rater
import offercheck.core.SourceApp

/**
 * Reads what Lyft Driver and Uber Driver show on screen, finds an offer in it
 * and shows the rating box. Screens from every other app are ignored. It only
 * reads; it never taps anything.
 */
class OfferService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var overlay: OverlayBox? = null
    private var lastSeenAt = 0L
    private var sampleUntil = 0L
    private val scan = Runnable { scanNow() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlay = OverlayBox(this)
        Hub.service = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (appFor(pkg) == SourceApp.UNKNOWN) return
        handler.removeCallbacks(scan)
        handler.postDelayed(scan, SCAN_DELAY_MS)
    }

    override fun onInterrupt() {
        overlay?.hide()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        overlay?.hide()
        overlay = null
        if (Hub.service === this) Hub.service = null
        super.onDestroy()
    }

    /** Shows the box with this morning's real Lyft offer, so the box can be seen without an offer. */
    fun showSample() {
        val result = OfferParser.parse(SAMPLE, SourceApp.LYFT) as? ParseResult.Ok ?: return
        sampleUntil = SystemClock.uptimeMillis() + SAMPLE_MS
        overlay?.show(result.offer, Rater.rate(result.offer, Hub.settings), Hub.settings)
        handler.removeCallbacks(scan)
        handler.postDelayed(scan, SAMPLE_MS)
    }

    private fun scanNow() {
        val now = SystemClock.uptimeMillis()
        val box = overlay ?: return
        val offer = try {
            readOffer()
        } catch (e: Exception) {
            null
        }
        if (offer != null) {
            lastSeenAt = now
            sampleUntil = 0L
            val rating = Rater.rate(offer, Hub.settings)
            box.show(offer, rating, Hub.settings)
            Hub.lastRead = "${offer.app}: ${rating.level.label}, " +
                "\$${"%.2f".format(java.util.Locale.US, rating.perKm)} per km"
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, RESCAN_MS)
            return
        }
        if (!box.visible) return
        if (now < sampleUntil) return
        if (now - lastSeenAt >= HIDE_AFTER_MS) {
            box.hide()
        } else {
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, RESCAN_MS)
        }
    }

    private fun readOffer(): ParsedOffer? {
        val roots = ArrayList<AccessibilityNodeInfo>()
        try {
            for (w in windows) {
                val root = w.root ?: continue
                roots.add(root)
            }
        } catch (e: Exception) {
            // Some phones refuse the window list now and then; fall back below.
        }
        if (roots.isEmpty()) rootInActiveWindow?.let { roots.add(it) }

        for (root in roots) {
            val app = appFor(root.packageName?.toString() ?: "")
            if (app == SourceApp.UNKNOWN) continue
            val sb = StringBuilder()
            collect(root, sb, 0)
            val text = sb.toString()
            if (!OfferParser.looksLikeOffer(text)) continue
            when (val result = OfferParser.parse(text, app)) {
                is ParseResult.Ok -> return result.offer
                is ParseResult.Unreadable -> Hub.noteUnreadable(app.name, result.reason, text)
            }
        }
        return null
    }

    private fun collect(node: AccessibilityNodeInfo?, out: StringBuilder, depth: Int) {
        if (node == null || depth > MAX_DEPTH || out.length > MAX_CHARS) return
        val text = node.text?.toString()?.trim()
        val desc = node.contentDescription?.toString()?.trim()
        if (!text.isNullOrEmpty()) out.append(text).append('\n')
        if (!desc.isNullOrEmpty() && desc != text) out.append(desc).append('\n')
        for (i in 0 until node.childCount) {
            val child = try {
                node.getChild(i)
            } catch (e: Exception) {
                null
            }
            collect(child, out, depth + 1)
        }
    }

    private fun appFor(pkg: String): SourceApp {
        val p = pkg.lowercase()
        return when {
            p.contains("lyft") -> SourceApp.LYFT
            p.contains("ubercab") || p.contains("uber") -> SourceApp.UBER
            else -> SourceApp.UNKNOWN
        }
    }

    companion object {
        private const val SCAN_DELAY_MS = 200L
        private const val RESCAN_MS = 1000L
        private const val HIDE_AFTER_MS = 2500L
        private const val SAMPLE_MS = 8000L
        private const val MAX_DEPTH = 40
        private const val MAX_CHARS = 6000

        private val SAMPLE = listOf(
            "\$5.01",
            "\$30.06/hr est. rate for this ride",
            "4 mins · 1.6 km",
            "Sample pickup, Edmonton",
            "6 mins · 3 km",
            "Sample drop-off, Edmonton",
            "Accept",
        ).joinToString("\n")
    }
}
