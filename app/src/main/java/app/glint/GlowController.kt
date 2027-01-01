package app.glint

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Notification
import android.content.ComponentCallbacks2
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
import android.view.Choreographer
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min

/**
 * Owns everything Glint draws over other apps: the edge strips, the peek panel and parked bubbles.
 * All calls happen on the main thread.
 */
@SuppressLint("StaticFieldLeak")
object GlowController {

    private const val UNDO_MS = 3_000L
    private const val DOUBLE_TAP_MS = 320L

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
    private val prefs = Prefs
    private val ui: Ui by lazy { Ui(ctx) }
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
    /** What the open panel shows; it is only rebuilt when this changes. */
    private var lastPanelRowKeys: List<String> = emptyList()
    private var replying = false
    private var undoGlow: String? = null
    private var undoRows: List<NotifBuffer.Row> = emptyList()
    private val undoExpire = Runnable { commitUndo() }
    /** The small "Cleared · Undo" chip left beside a glow cleared by double-tap. */
    private var undoPill: View? = null

    private var framing = false
    private var lastRotation = -1
    private var rebuildPosted = false
    /**
     * The animation follows the display's own refresh (so motion is even), but redraws only about
     * 30 times a second whatever the refresh rate: every 2nd frame at 60 Hz, every 4th at 120 Hz.
     */
    private val choreo: Choreographer by lazy { Choreographer.getInstance() }
    private var lastFrameNs = 0L
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (strips.isEmpty()) { framing = false; return }
            if (!Waker.interactive(ctx)) { framing = false; return }
            // battery saver: one steady frame, no animation loop
            if (lowPower) {
                for (s in strips.values) s.view.invalidate()
                framing = false; return
            }
            if (frameTimeNanos - lastFrameNs >= 30_000_000L) {
                lastFrameNs = frameTimeNanos
                var any = false
                for (id in strips.keys) if (tick(id)) any = true
                // every glow has settled: nothing moves, so nothing needs drawing until one does
                if (!any) { framing = false; return }
            }
            choreo.postFrameCallback(this)
        }
    }

    // ---------------------------------------------------------------- settling and pieces of light

    private val calm = Calm()
    private class Pieces(val glow: Glow, val rows: Int, val look: Int, val marks: List<Mark>)
    private val pieces = HashMap<String, Pieces>()

    private fun settleMs(): Long = Prefs.settleAfter * 1000L

    /** 0 while a glow moves, 1 once it holds a soft, still line. */
    fun calmLevel(id: String): Float = calm.level(id, SystemClock.elapsedRealtime(), settleMs())

    /** The pieces of light this glow shows right now; worked out again only when something changed. */
    fun marks(id: String): List<Mark> {
        val g = Store.get(id) ?: return emptyList()
        val had = pieces[id]
        if (had != null && had.glow === g && had.rows == NotifBuffer.version && had.look == segVersion) return had.marks
        val rows = NotifBuffer.version
        val m = Marks.build(g, NotifBuffer.rows(id), Prefs.showCount, Prefs.markCalls)
        pieces[id] = Pieces(g, rows, segVersion, m)
        return m
    }

    /** False once every piece of a glow holds still. A missed call never does until it's seen. */
    fun moving(id: String): Boolean = marks(id).let { m -> m.any { it.call } || (calmLevel(id) < 1f && m.any { it.moves }) }

    /** Draws the next frame of one glow, unless it has settled and been drawn that way. */
    private fun tick(id: String): Boolean {
        val s = strips[id] ?: return false
        val m = marks(id)
        val call = m.any { it.call }
        val moves = m.any { it.moves }
        // a bar that only fills still gets its arrival flash
        val flash = SystemClock.elapsedRealtime() - s.view.arrivalAt < 1000L
        if (!call && !flash && (!moves || calm.settled(id, settleMs()))) return false
        s.view.invalidate()
        if (calmLevel(id) >= 1f) calm.settle(id)
        return call || flash || (moves && !calm.settled(id, settleMs()))
    }

    /** Redraws one glow after its messages or look changed, and gets it moving if it should be. */
    private fun redraw(id: String) {
        strips[id]?.view?.invalidate()
        startFrames()
        startSeconds()
    }

    /** What glows show changed in Settings: work out every glow again and let it move. */
    fun looksChanged() {
        if (!::ctx.isInitialized) return
        segVersion++
        calm.restart(SystemClock.elapsedRealtime())
        for (id in strips.keys.toList()) redraw(id)
        if (LockActivity.showing) LockActivity.refresh()
    }

    private fun startFrames() {
        if (!::ctx.isInitialized || framing || lowPower || strips.isEmpty() || !Waker.interactive(ctx)) return
        framing = true
        lastFrameNs = 0L
        choreo.postFrameCallback(frame)
    }

    /** Restarts the loop even if a stale frame is still queued, so a fast screen-off/on cannot strand it. */
    fun resumeFrames() {
        if (::ctx.isInitialized) { calm.screenOn(SystemClock.elapsedRealtime()); startSeconds(); syncLight(); main.postDelayed({ sayBattery() }, 900) }
        if (!::ctx.isInitialized || lowPower || strips.isEmpty() || !Waker.interactive(ctx)) return
        choreo.removeFrameCallback(frame)
        framing = true
        lastFrameNs = 0L
        choreo.postFrameCallback(frame)
    }

    // ---------------------------------------------------------------- timers tick once a second

    private var ticking = false
    private val second = object : Runnable {
        override fun run() {
            val ids = strips.keys.filter { id -> marks(id).any { it.fill?.timer == true } }
            if (ids.isEmpty() || !Waker.interactive(ctx)) { ticking = false; return }
            for (id in ids) strips[id]?.view?.invalidate()
            main.postDelayed(this, 1000L)
        }
    }

    private fun startSeconds() {
        if (ticking || strips.keys.none { id -> marks(id).any { it.fill?.timer == true } }) return
        ticking = true
        main.postDelayed(second, 1000L)
    }

    private var quietPolling = false
    private val quietPoll = object : Runnable {
        override fun run() {
            if (held.isEmpty()) { quietPolling = false; return }
            if (!Quiet.shouldHold(ctx)) {
                val ids = held.toList()
                held.clear()
                ids.forEach { if (NotifBuffer.count(it) > 0 && Store.get(it)?.let(::resting) == false) reveal(it, wake = false) }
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
        LogBuffer.debug = (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        F.init(ctx)
        Prefs.init(ctx)
        Theme.apply(ctx)
        baseWm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        ctx.registerComponentCallbacks(object : ComponentCallbacks2 {
            // rotation, folding and unfolding all arrive here: re-fit every glow to the new screen
            override fun onConfigurationChanged(newConfig: Configuration) {
                // the phone's dark theme may have changed: panels opened from now on follow it
                Theme.apply(ctx)
                lastRotation = rotation()
                scheduleRebuild()
            }
            // Android is short of memory: let go of what can be loaded again later
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onLowMemory() { Apps.trim(); NotifBuffer.dropImages() }
            @Suppress("DEPRECATION")
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
                    Apps.trim()
                    // photos only go when memory is really tight; the panel can do without them
                    if (level != ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) NotifBuffer.dropImages()
                }
            }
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
        checkPause()
        Ambient.onChange = { for (s in strips.values) s.view.invalidate() }
        syncLater()
        // the corner lines and their touch zones; without this the Corners tab does nothing
        CornerController.init(ctx)
    }

    /** The window manager and window type Glint draws with right now (corners use the same). */
    fun windowManager(): WindowManager = wm
    /** True while the lock-screen accessibility service is connected and drawing. */
    fun accessOn(): Boolean = accessWm != null
    fun windowType(): Int = winType

    // ---------------------------------------------------------------- quiet the glows for a while

    private val pauseEnd = Runnable { checkPause() }

    /** Pauses every glow until [at] (wall-clock millis); 0 resumes now. */
    fun pauseUntil(at: Long) {
        if (!::ctx.isInitialized) return
        Prefs.raw().edit().putLong("paused_until", at).apply()
        main.removeCallbacks(pauseEnd)
        if (at <= System.currentTimeMillis()) { if (Prefs.paused) applyPause(false); notifyChanged(); return }
        applyPause(true)
        main.postDelayed(pauseEnd, (at - System.currentTimeMillis()).coerceAtMost(6 * 3600_000L))
        notifyChanged()
    }

    /** Ends a timed pause that has run out (also checked when the screen turns on). */
    fun checkPause() {
        if (!::ctx.isInitialized) return
        val at = Prefs.raw().getLong("paused_until", 0L)
        if (at == 0L) return
        val left = at - System.currentTimeMillis()
        if (left <= 0) {
            Prefs.raw().edit().putLong("paused_until", 0L).apply()
            if (Prefs.paused) applyPause(false); notifyChanged()
        } else {
            main.removeCallbacks(pauseEnd)
            main.postDelayed(pauseEnd, left.coerceAtMost(6 * 3600_000L))
        }
    }

    /** When a timed pause ends, or 0. */
    fun pausedUntil(): Long = if (::ctx.isInitialized && Prefs.paused) Prefs.raw().getLong("paused_until", 0L) else 0L

    /** Quiet-hours check cached for 1 second so every glow frame doesn't rebuild a Calendar. */
    @Volatile private var quietCached = false
    @Volatile private var quietCheckedAt = 0L

    /** True when quiet hours are active (cached briefly). */
    fun quietNowCached(): Boolean {
        val now = System.currentTimeMillis()
        if (now - quietCheckedAt >= 1000L) {
            quietCheckedAt = now
            quietCached = Rules.quietNow()
        }
        return quietCached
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
            val was = if (plugged < 0) -1 else batteryPct
            if (level >= 0 && scale > 0) batteryPct = level * 100 / scale
            val st = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
            charging = st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || st == android.os.BatteryManager.BATTERY_STATUS_FULL
            val plug = i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0)
            // only the moment of plugging in counts, not finding the phone already plugged at the start
            if (plugged == 0 && plug != 0) pluggedIn()
            val full = plug != 0 && (batteryPct >= 100 || st == android.os.BatteryManager.BATTERY_STATUS_FULL)
            when {
                plug == 0 -> {
                    fullSaid = false
                    if (batteryNote == FULL) batteryNote = 0
                    if (was > LOW_AT && batteryPct <= LOW_AT) { batteryNote = LOW; sayBattery() }
                }
                // already full when plugged in, or when Glint started: nothing has just finished
                full && (plugged <= 0) -> fullSaid = true
                full && !fullSaid -> { fullSaid = true; batteryNote = FULL; sayBattery() }
            }
            if (plug != 0 && batteryNote == LOW) batteryNote = 0
            plugged = plug
        }
        refreshPower()
    }

    /** What the phone is plugged into: 0 nothing, -1 not known yet. */
    private var plugged = -1
    private var chargeShownAt = 0L

    /** Shows the battery level along the bottom edge for a few seconds. */
    private fun pluggedIn() {
        if (!Prefs.chargeGlow || Prefs.paused) return
        val now = SystemClock.elapsedRealtime()
        // a loose cable or a wireless pad can connect over and over
        if (chargeShownAt != 0L && now - chargeShownAt < 15_000L) return
        chargeShownAt = now
        // the phone lights its own screen first
        main.postDelayed({ if (edgeFree()) EdgeLight.charge(ctx, batteryPct) }, 500)
    }

    private val LOW_AT = 15
    private val LOW = 1
    private val FULL = 2
    /** Something to say about the battery that hasn't been seen yet: [LOW], [FULL] or 0. */
    private var batteryNote = 0
    private var fullSaid = false

    /** Shows the note now, or when the screen is next on: it never wakes the phone for this. */
    private fun sayBattery() {
        val note = batteryNote
        if (note == 0 || !::ctx.isInitialized) return
        if ((note == LOW && !Prefs.lowGlow) || (note == FULL && !Prefs.fullGlow) || Prefs.paused) { batteryNote = 0; return }
        if (!edgeFree()) return
        batteryNote = 0
        if (note == LOW) EdgeLight.charge(ctx, batteryPct, trf("Battery low · %d%%", batteryPct))
        else EdgeLight.charge(ctx, 100, tr("Fully charged"))
    }

    /** True when a band of light may be drawn right now. */
    private fun edgeFree(): Boolean = canDraw() && Waker.interactive(ctx, fresh = true) &&
        !(Waker.locked(ctx) && !Prefs.lockGlow) && !Quiet.shouldHold(ctx)

    // ---------------------------------------------------------------- a ringing phone

    private var ringKey: String? = null

    /** A call is coming in for this glow: its whole edge lights in the caller's colour. */
    fun ring(key: String, id: String, names: List<String>) {
        if (!::ctx.isInitialized || ringKey == key) return
        val g = Store.get(id) ?: return
        if (!Prefs.ringGlow || Prefs.paused || !g.enabled || resting(g) || !edgeFree()) return
        ringKey = key
        val who = People.find(g.people, *names.toTypedArray())
        val anim = who?.animation?.takeIf { it.isNotEmpty() } ?: "Wave"
        EdgeLight.ring(ctx, screenEdge(g).first, Mark(who?.color ?: g.color, anim, Marks.PERSON, g.tune(anim)))
    }

    fun ringEnd(key: String) {
        if (ringKey != key) return
        ringKey = null
        EdgeLight.stopRing()
    }

    /** Puts the ring out if its call is no longer among the phone's notifications. */
    fun ringKeep(keys: Set<String>) { ringKey?.let { if (it !in keys) ringEnd(it) } }

    /** A band of light came or went: glows on its edge step aside or return. */
    fun edgesChanged() {
        val hidden = lockHidden()
        for (s in strips.values) s.vis.visibility = if (hidden || EdgeLight.covers(s.edge)) View.GONE else View.VISIBLE
    }

    /** Uses the light sensor only while a glow is on a lit screen. */
    fun syncLight() { if (::ctx.isInitialized) Ambient.sync(ctx, strips.isNotEmpty() && Waker.interactive(ctx)) }

    // ---------------------------------------------------------------- snoozes, hours and reminders

    /** When each glow pulses once more if it is still unread. */
    private val reminders = HashMap<String, Long>()
    private val nextMoment by lazy { NextMoment(ctx) { moment() } }

    /** True while a glow is snoozed, outside its hours or left out of the mode that is on: messages are kept, nothing lights. */
    fun resting(g: Glow): Boolean = Snoozes.until(g.id) > 0L || !g.schedule.allows(System.currentTimeMillis()) || !Modes.allows(g.id)

    /** Lights, rests and reminds whatever is due now, then waits for what comes next. */
    fun moment() {
        if (!::ctx.isInitialized) return
        val now = System.currentTimeMillis()
        val back = Snoozes.expire(now)
        for (g in Store.all()) {
            if (!g.enabled) continue
            if (resting(g)) { if (isActive(g.id)) hide(g.id) }
            // the end of a snooze is a reminder; a glow's hours starting is not
            else if (!isActive(g.id) && g.id !in held && NotifBuffer.count(g.id) > 0) arrive(g.id, quietly = g.id !in back)
        }
        for (id in reminders.filterValues { it <= now }.keys.toList()) {
            reminders.remove(id)
            if (isActive(id) && panelId != id && NotifBuffer.unreadCount(id) > 0) remind(id)
        }
        syncLater()
    }

    /** Another mode, or none: light what may light now and rest the others. */
    fun modeChanged() {
        if (!::ctx.isInitialized) return
        moment()
        notifyChanged()
    }

    /** Pulses a waiting glow once more, waking the screen only if a new message could. */
    private fun remind(id: String) {
        val g = Store.get(id) ?: return
        val now = SystemClock.elapsedRealtime()
        calm.fresh(id, now)
        strips[id]?.view?.arrivalAt = now
        redraw(id)
        if (Rules.wakeAllowed(g)) Waker.onArrival(ctx)
    }

    private fun syncLater() {
        if (!::ctx.isInitialized) return
        val now = System.currentTimeMillis()
        val soon = listOf(Snoozes.next(), reminders.values.minOrNull() ?: 0L).filter { it > 0L }.minOrNull() ?: 0L
        val hours = Store.all().filter { it.enabled && it.schedule.on }.map { it.schedule.nextChange(now) }.filter { it > 0L }.minOrNull() ?: 0L
        val at = listOf(soon, hours).filter { it > 0L }.minOrNull() ?: 0L
        nextMoment.set(at, wake = at == soon && Prefs.wake)
    }

    private fun armReminder(id: String) {
        val after = Prefs.remindAfter
        if (after > 0 && NotifBuffer.unreadCount(id) > 0) reminders[id] = System.currentTimeMillis() + after * 60_000L
        else reminders.remove(id)
    }

    /** The reminder setting changed: what is waiting now counts from now. */
    fun remindersChanged() {
        reminders.clear()
        for (id in active.keys) armReminder(id)
        syncLater()
    }

    /** Puts a glow off until [until]. Messages that arrive meanwhile wait with it. */
    fun snooze(id: String, until: Long) {
        if (!::ctx.isInitialized || Store.get(id) == null) return
        Snoozes.set(id, until)
        hide(id)
        syncLater()
    }

    fun endSnooze(id: String) {
        Snoozes.end(id)
        moment()
        notifyChanged()
    }

    /** Re-fits every glow (after the rotation setting changes). */
    fun refit() = rebuildAll()

    /** Re-checks the battery-saver rule (also called when the setting changes). */
    fun refreshPower() {
        if (!::ctx.isInitialized) return
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val low = Prefs.reduceMotion || (Prefs.batterySaver && ((batteryPct <= 15 && !charging) || pm.isPowerSaveMode))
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
    fun screenEdge(g: Glow): Pair<Int, Boolean> =
        screenEdgeForRotation(g.edge, rotation(), Prefs.followRotation)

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
        // a battery note the lock screen held back can show now
        main.postDelayed({ sayBattery() }, 900)
        val hidden = lockHidden()
        val vis = if (hidden) View.GONE else View.VISIBLE
        for (s in strips.values) s.touch.visibility = vis
        edgesChanged()
        syncLight()
        for (b in bubbles.values) b.first.visibility = vis
        if (hidden && panelId != null) closePanel(clearRead = false)
    }

    private fun lockHidden() = accessWm != null && !Prefs.lockGlow && Waker.locked(ctx)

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
        removeUndoPill()
        closeHoldMenu()
        ringKey = null
        EdgeLight.stopAll()
        closePanel(clearRead = false)
        for (id in strips.keys.toList()) removeStrip(id)
        for (id in bubbles.keys.toList()) removeBubble(id)
        accessWm = next
        segVersion++
        for (id in active.keys.toList()) show(id)
        CornerController.rebuild()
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

    /** Pauses until resumed, or resumes, every glow (Quick Settings tile). Ends any timed pause. */
    fun setPaused(paused: Boolean) {
        if (!::ctx.isInitialized) return
        // a timer left from an earlier pause must not end this one
        main.removeCallbacks(pauseEnd)
        Prefs.raw().edit().putLong("paused_until", 0L).apply()
        applyPause(paused)
    }

    /** Resuming re-lights what's still in the shade. */
    private fun applyPause(paused: Boolean) {
        Prefs.paused = paused
        runCatching { Shortcuts.sync(ctx) }
        if (paused) {
            closePanel(clearRead = false)
            ringKey = null
            EdgeLight.stopAll()
            active.keys.toList().forEach { hide(it) }
        } else {
            EdgeListener.rescan()
        }
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun notifyChanged() = listeners.toList().forEach { it() }
    fun changed() = notifyChanged()

    // ---------------------------------------------------------------- arrivals

    /**
     * @param quietly for notifications that were already there: light the glow, but don't wake or pop open.
     * @param repeat the app posted the same thing again: a settled glow stays settled.
     */
    fun arrive(id: String, test: Boolean = false, quietly: Boolean = false, repeat: Boolean = false) {
        if (!::ctx.isInitialized) return
        val g = Store.get(id) ?: return
        if (!g.enabled) return
        // paused from the Quick Settings tile: track arrivals, but light nothing
        if (!test && Prefs.paused) return
        // snoozed, or outside its hours: the messages wait, and light up when that ends
        if (!test && resting(g)) { syncLater(); notifyChanged(); return }
        if (!test && Quiet.shouldHold(ctx)) {
            held.add(id)
            if (!quietPolling) { quietPolling = true; main.postDelayed(quietPoll, 2500) }
            notifyChanged()
            return
        }
        val loud = test || Rules.wakeAllowed(g)
        reveal(id, wake = !quietly && loud, autoOpen = !quietly && loud, fresh = !repeat)
    }

    /** Why a message for [g] would stay dark right now, or null when it lights. */
    fun darkBecause(g: Glow): Why? = when {
        Prefs.paused -> Why.PAUSED
        Snoozes.until(g.id) > 0L -> Why.SNOOZED
        !g.schedule.allows(System.currentTimeMillis()) -> Why.HOURS
        !Modes.allows(g.id) -> Why.MODE
        Quiet.shouldHold(ctx) -> Why.QUIET_APP
        !canDraw() -> Why.NO_PERMISSION
        else -> null
    }

    private fun reveal(id: String, wake: Boolean, autoOpen: Boolean = wake, fresh: Boolean = true) {
        if (canDraw()) Misses.lit(id)
        if (fresh || !calm.known(id)) calm.fresh(id, SystemClock.elapsedRealtime())
        if (fresh) { armReminder(id); syncLater() }
        active[id] = SystemClock.elapsedRealtime()
        segVersion++
        show(id)
        if (panelId == id) refreshPanel()
        val canOpen = Waker.interactive(ctx, fresh = true) && !Waker.locked(ctx)
        if (autoOpen && Prefs.openOnArrival && canOpen && panelId != id) openPeek(id)
        if (wake) Waker.onArrival(ctx) else if (LockActivity.showing) LockActivity.refresh()
        if (wake || autoOpen) announce(id)
        notifyChanged()
    }

    /** Tells TalkBack (or another screen reader) that a glow lit: "WhatsApp glowing, 3 new". */
    private fun announce(id: String) {
        if (!Prefs.announce) return
        val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager ?: return
        if (!am.isEnabled || !am.isTouchExplorationEnabled) return
        val g = Store.get(id) ?: return
        val n = NotifBuffer.unreadCount(id)
        @Suppress("DEPRECATION")
        val e = android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_ANNOUNCEMENT)
        e.packageName = ctx.packageName
        e.className = javaClass.name
        e.text.add(if (n > 0) trf("%1\$s glowing, %2\$d new", g.label, n) else trf("%s glowing", g.label))
        runCatching { am.sendAccessibilityEvent(e) }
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

    private fun rememberClear(id: String, rows: List<NotifBuffer.Row>) {
        if (rows.isEmpty()) return
        val same = undoGlow == id
        if (!same && undoGlow != null) commitUndo()
        undoGlow = id
        undoRows = (if (same) undoRows + rows else rows).distinctBy { it.key }
        main.removeCallbacks(undoExpire)
        main.postDelayed(undoExpire, UNDO_MS)
    }

    private fun commitUndo() {
        main.removeCallbacks(undoExpire)
        removeUndoPill()
        val id = undoGlow
        val rows = undoRows
        undoGlow = null
        undoRows = emptyList()
        if (rows.isNotEmpty() && Prefs.clearShadeOnReply) {
            // one look at the shade for all rows; null (can't tell) counts as "still there"
            val shade = EdgeListener.shadeKeys()
            for (r in rows) {
                if (NotifBuffer.find(r.key) == null && (shade == null || r.key in shade)) {
                    EdgeListener.clearFromShade(r.key, null)
                }
            }
        }
        NotifBuffer.pruneImages()
        if (id != null) {
            if (NotifBuffer.count(id) == 0) hide(id) else rowsChanged(id)
        }
    }

    private fun restoreCleared(): Boolean {
        val id = undoGlow ?: return false
        val rows = undoRows
        main.removeCallbacks(undoExpire)
        removeUndoPill()
        undoGlow = null
        undoRows = emptyList()
        // inShade fails open when the listener is down: rows may briefly reappear even if their
        // notification was already dismissed. scanActive() prunes them on the next reconnect.
        val shade = EdgeListener.shadeKeys()
        val alive = rows.filter { it.key.startsWith("glint-test-") || shade == null || it.key in shade }
        if (alive.isEmpty()) return false
        NotifBuffer.restore(alive)
        if (isActive(id)) rowsChanged(id) else arrive(id, quietly = true)
        return true
    }

    /** Rows for this glow changed (cleared, read elsewhere). */
    fun rowsChanged(id: String) {
        if (NotifBuffer.count(id) == 0) {
            // nothing left to read: put the panel away rather than leave an empty card on screen
            if (panelId == id) closeEmptyPanel(id) else hide(id)
            return
        }
        if (panelId == id) refreshPanel()
        strips[id]?.touch?.contentDescription = describe(id)
        bubbles[id]?.first?.invalidate()
        redraw(id)
        if (LockActivity.showing) LockActivity.refresh()
        notifyChanged()
    }

    /** A download or timer on a lit glow moved along: redraw it, and nothing more. */
    fun progressed(id: String) {
        if (panelId == id) refreshPanel()
        strips[id]?.touch?.contentDescription = describe(id)
        bubbles[id]?.first?.invalidate()
        redraw(id)
        if (LockActivity.showing) LockActivity.refresh()
    }

    /** What screen readers say for a glow's touch target: app, how much is waiting, how to use it. */
    private fun describe(id: String): CharSequence {
        val g = Store.get(id) ?: return ""
        val n = NotifBuffer.unreadCount(id)
        val sb = StringBuilder(g.label).append(". ")
        val fill = NotifBuffer.rows(id).firstNotNullOfOrNull { it.fill }
        if (n > 0 || fill == null) sb.append(if (n == 1) tr("1 new message") else trf("%d new messages", n))
        if (fill != null) {
            if (n > 0) sb.append(". ")
            sb.append(if (fill.known) trf("%d%% done", fill.percent()) else tr("In progress"))
        }
        if (Prefs.markCalls && NotifBuffer.rows(id).any { it.missedCall }) sb.append(". ").append(tr("Missed call"))
        if (Prefs.doubleTap) sb.append(". ").append(tr("Tap twice to clear"))
        sb.append(". ").append(tr("Tap to open")).append(". ").append(tr("Hold to snooze"))
        return sb
    }

    fun hide(id: String) {
        active.remove(id)
        segVersion++
        held.remove(id)
        calm.forget(id)
        pieces.remove(id)
        reminders.remove(id)
        removeStrip(id)
        removeBubble(id)
        if (panelId == id) closePanel(clearRead = false)
        layoutStrips()
        if (LockActivity.showing) LockActivity.refresh()
        notifyChanged()
    }

    /**
     * The panel ran out of rows: close it, and if the clear can still be undone leave the same
     * "Cleared · Undo" chip beside the glow that a double-tap clear leaves behind.
     */
    private fun closeEmptyPanel(id: String) {
        val (w, _) = ScreenSize.current(ctx)
        // where the chip goes: the glow's run on the edge, or the parked bubble's spot
        val seg = strips[id]?.let { Seg(it.edge, it.start, it.len) }
            ?: bubbles[id]?.second?.let { lp ->
                val edge = if (lp.x + ctx.dp(30) < w / 2) 0 else 1
                Seg(edge, lp.y.toFloat(), ctx.dp(60).toFloat())
            }
        val undoable = undoGlow == id && undoRows.isNotEmpty()
        closePanel(clearRead = false, keepUndo = true)
        hide(id)
        if (undoable && seg != null) showUndoPill(seg)
    }

    /** Called by the edit screen after any change. */
    fun glowChanged(id: String) {
        if (!::ctx.isInitialized) return
        val g = Store.get(id)
        if (g == null) {
            if (undoGlow == id) {
                main.removeCallbacks(undoExpire)
                undoGlow = null
                undoRows = emptyList()
            }
            NotifBuffer.clear(id)
            parked.remove(id)
            Snoozes.end(id)
            if (g == null) Misses.forget(id)
            hide(id)
            return
        }
        if (!g.enabled) { hide(id); return }
        // strips read their glow live; re-placing picks up edge, spot, length, thickness and bloom
        segVersion++
        layoutStrips()
        // let it move again, so a new colour or animation can be seen
        if (isActive(id)) calm.fresh(id, SystemClock.elapsedRealtime())
        redraw(id)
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
            // the arrival flash needs frames, which a settled glow no longer gets
            if (!calm.settled(id, settleMs())) s?.view?.arrivalAt = SystemClock.elapsedRealtime()
            layoutStrips()
            redraw(id)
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
        val specs = ids.mapNotNull { id ->
            Store.get(id)?.let { g ->
                val (edge, reversed) = screenEdge(g)
                GlowSegSpec(g.id, edge, reversed, g.position, g.length)
            }
        }
        return layoutSegments(specs, w, h, ctx.dpf(6f), ctx.dpf(12f))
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
        // room for the thicker line a missed call draws
        val pad = ctx.dpf(g.bloom.toFloat()) * 2.4f + thick * GlowStrip.CALL_THICKER
        // The hit area follows the brighter part of the bloom instead of just the thin lit bar,
        // so tapping what you can see works. "Easier to tap glows" widens it further.
        val tw = ctx.dpf(glowTouchWidthDp(g.thickness.toFloat(), g.bloom.toFloat(), Prefs.wideTouch))
        s.view.pad = pad
        s.view.stripLen = len
        s.view.edge = edge
        val bend = Curve.bend(ctx, w, h)?.takeIf { it.touches(edge, start, len) }
        s.view.bend = bend
        s.view.from = start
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
        if (bend != null) {
            // round a corner the light needs the corner's own square as well
            val l = bend.primary(edge)
            val deep = maxOf(pad, bend.r + thick * 2f)
            val a = if (start < bend.r) minOf(start - pad, 0f) else start - pad
            var b = start + len + pad
            if (start < bend.r) b = maxOf(b, bend.r)
            if (start + len > l - bend.r) b = maxOf(b, l)
            val from = if (start + len > l - bend.r) minOf(a, l - bend.r) else a
            if (edge < 2) {
                s.vlp.width = deep.toInt(); s.vlp.height = (b - from).toInt()
                s.vlp.x = if (edge == 0) 0 else (w - deep).toInt(); s.vlp.y = from.toInt()
            } else {
                s.vlp.width = (b - from).toInt(); s.vlp.height = deep.toInt()
                s.vlp.x = from.toInt(); s.vlp.y = if (edge == 2) 0 else (h - deep).toInt()
            }
        }
        s.view.ox = s.vlp.x.toFloat(); s.view.oy = s.vlp.y.toFloat()
        s.view.invalidate()
        runCatching { wm.updateViewLayout(s.vis, s.vlp) }
        runCatching { wm.updateViewLayout(s.touch, s.tlp) }
        s.touch.contentDescription = describe(s.id)
    }

    internal fun overlayLp(touchable: Boolean): WindowManager.LayoutParams {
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
        val touch = View(ctx).apply { contentDescription = describe(id) }
        val s = Strip(id, view, vis, overlayLp(false), touch, overlayLp(true))

        val gesture = GlowGesture(
            ctx.dpf(18f), ctx.dpf(28f), ctx.dpf(56f), DOUBLE_TAP_MS
        )
        val hold = Runnable {
            if (gesture.hold()) Haptics.heavy(touch.context)
        }
        val tapOpen = Runnable { if (Store.get(id)?.enabled == true) openPeek(id) }
        /**
         * Two taps in quick succession: clear this glow without opening anything. Like swiping rows
         * away in the panel, it can be undone for a few seconds, and it only leaves the notification
         * shade when "Clear from the notification shade too" is on (that happens when the undo window ends).
         */
        fun dismiss() {
            val rows = NotifBuffer.rows(id)
            if (rows.isEmpty()) return
            Haptics.click(touch.context)
            val where = Seg(s.edge, s.start, s.len)
            NotifBuffer.clear(id, keepImages = true)
            rememberClear(id, rows)
            hide(id)
            showUndoPill(where)
        }
        touch.setOnTouchListener { v, ev ->
            val g = Store.get(id) ?: return@setOnTouchListener false
            val vertical = s.edge < 2
            val (w, h) = ScreenSize.current(ctx)
            val primary = if (vertical) h else w
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gesture.down(ev.rawX, ev.rawY, s.edge, s.start)
                    main.removeCallbacks(tapOpen)
                    s.view.press(true)
                    main.postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val opened = gesture.move(ev.rawX, ev.rawY)
                    if (gesture.mode != GlowGesture.Mode.TAP && gesture.mode != GlowGesture.Mode.HOLD)
                        main.removeCallbacks(hold)
                    if (gesture.mode == GlowGesture.Mode.HOLD) {
                        place(s, s.edge, (gesture.startAt + gesture.along).coerceIn(0f, primary - s.len), s.len, w, h)
                    } else if (opened && prefs.swipeToOpen) {
                        openPeek(id)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold)
                    s.view.press(false)
                    if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        when (gesture.up(SystemClock.elapsedRealtime(), Prefs.doubleTap, Prefs.tapToOpen)) {
                            GlowGesture.Up.TAP_OPEN_INSTANT -> {
                                Haptics.click(touch.context)
                                main.removeCallbacks(tapOpen)
                                tapOpen.run()
                            }
                            GlowGesture.Up.TAP_OPEN_DELAYED -> {
                                // acknowledge the tap right away; with double-tap clearing on, the panel
                                // itself waits a moment so a second tap can still clear instead
                                Haptics.click(touch.context)
                                main.removeCallbacks(tapOpen)
                                main.postDelayed(tapOpen, DOUBLE_TAP_MS)
                            }
                            GlowGesture.Up.DOUBLE_TAP_CLEAR -> {
                                main.removeCallbacks(tapOpen)
                                dismiss()
                            }
                            GlowGesture.Up.DRAG_END -> {
                                val natural = (g.length * primary).coerceIn(ctx.dpf(24f), primary)
                                val onScreen = (s.start / (primary - natural).coerceAtLeast(1f)).coerceIn(0f, 1f)
                                // store it relative to the phone's own edge, whatever way it's turned
                                g.position = ((if (screenEdge(g).second) 1f - onScreen else onScreen) * 100f).toInt() / 100f
                                Store.save(g)
                                layoutStrips()
                            }
                            GlowGesture.Up.HOLD_MENU -> {
                                layoutStrips() // a resting finger may have nudged it
                                showHoldMenu(id, Seg(s.edge, s.start, s.len))
                            }
                            GlowGesture.Up.NONE -> {}
                        }
                    } else {
                        gesture.cancel()
                    }
                }
            }
            v.performClick()
            true
        }
        runCatching { wm.addView(vis, s.vlp) }.onFailure {
            LogBuffer.tag("GlowController", "failed to add strip view for $id")
            return null
        }
        runCatching { wm.addView(touch, s.tlp) }.onFailure {
            LogBuffer.tag("GlowController", "failed to add touch view for $id")
            runCatching { wm.removeView(vis) }
            return null
        }
        strips[id] = s
        if (!calm.known(id)) calm.fresh(id, SystemClock.elapsedRealtime())
        lockChanged()
        startFrames()
        return s
    }

    private fun removeStrip(id: String) {
        val s = strips.remove(id) ?: return
        syncLight()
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
            UnlockActivity.unlockThen(ctx) { main.postDelayed({ openPeek(id, unlocked = true) }, 250) }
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
        if (runCatching { wm.addView(sc, slp) }.isFailure) {
            LogBuffer.tag("GlowController", "failed to add scrim for panel $id")
            panelId = null; return
        }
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
        lastPanelRowKeys = panelShows(id)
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

    private fun panelShows(id: String): List<String> =
        NotifBuffer.shown(NotifBuffer.rows(id), typing = replying, undo = if (undoGlow == id) undoRows.size else 0)

    private fun refreshPanel() {
        val id = panelId ?: return
        val g = Store.get(id) ?: return
        val win = panelWin ?: return
        // skip the full rebuild when nothing on it changed (e.g. rapid rowsChanged calls)
        val keys = panelShows(id)
        if (keys == lastPanelRowKeys) return
        lastPanelRowKeys = keys

        // Save reply state if the user is typing, so we can restore it after rebuild
        var pendingText: String? = null
        var pendingRowKey: String? = null
        if (replying) {
            val currentField = findEditText(win)
            pendingText = currentField?.text?.toString()
            pendingRowKey = currentField?.tag?.toString()
        }

        win.removeAllViews()
        win.addView(PeekPanel.build(ctx, g, overlayHost(id)))

        // Restore reply state if typing: put the typed text back, show the reply bar, re-focus
        if (replying && pendingRowKey != null) {
            val newField = findEditTextByTag(win, pendingRowKey)
            if (newField != null) {
                newField.setText(pendingText)
                newField.setSelection(newField.text.length)
                // reveal the reply bar + templates that rebuild() hid
                val bar = newField.parent as? View
                bar?.visibility = View.VISIBLE
                val barBox = bar?.parent as? ViewGroup
                val templates = barBox?.getChildAt(0)
                val chips = when (templates) {
                    is HorizontalScrollView -> templates.getChildAt(0) as? ViewGroup
                    is ViewGroup -> templates
                    else -> null
                }
                if (templates is View && chips != null && chips.childCount > 0) templates.visibility = View.VISIBLE
                panelKeyboard(newField)
            }
        }

        val lp = panelPanelLp ?: return
        win.post {
            val (w, h) = ScreenSize.current(ctx)
            placePanel(lp, g, id, win.height, w, h)
            // still typing: stay up clear of the keyboard, and go to the new place afterwards
            if (replying) { panelRestoreY = lp.y; lp.y = ctx.dp(48) }
            runCatching { wm.updateViewLayout(win, lp) }
        }
    }

    /** Find the first EditText anywhere under [root]. */
    private fun findEditText(root: View): EditText? {
        if (root is EditText) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findEditText(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    /** Find the EditText under [root] whose tag equals [tag]. */
    private fun findEditTextByTag(root: View, tag: String): EditText? {
        if (root is EditText && root.tag == tag) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findEditTextByTag(root.getChildAt(i), tag)
                if (found != null) return found
            }
        }
        return null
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
        val at = anchorAlong(id, g, w, h)
        // the edge the glow is on right now (it moves when the phone is turned)
        val p = panelPlacement(
            edge = screenEdge(g).first,
            anchor = at,
            panelW = lp.width,
            panelH = panelH,
            w = w,
            h = h,
            margin = ctx.dp(10),
            top = ctx.dp(36),
            bottom = ctx.dp(20)
        )
        lp.x = p.x
        lp.y = p.y
    }

    /**
     * Closes the panel. With "Clear after reading" on, what was shown counts as read.
     * [keepUndo] leaves a pending "Cleared · Undo" window running — used when the panel closes
     * because it ran out of rows, where the undo chip takes over outside the panel.
     */
    fun closePanel(clearRead: Boolean = true, keepUndo: Boolean = false) {
        closeHoldMenu()
        val id = panelId
        if (replying) panelKeyboard(null)
        replying = false
        panelWin?.let { runCatching { wm.removeView(it) } }
        scrim?.let { runCatching { wm.removeView(it) } }
        panelWin = null; scrim = null; panelId = null; panelPanelLp = null; panelRestoreY = null
        lastPanelRowKeys = emptyList()
        if (clearRead && id != null && Prefs.clearAfterReading) {
            NotifBuffer.dismissAll(id)
            hide(id)
        }
        // only close out this panel's undo window; another glow's pending undo keeps its timer
        if (!keepUndo && undoGlow != null && undoGlow == id) commitUndo()
    }

    private fun overlayHost(id: String) = object : PeekPanel.Host {
        override val canBubble = true
        override fun close() = closePanel()
        override fun open(row: NotifBuffer.Row) {
            // nothing opened (the app has no way to show it): keep the message and the panel
            if (!openRow(ctx, row)) return
            // opened = read
            if (Prefs.clearAfterReading) NotifBuffer.dismiss(row)
            else if (Prefs.clearShadeOnReply) EdgeListener.clearFromShade(row.key, null)
            closePanel()
            rowsChanged(id)
        }
        override fun cleared(row: NotifBuffer.Row) {
            // a reply or "Mark read" clears a moment later: something newer in that chat stays
            val now = NotifBuffer.find(row.key)
            if (now != null && now.at > row.at && (now.text != row.text || now.thread != row.thread)) return
            NotifBuffer.drop(row, keepImage = true)
            rememberClear(id, listOf(row))
            rowsChanged(id)
        }
        override fun clearAll() {
            val rows = NotifBuffer.rows(id)
            if (rows.isEmpty()) return
            NotifBuffer.clear(id, keepImages = true)
            rememberClear(id, rows)
            rowsChanged(id)
        }
        override fun openApp(pkg: String) { launch(ctx, pkg); closePanel() }
        override fun openLink(url: String) { if (openLink(ctx, url)) closePanel() }
        override fun toBubble(rawX: Float, rawY: Float) { main.post { park(id, rawX, rawY) } }
        override fun reply(row: NotifBuffer.Row, text: String, replyAll: Boolean): Boolean =
            Replier.send(ctx, row, text, replyAll)
        override fun markRead(row: NotifBuffer.Row): Boolean = row.markRead?.let { Replier.fire(ctx, it) } ?: false
        override fun action(row: NotifBuffer.Row, action: Notification.Action): Boolean = Replier.fire(ctx, action)
        override fun snooze(row: NotifBuffer.Row, durationMs: Long): Boolean = EdgeListener.snooze(row.key, durationMs)
        override fun snoozed(row: NotifBuffer.Row) { NotifBuffer.drop(row); rowsChanged(id) }
        override fun person(name: String) {
            val had = Store.get(id)?.people?.firstOrNull { People.same(it.name, name) }
            closePanel(clearRead = false)
            runCatching {
                ctx.startActivity(PersonActivity.intent(ctx, id, had?.name, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        override fun mute(row: NotifBuffer.Row, until: Long) = ChatMutes.mute(id, row.title, until)
        override fun muted(row: NotifBuffer.Row) { NotifBuffer.drop(row); rowsChanged(id) }
        override fun undoCount(): Int = if (undoGlow == id) undoRows.size else 0
        override fun undoClear(): Boolean = restoreCleared()
        override fun keyboard(field: android.widget.EditText?) = panelKeyboard(field)
    }

    /** Lets the panel take typing (and lifts it above the keyboard), or gives focus back to the app below. */
    @Suppress("DEPRECATION")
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

    // ---------------------------------------------------------------- undo chip

    /** "Cleared · Undo" beside where the glow was, for as long as the undo window lasts. */
    private fun showUndoPill(at: Seg) =
        showPill(at, tr("Cleared · Undo"), tr("Cleared. Tap to undo")) { restoreCleared() }

    /** A small chip beside where a glow was, with one thing to tap. */
    private fun showPill(at: Seg, label: String, spoken: String, onClick: () -> Unit) {
        removeUndoPill()
        if (!canDraw()) return
        val pill = ui.hbox().apply {
            setPadding(ctx.dp(14), ctx.dp(9), ctx.dp(16), ctx.dp(9))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = ctx.dpf(20f); setColor((C.SURFACE_HI and 0x00FFFFFF) or 0xF5000000.toInt()); setStroke(ctx.dp(1), C.LINE_STRONG)
            }
            addView(ui.lucide(R.drawable.lc_undo_2, 15, C.TEXT).apply {
                (layoutParams as android.widget.LinearLayout.LayoutParams).marginEnd = ctx.dp(8)
            })
            addView(ui.text(ui.user(label), 13.5f, C.TEXT, F.medium))
            contentDescription = spoken
            setOnClickListener { onClick() }
        }
        val (w, h) = ScreenSize.current(ctx)
        val lp = overlayLp(true).apply { width = WRAP; height = WRAP; alpha = 1f }
        beside(lp, at, w, h, ctx.dp(18), ctx.dp(60))
        if (runCatching { wm.addView(pill, lp) }.isSuccess) undoPill = pill
    }

    /** Puts a small window next to [at], centred on it given half its height and width. */
    private fun beside(lp: WindowManager.LayoutParams, at: Seg, w: Float, h: Float, halfH: Int, halfW: Int) {
        val gap = ctx.dp(14)
        val mid = (at.start + at.len / 2f).toInt()
        val y = (mid - halfH).coerceIn(ctx.dp(8), maxOf(ctx.dp(8), h.toInt() - 2 * halfH - ctx.dp(24)))
        val x = (mid - halfW).coerceIn(ctx.dp(8), maxOf(ctx.dp(8), w.toInt() - 2 * halfW - ctx.dp(8)))
        when (at.edge) {
            0 -> { lp.gravity = Gravity.TOP or Gravity.START; lp.x = gap; lp.y = y }
            1 -> { lp.gravity = Gravity.TOP or Gravity.END; lp.x = gap; lp.y = y }
            2 -> { lp.gravity = Gravity.TOP or Gravity.START; lp.x = x; lp.y = ctx.dp(36) }
            else -> { lp.gravity = Gravity.BOTTOM or Gravity.START; lp.x = x; lp.y = ctx.dp(36) }
        }
    }

    // ---------------------------------------------------------------- hold menu

    private var holdMenu: View? = null
    private var holdScrim: View? = null

    /** Held without dragging: put this glow off for a while. A tap anywhere else closes it. */
    private fun showHoldMenu(id: String, at: Seg) {
        closeHoldMenu()
        if (!canDraw()) return
        val g = Store.get(id) ?: return
        val sc = View(ctx).apply {
            setBackgroundColor(0x33000000)
            contentDescription = tr("Close")
            setOnClickListener { closeHoldMenu() }
        }
        if (runCatching { wm.addView(sc, overlayLp(true).apply { width = MATCH; height = MATCH; alpha = 1f }) }.isFailure) return
        holdScrim = sc
        val box = ui.vbox().apply {
            setPadding(ctx.dp(6), ctx.dp(12), ctx.dp(6), ctx.dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = ctx.dpf(22f); setColor((C.SURFACE and 0x00FFFFFF) or 0xF7000000.toInt()); setStroke(ctx.dp(1), C.LINE_STRONG)
            }
            addView(ui.text(ui.user(trf("Snooze %s", Rules.shorten(g.label, 22))), 15f, C.TEXT, F.semibold).apply {
                setPadding(ctx.dp(14), ctx.dp(2), ctx.dp(14), ctx.dp(6))
            })
        }
        for ((label, until) in snoozeChoices()) box.addView(ui.text(label, 15f, C.TEXT, F.medium).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = ctx.dp(48)
            setPadding(ctx.dp(14), 0, ctx.dp(14), 0)
            setOnClickListener {
                closeHoldMenu()
                Haptics.click(ctx)
                snooze(id, until)
                val note = trf("Snoozed until %s", SettingsActions.clockAt(ctx, until))
                showPill(at, note + " · " + tr("Undo"), note + ". " + tr("Tap to undo")) { removeUndoPill(); endSnooze(id) }
                val mine = undoPill
                main.postDelayed({ if (undoPill === mine) removeUndoPill() }, 5000L)
            }
        })
        box.addView(ui.dim("Hold and drag to move it.", 12.5f).apply { setPadding(ctx.dp(14), ctx.dp(4), ctx.dp(14), ctx.dp(6)) })
        val (w, h) = ScreenSize.current(ctx)
        val lp = overlayLp(true).apply { width = ctx.dp(220); height = WRAP; alpha = 1f }
        beside(lp, at, w, h, ctx.dp(116), ctx.dp(110))
        if (runCatching { wm.addView(box, lp) }.isSuccess) holdMenu = box else closeHoldMenu()
    }

    private fun closeHoldMenu() {
        holdMenu?.let { runCatching { wm.removeView(it) } }
        holdScrim?.let { runCatching { wm.removeView(it) } }
        holdMenu = null; holdScrim = null
    }

    /** What a glow can be put off for, each with when it ends. */
    fun snoozeChoices(): List<Pair<String, Long>> {
        val now = System.currentTimeMillis()
        return listOf(tr("15 minutes") to now + 15 * 60_000L, tr("1 hour") to now + 3600_000L, tr("Until morning") to Rules.morning(now))
    }

    private fun removeUndoPill() {
        undoPill?.let { runCatching { wm.removeView(it) } }
        undoPill = null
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
            UnlockActivity.unlockThen(ctx) { openLink(ctx, url) }
            return true
        }
        return runCatching {
            val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(i)
        }.isSuccess
    }

    fun openRow(c: Context, row: NotifBuffer.Row): Boolean {
        if (Waker.locked(ctx) && c !is android.app.Activity) { UnlockActivity.unlockThen(ctx) { openRow(ctx, row) }; return true }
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
            if (ok) return true
        }
        return launch(c, row.pkg)
    }

    fun launch(c: Context, pkg: String): Boolean {
        if (Waker.locked(ctx) && c !is android.app.Activity) { UnlockActivity.unlockThen(ctx) { launch(ctx, pkg) }; return true }
        return runCatching {
            val i = c.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(i)
            true
        }.getOrDefault(false)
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
