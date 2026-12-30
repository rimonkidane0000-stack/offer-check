package app.offercheck

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import offercheck.core.OfferParser
import offercheck.core.ParseResult
import offercheck.core.ParsedOffer
import offercheck.core.Rater
import offercheck.core.SourceApp
import java.util.Locale

/**
 * Reads what Lyft Driver and Uber Driver show on screen, finds an offer in it
 * and shows the rating box. Screens from every other app are ignored. It only
 * reads; it never taps anything.
 */
class OfferService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var overlay: OverlayBox? = null
    private var bubble: Bubble? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lastSeenAt = 0L
    private var holdUntil = 0L
    private var lastSpokenKey: String? = null
    private var autoKey: String? = null
    private var autoKeySince = 0L
    private val scan = Runnable { scanNow() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Hub.settings = Prefs.settings(this)
        Hub.extras = Prefs.extras(this)
        overlay = OverlayBox(this)
        bubble = Bubble(this) { manualCheck() }
        Hub.service = this
        settingsChanged()
    }

    /** Called when the driver changes a switch or a number in the app. */
    fun settingsChanged() {
        val extras = Hub.extras
        if (extras.bubbleOn) bubble?.show() else bubble?.hide()
        if (extras.voiceOn && tts == null) {
            tts = TextToSpeech(this) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) tts?.setLanguage(Locale.CANADA)
            }
        }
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
        bubble?.hide()
        overlay = null
        bubble = null
        tts?.shutdown()
        tts = null
        if (Hub.service === this) Hub.service = null
        super.onDestroy()
    }

    /** Shows the box with a real Lyft offer from 30 December, so the box can be seen without an offer. */
    fun showSample() {
        val result = OfferParser.parse(SAMPLE, SourceApp.LYFT) as? ParseResult.Ok ?: return
        present(result.offer, speak = true, holdMs = HOLD_MS)
    }

    /** The floating button: rate whatever Lyft or Uber is showing right now, offer or reservation. */
    private fun manualCheck() {
        val offer = try {
            readOffer(auto = false)
        } catch (e: Exception) {
            null
        }
        if (offer == null) {
            Toast.makeText(this, "Nothing to rate on screen. Open the Lyft or Uber offer first.", Toast.LENGTH_LONG).show()
        } else {
            present(offer, speak = true, holdMs = HOLD_MS)
        }
    }

    private fun present(offer: ParsedOffer, speak: Boolean, holdMs: Long) {
        val settings = Hub.settings
        val rating = Rater.rate(offer, settings)
        overlay?.show(offer, rating, settings)
        Hub.lastRead = "${offer.app}: ${rating.level.label}, ${Ui.money(rating.perKm)} per km"
        if (holdMs > 0) {
            holdUntil = SystemClock.uptimeMillis() + holdMs
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, holdMs)
        }
        val key = "${offer.app}|${offer.pay}|${offer.totalKm}|${offer.totalMin}"
        if (speak && Hub.extras.voiceOn && ttsReady && (holdMs > 0 || key != lastSpokenKey)) {
            tts?.speak(Rater.spoken(rating), TextToSpeech.QUEUE_FLUSH, null, "offer")
        }
        lastSpokenKey = key
    }

    private fun scanNow() {
        val now = SystemClock.uptimeMillis()
        val box = overlay ?: return
        var offer = try {
            readOffer(auto = true)
        } catch (e: Exception) {
            null
        }
        // A real offer is gone within seconds. If the very same one is still
        // being "seen" long after, it is a leftover from a screen that is no
        // longer showing (seen 30 Dec 2026: an old Lyft offer rated on top of
        // an Uber offer), so it is ignored until something new arrives.
        if (offer != null) {
            val key = "${offer.app}|${offer.pay}|${offer.totalKm}|${offer.totalMin}"
            if (key != autoKey) {
                autoKey = key
                autoKeySince = now
            } else if (now - autoKeySince > STALE_MS) {
                offer = null
            }
        }
        if (offer != null) {
            lastSeenAt = now
            holdUntil = 0L
            present(offer, speak = true, holdMs = 0)
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, RESCAN_MS)
            return
        }
        if (!box.visible) {
            lastSpokenKey = null
            return
        }
        if (now < holdUntil) return
        if (now - lastSeenAt >= HIDE_AFTER_MS) {
            box.hide()
            lastSpokenKey = null
        } else {
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, RESCAN_MS)
        }
    }

    /**
     * @param auto true for the automatic check, which only accepts a screen
     * that has an offer button and the pay right before the trip details.
     */
    private fun readOffer(auto: Boolean): ParsedOffer? {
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
            Hub.lastScanChars[app.name] = text.length
            if (text.contains('$') && text.contains("km", ignoreCase = true)) {
                Hub.lastMoneyScreen[app.name] = text
            }
            if (auto && !OfferParser.looksLikeOffer(text)) continue
            when (val result = OfferParser.parse(text, app, strict = auto)) {
                is ParseResult.Ok -> {
                    Hub.lastRatedText = "${app.name}\n---\n$text"
                    return result.offer
                }
                is ParseResult.Unreadable -> Hub.noteUnreadable(app.name, result.reason, text)
            }
        }
        return null
    }

    /** Only text the driver can actually see is read; hidden parts of the screen are skipped. */
    private fun collect(node: AccessibilityNodeInfo?, out: StringBuilder, depth: Int) {
        if (node == null || depth > MAX_DEPTH || out.length > MAX_CHARS) return
        if (!node.isVisibleToUser) return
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
        private const val HOLD_MS = 8000L
        private const val STALE_MS = 45000L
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
