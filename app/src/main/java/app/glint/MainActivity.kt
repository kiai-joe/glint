package app.glint

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

fun Ui.wordmark(size: Float = 30f): View = hbox().apply {
    addView(android.widget.ImageView(c).apply {
        // the launcher icon, drawn with the phone's own icon shape
        setImageResource(R.mipmap.ic_launcher)
        contentDescription = null
    }, lin(c.dp(size * 1.15f), c.dp(size * 1.15f), end = c.dp(10)))
    addView(display("Glint", size))
}

/** Applies a typeface to part of a text (works on every Android version Glint supports). */
class FontSpan(private val tf: android.graphics.Typeface) : android.text.style.MetricAffectingSpan() {
    override fun updateMeasureState(p: android.text.TextPaint) { p.typeface = tf }
    override fun updateDrawState(p: android.text.TextPaint) { p.typeface = tf }
}

/** "A glint at the edge." with "glint" in gold italic (in whichever language). */
fun heroLine(): CharSequence {
    val text = tr("A glint\nat the edge.")
    val word = tr("glint")
    val s = android.text.SpannableString(text)
    val at = text.indexOf(word)
    if (at >= 0) {
        s.setSpan(FontSpan(F.displayItalic), at, at + word.length, 0)
        s.setSpan(android.text.style.ForegroundColorSpan(C.ACCENT), at, at + word.length, 0)
    }
    return s
}

