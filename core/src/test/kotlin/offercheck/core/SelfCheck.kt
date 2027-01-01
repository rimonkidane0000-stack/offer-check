package offercheck.core

/**
 * Checks that run without any test library, so they work both here and in
 * the cloud build. The offer texts are the real ones from the driver's
 * screenshots of 30 Dec 2026.
 */
object SelfCheck {

    private val failures = mutableListOf<String>()
    private var count = 0

    private fun check(name: String, ok: Boolean, detail: String = "") {
        count++
        if (!ok) failures += "$name $detail"
    }

    private fun ok(text: String, hint: SourceApp = SourceApp.UNKNOWN): ParsedOffer? =
        (OfferParser.parse(text, hint) as? ParseResult.Ok)?.offer

    private fun near(a: Double?, b: Double) = a != null && kotlin.math.abs(a - b) < 0.005

    val lyftInApp = """
        $5.01
        $25.05/hr est. rate for this ride
        3 mins ▪ 1 km
        167 Ave NW & 88 St NW, Edmonton
        9 mins ▪ 4.8 km
        140 Ave NW & 69 St NW, Edmonton
        Omnique
        4.9
        Lyft
        Accept
    """.trimIndent()

    val lyftPopup = """
        lyft
        Decline
        $5.01
        $30.06/hr est. rate for this ride
        4 mins · 1.6 km
        Merchant Navy & Naden Lndg NW,
        Edmonton
        6 mins · 3 km
        129B Ave NW & 97 St NW,
        Edmonton
        You gave them 5 stars on last ride
        Huss
        5.0
        Lyft
        Open app
    """.trimIndent()

    val uberPopup = """
        UberX
        $6.73
        4.93
        Verified
        2 min (0.2 km)
        9720 137 Ave NW, Griesbach,
        Edmonton
        14 mins (7.1 km)
        11106 111 St NW, Queen Mary Park,
        Edmonton
        Accept
    """.trimIndent()

