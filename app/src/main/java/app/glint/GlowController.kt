package app.glint

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ComponentCallbacks
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min

/**
 * Owns everything Glint draws over other apps: the edge strips, the peek panel and parked bubbles.
 * All calls happen on the main thread.
 */
@SuppressLint("StaticFieldLeak")
object GlowController {

    data class Seg(val edge: Int, val start: Float, val len: Float)

    /** One run of glows that share a spot on an edge. */
    private class Share(val ids: List<String>, var from: Float, val len: Float, val step: Float) {
        val end: Float get() = from + (ids.size - 1) * step + len
    }

    private class Strip(
        val id: String,
        val view: GlowView,
        val vis: FrameLayout,
        val vlp: WindowManager.LayoutParams,
        val touch: View,
        val tlp: WindowManager.LayoutParams
    ) {
        var edge = 1
        var start = 0f
        var len = 0f
    }

    private lateinit var ctx: Context
    private lateinit var baseWm: WindowManager
    /** Set while Glint's accessibility service runs: its windows may sit above the lock screen. */
    private var accessWm: WindowManager? = null
    private val wm: WindowManager get() = accessWm ?: baseWm
    private val winType: Int get() = if (accessWm != null)
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    private val main = Handler(Looper.getMainLooper())

    private val active = LinkedHashMap<String, Long>()
    @Volatile private var segVersion = 0
    private val held = LinkedHashSet<String>()
    private val strips = HashMap<String, Strip>()
    private val bubbles = HashMap<String, Pair<BubbleView, WindowManager.LayoutParams>>()
    private val parked = HashMap<String, IntArray>()
    private val listeners = mutableListOf<() -> Unit>()

    private var scrim: View? = null
    private var panelWin: FrameLayout? = null
    private var panelId: String? = null
    private var panelPanelLp: WindowManager.LayoutParams? = null
    private var panelRestoreY: Int? = null
    private var replying = false

    private var framing = false
    private var lastRotation = -1
    private var rebuildPosted = false
    private val frame = object : Runnable {
        override fun run() {
            if (strips.isEmpty()) { framing = false; return }
            if (!Waker.interactive(ctx)) { framing = false; return }
            for (s in strips.values) s.view.invalidate()
            // battery saver: one steady frame, no animation loop
            if (lowPower) { framing = false; return }
            main.postDelayed(this, 33)
        }
    }

    private fun startFrames() {
        if (!::ctx.isInitialized || framing || lowPower || strips.isEmpty() || !Waker.interactive(ctx)) return
        framing = true
        main.post(frame)
    }

    fun resumeFrames() = startFrames()

    private var quietPolling = false
    private val quietPoll = object : Runnable {
        override fun run() {
            if (held.isEmpty()) { quietPolling = false; return }
            if (!Quiet.shouldHold(ctx)) {
                val ids = held.toList()
                held.clear()
                ids.forEach { if (NotifBuffer.count(it) > 0) reveal(it, wake = false) }
                quietPolling = false
                notifyChanged()
                return
            }
            main.postDelayed(this, 2500)
        }
    }

