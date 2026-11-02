package com.edgelite.app

import android.graphics.Color
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

object Anims {
    val ALL = listOf("Breathe", "Aurora", "Comet", "Pulse", "Ember", "Neon", "Wave")
    val DESC = mapOf(
        "Breathe" to "A slow, calm swell of light.",
        "Aurora" to "Ribbons of shifting colour along the edge.",
        "Comet" to "A bright head streaks along the strip.",
        "Pulse" to "Quick, short pulses.",
        "Ember" to "A restless, flickering fire.",
        "Neon" to "A steady, bright tube.",
        "Wave" to "A ripple travelling down the edge."
    )

    fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    fun endFade(f: Float): Float =
        min(smooth(f / 0.28f), smooth((1f - f) / 0.28f))

    fun gauss(x: Float, s: Float): Float = exp(-(x * x) / (2f * s * s))

    fun wrapDist(x: Float): Float {
        val d = kotlin.math.abs(x)
        return min(d, 1f - d)
    }

    fun raw(anim: String, t: Float): Float = when (anim) {
        "Breathe" -> 0.40f + 0.55f * (0.5f + 0.5f * sin(t * 2f * Math.PI.toFloat() / 6f))
        "Aurora" -> 0.55f + 0.45f * (0.5f + 0.5f * sin(t * 2f * Math.PI.toFloat() / 7f))
        "Comet" -> 0.95f
        "Pulse" -> 0.20f + 0.80f * maxOf(0f, sin(t * 2f * Math.PI.toFloat() / 1.6f)).pow(12f)
        "Ember" -> 0.55f + 0.45f * frac(sin(t * 9.7f) * 43758.5453f)
        "Neon" -> 0.88f + 0.10f * sin(t * 2f * Math.PI.toFloat() / 9f)
        else -> 0.75f
    }

    private fun frac(x: Float): Float = x - kotlin.math.floor(x)

    fun per(anim: String, t: Float, f: Float): Float = when (anim) {
        "Aurora" -> 0.5f + 0.5f * sin(t * 2f * Math.PI.toFloat() / 5f + f * 4.7f)
        "Comet" -> {
            val head = frac(t / 4.5f)
            val d = wrapDist(f - head)
            gauss(d, 0.075f) + 0.22f * gauss(d, 0.35f)
        }
        "Wave" -> 0.25f + 0.75f * (0.5f + 0.5f * sin(t * 3.2f + f * 7f))
        else -> 1f
    }

    fun hueShift(anim: String, t: Float, f: Float): Float = when (anim) {
        "Aurora" -> 70f * sin(t * 0.35f + f * 5f)
        "Neon" -> 6f * sin(t * 0.9f + f * 2f)
        else -> 0f
    }

    fun comb(c: Int, dh: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        hsv[0] = (hsv[0] + dh + 360f) % 360f
        return Color.HSVToColor(hsv)
    }
}
