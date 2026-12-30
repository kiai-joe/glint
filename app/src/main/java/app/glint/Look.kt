package app.glint

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Display
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sin

/** How fast and how strong one animation runs in one glow, in percent of its usual self. */
data class Tune(val speed: Int = 100, val power: Int = 100) {
    companion object {
        val NORMAL = Tune()
        val SPEED = 50..200
        val POWER = 40..160
    }
}

/**
 * The rounded screen a glow bends around. A glow's place is measured along its straight edge
 * ([along], 0 at the top or left); inside a corner that measure is spread over the quarter circle,
 * so a glow pushed right into a corner follows it round to the start of the next edge.
 * Free of Android types so the geometry can be tested.
 */
class Bend(val r: Float, val w: Float, val h: Float) {
    /** How long the edge is: the height for left and right, the width for top and bottom. */
    fun primary(edge: Int) = if (edge < 2) h else w

    /** True when any of the run from [start] over [len] lies in a corner. */
    fun touches(edge: Int, start: Float, len: Float): Boolean =
        r > 1f && (start < r || start + len > primary(edge) - r)

    /** Writes the point on the screen's outline and the direction pointing inward: x, y, dx, dy. */
    fun place(edge: Int, along: Float, out: FloatArray) {
        val l = primary(edge)
        val s = along.coerceIn(0f, l)
        // work on a left edge first: d is the distance in from the edge, a the place along it
        val d: Float; val a: Float; val nd: Float; val na: Float
        when {
            s < r -> {
                val t = (r - s) / r * HALF_PI
                d = r - r * cos(t); a = r - r * sin(t); nd = cos(t); na = sin(t)
            }
            s > l - r -> {
                val t = (s - (l - r)) / r * HALF_PI
                d = r - r * cos(t); a = l - r + r * sin(t); nd = cos(t); na = -sin(t)
            }
            else -> { d = 0f; a = s; nd = 1f; na = 0f }
        }
        when (edge) {
            0 -> { out[0] = d; out[1] = a; out[2] = nd; out[3] = na }
            1 -> { out[0] = w - d; out[1] = a; out[2] = -nd; out[3] = na }
            2 -> { out[0] = a; out[1] = d; out[2] = na; out[3] = nd }
            else -> { out[0] = a; out[1] = h - d; out[2] = na; out[3] = -nd }
        }
    }

    /** How far light may reach inward at [along]: past a corner's centre it would fold back over itself. */
    fun reach(edge: Int, along: Float, want: Float): Float {
        val outside = min(along - r, primary(edge) - r - along)
        return min(want, r * 0.92f + maxOf(0f, outside))
    }

    /**
     * Places to sample a run at, as fractions 0..1 in order: evenly along it, with more of them
     * inside corners so a long glow still turns smoothly. Returns how many were written.
     */
    fun samples(edge: Int, start: Float, len: Float, out: FloatArray): Int {
        var n = 0
        for (i in 0 until EVEN) out[n++] = i / (EVEN - 1f)
        val l = primary(edge)
        fun corner(from: Float, to: Float) {
            val a = maxOf(from, start); val b = min(to, start + len)
            if (b - a <= 0.5f) return
            for (i in 0..IN_CORNER) out[n++] = ((a + (b - a) * i / IN_CORNER - start) / len).coerceIn(0f, 1f)
        }
        corner(0f, r); corner(l - r, l)
        java.util.Arrays.sort(out, 0, n)
        var m = 1
        for (i in 1 until n) if (out[i] - out[m - 1] > 0.0005f) out[m++] = out[i]
        out[m - 1] = 1f
        return m
    }

    private val scratch = FloatArray(4)

    /** Fills [verts], [vertCols] and [index] for one layer of light; returns how many indices it used. */
    fun mesh(edge: Int, start: Float, len: Float, depth: Float, n: Int, pos: FloatArray,
             colours: IntArray, levels: FloatArray, keep: FloatArray,
             verts: FloatArray, vertCols: IntArray, index: ShortArray): Int {
        val rows = levels.size
        val at = scratch
        var v = 0; var k = 0
        for (i in 0 until n) {
            val s = start + len * pos[i]
            place(edge, s, at)
            val d = reach(edge, s, depth)
            for (j in 0 until rows) {
                verts[v * 2] = at[0] + at[2] * d * levels[j]
                verts[v * 2 + 1] = at[1] + at[3] * d * levels[j]
                val c = colours[i]
                vertCols[v] = (((c ushr 24) * keep[j]).toInt() shl 24) or (c and 0x00FFFFFF)
                if (i < n - 1 && j < rows - 1) {
                    val a = v.toShort(); val e = (v + rows).toShort()
                    index[k++] = a; index[k++] = e; index[k++] = (v + 1).toShort()
                    index[k++] = (v + 1).toShort(); index[k++] = e; index[k++] = (v + rows + 1).toShort()
                }
                v++
            }
        }
        return k
    }

