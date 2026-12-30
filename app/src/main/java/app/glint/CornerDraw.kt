package app.glint

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Icon drawable for a corner action or tool key. */
fun cornerIcon(key: String): Int = when (key) {
    "sun" -> R.drawable.lc_sun
    "volume" -> R.drawable.lc_volume
    "grid" -> R.drawable.lc_grid
    "sliders" -> R.drawable.lc_sliders
    "ring" -> R.drawable.lc_ring
    "alarm" -> R.drawable.lc_alarm
    "bell" -> R.drawable.lc_bell
    "timer" -> R.drawable.lc_timer
    "timeout" -> R.drawable.lc_timeout
    "phone" -> R.drawable.lc_phone
    "contact" -> R.drawable.lc_contact
    "sparkles" -> R.drawable.lc_sparkles
    "moon" -> R.drawable.lc_moon
    "flashlight" -> R.drawable.lc_flashlight
    "dnd" -> R.drawable.lc_dnd
    "rotate" -> R.drawable.lc_rotate_cw_square
    "play" -> R.drawable.lc_play
    "next" -> R.drawable.lc_next
    "prev" -> R.drawable.lc_prev
    "wifi" -> R.drawable.lc_wifi
    "bluetooth" -> R.drawable.lc_bluetooth
    "airplane" -> R.drawable.lc_airplane
    "coffee" -> R.drawable.lc_coffee
    "copy" -> R.drawable.lc_copy
    "layers" -> R.drawable.lc_layers
    "volume_off" -> R.drawable.lc_volume_off
    "signal" -> R.drawable.lc_signal
    "power" -> R.drawable.lc_power
    "camera" -> R.drawable.lc_camera
    "lock" -> R.drawable.lc_lock
    else -> R.drawable.lc_sparkles
}

/** Geometry shared by the ruler and the picker: which corner, and which way is "away" from it. */
class CornerFrame(val id: Int, val w: Float, val h: Float) {
    val left = Corners.isLeft(id)
    val top = Corners.isTop(id)
    val cx = if (left) 0f else w
    val cy = if (top) 0f else h
    /** +1 when moving away from the corner along x is to the right. */
    val hx = if (left) 1f else -1f
    val vy = if (top) 1f else -1f
}

private fun scrim(c: Context, f: CornerFrame): RadialGradient =
    RadialGradient(f.cx, f.cy, c.dpf(480f),
        intArrayOf(0xC20B0B0E.toInt(), 0x8A0B0B0E.toInt(), 0x00000000), floatArrayOf(0f, 0.46f, 1f), Shader.TileMode.CLAMP)

private val thin: Typeface get() = F.light

/**
 * The tape ruler: it wraps around the corner and moves under a fixed pointer in the corner.
 * Lower values run along the top (or bottom) edge, higher ones along the side.
 */