    fun init(c: Context) {
        if (::ctx.isInitialized) return
        ctx = c.applicationContext
        F.init(ctx)
        baseWm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        ctx.registerComponentCallbacks(object : ComponentCallbacks {
            // rotation, folding and unfolding all arrive here: re-fit every glow to the new screen
            override fun onConfigurationChanged(newConfig: Configuration) {
                lastRotation = rotation()
                scheduleRebuild()
            }
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onLowMemory() {}
        })
        lastRotation = rotation()
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        dm?.registerDisplayListener(object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            @Suppress("DEPRECATION")
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY) return
                val d = dm.getDisplay(displayId) ?: return
                if (d.rotation == lastRotation) return
                lastRotation = d.rotation
                scheduleRebuild()
            }
        }, main)
        val power = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { updatePower(i) }
        }
        val f = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        runCatching { registerSystemReceiver(ctx, power, f) }
        updatePower(runCatching { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull())
    }

    // ---------------------------------------------------------------- battery saver

    /** True while glows should hold a steady line instead of animating. */
    @Volatile var lowPower = false
        private set
    private var batteryPct = 100
    private var charging = false

    private fun updatePower(i: Intent?) {
        if (i != null && i.action == Intent.ACTION_BATTERY_CHANGED) {
            val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0 && scale > 0) batteryPct = level * 100 / scale
            val st = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
            charging = st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || st == android.os.BatteryManager.BATTERY_STATUS_FULL
        }
        refreshPower()
    }

    /** Re-fits every glow (after the rotation setting changes). */
    fun refit() = rebuildAll()

    /** Re-checks the battery-saver rule (also called when the setting changes). */
    fun refreshPower() {
        if (!::ctx.isInitialized) return
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val low = Prefs.batterySaver && ((batteryPct <= 15 && !charging) || pm.isPowerSaveMode)
        if (low == lowPower) return
        lowPower = low
        for (s in strips.values) s.view.invalidate()
        if (!low) startFrames()
        notifyChanged()
    }

    // ---------------------------------------------------------------- rotation

    /** 0, 1, 2, 3 for 0°, 90°, 180°, 270° away from the phone's natural (portrait) orientation. */
    @Suppress("DEPRECATION")
    private fun rotation(): Int = runCatching { wm.defaultDisplay.rotation }.getOrDefault(0)

    /**
     * Where a glow sits on the screen right now. With "Keep glows on their edge" on, a glow stays on
     * the same physical edge of the phone when it's turned sideways, so its screen edge and the
     * direction it is measured along change with the rotation.
     */
    fun screenEdge(g: Glow): Pair<Int, Boolean> {
        if (!Prefs.followRotation) return g.edge to false
        return when (rotation()) {
            1 -> when (g.edge) { 0 -> 3 to false; 2 -> 0 to true; 1 -> 2 to false; else -> 1 to true }
            2 -> when (g.edge) { 0 -> 1 to true; 1 -> 0 to true; 2 -> 3 to true; else -> 2 to true }
            3 -> when (g.edge) { 0 -> 2 to true; 2 -> 1 to false; 1 -> 3 to true; else -> 0 to false }
            else -> g.edge to false
        }
    }

    // ---------------------------------------------------------------- state

    /** Glint can put glows on screen right now, one way or the other. */
    fun canDraw(): Boolean = accessWm != null || canOverlay()

    /** The "Draw over other apps" permission itself, whatever the accessibility service is doing. */
    fun canOverlay(): Boolean = Settings.canDrawOverlays(ctx)

    /**
     * With glows drawn over the lock screen, "Glow on the lock screen" switched off hides them
     * while the phone is locked; they come back as soon as it's unlocked.
     */
    fun lockChanged() {
        if (!::ctx.isInitialized) return
        val hidden = accessWm != null && !Prefs.lockGlow && Waker.locked(ctx)
        val vis = if (hidden) View.GONE else View.VISIBLE
        for (s in strips.values) { s.vis.visibility = vis; s.touch.visibility = vis }
        for (b in bubbles.values) b.first.visibility = vis
        if (hidden && panelId != null) closePanel(clearRead = false)
    }

    /** True when glows are drawn over the lock screen itself (the accessibility service is on). */
    fun overLock(): Boolean = accessWm != null

    /**
     * The accessibility service started ([svc]) or stopped (null). Every window moves to the new
     * window manager: accessibility windows show over the lock screen, ordinary overlays don't.
     */
    fun attachAccess(svc: Context?) {
        if (!::ctx.isInitialized) return
        val next = svc?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (next === accessWm) return
        closePanel(clearRead = false)
        for (id in strips.keys.toList()) removeStrip(id)
        for (id in bubbles.keys.toList()) removeBubble(id)
        accessWm = next
        segVersion++
        for (id in active.keys.toList()) show(id)
        if (next != null && LockActivity.showing) LockActivity.refresh()
        notifyChanged()
    }

    fun hasNotificationAccess(): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(ctx, EdgeListener::class.java)
        return flat.split(":").any {
            val cn = ComponentName.unflattenFromString(it)
            cn != null && (cn == me || cn.packageName == ctx.packageName)
        }
    }

    fun ready(): Boolean = hasNotificationAccess() && canDraw()

    fun activeIds(): List<String> = active.keys.toList()
    fun isActive(id: String) = active.containsKey(id)
    fun segmentsVersion(): Int = segVersion
    fun heldIds(): Set<String> = held.toSet()

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun notifyChanged() = listeners.toList().forEach { it() }
    fun changed() = notifyChanged()

    // ---------------------------------------------------------------- arrivals

    /** @param quietly for notifications that were already there: light the glow, but don't wake or pop open. */
    fun arrive(id: String, test: Boolean = false, quietly: Boolean = false) {
        if (!::ctx.isInitialized) return
        val g = Store.get(id) ?: return
        if (!g.enabled) return
        if (!test && Quiet.shouldHold(ctx)) {
            held.add(id)
            if (!quietPolling) { quietPolling = true; main.postDelayed(quietPoll, 2500) }
            notifyChanged()
            return
        }
        reveal(id, wake = !quietly, autoOpen = !quietly)
    }

    private fun reveal(id: String, wake: Boolean, autoOpen: Boolean = wake) {
        active[id] = SystemClock.elapsedRealtime()
        segVersion++
        show(id)
        if (panelId == id) refreshPanel()
        val canOpen = Waker.interactive(ctx) && !Waker.locked(ctx)
        if (autoOpen && Prefs.openOnArrival && canOpen && panelId != id) openPeek(id)
        if (wake) Waker.onArrival(ctx) else if (LockActivity.showing) LockActivity.refresh()
        notifyChanged()
    }

    /** "Try it on this phone": a sample notification for this glow. */
    fun test(id: String) {
        val g = Store.get(id) ?: return
        NotifBuffer.push(
            NotifBuffer.Row(
                key = "glint-test-" + System.currentTimeMillis(),
                pkg = g.pkgs.first(), glowId = id,
                title = g.label,
                text = trf("This is how %s will glow. Swipe this row away to clear it.", g.label),
                at = System.currentTimeMillis(), pi = null
            )
        )
        arrive(id, test = true)
    }

    /** Rows for this glow changed (cleared, read elsewhere). */
    fun rowsChanged(id: String) {
        if (NotifBuffer.count(id) == 0) { hide(id); return }
        if (panelId == id) refreshPanel()
        bubbles[id]?.first?.invalidate()
        if (LockActivity.showing) LockActivity.refresh()
        notifyChanged()
    }

    fun hide(id: String) {
        active.remove(id)
        segVersion++
        held.remove(id)
        removeStrip(id)
        removeBubble(id)
        if (panelId == id) closePanel(clearRead = false)
        layoutStrips()
        if (LockActivity.showing) LockActivity.refresh()
        notifyChanged()
    }

    /** Called by the edit screen after any change. */
    fun glowChanged(id: String) {
        if (!::ctx.isInitialized) return
        val g = Store.get(id)
        if (g == null) { NotifBuffer.clear(id); parked.remove(id); hide(id); return }
        if (!g.enabled) { hide(id); return }
        // strips read their glow live; re-placing picks up edge, spot, length, thickness and bloom
        segVersion++
        layoutStrips()
        bubbles[id]?.first?.invalidate()
        notifyChanged()
    }

    /** After apps moved between glows (groups), bring every overlay in line. */
    fun syncAll(before: Collection<String>) {
        // unread messages follow their app to its new glow (or go, if it no longer has one)
        val touched = NotifBuffer.rehome { pkg -> Store.forPkg(pkg)?.id }
        (before + Store.all().map { it.id } + touched).toSet().forEach { glowChanged(it) }
        for (id in touched) {
            if (Store.get(id) == null) continue
            when {
                NotifBuffer.count(id) == 0 -> hide(id)
                !isActive(id) -> arrive(id, quietly = true)
                else -> rowsChanged(id)
            }
        }
    }

    private fun show(id: String) {
        if (!canDraw()) return
        if (parked.containsKey(id)) {
            showBubble(id)
        } else {
            val s = strips[id] ?: buildStrip(id)
            s?.view?.arrivalAt = SystemClock.elapsedRealtime()
            layoutStrips()
        }
    }

    private fun scheduleRebuild() {
        if (rebuildPosted) return
        rebuildPosted = true
        main.postDelayed({ rebuildPosted = false; rebuildAll() }, 250)
    }

    private fun rebuildAll() {
        if (!::ctx.isInitialized) return
        for (id in strips.keys.toList()) { removeStrip(id); buildStrip(id) }
        layoutStrips()
        // parked bubbles must stay on the (possibly smaller) screen
        val (w, h) = ScreenSize.current(ctx)
        val size = ctx.dp(60)
        for ((id, b) in bubbles) {
            val lp = b.second
            lp.x = lp.x.coerceIn(0, maxOf(0, w.toInt() - size)); lp.y = lp.y.coerceIn(0, maxOf(0, h.toInt() - size))
            parked[id] = intArrayOf(lp.x, lp.y)
            runCatching { wm.updateViewLayout(b.first, lp) }
        }
        if (panelId != null) closePanel(clearRead = false)
        segVersion++
        LockActivity.refresh()
    }

    // ---------------------------------------------------------------- strips

    /** Natural ranges of each glow, with overlapping glows on the same edge sharing the spot equally. */
    fun segments(ids: Collection<String>, w: Float, h: Float): Map<String, Seg> {
        val out = HashMap<String, Seg>()
        val gap = ctx.dpf(6f)
        val minLen = ctx.dpf(12f)
        for (edge in 0..3) {
            val primary = if (edge < 2) h else w
            val items = ids.mapNotNull { Store.get(it) }.filter { screenEdge(it).first == edge }.map { g ->
                val len = (g.length * primary).coerceIn(minLen.coerceAtMost(primary), primary)
                val pos = if (screenEdge(g).second) 1f - g.position else g.position
                val s = pos.coerceIn(0f, 1f) * (primary - len)
                Triple(g.id, s, s + len)
            }.sortedBy { it.second }
            val shares = ArrayList<Share>()
            var i = 0
            while (i < items.size) {
                var j = i
                val st = items[i].second
                var end = items[i].third
                while (j + 1 < items.size && items[j + 1].second < end) { j++; end = maxOf(end, items[j].third) }
                val n = j - i + 1
                if (n == 1) {
                    val len = end - st
                    val from = st.coerceIn(0f, (primary - len).coerceAtLeast(0f))
                    shares.add(Share(listOf(items[i].first), from, len, len))
                } else {
                    // share the spot; when it's too short for everyone, shrink the gaps first, then grow the
                    // spot (kept on screen), so no glow ever gets a zero or negative length
                    val span = end - st
                    val g2 = gap.coerceAtMost(((span - n * minLen) / (n - 1)).coerceAtLeast(0f))
                    val slice = ((span - g2 * (n - 1)) / n).coerceAtLeast(minLen)
                    val total = slice * n + g2 * (n - 1)
                    val from = st.coerceIn(0f, (primary - total).coerceAtLeast(0f))
                    shares.add(Share((0 until n).map { items[i + it].first }, from, slice, slice + g2))
                }
                i = j + 1
            }
            // grown clusters may now cover a neighbour: push later ones right, then pull all back on screen
            var prevEnd = 0f
            for (s in shares) {
                s.from = maxOf(s.from, prevEnd)
                prevEnd = s.end
            }
            val overflow = prevEnd - primary
            if (overflow > 0f) {
                val shift = minOf(overflow, shares.first().from)
                for (s in shares) s.from -= shift
            }
            for (s in shares) for (k in s.ids.indices) {
                out[s.ids[k]] = Seg(edge, s.from + k * s.step, s.len)
            }
        }
        return out
    }

    private fun layoutStrips() {
        if (strips.isEmpty()) return
        val (w, h) = ScreenSize.current(ctx)
        val segs = segments(strips.keys, w, h)
        for ((id, s) in strips) {
            val seg = segs[id] ?: continue
            place(s, seg.edge, seg.start, seg.len, w, h)
        }
    }

    private fun place(s: Strip, edge: Int, start: Float, len: Float, w: Float, h: Float) {
        val g = Store.get(s.id) ?: return
        s.edge = edge; s.start = start; s.len = len
        val thick = ctx.dpf(g.thickness.toFloat())
        val pad = ctx.dpf(g.bloom.toFloat()) * 2.4f + thick
        val tw = maxOf(thick, ctx.dpf(22f))
        s.view.pad = pad
        s.view.stripLen = len
        s.view.edge = edge
        if (edge < 2) {
            s.vlp.width = pad.toInt(); s.vlp.height = (len + 2 * pad).toInt()
            s.vlp.x = if (edge == 0) 0 else (w - pad).toInt(); s.vlp.y = (start - pad).toInt()
            s.tlp.width = tw.toInt(); s.tlp.height = len.toInt()
            s.tlp.x = if (edge == 0) 0 else (w - tw).toInt(); s.tlp.y = start.toInt()
        } else {
            s.vlp.width = (len + 2 * pad).toInt(); s.vlp.height = pad.toInt()
            s.vlp.x = (start - pad).toInt(); s.vlp.y = if (edge == 2) 0 else (h - pad).toInt()
            s.tlp.width = len.toInt(); s.tlp.height = tw.toInt()
            s.tlp.x = start.toInt(); s.tlp.y = if (edge == 2) 0 else (h - tw).toInt()
        }
        runCatching { wm.updateViewLayout(s.vis, s.vlp) }
        runCatching { wm.updateViewLayout(s.touch, s.tlp) }
    }

    private fun overlayLp(touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val lp = WindowManager.LayoutParams(
            1, 1, winType, flags, PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28)
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        // Android 12+ only lets touches pass through an overlay that is at most 80% opaque.
        if (!touchable) lp.alpha = 0.8f
        return lp
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildStrip(id: String): Strip? {
        if (!canDraw()) return null
        Store.get(id) ?: return null
        val view = GlowView(ctx, id)
        val vis = FrameLayout(ctx).apply { addView(view, FrameLayout.LayoutParams(MATCH, MATCH)) }
        val touch = View(ctx)
        val s = Strip(id, view, vis, overlayLp(false), touch, overlayLp(true))

        var x0 = 0f; var y0 = 0f; var mode = 0; var startAt = 0f
        val hold = Runnable {
            if (mode == 0) { mode = 2; touch.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
        }
        touch.setOnTouchListener { v, ev ->
            val g = Store.get(id) ?: return@setOnTouchListener false
            val vertical = s.edge < 2
            val (w, h) = ScreenSize.current(ctx)
            val primary = if (vertical) h else w
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = ev.rawX; y0 = ev.rawY; mode = 0; startAt = s.start
                    main.postDelayed(hold, 380)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - x0; val dy = ev.rawY - y0
                    val inward = if (vertical) dx * (if (s.edge == 0) 1 else -1) else dy * (if (s.edge == 2) 1 else -1)
                    val along = if (vertical) dy else dx
                    if (mode == 0) {
                        if (inward > ctx.dpf(14f) && inward > abs(along)) { main.removeCallbacks(hold); mode = 3 }
                        else if (hypot(dx, dy) > ctx.dpf(12f)) { main.removeCallbacks(hold); mode = 5 }
                    }
                    if (mode == 2) {
                        place(s, s.edge, (startAt + along).coerceIn(0f, primary - s.len), s.len, w, h)
                    } else if (mode == 3 && inward > ctx.dpf(56f)) {
                        mode = 4
                        if (Prefs.swipeToOpen) openPeek(id)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold)
                    if (mode == 0 && ev.actionMasked == MotionEvent.ACTION_UP && Prefs.tapToOpen) openPeek(id)
                    if (mode == 2) {
                        val natural = (g.length * primary).coerceIn(ctx.dpf(24f), primary)
                        val onScreen = (s.start / (primary - natural).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        // store it relative to the phone's own edge, whatever way it's turned
                        g.position = ((if (screenEdge(g).second) 1f - onScreen else onScreen) * 100f).toInt() / 100f
                        Store.save(g)
                        layoutStrips()
                    }
                    mode = 0
                }
            }
            v.performClick()
            true
        }
        runCatching { wm.addView(vis, s.vlp) }.onFailure { return null }
        runCatching { wm.addView(touch, s.tlp) }
        strips[id] = s
        lockChanged()
        startFrames()
        return s
    }

    private fun removeStrip(id: String) {
        val s = strips.remove(id) ?: return
        runCatching { wm.removeView(s.vis) }
        runCatching { wm.removeView(s.touch) }
    }

    // ---------------------------------------------------------------- peek panel

    /** @param unlocked true when called right after the phone was unlocked for this panel. */
    fun openPeek(id: String, unlocked: Boolean = false) {
        if (!canDraw()) return
        val g = Store.get(id) ?: return
        // messages stay private on the lock screen: unlock first, then the panel opens
        if (!unlocked && Waker.locked(ctx)) {
            LockActivity.unlockThen(ctx) { main.postDelayed({ openPeek(id, unlocked = true) }, 250) }
            return
        }
        // a different glow's panel was open: that one has been read
        closePanel(clearRead = panelId != null && panelId != id)
        panelId = id

        val sc = View(ctx).apply {
            setBackgroundColor(0x88000000.toInt())
            setOnClickListener { closePanel() }
        }
        val slp = overlayLp(true).apply { width = MATCH; height = MATCH; alpha = 1f }
        // no window, no panel: never leave a half-built panel behind
        if (runCatching { wm.addView(sc, slp) }.isFailure) { panelId = null; return }
        scrim = sc

        val win = PanelFrame(ctx) { closePanel() }
        win.addView(PeekPanel.build(ctx, g, overlayHost(id)))
        val (w, h) = ScreenSize.current(ctx)
        val lp = WindowManager.LayoutParams(
            min((w * 0.92f).toInt(), ctx.dp(380)), WRAP,
            winType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        // first guess; corrected once the panel's real height is known
        placePanel(lp, g, id, ctx.dp(260), w, h)
        win.alpha = 0f
        if (runCatching { wm.addView(win, lp) }.isFailure) {
            // the scrim alone would cover the screen and swallow every touch
            runCatching { wm.removeView(sc) }
            scrim = null; panelId = null
            return
        }
        panelPanelLp = lp
        panelWin = win
        win.post {
            placePanel(lp, g, id, win.height, w, h)
            runCatching { wm.updateViewLayout(win, lp) }
            val e = screenEdge(g).first
            val fromX = when (e) { 0 -> -win.width * 0.35f; 1 -> win.width * 0.35f; else -> 0f }
            val fromY = when (e) { 2 -> -win.height * 0.25f; 3 -> win.height * 0.25f; else -> 0f }
            win.translationX = fromX; win.translationY = fromY; win.alpha = 0f
            win.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(180).start()
        }
    }

    private fun refreshPanel() {
        // don't rebuild under someone who is typing a reply
        if (replying) return
        val id = panelId ?: return
        val g = Store.get(id) ?: return
        val win = panelWin ?: return
        win.removeAllViews()
        win.addView(PeekPanel.build(ctx, g, overlayHost(id)))
        val lp = panelPanelLp ?: return
        win.post {
            val (w, h) = ScreenSize.current(ctx)
            placePanel(lp, g, id, win.height, w, h)
            runCatching { wm.updateViewLayout(win, lp) }
        }
    }

    /** Where along its edge a glow (or its parked bubble) sits: the panel opens right there. */
    private fun anchorAlong(id: String, g: Glow, w: Float, h: Float): Float {
        val vertical = screenEdge(g).first < 2
        bubbles[id]?.second?.let { b ->
            val half = ctx.dp(30)
            return if (vertical) (b.y + half).toFloat() else (b.x + half).toFloat()
        }
        strips[id]?.let { return it.start + it.len / 2f }
        segments(listOf(id), w, h)[id]?.let { return it.start + it.len / 2f }
        return if (vertical) h / 2f else w / 2f
    }

    /** Puts the panel beside its glow, centred on it, kept fully on screen. */
    private fun placePanel(lp: WindowManager.LayoutParams, g: Glow, id: String, panelH: Int, w: Float, h: Float) {
        val pw = lp.width
        val margin = ctx.dp(10)
        val top = ctx.dp(36)
        val bottom = ctx.dp(20)
        val at = anchorAlong(id, g, w, h)
        fun clamp(v: Float, lo: Int, hi: Int) = v.toInt().coerceIn(lo, maxOf(lo, hi))
        // the edge the glow is on right now (it moves when the phone is turned)
        val edge = screenEdge(g).first
        when (edge) {
            0, 1 -> {
                lp.x = if (edge == 0) margin else (w - pw - margin).toInt()
                lp.y = clamp(at - panelH / 2f, top, (h - panelH - bottom).toInt())
            }
            else -> {
                lp.x = clamp(at - pw / 2f, margin, (w - pw - margin).toInt())
                lp.y = if (edge == 2) top else (h - panelH - bottom).toInt().coerceAtLeast(top)
            }
        }
    }

    /** Closes the panel. With "Clear after reading" on, what was shown counts as read. */
    fun closePanel(clearRead: Boolean = true) {
        val id = panelId
        if (replying) panelKeyboard(null)
        replying = false
        panelWin?.let { runCatching { wm.removeView(it) } }
        scrim?.let { runCatching { wm.removeView(it) } }
        panelWin = null; scrim = null; panelId = null; panelPanelLp = null; panelRestoreY = null
        if (clearRead && id != null && Prefs.clearAfterReading) {
            NotifBuffer.dismissAll(id)
            hide(id)
        }
    }

    private fun overlayHost(id: String) = object : PeekPanel.Host {
        override val canBubble = true
        override fun close() = closePanel()
        override fun open(row: NotifBuffer.Row) {
            openRow(ctx, row)
            // opened = read
            if (Prefs.clearAfterReading) NotifBuffer.dismiss(row)
            else if (Prefs.clearShadeOnReply) EdgeListener.clearFromShade(row.key)
            closePanel()
            rowsChanged(id)
        }
        override fun cleared(row: NotifBuffer.Row) { NotifBuffer.dismiss(row); rowsChanged(id) }
        override fun clearAll() { NotifBuffer.dismissAll(id); closePanel(clearRead = false); hide(id) }
        override fun openApp(pkg: String) { launch(ctx, pkg); closePanel() }
        override fun openLink(url: String) { if (openLink(ctx, url)) closePanel() }
        override fun toBubble(rawX: Float, rawY: Float) { main.post { park(id, rawX, rawY) } }
        override fun reply(row: NotifBuffer.Row, text: String): Boolean = Replier.send(ctx, row, text)
        override fun markRead(row: NotifBuffer.Row): Boolean = row.markRead?.let { Replier.fire(ctx, it) } ?: false
        override fun keyboard(field: android.widget.EditText?) = panelKeyboard(field)
    }

    /** Lets the panel take typing (and lifts it above the keyboard), or gives focus back to the app below. */
    private fun panelKeyboard(field: android.widget.EditText?) {
        val win = panelWin ?: return
        val lp = panelPanelLp ?: return
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        replying = field != null
        if (field != null) {
            if (panelRestoreY == null) panelRestoreY = lp.y
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            lp.y = ctx.dp(48)
            runCatching { wm.updateViewLayout(win, lp) }
            field.postDelayed({
                field.requestFocus()
                imm.showSoftInput(field, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }, 80)
        } else {
            imm.hideSoftInputFromWindow(win.windowToken, 0)
            panelRestoreY?.let { lp.y = it; panelRestoreY = null }
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            runCatching { wm.updateViewLayout(win, lp) }
        }
    }

    // ---------------------------------------------------------------- bubbles

    private fun park(id: String, rawX: Float, rawY: Float) {
        closePanel(clearRead = false)
        val half = ctx.dp(30)
        parked[id] = intArrayOf(rawX.toInt() - half, rawY.toInt() - half)
        removeStrip(id)
        layoutStrips()
        showBubble(id)
        notifyChanged()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble(id: String) {
        bubbles[id]?.let { it.first.invalidate(); return }
        if (!canDraw()) return
        val pos = parked[id] ?: return
        val size = ctx.dp(60)
        val v = BubbleView(ctx, id)
        val lp = overlayLp(true).apply { width = size; height = size; x = pos[0]; y = pos[1] }
        var x0 = 0f; var y0 = 0f; var lx = 0; var ly = 0; var moved = false
        v.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = ev.rawX; y0 = ev.rawY; lx = lp.x; ly = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - x0; val dy = ev.rawY - y0
                    if (hypot(dx, dy) > ctx.dpf(8f)) moved = true
                    if (moved) { lp.x = lx + dx.toInt(); lp.y = ly + dy.toInt(); runCatching { wm.updateViewLayout(v, lp) } }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) openPeek(id)
                    else {
                        val g = Store.get(id)
                        val (w, h) = ScreenSize.current(ctx)
                        val cx = lp.x + size / 2f; val cy = lp.y + size / 2f
                        val dist = when (g?.let { screenEdge(it).first }) { 0 -> cx; 1 -> w - cx; 2 -> cy; else -> h - cy }
                        if (dist < ctx.dpf(72f)) dock(id) else parked[id] = intArrayOf(lp.x, lp.y)
                    }
                }
            }
            true
        }
        runCatching { wm.addView(v, lp) }.onSuccess { bubbles[id] = v to lp; lockChanged() }
    }

    private fun dock(id: String) {
        parked.remove(id)
        removeBubble(id)
        if (isActive(id)) show(id)
        notifyChanged()
    }

    private fun removeBubble(id: String) {
        val b = bubbles.remove(id) ?: return
        runCatching { wm.removeView(b.first) }
    }

    fun isParked(id: String) = parked.containsKey(id)

    // ---------------------------------------------------------------- launching

    /** Opens a web link from a message in the browser. Returns false if no browser accepted it. */
    fun openLink(c: Context, url: String): Boolean {
        if (Waker.locked(ctx) && c !is android.app.Activity) {
            LockActivity.unlockThen(ctx) { openLink(ctx, url) }
            return true
        }
        return runCatching {
            val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(i)
        }.isSuccess
    }

    fun openRow(c: Context, row: NotifBuffer.Row) {
        if (Waker.locked(ctx) && c !is android.app.Activity) { LockActivity.unlockThen(ctx) { openRow(ctx, row) }; return }
        val pi = row.pi
        if (pi != null) {
            val ok = runCatching {
                val opts = ActivityOptions.makeBasic()
                if (Build.VERSION.SDK_INT >= 34) runCatching {
                    // MODE_BACKGROUND_ACTIVITY_START_ALLOWED; called reflectively to compile against older SDKs.
                    opts.javaClass.getMethod("setPendingIntentBackgroundActivityStartMode", Int::class.javaPrimitiveType)
                        .invoke(opts, 1)
                }
                pi.send(c, 0, null, null, null, null, opts.toBundle())
            }.isSuccess
            if (ok) return
        }
        launch(c, row.pkg)
    }

    fun launch(c: Context, pkg: String) {
        if (Waker.locked(ctx) && c !is android.app.Activity) { LockActivity.unlockThen(ctx) { launch(ctx, pkg) }; return }
        runCatching {
            val i = c.packageManager.getLaunchIntentForPackage(pkg) ?: return
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(i)
        }
    }
}

/** Panel window root that closes on Back while it has focus (when typing a reply). */
@SuppressLint("ViewConstructor")
class PanelFrame(c: Context, private val onBack: () -> Unit) : FrameLayout(c) {
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        if (e.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (e.action == android.view.KeyEvent.ACTION_UP) onBack()
            return true
        }
        return super.dispatchKeyEvent(e)
    }
}
