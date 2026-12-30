package app.glint

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot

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

/**
 * The small phone on the Corners tab, with a short line at each corner. When [interactive],
 * a strip can be dragged along its edge or resized from either handle, and tapped to edit.
 */
class CornerPhoneView(c: Context) : View(c) {
    var lit: Set<Int> = emptySet()
        set(v) { field = v; invalidate() }
    var interactive = false
        set(v) { field = v; isClickable = v; invalidate() }
    var onCornerTapped: ((Int) -> Unit)? = null
    var onCornerMoved: ((Int, Float, Float) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val dash = DashPathEffect(floatArrayOf(
        4 * context.resources.displayMetrics.density, 4 * context.resources.displayMetrics.density
    ), 0f)
    private var body: LinearGradient? = null

    private var dragId = -1
    private var dragMode = 0 // 1 body, 2 top end, 3 bottom end
    private var dragged = false
    private var downX = 0f; private var downY = 0f
    private var startOffset = 0f; private var startLength = 0f
    private var curOffset = 0f; private var curLength = 0f
    private var origTop = 0f; private var origBottom = 0f

    init { isClickable = false }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        body = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF17171B.toInt(), 0xFF101013.toInt(), Shader.TileMode.CLAMP)
    }

    private fun rect(d: Float): Float {
        r.set(2 * d, 2 * d, width - 2 * d, height - 2 * d)
        return d
    }

    /** [x, top, bottom] of a corner's strip in this view. */
    private fun geom(c: Corners.Corner, d: Float): FloatArray {
        val pad = 6 * d
        val off = if (c.id == dragId) curOffset else c.offset
        val lenFrac = if (c.id == dragId) curLength else c.length
        val len = (lenFrac * r.height()).coerceAtLeast(14 * d)
        val x = if (Corners.isLeft(c.id)) r.left + 3 * d else r.right - 3 * d
        val top = if (Corners.isTop(c.id)) r.top + pad + off * r.height() else r.bottom - pad - off * r.height() - len
        return floatArrayOf(x, top, top + len)
    }

    override fun onDraw(cv: Canvas) {
        val d = rect(context.resources.displayMetrics.density)
        p.style = Paint.Style.FILL; p.shader = body
        cv.drawRoundRect(r, 18 * d, 18 * d, p)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = D.LINE_STRONG
        cv.drawRoundRect(r, 18 * d, 18 * d, p)
        for (id in Corners.IDS) {
            val c = Corners.get(id)
            val g = geom(c, d)
            val x = g[0]; val top = g[1]; val bottom = g[2]
            val on = id in lit
            p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = (if (c.enabled) 3f else 2f) * d
            p.color = if (on) D.ACCENT else D.FAINT
            p.pathEffect = if (c.enabled) null else dash
            cv.drawLine(x, top, x, bottom, p)
            p.pathEffect = null
            if (interactive) {
                val hr = 5f * d
                for (y in floatArrayOf(top, bottom)) {
                    p.style = Paint.Style.FILL; p.color = 0xFF17171B.toInt()
                    cv.drawCircle(x, y, hr, p)
                    p.style = Paint.Style.STROKE; p.strokeWidth = 1.7f * d
                    p.color = if (on || id == dragId) D.ACCENT else D.FAINT
                    cv.drawCircle(x, y, hr, p)
                }
                if (id == dragId) {
                    p.style = Paint.Style.FILL; p.color = D.ACCENT
                    cv.drawCircle(x, (top + bottom) / 2f, 2.5f * d, p)
                }
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) return false
        val d = rect(context.resources.displayMetrics.density)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragId = -1; dragMode = 0; dragged = false
                downX = e.x; downY = e.y
                val handleR = 18 * d
                val stripR = 22 * d
                var bestDist = Float.MAX_VALUE
                for (id in Corners.IDS) {
                    val c = Corners.get(id)
                    val g = geom(c, d)
                    val x = g[0]; val top = g[1]; val bottom = g[2]
                    val dTop = hypot(e.x - x, e.y - top)
                    val dBottom = hypot(e.x - x, e.y - bottom)
                    if (dTop <= handleR && dTop < bestDist) {
                        bestDist = dTop; dragId = id; dragMode = 2
                    }
                    if (dBottom <= handleR && dBottom < bestDist) {
                        bestDist = dBottom; dragId = id; dragMode = 3
                    }
                    if (abs(e.x - x) <= stripR && e.y in (top - 8 * d)..(bottom + 8 * d)) {
                        val dist = abs(e.x - x) + 10 * d
                        if (dist < bestDist) {
                            bestDist = dist; dragId = id; dragMode = 1
                        }
                    }
                }
                if (dragId >= 0) {
                    val c = Corners.get(dragId)
                    startOffset = c.offset; startLength = c.length
                    curOffset = c.offset; curLength = c.length
                    val g = geom(c, d)
                    origTop = g[1]; origBottom = g[2]
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragId < 0) return false
                val dx = e.x - downX; val dy = e.y - downY
                if (!dragged && abs(dx) + abs(dy) > 8 * d) dragged = true
                if (!dragged) return true
                val c = Corners.get(dragId)
                val h = r.height().coerceAtLeast(1f)
                val pad = 6 * d
                val minLen = 0.02f; val maxLen = 0.25f; val maxOff = 0.45f
                val minPx = (minLen * h).coerceAtLeast(14 * d)
                val maxPx = maxLen * h
                if (dragMode == 1) {
                    val delta = if (Corners.isTop(c.id)) dy / h else -dy / h
                    curOffset = (startOffset + delta).coerceIn(0f, maxOff)
                    curLength = startLength
                } else if (Corners.isTop(c.id)) {
                    if (dragMode == 2) {
                        val lo = maxOf(r.top + pad, origBottom - maxPx)
                        val hi = minOf(origBottom - minPx, r.top + pad + maxOff * h)
                        val newTop = (origTop + dy).coerceIn(lo, hi)
                        curOffset = ((newTop - (r.top + pad)) / h).coerceIn(0f, maxOff)
                        curLength = ((origBottom - newTop) / h).coerceIn(minLen, maxLen)
                    } else {
                        val lo = origTop + minPx
                        val hi = minOf(r.bottom - pad, origTop + maxPx)
                        val newBottom = (origBottom + dy).coerceIn(lo, hi)
                        curOffset = startOffset
                        curLength = ((newBottom - origTop) / h).coerceIn(minLen, maxLen)
                    }
                } else {
                    if (dragMode == 2) {
                        val lo = maxOf(r.top + pad, origBottom - maxPx)
                        val hi = origBottom - minPx
                        val newTop = (origTop + dy).coerceIn(lo, hi)
                        curOffset = startOffset
                        curLength = ((origBottom - newTop) / h).coerceIn(minLen, maxLen)
                    } else {
                        val lo = maxOf(origTop + minPx, r.bottom - pad - maxOff * h)
                        val hi = minOf(r.bottom - pad, origTop + maxPx)
                        val newBottom = (origBottom + dy).coerceIn(lo, hi)
                        curOffset = ((r.bottom - pad - newBottom) / h).coerceIn(0f, maxOff)
                        curLength = ((newBottom - origTop) / h).coerceIn(minLen, maxLen)
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragId < 0) return false
                val id = dragId
                val moved = dragged
                val off = curOffset; val len = curLength
                dragId = -1; dragMode = 0; dragged = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (moved) onCornerMoved?.invoke(id, off, len)
                else { performClick(); onCornerTapped?.invoke(id) }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragId = -1; dragMode = 0; dragged = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
        }
        return dragId >= 0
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
    private lateinit var resumeSub: TextView
    private lateinit var stopsSubs: Array<TextView>
    private lateinit var profilesCard: LinearLayout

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
            if (on) CornerPrefs.clearPause()
            if (on && !GlowController.canDraw()) a.startActivity(Intent(a, PermissionsActivity::class.java))
            CornerController.rebuild(); refresh()
        }
        top.addView(mainToggle)
        card.addView(top)
        pauseBtn = ui.button("Pause for now", primary = false, iconRes = R.drawable.lc_pause_corner) {
            if (CornerPrefs.paused) { CornerPrefs.clearPause(); CornerController.rebuild(); refresh() }
            else choosePause()
        }.apply { setPadding(dp(16), dp(12), dp(16), dp(12)); textSize = 14f }
        card.addView(pauseBtn, lin(top = dp(14)))
        root.addView(card, lin(top = dp(24)))

        warnBox = ui.vbox()
        root.addView(warnBox)

        phone = CornerPhoneView(a).apply {
            interactive = true
            contentDescription = tr("Phone preview. Drag a corner strip to move or resize it, or tap to edit.")
            onCornerTapped = { id -> a.startActivity(CornerEditActivity.intent(a, id)) }
            onCornerMoved = { id, offset, length ->
                Corners.save(Corners.get(id).copy(offset = offset, length = length))
            }
        }
        val pw = (a.resources.displayMetrics.widthPixels * 0.26f).toInt()
        root.addView(phone, lin(pw, (pw * 1.85f).toInt(), top = dp(24), bottom = dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        root.addView(ui.dim("Drag a strip to move it, drag its handles to resize it, or tap a strip to edit that corner.", 12.5f)
            .apply { gravity = Gravity.CENTER_HORIZONTAL }, lin(top = dp(4)))

        grid = GridLayout(a).apply { columnCount = 2 }
        root.addView(grid, lin(top = dp(14)))

        // quick presets
        root.addView(ui.section("Quick presets"))
        val presets = ui.hbox().apply { layoutParams = FrameLayout.LayoutParams(WRAP, WRAP) }
        val presetScroll = android.widget.HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(presets)
        }
        val presetIcons = mapOf(
            Corners.Preset.RIGHT to R.drawable.lc_phone,
            Corners.Preset.LEFT to R.drawable.lc_phone,
            Corners.Preset.BACK_SAFE to R.drawable.lc_undo_2,
            Corners.Preset.MUSIC to R.drawable.lc_play,
            Corners.Preset.MINIMAL to R.drawable.lc_corner
        )
        for (p in Corners.Preset.values()) {
            presets.addView(ui.chipButton(tr(p.title), presetIcons[p]) { confirmPreset(p) },
                lin(WRAP, WRAP, end = dp(8)))
        }
        root.addView(presetScroll)

        // whole-layout tools
        val lay = ui.card()
        lay.add(ui.item(R.drawable.lc_rotate_cw_square, "Mirror left and right",
            "Swaps the left corners with the right ones, for the other hand.", ui.chevron()) { confirmMirror() })
        lay.add(ui.item(R.drawable.lc_undo_2, "Reset all corners",
            "Back to the starting setup. Hints, Step aside and other settings stay as they are.", ui.chevron()) { confirmResetAll() })
        root.addView(lay, lin(top = dp(12)))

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

        // which values the rulers stop on
        root.addView(ui.section("Ruler stops"))
        val st = ui.card()
        val stopRows = listOf(
            Triple(R.drawable.lc_timer, "Timer lengths", 0),
            Triple(R.drawable.lc_timeout, "Screen timeouts", 1),
            Triple(R.drawable.lc_volume, "Volume steps", 2)
        )
        val subs = ArrayList<TextView>()
        for ((icon, title, kind) in stopRows) {
            val row = ui.item(icon, title, "", ui.chevron()) { chooseStops(kind) }
            subs.add(row.findViewWithTag("sub"))
            st.add(row)
        }
        stopsSubs = subs.toTypedArray()
        root.addView(st)

        // different swipe actions while a chosen app is open
        root.addView(ui.section("App profiles"))
        root.addView(ui.dim("While one of these apps is open, its corners switch to the actions you pick. Everywhere else they work as usual.", 13.5f),
            lin(bottom = dp(10), start = dp(4)))
        profilesCard = ui.card()
        root.addView(profilesCard)

        // automatic ways out of a pause
        root.addView(ui.section("While paused"))
        val p = ui.card()
        p.add(a.toggleItem(R.drawable.lc_battery_charging, "Resume while charging",
            "Corners come back as soon as the phone is plugged in", "Stay paused while charging",
            read = { CornerPrefs.resumeCharging }, write = {
                CornerPrefs.resumeCharging = it; CornerController.rebuild(); refresh()
            }))
        p.add(a.toggleItem(R.drawable.lc_phone, "Resume after a call",
            "Corners come back when a call ends", "Stay paused after calls",
            read = { CornerPrefs.resumeAfterCall }, write = {
                CornerPrefs.resumeAfterCall = it; CornerController.rebuild(); refresh()
            }))
        val resumeRow = ui.item(R.drawable.lc_grid, "Resume in chosen apps", "", ui.chevron()) {
            a.startActivity(CornerChooseActivity.intent(a, CornerChooseActivity.RESUME_APPS, -1))
        }
        resumeSub = resumeRow.findViewWithTag("sub")
        p.add(resumeRow)
        root.addView(p)

        root.addView(ui.section("Help"))
        val help = ui.hbox()
        help.addView(ui.button("Calibrate", primary = false, iconRes = R.drawable.lc_scan) {
            a.startActivity(Intent(a, CalibrateActivity::class.java))
        }.apply { contentDescription = tr("Calibrate corners, for when Back takes your swipe instead") }, lin(0, WRAP, 1f, end = dp(6)))
        help.addView(ui.button("Take the tour", primary = false, iconRes = R.drawable.lc_info) {
            a.startActivity(Intent(a, WalkthroughActivity::class.java).putExtra("corners", true))
        }, lin(0, WRAP, 1f, start = dp(6)))
        root.addView(help)
        val lockRow = ui.hbox().apply { gravity = Gravity.TOP; setPadding(dp(4), dp(16), dp(4), 0) }
        lockRow.addView(ui.lucide(R.drawable.lc_lock, 16, C.DIM))
        val lockNote = ui.dim("Corners never show while the phone is locked, so nobody can open apps or change settings on a locked phone.", 13f)
            .apply { setPadding(dp(10), 0, 0, 0) }
        lockRow.addView(lockNote, lin(0, WRAP, 1f))
        root.addView(lockRow)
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
        // what the picker shows, in its order
        val order = pickerOrder(c)
        if (order.isNotEmpty()) box.addView(ui.text(order, 11.5f, C.TEXT, F.medium).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        }, lin(top = dp(6)))
        val summary = gestureSummary(c)
        if (summary.isNotEmpty()) box.addView(ui.dim(summary, 11.5f), lin(top = dp(6)))
        // permissions it still needs, on the tile itself
        val miss = CornerActions.needsFor(c).filter { !CornerActions.granted(it, a) }
        if (c.enabled && miss.isNotEmpty()) box.addView(ui.text(
            trf("Needs %s", miss.joinToString(", ") { tr(CornerActions.permissionTitle(it)) }), 11.5f, C.WARN, F.medium),
            lin(top = dp(6)))
        box.contentDescription = listOf(tr(Corners.name(c.id)),
            if (c.enabled) tr(c.act.title) else trf("Off · %s", tr(c.act.title)), order, summary,
            if (c.enabled && miss.isNotEmpty()) trf("Needs %s", miss.joinToString(", ") { tr(CornerActions.permissionTitle(it)) }) else "")
            .filter { it.isNotEmpty() }.joinToString(". ")
        box.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, tr("Edit")))
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                    R.id.glint_toggle_corner, tr(if (c.enabled) "Turn off" else "Turn on")))
            }
            override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                if (action == R.id.glint_toggle_corner) {
                    Corners.save(Corners.get(c.id).copy(enabled = !Corners.get(c.id).enabled))
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        }
        return box
    }

    /** "1 WhatsApp · 2 Camera · 3 Maps …" for picker corners, in the order the picker shows them. */
    private fun pickerOrder(c: Corners.Corner): String {
        val names = when (c.act) {
            Corners.Act.APPS -> c.apps.filter { Apps.installed(it) }.map { Apps.label(it) }
            Corners.Act.TOOLS -> c.tools.mapNotNull { Corners.Tool.of(it) }.map { tr(it.title) }
            Corners.Act.SPEED -> c.contacts.map { it.name }
            else -> emptyList()
        }
        if (names.isEmpty()) return ""
        return names.take(4).mapIndexed { i, n -> "${i + 1} $n" }.joinToString(" · ") + if (names.size > 4) " …" else ""
    }

    private fun gestureSummary(c: Corners.Corner): String {
        val parts = ArrayList<String>()
        if (c.tap != "none") parts.add(tr("Tap") + ": " + tr(Corners.gestureTitle(c.tap)))
        if (c.hold != "none") parts.add(tr("Hold") + ": " + tr(Corners.gestureTitle(c.hold)))
        if (c.doubleTap != "none") parts.add(tr("Double-tap") + ": " + tr(Corners.gestureTitle(c.doubleTap)))
        if (c.swipeUp != "none") parts.add(tr("Up") + ": " + tr(Corners.gestureTitle(c.swipeUp)))
        if (c.swipeDown != "none") parts.add(tr("Down") + ": " + tr(Corners.gestureTitle(c.swipeDown)))
        return parts.joinToString(" · ")
    }

    private fun confirmMirror() {
        Dialogs.builder(a)
            .setTitle(tr("Mirror left and right?"))
            .setMessage(tr("Top left swaps with top right, and bottom left with bottom right. Each keeps its apps, tools and gestures."))
            .setPositiveButton(tr("Mirror")) { d, _ ->
                d.dismiss()
                Corners.saveAll(Corners.mirror(Corners.all()))
                refresh()
                android.widget.Toast.makeText(a, tr("Corners mirrored"), android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun confirmResetAll() {
        Dialogs.builder(a)
            .setTitle(tr("Reset all corners?"))
            .setMessage(tr("All four corners go back to their starting actions, gestures and positions, and lose the apps, tools and contacts picked for them. This can't be undone."))
            .setPositiveButton(tr("Reset all")) { d, _ ->
                d.dismiss()
                Corners.resetAll()
                refresh()
                android.widget.Toast.makeText(a, tr("All corners reset"), android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    /** 0 timer lengths, 1 screen timeouts, 2 volume steps. */
    private fun stopPool(kind: Int): IntArray = when (kind) {
        0 -> Corners.TIMER_OPTIONS; 1 -> Corners.TIMEOUT_OPTIONS; else -> Corners.VOLUME_OPTIONS
    }
    private fun stopLabel(kind: Int, v: Int): String = when (kind) {
        0 -> CornerActions.minutesLabel(v); 1 -> CornerActions.secondsLabel(v); else -> "$v%"
    }
    private fun currentStops(kind: Int): List<Int> = when (kind) {
        0 -> CornerPrefs.timerStops; 1 -> CornerPrefs.timeoutStops; else -> CornerPrefs.volumeStops
    }

    private fun chooseStops(kind: Int) {
        val pool = stopPool(kind)
        val now = currentStops(kind).toSet()
        val picked = BooleanArray(pool.size) { pool[it] in now }
        val labels = pool.map { stopLabel(kind, it) }.toTypedArray()
        Dialogs.builder(a)
            .setTitle(tr(when (kind) { 0 -> "Timer lengths"; 1 -> "Screen timeouts"; else -> "Volume steps" }))
            .setMessage(tr("Pick the values the ruler stops on. Keep at least two."))
            .setMultiChoiceItems(labels, picked, null)
            .setPositiveButton(tr("Save")) { d, _ ->
                val list = pool.filterIndexed { i, _ -> picked[i] }
                if (list.size < 2) {
                    android.widget.Toast.makeText(a, tr("Pick at least two stops"), android.widget.Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                d.dismiss()
                when (kind) { 0 -> CornerPrefs.timerStops = list; 1 -> CornerPrefs.timeoutStops = list; else -> CornerPrefs.volumeStops = list }
                Corners.changed()
                refresh()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun stopsSummary(kind: Int): String {
        val list = currentStops(kind)
        val all = list.size == stopPool(kind).size
        val shown = list.take(5).joinToString(" · ") { stopLabel(kind, it) } + if (list.size > 5) " …" else ""
        return if (all) trf("All %d · %s", list.size, shown) else shown
    }

    private fun fillProfiles() {
        profilesCard.removeAllViews()
        val list = CornerPrefs.profiles.filter { Apps.installed(it.pkg) }
        for (p in list) {
            val parts = p.acts.entries.sortedBy { it.key }.map { (id, act) -> tr(Corners.name(id)) + ": " + tr(act.title) }
            profilesCard.addView(ui.item(null, ui.user(Apps.label(p.pkg)), parts.joinToString(" · "), ui.chevron(),
                leading = ui.icon(p.pkg, 36)) {
                a.startActivity(CornerProfileActivity.intent(a, p.pkg))
            })
        }
        if (list.isNotEmpty() && !Quiet.hasAccess(a)) {
            val row = ui.item(R.drawable.lc_shield_check, "Allow usage access",
                needsLine(tr("Profiles switch only when Glint can tell which app is open."), "usage"), ui.chevron()) {
                runCatching { a.startActivity(Quiet.settingsIntent()) }
            }
            profilesCard.addView(row)
        }
        profilesCard.addView(ui.vbox().apply {
            setPadding(dp(16), if (list.isEmpty()) dp(16) else dp(4), dp(16), dp(16))
            if (list.isEmpty()) addView(ui.dim("No app profiles yet. For example, give Maps' corners media volume, or Camera's corners quick tools.", 13f),
                lin(bottom = dp(12)))
            addView(ui.button("Add app profile", primary = false, iconRes = R.drawable.lc_plus) { addProfile() })
        })
    }

    private fun addProfile() {
        val have = CornerPrefs.profiles.map { it.pkg }.toSet()
        val apps = Apps.launchable().filter { it.pkg != a.packageName && it.pkg !in have }
        if (apps.isEmpty()) return
        Dialogs.builder(a)
            .setTitle(tr("Profile for which app?"))
            .setItems(apps.map { ui.user(it.label) }.toTypedArray()) { d, which ->
                d.dismiss()
                a.startActivity(CornerProfileActivity.intent(a, apps[which].pkg))
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun choosePause() {
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        labels.add(tr("Pause for 15 minutes")); actions.add { CornerPrefs.pauseUntil(System.currentTimeMillis() + 15 * 60_000L) }
        labels.add(tr("Pause for 1 hour")); actions.add { CornerPrefs.pauseUntil(System.currentTimeMillis() + 60 * 60_000L) }
        labels.add(tr("Until morning")); actions.add { CornerPrefs.pauseUntil(Rules.nextMorning()) }
        labels.add(tr("Until next unlock")); actions.add { CornerPrefs.pauseUntil(CornerPrefs.PAUSE_UNLOCK) }
        labels.add(tr("Until I resume")); actions.add { CornerPrefs.pauseUntil(0L) }
        Dialogs.builder(a)
            .setTitle(tr("Pause corners"))
            .setMessage(tr("Choose how long corners should stay out of the way."))
            .setSingleChoiceItems(labels.toTypedArray(), -1) { d, which ->
                actions[which].invoke()
                d.dismiss()
                CornerController.rebuild(); refresh()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun confirmPreset(p: Corners.Preset) {
        Dialogs.builder(a)
            .setTitle(tr(p.title))
            .setMessage(tr("This changes all four corners at once. Apps and contacts you picked are kept."))
            .setPositiveButton(tr("Apply")) { d, _ ->
                d.dismiss()
                Corners.saveAll(Corners.preset(p))
                refresh()
                android.widget.Toast.makeText(a, trf("%s preset applied", tr(p.title)), android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    fun refresh() {
        if (CornerPrefs.settlePause(a)) CornerController.rebuild()
        val reason = CornerController.hiddenReason()
        val on = CornerPrefs.on
        val paused = CornerPrefs.paused
        mainToggle.showState(on)
        mainTitle.text = tr(when {
            !on -> "Corners are off"
            paused -> "Corners are paused"
            else -> "Corners are on"
        })
        mainSub.text = when {
            !on -> tr("Turn them on to swipe in from the edges.")
            paused -> CornerPrefs.pauseLabel(a) + " · " + tr("Nothing happens at the edges until you resume.")
            else -> tr("Swipe in from any lit corner. Hidden on the lock screen.")
        }
        pauseBtn.visibility = if (on) View.VISIBLE else View.GONE
        pauseBtn.text = tr(if (paused) "Resume" else "Pause for now")
        val ok = on && reason == null
        (statusDot.background as GradientDrawable).setColor(if (ok) C.OK else if (!on || paused) C.FAINT else C.WARN)
        statusText.text = tr(when {
            !on -> "Off"
            paused -> "Paused"
            reason == "draw" -> "Set up"
            reason == "app" || reason == "call" || reason == "keyboard" || reason == "fullscreen" -> "Resting"
            else -> "Ready"
        })

        warnBox.removeAllViews()

        // corners that would both grab the same touch area
        val overlapPairs = Corners.overlapPairs()
        if (overlapPairs.isNotEmpty()) {
            warnBox.addView(ui.section("Corner overlap"))
            for ((x, y) in overlapPairs) {
                val k = ui.card()
                k.add(ui.item(R.drawable.lc_corner,
                    trf("%s overlaps %s", tr(Corners.name(x.id)), tr(Corners.name(y.id))),
                    tr("Move one of them so both can be reached."), ui.chevron()) {
                    a.startActivity(CornerEditActivity.intent(a, x.id))
                })
                warnBox.addView(k, lin(top = dp(10)))
            }
        }

        // permissions an enabled corner needs
        val needs = LinkedHashSet<String>()
        if (on && !GlowController.canDraw()) needs.add("draw")
        for (c in Corners.all()) if (c.enabled) needs.addAll(CornerActions.needsFor(c))
        needs.removeAll { it != "draw" && CornerActions.granted(it, a) }
        if (on && needs.isNotEmpty()) {
            warnBox.addView(ui.section("Permissions for corners"))
            val k = ui.card()
            for (n in needs) {
                val (title, sub) = when (n) {
                    "draw" -> "Draw over other apps" to "Corners are drawn the same way as glows."
                    "settings" -> "Modify system settings" to "For brightness, screen timeout and auto-rotate. Glint changes only those."
                    "access" -> "Accessibility service" to "For screen off, power menu, screenshot, notification shade and Step aside keyboard/fullscreen checks. Window types only."
                    "usage" -> "Usage access" to "For app profiles, recent apps in Quick profile and Step aside in chosen apps. Only which app is in front is checked."
                    else -> "Do Not Disturb access" to "For Do Not Disturb, Sound mode, and ring or notification volume while Do Not Disturb is on."
                }
                val act = ui.text(tr("Allow"), 14f, C.WARN, F.medium).apply { setPadding(dp(10), 0, dp(4), 0) }
                k.add(ui.item(R.drawable.lc_shield_check, tr(title), tr(sub), ui.hbox().apply { addView(act); addView(ui.chevron()) }) {
                    val i = if (n == "draw") Intent(a, PermissionsActivity::class.java)
                        else CornerActions.permissionIntent(a, n)
                    runCatching { a.startActivity(i) }
                })
            }
            warnBox.addView(k)
        }

        for (k in 0..2) stopsSubs[k].text = stopsSummary(k)
        fillProfiles()

        phone.lit = Corners.all().filter { it.enabled && on }.map { it.id }.toSet()
        phone.invalidate()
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
        if (CornerPrefs.restLandscape) parts.add(tr("sideways"))
        if (CornerPrefs.restCalls) parts.add(tr("calls"))
        if (CornerPrefs.restKeyboard) parts.add(tr("typing"))
        if (CornerPrefs.restFullscreen) parts.add(tr("fullscreen"))
        if (apps.isNotEmpty()) parts.add(trf(if (apps.size == 1) "%d app" else "%d apps", apps.size))
        offSub.text = when {
            apps.isNotEmpty() && !Quiet.hasAccess(a) -> tr("Needs usage access to work. Tap to allow it.")
            parts.isEmpty() -> tr("Never. Tap to rest corners in apps, calls, fullscreen or while typing.")
            else -> parts.joinToString(" · ").replaceFirstChar { it.uppercase(L.locale()) }
        }
        offSub.setTextColor(if (apps.isNotEmpty() && !Quiet.hasAccess(a)) C.WARN else C.DIM)

        val rApps = CornerPrefs.resumeApps.filter { Apps.installed(it) }
        resumeSub.text = when {
            rApps.isEmpty() -> tr("Never. Tap to pick apps that end a pause.")
            !Quiet.hasAccess(a) -> tr("Needs usage access to work. Tap to allow it.")
            else -> trf(if (rApps.size == 1) "In %d app" else "In %d apps", rApps.size)
        }
        resumeSub.setTextColor(if (rApps.isNotEmpty() && !Quiet.hasAccess(a)) C.WARN else C.DIM)
    }
}
