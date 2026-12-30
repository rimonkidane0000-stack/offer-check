package app.offercheck.practice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast

/**
 * Shows a practice offer as a popup over whatever app is in front.
 *
 * It runs as a foreground service (the kind with a notification) from the
 * moment the driver taps a button, because he then switches to another app
 * and this one has to stay awake for up to 10 seconds of waiting plus 15
 * seconds of showing. Android does not put a foreground service to sleep.
 *
 * It is open to the other practice app, so "Both at once" can ask this app to
 * show its popup at the same moment.
 */
class PopupService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var show: OfferShow? = null
    private var offerView: View? = null
    private var bubble: View? = null
    private var pending: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        running = this
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always first: Android closes an app that was started this way and
        // does not put its notification up within a few seconds.
        goForeground()
        if (intent?.action == ACTION_SHOW) onShowRequest(intent) else stopIfIdle()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        pending = null
        removeOffer()
        removeBubble()
        if (running === this) running = null
        super.onDestroy()
    }

    /** "Stop / clear": takes everything off the screen and ends the service. */
    fun clearAll() {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        removeOffer()
        removeBubble()
        endService()
    }

    private fun onShowRequest(intent: Intent) {
        val uber = Brand.isUber(this)
        if (!Settings.canDrawOverlays(this)) {
            val name = Brand.name(this)
            say("$name is not allowed to show over other apps yet. Open $name and allow it.")
            stopIfIdle()
            return
        }
        val list = Scenarios.all(uber)
        val scenario = list.getOrNull(intent.getIntExtra(EXTRA_SCENARIO, 0))?.takeIf { it.kind == Kind.OFFER } ?: list[0]
        // When the other practice app asks, the colour and popup type come from this app's own choices.
        val light = if (intent.hasExtra(EXTRA_LIGHT)) intent.getBooleanExtra(EXTRA_LIGHT, false) else Store.light(this)
        val quiet = uber && (if (intent.hasExtra(EXTRA_QUIET)) intent.getBooleanExtra(EXTRA_QUIET, false) else Store.quiet(this))
        val top = intent.getBooleanExtra(EXTRA_TOP, false)

        val now = SystemClock.uptimeMillis()
        var at = intent.getLongExtra(EXTRA_SHOW_AT, now)
        // "Both at once": the Lyft popup goes up a blink earlier, so that if the
        // two cards overlap on a small screen the Uber one, which Offer Check
        // has to read from a picture, is the one on top.
        if (top) at -= HEAD_START_MS
        at = at.coerceIn(now, now + MAX_WAIT_MS)

        // Like the real Uber app when it is in the background while online.
        if (uber) showBubble()

        pending?.let { handler.removeCallbacks(it) }
        val r = Runnable {
            pending = null
            showOffer(scenario, light, quiet, top)
        }
        pending = r
        handler.postAtTime(r, at)
    }

    private fun showOffer(scenario: Scenario, light: Boolean, quiet: Boolean, top: Boolean) {
        removeOffer()
        val manager = wm
        if (manager == null) {
            stopIfIdle()
            return
        }
        val s = OfferShow(this, scenario, light) {
            removeOffer()
            stopIfIdle()
        }
        try {
            val view = s.build(inApp = false)
            // Not focusable and no wider than the card, so the app underneath
            // keeps the keyboard and every touch outside the card.
            var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            // A window that cannot be touched is left out of the list of windows
            // Android gives to a screen reader: no "a window changed" notice and
            // no owner for it. This is the hard case for Offer Check.
            if (quiet) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT,
            )
            p.gravity = (if (top) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
            p.title = "Practice offer"
            manager.addView(view, p)
            offerView = view
            show = s
            s.start()
        } catch (e: Exception) {
            s.stop()
            offerView = null
            show = null
            say("The popup could not be shown. Check that showing over other apps is allowed.")
            stopIfIdle()
        }
    }

    private fun removeOffer() {
        show?.stop()
        show = null
        val v = offerView ?: return
        offerView = null
        try {
            wm?.removeView(v)
        } catch (e: Exception) {
            // Already gone.
        }
    }

    /** The small round black "Uber" button the real app leaves on the left edge. Tapping it opens this app. */
    private fun showBubble() {
        if (bubble != null) return
        val manager = wm ?: return
        try {
            val size = Kit.dp(this, 56)
            val label = Kit.text(this, "Uber \u2192", 13f, Color.WHITE, bold = true)
            label.gravity = Gravity.CENTER
            val bg = GradientDrawable()
            bg.shape = GradientDrawable.OVAL
            bg.setColor(Color.BLACK)
            bg.setStroke(Kit.dp(this, 1), Color.parseColor("#8A8F99"))
            label.background = bg
            label.setOnClickListener { openHome() }
            // Nothing of it is handed to a screen reader, like the real one.
            val root = HandedFrame(this, emptyList(), chatty = false)
            root.addView(label, FrameLayout.LayoutParams(size, size))

            val p = WindowManager.LayoutParams(
                size,
                size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            )
            p.gravity = Gravity.TOP or Gravity.START
            p.x = 0
            // Above the offer card and below Offer Check's own boxes, so it covers neither.
            p.y = (resources.displayMetrics.heightPixels * 0.30f).toInt()
            p.title = "Practice Uber button"
            manager.addView(root, p)
            bubble = root
        } catch (e: Exception) {
            bubble = null
        }
    }

    private fun removeBubble() {
        val v = bubble ?: return
        bubble = null
        try {
            wm?.removeView(v)
        } catch (e: Exception) {
            // Already gone.
        }
    }

    private fun openHome() {
        try {
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // Android did not allow it; the driver can open the app from its icon.
        }
    }

    /** Ends the service once nothing is showing and nothing is waiting to show. */
    private fun stopIfIdle() {
        if (show == null && pending == null && bubble == null) endService()
    }

    private fun endService() {
        try {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
            // Was not in the foreground.
        }
        stopSelf()
    }

    private fun goForeground() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Practice offers", NotificationManager.IMPORTANCE_LOW),
            )
            val open = PendingIntent.getActivity(
                this,
                0,
                Intent(this, HomeActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("${Brand.name(this)} is running")
                .setContentText("Open it and tap Stop / clear to turn it off.")
                .setContentIntent(open)
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            // Without the notification the popup can still show while Android lets the app run.
        }
    }

    private fun say(message: String) {
        try {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            // A message is not worth a crash.
        }
    }

    companion object {
        const val ACTION_SHOW = "app.offercheck.practice.SHOW"
        const val EXTRA_SCENARIO = "scenario"

        /** When to put the popup up, on the SystemClock.uptimeMillis() clock, which both practice apps share. */
        const val EXTRA_SHOW_AT = "showAt"
        const val EXTRA_LIGHT = "light"
        const val EXTRA_QUIET = "quiet"

        /** Put the card at the top of the screen (the Lyft one in "Both at once", so the two do not cover each other). */
        const val EXTRA_TOP = "top"

        private const val CHANNEL = "practice"
        private const val NOTIFICATION_ID = 1
        private const val MAX_WAIT_MS = 60000L
        private const val HEAD_START_MS = 150L

        /** The running service, so the home screen can clear it without starting it again. */
        @Volatile
        var running: PopupService? = null
    }
}
