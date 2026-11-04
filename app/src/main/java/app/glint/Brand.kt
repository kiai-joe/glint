package app.glint

import android.graphics.Typeface

/** Glint brand tokens. Dark, quiet surfaces; warm off-white type; one gold "glint" accent. */
object C {
    const val BG = 0xFF0B0B0E.toInt()
    const val SURFACE = 0xFF16161A.toInt()
    const val SURFACE_HI = 0xFF1E1E23.toInt()
    const val LINE = 0xFF25252B.toInt()
    const val LINE_STRONG = 0xFF34343B.toInt()
    const val TEXT = 0xFFEFEDE6.toInt()
    const val DIM = 0xFF8C8C93.toInt()
    const val FAINT = 0xFF5D5D64.toInt()
    const val INK = 0xFF121214.toInt()
    const val OK = 0xFF86D3A0.toInt()
    const val WARN = 0xFFF2B36B.toInt()
    const val ACCENT = 0xFFF6C66E.toInt()
    const val TRACK_OFF = 0xFF2A2A30.toInt()
    const val KNOB_OFF = 0xFF8A8A90.toInt()
}

/** Typefaces: Instrument Serif for headlines, Inter for everything else. Falls back to system fonts. */
object F {
    var display: Typeface = Typeface.SERIF
    var displayItalic: Typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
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
            body = r.getFont(R.font.inter_regular)
            medium = r.getFont(R.font.inter_medium)
            semibold = r.getFont(R.font.inter_semibold)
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
}
