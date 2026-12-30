package app.offercheck

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import offercheck.core.OfferParser
import offercheck.core.PictureText
import offercheck.core.ParseResult
import offercheck.core.ParsedOffer
import offercheck.core.Rater
import offercheck.core.SourceApp
import java.util.Locale

/**
 * Reads what Lyft Driver and Uber Driver show on screen, finds an offer in it
 * and shows a rating box for each app. Screens from every other app are
 * ignored. It only reads; it never taps anything.
 *
 * Lyft hands over its on-screen text directly. Uber did not (30 Dec 2026), so
 * when Uber is on screen and its text gives no offer, the service takes a
 * snapshot of the screen and reads the Uber part of it on the phone.
 */
class OfferService : AccessibilityService() {

    /** Everything that is tracked separately for Lyft and for Uber. */
    private class Track(val app: SourceApp, val box: OverlayBox, val hideAfterMs: Long) {
        var lastSeenAt = 0L
        var holdUntil = 0L
        var autoKey: String? = null
        var autoKeySince = 0L
        var lastSpokenKey: String? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var tracks: Map<SourceApp, Track> = emptyMap()
    private var bubble: Bubble? = null
    private var notice: Notice? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val scan = Runnable { scanNow() }

    // What the last look at the screen found, used by the Uber snapshot reading.
    private var uberOnScreen = false
    private var windowRects: List<Pair<Rect, String>> = emptyList()
    private var lastUberEventAt = 0L

    private var recognizer: TextRecognizer? = null
    private var pictureBusy = false
    private var lastPictureAt = 0L
    private var lastPictureKey: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        Hub.settings = Prefs.settings(this)
        Hub.extras = Prefs.extras(this)
        val count = { tracks.values.count { it.box.visible } }
        tracks = mapOf(
            SourceApp.LYFT to Track(SourceApp.LYFT, OverlayBox(this, count), 2500L),
            SourceApp.UBER to Track(SourceApp.UBER, OverlayBox(this, count), 5000L),
        )
        bubble = Bubble(this) { manualCheck() }
        notice = Notice(this)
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
        val app = appFor(pkg)
        if (app == SourceApp.UNKNOWN) return
        if (app == SourceApp.UBER) lastUberEventAt = SystemClock.uptimeMillis()
        handler.removeCallbacks(scan)
        handler.postDelayed(scan, SCAN_DELAY_MS)
    }

    override fun onInterrupt() {
        tracks.values.forEach { it.box.hide() }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        tracks.values.forEach { it.box.hide() }
        tracks = emptyMap()
        bubble?.hide()
        bubble = null
        notice?.hide()
        notice = null
        tts?.shutdown()
        tts = null
        recognizer?.close()
        recognizer = null
        if (Hub.service === this) Hub.service = null
        super.onDestroy()
    }

    /** Shows the box with a real Lyft offer from 30 December, so the box can be seen without an offer. */
    fun showSample() {
        val result = OfferParser.parse(SAMPLE, SourceApp.LYFT) as? ParseResult.Ok ?: return
        val track = tracks[SourceApp.LYFT] ?: return
        present(track, result.offer, speak = true, holdMs = HOLD_MS)
    }

    /** The floating button: rate whatever Lyft or Uber is showing right now, offer or reservation. */
    private fun manualCheck() {
        val found = try {
            readOffers(auto = false)
        } catch (e: Exception) {
            emptyMap()
        }
        for ((app, offer) in found) {
            val track = tracks[app] ?: continue
            present(track, offer, speak = true, holdMs = HOLD_MS)
        }
        if (found.isNotEmpty()) return
        if (!uberOnScreen || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            nothingToRate()
        } else if (pictureBusy) {
            say("Still reading the Uber screen. Tap again in a second.")
        } else {
            say("Reading the Uber screen\u2026")
            readUberFromPicture(manual = true)
        }
    }

    private fun say(message: String) {
        notice?.show(message)
    }

