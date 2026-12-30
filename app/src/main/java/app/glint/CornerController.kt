package app.glint

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.AudioManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Draws the corner strips and runs what they do. Corners never show or run while the phone is
 * locked: that is a fixed rule with no setting (see [blockedByLock]). They also rest while the
 * phone is sideways (if set), or while an app from "Off in these apps" is in front.
 */
@SuppressLint("StaticFieldLeak", "RtlHardcoded") // applicationContext/overlay views; corners are physical left/right edges
object CornerController {
    private lateinit var ctx: Context
    private val main = Handler(Looper.getMainLooper())

    private class Zone(val view: ZoneLine, val lp: WindowManager.LayoutParams, val wm: WindowManager)
    private val zones = HashMap<Int, Zone>()

    private var session: Session? = null
    private var dimView: View? = null
    private var dimWm: WindowManager? = null
    private var awakeView: View? = null
    private var awakeWm: WindowManager? = null
    private var pill: View? = null
    private var pillWm: WindowManager? = null
    private val pillGone = Runnable { removePill() }

    private var hiddenByApp = false
    private var hiddenByRule = false
    private var rebuildPosted = false
    private var callArmedResume = false
    private var foregroundPkg: String? = null
    private var profilePkg: String? = null

    /** Set by the calibration screen: a swipe from a corner is reported instead of run. */
    var onTest: ((Int) -> Unit)? = null