@SuppressLint("ViewConstructor")
class RulerView(c: Context, private val frame: CornerFrame, private val scale: CornerActions.Scale) : View(c) {
    /** Current position on the scale; fractional while the finger moves between steps. */
    var pos = 0f
        set(v) { field = v; invalidate() }
    var note: String? = null
        set(v) { field = v; invalidate() }
    var detail: String? = null
        set(v) { field = v; invalidate() }
    /** How to use it, when it was opened with a tap. */
    var hint: String? = null
        set(v) { field = v; invalidate() }
    /** TalkBack adjust callback; set by the corner session. */
    var onA11yChange: ((Int) -> Unit)? = null

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val cur = pos.roundToInt().coerceIn(scale.min, scale.max)
        info.className = "android.widget.SeekBar"
        info.contentDescription = scale.title(cur) + ", " + scale.big(cur)
        @Suppress("DEPRECATION")
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, scale.min.toFloat(), scale.max.toFloat(), cur.toFloat()
        )
        if (onA11yChange != null) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
        }
    }

    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean {
        val cb = onA11yChange ?: return super.performAccessibilityAction(action, args)
        fun set(nv: Int): Boolean {
            val v = nv.coerceIn(scale.min, scale.max)
            pos = v.toFloat()
            cb(v)
            sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED)
            return true
        }
        return when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> set(pos.roundToInt() + 1)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> set(pos.roundToInt() - 1)
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id -> {
                val v = args?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)?.roundToInt()
                    ?: return true
                set(v)
            }
            else -> super.performAccessibilityAction(action, args)
        }
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint().apply { shader = scrim(c, frame) }

    override fun onDraw(cv: Canvas) {
        val f = frame
        val d = context.resources.displayMetrics.density
        cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
        val step = scale.stepDp * d
        val base = 34 * d
        val edgeIn = 6 * d
        val maxDist = 400 * d
        t.textSize = 10 * d; t.typeface = F.body
        p.strokeCap = Paint.Cap.ROUND

        fun tick(dist: Float, horizontalEdge: Boolean, len: Float, sw: Float, color: Int, alpha: Float, label: String?) {
            if (dist > maxDist || dist < base * 0.7f) return
            p.color = color; p.alpha = (alpha * 255).roundToInt().coerceIn(0, 255); p.strokeWidth = sw
            if (horizontalEdge) {
                val x = f.cx + f.hx * dist
                val y0 = f.cy + f.vy * edgeIn
                cv.drawLine(x, y0, x, y0 + f.vy * len, p)
                if (label != null) {
                    t.color = color; t.alpha = p.alpha; t.textAlign = Paint.Align.CENTER
                    val ly = f.cy + f.vy * (edgeIn + 20 * d + 12 * d) + (if (f.top) 0f else 8 * d)
                    cv.drawText(label, x, ly, t)
                }
            } else {
                val y = f.cy + f.vy * dist
                val x0 = f.cx + f.hx * edgeIn
                cv.drawLine(x0, y, x0 + f.hx * len, y, p)
                if (label != null) {
                    t.color = color; t.alpha = p.alpha
                    t.textAlign = if (f.left) Paint.Align.LEFT else Paint.Align.RIGHT
                    cv.drawText(label, x0 + f.hx * (20 * d + 6 * d), y + 3.5f * d, t)
                }
            }
        }

        fun place(at: Float): Pair<Float, Boolean> =
            if (at <= pos) base + (pos - at) * step to true else base + (at - pos) * step to false

        for (v in scale.min..scale.max) {
            val (dist, horiz) = place(v.toFloat())
            val fade = (1f - (dist - base) / (300 * d)).coerceIn(0.12f, 1f)
            val color = if (scale.amber(v)) D.WARN else D.TEXT
            val major = scale.major(v)
            val len = if (major) 20 * d else if (scale.mid(v)) 12 * d else 7 * d
            tick(dist, horiz, len, if (major) 1.4f * d else 1f * d, color, fade, if (major) scale.label(v) else null)
            // between stops: three small ticks, so the tape still reads as a tape
            if (scale.stops && v < scale.max) for (k in 1..3) {
                val (dd, hh) = place(v + k / 4f)
                tick(dd, hh, 7 * d, 1f * d, color, (1f - (dd - base) / (300 * d)).coerceIn(0.12f, 1f) * 0.8f, null)
            }
        }

        // the fixed pointer
        val cur = pos.roundToInt().coerceIn(scale.min, scale.max)
        val accent = if (scale.amber(cur)) D.WARN else D.TEXT
        p.color = accent; p.alpha = 255; p.strokeWidth = 2.2f * d
        cv.drawLine(f.cx + f.hx * 3 * d, f.cy + f.vy * 3 * d, f.cx + f.hx * 34 * d, f.cy + f.vy * 34 * d, p)

        // the big number, its name and a line of detail
        val centerX = f.cx + f.hx * 114 * d
        t.textAlign = Paint.Align.CENTER
        val bigSize = 60 * d
        val numberBase = if (f.top) 112 * d else height - 82 * d
        t.typeface = thin; t.textSize = bigSize; t.color = accent; t.alpha = 255
        t.letterSpacing = 0.02f
        cv.drawText(scale.big(cur), centerX, numberBase, t)
        t.typeface = F.medium; t.textSize = 10.5f * d; t.letterSpacing = 0.32f
        cv.drawText(scale.title(cur).uppercase(L.locale()), centerX, numberBase + 22 * d, t)
        t.letterSpacing = 0f; t.typeface = F.body; t.textSize = 12 * d
        var y = numberBase + 42 * d
        detail?.let { t.color = D.DIM; cv.drawText(it, centerX, y, t); y += 18 * d }
        note?.let { t.color = D.WARN; cv.drawText(it, centerX, y, t); y += 18 * d }
        hint?.let {
            t.color = D.FAINT; t.textSize = 11.5f * d
            val hx = (f.cx + f.hx * 114 * d).coerceIn(t.measureText(it) / 2 + 12 * d, width - t.measureText(it) / 2 - 12 * d)
            cv.drawText(it, hx, y + 6 * d, t)
        }
    }
}

