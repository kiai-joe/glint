package app.glint

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * What stops Glint working properly right now, most important first. Shared by the status
 * chip, the warning card on the Glows tab and the Settings tab, so they always agree.
 */
object Health {
    enum class Kind { NOTIFICATIONS, DRAW, LOCK, BATTERY }

    data class Issue(val kind: Kind, val icon: Int, val title: String, val body: String, val action: String)

    fun issues(c: Context): List<Issue> {
        val out = ArrayList<Issue>()
        if (!GlowController.hasNotificationAccess())
            out.add(Issue(Kind.NOTIFICATIONS, R.drawable.lc_bell, "Glint can't see notifications",
                "Without notification access nothing can glow.", "Allow"))
        if (!GlowController.canDraw())
            out.add(Issue(Kind.DRAW, R.drawable.lc_smartphone, "Glows can't be drawn",
                "Allow Glint to display over other apps so glows can appear on the edge.", "Allow"))
        if (Prefs.lockGlow && !LockOverlay.enabled(c))
            out.add(Issue(Kind.LOCK, R.drawable.lc_lock, "Lock-screen glows are off",
                "Android switched this setting off. Until it's back on, glows wait until you unlock.", "Turn on"))
        if (Reliability.state(c).restricted)
            out.add(Issue(Kind.BATTERY, R.drawable.lc_battery_low, "Android is holding Glint back",
                "Battery limits can stop glows from appearing. Allow unrestricted battery use.", "Fix"))
        return out
    }

    /** Opens whatever fixes [i]. */
    fun fix(a: Activity, i: Issue) {
        when (i.kind) {
            Kind.NOTIFICATIONS, Kind.DRAW -> a.startActivity(Intent(a, PermissionsActivity::class.java))
            Kind.LOCK -> LockOverlay.explain(a)
            Kind.BATTERY -> runCatching { a.startActivity(Reliability.appInfoIntent(a)) }
        }
    }
}

/** Where along its edge a glow sits, in words: "left edge, top third". */
fun Glow.placeName(): String {
    val mid = position + length / 2f
    val part = if (edge < 2) when {
        mid < 0.36f -> "top"
        mid > 0.64f -> "bottom"
        else -> "middle"
    } else when {
        mid < 0.36f -> "left"
        mid > 0.64f -> "right"
        else -> "centre"
    }
    return tr(Glow.EDGES[edge.coerceIn(0, 3)].lowercase()) + ", " + tr(part)
}

/** A tiny phone outline with a short bar where the glow sits: the app row's "where is it" at a glance. */
class EdgeThumb(c: Context) : View(c) {
    var glow: Glow? = null
        set(v) { field = v; invalidate() }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = C.LINE_STRONG }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(cv: Canvas) {
        val g = glow ?: return
        val d = resources.displayMetrics.density
        frame.strokeWidth = 1.5f * d
        val inset = 2f * d
        r.set(inset, inset, width - inset, height - inset)
        cv.drawRoundRect(r, 5f * d, 5f * d, frame)
        bar.color = if (g.enabled) g.color else C.FAINT
        val t = 3f * d
        val vertical = g.edge < 2
        val span = if (vertical) r.height() else r.width()
        val a = (if (vertical) r.top else r.left) + span * g.position
        val b = a + (span * g.length).coerceAtLeast(4f * d)
        when (g.edge) {
            0 -> cv.drawRoundRect(r.left - t / 2, a, r.left + t / 2, b, t, t, bar)
            1 -> cv.drawRoundRect(r.right - t / 2, a, r.right + t / 2, b, t, t, bar)
            2 -> cv.drawRoundRect(a, r.top - t / 2, b, r.top + t / 2, t, t, bar)
            else -> cv.drawRoundRect(a, r.bottom - t / 2, b, r.bottom + t / 2, t, t, bar)
        }
    }
}

/** The Settings tab: each group opens its own page and shows what it's set to now. */
class SettingsTab(private val a: Page) {
    private val ui = a.ui
    val view: LinearLayout = ui.vbox()
    private val subs = HashMap<String, TextView>()
    private lateinit var statusTrail: TextView

    init { build() }

    private fun dp(v: Int) = a.dp(v)

    private fun row(card: Card, key: String, icon: Int, title: String, open: () -> Unit) {
        val r = ui.item(icon, title, " ", ui.chevron(), onClick = open)
        r.findViewWithTag<TextView>("sub")?.let { subs[key] = it }
        card.add(r)
    }

    private fun page(key: String) = a.startActivity(SettingsActivity.intent(a, key))

    private lateinit var found: LinearLayout
    private lateinit var groups: LinearLayout

    /** Opens the place [key] names, showing [find] on it when it is one setting on a page. */
    private fun go(key: String, find: String? = null) {
        when (key) {
            "templates" -> a.startActivity(Intent(a, TemplatesActivity::class.java))
            "modes" -> a.startActivity(Intent(a, ModesActivity::class.java))
            "status" -> a.startActivity(Intent(a, PermissionsActivity::class.java))
            "language" -> SettingsActions.chooseLanguage(a)
            "tour" -> a.startActivity(Intent(a, WalkthroughActivity::class.java).putExtra("replay", true))
            else -> if (key.startsWith("glow:")) {
                // a setting each glow has for itself: ask which one
                val glows = Store.all()
                val tab = key.substringAfter(':').toInt()
                when (glows.size) {
                    0 -> a.startActivity(Intent(a, PickerActivity::class.java))
                    1 -> a.startActivity(EditActivity.intent(a, glows[0].id, tab))
                    else -> Dialogs.builder(a).setTitle(tr("For which glow?"))
                        .setItems(glows.map { it.label }.toTypedArray()) { d, i ->
                            d.dismiss(); a.startActivity(EditActivity.intent(a, glows[i].id, tab))
                        }
                        .setNegativeButton(tr("Cancel"), null).show()
                }
            } else a.startActivity(SettingsActivity.intent(a, key).putExtra(SettingsActivity.FIND, find))
        }
    }

    private fun search(q: String) {
        val typing = q.isNotBlank()
        groups.visibility = if (typing) View.GONE else View.VISIBLE
        found.visibility = if (typing) View.VISIBLE else View.GONE
        found.removeAllViews()
        if (!typing) return
        val card = ui.card()
        val hits = SettingsSearch.find(q) { tr(it) }
        if (hits.isEmpty()) card.add(ui.note("Nothing matches that search."))
        for (e in hits) {
            val where = when {
                e.page.startsWith("glow:") -> tr("In each glow")
                SettingsActivity.title(e.page) != null -> tr(SettingsActivity.title(e.page)!!)
                else -> null
            }
            card.add(ui.item(null, e.title, where?.let { ui.user(it) }, ui.chevron()) { go(e.page, e.title) })
        }
        found.addView(card, lin(top = dp(14)))
    }

