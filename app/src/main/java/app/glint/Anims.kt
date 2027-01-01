package app.glint

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin


object Anims {
    private val hsv = FloatArray(3)

    val ALL = listOf(
        "Breathe", "Aurora", "Comet", "Pulse", "Ember", "Neon", "Wave",
        "Heartbeat", "Scanner", "Prism", "Sparkle", "Candle", "Tide", "Ripple"
    )
    val DESC = mapOf(
        "Breathe" to "A slow, steady swell, like something sleeping.",
        "Aurora" to "Neighbouring hues drift and blend into each other.",
        "Comet" to "A bright head sweeps along the strip with a soft tail.",
        "Pulse" to "Short beats that ripple out from the middle.",
        "Ember" to "Warm sparks that flicker and never quite settle.",
        "Neon" to "A crisp, bright tube that hums and, now and then, stutters.",
        "Wave" to "Soft bands of light rolling down the edge.",
        "Heartbeat" to "A double beat, lub-dub, then a pause.",
        "Scanner" to "A bright point glides back and forth along the edge.",
        "Prism" to "The whole spectrum slides slowly along the strip.",
        "Sparkle" to "Tiny points of light twinkle in and out.",
        "Candle" to "A warm, organic flicker that never repeats.",
        "Tide" to "Light fills the strip and drains away, like water.",
        "Ripple" to "Rings of light keep spreading out from the centre."
    )

    private const val TAU = (2.0 * Math.PI).toFloat()

    /**
     * Seconds for the animations. It starts over every hour: counted from when the phone was last
     * restarted, the number grows too large to hold small steps, and glows turn jerky after days.
     */
    fun clock(elapsedMs: Long): Float = (elapsedMs % 3_600_000L) / 1000f

    fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    fun endFade(f: Float, fade: Float = 0.28f): Float = min(smooth(f / fade), smooth((1f - f) / fade))

    /** Brightness along a bar filled to [fill]: full behind the front, a faint track ahead of it. [soft] is how gradually it gives way. */
    fun filled(f: Float, fill: Float, soft: Float = 0.03f): Float = 0.2f + 0.8f * smooth((fill - f) / soft + 0.5f)

    /** How far [f] is along a bar that grows from its middle: 0 at the centre, 1 at either end. */
    fun fromMiddle(f: Float): Float = kotlin.math.abs(2f * f - 1f)
    fun gauss(x: Float, s: Float): Float = exp(-(x * x) / (2f * s * s))
    private fun frac(x: Float): Float = x - floor(x)
    private fun hash(x: Float): Float = frac(sin(x * 12.9898f) * 43758.5453f)

    /** Smooth, never-repeating wobble in 0..1 (sum of unrelated sines). */
    private fun wobble(t: Float): Float =
        (0.5f + 0.25f * sin(t * 2.1f) + 0.15f * sin(t * 5.7f + 1.3f) + 0.1f * sin(t * 11.3f + 2.1f)).coerceIn(0f, 1f)

    private fun heartbeat(t: Float): Float {
        val p = frac(t / 1.25f)
        return min(1f, gauss(p - 0.08f, 0.035f) + 0.65f * gauss(p - 0.27f, 0.04f))
    }

    /** Overall brightness of the strip at time t (seconds). */
    fun raw(anim: String, t: Float): Float = when (anim) {
        "Breathe" -> 0.40f + 0.55f * (0.5f + 0.5f * sin(t * TAU / 6f))
        "Aurora" -> 0.55f + 0.45f * (0.5f + 0.5f * sin(t * TAU / 7f))
        "Comet" -> 0.95f
        "Pulse" -> 0.20f + 0.80f * maxOf(0f, sin(t * TAU / 1.6f)).pow(12f)
        "Ember" -> 0.55f + 0.45f * frac(sin(floor(t * 9.7f)) * 43758.5453f)
        "Neon" -> {
            // a steady tube with a brief stutter every few seconds
            val stutter = frac(t / 6.3f)
            val dip = if (stutter < 0.035f) 0.45f + 0.5f * hash(floor(t * 30f)) else 1f
            (0.88f + 0.08f * sin(t * TAU / 9f)) * dip
        }
        "Heartbeat" -> 0.3f + 0.7f * heartbeat(t)
        "Candle" -> 0.5f + 0.5f * wobble(t * 1.6f)
        "Tide", "Scanner", "Ripple", "Sparkle", "Prism" -> 1f
        else -> 0.75f
    }

