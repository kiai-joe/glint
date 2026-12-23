package app.glint

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import java.lang.ref.WeakReference
import java.util.Date
import kotlin.random.Random

/**
 * Glint's own dark screen over the lock screen: the time plus every active glow.
 * Tap a glow to peek, tap anywhere else to fall back to the normal lock screen.
 * Also used to wake the screen dimly when a notification arrives while it's off.
 */
class LockActivity : Activity() {

    companion object {
        @Volatile var showing = false
            private set
        private var current: WeakReference<LockActivity>? = null

        fun intentFor(c: Context, wake: Boolean): Intent = Intent(c, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            .putExtra("wake", wake)

        /**
         * Opens Glint's lock screen. First tries a direct start (allowed for apps that draw over others
         * on many phones); if Android blocks that, falls back to a full-screen notification, the same
         * route alarm and calling apps use to appear over the lock screen.
         */
        fun start(c: Context, wake: Boolean) {
            if (GlowController.canDraw()) runCatching { c.startActivity(intentFor(c, wake)) }
            Handler(Looper.getMainLooper()).postDelayed({
                if (!showing) LockAccess.postFullScreen(c, intentFor(c, wake))
            }, 450)
        }

        fun refresh() { current?.get()?.glowsChanged() }

        private var pendingUnlock: (() -> Unit)? = null

        /** From a glow over the lock screen: ask for the PIN or fingerprint, then run [action]. */
        fun unlockThen(c: Context, action: () -> Unit) {
            pendingUnlock = action
            val i = Intent(c, LockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                .putExtra("unlock", true)
            if (runCatching { c.startActivity(i) }.isSuccess) {
                Handler(Looper.getMainLooper()).postDelayed({
                    if (!showing && pendingUnlock != null) LockAccess.postFullScreen(c, i)
                }, 450)
                return
            }
            LockAccess.postFullScreen(c, i)
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var lockView: LockView
    private var waking = false
    private var dimmed = false
    /** Waiting on the PIN / fingerprint prompt: nothing may close this screen underneath it. */
    private var unlocking = false

    private val goDark = Runnable {
        dimmed = true
        lockView.animate().alpha(0f).setDuration(600).start()
        setBrightness(0f)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // the unlock we asked for also fires "user present": let its callback run first
            if (unlocking && i.action == Intent.ACTION_USER_PRESENT) return
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        F.init(this)
        Store.init(this)
        GlowController.init(this)
        showing = true
        current = WeakReference(this)
        LockAccess.cancel(this)
        waking = intent.getBooleanExtra("wake", false)
        setupWindow()

        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        lockView = LockView(this)
        root.addView(lockView, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        hideSystemBars()

        registerSystemReceiver(this, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
        })
        if (intent.getBooleanExtra("unlock", false)) { lockView.visibility = View.INVISIBLE; unlockPending(); return }
        if (waking) startWake()
    }

    private fun unlockPending() {
        val action = pendingUnlock ?: run { finish(); return }
        pendingUnlock = null
        val km = getSystemService(KeyguardManager::class.java)
        if (km == null || !km.isKeyguardLocked) { action(); finish(); return }
        unlocking = true
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { unlocking = false; action(); finish() }
            override fun onDismissCancelled() { unlocking = false; finish() }
            override fun onDismissError() { unlocking = false; finish() }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        LockAccess.cancel(this)
        if (intent.getBooleanExtra("unlock", false)) { unlockPending(); return }
        if (intent.getBooleanExtra("wake", false) && dimmed) startWake()
        glowsChanged()
    }

    override fun onResume() {
        super.onResume()
        GlowController.resumeFrames()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(receiver) }
        LockAccess.cancel(this)
        main.removeCallbacks(goDark)
        showing = false
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            if (waking) setTurnScreenOn(true)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    (if (waking) WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON else 0))
        }
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.statusBarColor = 0xFF000000.toInt()
        window.navigationBarColor = 0xFF000000.toInt()
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
    }

    /** Must run after setContentView: some Android builds NPE on window.insetsController before the decor exists. */
    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.decorView.windowInsetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    private fun startWake() {
        dimmed = false
        lockView.alpha = 1f
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setBrightness(Prefs.wakeBrightness.coerceIn(1, 100) / 100f)
        lockView.shift()
        main.removeCallbacks(goDark)
        main.postDelayed(goDark, Prefs.stayOnSec.coerceIn(3, 120) * 1000L)
        main.postDelayed({ GlowController.resumeFrames() }, 350)
    }

    /** brightness < 0 means "follow the system". */
    private fun setBrightness(v: Float) {
        window.attributes = window.attributes.apply { screenBrightness = v }
    }

    /** Someone touched the screen: stop the dim timer and show things normally. */
    private fun userHere() {
        if (!waking && !dimmed) return
        main.removeCallbacks(goDark)
        waking = false
        dimmed = false
        lockView.alpha = 1f
        setBrightness(-1f)
        // from here the phone's own screen timeout decides, as on the normal lock screen
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun glowsChanged() {
        lockView.glowsChanged()
        // a notification arriving mid-unlock must not close the screen the unlock prompt belongs to
        if (unlocking) return
        if ((GlowController.activeIds().isEmpty() || GlowController.overLock()) && !waking && !dimmed) finish()
    }

    fun tapped(id: String?) {
        if (dimmed) { userHere(); return }
        userHere()
        when {
            // messages stay private on the lock screen: unlock first, then the panel opens
            id != null -> unlockThen { GlowController.openPeek(id, unlocked = true) }
            else -> finish()
        }
    }

    private fun unlockThen(action: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (km == null || !km.isKeyguardLocked) { action(); finish(); return }
        unlocking = true
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { unlocking = false; action(); finish() }
            override fun onDismissCancelled() { unlocking = false; glowsChanged() }
            override fun onDismissError() { unlocking = false; glowsChanged() }
        })
    }
}