class MainActivity : Page() {

    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var banner: LinearLayout
    private lateinit var litBox: LinearLayout
    private lateinit var litRow: LinearLayout
    private lateinit var litCount: TextView
    private lateinit var appsHead: LinearLayout
    private lateinit var appsCard: Card
    /** The warning the person waved away with "Not now"; it comes back next time Glint opens. */
    private var dismissed: Health.Kind? = null
    private val changed: () -> Unit = { runOnUiThread { refresh() } }
    private lateinit var cornersTab: CornersTab
    private lateinit var settingsTab: SettingsTab
    private lateinit var glowsRoot: View
    private lateinit var emptyBox: LinearLayout
    private lateinit var appActions: View
    private lateinit var holder: LinearLayout
    private lateinit var scroller: android.widget.ScrollView
    private val tabButtons = ArrayList<LinearLayout>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
        when {
            // first launch: the walkthrough, which then hands over to permissions
            !Prefs.seenWalkthrough && !Prefs.onboarded -> startActivity(Intent(this, WalkthroughActivity::class.java))
            !Prefs.onboarded -> startActivity(Intent(this, SetupActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        EdgeListener.ensureBound(this)
        Keeper.schedule(this)
        Store.addListener(changed)
        GlowController.addListener(changed)
        Corners.addListener(changed)
        CornerController.rebuild()
        refresh()
    }

    override fun onPause() {
        Store.removeListener(changed)
        GlowController.removeListener(changed)
        Corners.removeListener(changed)
        super.onPause()
    }

    private fun build() {
        val root = ui.vbox()

        // header: wordmark + status chip (tap: what Glint needs)
        val head = ui.hbox().apply { setPadding(0, dp(14), 0, dp(6)) }
        head.addView(ui.wordmark(), lin(0, WRAP, 1f))
        val chip = ui.hbox().apply {
            setPadding(dp(14), dp(8), dp(16), dp(8))
            minimumHeight = dp(40)
            background = GradientDrawable().apply { cornerRadius = dpf(30f); setColor(C.SURFACE); setStroke(dp(1), C.LINE_STRONG) }
            setOnClickListener { StatusSheet.show(this@MainActivity) }
        }
        statusDot = ui.dot(C.OK, 8).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8) }
        statusText = ui.text(tr("Ready"), 13.5f, C.DIM, F.medium)
        chip.contentDescription = tr("Status")
        chip.addView(statusDot); chip.addView(statusText)
        head.addView(chip)
        root.addView(head)

        // the most important thing that's wrong, if anything
        banner = ui.vbox()
        root.addView(banner, lin(top = dp(14)))

        // glows lit right now: one tap opens each
        litBox = ui.vbox()
        val litHead = ui.hbox().apply { setPadding(dp(4), dp(26), dp(4), dp(10)) }
        litHead.addView(ui.text(tr("Lit now").uppercase(L.locale()), 11.5f, C.DIM, F.medium).apply { letterSpacing = 0.09f }, lin(0, WRAP, 1f))
        litCount = ui.text("", 12.5f, C.DIM)
        litHead.addView(litCount)
        litBox.addView(litHead)
        litRow = ui.hbox()
        litBox.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(litRow)
        })
        root.addView(litBox)

        // apps
        appsHead = ui.vbox()
        root.addView(appsHead)
        appsCard = ui.card()
        root.addView(appsCard)
        emptyBox = ui.vbox()
        root.addView(emptyBox, lin(top = dp(18)))
        val actions = ui.hbox()
        appActions = actions
        actions.addView(ui.button("Add an app", primary = false) {
            startActivity(Intent(this, PickerActivity::class.java))
        }, lin(0, WRAP, 1f, end = dp(6)))
        actions.addView(ui.button("New group", primary = false) {
            startActivity(Intent(this, GroupActivity::class.java))
        }, lin(0, WRAP, 1f, start = dp(6)))
        root.addView(actions, lin(top = dp(12)))

        glowsRoot = root
        cornersTab = CornersTab(this)
        settingsTab = SettingsTab(this)
        holder = ui.vbox()
        scroller = scaffold(holder, footer = tabBar())
        showTab(CornerPrefs.tab)
    }

    /**
     * The floating bar at the bottom: a compact pill centred above the screen's edge, icons only.
     * The chosen tab widens to show its name beside its icon; the change animates.
     */
    private fun tabBar(): View {
        val bar = ui.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = GradientDrawable().apply { cornerRadius = dpf(34f); setColor(C.SURFACE_HI); setStroke(dp(1), C.LINE_STRONG) }
            elevation = dpf(10f)
            layoutTransition = android.animation.LayoutTransition().apply {
                enableTransitionType(android.animation.LayoutTransition.CHANGING)
                setDuration(180L)
            }
        }
        val names = listOf("Glows" to R.drawable.lc_sparkles, "Corners" to R.drawable.lc_scan, "Settings" to R.drawable.lc_settings)
        names.forEachIndexed { i, (label, icon) ->
            val item = ui.hbox().apply {
                gravity = Gravity.CENTER
                minimumWidth = dp(56)
                minimumHeight = dp(52)
                setPadding(dp(16), 0, dp(16), 0)
                addView(ui.lucide(icon, 22, C.DIM).apply { tag = "icon" })
                addView(ui.text(tr(label), 14f, C.ACCENT, F.semibold).apply {
                    tag = "label"; maxLines = 1; setPadding(dp(8), 0, 0, 0); visibility = View.GONE
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                layoutTransition = android.animation.LayoutTransition().apply { setDuration(180L) }
                setOnClickListener { if (CornerPrefs.tab != i) Haptics.click(this@MainActivity); showTab(i) }
                isClickable = true
            }
            tabButtons.add(item)
            bar.addView(item, lin(WRAP, WRAP, start = if (i == 0) 0 else dp(4)))
        }
        // centred, not stretched across the screen
        return android.widget.FrameLayout(this).apply {
            setPadding(0, dp(4), 0, dp(4))
            clipToPadding = false; clipChildren = false
            addView(bar, android.widget.FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_HORIZONTAL))
        }
    }

    private fun showTab(i: Int) {
        val tab = i.coerceIn(0, 2)
        val switching = CornerPrefs.tab != tab || holder.childCount == 0
        CornerPrefs.tab = tab
        if (switching) {
            holder.removeAllViews()
            holder.addView(when (tab) { 1 -> cornersTab.view; 2 -> settingsTab.view; else -> glowsRoot })
            if (::scroller.isInitialized) scroller.scrollTo(0, 0)
        }
        tabButtons.forEachIndexed { k, item ->
            val on = k == tab
            item.background = if (on) GradientDrawable().apply { cornerRadius = dpf(28f); setColor(0x29F6C66E) } else null
            val tint = if (on) C.ACCENT else C.DIM
            (item.findViewWithTag<View>("icon") as? android.widget.ImageView)?.setColorFilter(tint)
            item.findViewWithTag<TextView>("label")?.visibility = if (on) View.VISIBLE else View.GONE
            item.isSelected = on
            val name = item.findViewWithTag<TextView>("label")?.text ?: ""
            item.contentDescription = trf("%1\$s, tab %2\$d of %3\$d", name, k + 1, tabButtons.size) +
                if (on) ", " + tr("selected") else ""
        }
        when (tab) {
            1 -> {
                cornersTab.refresh()
                if (!CornerPrefs.seenIntro && switching && holder.isAttachedToWindow) {
                    CornerPrefs.seenIntro = true
                    startActivity(Intent(this, WalkthroughActivity::class.java).putExtra("corners", true))
                }
            }
            2 -> settingsTab.refresh()
        }
    }

    private fun refresh() {
        when (CornerPrefs.tab) {
            1 -> if (::cornersTab.isInitialized) cornersTab.refresh()
            2 -> if (::settingsTab.isInitialized) settingsTab.refresh()
        }
        val issues = Health.issues(this)
        val live = EdgeListener.connected()
        val ok = issues.isEmpty() && live && !Prefs.paused
        (statusDot.background as GradientDrawable).setColor(if (ok) C.OK else C.WARN)
        statusText.text = when {
            issues.isNotEmpty() -> trf("%d to fix", issues.size)
            Prefs.paused -> tr("Glows paused")
            !live -> tr("Connecting…")
            else -> tr("Ready")
        }
        statusText.setTextColor(if (ok) C.DIM else C.WARN)
        (statusText.parent as? View)?.contentDescription = trf("Status: %s. Show details", statusText.text)

        // warning card: the first problem, unless waved away
        banner.removeAllViews()
        val top = issues.firstOrNull { it.kind != dismissed }
        if (top != null) banner.addView(warningCard(top))

        // lit now
        val lit = GlowController.activeIds().mapNotNull { Store.get(it) }
        litBox.visibility = if (lit.isEmpty()) View.GONE else View.VISIBLE
        litRow.removeAllViews()
        var waiting = 0
        lit.forEachIndexed { i, g ->
            val n = NotifBuffer.unreadCount(g.id)
            waiting += n
            litRow.addView(litChip(g, n), lin(WRAP, WRAP, end = if (i < lit.size - 1) dp(10) else 0))
        }
        litCount.text = if (waiting > 0) trf("%d waiting", waiting) else ""

        val glows = Store.all()
        val empty = glows.isEmpty()
        appsHead.visibility = if (empty) View.GONE else View.VISIBLE
        appActions.visibility = if (empty) View.GONE else View.VISIBLE
        emptyBox.removeAllViews()
        if (empty) emptyBox.addView(EmptyGlows.build(this))
        appsHead.removeAllViews()
        appsHead.addView(ui.section(if (glows.isEmpty()) "Apps" else trf("Apps · %d", glows.size), "Add", R.drawable.lc_plus) {
            startActivity(Intent(this, PickerActivity::class.java))
        })
        appsCard.clearRows()
        appsCard.visibility = if (glows.isEmpty()) View.GONE else View.VISIBLE
        for (g in glows) appsCard.add(appRow(g))
    }

    /** "Lock-screen glows are off" style card: icon, what's wrong, and a way to fix it. */
    private fun warningCard(i: Health.Issue): View {
        val card = ui.vbox().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply { cornerRadius = dpf(22f); setColor(C.SURFACE); setStroke(dp(1), C.LINE_STRONG) }
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val top = ui.hbox().apply { gravity = Gravity.TOP }
        top.addView(ui.alertIcon(i.icon))
        val col = ui.vbox().apply { setPadding(dp(14), 0, 0, 0) }
        col.addView(ui.text(tr(i.title), 15f, C.TEXT, F.semibold))
        col.addView(ui.dim(i.body, 13.5f).apply { setPadding(0, dp(4), 0, 0) })
        top.addView(col, lin(0, WRAP, 1f))
        card.addView(top)
        val row = ui.hbox()
        row.addView(ui.button(i.action) { Health.fix(this, i) }, lin(0, WRAP, 1f, end = dp(10)))
        row.addView(ui.button("Not now", primary = false) { dismissed = i.kind; refresh() })
        card.addView(row, lin(top = dp(14)))
        return card
    }

    /** A glow that's lit: its app in a ring of the glow's colour, and how many are new. */
    private fun litChip(g: Glow, n: Int): View = ui.hbox().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(10), dp(16), dp(10))
        minimumHeight = dp(56)
        background = GradientDrawable().apply { cornerRadius = dpf(18f); setColor(C.SURFACE); setStroke(dp(1), C.LINE) }
        val ring = android.widget.FrameLayout(this@MainActivity).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(2), g.color) }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(ui.icon(g.pkgs.first(), 26))
        }
        addView(ring)
        val col = ui.vbox().apply { setPadding(dp(10), 0, 0, 0) }
        col.addView(ui.text(ui.user(g.label), 14f, C.TEXT, F.semibold))
        col.addView(ui.dim(if (n > 0) trf("%d new", n) else tr("Lit"), 12.5f))
        addView(col)
        setOnClickListener { GlowController.openPeek(g.id) }
        contentDescription = trf("%1\$s, %2\$d new. Open", ui.user(g.label), n)
    }

    private fun appRow(g: Glow): View {
        val rest = if (g.enabled) g.restText(this) else null
        val sub = if (g.group && rest == null) trf("%1\$d apps · %2\$s · %3\$s", g.pkgs.size, tr(g.animation), g.placeName())
            else if (!g.enabled) tr("Off") else if (rest != null) rest else trf("%1\$s · %2\$s", tr(g.animation), g.placeName())
        val trail = ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        trail.addView(EdgeThumb(this).apply { glow = g }, lin(dp(22), dp(38), end = dp(12)))
        val t = Toggle(this)
        t.desc = ui.user(g.label).toString()
        t.showState(g.enabled)
        t.onChange = { on ->
            g.enabled = on; Store.save(g); GlowController.glowChanged(g.id)
            if (on) EdgeListener.rescan()
        }
        trail.addView(t)
        return ui.item(null, ui.user(g.label), sub, trail, leading = ui.icon(g.pkgs.first(), 40)) {
            startActivity(EditActivity.intent(this, g.id))
        }
    }
}