    /** Brightness at fraction f (0..1) along the strip. */
    fun per(anim: String, t: Float, f: Float): Float = when (anim) {
        "Aurora" -> 0.4f + 0.6f * (0.5f + 0.5f * sin(t * TAU / 5f + f * 4.7f))
        "Comet" -> {
            // bright head travelling along, with a tail fading out behind it
            val head = frac(t / 4.5f) * 1.3f - 0.15f
            val d = head - f
            val tail = if (d > 0f) exp(-d / 0.16f) * 0.75f else 0f
            0.12f + maxOf(gauss(d, 0.035f), tail)
        }
        "Pulse" -> 0.45f + 0.55f * gauss(abs(f - 0.5f) - frac(t / 1.6f) * 0.5f, 0.12f)
        "Ember" -> 0.55f + 0.45f * (0.5f + 0.5f * sin(f * 19f + t * 5.3f) * sin(f * 7.1f - t * 3.7f))
        "Wave" -> 0.25f + 0.75f * (0.5f + 0.5f * sin(t * 3.2f + f * 7f))
        "Heartbeat" -> 0.7f + 0.3f * gauss(f - 0.5f, 0.28f)
        "Scanner" -> {
            // eases at each end like a pendulum
            val pos = 0.1f + 0.8f * (0.5f - 0.5f * kotlin.math.cos(t * TAU / 2.6f))
            0.1f + maxOf(gauss(f - pos, 0.05f), 0.45f * gauss(f - pos, 0.16f))
        }
        "Prism" -> 0.85f
        "Sparkle" -> {
            var v = 0.2f
            for (k in 0 until 6) {
                val cycle = t * 0.9f + k * 0.37f
                val life = frac(cycle)
                val at = 0.1f + 0.8f * hash(floor(cycle) * 7.13f + k * 3.1f)
                v += gauss(f - at, 0.035f) * sin(life * Math.PI.toFloat()).pow(2f)
            }
            min(1f, v)
        }
        "Candle" -> 0.75f + 0.25f * sin(f * 5f + t * 1.7f)
        "Tide" -> {
            val level = 0.5f + 0.5f * sin(t * TAU / 6f)
            0.1f + 0.9f * smooth((level + 0.06f - f) / 0.14f)
        }
        "Ripple" -> {
            val d = abs(f - 0.5f)
            val r1 = frac(t / 2.2f) * 0.6f
            val r2 = frac(t / 2.2f + 0.5f) * 0.6f
            min(1f, 0.15f + gauss(d - r1, 0.05f) * (1f - r1 / 0.6f) + gauss(d - r2, 0.05f) * (1f - r2 / 0.6f))
        }
        else -> 1f
    }

    /** Colour of the light at fraction f along the strip. */
    fun colorAt(anim: String, base: Int, t: Float, f: Float): Int = when (anim) {
        "Aurora" -> shift(base, 38f * sin(t * 0.35f + f * 5f))
        "Neon" -> shift(base, 6f * sin(t * 0.9f + f * 2f))
        "Ember" -> shift(base, -14f * f)
        "Candle" -> shift(base, -10f + 8f * sin(t * 2.3f + f * 3f))
        "Prism" -> {
            // ignores the chosen colour: the full spectrum, sliding slowly
            hsv[0] = ((f * 0.85f + t * 0.06f) * 360f) % 360f
            hsv[1] = 0.72f
            hsv[2] = 1f
            Color.HSVToColor(hsv)
        }
        else -> base
    }

    fun shift(c: Int, dh: Float): Int {
        if (dh == 0f) return c
        Color.colorToHSV(c, hsv)
        hsv[0] = (hsv[0] + dh + 360f) % 360f
        return Color.HSVToColor(hsv)
    }

    /** Arrival flash: a bright ring that runs out from the middle when a notification lands. */
    fun arrival(age: Float, f: Float): Float {
        if (age < 0f || age > 0.9f) return 0f
        val r = age * 0.85f
        return min(1f, 1.25f * gauss(abs(f - 0.5f) - r, 0.08f) * (1f - age / 0.9f))
    }
}

/**
 * Draws one glow as a single continuous bar hugging a screen edge: a thin bright line on the edge,
 * a soft haze fading inward, tapered ends, and the animation running smoothly along its length.
 * Shared by the overlay, the phone previews, the animation cards and the lock screen.
 *
 * @param edge 0 left, 1 right, 2 top, 3 bottom
 * @param edgeLine x (left/right) or y (top/bottom) of the edge itself
 * @param start coordinate along the edge where the bar begins
 */
object GlowPainter {
    private const val STOPS = 40
    private val haze = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val pos = FloatArray(STOPS) { it / (STOPS - 1f) }
    private val cols = IntArray(STOPS)
    private val shineCols = IntArray(STOPS)
    private val hazeCols = IntArray(STOPS)