/** Clock + glows on black, nudged a few pixels now and then to spare OLED panels. */
@SuppressLint("ViewConstructor")
class LockView(private val act: LockActivity) : View(act) {
    private val timeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = F.light; color = C.TEXT }
    private val dateP = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = F.body; color = C.DIM }
    private val hintP = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = F.body; color = C.FAINT }
    private var sx = 0f
    private var sy = 0f
    private var lastShift = 0L
    private var segs: Map<String, Seg> = emptyMap()
    private var segsFor = -1L
    private val dateFmt = java.text.SimpleDateFormat("EEE d MMM", L.locale())
    private var clockAt = -1L
    private var time = ""
    private var date = ""

    /** Glows came or went: work out their places again on the next frame. */
    private val slots = HashMap<String, GlowPainter.Slot>()

    fun glowsChanged() { segsFor = -1L; invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { segsFor = -1L }

    // a flip can change which edge a glow sits on without changing the view's size
    @Suppress("DEPRECATION")
    private fun rotation(): Int = runCatching { display?.rotation ?: 0 }.getOrDefault(0)

    fun shift() {
        val m = context.dpf(4f)
        sx = (Random.nextFloat() * 2 - 1) * m
        sy = (Random.nextFloat() * 2 - 1) * m
        lastShift = SystemClock.elapsedRealtime()
    }

    @SuppressLint("DrawAllocation")
    override fun onDraw(cv: Canvas) {
        if (SystemClock.elapsedRealtime() - lastShift > 30_000) shift()
        val w = width.toFloat(); val h = height.toFloat()
        cv.save()
        cv.translate(sx, sy)
        if (Prefs.showClock) {
            timeP.textSize = context.dpf(96f)
            dateP.textSize = context.dpf(15f)
            // the clock text only changes once a second
            val sec = System.currentTimeMillis() / 1000
            if (sec != clockAt) {
                clockAt = sec
                val now = Date()
                time = DateFormat.format(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", now).toString()
                date = dateFmt.format(now)
            }
            cv.drawText(time, w / 2, h * 0.26f, timeP)
            cv.drawText(date, w / 2, h * 0.26f + context.dpf(30f), dateP)
        }
        // with the accessibility service on, the real glows sit above this screen already
        val key = GlowController.segmentsVersion().toLong() * 8 + rotation() * 2 + if (Prefs.lockGlow) 1 else 0
        if (key != segsFor) {
            val ids = if (!Prefs.lockGlow || GlowController.overLock()) emptyList() else GlowController.activeIds()
            segs = GlowController.segments(ids, w, h)
            segsFor = key
        }
        val t = SystemClock.elapsedRealtime() / 1000f
        for ((id, s) in segs) {
            val g = Store.get(id) ?: continue
            val slot = slots.getOrPut(id) { GlowPainter.Slot() }
            val edgeLine = when (s.edge) { 0 -> 0f; 1 -> w; 2 -> 0f; else -> h }
            GlowPainter.draw(cv, s.edge, edgeLine, s.start, s.len,
                context.dpf(g.thickness.toFloat()), context.dpf(g.bloom.toFloat()), g.color,
                if (GlowController.lowPower) "Steady" else g.animation, t, 0.8f, slot = slot)
        }
        if (segs.isNotEmpty()) {
            hintP.textSize = context.dpf(12.5f)
            cv.drawText(tr("Tap a glow to unlock and read it · tap anywhere else to close"), w / 2, h - context.dpf(48f), hintP)
        }
        cv.restore()
        // battery saver: redraw once a second (for the clock) instead of animating
        if (isShown && alpha > 0f) postInvalidateDelayed(if (GlowController.lowPower) 1000L else 33L)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val reach = context.dpf(64f); val slack = context.dpf(28f)
        val w = width.toFloat(); val h = height.toFloat()
        val hit = segs.entries.firstOrNull { (_, s) ->
            val along = if (s.edge < 2) e.y else e.x
            val across = when (s.edge) { 0 -> e.x; 1 -> w - e.x; 2 -> e.y; else -> h - e.y }
            across < reach && along > s.start - slack && along < s.start + s.len + slack
        }?.key
        act.tapped(hit)
        return true
    }
}