/** One entry in a corner picker. */
class PickItem(
    val label: String,
    val icon: Drawable? = null,
    /** Tool icons are drawn white on a dark disc. */
    val toolIcon: Int = 0,
    val initials: String? = null,
    val ring: Int = 0,
    val badge: Int = 0,
    val sub: String? = null,
    val cancel: Boolean = false,
    val run: () -> Unit = {}
)

/**
 * The picker: a ring fixed in the corner, items in an L along the edges that slide through it,
 * and a large copy of the chosen item just inside the corner.
 */
@SuppressLint("ViewConstructor")
class PickerView(c: Context, private val frame: CornerFrame, val items: List<PickItem>, private val hint: String) : View(c) {
    var pos = 0f
        set(v) { field = v; invalidate() }
    var onA11yStep: ((Int) -> Unit)? = null
    var onA11yChoose: (() -> Unit)? = null

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val it = items[index()]
        info.className = "android.widget.ListView"
        info.contentDescription = tr("Picker") + ", " + if (it.cancel) hint else it.label
        if (onA11yStep != null) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
        if (onA11yChoose != null) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
    }

    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { onA11yStep?.invoke(1); return true }
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { onA11yStep?.invoke(-1); return true }
            AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK.id -> { onA11yChoose?.invoke(); return true }
        }
        return super.performAccessibilityAction(action, args)
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint().apply { shader = scrim(c, frame) }
    private val tinted = HashMap<Int, Drawable?>()

    fun index(): Int {
        val n = items.size
        return ((Math.round(pos) % n) + n) % n
    }

    private fun drawItem(cv: Canvas, it: PickItem, x: Float, y: Float, r: Float, alpha: Float) {
        val d = context.resources.displayMetrics.density
        val a = (alpha * 255).roundToInt().coerceIn(0, 255)
        if (a <= 2) return
        if (it.ring != 0) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = it.ring; p.alpha = a
            cv.drawCircle(x, y, r + 2.5f * d, p)
        }
        p.style = Paint.Style.FILL
        when {
            it.cancel -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = D.TEXT; p.alpha = (a * 0.7f).toInt()
                cv.drawCircle(x, y, r - 1 * d, p)
                val k = r * 0.32f
                p.strokeWidth = 2 * d; p.alpha = a
                cv.drawLine(x - k, y - k, x + k, y + k, p); cv.drawLine(x + k, y - k, x - k, y + k, p)
                p.style = Paint.Style.FILL
            }
            it.icon != null -> {
                it.icon.setBounds((x - r).toInt(), (y - r).toInt(), (x + r).toInt(), (y + r).toInt())
                it.icon.alpha = a
                it.icon.draw(cv)
            }
            it.toolIcon != 0 -> {
                p.color = 0xFF1E1E23.toInt(); p.alpha = a; cv.drawCircle(x, y, r, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 1 * d; p.color = D.LINE_STRONG; p.alpha = a
                cv.drawCircle(x, y, r, p); p.style = Paint.Style.FILL
                val dr = tinted.getOrPut(it.toolIcon) {
                    context.getDrawable(it.toolIcon)?.mutate()?.apply { setTint(D.TEXT) }
                }
                val s = r * 0.52f
                dr?.setBounds((x - s).toInt(), (y - s).toInt(), (x + s).toInt(), (y + s).toInt())
                dr?.alpha = a; dr?.draw(cv)
            }
            else -> {
                p.color = initialsColor(it.label); p.alpha = a; cv.drawCircle(x, y, r, p)
                t.textAlign = Paint.Align.CENTER; t.typeface = F.semibold; t.textSize = r * 0.8f
                t.color = Color.WHITE; t.alpha = a
                cv.drawText(it.initials ?: "?", x, y + r * 0.28f, t)
            }
        }
        if (it.badge > 0) {
            val bx = x + r * 0.78f; val by = y - r * 0.78f
            p.color = D.TEXT; p.alpha = a; cv.drawCircle(bx, by, 9 * d, p)
            t.textAlign = Paint.Align.CENTER; t.typeface = F.semibold; t.textSize = 11 * d; t.color = D.INK; t.alpha = a
            cv.drawText(if (it.badge > 9) "9+" else it.badge.toString(), bx, by + 4 * d, t)
        }
    }

    override fun onDraw(cv: Canvas) {
        val f = frame
        val d = context.resources.displayMetrics.density
        cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
        val n = items.size
        val ringX = f.cx + f.hx * 40 * d
        val ringY = f.cy + f.vy * 38 * d
        val gap = 52 * d
        val sel = index()
        // every item, at its offset from the ring along the L
        for (i in 0 until n) {
            var k = (i - pos) % n
            if (k > n / 2f) k -= n
            if (k < -n / 2f) k += n
            if (abs(k) > 4.6f) continue
            if (abs(k) < 0.5f) continue
            val x: Float; val y: Float
            if (k < 0) { x = ringX + f.hx * (-k) * gap; y = ringY } else { x = ringX; y = ringY + f.vy * k * gap }
            val alpha = (0.92f - 0.2f * abs(k)).coerceIn(0f, 1f)
            drawItem(cv, items[i], x, y, 20 * d, alpha)
        }
        // the one in the ring
        drawItem(cv, items[sel], ringX, ringY, 24 * d, 1f)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = D.TEXT; p.alpha = 255
        cv.drawCircle(ringX, ringY, 32 * d, p); p.style = Paint.Style.FILL

        // the large preview just inside the corner
        val px = f.cx + f.hx * 122 * d
        val py = f.cy + f.vy * (if (f.top) 124 else 150) * d
        val it = items[sel]
        val pr = 30 * d
        drawItem(cv, it, px, py, pr, 1f)
        t.textAlign = Paint.Align.CENTER; t.alpha = 255
        var ty = py + pr + 22 * d
        if (it.cancel) {
            t.typeface = F.medium; t.textSize = 11 * d; t.letterSpacing = 0.24f; t.color = D.DIM
            cv.drawText(hint.uppercase(L.locale()), px, ty, t); t.letterSpacing = 0f
        } else {
            t.typeface = F.semibold; t.textSize = 14 * d; t.color = D.TEXT
            cv.drawText(fit(it.label, 14 * d, 200 * d), px, ty, t)
            it.sub?.let { s ->
                t.typeface = F.body; t.textSize = 12 * d; t.color = D.DIM
                for (line in s.split('\n').take(2)) { ty += 18 * d; cv.drawText(fit(line, 12 * d, 210 * d), px, ty, t) }
            }
        }
    }

    private fun fit(s: String, size: Float, max: Float): String {
        t.textSize = size
        if (t.measureText(s) <= max) return s
        var e = s
        while (e.length > 1 && t.measureText("$e…") > max) e = e.dropLast(1)
        return "$e…"
    }

    private fun initialsColor(name: String): Int {
        val palette = intArrayOf(0xFF2F9E6B.toInt(), 0xFF3B6FD8.toInt(), 0xFFC9653F.toInt(), 0xFF7A5BD0.toInt(), 0xFFD8A23B.toInt(), 0xFF3FA7B8.toInt())
        return palette[(name.hashCode() and 0x7fffffff) % palette.size]
    }
}

