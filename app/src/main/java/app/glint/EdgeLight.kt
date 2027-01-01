package app.glint

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
    private val BOLT = listOf(13f to 2f, 4f to 13.5f, 11f to 13.5f, 10.5f to 22f, 20f to 10f, 13f to 10f)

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

    /** The battery level: light growing from the middle of the bottom edge, and the number above it. */
    /** @param note words for the pill instead of the counting number, such as "Fully charged" */
    fun charge(c: Context, percent: Int, note: String? = null) {
        stopCharge()
        val colour = if (percent <= 20) Marks.CALL_COLOR else GlowPalette.swatches[6]
        charge = show(c, 3, Mark(colour, "Steady", Marks.PROGRESS, Tune(power = 110)), percent, note)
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

    /** Height of the bar along the bottom of the screen: tall with buttons, slim with gestures. */
    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun navBar(c: Context): Float = runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 30)
            GlowController.windowManager().maximumWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom.toFloat()
        else {
            val id = c.resources.getIdentifier("navigation_bar_height", "dimen", "android")
            if (id != 0) c.resources.getDimension(id) else 0f
        }
    }.getOrDefault(0f)

    private fun show(c: Context, edge: Int, mark: Mark, percent: Int?, note: String? = null): Band? {
        val (w, h) = ScreenSize.current(c)
        val bend = Curve.bend(c, w, h)
        val up = maxOf(c.dpf(BandView.PILL_UP), navBar(c) + c.dpf(4f))
        val deep = maxOf(c.dpf(BandView.BLOOM) * 2.4f + c.dpf(BandView.THICK), (bend?.r ?: 0f) + c.dpf(BandView.THICK) * 2,
            if (percent != null) up + c.dpf(BandView.PILL_H + 4f) else 0f)
            .coerceAtMost(minOf(w, h) / 2f)
        val lp = GlowController.overlayLp(false)
        if (edge < 2) {
            lp.width = deep.toInt(); lp.height = h.toInt(); lp.y = 0
            lp.x = if (edge == 0) 0 else (w - deep).toInt()
        } else {
            lp.width = w.toInt(); lp.height = deep.toInt(); lp.x = 0
            lp.y = if (edge == 2) 0 else (h - deep).toInt()
        }
        val v = BandView(c, edge, mark, percent, w, h, bend, lp.x.toFloat(), lp.y.toFloat(), up, note)
        val wm = GlowController.windowManager()
        return if (runCatching { wm.addView(v, lp) }.isSuccess) Band(v, wm, edge) else null
    }

    @SuppressLint("ViewConstructor")
    private class BandView(
        c: Context, private val edge: Int, private val mark: Mark, private val percent: Int?,
        private val w: Float, private val h: Float, private val bend: Bend?,
        private val ox: Float, private val oy: Float,
        /** How far the pill floats above the bottom of the screen. */
        private val up: Float, private val note: String?
    ) : View(c) {
        companion object {
            const val THICK = 8f; const val BLOOM = 26f
            /** The pill's height, and the least it floats above the edge; it always clears the navigation bar. */
            const val PILL_H = 44f; const val PILL_UP = 36f
        }

        private val mem = GlowStrip.Memory()
        private val from = SystemClock.elapsedRealtime()
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = F.semibold; textSize = c.dpf(20f); textAlign = Paint.Align.CENTER
        }
        private val flat = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
        private val bolt = Path()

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
                m = mark.copy(fill = Fill(percent / 100f * grow, middle = true))
                dim = Anims.smooth((CHARGE_MS - age) / 600f)
            }
            GlowStrip.draw(cv, edge, line, 0f, len, context.dpf(THICK), context.dpf(BLOOM),
                resources.displayMetrics.density, listOf(m), Anims.clock(SystemClock.elapsedRealtime()), mem,
                still = still, dim = dim, bend = bend, fade = 0.04f)
            if (percent != null) pill(cv, percent, if (still) 1f else Anims.smooth(age / 900f),
                (if (still) 1f else Anims.smooth(age / 320f)), dim)
            cv.restore()
            // steady light needs no frames, but the battery level still has to fade out
            if (isShown && (!still || percent != null)) postInvalidateDelayed(33L)
        }

        /**
         * The number in the middle of the screen, on a dark pill so it reads over any app. It counts
         * up with the light; the pill keeps the width of the final number, so nothing shifts.
         */
        private fun pill(cv: Canvas, percent: Int, grow: Float, enter: Float, dim: Float) {
            val dp = resources.displayMetrics.density
            val a = enter * dim
            fun paint(color: Int, share: Float = 1f) { flat.color = color; flat.alpha = (255 * a * share).toInt() }
            // the bolt means charging, so a warning goes without it
            val bolted = note == null || percent > 20
            val icon = if (bolted) 18f * dp else 0f; val gap = if (bolted) 7f * dp else 0f; val side = 16f * dp
            val text = ink.measureText(note ?: "$percent%")
            val wide = side * 2 + icon + gap + text
            val left = (w - wide) / 2f
            val high = PILL_H * dp
            val top = h - up - high + (1f - enter) * 12f * dp
            flat.style = Paint.Style.FILL
            paint(D.BG)
            cv.drawRoundRect(left, top, left + wide, top + high, high / 2f, high / 2f, flat)
            flat.style = Paint.Style.STROKE; flat.strokeWidth = 1.5f * dp
            paint(mark.color, 0.7f)
            cv.drawRoundRect(left, top, left + wide, top + high, high / 2f, high / 2f, flat)

            // a solid lightning bolt, on a 24-unit square
            if (bolted) {
            val s = icon / 24f; val x = left + side; val y = top + (high - icon) / 2f
            bolt.rewind()
            BOLT.forEachIndexed { i, (px, py) -> if (i == 0) bolt.moveTo(x + px * s, y + py * s) else bolt.lineTo(x + px * s, y + py * s) }
            bolt.close()
            flat.style = Paint.Style.FILL_AND_STROKE; flat.strokeWidth = 1.5f * dp
            paint(mark.color)
            cv.drawPath(bolt, flat)
            }

            ink.color = D.TEXT; ink.alpha = (255 * a).toInt()
            cv.drawText(note ?: "${(percent * grow).toInt()}%", left + side + icon + gap + text / 2f,
                top + high / 2f - (ink.ascent() + ink.descent()) / 2f, ink)
        }
    }
}