    /**
     * Per-view memory of the last frame's shaders. When a glow's colours and geometry are the same
     * as last frame (a steady glow, battery saver, a paused preview), the shaders are reused instead
     * of rebuilt. Animated glows change every frame, so they still get fresh shaders. Each view
     * keeps its own [Slot], so nothing is shared between glows and nothing can be picked up wrongly.
     */
    class Slot {
        internal val cols = IntArray(STOPS)
        internal val hazeCols = IntArray(STOPS)
        internal val shineCols = IntArray(STOPS)
        internal val geo = FloatArray(4)
        internal var edge = -1
        internal var along: Shader? = null
        internal var haze: Shader? = null
        internal var shine: Shader? = null
    }

    fun draw(
        cv: Canvas, edge: Int, edgeLine: Float, start: Float, len: Float,
        thick: Float, bloom: Float, color: Int, anim: String, t: Float,
        boost: Float = 1f, @Suppress("UNUSED_PARAMETER") segs: Int = 0, age: Float = 99f,
        slot: Slot? = null, pulse: Float = 0f,
        bend: Bend? = null, fill: Float = -1f, fade: Float = 0.28f, middle: Boolean = false
    ) {
        val base = Anims.raw(anim, t) * boost + pulse * 0.5f
        val flashing = age < 0.9f
        if ((base <= 0.02f && !flashing) || len <= 1f) return
        val vertical = edge < 2
        val inward = if (edge == 0 || edge == 2) 1f else -1f
        val reach = maxOf(bloom * 2.4f + thick, thick * 2f)

        // a glow that runs into a rounded corner is drawn along the curve instead
        val curved = bend != null && Curve.supported && bend.touches(edge, start, len)
        val n = if (curved) bend!!.samples(edge, start, len, bentPos) else STOPS
        val pos = if (curved) bentPos else this.pos
        val cols = if (curved) bentCols else this.cols
        val hazeCols = if (curved) bentHaze else this.hazeCols
        val shineCols = if (curved) bentShine else this.shineCols

        // brightness and colour along the bar
        var peak = 0f
        for (i in 0 until n) {
            val f = pos[i]
            val flash = if (flashing) Anims.arrival(age, f) else 0f
            // side bars fill from the bottom up, the others from left to right
            val part = if (fill < 0f) 1f
                else if (middle) Anims.filled(Anims.fromMiddle(f), fill, 0.2f)
                else Anims.filled(if (vertical) 1f - f else f, fill)
            val env = ((Anims.per(anim, t, f) * base * part + flash) * Anims.endFade(f, fade)).coerceIn(0f, 1f)
            peak = maxOf(peak, env)
            val c0 = Anims.colorAt(anim, color, t, f)
            val c = when {
                flash > 0.01f -> lerp(c0, Color.WHITE, min(0.6f, flash * 0.6f))
                pulse > 0.01f -> lerp(c0, Color.WHITE, min(0.35f, pulse * 0.3f))
                else -> c0
            }
            cols[i] = Color.argb((255 * env).toInt(), Color.red(c), Color.green(c), Color.blue(c))
            hazeCols[i] = Color.argb((235 * env).toInt(), Color.red(c), Color.green(c), Color.blue(c))
            val w = lerp(c, Color.WHITE, 0.55f + 0.35f * env)
            shineCols[i] = Color.argb((255 * env * env).toInt(), Color.red(w), Color.green(w), Color.blue(w))
        }
        if (peak <= 0.02f) return
        // the haze reaches further when the light is brighter, like a real glow
        val reachNow = reach * (0.7f + 0.3f * peak) * (1f + 0.18f * pulse)
        if (curved) { drawBent(cv, bend!!, edge, start, len, thick, reachNow, n); return }
        val inEnd = edgeLine + inward * reachNow

        val a0x = if (vertical) edgeLine else start
        val a0y = if (vertical) start else edgeLine
        val a1x = if (vertical) edgeLine else start + len
        val a1y = if (vertical) start + len else edgeLine

        // same picture as last frame for this view: reuse its shaders
        val reuse = slot != null && slot.along != null && slot.edge == edge &&
            slot.geo[0] == edgeLine && slot.geo[1] == inEnd && slot.geo[2] == start && slot.geo[3] == len &&
            slot.cols.contentEquals(cols) && slot.hazeCols.contentEquals(hazeCols) && slot.shineCols.contentEquals(shineCols)
        val along: Shader
        val hazeShader: Shader
        val shineShader: Shader
        if (reuse) {
            along = slot!!.along!!; hazeShader = slot.haze!!; shineShader = slot.shine!!
        } else {
            along = LinearGradient(a0x, a0y, a1x, a1y, cols, pos, Shader.TileMode.CLAMP)
            // 1. haze: colour along the bar x fade-out going inward
            val across = if (vertical)
                LinearGradient(edgeLine, 0f, inEnd, 0f, HAZE_A, HAZE_P, Shader.TileMode.CLAMP)
            else
                LinearGradient(0f, edgeLine, 0f, inEnd, HAZE_A, HAZE_P, Shader.TileMode.CLAMP)
            hazeShader = ComposeShader(across,
                LinearGradient(a0x, a0y, a1x, a1y, hazeCols, pos, Shader.TileMode.CLAMP), PorterDuff.Mode.MULTIPLY)
            shineShader = LinearGradient(a0x, a0y, a1x, a1y, shineCols, pos, Shader.TileMode.CLAMP)
            if (slot != null) {
                cols.copyInto(slot.cols); hazeCols.copyInto(slot.hazeCols); shineCols.copyInto(slot.shineCols)
                slot.geo[0] = edgeLine; slot.geo[1] = inEnd; slot.geo[2] = start; slot.geo[3] = len
                slot.edge = edge
                slot.along = along; slot.haze = hazeShader; slot.shine = shineShader
            }
        }

        haze.shader = hazeShader
        rect(vertical, edgeLine, inEnd, start, start + len)
        cv.drawRect(r, haze)

        // 2. the bar itself, on the edge
        line.shader = along
        rect(vertical, edgeLine, edgeLine + inward * thick, start, start + len)
        cv.drawRoundRect(r, thick, thick, line)

        // 3. a hot, near-white core so it reads as one lit tube
        val core = maxOf(thick * 0.38f, 1f)
        shine.shader = shineShader
        rect(vertical, edgeLine, edgeLine + inward * core, start, start + len)
        cv.drawRoundRect(r, core, core, shine)
    }