    private fun build() {
        view.addView(ui.display(tr("Settings"), 32f), lin(top = dp(14), bottom = dp(2)))
        found = ui.vbox().apply { visibility = View.GONE }
        groups = ui.vbox()
        view.addView(ui.search("Search settings") { search(it) }, lin(top = dp(10)))
        view.addView(found)
        view.addView(groups)

        groups.addView(ui.section("How glows behave"))
        val g = ui.card()
        row(g, "opening", R.drawable.lc_chevrons_right, "Opening & reading") { page("opening") }
        row(g, "show", R.drawable.lc_sparkles, "What glows show") { page("show") }
        row(g, "look", R.drawable.lc_sun, "How glows look") { page("look") }
        row(g, "quiet", R.drawable.lc_moon, "Quiet") { page("quiet") }
        row(g, "lock", R.drawable.lc_lock, "Lock screen & screen off") { page("lock") }
        row(g, "battery", R.drawable.lc_battery_charging, "Battery") { page("battery") }
        row(g, "modes", R.drawable.lc_layers, "Modes") { go("modes") }
        groups.addView(g)

        groups.addView(ui.section("Messages"))
        val m = ui.card()
        row(m, "templates", R.drawable.lc_reply, "Reply templates") {
            a.startActivity(Intent(a, TemplatesActivity::class.java))
        }
        row(m, "history", R.drawable.lc_history, "History") { page("history") }
        groups.addView(m)

        groups.addView(ui.section("Glint"))
        val s = ui.card()
        statusTrail = ui.text("", 13f, C.WARN, F.medium).apply { setPadding(dp(8), 0, dp(4), 0) }
        s.add(ui.item(R.drawable.lc_shield_check, "Status & permissions", null,
            ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL; addView(statusTrail); addView(ui.chevron()) }) {
            a.startActivity(Intent(a, PermissionsActivity::class.java))
        })
        row(s, "backup", R.drawable.lc_download, "Backup & restore") { page("backup") }
        row(s, "diagnostics", R.drawable.lc_info, "Diagnostic log") { page("diagnostics") }
        row(s, "access", R.drawable.lc_accessibility, "Display & accessibility") { page("access") }
        row(s, "language", R.drawable.lc_languages, "Language") { SettingsActions.chooseLanguage(a) }
        row(s, "tour", R.drawable.lc_sparkles, "Walkthrough") {
            a.startActivity(Intent(a, WalkthroughActivity::class.java).putExtra("replay", true))
        }
        groups.addView(s)
        groups.addView(ui.dim(trf("Glint %s · free, all of it · no internet permission", SettingsActions.versionName(a)), 12f)
            .apply { gravity = Gravity.CENTER }, lin(top = dp(20)))
        refresh()
    }

    private fun set(key: String, text: String, warn: Boolean = false) {
        subs[key]?.apply { this.text = text; setTextColor(if (warn) C.WARN else C.DIM) }
    }

    fun refresh() {
        val open = when {
            Prefs.tapToOpen && Prefs.swipeToOpen -> tr("Tap or swipe")
            Prefs.tapToOpen -> tr("Tap")
            Prefs.swipeToOpen -> tr("Swipe in")
            else -> tr("Opening is off")
        }
        set("opening", if (Prefs.clearAfterReading) open + " · " + tr("cleared after reading") else open)

        val show = ArrayList<String>()
        show.add(if (Prefs.settleAfter == 0) tr("never settle") else trf("settle after %s", SettingsActions.settleLabel(Prefs.settleAfter)))
        if (Prefs.remindAfter > 0) show.add(trf("remind after %s", SettingsActions.settleLabel(Prefs.remindAfter * 60)))
        if (Prefs.showCount) show.add(tr("how many"))
        if (Prefs.markCalls) show.add(tr("missed calls in red"))
        set("show", show.joinToString(" · ").replaceFirstChar { it.uppercase(L.locale()) })

        val look = ArrayList<String>()
        if (Prefs.curveOn && Curve.supported) look.add(tr("bends around corners"))
        if (Prefs.adaptLight && Ambient.available(a)) look.add(tr("follows the light"))
        set("look", if (look.isEmpty()) tr("Straight, always the same strength") else
            look.joinToString(" · ").replaceFirstChar { it.uppercase(L.locale()) })

        set("modes", Modes.active()?.let { trf("%s is on", it.name) } ?: Modes.all().size.let { n ->
            if (n == 0) tr("Pick which glows light at work, home or night") else trf(if (n == 1) "%d mode" else "%d modes", n) })

        val q = ArrayList<String>()
        if (Prefs.quietHours) q.add(if (Prefs.quietWeek.isNotEmpty()) tr("different times each day") else SettingsActions.timeLabel(a, Prefs.quietStart) + "–" + SettingsActions.timeLabel(a, Prefs.quietEnd))
        val apps = Prefs.quietApps.count { Apps.installed(it) }
        if (apps > 0) q.add(trf(if (apps == 1) "%d app" else "%d apps", apps))
        if (Prefs.nightDim && Prefs.quietHours) q.add(tr("dim at night"))
        set("quiet", if (q.isEmpty()) tr("Off") else q.joinToString(" · "))

        val lockOn = LockOverlay.enabled(a)
        when {
            Prefs.lockGlow && !lockOn -> set("lock", tr("Off · needs turning on"), warn = true)
            !Prefs.lockGlow -> set("lock", tr("Hidden while locked") + if (Prefs.wake) " · " + tr("wakes the screen") else "")
            else -> set("lock", tr("Glows on the lock screen") + if (Prefs.wake) " · " + tr("wakes the screen") else "")
        }

        val rel = Reliability.state(a)
        when {
            rel.restricted -> set("battery", tr("Restricted · tap to fix"), warn = true)
            Prefs.batterySaver -> set("battery", tr("Steady glows when the phone saves power"))
            else -> set("battery", tr("Glows always animate"))
        }

        set("templates", SettingsActions.templatesSummary().ifEmpty { tr("None") })
        set("history", tr(if (Prefs.historyOn) "On · kept on this phone only" else "Off · nothing is kept"))
        if (AutoBackup.on && AutoBackup.failed()) set("backup", tr("The weekly backup didn't work · tap to fix"), warn = true)
        else set("backup", tr(if (AutoBackup.on) "Weekly backup is on" else "Save or bring back your setup"))
        set("diagnostics", tr("Recent app events, saved to a file"))
        val acc = ArrayList<String>()
        acc.add(when (Prefs.theme) { Theme.LIGHT -> tr("light"); Theme.DARK -> tr("dark"); else -> tr("theme follows the phone") })
        if (Prefs.reduceMotion) acc.add(tr("steady glows"))
        if (Prefs.highContrast) acc.add(tr("higher contrast"))
        if (Prefs.wideTouch) acc.add(tr("easier to tap"))
        acc.add(when (Prefs.hapticLevel) { 0 -> tr("no vibration"); 2 -> tr("strong vibration"); else -> tr("light vibration") })
        set("access", acc.joinToString(" · ").replaceFirstChar { it.uppercase(L.locale()) })
        set("language", when (Prefs.language) { L.EN -> "English"; L.SW -> "Kiswahili"; else -> tr("System") })
        set("tour", tr("A quick tour of what Glint can do"))

        val n = Health.issues(a).size
        statusTrail.text = if (n == 0) tr("All set") else trf("%d to fix", n)
        statusTrail.setTextColor(if (n == 0) C.OK else C.WARN)
    }
}

