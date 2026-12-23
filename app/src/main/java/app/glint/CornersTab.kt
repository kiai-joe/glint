package app.glint

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView

/** A toggle row inside a card: title, a subtitle for on and for off, and the switch. */
fun Page.toggleItem(icon: Int?, title: String, on: String?, off: String?, read: () -> Boolean, write: (Boolean) -> Unit): View {
    val saved = read()
    val t = Toggle(this)
    t.desc = title
    t.showState(saved)
    val row = ui.item(icon, title, if (on == null) null else (if (saved) on else off), t)
    val sub: TextView? = row.findViewWithTag("sub")
    t.onChange = { v -> write(v); sub?.text = tr((if (v) on else off) ?: "") }
    row.setOnClickListener { t.performClick() }
    return row
}

/** A labelled slider inside a card; [onSet] runs when the finger lifts. */
fun Page.sliderItem(icon: Int?, title: String, min: Int, max: Int, value: Int, format: (Int) -> String,
                    onMove: ((Int) -> Unit)? = null, onSet: (Int) -> Unit): View {
    val box = ui.vbox().apply { setPadding(0, 0, 0, dp(8)) }
    // the value sits at the end of the title row
    val valueStr = format(value)
    val v = ui.text(valueStr, 14f, C.DIM, F.medium).apply { maxLines = 1 }
    box.addView(ui.item(icon, title, null, v).apply { setPadding(dp(16), dp(14), dp(16), dp(2)) })
    val s = Slider(this, min, max, value)
    s.desc = tr(title)
    s.onChange = { v.text = format(it); onMove?.invoke(it) }
    s.onRelease = { onSet(it) }
    box.addView(s, lin(start = dp(if (icon != null) 56 else 12), end = dp(4)))
    return box
}

/** The small phone on the Corners tab, with a short line at each corner that's switched on. */
class CornerPhoneView(c: Context) : View(c) {
    var lit: Set<Int> = emptySet()
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var body: LinearGradient? = null

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        body = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF17171B.toInt(), 0xFF101013.toInt(), Shader.TileMode.CLAMP)
    }

    override fun onDraw(cv: Canvas) {
        val d = context.resources.displayMetrics.density
        r.set(2 * d, 2 * d, width - 2 * d, height - 2 * d)
        p.style = Paint.Style.FILL; p.shader = body
        cv.drawRoundRect(r, 18 * d, 18 * d, p)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = C.LINE_STRONG
        cv.drawRoundRect(r, 18 * d, 18 * d, p)
        p.style = Paint.Style.FILL; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 3 * d
        for (id in Corners.IDS) {
            val c = Corners.get(id)
            p.color = if (id in lit) C.ACCENT else C.FAINT
            val x = if (Corners.isLeft(id)) r.left else r.right
            val len = (c.length * r.height()).coerceAtLeast(14 * d)
            val y0 = if (Corners.isTop(id)) r.top + c.offset * r.height() + 6 * d else r.bottom - c.offset * r.height() - 6 * d - len
            cv.drawLine(x, y0, x, y0 + len, p)
        }
    }
}

/** The Corners tab on the home screen. */
class CornersTab(private val a: Page) {
    private val ui = a.ui
    val view: LinearLayout = ui.vbox()
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var mainTitle: TextView
    private lateinit var mainSub: TextView
    private lateinit var mainToggle: Toggle
    private lateinit var pauseBtn: TextView
    private lateinit var warnBox: LinearLayout
    private lateinit var phone: CornerPhoneView
    private lateinit var grid: GridLayout
    private lateinit var offSub: TextView

    init { build() }

    private fun dp(v: Int) = a.dp(v)

