package app.glint

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowManager

/**
 * Light along a whole edge for a moment: the caller's colour while the phone rings, and the battery
 * level when it is plugged in. It never takes touches. Glows on the same edge step aside while it
 * shows, because Android blocks taps through two of an app's see-through windows stacked together.
 */
object EdgeLight {
    private const val CHARGE_MS = 4200L
    private const val RING_MAX_MS = 90_000L

    private class Band(val view: BandView, val wm: WindowManager, val edge: Int)
    private var ring: Band? = null
    private var charge: Band? = null
    private val main = Handler(Looper.getMainLooper())
    private val ringOver = Runnable { stopRing() }
    private val chargeOver = Runnable { stopCharge() }

    /** Edges taken by a band right now. */
    fun covers(edge: Int) = ring?.edge == edge || charge?.edge == edge

    fun ring(c: Context, edge: Int, mark: Mark) {
        stopRing()
        ring = show(c, edge, mark, null)
        main.postDelayed(ringOver, RING_MAX_MS)
        GlowController.edgesChanged()
    }

    fun stopRing() {
        main.removeCallbacks(ringOver)
        val b = ring ?: return
        ring = null
        runCatching { b.wm.removeView(b.view) }
        GlowController.edgesChanged()
    }

    /** The battery level along the bottom edge, filling from the left. */
    fun charge(c: Context, percent: Int) {
        stopCharge()
        val colour = if (percent <= 20) Marks.CALL_COLOR else GlowPalette.swatches[6]
        charge = show(c, 3, Mark(colour, "Steady", Marks.PROGRESS), percent)
        main.postDelayed(chargeOver, CHARGE_MS)
        GlowController.edgesChanged()
    }

    private fun stopCharge() {
        main.removeCallbacks(chargeOver)
        val b = charge ?: return
        charge = null
        runCatching { b.wm.removeView(b.view) }
        GlowController.edgesChanged()
    }

    fun stopAll() { stopRing(); stopCharge() }

    private fun show(c: Context, edge: Int, mark: Mark, percent: Int?): Band? {
        val (w, h) = ScreenSize.current(c)
        val bend = Curve.bend(c, w, h)
        val deep = maxOf(c.dpf(BandView.BLOOM) * 2.4f + c.dpf(BandView.THICK), (bend?.r ?: 0f) + c.dpf(BandView.THICK) * 2)
            .coerceAtMost(minOf(w, h) / 2f)
        val lp = GlowController.overlayLp(false)
        if (edge < 2) {
            lp.width = deep.toInt(); lp.height = h.toInt(); lp.y = 0
            lp.x = if (edge == 0) 0 else (w - deep).toInt()
        } else {
            lp.width = w.toInt(); lp.height = deep.toInt(); lp.x = 0
            lp.y = if (edge == 2) 0 else (h - deep).toInt()
        }
        val v = BandView(c, edge, mark, percent, w, h, bend, lp.x.toFloat(), lp.y.toFloat())
        val wm = GlowController.windowManager()
        return if (runCatching { wm.addView(v, lp) }.isSuccess) Band(v, wm, edge) else null
    }

    @SuppressLint("ViewConstructor")
    private class BandView(
        c: Context, private val edge: Int, private val mark: Mark, private val percent: Int?,
        private val w: Float, private val h: Float, private val bend: Bend?,
        private val ox: Float, private val oy: Float
    ) : View(c) {
        companion object { const val THICK = 7f; const val BLOOM = 26f }

        private val mem = GlowStrip.Memory()
        private val from = SystemClock.elapsedRealtime()
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = D.TEXT; typeface = F.light; textSize = c.dpf(26f); textAlign = Paint.Align.CENTER
            // readable over a bright app as well as a dark one
            setShadowLayer(c.dpf(5f), 0f, 0f, 0xE6000000.toInt())
        }

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onDraw(cv: Canvas) {
            val still = GlowController.lowPower
            val age = SystemClock.elapsedRealtime() - from
            val len = if (edge < 2) h else w
            val line = when (edge) { 0, 2 -> 0f; 1 -> w; else -> h }
            cv.save()
            cv.translate(-ox, -oy)
            var m = mark
            var dim = 1f
            if (percent != null) {
                val grow = if (still) 1f else Anims.smooth(age / 900f)
                m = mark.copy(fill = Fill(percent / 100f * grow))
                dim = Anims.smooth((CHARGE_MS - age) / 600f)
            }
            GlowStrip.draw(cv, edge, line, 0f, len, context.dpf(THICK), context.dpf(BLOOM),
                resources.displayMetrics.density, listOf(m), Anims.clock(SystemClock.elapsedRealtime()), mem,
                still = still, dim = dim, bend = bend, fade = 0.04f)
            if (percent != null) {
                val side = context.dpf(44f)
                ink.alpha = (255 * dim).toInt()
                cv.drawText("$percent%", (w * percent / 100f).coerceIn(side, w - side), h - context.dpf(30f), ink)
            }
            cv.restore()
            // steady light needs no frames, but the battery level still has to fade out
            if (isShown && (!still || percent != null)) postInvalidateDelayed(33L)
        }
    }
}