    private fun nothingToRate() {
        say("Nothing to rate on screen. Open the Lyft or Uber offer first.")
    }

    private fun present(track: Track, offer: ParsedOffer, speak: Boolean, holdMs: Long) {
        val settings = Hub.settings
        val rating = Rater.rate(offer, settings)
        layoutBoxes(about = track.app)
        track.box.show(offer, rating, settings)
        layoutBoxes(about = null)
        Hub.lastRead = "${offer.app}: ${rating.level.label}, ${Ui.money(rating.perKm)} per km"
        if (holdMs > 0) {
            track.holdUntil = SystemClock.uptimeMillis() + holdMs
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, holdMs)
        }
        val key = keyOf(offer)
        if (speak && Hub.extras.voiceOn && ttsReady && (holdMs > 0 || key != track.lastSpokenKey)) {
            val name = if (offer.app == SourceApp.UBER) "Uber" else "Lyft"
            tts?.speak("$name. ${Rater.spoken(rating)}", TextToSpeech.QUEUE_FLUSH, null, "offer")
        }
        track.lastSpokenKey = key
    }

    /**
     * Lyft's box is always on top; Uber's sits under it when both are showing.
     * @param about an app whose box is about to appear, counted as if already visible.
     */
    private fun layoutBoxes(about: SourceApp?) {
        val lyft = tracks[SourceApp.LYFT] ?: return
        val uber = tracks[SourceApp.UBER] ?: return
        val lyftShowing = lyft.box.visible || about == SourceApp.LYFT
        lyft.box.setSlot(0)
        uber.box.setSlot(if (lyftShowing) 1 else 0)
    }

    private fun keyOf(offer: ParsedOffer) = "${offer.app}|${offer.pay}|${offer.totalKm}|${offer.totalMin}"

    private fun scanNow() {
        val now = SystemClock.uptimeMillis()
        if (tracks.isEmpty()) return
        val found = try {
            readOffers(auto = true)
        } catch (e: Exception) {
            emptyMap()
        }

        for (track in tracks.values) {
            var offer = found[track.app]
            // A real offer is gone within seconds. If the very same one is
            // still being read long after, it is a leftover and is ignored
            // until something new arrives.
            if (offer != null) {
                val key = keyOf(offer)
                if (key != track.autoKey) {
                    track.autoKey = key
                    track.autoKeySince = now
                } else if (now - track.autoKeySince > STALE_MS) {
                    offer = null
                }
            }
            if (offer != null) {
                track.lastSeenAt = now
                track.holdUntil = 0L
                present(track, offer, speak = true, holdMs = 0)
            }
        }

        // Uber gave no offer through its text: try the snapshot, but only while Uber is really in use.
        val uberActive = now - lastUberEventAt < UBER_ACTIVE_MS || tracks[SourceApp.UBER]?.box?.visible == true
        if (!found.containsKey(SourceApp.UBER) && uberOnScreen && uberActive &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !pictureBusy &&
            now - lastPictureAt >= PICTURE_INTERVAL_MS
        ) {
            readUberFromPicture(manual = false)
        }

        var keepScanning = uberOnScreen && uberActive
        for (track in tracks.values) {
            if (!track.box.visible) {
                track.lastSpokenKey = null
                continue
            }
            if (now < track.holdUntil) {
                keepScanning = true
                continue
            }
            if (now - track.lastSeenAt >= track.hideAfterMs) {
                track.box.hide()
                track.lastSpokenKey = null
            } else {
                keepScanning = true
            }
        }
        layoutBoxes(about = null)
        if (keepScanning) {
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, RESCAN_MS)
        }
    }

    /**
     * Reads the text Lyft and Uber hand over, window by window.
     * @param auto true for the automatic check, which only accepts a screen
     * that has an offer button and the pay right before the trip details.
     */
    private fun readOffers(auto: Boolean): Map<SourceApp, ParsedOffer> {
        val roots = ArrayList<AccessibilityNodeInfo>()
        val rects = ArrayList<Pair<Rect, String>>()
        try {
            for (w in windows) {
                val root = w.root
                val bounds = Rect()
                w.getBoundsInScreen(bounds)
                rects.add(bounds to (root?.packageName?.toString() ?: ""))
                if (root != null) roots.add(root)
            }
        } catch (e: Exception) {
            // Some phones refuse the window list now and then; fall back below.
        }
        if (roots.isEmpty()) rootInActiveWindow?.let { roots.add(it) }
        windowRects = rects
        uberOnScreen = roots.any { appFor(it.packageName?.toString() ?: "") == SourceApp.UBER }

        val found = LinkedHashMap<SourceApp, ParsedOffer>()
        val counted = HashSet<String>()
        for (root in roots) {
            val app = appFor(root.packageName?.toString() ?: "")
            if (app == SourceApp.UNKNOWN || found.containsKey(app)) continue
            val sb = StringBuilder()
            collect(root, sb, 0, visibleOnly = true)
            var usedAll = false
            if (sb.isBlank()) {
                // Lyft's screen reports itself as "not visible" even while it is
                // on screen, so the visible-only read comes back empty. Read it
                // all then; the button and pay checks below still keep the map
                // and other pages from being rated.
                sb.setLength(0)
                collect(root, sb, 0, visibleOnly = false)
                usedAll = sb.isNotBlank()
            }
            val text = sb.toString()
            // A small floating window from the same app must not wipe out the count of its main screen.
            val key = app.name
            if (key !in counted || text.length > (Hub.lastScanChars[key] ?: 0)) {
                Hub.lastScanChars[key] = text.length
                Hub.lastScanChars["$key hidden"] = if (usedAll) 1 else 0
            }
            counted.add(key)
            if (text.contains('$') && text.contains("km", ignoreCase = true)) {
                Hub.lastMoneyScreen[app.name] = text
            }
            if (auto && !OfferParser.looksLikeOffer(text)) continue
            when (val result = OfferParser.parse(text, app, strict = auto)) {
                is ParseResult.Ok -> {
                    Hub.lastRatedText = "${app.name}\n---\n$text"
                    found[app] = result.offer
                }
                is ParseResult.Unreadable -> Hub.noteUnreadable(app.name, result.reason, text)
            }
        }
        return found
    }

    /** With visibleOnly, hidden parts of the screen are skipped. */
    private fun collect(node: AccessibilityNodeInfo?, out: StringBuilder, depth: Int, visibleOnly: Boolean) {
        if (node == null || depth > MAX_DEPTH || out.length > MAX_CHARS) return
        if (visibleOnly && !node.isVisibleToUser) return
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
            collect(child, out, depth + 1, visibleOnly)
        }
    }

    // ---- reading Uber from a snapshot of the screen ----

    private fun readUberFromPicture(manual: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        pictureBusy = true
        lastPictureAt = SystemClock.uptimeMillis()
        val rects = windowRects
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val buffer = result.hardwareBuffer
                        val bitmap = try {
                            Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                        } catch (e: Exception) {
                            null
                        } finally {
                            buffer.close()
                        }
                        if (bitmap == null) {
                            pictureBusy = false
                            if (manual) say("Could not read the Uber screen. Try again.")
                            return
                        }
                        val reader = recognizer
                            ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { recognizer = it }
                        reader.process(InputImage.fromBitmap(bitmap, 0))
                            .addOnSuccessListener { text ->
                                pictureBusy = false
                                onUberPicture(text, rects, manual)
                            }
                            .addOnFailureListener {
                                pictureBusy = false
                                if (manual) say("Could not read the Uber screen. Try again.")
                            }
                    }

                    override fun onFailure(errorCode: Int) {
                        pictureBusy = false
                        Hub.lastScanChars["UBER (picture)"] = -errorCode
                        if (manual) say("Android did not allow a snapshot (code $errorCode). Try again.")
                    }
                },
            )
        } catch (e: Exception) {
            pictureBusy = false
            if (manual) say("Could not read the Uber screen. Try again.")
        }
    }

    private fun onUberPicture(text: Text, rects: List<Pair<Rect, String>>, manual: Boolean) {
        val track = tracks[SourceApp.UBER] ?: return
        val lines = ArrayList<Pair<Rect, String>>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox ?: continue
                if (inUberWindow(box, rects)) lines.add(box to line.text)
            }
        }
        lines.sortWith(compareBy({ it.first.top }, { it.first.left }))
        // The picture reader can swap look-alike characters ("1.l km"); put them back.
        val joined = PictureText.clean(lines.joinToString("\n") { it.second })
        Hub.lastScanChars["UBER (picture)"] = joined.length
        if (joined.contains('$') && joined.contains("km", ignoreCase = true)) {
            Hub.lastMoneyScreen["UBER"] = joined
        }

        // "Another driver matched to this request": the offer is gone, and the
        // notice often covers the pickup line, so nothing here should be rated.
        if (!manual && (!OfferParser.looksLikeOffer(joined) || PictureText.offerGone(joined))) {
            lastPictureKey = null
            return
        }
        // If a distance could not be read, part of the trip would be left out
        // and the offer would look much better than it is. Show nothing instead.
        if (!PictureText.legsComplete(joined)) {
            lastPictureKey = null
            Hub.noteUnreadable("UBER (picture)", "a distance could not be read", joined)
            if (manual) nothingToRate()
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, RESCAN_MS)
            return
        }
        when (val result = OfferParser.parse(joined, SourceApp.UBER, strict = !manual)) {
            is ParseResult.Ok -> {
                val key = keyOf(result.offer)
                // A picture can be misread, so the automatic check waits until
                // two snapshots in a row give the same numbers.
                // An Uber offer always has a pickup part and a trip part. If only
                // one was read, something covered the other: do not rate it.
                val o = result.offer
                if (o.totalMin == null || o.pay / o.totalKm > MAX_SANE_PER_KM) {
                    // Not an offer: for example the earnings total at the top of
                    // Uber's map next to a distance on the map ("$10.33" and "0.1 km").
                    lastPictureKey = null
                    Hub.noteUnreadable("UBER (picture)", "numbers on screen are not an offer", joined)
                    if (manual) nothingToRate()
                } else if (!manual && result.offer.pickupKm == null) {
                    lastPictureKey = null
                    Hub.noteUnreadable("UBER (picture)", "only one part of the trip was read", joined)
                } else if (manual || key == lastPictureKey) {
                    Hub.lastRatedText = "UBER (picture)\n---\n$joined"
                    track.lastSeenAt = SystemClock.uptimeMillis()
                    present(track, result.offer, speak = true, holdMs = if (manual) HOLD_MS else 0)
                }
                if (manual || result.offer.pickupKm != null) lastPictureKey = key
            }
            is ParseResult.Unreadable -> {
                lastPictureKey = null
                Hub.noteUnreadable("UBER (picture)", result.reason, joined)
                if (manual) nothingToRate()
            }
        }
        handler.removeCallbacks(scan)
        handler.postDelayed(scan, RESCAN_MS)
    }

    /**
     * True when the topmost known window under this piece of text is Uber's.
     * That leaves out this app's own boxes, a Lyft popup, and the status bar.
     */
    private fun inUberWindow(box: Rect, rects: List<Pair<Rect, String>>): Boolean {
        val x = box.centerX()
        val y = box.centerY()
        for ((bounds, pkg) in rects) {
            if (pkg.isEmpty()) continue
            if (bounds.contains(x, y)) return appFor(pkg) == SourceApp.UBER
        }
        return false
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
        private const val MAX_SANE_PER_KM = 40.0
        private const val SCAN_DELAY_MS = 200L
        private const val RESCAN_MS = 1000L
        private const val HOLD_MS = 8000L
        private const val STALE_MS = 45000L
        private const val UBER_ACTIVE_MS = 4000L
        private const val PICTURE_INTERVAL_MS = 1500L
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