/** Dialogs and helpers the Settings tab and its pages share. */
object SettingsActions {
    fun versionName(c: Context): String =
        runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: ""

    fun clockAt(c: Context, at: Long): String = android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(at))

    /** "14:30" for the next day or so, "Mon 08:00" within a week, "6 Jan" after that. */
    fun whenAt(c: Context, at: Long, now: Long = System.currentTimeMillis()): String {
        fun day(t: Long) = java.util.Calendar.getInstance().apply { timeInMillis = t }.let {
            it.get(java.util.Calendar.YEAR) * 1000 + it.get(java.util.Calendar.DAY_OF_YEAR)
        }
        fun f(p: String) = java.text.SimpleDateFormat(p, L.locale()).format(java.util.Date(at))
        return when {
            day(at) == day(now) || at - now < 14 * 3_600_000L -> clockAt(c, at)
            at - now < 6 * 86_400_000L -> f("EEE") + " " + clockAt(c, at)
            else -> f("EEE d MMM")
        }
    }

    fun timeLabel(c: Context, minute: Int): String {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, minute / 60)
            set(java.util.Calendar.MINUTE, minute % 60)
            set(java.util.Calendar.SECOND, 0)
        }
        return android.text.format.DateFormat.getTimeFormat(c).format(cal.time)
    }

    /** "30 s" or "5 min". */
    fun settleLabel(seconds: Int): String = when {
        seconds == 0 -> tr("Never")
        seconds < 60 -> trf("%d s", seconds)
        else -> trf("%d min", seconds / 60)
    }

    fun templatesSummary(): String {
        val templates = Prefs.replyTemplates
        if (templates.isEmpty()) return ""
        val count = trf(if (templates.size == 1) "%d reply" else "%d replies", templates.size)
        val joined = count + " · " + templates.joinToString(" · ")
        if (joined.length <= 44) return joined
        val cut = joined.take(42).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
        return cut.trimEnd() + "…"
    }

    /** English, Kiswahili, or whatever the phone uses. The screen redraws in the new language. */
    fun chooseLanguage(a: Activity) {
        val codes = arrayOf(L.SYSTEM, L.EN, L.SW)
        val names = arrayOf(tr("System"), "English", "Kiswahili")
        Dialogs.builder(a)
            .setTitle(tr("Language"))
            .setSingleChoiceItems(names, codes.indexOf(Prefs.language).coerceAtLeast(0)) { d, which ->
                Prefs.language = codes[which]
                d.dismiss()
                a.recreate()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    /** Saves a local diagnostic report through Android's document picker. */
    fun exportDiagnostics(a: Activity) {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE, Diagnostics.fileName())
        runCatching { @Suppress("DEPRECATION") a.startActivityForResult(i, SettingsActivity.REQ_DIAGNOSTICS) }
    }

    /** Sends people to wherever Android lets them lift Glint's battery limits. */
    fun fixReliability(a: Activity) {
        val s = Reliability.state(a)
        val intent = if (!s.restricted && !s.optimized) Reliability.ignoreBatteryIntent(a) else Reliability.appInfoIntent(a)
        runCatching { a.startActivity(intent) }.onFailure {
            if (!s.optimized) runCatching {
                a.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }
}

/** One settings group on its own page: opened from the Settings tab with the group's key. */
class SettingsActivity : Page() {

    private lateinit var key: String
    private val refreshers = ArrayList<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        key = intent.getStringExtra(EXTRA) ?: "opening"
        val root = ui.vbox()
        val title = title(key) ?: "Opening & reading"
        root.addView(ui.back(this, title = tr(title), size = 26f))
        when (key) {
            "show" -> show(root)
            "look" -> look(root)
            "quiet" -> quiet(root)
            "lock" -> lock(root)
            "battery" -> battery(root)
            "history" -> history(root)
            "backup" -> backup(root)
            "diagnostics" -> diagnostics(root)
            "access" -> access(root)
            else -> opening(root)
        }
        val sv = scaffold(root)
        if (savedInstanceState == null) intent.getStringExtra(FIND)?.let { f -> sv.post { point(sv, root, tr(f)) } }
    }

    /** Scrolls to the setting a search was for, and blinks it once. */
    private fun point(sv: android.widget.ScrollView, root: View, title: String) {
        fun look(v: View): View? {
            if (v is TextView && v.text?.toString() == title && v.isShown) return v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) look(v.getChildAt(i))?.let { return it }
            return null
        }
        // skip the page's own heading, which can have the same words
        val hit = (root as android.view.ViewGroup).let { r -> (1 until r.childCount).firstNotNullOfOrNull { look(r.getChildAt(it)) } } ?: return
        val r = android.graphics.Rect()
        hit.getDrawingRect(r)
        sv.offsetDescendantRectToMyCoords(hit, r)
        sv.smoothScrollTo(0, (r.top - sv.height / 3).coerceAtLeast(0))
        val row = hit.parent?.parent as? View ?: hit
        if (!Prefs.reduceMotion) row.postDelayed({
            android.animation.ObjectAnimator.ofFloat(row, "alpha", 1f, 0.35f, 1f).setDuration(700).start()
        }, 250)
    }

    override fun onResume() {
        super.onResume()
        refreshers.forEach { it() }
    }

    /** What a glow tells you by itself: how new, how many, and whether it was a call. */
    private fun show(root: LinearLayout) {
        fun samples(height: Int, vararg v: GlowSample) = ui.hbox().apply {
            setPadding(dp(16), dp(4), dp(16), dp(16))
            v.forEachIndexed { i, s -> addView(s, lin(0, dp(height), 1f, start = if (i == 0) 0 else dp(8))) }
        }
        val plain = Mark(GlowPalette.swatches[6], "Breathe")

        val s = ui.card()
        val options = Calm.OPTIONS
        s.add(choiceItem(R.drawable.lc_clock, "Settle down after", options.map { SettingsActions.settleLabel(it) },
            options.indexOf(Prefs.settleAfter), { i ->
                if (options[i] == 0) "Glows keep moving until you read them. This uses more battery."
                else "A glow moves while it's new, then holds a soft, still line until you read it. A new message starts it moving again. Easier on your eyes and the battery."
            }) { i -> Prefs.settleAfter = options[i]; GlowController.looksChanged() })
        val waits = Prefs.REMIND_OPTIONS
        s.add(choiceItem(R.drawable.lc_bell, "Remind me",
            waits.map { if (it == 0) tr("Never") else trf("%d min", it) }, waits.indexOf(Prefs.remindAfter), { i ->
                if (waits[i] == 0) "A glow you haven't read stays lit, but doesn't ask again."
                else "If something is still unread by then, its glow pulses once more. It wakes the screen only if new messages may."
            }) { i -> Prefs.remindAfter = waits[i]; GlowController.remindersChanged() })
        root.addView(s, lin(top = dp(8)))

        val n = ui.card()
        n.add(toggleItem(R.drawable.lc_layers, "Show how many",
            "One piece of light for each message waiting, up to five. Each takes the colour of whoever wrote.",
            "A glow stays in one piece, however many are waiting. People with their own colour still get theirs.",
            { Prefs.showCount }, { Prefs.showCount = it; GlowController.looksChanged() }))
        n.addView(samples(84, GlowSample(this, listOf(plain), "1"),
            GlowSample(this, List(3) { plain }, "3"), GlowSample(this, List(5) { plain }, "5+")))
        root.addView(n, lin(top = dp(14)))

        val c = ui.card()
        c.add(toggleItem(R.drawable.lc_phone, "Missed calls stand out",
            "Red with a heartbeat, whichever app the call came through. They keep beating until you've seen them.",
            "Missed calls look like any other message.",
            { Prefs.markCalls }, { Prefs.markCalls = it; GlowController.looksChanged() }))
        c.addView(samples(72, GlowSample(this, listOf(Marks.missedCall))))
        // calls only light up when the Phone app has a glow: offer it here, where it matters
        val offer = ui.vbox().apply { setPadding(dp(16), 0, dp(16), dp(16)) }
        offer.addView(ui.button("Add your Phone app", primary = false, iconRes = R.drawable.lc_plus) {
            val pkg = Calls.phoneApp(this) ?: return@button
            val before = Store.all().map { it.id }
            val g = Store.newApp(pkg)
            GlowController.syncAll(before)
            EdgeListener.rescan()
            startActivity(EditActivity.intent(this, g.id))
        })
        offer.addView(ui.dim("Your Phone app has no glow yet, so its missed calls can't light up.", 13f), lin(top = dp(10)))
        c.addView(offer)
        root.addView(c, lin(top = dp(14)))

        val more = ui.card()
        more.add(toggleItem(R.drawable.lc_phone, "Ringing phone",
            "The whole edge lights in the caller's colour while the phone rings. Works for any calling app that has a glow.",
            "Glows stay out of the way while the phone rings.",
            { Prefs.ringGlow }, { Prefs.ringGlow = it }))
        more.add(toggleItem(R.drawable.lc_download, "Progress",
            "Downloads, deliveries and timers fill the glow of their app as they move along, if the app shares its progress.",
            "Things still under way don't light a glow.",
            { Prefs.showProgress }, { Prefs.showProgress = it; EdgeListener.rescan() }))
        more.addView(samples(64, GlowSample(this, listOf(Marks.of(sampleGlow, Fill(0.3f))), "30%"),
            GlowSample(this, listOf(Marks.of(sampleGlow, Fill(0.75f))), "75%")))
        more.add(toggleItem(R.drawable.lc_battery_charging, "Charging",
            "The bottom edge shows the battery level for a few seconds when you plug in.",
            "Nothing shows when you plug in.",
            { Prefs.chargeGlow }, { Prefs.chargeGlow = it }))
        more.add(toggleItem(R.drawable.lc_battery_low, "Low battery",
            "The bottom edge turns red once when the battery falls to 15%.",
            "Glint says nothing when the battery runs low.",
            { Prefs.lowGlow }, { Prefs.lowGlow = it }))
        more.add(toggleItem(R.drawable.lc_circle_check, "Fully charged",
            "A green light when charging finishes. If the screen is off, it shows when you next look.",
            "Glint says nothing when charging finishes.",
            { Prefs.fullGlow }, { Prefs.fullGlow = it }))
        root.addView(more, lin(top = dp(14)))
        val fix = {
            val pkg = Calls.phoneApp(this)
            offer.visibility = if (pkg != null && Apps.installed(pkg) && Store.forPkg(pkg) == null) View.VISIBLE else View.GONE
        }
        refreshers.add(fix)
        fix()
    }

    private val sampleGlow = Glow("sample", "", mutableListOf(), color = GlowPalette.swatches[8])

    /** How the light itself behaves, the same for every glow. */
    private fun look(root: LinearLayout) {
        val c = ui.card()
        val auto = (Curve.reported(this) / resources.displayMetrics.density).toInt()
        lateinit var size: View
        if (Curve.supported) {
            c.add(toggleItem(R.drawable.lc_corner, "Follow the screen's curve",
                "Glows near a corner bend around it.",
                "Glows always run straight along their edge.",
                { Prefs.curveOn }, { Prefs.curveOn = it; size.visibility = if (it) View.VISIBLE else View.GONE; c.tidyDividers(); GlowController.refit() }))
            size = sliderItem(null, "Corner size", 0, Prefs.CURVE_MAX, if (Prefs.curveSize > 0) Prefs.curveSize else auto,
                { v -> if (v == 0) tr("Automatic") else trf("%d dp", v) }) { v ->
                // the phone's own size stays automatic, so it is right after a change of phone too
                Prefs.curveSize = if (v == auto) 0 else v
                GlowController.refit()
            }
            c.add(size)
            size.visibility = if (Prefs.curveOn) View.VISIBLE else View.GONE
            c.tidyDividers()
        } else c.add(ui.item(R.drawable.lc_corner, "Follow the screen's curve", "Needs Android 10 or newer."))
        root.addView(c, lin(top = dp(8)))
        root.addView(ui.dim(
            if (!Curve.supported) "Glows run straight along their edge on this phone."
            else if (auto > 0) "Glint uses the corner size your phone reports. Change it if a glow doesn't sit on the curve."
            else "Your phone doesn't report its corner size, so set it here until a glow near a corner sits on the curve.", 13f),
            lin(top = dp(10), start = dp(4), end = dp(4)))

        val l = ui.card()
        if (Ambient.available(this)) l.add(toggleItem(R.drawable.lc_sun, "Follow the light around you",
            "Softer in a dark room, stronger in sunlight. Uses the light sensor only while a glow is showing.",
            "Glows keep the same strength everywhere.",
            { Prefs.adaptLight }, { Prefs.adaptLight = it; GlowController.syncLight(); GlowController.looksChanged() }))
        else l.add(ui.item(R.drawable.lc_sun, "Follow the light around you", "This phone has no light sensor."))
        root.addView(l, lin(top = dp(14)))
    }

    private fun opening(root: LinearLayout) {
        root.addView(ui.section("Opening a glow"))
        val o = ui.card()
        val by = when { Prefs.tapToOpen && Prefs.swipeToOpen -> 2; Prefs.swipeToOpen -> 1; Prefs.tapToOpen -> 0; else -> -1 }
        o.add(choiceItem(R.drawable.lc_pointer, "Open a glow by", listOf("Tap", "Swipe in", "Both"), by, { i ->
            when (i) {
                0 -> "A tap opens it. Swiping it does nothing."
                1 -> "Swipe it inward to open it. Taps are ignored, so typing near the edge never opens it by accident."
                2 -> "A tap or a swipe inward opens it."
                else -> "Opening is off. Pick one to turn it back on."
            }
        }) { i -> Prefs.tapToOpen = i != 1; Prefs.swipeToOpen = i != 0 })
        o.add(choiceItem(R.drawable.lc_sparkles, "When a message arrives", listOf("Just glow", "Open the panel"),
            if (Prefs.openOnArrival) 1 else 0, { i ->
                if (i == 1) "A new notification opens its panel straight away, while the phone is unlocked."
                else "A new notification only glows. Open it when you're ready."
            }) { i -> Prefs.openOnArrival = i == 1 })
        root.addView(o)
        root.addView(ui.para("Tap or swipe a glow to open it, or choose “Open the panel” above to open panels automatically when a message arrives."))

        root.addView(ui.section("After you read"))
        val r = ui.card()
        r.add(toggleItem(R.drawable.lc_check_check, "Clear the glow",
            "Once you've opened a panel, what you saw is cleared.",
            "Messages stay until you clear them, or read them in their own app.",
            read = { Prefs.clearAfterReading }, write = { Prefs.clearAfterReading = it }))
        r.add(toggleItem(R.drawable.lc_bell, "From the notification shade too",
            "Messages you reply to, open or clear in Glint also leave the notification shade.",
            "The notification shade keeps its own copy until you clear it there.",
            read = { Prefs.clearShadeOnReply }, write = { Prefs.clearShadeOnReply = it }))
        r.add(toggleItem(R.drawable.lc_x, "Double-tap to clear",
            "Tap a glow twice to clear it, with 5 seconds to undo. A single tap opens a moment later.",
            "Taps open instantly, as usual.",
            read = { Prefs.doubleTap }, write = { Prefs.doubleTap = it }))
        root.addView(r)
        root.addView(ui.para("Glow in the way? Press and hold it, then slide it along the edge. It stays where you leave it. Pull an open panel further in and it becomes a bubble you can park anywhere."))
    }

    private fun quiet(root: LinearLayout) {
        // pause right now
        val pauseNote = ui.dim("", 13.5f)
        val pause = ui.hbox()
        fun pauseText() {
            val until = GlowController.pausedUntil()
            pauseNote.text = when {
                until > 0 -> trf("Glows are paused until %s.", SettingsActions.clockAt(this, until))
                Prefs.paused -> tr("Glows are paused.")
                else -> tr("Need a break? Pause every glow for a while.")
            }
            pause.removeAllViews()
            if (Prefs.paused) pause.addView(ui.button("Resume glows", iconRes = R.drawable.lc_play) {
                GlowController.pauseUntil(0L); pauseText() }, lin(MATCH, WRAP))
            else {
                pause.addView(ui.button("Pause 1 h", primary = false, iconRes = R.drawable.lc_pause) {
                    GlowController.pauseUntil(System.currentTimeMillis() + 3600_000L); pauseText()
                }, lin(0, WRAP, 1f, end = dp(6)))
                pause.addView(ui.button("Until morning", primary = false, iconRes = R.drawable.lc_moon) {
                    GlowController.pauseUntil(Rules.morning()); pauseText()
                }, lin(0, WRAP, 1f, start = dp(6)))
            }
        }
        root.addView(pauseNote, lin(top = dp(6)))
        root.addView(pause, lin(top = dp(12)))
        refreshers.add { pauseText() }

        root.addView(ui.section("When it's quiet"))
        val timeline = QuietTimeline(this)
        root.addView(ui.vbox().apply {
            setPadding(dp(16), dp(14), dp(16), dp(10))
            background = GradientDrawable().apply { cornerRadius = dpf(22f); setColor(C.SURFACE) }
            addView(timeline, lin(MATCH, dp(44)))
        }, lin(bottom = dp(10)))
        timeline.describe()
        val c = ui.card()
        val startV = ui.text(SettingsActions.timeLabel(this, Prefs.quietStart), 14f, C.DIM, F.medium)
        val endV = ui.text(SettingsActions.timeLabel(this, Prefs.quietEnd), 14f, C.DIM, F.medium)
        val startRow = ui.item(R.drawable.lc_clock, "Starts", null, startV) { pickTime(true) { startV.text = it; timeline.describe() } }
        val endRow = ui.item(R.drawable.lc_clock, "Ends", null, endV) { pickTime(false) { endV.text = it; timeline.describe() } }
        val (days, paintDays) = quietDays { timeline.describe() }
        lateinit var daily: View
        fun show(v: Boolean) {
            val each = Prefs.quietWeek.isNotEmpty()
            startRow.visibility = if (v && !each) View.VISIBLE else View.GONE; endRow.visibility = startRow.visibility
            daily.visibility = if (v) View.VISIBLE else View.GONE
            days.visibility = if (v && each) View.VISIBLE else View.GONE
            c.tidyDividers()
        }
        daily = toggleItem(R.drawable.lc_calendar, "Different times each day",
            "Each night has its own times, and belongs to the day it starts on. Tap one to change it.",
            "Every day has the same quiet hours.",
            read = { Prefs.quietWeek.isNotEmpty() }, write = {
                Prefs.quietWeek = if (it) QuietWeek.toText(List(7) { QuietWeek.Night(Prefs.quietStart, Prefs.quietEnd).takeIf { n -> n.start != n.end } }) else ""
                paintDays(); show(true); timeline.describe()
            })
        c.add(toggleItem(R.drawable.lc_moon, "Quiet hours",
            "Glows still light up, but the screen stays dark and panels don't open.",
            "Any glow can wake the screen and open its panel.",
            read = { Prefs.quietHours }, write = { Prefs.quietHours = it; show(it); timeline.describe() }))
        c.add(startRow); c.add(endRow); c.add(daily); c.add(days)
        show(Prefs.quietHours)

        val appsTrail = ui.text("", 14f, C.TEXT, F.medium).apply { setPadding(dp(10), 0, dp(4), 0) }
        val apps = ui.item(R.drawable.lc_tv_play, "While you use certain apps", " ",
            ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL; addView(appsTrail); addView(ui.chevron()) }) {
            startActivity(Intent(this, QuietActivity::class.java))
        }
        val appsSub: TextView? = apps.findViewWithTag("sub")
        c.add(apps)
        refreshers.add {
            val q = Prefs.quietApps.filter { Apps.installed(it) }
            val held = GlowController.heldIds().size
            appsTrail.text = if (q.isEmpty()) tr("Set up") else trf(if (q.size == 1) "%d app" else "%d apps", q.size)
            appsSub?.text = when {
                held > 0 -> trf(if (held == 1) "%d glow is waiting until you leave." else "%d glows are waiting until you leave.", held)
                q.isNotEmpty() && !Quiet.hasAccess(this) -> tr("Needs usage access to work. Tap to allow it.")
                else -> tr("Glows wait until you leave. Handy for videos and games.")
            }
        }
        root.addView(c)

        root.addView(ui.section("When morning starts"))
        val mc = ui.card()
        fun morningRow(title: String, read: () -> Int, write: (Int) -> Unit) {
            val v = ui.text(SettingsActions.timeLabel(this, read()), 14f, C.DIM, F.medium)
            mc.add(ui.item(R.drawable.lc_alarm, title, null, v) {
                Dialogs.timePicker(this, { _, h, m -> write(h * 60 + m); v.text = SettingsActions.timeLabel(this, h * 60 + m) },
                    read() / 60, read() % 60, android.text.format.DateFormat.is24HourFormat(this)).show()
            })
        }
        morningRow("Weekday mornings", { Prefs.morning }) { Prefs.morning = it }
        morningRow("Weekend mornings", { Prefs.morningWeekend }) { Prefs.morningWeekend = it }
        root.addView(mc)
        root.addView(ui.dim("This is when “Until morning” ends, wherever you choose it.", 13f), lin(top = dp(10), start = dp(4)))

        root.addView(ui.section("Gentler"))
        val g = ui.card()
        g.add(toggleItem(R.drawable.lc_moon, "Dim glows at night",
            "While quiet hours hold the screen, glows draw at about half strength.",
            "Glows keep their full brightness around the clock.",
            read = { Prefs.nightDim }, write = { Prefs.nightDim = it }))
        g.add(toggleItem(R.drawable.lc_sun, "Only priority glows wake the screen",
            "Other glows still light up, but the screen stays dark. Set priority on each glow.",
            "Any glow can wake the screen for a new notification.",
            read = { Prefs.wakeOnlyPriority }, write = { Prefs.wakeOnlyPriority = it }))
        root.addView(g)
    }

    private fun access(root: LinearLayout) {
        root.addView(ui.section("Appearance"))
        val ap = ui.card()
        val modes = listOf(Theme.SYSTEM, Theme.LIGHT, Theme.DARK)
        ap.add(choiceItem(R.drawable.lc_sun, "Theme",
            // "Light" alone already means a gentle vibration in Swahili, so the theme names are given whole
            if (L.sw) listOf("Kifaa", "Mwanga", "Giza") else listOf("Device", "Light", "Dark"), modes.indexOf(Prefs.theme), { i ->
            when (i) {
                1 -> "Glint is always light."
                2 -> "Glint is always dark."
                else -> "Glint follows your phone's dark theme setting."
            }
        }) { i ->
            Prefs.theme = modes[i]
            // rebuild after the tap has finished, so the switch is seen to move first
            window.decorView.postDelayed({ if (!isFinishing) recreate() }, 160L)
        })
        ap.add(ui.dim("Glows, corner rulers and the lock screen stay dark either way, so they read as light at the edge.", 13f)
            .apply { setPadding(dp(16), 0, dp(16), dp(16)) })
        root.addView(ap)

        root.addView(ui.section("Text"))
        val t = ui.card()
        val scale = resources.configuration.fontScale
        t.add(ui.item(R.drawable.lc_info, "Text size",
            trf("Glint follows your phone's text size, now %d%%. Change it in Android's display settings.", (scale * 100).toInt()),
            ui.lucide(R.drawable.lc_external_link, 18, C.DIM)) {
            runCatching { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
        })
        // a live sample of how big text is right now
        t.add(ui.vbox().apply {
            setPadding(dp(16), dp(12), dp(16), dp(16))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(ui.text("Amina", 15.5f, C.TEXT, F.medium))
            addView(ui.dim("Are you coming tonight?", 13.5f))
        })
        t.add(toggleItem(R.drawable.lc_sun, "Higher contrast",
            "Secondary text and lines are brighter, so they're easier to read.",
            "The usual, softer greys.",
            read = { Prefs.highContrast }, write = { Prefs.highContrast = it; C.contrast = it; recreate() }))
        root.addView(t)

        root.addView(ui.section("Glows"))
        val g = ui.card()
        g.add(toggleItem(R.drawable.lc_pause, "Reduce motion",
            "Glows hold a steady line instead of moving.",
            "Glows animate, unless the phone is saving power.",
            read = { Prefs.reduceMotion }, write = { Prefs.reduceMotion = it; GlowController.refreshPower() }))
        g.add(toggleItem(R.drawable.lc_pointer, "Easier to tap glows",
            "A wider touch area along each glow. The light itself looks the same.",
            "The usual touch area, so it stays out of the way of typing near the edge.",
            read = { Prefs.wideTouch }, write = { Prefs.wideTouch = it; GlowController.refit() }))
        g.add(toggleItem(R.drawable.lc_audio_lines, "Announce glows",
            "With TalkBack on, a new glow is read out, such as \"WhatsApp glowing, 3 new\".",
            "Glows light silently, even with TalkBack on.",
            read = { Prefs.announce }, write = { Prefs.announce = it }))
        root.addView(g)

        root.addView(ui.section("Vibration"))
        val v = ui.card()
        v.add(choiceItem(R.drawable.lc_zap, "Strength", listOf("Off", "Light", "Strong"), Prefs.hapticLevel, { i ->
            when (i) {
                0 -> "No vibration anywhere in Glint, including corners."
                2 -> "Firmer ticks and clicks, easier to feel."
                else -> "Short, gentle ticks and clicks."
            }
        }) { i -> Prefs.hapticLevel = i; Haptics.click(this) })
        root.addView(v)
    }

    private fun pickTime(start: Boolean, done: (String) -> Unit) {
        val value = if (start) Prefs.quietStart else Prefs.quietEnd
        Dialogs.timePicker(this, { _, hour, minute ->
            val m = hour * 60 + minute
            if (start) Prefs.quietStart = m else Prefs.quietEnd = m
            done(SettingsActions.timeLabel(this, m))
        }, value / 60, value % 60, android.text.format.DateFormat.is24HourFormat(this)).show()
    }

    private fun lock(root: LinearLayout) {
        root.addView(ui.section("Lock screen"))
        val l = ui.card()
        val lockAction = ui.text("", 14f, C.TEXT, F.medium).apply { setPadding(dp(10), 0, dp(4), 0) }
        val over = ui.item(R.drawable.lc_shield_check, "Show glows over the lock screen", " ",
            ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL; addView(lockAction); addView(ui.chevron()) }) { LockOverlay.explain(this) }
        val lockSub: TextView? = over.findViewWithTag("sub")
        l.add(over)
        refreshers.add {
            val on = LockOverlay.enabled(this)
            lockAction.text = tr(if (on) "On" else "Turn on")
            lockAction.setTextColor(if (on) C.OK else C.ACCENT)
            lockSub?.text = tr(if (on) "Glows sit right on your lock screen. Tap one to unlock and read it."
                else "Uses an accessibility switch to draw and check window types; it doesn't read your screen or typing.")
        }
        l.add(toggleItem(R.drawable.lc_lock, "Glow on the lock screen",
            "Lit glows show while the phone is locked.",
            "Glows stay hidden while the phone is locked and come back when you unlock.",
            read = { Prefs.lockGlow }, write = {
                Prefs.lockGlow = it
                GlowController.lockChanged()
                if (it && !LockOverlay.enabled(this)) LockOverlay.explain(this)
            }))
        root.addView(l)

        root.addView(ui.section("Screen off"))
        val w = ui.card()
        w.add(toggleItem(R.drawable.lc_sun, "Wake for new notifications",
            "If the screen is off, it lights up dimly for a moment. Stays dark in a pocket.",
            "The screen stays off. You'll see the glow the next time you turn it on.",
            read = { Prefs.wake }, write = {
                Prefs.wake = it
                if (it && !LockOverlay.enabled(this) && !LockAccess.ready(this)) startActivity(Intent(this, PermissionsActivity::class.java))
            }))
        w.add(sliderItem(R.drawable.lc_sparkles, "Brightness", 1, 60, Prefs.wakeBrightness, { "$it%" }) { Prefs.wakeBrightness = it })
        w.add(sliderItem(R.drawable.lc_timer, "Stay on for", 5, 60, Prefs.stayOnSec, { trf("%d s", it) }) { Prefs.stayOnSec = it })
        w.add(toggleItem(R.drawable.lc_clock, "Show the clock", null, null, read = { Prefs.showClock }, write = { Prefs.showClock = it }))
        root.addView(w)
    }

    private fun battery(root: LinearLayout) {
        root.addView(ui.section("Running in the background"))
        val b = ui.card()
        val relAction = ui.text("", 14f, C.TEXT, F.medium).apply { setPadding(dp(10), 0, dp(4), 0) }
        val rel = ui.item(R.drawable.lc_battery_charging, "Background reliability", " ",
            ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL; addView(relAction); addView(ui.chevron()) }) {
            SettingsActions.fixReliability(this)
        }
        val relSub: TextView? = rel.findViewWithTag("sub")
        b.add(rel)
        refreshers.add {
            val s = Reliability.state(this)
            relSub?.text = tr(when {
                s.restricted -> "Android has restricted Glint in the background. Open App info and allow unrestricted battery use."
                !s.optimized -> "Battery optimisation may pause glows in the background."
                else -> "Battery optimisation is off. Android is not holding Glint back."
            })
            relAction.text = tr(when { s.restricted -> "Open"; !s.optimized -> "Allow"; else -> "Ready" })
            relAction.setTextColor(if (s.ok) C.OK else C.WARN)
        }
        root.addView(b)

        root.addView(ui.section("Glows"))
        val g = ui.card()
        g.add(toggleItem(R.drawable.lc_battery_low, "Battery saver",
            "Below 15% battery, or in power-saving mode, glows stop animating and show a steady line.",
            "Glows always animate, whatever the battery level.",
            read = { Prefs.batterySaver }, write = { Prefs.batterySaver = it; GlowController.refreshPower() }))
        g.add(toggleItem(R.drawable.lc_rotate_cw_square, "Keep glows on their edge",
            "Turn the phone sideways and each glow stays on the same physical edge of the phone.",
            "Glows stick to the same side of the screen, whichever way the phone is turned.",
            read = { Prefs.followRotation }, write = { Prefs.followRotation = it; GlowController.refit() }))
        root.addView(g)
    }

    private fun history(root: LinearLayout) {
        val c = ui.card()
        val week = ui.item(R.drawable.lc_calendar, "This week", tr("Nothing this week"), ui.chevron()) {
            startActivity(HistoryActivity.intent(this))
        }
        val weekSub: TextView? = week.findViewWithTag("sub")
        fun show(v: Boolean) { week.visibility = if (v) View.VISIBLE else View.GONE; c.tidyDividers() }
        c.add(toggleItem(R.drawable.lc_history, "Keep a history",
            "A private log of what arrived, on this phone only. Codes and verification messages are never kept.",
            "Nothing is written down. Turning it off also deletes the log.",
            read = { Prefs.historyOn }, write = { v ->
                Prefs.historyOn = v
                show(v)
                if (!v) History.clear(this) else History.weekSummary(this) { t -> weekSub?.text = t ?: tr("Nothing this week") }
            }))
        c.add(week)
        show(Prefs.historyOn)
        val darkRow = ui.item(R.drawable.lc_info, "What didn't glow", " ", ui.chevron()) {
            startActivity(HistoryActivity.intent(this, HistoryActivity.DARK))
        }
        val darkSub: TextView? = darkRow.findViewWithTag("sub")
        c.add(darkRow)
        refreshers.add {
            val n = Misses.all().size
            darkSub?.text = when (n) {
                0 -> tr("Nothing has stayed dark")
                1 -> tr("1 message stayed dark. See why.")
                else -> trf("%d messages stayed dark. See why.", n)
            }
            if (Prefs.historyOn) History.weekSummary(this) { t ->
                if (!isFinishing && !isDestroyed) weekSub?.text = t ?: tr("Nothing this week")
            }
        }
        root.addView(c, lin(top = dp(12)))
    }

    private fun backup(root: LinearLayout) {
        val bk = ui.card()
        bk.add(ui.item(R.drawable.lc_download, "Back up to a file",
            "Saves your glows, groups, corners and settings to a file you choose. Nothing is uploaded.", ui.chevron()) {
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, Backup.fileName())
            runCatching { @Suppress("DEPRECATION") startActivityForResult(i, REQ_BACKUP) }
        })
        bk.add(ui.item(R.drawable.lc_upload, "Restore from a file",
            "Brings back a backup, on this phone or a new one. Replaces your current setup.", ui.chevron()) {
            Dialogs.builder(this)
                .setTitle(tr("Restore a backup?"))
                .setMessage(tr("Your current glows, groups and settings will be replaced by the ones in the file."))
                .setPositiveButton(tr("Choose file")) { _, _ ->
                    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
                    runCatching { @Suppress("DEPRECATION") startActivityForResult(i, REQ_RESTORE) }
                }
                .setNegativeButton(tr("Cancel"), null)
                .show()
        })
        root.addView(bk, lin(top = dp(12)))

        root.addView(ui.section("Automatic"))
        val auto = ui.card()
        val weekly = Toggle(this).apply { desc = tr("Weekly backup"); showState(AutoBackup.on) }
        val weeklyRow = ui.item(R.drawable.lc_calendar, "Weekly backup", " ", weekly) { weekly.performClick() }
        val weeklySub: TextView? = weeklyRow.findViewWithTag("sub")
        val folderSub: TextView?
        val folderRow = ui.item(R.drawable.lc_download, "Folder", " ", ui.chevron()) { chooseFolder() }
        folderSub = folderRow.findViewWithTag("sub")
        val nowRow = ui.item(R.drawable.lc_check, "Back up now", "Saves one to the folder straight away.", ui.chevron()) {
            val wait = busy("Saving backup…")
            AutoBackup.run(this) { ok ->
                wait.dismiss()
                toast(tr(if (ok) "Backup saved" else "Couldn't save the backup"))
                refreshers.forEach { it() }
            }
        }
        weekly.onChange = { if (it) chooseFolder() else { AutoBackup.stop(this); refreshers.forEach { r -> r() } } }
        auto.add(weeklyRow); auto.add(folderRow); auto.add(nowRow)
        val paint = {
            val on = AutoBackup.on
            weekly.showState(on)
            folderRow.visibility = if (on) View.VISIBLE else View.GONE
            nowRow.visibility = folderRow.visibility
            folderSub?.text = AutoBackup.tree()?.let { ui.user(AutoBackup.folderName(it)) } ?: ""
            val last = AutoBackup.lastAt()
            weeklySub?.text = when {
                !on -> tr("Once a week, to a folder you choose. The newest four are kept.")
                AutoBackup.failed() -> tr("The last one didn't work. Choose the folder again.")
                last > 0L -> trf("Last saved %s. The newest four are kept.", android.text.format.DateFormat.getMediumDateFormat(this).format(java.util.Date(last)))
                else -> tr("The first one is on its way.")
            }
            weeklySub?.setTextColor(if (on && AutoBackup.failed()) C.WARN else C.DIM)
            auto.tidyDividers()
        }
        refreshers.add(paint)
        paint()
        root.addView(auto)
        root.addView(ui.dim("Pick a folder that another app keeps in the cloud if you want a copy off this phone. Glint itself has no internet access.", 13f),
            lin(top = dp(10), start = dp(4), end = dp(4)))
    }

    private fun chooseFolder() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(i, REQ_FOLDER) }.onFailure { toast(tr("This phone has no folder picker.")); refreshers.forEach { it() } }
    }

    private fun diagnostics(root: LinearLayout) {
        val c = ui.card()
        c.add(ui.item(R.drawable.lc_download, "Save diagnostic log",
            "Recent app events, with no notification text. Nothing is uploaded.", ui.chevron()) {
            SettingsActions.exportDiagnostics(this)
        })
        root.addView(c)
        root.addView(ui.para("Includes your Glint and Android versions, device model and the last 200 app events. No notification text or account details are included."))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_FOLDER -> {
                AutoBackup.choose(this, uri)
                AutoBackup.run(this) { ok ->
                    toast(tr(if (ok) "Backup saved" else "Couldn't save the backup"))
                    if (!isFinishing && !isDestroyed) refreshers.forEach { it() }
                }
                refreshers.forEach { it() }
            }
            REQ_BACKUP -> {
                val wait = busy("Saving backup…")
                Backup.write(this, uri) { ok ->
                    wait.dismiss()
                    toast(tr(if (ok) "Backup saved" else "Couldn't save the backup"))
                }
            }
            REQ_RESTORE -> {
                val wait = busy("Reading backup…")
                Backup.read(this, uri) { parsed ->
                    wait.dismiss()
                    if (isFinishing || isDestroyed) return@read
                    // nothing is touched unless the whole file checked out
                    if (parsed == null) { toast(tr("That file isn't a Glint backup, or it's damaged. Nothing was changed.")); return@read }
                    // confirm again with the file's own date and version, and warn if it would remove glows
                    val have = Store.all().size
                    val noGlows = parsed.glows.isEmpty() && have > 0
                    val meta = backupMeta(parsed)
                    val body = buildString {
                        if (meta != null) append(meta).append("\n\n")
                        if (noGlows) append(trf(if (have == 1) "Restoring it brings back its settings and removes your %d glow." else "Restoring it brings back its settings and removes your %d glows.", have))
                        else append(tr("Your current glows, groups and settings will be replaced by the ones in the file."))
                    }
                    Dialogs.builder(this)
                        .setTitle(tr(if (noGlows) "This backup has no glows" else "Restore this backup?"))
                        .setMessage(body)
                        .setPositiveButton(tr(if (noGlows) "Restore anyway" else "Restore")) { _, _ -> restore(parsed) }
                        .setNegativeButton(tr("Cancel"), null)
                        .show()
                }
            }
            REQ_DIAGNOSTICS -> {
                val wait = busy("Saving diagnostics…")
                Diagnostics.write(this, uri) { ok ->
                    wait.dismiss()
                    toast(tr(if (ok) "Diagnostics saved" else "Couldn't save the diagnostics"))
                }
            }
        }
    }

    /** Date and app version recorded in a backup, in the phone's date/time style. */
    private fun backupMeta(parsed: Backup.Parsed): String? {
        val date = Backup.savedAt(parsed.created)
        val day = date?.let { android.text.format.DateFormat.getMediumDateFormat(this).format(it) }
        val time = date?.let { android.text.format.DateFormat.getTimeFormat(this).format(it) }
        val ver = parsed.appVersion?.takeIf { it.isNotBlank() }
        return when {
            day != null && time != null && ver != null ->
                trf("Saved %1\$s at %2\$s · Glint %3\$s", day, time, ver)
            day != null && time != null -> trf("Saved %1\$s at %2\$s", day, time)
            ver != null -> trf("Glint %s", ver)
            else -> null
        }
    }

    /** Applies a checked backup, then brings glows, corners and this page up to date with it. */
    private fun restore(parsed: Backup.Parsed) {
        val before = Store.all().map { it.id }
        val r = Backup.apply(parsed)
        // the backup may change appearance, contrast or language: the palette first, so every glow,
        // panel and corner built from here on uses it
        Theme.apply(this)
        GlowController.syncAll(before)
        GlowController.refreshPower()
        GlowController.refit()
        GlowController.lockChanged()
        CornerController.rebuild()
        // its hours and modes decide what may light from here on
        GlowController.moment()
        EdgeListener.rescan()
        toast(if (r.missingApps > 0) trf("Restored %1\$d glows. %2\$d of their apps aren't on this phone yet.", r.glows, r.missingApps)
              else trf("Restored %d glows", r.glows))
        // redraw this page in the restored look and language
        window.decorView.postDelayed({ if (!isFinishing) recreate() }, 300L)
    }

    /** A small "working on it" box that can't be dismissed by accident. */
    private fun busy(msg: String): android.app.Dialog {
        val row = ui.hbox()
        row.addView(android.widget.ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(C.ACCENT)
        }, lin(dp(26), dp(26), end = dp(14)))
        row.addView(ui.text(tr(msg), 15.5f, C.TEXT, F.medium))
        return Dialogs.builder(this)
            .setView(row).setCancelable(false).show()
    }

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show()

    companion object {
        private const val EXTRA = "page"
        private const val REQ_BACKUP = 41
        private const val REQ_RESTORE = 42
        private const val REQ_FOLDER = 44
        /** The title of a setting to scroll to. */
        const val FIND = "find"
        /** A page's heading, or null for places that aren't one of these pages. */
        fun title(key: String): String? = when (key) {
            "opening" -> "Opening & reading"
            "show" -> "What glows show"
            "look" -> "How glows look"
            "quiet" -> "Quiet"
            "lock" -> "Lock screen & screen off"
            "battery" -> "Battery"
            "history" -> "History"
            "backup" -> "Backup & restore"
            "diagnostics" -> "Diagnostic log"
            "access" -> "Display & accessibility"
            else -> null
        }
        internal const val REQ_DIAGNOSTICS = 43
        fun intent(c: Context, key: String) = Intent(c, SettingsActivity::class.java).putExtra(EXTRA, key)
    }
}

/** A thin gold-tinted round background for an icon that flags a problem. */
fun Ui.alertIcon(res: Int): View = android.widget.FrameLayout(c).apply {
    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x24F2B36B) }
    addView(lucide(res, 20, C.WARN), android.widget.FrameLayout.LayoutParams(c.dp(20), c.dp(20), Gravity.CENTER))
    layoutParams = lin(c.dp(40), c.dp(40))
}
