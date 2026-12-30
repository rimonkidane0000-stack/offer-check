package app.offercheck.practice

import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.FrameLayout

/**
 * A frame that decides by itself what a screen reader (such as Offer Check)
 * is told about everything inside it. The views inside are drawn as usual but
 * are never handed over; instead the reader gets exactly the list [handed],
 * one entry per line, in that order.
 *
 * Why this is needed, and why ordinary views cannot do it:
 *  - Android sorts ordinary views by where they are on screen before handing
 *    them over. The real Lyft app hands its trip lines over BEFORE the pay,
 *    although the pay is drawn on top, so ordinary views can never copy it.
 *  - Offer Check asks Android for "not important" views too, so marking the
 *    Uber card as hidden would not hide it. With an empty list here, nothing
 *    at all is handed over, like the real Uber app.
 *
 * @param chatty true (Lyft): tells the reader once a second that the screen
 * changed, as an app with a running countdown does. false (Uber): stays
 * silent, so only the window appearing can be noticed.
 */
class HandedFrame(
    ctx: Context,
    private val handed: List<String>,
    private val chatty: Boolean,
) : FrameLayout(ctx) {

    private val handler = Handler(Looper.getMainLooper())
    private val announce = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            try {
                sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            } catch (e: Exception) {
                // Never let a notice to the screen reader take the practice offer down.
            }
            handler.postDelayed(this, ANNOUNCE_MS)
        }
    }

    private val provider = object : AccessibilityNodeProvider() {
        @Suppress("DEPRECATION")
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            val host = this@HandedFrame
            if (virtualViewId == HOST_VIEW_ID) {
                val info = AccessibilityNodeInfo.obtain(host)
                host.onInitializeAccessibilityNodeInfo(info)
                for (i in handed.indices) info.addChild(host, i)
                return info
            }
            if (virtualViewId !in handed.indices) return null
            val info = AccessibilityNodeInfo.obtain(host, virtualViewId)
            info.setParent(host)
            info.packageName = context.packageName
            info.className = "android.widget.TextView"
            info.text = handed[virtualViewId]
            info.isEnabled = true
            info.isVisibleToUser = LINES_REPORT_VISIBLE
            // Each line gets its own thin slice of the frame, top to bottom in handed order.
            val at = IntArray(2)
            host.getLocationOnScreen(at)
            val h = host.height.coerceAtLeast(handed.size)
            val top = h * virtualViewId / handed.size
            val bottom = (h * (virtualViewId + 1) / handed.size).coerceAtLeast(top + 1)
            info.setBoundsInParent(Rect(0, top, host.width, bottom))
            info.setBoundsInScreen(Rect(at[0], at[1] + top, at[0] + host.width, at[1] + bottom))
            return info
        }
    }

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = provider

    // The views inside are not known to the reader, so their own notices are dropped.
    override fun requestSendAccessibilityEvent(child: View, event: AccessibilityEvent): Boolean = false

    override fun notifySubtreeAccessibilityStateChanged(child: View, source: View, changeType: Int) {
        // Dropped for the same reason.
    }

    override fun sendAccessibilityEventUnchecked(event: AccessibilityEvent) {
        if (chatty) super.sendAccessibilityEventUnchecked(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (chatty && handed.isNotEmpty()) handler.postDelayed(announce, FIRST_ANNOUNCE_MS)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(announce)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val FIRST_ANNOUNCE_MS = 100L
        const val ANNOUNCE_MS = 1000L

        // The real Lyft screen reports its lines as "not visible". Left at true on
        // purpose (plain behaviour); set to false to copy the real app exactly.
        const val LINES_REPORT_VISIBLE = true
    }
}
