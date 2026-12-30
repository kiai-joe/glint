package app.glint

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ComponentCallbacks
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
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

/** Overlay strip view for one glow. Reads the glow fresh every frame so edits show live. */
@SuppressLint("ViewConstructor")
class GlowView(c: Context, val id: String) : View(c) {
    var arrivalAt = SystemClock.elapsedRealtime()
    var stripLen = 0f
    var pad = 0f
    /** The screen edge this strip is on right now (can differ from the glow's own edge when rotated). */
    var edge = -1
    /** Where this strip's window sits, and where its glow starts, in screen pixels. */
    var ox = 0f
    var oy = 0f
    var from = 0f
    var bend: Bend? = null
    private val mem = GlowStrip.Memory()

    private var pressed = false
    private var hasPress = false
    private var pressDownAt = 0L
    private var pressUpAt = 0L

    /** Starts or ends the brief press highlight; [GlowController] calls this from the touch view. */
    fun press(down: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (down) {
            pressed = true; hasPress = true; pressDownAt = now; pressUpAt = 0L
        } else if (pressed) {
            pressed = false; pressUpAt = now
        }
        invalidate()
    }

    /** 0..1 press pulse: rises quickly while held, then fades out after release. */
    private fun pulseLevel(now: Long, animate: Boolean): Float {
        if (!hasPress) return 0f
        if (!animate) return if (pressed) 1f else 0f
        val heldMs = ((if (pressed) now else pressUpAt) - pressDownAt).coerceAtLeast(0L)
        val rise = (heldMs / 1000f / 0.06f).coerceIn(0f, 1f)
        if (pressed) return rise
        val sinceUp = (now - pressUpAt) / 1000f
        if (sinceUp < 0f || sinceUp > 0.24f) return 0f
        return rise * (1f - sinceUp / 0.24f)
    }

    override fun onDraw(cv: Canvas) {
        val g = Store.get(id) ?: return
        val e = if (edge >= 0) edge else g.edge
        val saver = GlowController.lowPower
        val now = SystemClock.elapsedRealtime()
        val age = if (saver) 99f else (now - arrivalAt) / 1000f
        val calm = GlowController.calmLevel(id)
        val boost = if (saver) 0.85f else 0.55f + 0.45f * exp(-age / 2.2f)
        // night dimming: while quiet hours hold the screen, the glow draws at half strength
        val night = if (Prefs.nightDim && GlowController.quietNowCached()) 0.55f else 1f
        val room = Ambient.level
        // a dark room at night is dimmed once, not twice
        val dim = if (room < 1f) minOf(night, room) else night * room
        val b = bend
        val edgeLine = if (b != null) when (e) { 0, 2 -> 0f; 1 -> b.w; else -> b.h }
            else when (e) { 0 -> 0f; 1 -> width.toFloat(); 2 -> 0f; else -> height.toFloat() }
        cv.save()
        if (b != null) cv.translate(-ox, -oy)
        GlowStrip.draw(
            cv, e, edgeLine, if (b != null) from else pad, stripLen,
            context.dpf(g.thickness.toFloat()), context.dpf(g.bloom.toFloat()), resources.displayMetrics.density,
            GlowController.marks(id), Anims.clock(now), mem, boost, age, calm, still = saver, dim = dim,
            // a settled glow has no frames to fade the press with, so it just lights while held
            pulse = pulseLevel(now, animate = !saver && calm < 1f), bend = b
        )
        cv.restore()
    }
}
