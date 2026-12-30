package app.glint

import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.view.View
import android.widget.EditText
import android.widget.TextView

/** Picks any colour: hue, saturation and brightness, or the code itself. */
object ColourPicker {
    /** Below this a colour is too dark to show as light. */
    const val DIMMEST = 40

    fun hex(c: Int): String = String.format("#%06X", c and 0xFFFFFF)

    /** Reads "#FF8800", "ff8800" or "f80"; null for anything else. */
    fun parse(s: String): Int? {
        val t = s.trim().removePrefix("#")
        val full = if (t.length == 3) t.map { "$it$it" }.joinToString("") else t
        if (full.length != 6 || full.any { it.digitToIntOrNull(16) == null }) return null
        return full.toInt(16) or (0xFF shl 24)
    }

    fun show(a: Page, start: Int, onPick: (Int) -> Unit) {
        val ui = a.ui
        val hsv = FloatArray(3)
        Color.colorToHSV(start, hsv)
        fun colour() = Color.HSVToColor(hsv)

        val box = ui.vbox()
        val sample = GlowSample(a, emptyList(), live = { listOf(Mark(colour(), "Breathe")) })
        box.addView(sample, lin(MATCH, a.dp(72), bottom = a.dp(8)))

        var typing = false
        lateinit var code: EditText
        val sliders = ArrayList<Slider>()
        fun shades(f: (Float) -> Int): (Float, Float) -> Shader = { x0, x1 ->
            val cols = IntArray(13) { f(it / 12f) }
            LinearGradient(x0, 0f, x1, 0f, cols, null, Shader.TileMode.CLAMP)
        }
        fun changed() {
            sliders.forEach { it.knob = colour(); it.invalidate() }
            sample.invalidate()
            if (!typing) code.setText(hex(colour()))
        }
        fun add(name: String, min: Int, max: Int, value: Int, track: (Float, Float) -> Shader, set: (Int) -> Unit) {
            val s = Slider(a, min, max, value)
            s.desc = tr(name)
            s.track = track
            s.onChange = { set(it); changed() }
            sliders.add(s)
            box.addView(ui.text(tr(name), 13f, C.DIM, F.medium), lin(top = a.dp(6), start = a.dp(4)))
            box.addView(s)
        }
        code = ui.field("#FF8800") { t ->
            // only follow what is typed, not what the sliders write here
            if (code.hasFocus()) parse(t)?.let { c ->
                typing = true
                Color.colorToHSV(c, hsv)
                hsv[2] = maxOf(hsv[2], DIMMEST / 100f)
                sliders[0].showValue(hsv[0].toInt()); sliders[1].showValue((hsv[1] * 100).toInt()); sliders[2].showValue((hsv[2] * 100).toInt())
                changed()
                typing = false
            }
        }
        code.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        code.filters = arrayOf(android.text.InputFilter.LengthFilter(7))
        code.contentDescription = tr("Colour code")
        add("Hue", 0, 359, hsv[0].toInt(), shades { Color.HSVToColor(floatArrayOf(it * 359f, 1f, 1f)) }) { code.clearFocus(); hsv[0] = it.toFloat() }
        add("Saturation", 0, 100, (hsv[1] * 100).toInt(), shades { Color.HSVToColor(floatArrayOf(hsv[0], it, hsv[2])) }) { code.clearFocus(); hsv[1] = it / 100f }
        add("Brightness", DIMMEST, 100, (hsv[2] * 100).toInt(), shades {
            Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], (DIMMEST + (100 - DIMMEST) * it) / 100f))
        }) { code.clearFocus(); hsv[2] = it / 100f }
        box.addView(code, lin(top = a.dp(10)))
        changed()

        Dialogs.builder(a)
            .setTitle(tr("Any colour"))
            .setView(box)
            .setPositiveButton(tr("Use it")) { _, _ -> onPick(colour()) }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }
}

/** The two ways past the twelve swatches: any colour at all, or the app icon's own. */
class MoreColours(private val a: Page, private val pkg: String?, private val current: () -> Int, private val onPick: (Int) -> Unit) {
    private val dot: View = View(a)
    private val label: TextView = a.ui.text("", 14f, C.TEXT, F.medium)
    val view: View = a.ui.hbox().apply {
        val any = a.ui.hbox().apply {
            setPadding(a.dp(14), 0, a.dp(16), 0)
            minimumHeight = a.dp(48)
            background = pillShape()
            addView(dot, lin(a.dp(26), a.dp(26), end = a.dp(8)))
            addView(label)
            setOnClickListener { ColourPicker.show(a, current()) { onPick(it); refresh() } }
        }
        addView(any)
        if (pkg != null) addView(a.ui.hbox().apply {
            setPadding(a.dp(14), 0, a.dp(16), 0)
            minimumHeight = a.dp(48)
            background = pillShape()
            addView(a.ui.icon(pkg, 22).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
            addView(a.ui.text(tr("Match the icon"), 14f, C.TEXT, F.medium).apply { setPadding(a.dp(8), 0, 0, 0) })
            setOnClickListener {
                val c = Apps.iconColor(pkg)
                if (c != null) { Haptics.click(a); onPick(c); refresh() }
                else android.widget.Toast.makeText(a, tr("This icon has no clear colour."), android.widget.Toast.LENGTH_SHORT).show()
            }
        }, lin(WRAP, WRAP, start = a.dp(8)))
    }

    init { refresh() }

    private fun pillShape() = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = a.dpf(24f); setColor(C.SURFACE); setStroke(a.dp(1), C.LINE)
    }

    fun refresh() {
        val own = current() !in GlowPalette.swatches
        // with a colour of its own, the button carries it; otherwise it shows the whole range
        dot.background = if (own) a.swatch(current(), true) else android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFFFF3B5C.toInt(), 0xFFFFB020.toInt(), 0xFF3DEB9A.toInt(), 0xFF3FB8FF.toInt(), 0xFF9B6BFF.toInt())
        ).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
        label.text = tr("Any colour")
        (label.parent as? View)?.contentDescription = tr("Any colour") + if (own) ", " + ColourPicker.hex(current()) + ", " + tr("selected") else ""
    }
}