    fun runAll(): List<String> {
        failures.clear(); count = 0
        val s = Settings()

        // --- reading the three real offers ---
        val a = ok(lyftInApp)
        check("lyft in-app reads", a != null)
        if (a != null) {
            check("lyft in-app pay", near(a.pay, 5.01), "${a.pay}")
            check("lyft in-app km", near(a.totalKm, 5.8), "${a.totalKm}")
            check("lyft in-app min", near(a.totalMin, 12.0), "${a.totalMin}")
            check("lyft in-app pickup", near(a.pickupKm, 1.0), "${a.pickupKm}")
            check("lyft in-app app", a.app == SourceApp.LYFT)
            val r = Rater.rate(a, s)
            check("lyft in-app per km", near(r.perKm, 0.86), "${r.perKm}")
            check("lyft in-app per hour", near(r.perHour, 25.0), "${r.perHour}")
            check("lyft in-app level", r.level == Level.BELOW_GOAL, "${r.level}")
            check("lyft in-app keep", near(r.keepTotal, 3.33), "${r.keepTotal}")
        }

        val b = ok(lyftPopup)
        check("lyft popup reads", b != null)
        if (b != null) {
            check("lyft popup km", near(b.totalKm, 4.6), "${b.totalKm}")
            check("lyft popup min", near(b.totalMin, 10.0), "${b.totalMin}")
            check("lyft popup drop-off", b.dropOffText == "129B Ave NW & 97 St NW, Edmonton", "${b.dropOffText}")
            val r = Rater.rate(b, s)
            check("lyft popup per km", near(r.perKm, 1.09), "${r.perKm}")
            check("lyft popup per hour", near(r.perHour, 30.0), "${r.perHour}")
            check("lyft popup level", r.level == Level.GOOD, "${r.level}")
            check("lyft popup keep per km", near(r.keepPerKm, 0.80), "${r.keepPerKm}")
            check("lyft popup keep", near(r.keepTotal, 3.68), "${r.keepTotal}")
            check("lyft popup voice", Rater.spoken(r) == "Good. 1 dollar 9 a kilometre.", Rater.spoken(r))
        }

        val c = ok(uberPopup)
        check("uber popup reads", c != null)
        if (c != null) {
            check("uber pay", near(c.pay, 6.73), "${c.pay}")
            check("uber km", near(c.totalKm, 7.3), "${c.totalKm}")
            check("uber min", near(c.totalMin, 16.0), "${c.totalMin}")
            check("uber app", c.app == SourceApp.UBER)
            check("uber drop-off", c.dropOffText == "11106 111 St NW, Queen Mary Park, Edmonton", "${c.dropOffText}")
            val r = Rater.rate(c, s)
            check("uber per km", near(r.perKm, 0.92), "${r.perKm}")
            check("uber per hour", near(r.perHour, 25.0), "${r.perHour}")
            check("uber level", r.level == Level.FAIR, "${r.level}")
            check("uber keep per km", near(r.keepPerKm, 0.63), "${r.keepPerKm}")
            check("uber keep", near(r.keepTotal, 4.61), "${r.keepTotal}")
        }

        // --- other ways the same thing can be written ---
        val tight = ok("$7.20 9mins-4.8km 8mins-4.2km")
        check("no spaces", tight != null && near(tight.totalKm, 9.0) && near(tight.totalMin, 17.0))

        val miles = ok("$12.00\n5 min (1.2 mi)\n20 min (8.0 mi)")
        check("miles become km", miles != null && near(miles.totalKm, 9.2 * 1.609344), "${miles?.totalKm}")

        val hours = ok("$70.00\n10 min · 4 km\n1 hr 5 min · 62 km")
        check("hours and minutes", hours != null && near(hours.totalMin, 75.0), "${hours?.totalMin}")

        val comma = ok("5,01 $ ... \$5,01\n4 min · 1,6 km\n6 min · 3 km")
        check("comma decimals", comma != null && near(comma.pay, 5.01) && near(comma.totalKm, 4.6))

        val split = ok("$9.00\n12 min\n6.5 km")
        check("time and distance on separate lines", split != null && near(split.totalMin, 12.0) && near(split.totalKm, 6.5))

        val reservation = ok("Reserved ride\n$45.00\n32.5 km")
        check("reservation with no minutes reads", reservation != null && reservation.totalMin == null)
        if (reservation != null) {
            val r = Rater.rate(reservation, s)
            check("reservation rated on km only", r.perHour == null && r.level == Level.EXCELLENT, "${r.level}")
            check("reservation says minutes missing", r.warnings.contains(Warning.MinutesMissing))
        }

        val bonus = ok("$8.40\n+$2.00 bonus included\n3 min · 1 km\n10 min · 6 km")
        check("bonus line is not the pay", bonus != null && near(bonus.pay, 8.40), "${bonus?.pay}")

        val promo = ok("$6.00\n3 min · 1 km\n10 min · 6 km\nEarn $150 for 20 rides this week")
        check("promo after the offer is not the pay", promo != null && near(promo.pay, 6.00), "${promo?.pay}")

        // --- things that are not offers must not get a rating ---
        check("settings page", OfferParser.parse("Settings\nAccount\nEarn $500 this week") is ParseResult.Unreadable)
        check("empty", OfferParser.parse("") is ParseResult.Unreadable)
        check("rate only", OfferParser.parse("$25.05/hr est. rate\n9 mins · 4.8 km") is ParseResult.Unreadable)
        check("silly distance", OfferParser.parse("$9.00\n5 min · 0 km") is ParseResult.Unreadable)
        check("silly pay", OfferParser.parse("$0.50\n5 min · 2 km") is ParseResult.Unreadable)

        // --- auto-check only reacts to screens that have an offer button ---
        check("lyft in-app looks like an offer", OfferParser.looksLikeOffer(lyftInApp))
        check("lyft popup looks like an offer", OfferParser.looksLikeOffer(lyftPopup))
        check("uber popup looks like an offer", OfferParser.looksLikeOffer(uberPopup))
        check(
            "a trip in progress is not an offer",
            !OfferParser.looksLikeOffer("Dropping off Sam\n$23.50 earned today\n5 min · 2.3 km\nNavigate"),
        )

        // --- false alarms seen on the Lyft map screen on 30 Dec 2026 ---
        val bonusBanner = "You unlocked a 10% bonus\nAccept your next ride to get it\n10% Turbo\nUnlocked\nPriority Mode\nTurn on"
        check("a bonus banner that says Accept is not an offer", !OfferParser.looksLikeOffer(bonusBanner))
        check("accept button on its own line is an offer", OfferParser.looksLikeOffer("something\n  Accept  \nmore"))
        // Lyft really hands over the pay after the trip lines (seen 30 Dec 2026), so the
        // map page is now kept out by having no offer button, not by where the pay sits.
        val mapScreen = "Scheduled ride\n45 min · 82 km\nYou're online\nWe're looking for rides.\nEarnings Goal\n\$25.40\nGo offline"
        check("map page with a price and a distance is not an offer", !OfferParser.looksLikeOffer(mapScreen))
        val farPay = "\$25.40 earned today\n" + "x".repeat(400) + "\n45 min · 82 km\nAccept"
        check("strict: pay far away from the trip details is refused", OfferParser.parse(farPay, SourceApp.LYFT, strict = true) is ParseResult.Unreadable)
        check("strict still reads the lyft in-app offer", OfferParser.parse(lyftInApp, SourceApp.LYFT, strict = true) is ParseResult.Ok)
        check("strict still reads the lyft popup", OfferParser.parse(lyftPopup, SourceApp.LYFT, strict = true) is ParseResult.Ok)
        check("strict still reads the uber popup", OfferParser.parse(uberPopup, SourceApp.UBER, strict = true) is ParseResult.Ok)
        check("relaxed mode still reads a reservation", OfferParser.parse("Reserved ride\n32.5 km\n\$45.00") is ParseResult.Ok)

        // --- levels: the answer is the lower of the two ---
        val traffic = ParsedOffer(SourceApp.LYFT, 10.0, null, null, 30.0, 4.0, null)
        val rt = Rater.rate(traffic, s)
        check("traffic km excellent", rt.kmLevel == Level.EXCELLENT)
        check("traffic hour below goal", rt.hourLevel == Level.BELOW_GOAL, "${rt.hourLevel}")
        check("traffic final below goal", rt.level == Level.BELOW_GOAL)

        val crawl = ParsedOffer(SourceApp.LYFT, 10.0, null, null, 75.0, 4.0, null)
        check("crawl is bad", Rater.rate(crawl, s).level == Level.BAD)

        check("exactly on goal is good", Rater.levelFor(0.99, s.levels.perKm) == Level.GOOD)
        check("just under goal is fair", Rater.levelFor(0.98, s.levels.perKm) == Level.FAIR)
        check("under last cut is bad", Rater.levelFor(0.79, s.levels.perKm) == Level.BAD)
        check("top is excellent", Rater.levelFor(1.25, s.levels.perKm) == Level.EXCELLENT)

        val upsideDown = runCatching { Levels(perKm = listOf(1.25, 0.90, 0.99, 0.80)) }
        check("fair above good is refused", upsideDown.isFailure)

        // --- lowest pay ---
        val tiny = ParsedOffer(SourceApp.UBER, 4.20, 1.0, 0.3, 6.0, 2.0, null)
        val rTiny = Rater.rate(tiny, s)
        check("under lowest pay is bad", rTiny.level == Level.BAD && rTiny.warnings.any { it is Warning.UnderLowestPay })
        check("lowest pay off", Rater.rate(tiny, s.copy(lowestPay = null)).level == Level.EXCELLENT)

        // --- warnings ---
        val far = ParsedOffer(SourceApp.LYFT, 6.80, 9.0, 4.8, 17.0, 9.0, "50 St, Leduc")
        val rFar = Rater.rate(far, s.copy(deadEndAreas = listOf("Leduc", "Devon")))
        check("far per km", near(rFar.perKm, 0.76), "${rFar.perKm}")
        check("far per hour", near(rFar.perHour, 24.0), "${rFar.perHour}")
        check("far is bad", rFar.level == Level.BAD)
        check("far keep", near(rFar.keepTotal, 4.19), "${rFar.keepTotal}")
        check("long pickup warning", rFar.warnings.any { it is Warning.LongPickup })
        check("dead-end warning", rFar.warnings.any { it is Warning.DeadEnd && it.area == "Leduc" })
        check("no warnings on a normal offer", b != null && Rater.rate(b, s).warnings.isEmpty())
        check("short pickup not warned", c != null && Rater.rate(c, s).warnings.none { it is Warning.LongPickup })

        // --- the picture reader mixing up look-alike characters (real Uber read, 30 Dec 2026) ---
        val uberPicture = listOf(
            "Uber", "UberX", "X", "\$3.89", "* 4.93", "4 min (1.l km)",
            "14225 94 St NW, Edmonton", "3 mins (1.1 km)", "9499 137 Ave NW, Edmonton", "Match",
        ).joinToString("\n")
        val fixed = PictureText.clean(uberPicture)
        val up = (OfferParser.parse(fixed, SourceApp.UBER, strict = true) as? ParseResult.Ok)?.offer
        check("picture: both legs counted", up != null && near(up.totalKm, 2.2) && near(up.totalMin, 7.0), "$up")
        check("picture: pay", up != null && near(up.pay, 3.89))
        check("picture: address kept", fixed.contains("14225 94 St NW, Edmonton") && fixed.contains("Match"))
        check("picture: O read as zero", PictureText.clean("1O min (4.O km)") == "10 min (4.0 km)")
        check("picture: words untouched", PictureText.clean("Oliver Square, 104 Ave") == "Oliver Square, 104 Ave")
        check("picture: whole read is complete", PictureText.legsComplete(fixed))
        check("picture: a leg still broken is caught", !PictureText.legsComplete("\$3.89\n4 min (x km)\n3 mins (1.1 km)"))

        // --- Uber's "Another driver matched" notice covering the pickup line (real read, 30 Dec 2026) ---
        val uberCovered = listOf(
            "bar", "2 UberX", "X", "\$3.99", "497", "Another driver matched to", "8915 147 this requeste",
            "Edmornton", "h 7mins (2.8 km)", "6601 137 Ave NW Edmonton", "Match",
        ).joinToString("\n")
        check("picture: offer already taken is noticed", PictureText.offerGone(PictureText.clean(uberCovered)))
        check("picture: live offer is not called taken", !PictureText.offerGone(fixed))
        val covered = (OfferParser.parse(PictureText.clean(uberCovered), SourceApp.UBER, strict = true) as? ParseResult.Ok)?.offer
        check("picture: a covered pickup shows as no pickup", covered == null || covered.pickupKm == null)

        // --- a second ride offered while one is going: the button says "Add" ---
        check("button: Add", OfferParser.looksLikeOffer("\$5.55\n4 mins - 1.1 km\nAdd"))
        check("button: Add ride", OfferParser.looksLikeOffer("\$5.55\nAdd ride"))
        check("button: Add to queue", OfferParser.looksLikeOffer("Add to queue"))
        check("button: banner sentence is not a button", !OfferParser.looksLikeOffer("Accept your next ride to get it"))
        check("button: address is not a button", !OfferParser.looksLikeOffer("Addison Rd NW, Edmonton"))

        // --- what the phone really hands over for a Lyft offer: trip lines first, pay after (30 Dec 2026) ---
        val lyftAsHanded = listOf(
            "Map", "Reject ride", "5 mins \u2022 1.6 km", "150 Ave NW & 95A St NW, Edmonton",
            "8 mins \u2022 3.8 km", "140 Ave NW & 66 St NW, Edmonton", "Priority Mode ride",
            "You gave them 5 stars on last ride", "Helen", "5.0", "Lyft", "\$4.20",
            "\$19.38/hr est. rate for this ride", "Accept",
            "Showing a Map created with MapLibre. Scroll by dragging two fingers. Zoom by pinching two fingers.",
        ).joinToString("\n")
        check("lyft as handed: has a button", OfferParser.looksLikeOffer(lyftAsHanded))
        val handed = (OfferParser.parse(lyftAsHanded, SourceApp.LYFT, strict = true) as? ParseResult.Ok)?.offer
        check("lyft as handed: read in auto mode", handed != null && near(handed.pay, 4.20) && near(handed.totalKm, 5.4) && near(handed.totalMin, 13.0), "$handed")
        val payFarAfter = "3 mins - 1 km\n" + "x".repeat(400) + "\n\$9.00\nAccept"
        check("auto mode: pay far after the trip lines is refused", OfferParser.parse(payFarAfter, SourceApp.LYFT, strict = true) is ParseResult.Unreadable)

        // --- Lyft's home page while offline, as the phone hands it over: scheduled rides with prices, no offer ---
        val lyftHome = listOf(
            "You're offline", "You won't receive any ride requests", "Priority Mode", "Earnings Goal", "\$36 of \$1,400",
            "SUGGESTED SCHEDULED RIDE", "\$12.11 Lyft ride", "19 mins \u2022 10.9 km", "2:30 p.m.", "2:48 p.m.",
            "SUGGESTED SCHEDULED RIDE", "\$9.12 Lyft ride", "14 mins \u2022 7 km", "View all 27 opportunities",
            "Go Online", "Open menu", "\$36.21", "Messages", "Access Safety Tools",
        ).joinToString("\n")
        check("lyft home page is not an offer", !OfferParser.looksLikeOffer(lyftHome))

        // --- a scheduled ride shows a pickup time, not a pickup distance (real Lyft screen, 30 Dec 2026) ---
        val scheduled = (OfferParser.parse("\$7.05\nIncl. \$0.90 bonus\nToday \u00B7 2:45PM\n140 Ave NW & 63 St NW\n9 mins \u2022 4.1 km\n119 Ave NW & Wayne Gretzky Dr NW\nLily\n4.9\nReserve", SourceApp.LYFT) as? ParseResult.Ok)?.offer
        check("scheduled ride: read", scheduled != null && near(scheduled.pay, 7.05) && near(scheduled.totalKm, 4.1), "$scheduled")
        check("scheduled ride: marked trip only", scheduled != null && Rater.rate(scheduled, s).warnings.any { it is Warning.TripOnly })
        check("normal offer: not marked trip only", handed != null && Rater.rate(handed, s).warnings.none { it is Warning.TripOnly })

        // --- an Uber popup over another app (real screen, 30 Dec 2026): told apart by Uber's bracket style ---
        val uberPopup = "UberX\n\$7.84\n4.89\n4 min (1.5 km)\nEXPO Centre, Entrance 3\n12 mins (6.5 km)\n4135 41A St NW, Northeast Edmonton,\nEdmonton\nAccept"
        check("uber popup: recognised as Uber's style", PictureText.looksLikeUber(uberPopup))
        check("lyft offer: not Uber's style", !PictureText.looksLikeUber(lyftAsHanded))
        val popup = (OfferParser.parse(PictureText.clean(uberPopup), SourceApp.UBER, strict = true) as? ParseResult.Ok)?.offer
        check("uber popup: read", popup != null && near(popup.pay, 7.84) && near(popup.totalKm, 8.0) && near(popup.totalMin, 16.0), "$popup")

        // --- the same Uber popup with another app's text above and below it ---
        val noisy = "Lyft paid \$15.06 for 2 mins - 0.4 km and 34 mins - 18.4 km\nabout 2, or the same 2 to 3 as\nbefore?\nholding it back.\nIf it is still 2 seconds\nright after\n" + uberPopup + "\nChat\nProjects\n9 km to go\n"
        val cut = PictureText.clean(PictureText.uberBlock(noisy))
        val fromNoisy = (OfferParser.parse(cut, SourceApp.UBER, strict = true) as? ParseResult.Ok)?.offer
        check("uber popup in a busy screen: only the offer is read", fromNoisy != null && near(fromNoisy.pay, 7.84) && near(fromNoisy.totalKm, 8.0) && near(fromNoisy.totalMin, 16.0), "$fromNoisy")
        check("uber popup in a busy screen: trip lines complete", PictureText.legsComplete(cut))

        // --- rides with a stop (real Lyft offer, 30 Dec 2026) ---
        val withStop = (OfferParser.parse("6 mins \u2022 2.2 km\n153 Ave NW & HWY-28 E, Edmonton\n15 mins \u2022 6.2 km\n153 Ave NW & HWY-28 E, Edmonton\nRide has 1 stop\nPriority Mode ride\nCayden\n5.0\nLyft\n\$8.15\n\$23.28/hr est. rate for this ride\nAccept", SourceApp.LYFT, strict = true) as? ParseResult.Ok)?.offer
        check("stop: noticed", withStop != null && withStop.stops == 1, "$withStop")
        check("stop: warning on the rating", withStop != null && Rater.rate(withStop, s).warnings.any { it is Warning.Stops && it.count == 1 })
        check("stop: numbers unchanged", withStop != null && near(withStop.totalKm, 8.4) && near(withStop.totalMin, 21.0))
        check("no stop: none reported", handed != null && handed.stops == 0 && Rater.rate(handed, s).warnings.none { it is Warning.Stops })
        check("stop: several", OfferParser.stopsIn("Ride has 2 stops") == 2 && OfferParser.stopsIn("Multiple stops") == 2 && OfferParser.stopsIn("5 stars") == 0)

        // --- the saved list behind the Offers page ---
        fun saved(app: SourceApp, at: Long, pay: Double, pickKm: Double, pickMin: Double, km: Double, min: Double): SavedOffer {
            val o = ParsedOffer(app, pay, pickMin, pickKm, min, km, null)
            return SavedOffer.of(o, Rater.rate(o, s), at)
        }
        val day = listOf(
            saved(SourceApp.UBER, 10_000_000, 7.84, 1.5, 4.0, 8.0, 16.0),
            saved(SourceApp.LYFT, 9_000_000, 5.14, 1.0, 4.0, 5.7, 16.0),
            saved(SourceApp.LYFT, 8_000_000, 5.01, 1.9, 5.0, 3.9, 10.0),
            saved(SourceApp.LYFT, 7_000_000, 6.01, 1.0, 4.0, 9.1, 20.0),
            saved(SourceApp.UBER, 6_000_000, 7.70, 1.5, 3.0, 8.3, 18.0),
            saved(SourceApp.LYFT, 5_000_000, 15.06, 0.4, 2.0, 18.8, 36.0),
            saved(SourceApp.LYFT, 4_000_000, 8.15, 2.2, 6.0, 8.4, 21.0),
            saved(SourceApp.LYFT, 3_000_000, 4.20, 1.6, 5.0, 5.4, 13.0),
            saved(SourceApp.LYFT, 2_000_000, 5.55, 1.1, 4.0, 7.6, 17.0),
            saved(SourceApp.UBER, 1_000_000, 3.89, 1.1, 4.0, 2.2, 7.0),
        )
        val sum = History.summarise(day, 10, s)
        check("history: counts", sum.total == 10 && sum.counts[Level.GOOD] == 1 && sum.counts[Level.FAIR] == 3 && sum.counts[Level.BELOW_GOAL] == 1 && sum.counts[Level.BAD] == 5 && sum.counts[Level.EXCELLENT] == 0, "${sum.counts}")
        check("history: worth it", sum.worthIt == 1)
        check("history: goals met", sum.metAll == 1 && sum.metPerKm == 2 && sum.metPerHour == 5 && sum.metLowestPay == 8 && sum.metAllPercent == 10, "$sum")
        check("history: by app", sum.byApp[SourceApp.LYFT] == History.Tally(1, 7) && sum.byApp[SourceApp.UBER] == History.Tally(0, 3))
        check("history: last 3 only", History.summarise(day, 3, s).total == 3)
        val back = History.decodeAll(History.encodeAll(day))
        check("history: saved and read back unchanged", back == day)
        check("history: damaged line skipped", History.decodeAll(History.encodeAll(day) + "\nrubbish|1|x").size == 10)
        val again = History.add(day, day[0].copy(atMs = day[0].atMs + 5_000))
        check("history: a repeat read is not a second offer", again.size == 10 && again[0].atMs == day[0].atMs)
        val later = History.add(day, day[0].copy(atMs = day[0].atMs + 600_000))
        check("history: the same offer much later is a new one", later.size == 11 && later[0].atMs == day[0].atMs + 600_000)
        var many = emptyList<SavedOffer>()
        for (i in 1..40) many = History.add(many, saved(SourceApp.LYFT, i * 1_000_000L, 5.0 + i, 1.0, 3.0, 6.0, 12.0))
        check("history: never more than 30 kept, newest first", many.size == 30 && many[0].atMs == 40_000_000L && many.last().atMs == 11_000_000L)
        check("history: trip part worked out", near(day[0].tripKm, 6.5) && day[0].tripMin != null && near(day[0].tripMin!!, 12.0))

        // --- a dropped digit in the minutes (real Uber read, 30 Dec 2026: 6.9 km "in 3 min") ---
        val dropped = ParsedOffer(SourceApp.UBER, 6.62, 3.0, 0.7, 6.0, 7.6, null)
        check("speed: 6.9 km in 3 min is caught", PictureText.speedLooksWrong(dropped))
        check("speed: the same trip in 13 min is fine", !PictureText.speedLooksWrong(dropped.copy(totalMin = 16.0)))
        check("speed: real offers pass", listOf(popup, up, handed, withStop).all { it != null && !PictureText.speedLooksWrong(it) })
        check("speed: a short hop is never flagged", !PictureText.speedLooksWrong(ParsedOffer(SourceApp.UBER, 4.0, 1.0, 1.1, 2.0, 2.2, null)))
        check("speed: highway trip at 100 passes", !PictureText.speedLooksWrong(ParsedOffer(SourceApp.UBER, 40.0, 5.0, 3.0, 35.0, 53.0, null)))

        // --- real Trip Radar offers, 1 Jan: a lost decimal point, a stop, two cards at once ---
        val lost = "UberX\n\$24.73\n4.91\n13 min (77 km)\n8820 87 St NW, North Central\nEdmonton, Edmonton\nl stop\n34 mins (25.8 km)\n8 Rosewood Dr, Maplewood,\nSherwood Park\nMatch"
        val mended = PictureText.fixStopLine(PictureText.fixUberDistances(PictureText.clean(lost)))
        val radar = (OfferParser.parse(mended, SourceApp.UBER, strict = true) as? ParseResult.Ok)?.offer
        check("radar: lost point put back, 33.5 km not 102.8", radar != null && near(radar.totalKm, 33.5) && near(radar.totalMin!!, 47.0), "$radar")
        check("radar: the stop is noticed", radar != null && radar.stops == 1, "$radar")
        check("radar: rating is 0.74 a km", radar != null && near(Rater.rate(radar, s).perKm, 0.74))
        check("radar: a real whole-number distance is left alone", PictureText.fixUberDistances("31 mins (32 km)") == "31 mins (32 km)")
        check("radar: decimals are never touched", PictureText.fixUberDistances("13 min (7.7 km)\n34 mins (25.8 km)") == "13 min (7.7 km)\n34 mins (25.8 km)")
        check("radar: one offer has two trip lines", PictureText.uberLegCount("17 min (9.4 km)\nx\n24 mins (18.2 km)") == 2)
        check("radar: two cards at once are counted", PictureText.uberLegCount("17 min (9.4 km)\n17 min (9.4 km)\n24 mins (18.2 km)\n17 min (9.4 km)") == 4)

        // --- car cost and the goal suggestion ---
        check("car cost", near(CarCost.perKm(1.02, 10.0, 0.19), 0.29), "${CarCost.perKm(1.02, 10.0, 0.19)}")
        check("car cost at 1.60", near(CarCost.perKm(1.60, 10.0, 0.19), 0.35))

        val nine = List(9) { TakenRide(0.91, 26.0) }
        check("no suggestion under 10 rides", GoalAdvisor.suggest(nine, s.levels) == null)
        val ten = nine + TakenRide(0.91, 26.0)
        val sug = GoalAdvisor.suggest(ten, s.levels)
        check("suggestion after 10 rides", sug != null && near(sug.avgPerKm, 0.91) && near(sug.avgPerHour, 26.0))
        check("no suggestion when close to goal", GoalAdvisor.suggest(List(10) { TakenRide(1.00, 27.0) }, s.levels) == null)

        return failures.toList()
    }

    fun total() = count
}

fun main() {
    val failed = SelfCheck.runAll()
    println("${SelfCheck.total() - failed.size} of ${SelfCheck.total()} checks passed")
    failed.forEach { println("FAILED: $it") }
    if (failed.isNotEmpty()) kotlin.system.exitProcess(1)
}
