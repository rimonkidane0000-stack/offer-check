package app.offercheck.practice

import android.app.Activity
import android.os.Bundle

/**
 * "In this app": a full page with one practice offer at the bottom, or one of
 * the pages that has no offer. It closes itself when the offer ends.
 */
class OfferActivity : Activity() {

    private var show: OfferShow? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scenario = Scenarios.all(Brand.isUber(this)).getOrNull(intent.getIntExtra(EXTRA_SCENARIO, 0))
        if (scenario == null) {
            finish()
            return
        }
        val light = intent.getBooleanExtra(EXTRA_LIGHT, false)
        val view = if (scenario.kind == Kind.OFFER) {
            val s = OfferShow(this, scenario, light) { finish() }
            show = s
            s.build(inApp = true)
        } else {
            Pages.build(this, scenario) { finish() }
        }
        setContentView(view)
        show?.start()
        current = this
    }

    override fun onDestroy() {
        show?.stop()
        show = null
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SCENARIO = "scenario"
        const val EXTRA_LIGHT = "light"

        /** The page that is open now, so "Stop / clear" can close it. */
        @Volatile
        var current: OfferActivity? = null
    }
}