/** The thin line where a corner starts (also the touch area). */
@SuppressLint("ViewConstructor")
class ZoneLine(c: Context, val left: Boolean) : View(c) {
    var color = D.ACCENT
    var show = true
    /** TalkBack click runs the main gesture (tap or open the ruler/picker). */
    var onTapAction: (() -> Unit)? = null
    /** Extra TalkBack actions: spoken label to callback. */
    var customActions: List<Pair<String, () -> Unit>> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    override fun performClick(): Boolean = super.performClick()

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Button"
        info.isClickable = true
        info.isFocusable = true
        if (onTapAction != null) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        customActions.forEachIndexed { i, (label, _) ->
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(CUSTOM_BASE + i, label))
        }
    }

    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK.id) {
            performClick()
            onTapAction?.invoke()
            return true
        }
        val i = action - CUSTOM_BASE
        if (i in customActions.indices) {
            customActions[i].second()
            return true
        }
        return super.performAccessibilityAction(action, args)
    }

    override fun onDraw(cv: Canvas) {
        if (!show) return
        val d = context.resources.displayMetrics.density
        p.color = color; p.strokeWidth = 3 * d
        val x = if (left) 1.5f * d else width - 1.5f * d
        cv.drawLine(x, 3 * d, x, height - 3 * d, p)
    }

    companion object {
        private const val CUSTOM_BASE = 10_000
    }
}

fun initialsOf(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(1).uppercase()
        else -> (parts[0].take(1) + parts.last().take(1)).uppercase()
    }
}