    companion object {
        private const val HALF_PI = (PI / 2).toFloat()
        const val EVEN = 36
        const val IN_CORNER = 14
        const val MAX_SAMPLES = EVEN + 2 * (IN_CORNER + 1)
    }
}

/** The phone's rounded corners, as Android reports them or as the user set them. */
object Curve {
    /** Drawing along a curve needs a canvas call the hardware renderer only has from Android 10. */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 29

    private var reported = -1f

    /** Corner radius in pixels as the phone reports it; 0 when it doesn't, or has square corners. */
    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    fun reported(c: Context): Float {
        if (reported >= 0f) return reported
        var r = 0f
        if (Build.VERSION.SDK_INT >= 31) runCatching {
            val dm = c.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
            val d = dm.getDisplay(Display.DEFAULT_DISPLAY)
            r = (0..3).mapNotNull { d.getRoundedCorner(it)?.radius }.maxOrNull()?.toFloat() ?: 0f
        }
        if (r <= 0f) runCatching {
            val id = c.resources.getIdentifier("rounded_corner_radius", "dimen", "android")
            if (id != 0) r = c.resources.getDimension(id)
        }
        reported = r
        return r
    }

    /** The corners glows bend around on a screen of [w] by [h], or null to run straight. */
    fun bend(c: Context, w: Float, h: Float): Bend? {
        if (!supported || !Prefs.curveOn) return null
        val set = Prefs.curveSize
        val r = min(if (set > 0) c.dpf(set.toFloat()) else reported(c), min(w, h) / 2f)
        return if (r > c.dpf(2f)) Bend(r, w, h) else null
    }
}

/** Glows follow the light around the phone: softer in the dark, stronger in the sun. */
object Ambient : SensorEventListener {
    /** 1 in ordinary indoor light; below in the dark, above in sunlight. */
    @Volatile var level = 1f
        private set
    private var on = false
    private var smooth = -1f
    var onChange: (() -> Unit)? = null

    private val LOG = floatArrayOf(0.5f, 1.7f, 2.2f, 3.2f, 4.3f)
    private val OUT = floatArrayOf(0.5f, 0.85f, 1f, 1f, 1.5f)

    /** Brightness for [lux], easing between the dark, a lit room and full sun. */
    fun levelFor(lux: Float): Float {
        val x = log10(maxOf(0f, lux) + 1f)
        if (x <= LOG[0]) return OUT[0]
        for (i in 1 until LOG.size) if (x <= LOG[i]) {
            val f = (x - LOG[i - 1]) / (LOG[i] - LOG[i - 1])
            return OUT[i - 1] + (OUT[i] - OUT[i - 1]) * f
        }
        return OUT.last()
    }

    private fun sensor(c: Context): Pair<SensorManager, Sensor>? {
        val sm = c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return null
        return sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sm to it }
    }

    fun available(c: Context) = sensor(c) != null

    /** Listens only while a glow is on a lit screen; otherwise the sensor is let go. */
    fun sync(c: Context, wanted: Boolean) {
        val want = wanted && Prefs.adaptLight
        if (want == on) { if (!Prefs.adaptLight) level = 1f; return }
        val (sm, s) = sensor(c) ?: run { level = 1f; return }
        on = want
        if (want) {
            smooth = -1f
            sm.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL)
        } else {
            sm.unregisterListener(this)
            if (!Prefs.adaptLight) level = 1f
        }
    }

    override fun onSensorChanged(e: SensorEvent) {
        val now = levelFor(e.values.firstOrNull() ?: return)
        // a hand passing over the sensor shouldn't make glows flicker
        smooth = if (smooth < 0f) now else smooth + (now - smooth) * 0.35f
        if (abs(smooth - level) < 0.08f) return
        level = smooth
        onChange?.invoke()
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