    private fun build() {
        val root = view
        val head = ui.hbox().apply { setPadding(0, dp(14), 0, dp(6)) }
        head.addView(ui.wordmark(), lin(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val chip = ui.hbox().apply {
            setPadding(dp(14), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply { cornerRadius = a.dpf(30f); setColor(C.SURFACE); setStroke(dp(1), C.LINE_STRONG) }
        }
        statusDot = ui.dot(C.OK, 8).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8) }
        statusText = ui.text("", 13.5f, C.DIM, F.medium)
        chip.addView(statusDot); chip.addView(statusText)
        head.addView(chip)
        root.addView(head)

        root.addView(ui.display(tr("Your corners, turned into controls."), 30f).apply { markHeading() }, lin(top = dp(22)))

        // on/off and pause
        val card = ui.vbox().apply {
            background = GradientDrawable().apply { cornerRadius = a.dpf(22f); setColor(C.SURFACE) }
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val top = ui.hbox()
        val col = ui.vbox()
        mainTitle = ui.text("", 16.5f, C.TEXT, F.semibold)
        mainSub = ui.dim("", 13f).apply { setPadding(0, dp(3), 0, 0) }
        col.addView(mainTitle); col.addView(mainSub)
        top.addView(col, lin(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        mainToggle = Toggle(a).apply { desc = tr("Corners") }
        mainToggle.onChange = { on ->
            CornerPrefs.on = on
            if (on) CornerPrefs.paused = false
            if (on && !GlowController.canDraw()) a.startActivity(Intent(a, PermissionsActivity::class.java))
            CornerController.rebuild(); refresh()
        }
        top.addView(mainToggle)
        card.addView(top)
        pauseBtn = ui.button("Pause for now", primary = false, iconRes = R.drawable.lc_pause_corner) {
            CornerPrefs.paused = !CornerPrefs.paused
            CornerController.rebuild(); refresh()
        }.apply { setPadding(dp(16), dp(12), dp(16), dp(12)); textSize = 14f }
        card.addView(pauseBtn, lin(top = dp(14)))
        root.addView(card, lin(top = dp(24)))

        warnBox = ui.vbox()
        root.addView(warnBox)

        phone = CornerPhoneView(a)
        val pw = (a.resources.displayMetrics.widthPixels * 0.26f).toInt()
        root.addView(phone, lin(pw, (pw * 1.85f).toInt(), top = dp(24), bottom = dp(8)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        grid = GridLayout(a).apply { columnCount = 2 }
        root.addView(grid, lin(top = dp(10)))

        // hints
        root.addView(ui.section("Corner hints"))
        val h = ui.card()
        h.add(a.toggleItem(R.drawable.lc_corner, "Show corner hints", "A thin line where each corner starts", "No lines. The corners still work.",
            read = { CornerPrefs.hints }, write = { CornerPrefs.hints = it; CornerController.rebuild() }))
        h.add(swatchRow())
        h.add(a.sliderItem(R.drawable.lc_sun, "Hint opacity", 10, 100, CornerPrefs.hintAlpha, { "$it%" }) {
            CornerPrefs.hintAlpha = it; CornerController.rebuild()
        })
        root.addView(h)

        // behaviour
        root.addView(ui.section("How corners behave"))
        val b = ui.card()
        b.add(a.toggleItem(R.drawable.lc_moon, "Extra dim", "Slide brightness below 0 to go darker than your phone allows",
            "Brightness stops at 0", read = { CornerPrefs.extraDim }, write = { CornerPrefs.extraDim = it }))
        // sideways and chosen apps, together: both are times corners get out of the way
        val off = ui.item(R.drawable.lc_pause_corner, "Step aside", "", ui.chevron()) {
            a.startActivity(CornerChooseActivity.intent(a, CornerChooseActivity.OFF_APPS, -1))
        }
        offSub = off.findViewWithTag("sub")
        b.add(off)
        b.add(a.toggleItem(R.drawable.lc_zap, "Haptic ticks", "A light tick for each step on the ruler", "No ticks",
            read = { CornerPrefs.haptics }, write = { CornerPrefs.haptics = it }))
        root.addView(b)

        root.addView(ui.section("Help"))
        val help = ui.hbox()
        help.addView(ui.button("Calibrate", primary = false, iconRes = R.drawable.lc_scan) {
            a.startActivity(Intent(a, CalibrateActivity::class.java))
        }.apply { contentDescription = tr("Calibrate corners, for when Back takes your swipe instead") }, lin(0, WRAP, 1f, end = dp(6)))
        help.addView(ui.button("Take the tour", primary = false, iconRes = R.drawable.lc_info) {
            a.startActivity(Intent(a, WalkthroughActivity::class.java).putExtra("corners", true))
        }, lin(0, WRAP, 1f, start = dp(6)))
        root.addView(help)
        val lockNote = ui.hbox().apply { gravity = Gravity.TOP; setPadding(dp(4), dp(16), dp(4), 0) }
        lockNote.addView(ui.lucide(R.drawable.lc_lock, 16, C.DIM))
        lockNote.addView(ui.dim("Corners never show while the phone is locked, so nobody can open apps or change settings on a locked phone.", 13f)
            .apply { setPadding(dp(10), 0, 0, 0) }, lin(0, WRAP, 1f))
        root.addView(lockNote)
    }

    private fun swatchRow(): View {
        val r = ui.hbox().apply { setPadding(dp(16), dp(14), dp(16), dp(14)); minimumHeight = dp(60) }
        r.addView(ui.text(tr("Hint colour"), 15.5f, C.TEXT, F.medium), lin(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val dots = ArrayList<View>()
        fun paint() {
            dots.forEachIndexed { i, v ->
                (v.background as GradientDrawable).setStroke(if (i == CornerPrefs.hintColor) dp(2) else 0, C.TEXT)
            }
        }
        Corners.HINT_COLORS.forEachIndexed { i, col ->
            val v = View(a).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col) }
                contentDescription = trf("Colour %d", i + 1)
                setOnClickListener { CornerPrefs.hintColor = i; paint(); CornerController.rebuild() }
            }
            dots.add(v)
            r.addView(v, lin(dp(28), dp(28), start = dp(10)))
        }
        paint()
        return r
    }

    private fun tile(c: Corners.Corner): View {
        val box = ui.vbox().apply {
            background = GradientDrawable().apply { cornerRadius = a.dpf(18f); setColor(C.SURFACE) }
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setOnClickListener { a.startActivity(CornerEditActivity.intent(a, c.id)) }
        }
        val top = ui.hbox()
        top.addView(ui.lucide(cornerIcon(c.act.icon), 22, if (c.enabled) C.TEXT else C.DIM), lin(dp(22), dp(22)))
        top.addView(View(a), lin(0, 1, 1f))
        val t = Toggle(a).apply { desc = tr(Corners.name(c.id)) }
        t.showState(c.enabled)
        t.onChange = { on -> Corners.save(Corners.get(c.id).copy(enabled = on)) }
        top.addView(t)
        box.addView(top)
        box.addView(ui.text(tr(Corners.name(c.id)), 14.5f, if (c.enabled) C.TEXT else C.DIM, F.semibold), lin(top = dp(14)))
        box.addView(ui.dim(if (c.enabled) tr(c.act.title) else trf("Off · %s", tr(c.act.title)), 12.5f), lin(top = dp(2)))
        return box
    }

    fun refresh() {
        val reason = CornerController.hiddenReason()
        val on = CornerPrefs.on
        mainToggle.showState(on)
        mainTitle.text = tr(when {
            !on -> "Corners are off"
            CornerPrefs.paused -> "Corners are paused"
            else -> "Corners are on"
        })
        mainSub.text = tr(when {
            !on -> "Turn them on to swipe in from the edges."
            CornerPrefs.paused -> "Nothing happens at the edges until you resume."
            else -> "Swipe in from any lit corner. Hidden on the lock screen."
        })
        pauseBtn.visibility = if (on) View.VISIBLE else View.GONE
        pauseBtn.text = tr(if (CornerPrefs.paused) "Resume" else "Pause for now")
        val ok = on && reason == null
        (statusDot.background as GradientDrawable).setColor(if (ok) C.OK else if (!on || CornerPrefs.paused) C.FAINT else C.WARN)
        statusText.text = tr(when {
            !on -> "Off"
            CornerPrefs.paused -> "Paused"
            reason == "draw" -> "Set up"
            reason == "app" -> "Resting"
            else -> "Ready"
        })

        // permissions an enabled corner needs
        warnBox.removeAllViews()
        val needs = LinkedHashSet<String>()
        if (on && !GlowController.canDraw()) needs.add("draw")
        for (c in Corners.all()) if (c.enabled) {
            CornerActions.needs(c.act)?.let { needs.add(it) }
            for (g in listOf(c.tap, c.hold)) Corners.Tool.of(g.removePrefix("tool:"))?.let { t -> CornerActions.needs(t)?.let { needs.add(it) } }
            if (c.act == Corners.Act.TOOLS) for (id in c.tools) Corners.Tool.of(id)?.let { t -> CornerActions.needs(t)?.let { needs.add(it) } }
            if (c.act.volume && (c.act == Corners.Act.RING || c.act == Corners.Act.NOTIF)) needs.add("dnd")
        }
        needs.removeAll { it != "draw" && CornerActions.granted(it, a) }
        if (on && needs.isNotEmpty()) {
            warnBox.addView(ui.section("Permissions for corners"))
            val k = ui.card()
            for (n in needs) {
                val (title, sub) = when (n) {
                    "draw" -> "Draw over other apps" to "Corners are drawn the same way as glows."
                    "settings" -> "Modify system settings" to "For brightness, screen timeout and auto-rotate. Glint changes only those."
                    else -> "Do Not Disturb access" to "For Do Not Disturb, Sound mode, and ring or notification volume while Do Not Disturb is on."
                }
                val act = ui.text(tr("Allow"), 14f, C.WARN, F.medium).apply { setPadding(dp(10), 0, dp(4), 0) }
                k.add(ui.item(R.drawable.lc_shield_check, title, sub, ui.hbox().apply { addView(act); addView(ui.chevron()) }) {
                    val i = when (n) {
                        "draw" -> Intent(a, PermissionsActivity::class.java)
                        "settings" -> CornerActions.writeSettingsIntent(a)
                        else -> CornerActions.dndIntent()
                    }
                    runCatching { a.startActivity(i) }
                })
            }
            warnBox.addView(k)
        }

        phone.lit = Corners.all().filter { it.enabled && on }.map { it.id }.toSet()
        grid.removeAllViews()
        val gap = dp(10)
        for ((i, c) in Corners.all().withIndex()) {
            val lp = GridLayout.LayoutParams(GridLayout.spec(i / 2), GridLayout.spec(i % 2, 1f)).apply {
                width = 0
                setMargins(if (i % 2 == 0) 0 else gap / 2, if (i < 2) 0 else gap, if (i % 2 == 0) gap / 2 else 0, 0)
            }
            grid.addView(tile(c), lp)
        }

        val apps = CornerPrefs.offApps.filter { Apps.installed(it) }
        val parts = ArrayList<String>()
        if (CornerPrefs.restLandscape) parts.add(tr("While sideways"))
        if (apps.isNotEmpty()) parts.add(trf(if (apps.size == 1) "in %d app" else "in %d apps", apps.size))
        offSub.text = when {
            apps.isNotEmpty() && !Quiet.hasAccess(a) -> tr("Needs usage access to work. Tap to allow it.")
            parts.isEmpty() -> tr("Never. Tap to rest corners sideways or in chosen apps.")
            else -> parts.joinToString(" · ").replaceFirstChar { it.uppercase(L.locale()) }
        }
        offSub.setTextColor(if (apps.isNotEmpty() && !Quiet.hasAccess(a)) C.WARN else C.DIM)
    }
}
