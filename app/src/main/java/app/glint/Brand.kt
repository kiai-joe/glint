package app.glint

import android.graphics.Typeface

/** Glint brand tokens. Dark, quiet surfaces; warm off-white type; one gold "glint" accent. */
object C {
    const val BG = 0xFF0B0B0E.toInt()
    const val SURFACE = 0xFF16161A.toInt()
    const val SURFACE_HI = 0xFF1E1E23.toInt()
    /** Higher contrast (Display & accessibility): brighter secondary text and lines. */
    @JvmField var contrast = false
    val LINE get() = if (contrast) 0xFF3A3A42.toInt() else 0xFF25252B.toInt()
    val LINE_STRONG get() = if (contrast) 0xFF55555E.toInt() else 0xFF34343B.toInt()
    const val TEXT = 0xFFEFEDE6.toInt()
    val DIM get() = if (contrast) 0xFFB9B8BF.toInt() else 0xFF8C8C93.toInt()
    val FAINT get() = if (contrast) 0xFF8C8C93.toInt() else 0xFF5D5D64.toInt()
    const val INK = 0xFF121214.toInt()
    const val OK = 0xFF86D3A0.toInt()
    const val WARN = 0xFFF2B36B.toInt()
    const val ACCENT = 0xFFF6C66E.toInt()
    const val TRACK_OFF = 0xFF2A2A30.toInt()
    const val KNOB_OFF = 0xFF8A8A90.toInt()
}

/**
 * Typefaces: Instrument Serif for headlines, Space Grotesk Light for large numbers, Gabarito for everything else.
 * All are bundled (SIL Open Font License), so text looks the same on every phone; system fonts are the fallback.
 */
object F {
    var display: Typeface = Typeface.SERIF
    var displayItalic: Typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    /** Large numbers: clocks and the corner ruler. */
    var light: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    var body: Typeface = Typeface.SANS_SERIF
    var medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    var semibold: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private var loaded = false

    fun init(c: android.content.Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val r = c.applicationContext.resources
            display = r.getFont(R.font.instrument_serif)
            displayItalic = r.getFont(R.font.instrument_serif_italic)
            light = r.getFont(R.font.space_grotesk_light)
            body = r.getFont(R.font.gabarito_regular)
            medium = r.getFont(R.font.gabarito_medium)
            semibold = r.getFont(R.font.gabarito_semibold)
        }
    }
}

/** Twelve glow colours tuned to read clearly as light on a black edge: warm to cool, plus a soft white. */
object GlowPalette {
    val swatches = intArrayOf(
        0xFFFF3B5C.toInt(), 0xFFFF4FA3.toInt(), 0xFFFF7A4D.toInt(), 0xFFFFB020.toInt(),
        0xFFF5E663.toInt(), 0xFFA6F04B.toInt(), 0xFF3DEB9A.toInt(), 0xFF22D3C5.toInt(),
        0xFF3FB8FF.toInt(), 0xFF4F7DFF.toInt(), 0xFF9B6BFF.toInt(), 0xFFF2EEE6.toInt()
    )
    val names = listOf("Crimson", "Rose", "Coral", "Amber", "Lemon", "Lime", "Mint", "Teal", "Sky", "Blue", "Violet", "Pearl")

    /** Colours from the earlier palette, moved to their closest new swatch. */
    private val legacy = mapOf(
        0xFFF5347C.toInt() to 1, 0xFFFF7A4D.toInt() to 2, 0xFFFF8A5C.toInt() to 2, 0xFFFBC02D.toInt() to 3,
        0xFF46E27F.toInt() to 6, 0xFF35D6DE.toInt() to 7, 0xFF5B8DEF.toInt() to 9, 0xFF7C6AF2.toInt() to 10,
        0xFFC07CF8.toInt() to 10, 0xFFB487F8.toInt() to 10
    )

    fun upgrade(c: Int): Int = legacy[c]?.let { swatches[it] } ?: c

    /** Index of the swatch nearest the given HSV colour: hue dominates, then saturation, then value. */
    fun closestIndex(hue: Float, sat: Float, value: Float): Int {
        var best = 0
        var bestD = Float.MAX_VALUE
        for (i in swatches.indices) {
            val (sh, ss, sv) = hsv(swatches[i])
            val dh = (hue - sh).let { if (it < 0f) -it else if (it > 180f) 360f - it else it } / 60f
            val d = dh * 2f + kotlin.math.abs(sat - ss) + 0.5f * kotlin.math.abs(value - sv)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    /** The swatch nearest [c]: used to tint a new glow like its app's own icon. */
    fun closestSwatch(c: Int): Int {
        val (h, s, v) = hsv(c)
        return swatches[closestIndex(h, s, v)]
    }

    /** Pure HSV conversion, so palette matching stays testable without android.graphics. */
    fun hsv(c: Int): FloatArray {
        val r = (c shr 16 and 0xFF) / 255f
        val g = (c shr 8 and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        val h = when {
            d == 0f -> 0f
            max == r -> {
                val k = (g - b) / d
                60f * (if (k < 0f) k + 6f else k)
            }
            max == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf(h, if (max <= 0f) 0f else d / max, max)
    }
}