    // ---- along a rounded corner: a strip of triangles that follows the screen's outline

    private const val LEVELS = 5
    private val bentPos = FloatArray(Bend.MAX_SAMPLES)
    private val bentCols = IntArray(Bend.MAX_SAMPLES)
    private val bentHaze = IntArray(Bend.MAX_SAMPLES)
    private val bentShine = IntArray(Bend.MAX_SAMPLES)
    private val verts = FloatArray(Bend.MAX_SAMPLES * LEVELS * 2)
    private val vertCols = IntArray(Bend.MAX_SAMPLES * LEVELS)
    private val index = ShortArray((Bend.MAX_SAMPLES - 1) * (LEVELS - 1) * 6)
    private val mesh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    /** Across the light, from the edge inward: where each level sits and how much of the colour it keeps. */
    private val HAZE_LEVELS = floatArrayOf(1f, 0.61f, 0.24f, 0.07f, 0f)
    private val BAR_P = floatArrayOf(0f, 0.85f, 1.1f)
    private val BAR_A = floatArrayOf(1f, 1f, 0f)

    private fun drawBent(cv: Canvas, b: Bend, edge: Int, start: Float, len: Float, thick: Float, reach: Float, n: Int) {
        layer(cv, b, edge, start, len, reach, n, bentHaze, HAZE_P, HAZE_LEVELS)
        layer(cv, b, edge, start, len, thick, n, bentCols, BAR_P, BAR_A)
        layer(cv, b, edge, start, len, maxOf(thick * 0.38f, 1f), n, bentShine, BAR_P, BAR_A)
    }

    private fun layer(cv: Canvas, b: Bend, edge: Int, start: Float, len: Float, depth: Float, n: Int,
                      colours: IntArray, levels: FloatArray, keep: FloatArray) {
        val m = b.mesh(edge, start, len, depth, n, bentPos, colours, levels, keep, verts, vertCols, index)
        cv.drawVertices(Canvas.VertexMode.TRIANGLES, n * levels.size * 2, verts, 0, null, 0,
            vertCols, 0, index, 0, m, mesh)
    }

    private val HAZE_A = intArrayOf(0xFFFFFFFF.toInt(), 0x9CFFFFFF.toInt(), 0x3DFFFFFF, 0x12FFFFFF, 0x00FFFFFF)
    private val HAZE_P = floatArrayOf(0f, 0.12f, 0.35f, 0.65f, 1f)

    private fun rect(vertical: Boolean, e0: Float, e1: Float, s0: Float, s1: Float) {
        if (vertical) r.set(min(e0, e1), s0, maxOf(e0, e1), s1) else r.set(s0, min(e0, e1), s1, maxOf(e0, e1))
    }

    private fun lerp(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
    )
}
