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
    private val slot = GlowPainter.Slot()

    override fun onDraw(cv: Canvas) {
        val g = Store.get(id) ?: return
        val e = if (edge >= 0) edge else g.edge
        val saver = GlowController.lowPower
        val age = if (saver) 99f else (SystemClock.elapsedRealtime() - arrivalAt) / 1000f
        var boost = if (saver) 0.85f else 0.55f + 0.45f * exp(-age / 2.2f)
        // night dimming: while quiet hours hold the screen, the glow draws at half strength
        if (Prefs.nightDim && GlowController.quietNowCached()) boost *= 0.55f
        val edgeLine = when (e) { 0 -> 0f; 1 -> width.toFloat(); 2 -> 0f; else -> height.toFloat() }
        GlowPainter.draw(
            cv, e, edgeLine, pad, stripLen,
            context.dpf(g.thickness.toFloat()), context.dpf(g.bloom.toFloat()),
            g.color, if (saver) "Steady" else g.animation, SystemClock.elapsedRealtime() / 1000f, boost, age = age, slot = slot
        )
    }
}
