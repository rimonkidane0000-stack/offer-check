package app.offercheck

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import offercheck.core.SavedOffer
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
    private class Track(val app: SourceApp, val box: OverlayBox) {
        var lastSeenAt = 0L
        var autoKey: String? = null
        var autoKeySince = 0L

        // ---- the offer that is believed to be on screen now, and what was shown for it ----

        /** An offer from this app is on screen, as far as the last looks could tell. */
        var onScreen = false

        /** The last look that found it was the app's own text (true) or a snapshot (false). */
        var fromText = false

        /** The text first came back without the offer at this time; 0 while it is being found. */
        var missingSince = 0L

        /** Every read of the offer now on screen that has had its turn. None of them gets a box again. */
        val shownKeys = HashSet<String>()

        /** The read the box was last shown for, while that offer is still on screen. */
        var current: ParsedOffer? = null

        /** When the offer now on screen was first read. */
        var currentSince = 0L

        /** The box now up was put up for the offer that is on screen now. */
        var boxIsCurrent = false

        /** What the box now up put in the Offers list, so a corrected read can replace it. */
        var saved: SavedOffer? = null
    }

    /** Why a box is being put up. */
    private enum class Show { NEW_OFFER, CORRECTED, BY_HAND, SAMPLE }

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

    // The fast Uber loop: a snapshot every fraction of a second while Uber is in use.
    private val pictureTick = Runnable { pictureTickNow() }
    private var tickScheduled = false
    private var lastBand: IntArray? = null
    private var lastReadAt = 0L
    private var uberTextOfferAt = 0L
    private var uberMisses = 0
    private var quietLooks = 0
    private var burstUntil = 0L
    private var doubtfulReads = 0
    private var scanQueuedAt = 0L
    private var uberSeenAt = 0L
    private var idleLook = false

    /** Uber is on screen now, or was within the last half hour, so an Uber popup can turn up at any time. */
    private fun uberAround(now: Long) = uberOnScreen || (uberSeenAt > 0L && now - uberSeenAt < UBER_SEEN_MS)
    private val pictureIntervalMs: Long
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) FAST_PICTURE_MS else SLOW_PICTURE_MS

    override fun onServiceConnected() {
        super.onServiceConnected()
        Hub.settings = Prefs.settings(this)
        Hub.extras = Prefs.extras(this)
        val count = { tracks.values.count { it.box.visible } }
        tracks = mapOf(
            SourceApp.LYFT to Track(SourceApp.LYFT, OverlayBox(this, count)),
            SourceApp.UBER to Track(SourceApp.UBER, OverlayBox(this, count)),
        )
        // A box leaves by its own clock now; the other one then moves up into its place.
        tracks.values.forEach { it.box.onHidden = { layoutBoxes(about = null) } }
        HistoryStore.warmUp(this)
        bubble = Bubble(this) { manualCheck() }
        notice = Notice(this)
        Hub.service = this
        settingsChanged()
        warmUpReader()
        schedulePictureTick(SLEEP_POLL_MS)
    }

    /** Loads the picture reader now, so the first Uber offer is not slowed down by it. */
    private fun warmUpReader() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer = reader
            val blank = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            reader.process(InputImage.fromBitmap(blank, 0)).addOnCompleteListener { blank.recycle() }
        } catch (e: Exception) {
            // The reader is loaded on first use instead.
        }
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
        if (event == null) return
        // A window came or went. An Uber offer that pops up over another app
        // arrives this way, often without Uber's name on the event, so while
        // Uber is running the snapshot loop gets a short burst to catch it.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            refreshWindows()
            val t = SystemClock.uptimeMillis()
            if (uberAround(t)) {
                if (t >= burstUntil) Hub.logUber("a window changed: burst started (uber on screen $uberOnScreen)")
                burstUntil = t + BURST_MS
                schedulePictureTick(FIRST_PICTURE_DELAY_MS)
            }
            // A Lyft popup may also arrive without Lyft's name on the event.
            queueScan()
        }
        val pkg = event.packageName?.toString() ?: return
        val app = appFor(pkg)
        if (app == SourceApp.UNKNOWN) return
        if (app == SourceApp.UBER) {
            lastUberEventAt = SystemClock.uptimeMillis()
            uberSeenAt = lastUberEventAt
            schedulePictureTick(FIRST_PICTURE_DELAY_MS)
        }
        queueScan()
    }

    /**
     * Asks for a look at the screen shortly. Each new event pushes the look
     * back a little so the screen can settle, but only up to a point: an app
     * that keeps sending events without a pause must not put it off for ever.
     */
    private fun queueScan() {
        val now = SystemClock.uptimeMillis()
        if (scanQueuedAt != 0L && now - scanQueuedAt >= MAX_SCAN_WAIT_MS) return
        if (scanQueuedAt == 0L) scanQueuedAt = now
        handler.removeCallbacks(scan)
        handler.postDelayed(scan, SCAN_DELAY_MS)
    }

    override fun onInterrupt() {
        tracks.values.forEach { it.box.hide() }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        tickScheduled = false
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
        showBox(track, result.offer, Show.SAMPLE)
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
            showBox(track, offer, Show.BY_HAND)
        }
        if (found.isNotEmpty()) return
        if (!uberOnScreen || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            nothingToRate()
        } else if (pictureBusy) {
            say("Still reading the Uber screen. Tap again in a second.")
        } else {
            // The "reading" message is put up only after the snapshot is taken,
            // so it cannot cover part of the offer in the picture.
            // Android refuses two snapshots too close together, and the automatic
            // loop may have just taken one, so wait out the gap first.
            val wait = pictureIntervalMs - (SystemClock.uptimeMillis() - lastPictureAt)
            if (wait > 0) {
                pictureBusy = true
                handler.postDelayed({ readUberFromPicture(manual = true) }, wait + 20)
            } else {
                readUberFromPicture(manual = true)
            }
        }
    }

    private fun say(message: String, forMs: Long = 3000) {
        notice?.show(message, forMs)
    }

    private fun nothingToRate() {
        say("Nothing to rate on screen. Open the Lyft or Uber offer first.")
    }

    /**
     * Puts up the box for an offer, or swaps what it says.
     *
     * The box stays for the number of seconds the driver chose, counted from
     * this moment, and then leaves by itself whether or not the offer is still
     * on screen ([OverlayBox] keeps that clock). Only a corrected read does not
     * start the time again.
     */
    private fun showBox(track: Track, offer: ParsedOffer, why: Show) {
        val settings = Hub.settings
        val rating = Rater.rate(offer, settings)
        layoutBoxes(about = track.app)
        if (why == Show.CORRECTED) {
            track.box.update(offer, rating, settings)
        } else {
            track.box.show(offer, rating, settings, Hub.extras.boxSeconds * 1000L)
            track.boxIsCurrent = why == Show.NEW_OFFER
        }
        layoutBoxes(about = null)
        Hub.lastRead = "${offer.app}: ${rating.level.label}, ${Ui.money(rating.perKm)} per km"

        if (Hub.extras.voiceOn && ttsReady) {
            val name = if (offer.app == SourceApp.UBER) "Uber" else "Lyft"
            try {
                tts?.speak("$name. ${Rater.spoken(rating)}", TextToSpeech.QUEUE_FLUSH, null, "offer")
            } catch (e: Exception) {
                // The box is what matters; the voice is extra.
            }
        }

        // The Offers list. The sample is not an offer, so it is left out. Saving
        // happens on a background thread and can never hold up or stop this service.
        if (why == Show.SAMPLE) {
            track.saved = null
            return
        }
        try {
            val earlier = if (why == Show.CORRECTED) track.saved else null
            val entry = SavedOffer.of(offer, rating, earlier?.atMs ?: System.currentTimeMillis())
            HistoryStore.record(this, entry, replacing = earlier)
            track.saved = entry
        } catch (e: Exception) {
            // An offer that could not be saved is simply missing from the list.
        }
    }

    /**
     * An offer was read from the screen by the automatic check. This decides
     * whether it gets a box.
     *
     * An offer gets its box once. The same offer is read again and again while
     * it stays on screen; those repeat reads never bring the box back after its
     * time is up. The box comes again only for a different offer, or for the
     * same one after it has been away ([offerLeft]), which is how a re-sent
     * offer looks.
     */
    private fun offerSeen(track: Track, offer: ParsedOffer, now: Long, fromText: Boolean) {
        // Snapshots stopped for a long while (screen off, Android refusing them):
        // nobody watched the old offer leave, so do not hold a new one to be the old one.
        if (track.onScreen && !track.fromText && !fromText && now - track.lastSeenAt > PICTURE_GAP_MS) {
            offerLeft(track)
        }
        // The text lost the offer for a good while and has it again: it was away, so this is a fresh one.
        if (track.onScreen && fromText && track.missingSince != 0L && now - track.missingSince >= GONE_MS) {
            offerLeft(track)
        }
        track.onScreen = true
        track.fromText = fromText
        track.missingSince = 0L
        track.lastSeenAt = now

        val key = keyOf(offer)
        if (!track.shownKeys.add(key)) return // this read has already had its turn

        val before = track.current
        if (before != null && sameOfferReadAgain(before, offer, now - track.currentSince)) {
            // The same offer, read a little differently: the picture reader can
            // get a digit wrong on the first look. Put the box right while it is
            // still up, without starting its time again. Once the box has gone,
            // it stays gone.
            if (track.box.visible && track.boxIsCurrent) {
                track.current = offer
                showBox(track, offer, Show.CORRECTED)
            }
            return
        }
        track.current = offer
        track.currentSince = now
        showBox(track, offer, Show.NEW_OFFER)
    }

    /**
     * Is this a second read of the offer already on screen, rather than a new
     * offer? Yes when at least two of pay, distance and minutes agree: one
     * wrong digit from the picture reader changes only one of them. In the
     * first seconds the same pay alone is enough, because an offer that is
     * still sliding in can be read with part of the trip missing.
     */
    private fun sameOfferReadAgain(a: ParsedOffer, b: ParsedOffer, sinceFirstReadMs: Long): Boolean {
        var same = 0
        if (a.pay == b.pay) same++
        if (a.totalKm == b.totalKm) same++
        if (a.totalMin == b.totalMin) same++
        return same >= 2 || (a.pay == b.pay && sinceFirstReadMs <= SETTLING_MS)
    }

    /**
     * The offer is no longer on screen. Its box stays up until its time is
     * over, but from now on the same offer counts as a new one again.
     */
    private fun offerLeft(track: Track) {
        track.onScreen = false
        track.missingSince = 0L
        track.shownKeys.clear()
        track.current = null
        track.boxIsCurrent = false
    }

    /**
     * The text of the app came back with no offer in it. One such look is not
     * enough (a screen can read as empty for an instant while it redraws), so
     * the offer counts as gone only after [GONE_MS] of looks without it.
     * @return true while it is still being made sure of, so the caller looks again soon.
     */
    private fun textWithoutOffer(track: Track, now: Long): Boolean {
        if (!track.onScreen || !track.fromText) return false
        if (track.missingSince == 0L) track.missingSince = now
        if (now - track.missingSince >= GONE_MS) {
            offerLeft(track)
            return false
        }
        return true
    }

    /** An Uber offer was read within the last moments, so it is taken to be on screen still. */
    private fun uberWatched(now: Long): Boolean {
        val track = tracks[SourceApp.UBER] ?: return false
        return track.onScreen && now - track.lastSeenAt < WATCH_MS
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
        scanQueuedAt = 0L
        val now = SystemClock.uptimeMillis()
        if (tracks.isEmpty()) return
        val found = try {
            readOffers(auto = true)
        } catch (e: Exception) {
            emptyMap()
        }

        var lookAgainSoon = false
        var keepScanning = false
        for (track in tracks.values) {
            var offer = found[track.app]
            // A real offer is gone within seconds. If the very same one is
            // still being read long after, it is a leftover and is ignored
            // until something new arrives.
            if (offer == null) {
                // The offer went away, so the same offer coming back later
                // (Lyft re-sends them) is a fresh one, not a leftover.
                track.autoKey = null
                if (textWithoutOffer(track, now)) lookAgainSoon = true
            }
            if (offer != null) {
                val key = keyOf(offer)
                if (key != track.autoKey) {
                    track.autoKey = key
                    track.autoKeySince = now
                } else if (now - track.autoKeySince > STALE_MS) {
                    offer = null
                }
            }
            if (offer != null) offerSeen(track, offer, now, fromText = true)
            // Keep looking once a second while an offer is on screen, so its
            // leaving is noticed even if Android sends no event for it.
            if (track.onScreen && now - track.lastSeenAt < WATCH_MS) keepScanning = true
        }

        // Uber's text gave an offer: the snapshot loop is not needed for it.
        if (found.containsKey(SourceApp.UBER)) uberTextOfferAt = now

        layoutBoxes(about = null)
        if (lookAgainSoon || keepScanning) {
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, if (lookAgainSoon) CONFIRM_GONE_MS else RESCAN_MS)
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
                    if (app == SourceApp.UBER && result.offer.pickupKm == null) {
                        // An Uber offer always has a pickup part and a trip part.
                        // Uber's own text sometimes hands over only one of them,
                        // which made a $9.87 ride look like $19.74 a km. Such a
                        // read is not used; the snapshot reads the whole offer.
                        Hub.noteUnreadable(app.name, "only one part of the trip was in Uber's text", text)
                        Hub.logUber("text read refused: only one part of the trip")
                    } else {
                        Hub.lastRatedText = "${app.name}\n---\n$text"
                        found[app] = result.offer
                    }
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

    private fun schedulePictureTick(delayMs: Long) {
        if (tickScheduled) return
        tickScheduled = true
        handler.postDelayed(pictureTick, delayMs)
    }

    /**
     * The fast loop. While Uber is in use it takes a snapshot several times a
     * second, so an offer is rated within a moment of appearing instead of
     * waiting for the slower once-a-second look.
     */
    private fun pictureTickNow() {
        tickScheduled = false
        if (tracks.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val now = SystemClock.uptimeMillis()
        // This used to be "the Uber box is showing". The box now leaves by its own
        // clock, so the question is asked directly: is an Uber offer on screen?
        val boxShowing = uberWatched(now)
        // A snapshot whose answer never came back must not block the loop for good.
        if (pictureBusy && now - lastPictureAt > BUSY_LIMIT_MS) pictureBusy = false
        val active = now - lastUberEventAt < UBER_ACTIVE_MS || boxShowing || now < burstUntil
        if (!active) {
            // Nothing is telling the app that Uber is doing anything. A popup can
            // still arrive without Android announcing it, so while Uber is around
            // and the screen is on, take one cheap look every so often anyway.
            refreshWindows()
            val screenOn = try {
                (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
            } catch (e: Exception) {
                true
            }
            if (uberAround(now) && screenOn) {
                if (!pictureBusy && now - lastPictureAt >= IDLE_POLL_MS) {
                    idleLook = true
                    readUberFromPicture(manual = false)
                }
                schedulePictureTick(IDLE_POLL_MS)
            } else {
                schedulePictureTick(SLEEP_POLL_MS)
            }
            return
        }
        if (!pictureBusy && now - lastPictureAt >= pictureIntervalMs && now - uberTextOfferAt > 2000L) {
            refreshWindows()
            if (uberAround(now)) {
                idleLook = false
                readUberFromPicture(manual = false)
            }
        }
        // Nothing has changed for a while and no box is up: look a little less
        // often to save battery. The moment something changes it speeds up again.
        val relaxed = quietLooks >= 3 && !boxShowing
        schedulePictureTick(if (relaxed) maxOf(pictureIntervalMs, QUIET_PICTURE_MS) else pictureIntervalMs)
    }

    /** Notes which app owns which part of the screen, without reading any text. */
    private fun refreshWindows() {
        val rects = ArrayList<Pair<Rect, String>>()
        var uber = false
        try {
            for (w in windows) {
                val root = w.root
                val bounds = Rect()
                w.getBoundsInScreen(bounds)
                val pkg = root?.packageName?.toString() ?: ""
                rects.add(bounds to pkg)
                if (appFor(pkg) == SourceApp.UBER) uber = true
            }
        } catch (e: Exception) {
            return
        }
        if (rects.isEmpty()) return
        windowRects = rects
        uberOnScreen = uber
        if (uber) uberSeenAt = SystemClock.uptimeMillis()
    }

    /**
     * A rough fingerprint of the strip of screen where Uber's Accept button
     * appears. If it has not changed since the last look and no Uber box is
     * showing, nothing new has come up, and the slower text reading is skipped.
     */
    private fun bandOf(bitmap: Bitmap): IntArray {
        val out = IntArray(BAND_COLS * BAND_ROWS)
        val w = bitmap.width
        val h = bitmap.height
        var n = 0
        for (r in 0 until BAND_ROWS) {
            val y = (h * (0.80f + 0.14f * r / (BAND_ROWS - 1))).toInt().coerceIn(0, h - 1)
            for (c in 0 until BAND_COLS) {
                val x = (w * (0.06f + 0.88f * c / (BAND_COLS - 1))).toInt().coerceIn(0, w - 1)
                val px = bitmap.getPixel(x, y)
                out[n++] = ((px shr 21) and 7 shl 6) or ((px shr 13) and 7 shl 3) or ((px shr 5) and 7)
            }
        }
        return out
    }

    private fun bandChanged(a: IntArray?, b: IntArray): Boolean {
        if (a == null || a.size != b.size) return true
        var differ = 0
        for (i in b.indices) if (a[i] != b[i]) differ++
        return differ * 16 >= b.size
    }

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
                        if (manual) say("Reading the Uber screen\u2026", 1200)
                        if (!manual) {
                            val now = SystemClock.uptimeMillis()
                            val band = try {
                                bandOf(bitmap)
                            } catch (e: Exception) {
                                null
                            }
                            val boxShowing = uberWatched(now)
                            val same = band != null && !bandChanged(lastBand, band)
                            // An idle look reads the text only when the screen has changed
                            // (or every few seconds as a safety net), to go easy on the battery.
                            val forcedMs = if (idleLook) IDLE_FORCED_READ_MS else FORCED_READ_MS
                            if (same && !boxShowing && now - lastReadAt < forcedMs) {
                                bitmap.recycle()
                                pictureBusy = false
                                quietLooks++
                                if (quietLooks == 1) Hub.logUber("screen unchanged, not read")
                                return
                            }
                            quietLooks = 0
                            lastBand = band
                            lastReadAt = now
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
                            .addOnCompleteListener { bitmap.recycle() }
                    }

                    override fun onFailure(errorCode: Int) {
                        pictureBusy = false
                        Hub.lastScanChars["UBER (picture)"] = -errorCode
                        Hub.logUber("snapshot refused by Android, code $errorCode")
                        if (manual) say("Android did not allow a snapshot (code $errorCode). Try again.")
                    }
                },
            )
        } catch (e: Exception) {
            pictureBusy = false
            if (manual) say("Could not read the Uber screen. Try again.")
        }
    }

    /**
     * The snapshot showed no Uber offer. After at least two in a row, and
     * [GONE_MS] since it was last read, the offer counts as gone. The box is not
     * touched: it stays until its own time is over.
     */
    private fun uberMiss(track: Track) {
        uberMisses++
        if (uberMisses < 2 || !track.onScreen || track.fromText) return
        if (SystemClock.uptimeMillis() - track.lastSeenAt >= GONE_MS) offerLeft(track)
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
        var joined = PictureText.clean(lines.joinToString("\n") { it.second })
        var from = "uber window"
        if (!uberOfferish(joined)) {
            // Android does not always say that a popup belongs to Uber. So also
            // look at everything on screen except this app's own boxes and Lyft,
            // and take it only if it is written the way Uber writes an offer.
            val all = ArrayList<Pair<Rect, String>>()
            for (block in text.textBlocks) {
                for (line in block.lines) {
                    val box = line.boundingBox ?: continue
                    val owner = ownerOf(box, rects)
                    // Only this app's own boxes are left out. A popup Android does
                    // not name can sit over any app, Lyft included; uberBlock()
                    // below keeps just the lines around Uber's own trip format.
                    if (owner == packageName) continue
                    all.add(box to line.text)
                }
            }
            all.sortWith(compareBy({ it.first.top }, { it.first.left }))
            val whole = PictureText.clean(all.joinToString("\n") { it.second })
            if (PictureText.looksLikeUber(whole)) {
                joined = PictureText.uberBlock(whole)
                from = "whole screen"
            }
            Hub.logUber(
                "read: ${lines.size} lines in Uber windows, ${all.size} on screen, " +
                    "uber style ${PictureText.looksLikeUber(whole)}, button ${OfferParser.looksLikeOffer(whole)}",
            )
        }
        Hub.lastScanChars["UBER (picture)"] = joined.length
        if (joined.contains('$') && joined.contains("km", ignoreCase = true)) {
            Hub.lastMoneyScreen["UBER"] = joined
        }

        // A price and a distance are on screen: an offer may still be sliding in,
        // so the next snapshot is read in full even if the screen looks the same.
        if (!manual && joined.contains('$') && joined.contains("km", ignoreCase = true)) lastBand = null

        // "Another driver matched to this request": the offer is gone, and the
        // notice often covers the pickup line, so nothing here should be rated.
        if (!manual && (!uberOfferish(joined) || PictureText.offerGone(joined))) {
            uberMiss(track)
            return
        }
        Hub.logUber("offer text found ($from)")
        joined = PictureText.fixStopLine(PictureText.fixUberDistances(joined))
        // One offer has two trip lines. More means two cards were on screen at
        // once (Trip Radar, while one slides away): adding them up is wrong.
        if (PictureText.uberLegCount(joined) > 2) {
            Hub.noteUnreadable("UBER (picture)", "more than one offer was on screen", joined)
            Hub.logUber("refused: more than one offer on screen")
            if (manual) say("Two Uber offers are on screen. Try again in a moment.") else uberMiss(track)
            return
        }
        // If a distance could not be read, part of the trip would be left out
        // and the offer would look much better than it is. Show nothing instead.
        if (!PictureText.legsComplete(joined)) {
            Hub.noteUnreadable("UBER (picture)", "a distance could not be read", joined)
            Hub.logUber("refused: a distance could not be read")
            if (manual) nothingToRate() else uberMiss(track)
            return
        }
        when (val result = OfferParser.parse(joined, SourceApp.UBER, strict = !manual)) {
            is ParseResult.Ok -> {
                val o = result.offer
                if (o.totalMin == null || o.pay / o.totalKm > MAX_SANE_PER_KM) {
                    // Not an offer: for example the earnings total at the top of
                    // Uber's map next to a distance on the map ("$10.33" and "0.1 km").
                    Hub.noteUnreadable("UBER (picture)", "numbers on screen are not an offer", joined)
                    if (manual) nothingToRate() else uberMiss(track)
                } else if (o.pickupKm == null) {
                    // An Uber offer always has a pickup part and a trip part. If only
                    // one was read, something covered the other: do not rate it, not
                    // even when the driver asked with the button, because half an
                    // offer gives a rating that is far too good.
                    Hub.noteUnreadable("UBER (picture)", "only one part of the trip was read", joined)
                    Hub.logUber("refused: only one part of the trip was read")
                    if (manual) say("Only part of the Uber offer could be read. Try again.") else uberMiss(track)
                } else if (!manual && PictureText.speedLooksWrong(o) && uberWatched(SystemClock.uptimeMillis())) {
                    // The minutes in this read cannot be right for the distance (a
                    // dropped digit), and a good read of this offer is already
                    // showing. Leave that one alone.
                    Hub.logUber("ignored: minutes look wrong for the distance")
                } else if (!manual && PictureText.speedLooksWrong(o) && ++doubtfulReads < 3) {
                    // Same doubt, nothing shown yet: give the next snapshots a
                    // chance to read the minutes properly before showing anything.
                    Hub.logUber("waiting: minutes look wrong for the distance")
                    lastBand = null
                } else {
                    // Shown from the first good read, so the box is up as fast as
                    // possible. Every later snapshot re-checks it and corrects it.
                    // If the minutes still cannot be right, they are left out and
                    // the offer is rated on pay per km alone, with a note saying so.
                    val doubtful = PictureText.speedLooksWrong(o)
                    val shown = if (doubtful) o.copy(totalMin = null, pickupMin = null) else o
                    doubtfulReads = 0
                    uberMisses = 0
                    Hub.logUber("box shown: ${shown.pay} for ${shown.totalMin} min, ${shown.totalKm} km" + if (doubtful) " (minutes left out)" else "")
                    lastPictureKey = keyOf(shown)
                    Hub.lastRatedText = "UBER (picture)\n---\n$joined"
                    if (manual) {
                        showBox(track, shown, Show.BY_HAND)
                    } else {
                        offerSeen(track, shown, SystemClock.uptimeMillis(), fromText = false)
                    }
                    handler.removeCallbacks(scan)
                    handler.postDelayed(scan, RESCAN_MS)
                }
            }
            is ParseResult.Unreadable -> {
                Hub.noteUnreadable("UBER (picture)", result.reason, joined)
                Hub.logUber("refused: ${result.reason}")
                if (manual) nothingToRate() else uberMiss(track)
            }
        }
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

    /**
     * An Uber offer in a snapshot: it has an offer button, or it is written the
     * way only Uber writes a trip. The second test matters because the countdown
     * bar slides across the word on the button and can make it unreadable.
     */
    private fun uberOfferish(text: String) = OfferParser.looksLikeOffer(text) || PictureText.looksLikeUber(text)

    /** The app whose window is on top at this piece of text, or "" when Android does not say. */
    private fun ownerOf(box: Rect, rects: List<Pair<Rect, String>>): String {
        val x = box.centerX()
        val y = box.centerY()
        for ((bounds, pkg) in rects) {
            if (pkg.isEmpty()) continue
            if (bounds.contains(x, y)) return pkg
        }
        return ""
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
        private const val MAX_SCAN_WAIT_MS = 500L
        private const val SCAN_DELAY_MS = 200L
        private const val RESCAN_MS = 1000L
        private const val STALE_MS = 45000L

        // An offer has to be missing this long before it counts as gone. Shorter,
        // and one bad look would bring the box back for an offer that never left.
        private const val GONE_MS = 1200L
        private const val CONFIRM_GONE_MS = 400L // how soon to look again while making sure
        private const val SETTLING_MS = 3000L // an offer can still be sliding in for this long after its first read
        private const val WATCH_MS = 2500L // an offer read this recently is taken to be on screen
        private const val PICTURE_GAP_MS = 10000L // no snapshot read for this long: the old offer is forgotten
        private const val UBER_ACTIVE_MS = 10000L
        private const val FAST_PICTURE_MS = 380L // Android allows three snapshots a second from version 12
        private const val SLOW_PICTURE_MS = 1100L // Android 11 allows one a second
        private const val FIRST_PICTURE_DELAY_MS = 60L
        private const val QUIET_PICTURE_MS = 700L
        private const val BURST_MS = 3000L
        private const val UBER_SEEN_MS = 30L * 60L * 1000L
        private const val FORCED_READ_MS = 1500L
        private const val IDLE_POLL_MS = 1200L
        private const val IDLE_FORCED_READ_MS = 6000L
        private const val SLEEP_POLL_MS = 5000L
        private const val BUSY_LIMIT_MS = 4000L
        private const val BAND_COLS = 16
        private const val BAND_ROWS = 6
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
