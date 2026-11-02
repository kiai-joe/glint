package com.edgelite.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.exp
import kotlin.math.min

class GlowView(
    context: Context,
    private val app: EdgeApp,
    private val stripLenPx: Float
) : View(context) {

    companion object {
        const val SEG = 18
    }

    var arrivalAt: Long = 0L
    private val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rectF = RectF()

    override fun onDraw(canvas: Canvas) {
        val t = SystemClock.elapsedRealtime() / 1000f
        val boost = if (arrivalAt <= 0L) 0.55f else {
            val age = (SystemClock.elapsedRealtime() - arrivalAt) / 1000f
            0.55f + 0.45f * exp(-age / 2.2f)
        }
        val base = Anims.raw(app.animation, t) * boost
        if (base <= 0.03f) return
        val stripLen = stripLenPx

        val vertical = app.edge < 2
        val bleed = Screen.dp(context, app.bloom)
        val radius = bleed * 2.4f
        val thick = Screen.dp(context, app.thickness)

        for (i in 0 until SEG) {
            val f = (i + 0.5f) / SEG
            val env = Anims.per(app.animation, t, f) * Anims.endFade(f) * base
            if (env <= 0.02f) continue
            val col = Anims.comb(app.color, Anims.hueShift(app.animation, t, f))
            val a = (16f + 239f * env).coerceIn(0f, 255f).toInt()
            val outer = Color.argb(a, Color.red(col), Color.green(col), Color.blue(col))

            val cx = when {
                vertical && app.edge == 0 -> 0f
                vertical -> width.toFloat()
                app.edge == 2 -> bleed + f * stripLen
                else -> bleed + f * stripLen
            }
            val cy = when {
                vertical -> bleed + f * stripLen
                app.edge == 2 -> 0f
                else -> height.toFloat()
            }
            gradPaint.style = Paint.Style.FILL
            gradPaint.shader = RadialGradient(
                cx, cy, radius,
                intArrayOf(outer, outer, 0x00000000),
                floatArrayOf(0f, 0.25f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, gradPaint)
            gradPaint.shader = null

            corePaint.style = Paint.Style.FILL
            corePaint.color = Color.argb(min(255, a * 3 / 2), Color.red(col), Color.green(col), Color.blue(col))
            val coreStep = stripLen / SEG + 4f
            val coreH = maxOf(thick, coreStep * 0.85f)
            if (vertical) {
                val x0 = if (app.edge == 0) 0f else width - thick
                rectF.set(x0, cy - coreH / 2f, x0 + thick, cy + coreH / 2f)
            } else {
                val y0 = if (app.edge == 2) 0f else height - thick
                rectF.set(cx - coreH / 2f, y0, cx + coreH / 2f, y0 + thick)
            }
            canvas.drawRoundRect(rectF, coreH / 2f, coreH / 2f, corePaint)
        }
    }
}

object Screen {
    fun dp(c: Context, v: Int): Float = v * c.resources.displayMetrics.density + 0.5f
    fun dpF(c: Context, v: Float): Float = v * c.resources.displayMetrics.density
    fun screenW(c: Context): Int =
        min(c.resources.displayMetrics.widthPixels, c.resources.displayMetrics.heightPixels)

    fun screenH(c: Context): Int =
        maxOf(c.resources.displayMetrics.widthPixels, c.resources.displayMetrics.heightPixels)
}