    fun init(c: Context) {
        if (::ctx.isInitialized) return
        ctx = c.applicationContext
        CornerActions.init(ctx)
        val screen = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                Waker.screenChanged()
                LogBuffer.tag("Corners", "screen event ${i.action?.substringAfterLast('.')}")
                when (i.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        endSession(commit = false, instant = true); removeZones(); removePill()
                        main.removeCallbacks(statePoll); main.removeCallbacks(lockWatch); main.removeCallbacks(pauseCheck)
                        main.removeCallbacks(appCheck)
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        GlowController.checkPause()
                        if (CornerPrefs.paused && CornerPrefs.pausedUntil == CornerPrefs.PAUSE_UNLOCK) {
                            CornerPrefs.clearPause()
                            LogBuffer.tag("Corners", "pause ended on unlock")
                            Corners.changed()
                        } else rebuild()
                    }
                    else -> { GlowController.checkPause(); rebuild() }
                }
            }
        }
        runCatching {
            registerSystemReceiver(ctx, screen, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
            })
        }
        val power = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (CornerPrefs.paused && CornerPrefs.settlePause(ctx)) {
                    LogBuffer.tag("Corners", "pause ended (power)")
                    Corners.changed()
                } else if (CornerPrefs.resumeCharging || CornerPrefs.paused) rebuild()
            }
        }
        runCatching {
            registerSystemReceiver(ctx, power, IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            })
        }
        ctx.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) { rebuild() }
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onLowMemory() {}
        })
        rebuild()
    }

    private fun landscape(): Boolean {
        val (w, h) = ScreenSize.current(ctx)
        return w > h
    }

    private fun inCall(): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION ||
            am.mode == AudioManager.MODE_RINGTONE
    }

    /** The Step aside rule that is resting corners right now, or null. */
    private fun ruleReason(): String? {
        if (CornerPrefs.restCalls && inCall()) return "call"
        if (CornerPrefs.restKeyboard && GlintAccess.keyboardOpen()) return "keyboard"
        if (CornerPrefs.restFullscreen && GlintAccess.fullscreen()) return "fullscreen"
        return null
    }

    /** Why corners are hidden right now, or null when they show. */
    fun hiddenReason(): String? {
        if (!::ctx.isInitialized) return null
        return when {
            !CornerPrefs.on -> "off"
            CornerPrefs.pauseActive(ctx) -> "paused"
            !GlowController.canDraw() -> "draw"
            Waker.locked(ctx) -> "locked"
            CornerPrefs.restLandscape && landscape() -> "landscape"
            hiddenByApp -> "app"
            else -> ruleReason()
        }
    }

    /** Re-adds every strip with the current settings (coalesced). */
    fun rebuild() {
        if (!::ctx.isInitialized || rebuildPosted) return
        rebuildPosted = true
        main.post {
            rebuildPosted = false
            removeZones()
            if (!CornerPrefs.on || CornerPrefs.pauseActive(ctx)) { removeAwake(); setDim(0) }
            if (!Waker.interactive(ctx)) { LogBuffer.tag("Corners", "rebuild: screen off"); return@post }
            refreshForeground()
            hiddenByRule = ruleReason() != null
            val why = hiddenReason()
            if (why == null) for (c in Corners.all()) if (c.enabled) addZone(effective(c))
            // Android says "unlocked" a moment before the lock screen has actually gone, so a
            // rebuild right then still sees it locked. Look again shortly until it really goes.
            main.removeCallbacks(lockWatch)
            if (why == "locked") main.postDelayed(lockWatch, 400)
            LogBuffer.tag("Corners", "rebuild: ${if (why == null) "${zones.size} corners shown" else "hidden ($why)"}" +
                ", access=${GlowController.accessOn()}")
            schedulePauseCheck()
            startPoll()
        }
    }

    /**
     * The one rule nothing can switch off: a locked phone has no corners. Checked again wherever a
     * corner is about to do something, because the phone can lock with the screen still on
     * (Lockdown in the power menu), before the strips have been taken down.
     */
    private fun blockedByLock(): Boolean {
        if (!Waker.locked(ctx)) return false
        closeForLock()
        return true
    }

    /** Takes everything a corner has on screen away at once, and waits for the unlock. */
    private fun closeForLock() {
        if (zones.isEmpty() && session == null && pill == null) return
        LogBuffer.tag("Corners", "phone locked: corners removed")
        endSession(commit = false, instant = true)
        removeZones()
        removePill()
        main.removeCallbacks(lockWatch)
        main.postDelayed(lockWatch, 400)
    }

    /** While the lock screen shows with the screen on: brings the corners back as soon as it goes. */
    private val lockWatch = object : Runnable {
        override fun run() {
            if (!Waker.interactive(ctx, fresh = true)) return
            if (Waker.locked(ctx)) { main.postDelayed(this, 400); return }
            if (CornerPrefs.paused && CornerPrefs.settlePause(ctx)) {
                LogBuffer.tag("Corners", "pause ended after lock")
                Corners.changed(); return
            }
            rebuild()
        }
    }

    // ---------------------------------------------------------------- pause expiry and auto-resume

    private val pauseCheck = object : Runnable {
        override fun run() {
            if (!::ctx.isInitialized) return
            if (CornerPrefs.settlePause(ctx)) {
                LogBuffer.tag("Corners", "pause ended (timer)")
                Corners.changed()
            } else {
                rebuild()
            }
        }
    }

    private fun schedulePauseCheck() {
        main.removeCallbacks(pauseCheck)
        val until = CornerPrefs.pausedUntil
        if (CornerPrefs.on && CornerPrefs.paused && until > 0) {
            val wait = (until - System.currentTimeMillis()).coerceIn(0L, 24 * 3600_000L)
            main.postDelayed(pauseCheck, wait)
        }
    }

    // ---------------------------------------------------------------- resting rules and app poll

    private val windowCheck = Runnable {
        if (!::ctx.isInitialized) return@Runnable
        // the lock screen appearing is a window change too
        if (blockedByLock() || !CornerPrefs.on) return@Runnable
        val hideRule = ruleReason() != null
        if (hideRule != hiddenByRule) {
            hiddenByRule = hideRule
            rebuild()
        }
    }

    /** Called from accessibility window-change events and service connect/disconnect. */
    fun windowsChanged() {
        if (!::ctx.isInitialized) return
        main.removeCallbacks(windowCheck)
        main.postDelayed(windowCheck, 60)
    }

    /** True when the foreground app matters for hiding, profiles or auto-resume. */
    private fun needsForeground(): Boolean =
        Quiet.hasAccess(ctx) && (CornerPrefs.offApps.isNotEmpty() || CornerPrefs.profiles.isNotEmpty() ||
            (CornerPrefs.paused && CornerPrefs.resumeApps.isNotEmpty()))

    /**
     * Reads the foreground app only when needed and returns true when it changed hiding or
     * profile state. Accessibility window events call this shortly after an app switch; the poll
     * remains as a fallback when accessibility is off or misses an event.
     */
    private fun refreshForeground(): Boolean {
        val fg = if (needsForeground()) runCatching { Quiet.foreground(ctx) }.getOrNull() else null
        val oldHidden = hiddenByApp
        val oldProfile = profilePkg
        foregroundPkg = fg
        hiddenByApp = fg != null && fg in CornerPrefs.offApps
        profilePkg = CornerPrefs.profileFor(fg)?.pkg
        return oldHidden != hiddenByApp || oldProfile != profilePkg
    }

    /** The corner with any matching per-app profile applied for the current foreground app. */
    private fun effective(c: Corners.Corner): Corners.Corner {
        val profile = CornerPrefs.profileFor(foregroundPkg) ?: return c
        val act = profile.acts[c.id] ?: return c
        return if (act == c.act) c else c.copy(act = act)
    }

    private fun activeCorner(id: Int): Corners.Corner = effective(Corners.get(id))

    private val appCheck = Runnable {
        if (!::ctx.isInitialized || !CornerPrefs.on) return@Runnable
        if (refreshForeground()) rebuild()
    }

    /** Called from accessibility window events without reading event payloads. */
    fun appChanged() {
        if (!::ctx.isInitialized) return
        main.removeCallbacks(appCheck)
        main.postDelayed(appCheck, 90)
    }

    private val statePoll = object : Runnable {
        override fun run() {
            if (!::ctx.isInitialized || !CornerPrefs.on || !Waker.interactive(ctx)) return
            blockedByLock() // carry on after it: a call answered while locked can still end a pause
            var pauseChanged = false

            val call = inCall()
            if (CornerPrefs.paused) {
                if (CornerPrefs.resumeAfterCall) {
                    if (call) callArmedResume = true
                    else if (callArmedResume) {
                        callArmedResume = false
                        CornerPrefs.clearPause()
                        LogBuffer.tag("Corners", "pause ended after call")
                        pauseChanged = true
                    }
                }
                if (!pauseChanged && CornerPrefs.settlePause(ctx)) {
                    LogBuffer.tag("Corners", "pause ended (auto)")
                    pauseChanged = true
                }
            } else callArmedResume = false

            val appsChanged = refreshForeground()
            val rule = ruleReason()
            val hideRule = rule != null
            val rulesChanged = hideRule != hiddenByRule
            hiddenByRule = hideRule

            when {
                pauseChanged -> Corners.changed()
                appsChanged || rulesChanged -> rebuild()
            }
            startPoll()
        }
    }

    private fun startPoll() {
        main.removeCallbacks(statePoll)
        if (!CornerPrefs.on || !Waker.interactive(ctx)) return
        val paused = CornerPrefs.paused
        val needApps = CornerPrefs.offApps.isNotEmpty() || CornerPrefs.profiles.isNotEmpty() ||
            (paused && CornerPrefs.resumeApps.isNotEmpty())
        val needRules = CornerPrefs.restCalls || CornerPrefs.restKeyboard || CornerPrefs.restFullscreen
        val needPause = paused && (CornerPrefs.resumeCharging || CornerPrefs.resumeAfterCall || CornerPrefs.resumeApps.isNotEmpty())
        if (needApps || needRules || needPause) main.postDelayed(statePoll, 1200)
    }

    // ---------------------------------------------------------------- the strips

    private fun addZone(c: Corners.Corner) {
        val wm = GlowController.windowManager()
        val sh = ScreenSize.current(ctx).second
        val left = Corners.isLeft(c.id)
        val view = ZoneLine(ctx, left)
        view.show = CornerPrefs.hints
        val col = Corners.HINT_COLORS[CornerPrefs.hintColor]
        view.color = Color.argb((CornerPrefs.hintAlpha * 255 / 100), Color.red(col), Color.green(col), Color.blue(col))
        val len = (c.length * sh).roundToInt().coerceAtLeast(ctx.dp(48))
        val lp = WindowManager.LayoutParams(
            ctx.dp(Corners.touchWidth(c, Prefs.wideTouch)), len, GlowController.windowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = (if (Corners.isTop(c.id)) Gravity.TOP else Gravity.BOTTOM) or (if (left) Gravity.LEFT else Gravity.RIGHT)
        lp.x = ctx.dp(c.inset)
        lp.y = (c.offset * sh).roundToInt()
        if (Build.VERSION.SDK_INT >= 28)
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        lp.title = "Glint corner"
        val gestures = gesturePhrase(c)
        val profile = if (CornerPrefs.profileFor(foregroundPkg)?.acts?.containsKey(c.id) == true) " · " + tr("app profile") else ""
        view.contentDescription = tr(Corners.name(c.id)) + ": " + tr(c.act.title) + profile +
            (if (gestures.isEmpty()) "" else " · " + gestures)
        view.onTapAction = {
            if (c.tap != "none") { Haptics.click(ctx); runGesture(c, c.tap) }
            else if (c.swipe) openSticky(c)
        }
        val spoken = ArrayList<Pair<String, () -> Unit>>()
        if (c.swipe) spoken.add(tr("Swipe in") to { openSticky(c) })
        if (c.tap != "none") spoken.add(tr("Tap") + ": " + tr(Corners.gestureTitle(c.tap)) to { Haptics.click(ctx); runGesture(c, c.tap) })
        if (c.doubleTap != "none") spoken.add(tr("Double-tap") + ": " + tr(Corners.gestureTitle(c.doubleTap)) to { Haptics.click(ctx); runGesture(c, c.doubleTap) })
        if (c.hold != "none") spoken.add(tr("Hold") + ": " + tr(Corners.gestureTitle(c.hold)) to { Haptics.heavy(ctx); runGesture(c, c.hold) })
        if (c.swipeUp != "none") spoken.add(tr("Swipe up") + ": " + tr(Corners.gestureTitle(c.swipeUp)) to { Haptics.click(ctx); runGesture(c, c.swipeUp) })
        if (c.swipeDown != "none") spoken.add(tr("Swipe down") + ": " + tr(Corners.gestureTitle(c.swipeDown)) to { Haptics.click(ctx); runGesture(c, c.swipeDown) })
        view.customActions = spoken
        view.setOnTouchListener(Toucher(c.id))
        if (Build.VERSION.SDK_INT >= 29) view.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            v.systemGestureExclusionRects = listOf(Rect(0, 0, r - l, b - t))
        }
        runCatching { wm.addView(view, lp) }
            .onSuccess { zones[c.id] = Zone(view, lp, wm) }
            .onFailure { LogBuffer.tag("Corners", "corner ${c.id} could not be added", it) }
    }

    private fun removeZones() {
        for (z in zones.values) runCatching { z.wm.removeView(z.view) }
        zones.clear()
    }

    private fun gesturePhrase(c: Corners.Corner): String {
        val parts = ArrayList<String>()
        if (c.tap != "none") parts.add(tr("Tap") + ": " + tr(Corners.gestureTitle(c.tap)))
        if (c.hold != "none") parts.add(tr("Hold") + ": " + tr(Corners.gestureTitle(c.hold)))
        if (c.doubleTap != "none") parts.add(tr("Double-tap") + ": " + tr(Corners.gestureTitle(c.doubleTap)))
        if (c.swipeUp != "none") parts.add(tr("Up") + ": " + tr(Corners.gestureTitle(c.swipeUp)))
        if (c.swipeDown != "none") parts.add(tr("Down") + ": " + tr(Corners.gestureTitle(c.swipeDown)))
        return parts.joinToString(" · ")
    }

    // ---------------------------------------------------------------- touch: tap, hold, swipe

    @SuppressLint("ClickableViewAccessibility")
    private class Toucher(val id: Int) : View.OnTouchListener {
        private var x0 = 0f; private var y0 = 0f; private var t0 = 0L
        private var state = 0 // 0 pending, 1 sliding, 2 held, 3 done
        private var pendingTap: Runnable? = null
        private fun cancelPendingTap() {
            pendingTap?.let { main.removeCallbacks(it) }
            pendingTap = null
        }

        private val hold = Runnable {
            if (state != 0) return@Runnable
            val c = activeCorner(id)
            if (c.hold == "none") return@Runnable
            cancelPendingTap()
            state = 2
            Haptics.heavy(ctx)
            runGesture(c, c.hold)
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val c = activeCorner(id)
            val slop = v.context.dp(12)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (blockedByLock()) { state = 3; return true }
                    x0 = e.rawX; y0 = e.rawY; t0 = SystemClock.uptimeMillis(); state = 0
                    if (c.hold != "none") main.postDelayed(hold, 450)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0; val dy = e.rawY - y0
                    if (state == 0 && abs(dx) + abs(dy) > slop) {
                        main.removeCallbacks(hold)
                        cancelPendingTap()
                        val test = onTest
                        if (test != null) { state = 3; test(id); return true }
                        val inward = if (Corners.isLeft(id)) dx else -dx
                        val vert = if (dy < 0) c.swipeUp else c.swipeDown
                        if (dy != 0f && vert != "none" && abs(dy) > abs(inward)) {
                            state = 3
                            Haptics.click(ctx)
                            runGesture(c, vert)
                            return true
                        }
                        if (!c.swipe) { state = 3; return true }
                        state = 1
                        openSession(c, e.rawX, e.rawY)
                    } else if (state == 1) session?.move(e.rawX, e.rawY)
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(hold)
                    when (state) {
                        1 -> endSession(commit = true)
                        0 -> if (SystemClock.uptimeMillis() - t0 < 450) onTap(v, c)
                    }
                    state = 3
                }
                MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold)
                    if (state == 1) endSession(commit = false)
                    state = 3
                }
            }
            return true
        }

        private fun onTap(v: View, c: Corners.Corner) {
            if (c.doubleTap == "none") {
                if (c.tap != "none") {
                    v.performClick()
                    Haptics.click(ctx)
                    runGesture(c, c.tap)
                }
                return
            }
            val waiting = pendingTap
            if (waiting != null) {
                main.removeCallbacks(waiting)
                pendingTap = null
                v.performClick()
                Haptics.click(ctx)
                if (c.doubleTap != "none") runGesture(c, c.doubleTap)
                return
            }
            val r = Runnable {
                pendingTap = null
                val cur = activeCorner(id)
                if (cur.tap != "none") {
                    Haptics.click(ctx)
                    runGesture(cur, cur.tap)
                }
            }
            pendingTap = r
            main.postDelayed(r, 260)
        }
    }

    private fun runGesture(c: Corners.Corner, g: String) {
        if (blockedByLock()) return
        val msg = when {
            g == "ruler" -> { openSticky(c); null }
            g.startsWith("act:") -> {
                val a = Corners.Act.of(g.removePrefix("act:"))
                openSticky(if (a == c.act) c else c.copy(act = a))
                null
            }
            g == "toggle" -> CornerActions.toggleBack(c.act)
            g.startsWith("tool:") -> Corners.Tool.of(g.removePrefix("tool:"))?.let { CornerActions.runTool(ctx, it) }
            else -> null
        }
        if (msg != null) showPill(c.id, msg)
    }

    // ---------------------------------------------------------------- a swipe in progress

    private abstract class Session(val corner: Corners.Corner, val view: View, val wm: WindowManager, var x0: Float, var y0: Float) {
        val frame = CornerFrame(corner.id, 0f, 0f)
        /** Opened with a tap: it stays open, and a drag anywhere on it changes the value or the pick. */
        var sticky = false
        /** Distance moved away from the corner, in px. */
        fun along(x: Float, y: Float): Float = frame.hx * (x - x0) + frame.vy * (y - y0)
        abstract fun move(x: Float, y: Float)
        abstract fun finish(commit: Boolean)
        /** A new finger on a sticky session carries on from where things are now. */
        open fun rebase(x: Float, y: Float) { x0 = x; y0 = y }
    }

    private class RulerSession(c: Corners.Corner, val ruler: RulerView, wm: WindowManager, x0: Float, y0: Float, val scale: CornerActions.Scale) :
        Session(c, ruler, wm, x0, y0) {
        var start = CornerActions.current(c.act).coerceIn(scale.min, scale.max)
        var value = start

        override fun rebase(x: Float, y: Float) { super.rebase(x, y); start = value }
        private var lastApply = 0L
        private var pending = false

        init {
            ruler.pos = start.toFloat(); ruler.detail = CornerActions.detail(c.act, start)
            ruler.onA11yChange = { nv ->
                val v = nv.coerceIn(scale.min, scale.max)
                if (v != value) {
                    value = v
                    ruler.pos = v.toFloat()
                    ruler.detail = CornerActions.detail(corner.act, v)
                    ruler.note = CornerActions.live(corner.act, v)
                    Haptics.tick(ruler.context)
                }
                if (sticky) {
                    val msg = CornerActions.commit(ruler.context, corner.act, value) ?: ruler.note
                        ?: CornerActions.confirmation(corner.act, value)
                    if (msg != null) showPill(corner.id, msg)
                }
            }
        }

        override fun move(x: Float, y: Float) {
            val step = ruler.context.dpf(scale.stepDp)
            val p = (start + along(x, y) / step).coerceIn(scale.min.toFloat(), scale.max.toFloat())
            ruler.pos = p
            val v = p.roundToInt()
            if (v == value) return
            value = v
            // a tick on every step; on 0–100 scales a stronger click on every ten and at 0
            if (!scale.stops && (v % 10 == 0) && CornerPrefs.haptics) Haptics.click(ruler.context) else Haptics.tick(ruler.context)
            ruler.detail = CornerActions.detail(corner.act, v)
            val now = SystemClock.uptimeMillis()
            if (now - lastApply > 45) { lastApply = now; pending = false; ruler.note = CornerActions.live(corner.act, v) }
            else pending = true
        }

        override fun finish(commit: Boolean) {
            if (!commit) return
            ruler.pos = value.toFloat()
            if (pending) CornerActions.live(corner.act, value)
            val msg = CornerActions.commit(ruler.context, corner.act, value)
            val out = msg ?: ruler.note ?: CornerActions.confirmation(corner.act, value)
            if (out != null) showPill(corner.id, out)
        }
    }

    private class PickSession(c: Corners.Corner, val picker: PickerView, wm: WindowManager, x0: Float, y0: Float) :
        Session(c, picker, wm, x0, y0) {
        private var last = 0
        private var base = 0f
        override fun rebase(x: Float, y: Float) { super.rebase(x, y); base = Math.round(picker.pos).toFloat() }
        override fun move(x: Float, y: Float) {
            val p = base + along(x, y) / picker.context.dpf(52f)
            picker.pos = p
            val i = picker.index()
            if (i != last) {
                last = i
                Haptics.tick(picker.context)
            }
        }

        fun a11yStep(delta: Int) {
            val n = picker.items.size.coerceAtLeast(1)
            picker.pos = (((picker.index() + delta) % n + n) % n).toFloat()
            last = picker.index()
            Haptics.tick(picker.context)
            picker.invalidate()
            val it = picker.items[last]
            if (!it.cancel) picker.announceForAccessibility(it.label)
        }

        override fun finish(commit: Boolean) {
            if (!commit) return
            val it = picker.items[picker.index()]
            if (!it.cancel) it.run()
        }
    }

    private fun overlayLp(touchable: Boolean): WindowManager.LayoutParams {
        val (w, h) = ScreenSize.current(ctx)
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val lp = WindowManager.LayoutParams(w.roundToInt(), h.roundToInt(), GlowController.windowType(), flags, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= 28)
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        return lp
    }

    private val stickyTimeout = Runnable { endSession(commit = false) }

    /** Tap on the line: show the ruler or picker and leave it open for a drag. */
    @SuppressLint("ClickableViewAccessibility")
    private fun openSticky(c: Corners.Corner) {
        openSession(c, 0f, 0f, sticky = true)
        val s = session ?: return
        s.sticky = true
        val slop = ctx.dp(8)
        var moved = false
        var dx0 = 0f; var dy0 = 0f
        s.view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (blockedByLock()) return@setOnTouchListener true
                    main.removeCallbacks(stickyTimeout)
                    moved = false; dx0 = e.rawX; dy0 = e.rawY
                    s.rebase(e.rawX, e.rawY)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && abs(e.rawX - dx0) + abs(e.rawY - dy0) > slop) moved = true
                    if (moved) s.move(e.rawX, e.rawY)
                }
                MotionEvent.ACTION_UP -> endSession(commit = moved)
                MotionEvent.ACTION_CANCEL -> endSession(commit = false)
            }
            true
        }
        main.postDelayed(stickyTimeout, 8000)
    }

    private fun openSession(c: Corners.Corner, x: Float, y: Float, sticky: Boolean = false) {
        endSession(commit = false)
        if (blockedByLock()) return
        removePill()
        val wm = GlowController.windowManager()
        val (w, h) = ScreenSize.current(ctx)
        val frame = CornerFrame(c.id, w, h)
        val s: Session = if (c.act.picker) {
            val items = pickItems(c)
            val pick = PickSession(c, PickerView(ctx, frame, items, tr(if (sticky) "Drag to pick" else "Slide to pick")), wm, x, y)
            pick.picker.onA11yStep = { d -> pick.a11yStep(d) }
            pick.picker.onA11yChoose = { endSession(commit = true) }
            pick
        } else {
            if (c.act == Corners.Act.BRIGHTNESS) ensureDim()
            val sc = CornerActions.scale(c.act)
            RulerSession(c, RulerView(ctx, frame, sc), wm, x, y, sc)
        }
        val lp = overlayLp(touchable = sticky)
        // an overlay that touches pass through must stay a little see-through on Android 12+
        lp.alpha = if (sticky) 1f else 0.92f.coerceAtMost(if (GlowController.overLock()) 1f else 0.8f)
        if (sticky && s is RulerSession) s.ruler.hint = tr("Drag to change · lift to set · tap to close")
        if (runCatching { wm.addView(s.view, lp) }.isFailure) return
        s.view.alpha = 0f
        // a small tick when the ruler or picker appears
        Haptics.tick(ctx)
        s.view.animate().alpha(1f).setDuration(120).start()
        session = s
    }

    /** [instant] skips the fade, so a picker's apps or contacts never linger over the lock screen. */
    private fun endSession(commit: Boolean, instant: Boolean = false) {
        main.removeCallbacks(stickyTimeout)
        val s = session ?: return
        session = null
        // locked since it opened: put things back instead of applying them
        val locked = Waker.locked(ctx)
        runCatching { s.finish(commit && !locked) }
        val v = s.view
        // removeView, not removeViewImmediate: this can run while Android is still handling a touch on it
        if (instant || locked) runCatching { v.animate().cancel(); v.visibility = View.INVISIBLE; s.wm.removeView(v) }
        else v.animate().alpha(0f).setDuration(140).withEndAction { runCatching { s.wm.removeView(v) } }.start()
        if (CornerActions.dimLevel == 0) removeDim()
    }

    // ---------------------------------------------------------------- what the pickers hold

    private fun cancelItem() = PickItem(tr("Cancel"), cancel = true)

    private fun pickItems(c: Corners.Corner): List<PickItem> {
        val out = ArrayList<PickItem>()
        out.add(cancelItem())
        when (c.act) {
            Corners.Act.APPS -> for (pkg in c.apps) {
                if (!Apps.installed(pkg)) continue
                val label = Apps.label(pkg)
                out.add(PickItem(label, icon = Apps.icon(pkg), sub = tr("Lift to open")) {
                    if (CornerActions.openApp(ctx, pkg)) showPill(c.id, trf("Opening %s", label))
                    else showPill(c.id, trf("Could not open %s", label))
                })
            }
            Corners.Act.TOOLS -> for (id in c.tools) {
                val t = Corners.Tool.of(id) ?: continue
                out.add(PickItem(tr(t.title), toolIcon = cornerIcon(t.icon), sub = tr("Lift to use")) {
                    val msg = CornerActions.runTool(ctx, t) ?: tr("Done")
                    showPill(c.id, msg)
                })
            }
            Corners.Act.SPEED -> for (p in c.contacts) {
                out.add(PickItem(p.name, initials = initialsOf(p.name), sub = p.number) {
                    if (CornerActions.dial(ctx, p.number)) showPill(c.id, trf("Opening phone · %s", p.name))
                    else showPill(c.id, tr("No phone app could open"))
                })
            }
            Corners.Act.GLOWS -> for (id in GlowController.activeIds()) {
                val g = Store.get(id) ?: continue
                val rows = NotifBuffer.rows(id)
                val newest = rows.maxByOrNull { it.at }
                val pkg = newest?.pkg ?: g.pkgs.first()
                val n = NotifBuffer.unreadCount(id)
                val line = newest?.let { r ->
                    val who = r.title.ifBlank { Apps.label(r.pkg) }
                    "$who: " + r.text.replace('\n', ' ')
                }
                val sub = listOfNotNull(line, tr("Lift to read")).joinToString("\n")
                out.add(PickItem(if (n > 0) trf("%s · %d new", g.label, n) else g.label, icon = Apps.icon(pkg),
                    ring = g.color, badge = n, sub = sub) {
                    showPill(c.id, trf("Opening %s", g.label))
                    GlowController.openPeek(id)
                })
            }
            Corners.Act.PROFILE -> {
                for (pair in CornerPrefs.appPairs) {
                    if (!Apps.installed(pair.first) || !Apps.installed(pair.second)) continue
                    val label = Apps.label(pair.first) + " + " + Apps.label(pair.second)
                    out.add(PickItem(label, icon = Apps.icon(pair.first), sub = tr("Saved app pair")) {
                        showPill(c.id, CornerActions.openPair(ctx, pair))
                    })
                }
                if (Quiet.hasAccess(ctx)) {
                    for (pkg in CornerActions.recentApps(ctx, 5)) {
                        val label = Apps.label(pkg)
                        out.add(PickItem(label, icon = Apps.icon(pkg), sub = tr("Recent app")) {
                            if (CornerActions.openApp(ctx, pkg)) showPill(c.id, trf("Opening %s", label))
                            else showPill(c.id, trf("Could not open %s", label))
                        })
                    }
                } else {
                    out.add(PickItem(tr("Allow usage access"), toolIcon = cornerIcon("lock"),
                        sub = tr("Recent apps stay hidden without it")) {
                        showPill(c.id, tr("Allow usage access in Glint"))
                        runCatching { ctx.startActivity(Quiet.settingsIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    })
                }
            }
            else -> {}
        }
        if (out.size == 1) {
            val empty = when (c.act) {
                Corners.Act.APPS -> tr("No apps on this corner yet")
                Corners.Act.TOOLS -> tr("No tools on this corner yet")
                Corners.Act.SPEED -> tr("No contacts on this corner yet")
                Corners.Act.PROFILE -> tr("No recent apps or saved pairs yet")
                else -> tr("Nothing is glowing")
            }
            out[0] = PickItem(tr("Cancel"), cancel = true)
            out.add(PickItem(empty, cancel = true))
        }
        return out
    }

    // ---------------------------------------------------------------- extra dim

    private fun ensureDim() {
        if (dimView != null) return
        val wm = GlowController.windowManager()
        val v = View(ctx).apply { setBackgroundColor(Color.BLACK) }
        val lp = overlayLp(false)
        val (w, h) = ScreenSize.current(ctx)
        val big = maxOf(w, h).roundToInt() + ctx.dp(200)
        lp.width = big; lp.height = big; lp.x = -ctx.dp(100); lp.y = -ctx.dp(100)
        lp.alpha = (CornerActions.dimLevel / 30f * 0.8f).coerceIn(0f, 0.8f)
        lp.title = "Glint extra dim"
        if (runCatching { wm.addView(v, lp) }.isSuccess) { dimView = v; dimWm = wm }
    }

    /** Darkness below 0, from 0 (none) to 30 (darkest Android lets an overlay go). */
    fun setDim(level: Int) {
        if (!::ctx.isInitialized) return
        if (level <= 0) { if (session == null) removeDim() else updateDimAlpha(0f); return }
        ensureDim()
        updateDimAlpha((level / 30f * 0.8f).coerceIn(0f, 0.8f))
    }

    private fun updateDimAlpha(a: Float) {
        val v = dimView ?: return
        val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
        lp.alpha = a
        runCatching { dimWm?.updateViewLayout(v, lp) }
    }

    private fun removeDim() {
        val v = dimView ?: return
        runCatching { dimWm?.removeView(v) }
        dimView = null; dimWm = null
    }

    // ---------------------------------------------------------------- stay awake

    /** Turns "Stay awake" on or off; returns true when it is now on. */
    fun toggleAwake(): Boolean {
        if (awakeView != null) { removeAwake(); return false }
        val wm = GlowController.windowManager()
        val v = View(ctx)
        val lp = WindowManager.LayoutParams(1, 1, GlowController.windowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.LEFT
        if (runCatching { wm.addView(v, lp) }.isFailure) return false
        awakeView = v; awakeWm = wm
        return true
    }

    fun awakeOn(): Boolean = awakeView != null

    private fun removeAwake() {
        val v = awakeView ?: return
        runCatching { awakeWm?.removeView(v) }
        awakeView = null; awakeWm = null
    }

    // ---------------------------------------------------------------- the small note beside a corner

    fun showPill(id: Int, msg: String) {
        if (!::ctx.isInitialized) return
        main.post {
            removePill()
            // a pill can hold a copied code: never on a locked or dark screen
            if (Waker.locked(ctx) || !Waker.interactive(ctx, fresh = true)) return@post
            val wm = GlowController.windowManager()
            val lines = msg.split('\n')
            val tv = TextView(ctx).apply {
                text = if (lines.size > 1) android.text.SpannableStringBuilder(lines[0]).apply {
                    setSpan(FontSpan(F.semibold), 0, length, 0)
                    append("\n")
                    val s = length
                    append(lines.drop(1).joinToString("\n"))
                    setSpan(android.text.style.ForegroundColorSpan(C.DIM), s, length, 0)
                    setSpan(android.text.style.AbsoluteSizeSpan(12, true), s, length, 0)
                } else lines[0]
                setTextColor(C.TEXT)
                textSize = 14f
                typeface = F.medium
                setPadding(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = ctx.dpf(22f); setColor((C.SURFACE and 0x00FFFFFF) or 0xF2000000.toInt()); setStroke(ctx.dp(1), C.LINE_STRONG)
                }
                elevation = ctx.dpf(8f)
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, GlowController.windowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT)
            lp.gravity = (if (Corners.isTop(id)) Gravity.TOP else Gravity.BOTTOM) or (if (Corners.isLeft(id)) Gravity.LEFT else Gravity.RIGHT)
            lp.x = ctx.dp(16); lp.y = ctx.dp(110)
            lp.alpha = 0.8f.coerceAtLeast(if (GlowController.overLock()) 1f else 0.8f)
            if (runCatching { wm.addView(tv, lp) }.isFailure) return@post
            pill = tv; pillWm = wm
            tv.alpha = 0f; tv.animate().alpha(1f).setDuration(140).start()
            if (Prefs.announce) tv.announceForAccessibility(msg.replace('\n', ' '))
            main.postDelayed(pillGone, 2600)
        }
    }

    private fun removePill() {
        main.removeCallbacks(pillGone)
        val v = pill ?: return
        runCatching { pillWm?.removeView(v) }
        pill = null; pillWm = null
    }
}
