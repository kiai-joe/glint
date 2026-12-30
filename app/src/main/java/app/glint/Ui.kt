package app.glint

import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ReplacementSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Inline leading icon that keeps icon and label centered together as one line of text. */
private class LeadingIconSpan(private val icon: Drawable, private val size: Int, private val gap: Int) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int = size + gap

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val fm = paint.fontMetrics
        val line = fm.descent - fm.ascent
        val iy = (y + fm.ascent + (line - size) / 2f).toInt()
        icon.setBounds(x.toInt(), iy, x.toInt() + size, iy + size)
        icon.draw(canvas)
    }
}

/** Pill button whose leading icon travels with its centered label, even when the button is stretched. */
class GlintButton(c: Context) : TextView(c) {
    private var icon: Drawable? = null
    private var iconSize = 0
    private var iconGap = 0
    private var label: CharSequence? = null

    override fun setText(text: CharSequence?, type: BufferType?) {
        // TextView's own constructor can call this before our fields exist; keep the icon later.
        if (icon == null && label == null) {
            super.setText(text, type)
            return
        }
        setLabel(text ?: "")
    }

    fun setIcon(d: Drawable?, size: Int, gap: Int) {
        icon = d
        iconSize = size
        iconGap = gap
        render()
    }

    fun tintIcon(color: Int) {
        icon?.setTint(color)
        invalidate()
    }

    fun setLabel(s: CharSequence) {
        label = s
        render()
    }

    private fun render() {
        val d = icon
        val s = label ?: ""
        if (d == null) {
            super.setText(s, BufferType.NORMAL)
        } else {
            val sb = SpannableStringBuilder()
            val at = sb.length
            sb.append("\u200b")
            sb.setSpan(LeadingIconSpan(d, iconSize, iconGap), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.append(s)
            super.setText(sb, BufferType.SPANNABLE)
        }
    }
}

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dp(v: Int): Int = dp(v.toFloat())
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun lin(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f, top: Int = 0, bottom: Int = 0, start: Int = 0, end: Int = 0) =
    LinearLayout.LayoutParams(w, h, weight).apply { topMargin = top; bottomMargin = bottom; marginStart = start; marginEnd = end }

/** Rounded group of rows with hairlines between them. */
class Card(c: Context) : LinearLayout(c) {
    init {
        orientation = VERTICAL
        background = GradientDrawable().apply { cornerRadius = c.dpf(22f); setColor(C.SURFACE) }
        clipToOutline = true
    }

    fun add(v: View): Card {
        if (childCount > 0) addView(View(context).apply { setBackgroundColor(C.LINE) },
            lin(MATCH, maxOf(1, context.dp(0.8f)), start = context.dp(16), end = context.dp(16)))
        addView(v, lin(MATCH, WRAP))
        return this
    }

    fun clearRows() = removeAllViews()

    /** After rows were hidden (search), only keep hairlines between rows that are still visible. */
    fun tidyDividers() {
        var seenRow = false
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (i % 2 == 1) {
                val next = getChildAt(i + 1)
                v.visibility = if (seenRow && next?.visibility == View.VISIBLE) View.VISIBLE else View.GONE
            } else if (v.visibility == View.VISIBLE) seenRow = true
        }
    }
}

/** Small builder for the hand-made, programmatic UI. */
class Ui(val c: Context) {
    fun dp(v: Float) = c.dp(v)
    fun dp(v: Int) = c.dp(v)

    fun text(s: CharSequence, size: Float = 15f, color: Int = C.TEXT, tf: Typeface = F.body): TextView =
        TextView(c).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            typeface = tf
            setLineSpacing(0f, 1.22f)
            includeFontPadding = true
        }

    /** Instrument Serif headline. */
    /** UI copy is translated; anything that isn't plain String (names, messages, spans) is shown as is. */
    private fun copy(s: CharSequence): CharSequence = if (s is String) tr(s) else s

    fun user(s: CharSequence): CharSequence = if (s is String) SpannableString(s) else s

    fun display(s: CharSequence, size: Float = 40f): TextView =
        text(copy(s), size, C.TEXT, F.display).apply { setLineSpacing(0f, 0.98f); letterSpacing = -0.01f }

    fun dim(s: CharSequence, size: Float = 13.5f) = text(copy(s), size, C.DIM)

    fun vbox(): LinearLayout = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    fun hbox(): LinearLayout = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun divider(): View = View(c).apply {
        setBackgroundColor(C.LINE)
        layoutParams = lin(MATCH, maxOf(1, dp(0.8f)))
    }

    fun card() = Card(c)

    /** A Lucide icon, tinted. */
    fun lucide(res: Int, size: Int = 18, tint: Int = C.TEXT): ImageView = ImageView(c).apply {
        setImageResource(res)
        setColorFilter(tint)
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = lin(dp(size), dp(size))
    }

    /** Icon sitting in a soft rounded square, used at the start of rows. */
    fun iconBox(res: Int, tint: Int = C.TEXT): View = FrameLayout(c).apply {
        background = GradientDrawable().apply { cornerRadius = c.dpf(11f); setColor(C.SURFACE_HI) }
        addView(lucide(res, 18, tint), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        layoutParams = lin(dp(36), dp(36))
    }

    fun chevron(): View = lucide(R.drawable.lc_chevron_right, 18, C.FAINT)

    private fun dpf(v: Float) = c.dpf(v)

    /** Small uppercase label above a card, with an optional action on the right. */
    fun section(title: String, action: String? = null, actionIcon: Int? = null, onAction: (() -> Unit)? = null): View {
        val row = hbox().apply { setPadding(dp(4), dp(30), 0, dp(10)) }
        row.addView(text(tr(title).uppercase(L.locale()), 11.5f, C.DIM, F.medium).apply { letterSpacing = 0.09f }, lin(0, WRAP, 1f))
        if (action != null) row.addView(chipButton(action, actionIcon) { onAction?.invoke() })
        return row
    }

    /** A saved reply pill. User-written text is shown as-is (never translated) and stays one line. */
    fun templateChip(label: String, onClick: (() -> Unit)? = null): LinearLayout = hbox().apply {
        setPadding(dp(13), dp(8), dp(13), dp(8))
        minimumHeight = dp(38)
        background = GradientDrawable().apply {
            cornerRadius = c.dpf(19f); setColor(C.SURFACE_HI); setStroke(dp(1), C.LINE_STRONG)
        }
        addView(text(label, 13.5f, C.TEXT, F.medium).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(190)
        })
        if (onClick != null) {
            setOnClickListener { onClick() }
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(C.RIPPLE), null,
                GradientDrawable().apply { cornerRadius = c.dpf(19f); setColor(Color.WHITE) })
            contentDescription = label
        }
    }

    /** Small rounded button with an optional leading icon, e.g. "+ Add". */
    fun chipButton(label: String, iconRes: Int? = null, onClick: () -> Unit): View = hbox().apply {
        setPadding(dp(if (iconRes != null) 10 else 14), dp(7), dp(14), dp(7))
        background = GradientDrawable().apply {
            cornerRadius = c.dpf(20f); setColor(C.SURFACE); setStroke(dp(1), C.LINE_STRONG)
        }
        if (iconRes != null) addView(lucide(iconRes, 15).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(6)
        })
        addView(text(tr(label), 13.5f, C.TEXT, F.medium))
        setOnClickListener { onClick() }
        foreground = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(C.RIPPLE), null,
            GradientDrawable().apply { cornerRadius = c.dpf(20f); setColor(Color.WHITE) })
        contentDescription = label
    }

    /** Muted explanatory text, for use inside a card. */
    fun note(s: CharSequence): View = dim(s, 13.5f).apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }

    /** Kept for older call sites: a note outside a card. */
    fun para(s: CharSequence): View = dim(s, 13.5f).apply { setPadding(dp(4), dp(12), dp(4), dp(4)) }

    private fun pressable(v: View) {
        v.foreground = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(C.RIPPLE), null, ColorDrawableCompat.white())
    }

    /**
     * A row for use inside a [Card]: optional icon box, title and subtitle, anything on the right.
     * The subtitle view is tagged "sub" so callers can update it.
     */
    fun item(
        iconRes: Int?, title: CharSequence, sub: CharSequence? = null, trailing: View? = null,
        leading: View? = null, onClick: (() -> Unit)? = null
    ): LinearLayout {
        val r = hbox().apply { setPadding(dp(16), dp(14), dp(16), dp(14)); minimumHeight = dp(64) }
        val lead = leading ?: iconRes?.let { iconBox(it) }
        if (lead != null) r.addView(lead)
        val col = vbox().apply { setPadding(if (lead != null) dp(14) else 0, 0, dp(12), 0) }
        col.addView(text(copy(title), 15.5f, C.TEXT, F.medium))
        if (sub != null) col.addView(dim(sub, 13f).apply { tag = "sub"; setPadding(0, dp(2), 0, 0) })
        r.addView(col, lin(0, WRAP, 1f))
        if (trailing != null) r.addView(trailing)
        if (onClick != null) { r.setOnClickListener { onClick() }; pressable(r) }
        return r
    }

    /** Older flat row API, now card-style without an icon. */
    fun row(title: CharSequence, sub: CharSequence? = null, trailing: View? = null, onClick: (() -> Unit)? = null): LinearLayout =
        item(null, title, sub, trailing, onClick = onClick)

    fun button(label: String, primary: Boolean = true, iconRes: Int? = null, onClick: () -> Unit): TextView = GlintButton(c).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
        setTextColor(if (primary) C.INK else C.TEXT)
        typeface = F.semibold
        setLineSpacing(0f, 1.22f)
        includeFontPadding = true
        gravity = Gravity.CENTER
        setPadding(dp(20), dp(16), dp(20), dp(16))
        background = GradientDrawable().apply {
            cornerRadius = dp(40).toFloat()
            if (primary) setColor(C.TEXT) else { setColor(C.SURFACE); setStroke(dp(1), C.LINE_STRONG) }
        }
        if (iconRes != null) {
            val d = c.getDrawable(iconRes)?.mutate()
            d?.setTint(if (primary) C.INK else C.TEXT)
            setIcon(d, dp(18), dp(10))
        }
        setLabel(tr(label))
        setOnClickListener { if (isEnabled) onClick() }
    }

    fun setButtonEnabled(b: TextView, enabled: Boolean, label: String) {
        b.isEnabled = enabled
        val text = tr(label)
        if (b is GlintButton) b.setLabel(text) else b.text = text
        val fg = if (enabled) C.INK else C.DIM
        b.setTextColor(fg)
        if (b is GlintButton) b.tintIcon(fg) else b.compoundDrawablesRelative[0]?.setTint(fg)
        (b.background as GradientDrawable).setColor(if (enabled) C.TEXT else C.SURFACE_HI)
    }

    fun pill(label: String, selected: Boolean): TextView = text(tr(label), 14f, if (selected) C.INK else C.TEXT, F.medium).apply {
        gravity = Gravity.CENTER
        setPadding(dp(18), 0, dp(18), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(40).toFloat()
            setColor(if (selected) C.TEXT else C.SURFACE)
            setStroke(dp(1), if (selected) C.TEXT else C.LINE)
        }
    }

    fun pillRow(names: List<String>, selected: Int, onSelect: (Int) -> Unit): HorizontalScrollView {
        val row = hbox()
        fun paint(sel: Int) {
            for (i in 0 until row.childCount) {
                val p = row.getChildAt(i) as TextView
                val on = i == sel
                p.setTextColor(if (on) C.INK else C.TEXT)
                (p.background as GradientDrawable).apply {
                    setColor(if (on) C.TEXT else C.SURFACE); setStroke(dp(1), if (on) C.TEXT else C.LINE)
                }
            }
        }
        names.forEachIndexed { i, n ->
            val p = pill(n, i == selected)
            p.setOnClickListener { if (selected >= 0) paint(i); onSelect(i) }
            row.addView(p, lin(WRAP, dp(40), end = dp(8)))
        }
        return HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(row)
        }
    }

    fun icon(pkg: String, size: Int = 40): ImageView = ImageView(c).apply {
        setImageDrawable(Apps.icon(pkg))
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = lin(dp(size), dp(size))
    }

    fun icon(d: Drawable?, size: Int = 40): ImageView = ImageView(c).apply {
        setImageDrawable(d)
        layoutParams = lin(dp(size), dp(size))
    }

    /** Rounded filled text field. */
    fun field(hint: String, onText: (String) -> Unit): EditText = EditText(c).apply {
        this.hint = tr(hint)
        setHintTextColor(C.FAINT)
        setTextColor(C.TEXT)
        typeface = F.body
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        background = GradientDrawable().apply { cornerRadius = c.dpf(16f); setColor(C.SURFACE) }
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        isSingleLine = true
        setPadding(dp(16), dp(14), dp(16), dp(14))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun afterTextChanged(s: Editable?) { onText(s?.toString() ?: "") }
        })
    }

    /** Search box with a magnifier icon. */
    fun search(hint: String, onText: (String) -> Unit): View {
        val box = hbox().apply {
            background = GradientDrawable().apply { cornerRadius = c.dpf(16f); setColor(C.SURFACE) }
            setPadding(dp(14), 0, dp(4), 0)
        }
        box.addView(lucide(R.drawable.lc_search, 18, C.DIM))
        box.addView(field(hint, onText).apply {
            background = null
            setPadding(dp(10), dp(14), dp(10), dp(14))
            inputType = InputType.TYPE_CLASS_TEXT
        }, lin(0, WRAP, 1f))
        return box
    }

    /** Round back button, the page heading right after it, and an optional action on the right. */
    fun back(a: Activity, trailing: View? = null, title: CharSequence? = null, size: Float = 32f, onBack: (() -> Unit)? = null): View {
        val r = hbox().apply { setPadding(0, dp(8), 0, dp(8)) }
        val b = FrameLayout(c).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.SURFACE) }
            addView(lucide(R.drawable.lc_arrow_left, 20), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            setOnClickListener { if (onBack != null) onBack() else a.finish() }
            contentDescription = tr("Back")
        }
        pressable(b)
        r.addView(b, lin(dp(42), dp(42)))
        if (title != null) {
            r.addView(display(title, size).apply {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(14), 0, dp(8), 0)
            }, lin(0, WRAP, 1f))
        } else r.addView(View(c), lin(0, 1, 1f))
        if (trailing != null) r.addView(trailing)
        return r
    }

    /** Small text action with a leading icon, e.g. Remove. */
    fun action(label: CharSequence, iconRes: Int, color: Int = C.DIM, onClick: () -> Unit): View = hbox().apply {
        setPadding(dp(12), dp(8), dp(4), dp(8))
        addView(lucide(iconRes, 16, color))
        addView(text(copy(label), 14f, color, F.medium).apply { setPadding(dp(6), 0, 0, 0) })
        setOnClickListener { onClick() }
    }

    /** Circle tick used in multi-select lists. */
    fun check(on: Boolean): View = CheckDot(c).apply { checked = on; layoutParams = lin(dp(22), dp(22)) }

    fun dot(color: Int, size: Int = 8): View = View(c).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        layoutParams = lin(dp(size), dp(size), end = dp(14))
    }
}

private object ColorDrawableCompat {
    fun white() = android.graphics.drawable.ColorDrawable(Color.WHITE)
}

/** Pill switch matching the Glint look: light track + dark knob when on. */
class Toggle(c: Context) : View(c) {
    /** Current state. Tapping flips it, animates the knob and calls [onChange]. */
    var checked = false
        private set
    var onChange: ((Boolean) -> Unit)? = null
    /** Row title for screen readers; the on/off state is appended automatically. */
    var desc: String? = null
    private var pos = 0f
    private var animator: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rf = RectF()

    private fun stateText(): String = tr(if (checked) "on" else "off")

    private fun described(d: String): String =
        if (Build.VERSION.SDK_INT >= 30) d else "$d, ${stateText()}"

    private fun updateA11y(sendEvent: Boolean) {
        val d = desc ?: return
        contentDescription = described(d)
        if (Build.VERSION.SDK_INT >= 30) stateDescription = stateText()
        if (sendEvent) sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
    }

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        setOnClickListener {
            checked = !checked
            updateA11y(sendEvent = true)
            slideTo(if (checked) 1f else 0f)
            Haptics.click(context)
            onChange?.invoke(checked)
        }
    }

    /** Shows a saved state without animating or calling [onChange]. */
    fun showState(v: Boolean) {
        animator?.cancel(); animator = null
        checked = v
        pos = if (v) 1f else 0f
        updateA11y(sendEvent = false)
        invalidate()
    }

    @Suppress("DEPRECATION")
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = checked
        info.isClickable = true
        info.isFocusable = true
        desc?.let { info.contentDescription = described(it) }
        if (Build.VERSION.SDK_INT >= 30) info.stateDescription = stateText()
        if (isClickable) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
    }

    private fun slideTo(to: Float) {
        animator?.cancel()
        if (!isAttachedToWindow) { pos = to; invalidate(); return }
        animator = ValueAnimator.ofFloat(pos, to).apply {
            duration = 160
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    // 48dp touch target; the visible pill stays 32dp high inside it.
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(54), context.dp(48))

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = context.dp(32).toFloat()
        val top = (height - h) / 2f
        rf.set(0f, top, w, top + h)
        p.color = blend(C.TRACK_OFF, C.TEXT, pos)
        cv.drawRoundRect(rf, h / 2, h / 2, p)
        val r = h / 2 - context.dpf(4f)
        val cx = h / 2 + (w - h) * pos
        p.color = blend(C.KNOB_OFF, C.INK, pos)
        cv.drawCircle(cx, top + h / 2, r, p)
    }

    companion object {
        fun blend(a: Int, b: Int, t: Float): Int = Color.argb(
            (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
        )
    }
}

class CheckDot(c: Context) : View(c) {
    var checked = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    override fun onDraw(cv: Canvas) {
        val r = min(width, height) / 2f
        if (checked) {
            p.style = Paint.Style.FILL; p.color = C.OK
            cv.drawCircle(r, r, r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(2f); p.color = C.INK
            p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
            path.reset()
            path.moveTo(r * 0.55f, r * 1.02f); path.lineTo(r * 0.88f, r * 1.34f); path.lineTo(r * 1.45f, r * 0.7f)
            cv.drawPath(path, p)
        } else {
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(1.2f); p.color = C.LINE_STRONG
            cv.drawCircle(r, r, r - p.strokeWidth, p)
        }
    }
}

/** Thin slider: hairline track, light filled part, round light thumb. */
@SuppressLint("ViewConstructor")
class Slider(c: Context, val min: Int, val max: Int, initial: Int) : View(c) {
    var value = initial.coerceIn(min, max)
        private set
    var onChange: ((Int) -> Unit)? = null
    var onRelease: ((Int) -> Unit)? = null
    /** Spoken label for screen readers, e.g. "Brightness". */
    var desc: String? = null
    /** A coloured track (from its start to its end in pixels) in place of the plain one. */
    var track: ((Float, Float) -> Shader)? = null
    /** The thumb's colour when the track is coloured. */
    var knob = Color.WHITE
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pad get() = context.dpf(18f)

    init {
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun showValue(v: Int) {
        value = v.coerceIn(min, max)
        invalidate()
        if (isShown) sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
    }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension(MeasureSpec.getSize(w), context.dp(48))

    override fun onDraw(cv: Canvas) {
        val y = height / 2f
        val x0 = pad; val x1 = width - pad
        val f = (value - min).toFloat() / (max - min).coerceAtLeast(1)
        val x = x0 + (x1 - x0) * f
        val t = track
        if (t != null) {
            p.strokeWidth = context.dpf(12f); p.strokeCap = Paint.Cap.ROUND
            p.color = Color.WHITE
            p.shader = t(x0, x1); cv.drawLine(x0, y, x1, y, p); p.shader = null
            p.color = C.TEXT; cv.drawCircle(x, y, context.dpf(13f), p)
            p.color = knob; cv.drawCircle(x, y, context.dpf(10f), p)
            return
        }
        p.strokeWidth = context.dpf(3f); p.strokeCap = Paint.Cap.ROUND
        p.color = C.TRACK_OFF; cv.drawLine(x0, y, x1, y, p)
        p.color = C.TEXT; cv.drawLine(x0, y, x, y, p)
        cv.drawCircle(x, y, context.dpf(11f), p)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.isEnabled = isEnabled
        if (desc != null) info.contentDescription = desc
        @Suppress("DEPRECATION")
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, min.toFloat(), max.toFloat(), value.toFloat()
        )
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
    }

    private fun stepValue(): Int = maxOf(1, (max - min) / 20)

    private fun setFromAccessibility(v: Int) {
        val nv = v.coerceIn(min, max)
        if (nv == value) return
        value = nv
        invalidate()
        Haptics.tick(context, always = true)
        onChange?.invoke(nv)
        onRelease?.invoke(nv)
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
    }

    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { setFromAccessibility(value + stepValue()); return true }
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { setFromAccessibility(value - stepValue()); return true }
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id -> {
                args?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)?.let {
                    setFromAccessibility(Math.round(it))
                    return true
                }
            }
        }
        return super.performAccessibilityAction(action, args)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_MOVE -> Unit
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                onRelease?.invoke(value)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onRelease?.invoke(value)
                return true
            }
            else -> return true
        }
        val f = ((e.x - pad) / (width - 2 * pad)).coerceIn(0f, 1f)
        val v = min + Math.round(f * (max - min))
        if (v != value) { value = v; invalidate(); Haptics.tick(context, always = true); onChange?.invoke(v) }
        return true
    }
}

/** Phone silhouette with live glows. In interactive mode, tap an edge or drag along it to place a glow. */
@SuppressLint("ViewConstructor")
class PhoneView(c: Context, var interactive: Boolean = false) : View(c) {
    var glows: List<Glow> = emptyList()
    /** ids currently lit; null = show every glow. */
    var onlyActive: Set<String>? = null
    var onPlace: ((edge: Int, position: Float) -> Unit)? = null
    /** The finger left the phone after placing a glow. */
    var onPlaced: (() -> Unit)? = null
    /** Draw a black screen with a clock, like Glint's lock screen (used by the walkthrough). */
    var lockScreen = false
    private val clockP = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rf = RectF()
    private val clip = Path()
    private val memory = HashMap<String, GlowStrip.Memory>()
    private var grabEdge = -1
    private var bodyShader: Shader? = null
    private var scale = 1f
    private var dateText = ""
    private var dateDay = -1L

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        bodyShader = null
        scale = (h - context.dpf(2.8f)) / ScreenSize.portrait(context).second
    }

    @SuppressLint("DrawAllocation")
    override fun onDraw(cv: Canvas) {
        val sw = context.dpf(1.4f)
        rf.set(sw, sw, width - sw, height - sw)
        val radius = width * 0.2f
        if (bodyShader == null) bodyShader = LinearGradient(0f, 0f, 0f, height.toFloat(), 0xFF17171B.toInt(), 0xFF101013.toInt(), Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL; p.shader = if (lockScreen) null else bodyShader
        if (lockScreen) p.color = 0xFF000000.toInt()
        cv.drawRoundRect(rf, radius, radius, p)
        p.shader = null
        if (lockScreen) {
            clockP.typeface = F.light; clockP.color = D.TEXT; clockP.textSize = width * 0.24f
            cv.drawText("19:42", width / 2f, height * 0.3f, clockP)
            clockP.typeface = F.body; clockP.color = D.DIM; clockP.textSize = width * 0.07f
            // the date only changes once a day
            val day = java.time.LocalDate.now().toEpochDay()
            if (day != dateDay) { dateDay = day; dateText = java.text.SimpleDateFormat("EEE d MMM", L.locale()).format(java.util.Date()) }
            cv.drawText(dateText, width / 2f, height * 0.3f + width * 0.12f, clockP)
        }

        val t = Anims.clock(SystemClock.elapsedRealtime())
        clip.reset(); clip.addRoundRect(rf, radius, radius, Path.Direction.CW)
        cv.save(); cv.clipPath(clip)
        // measured from the drawn screen, whose own corners the glows then follow
        cv.translate(rf.left, rf.top)
        val bend = if (Prefs.curveOn && Curve.supported) Bend(radius, rf.width(), rf.height()) else null
        for (g in glows) {
            if (!g.enabled) continue
            if (onlyActive != null && g.id !in onlyActive!!) continue
            val vertical = g.edge < 2
            val primary = if (vertical) rf.height() else rf.width()
            val len = g.length * primary
            val start = g.position * (primary - len)
            val edgeLine = when (g.edge) { 0, 2 -> 0f; 1 -> rf.width(); else -> rf.height() }
            val mem = memory.getOrPut(g.id) { GlowStrip.Memory() }
            GlowStrip.draw(
                cv, g.edge, edgeLine, start, len,
                maxOf(context.dpf(2f), context.dpf(g.thickness.toFloat()) * scale * 1.6f),
                maxOf(context.dpf(4f), context.dpf(g.bloom.toFloat()) * scale * 1.6f),
                resources.displayMetrics.density,
                // while editing, everyone with a colour of their own shows beside the glow's
                if (interactive) Marks.preview(g) else listOf(Marks.own(g)), t, mem,
                least = 5f, space = 1f, bend = bend
            )
        }
        cv.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = 0xFF2E2E35.toInt()
        cv.drawRoundRect(rf, radius, radius, p)
        p.style = Paint.Style.FILL; p.color = 0xFF2A2A30.toInt()
        val nw = width * 0.26f; val nh = context.dpf(5f); val ny = rf.top + context.dpf(9f)
        rf.set(width / 2f - nw / 2, ny, width / 2f + nw / 2, ny + nh)
        cv.drawRoundRect(rf, nh / 2, nh / 2, p)
        if (isShown) postInvalidateDelayed(33L) // ~30 fps, like the real glows
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) return false
        val x = e.x.coerceIn(0f, width.toFloat()); val y = e.y.coerceIn(0f, height.toFloat())
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            val d = floatArrayOf(x, width - x, y, height - y)
            grabEdge = d.indices.minByOrNull { d[it] } ?: 1
        }
        val ending = e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL
        if (ending) parent?.requestDisallowInterceptTouchEvent(false)
        val g = glows.firstOrNull() ?: return true
        val vertical = grabEdge < 2
        val primary = if (vertical) height.toFloat() else width.toFloat()
        val len = g.length * primary
        val along = if (vertical) y else x
        val pos = ((along - len / 2f) / (primary - len).coerceAtLeast(1f)).coerceIn(0f, 1f)
        onPlace?.invoke(grabEdge, (pos * 100f).toInt() / 100f)
        if (ending) {
            if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
            onPlaced?.invoke()
        }
        return true
    }
}

/** Small card preview of one animation along a top edge. */
@SuppressLint("ViewConstructor")
class MiniAnimView(c: Context, val anim: String, var color: Int) : View(c) {
    /** True only when this card is actually on screen, not scrolled out of either scroll view. */
    private var onScreen = true

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        val was = onScreen
        onScreen = isVisible && isShown
        if (onScreen && !was) postInvalidateOnAnimation()
    }

    private val slot = GlowPainter.Slot()

    override fun onDraw(cv: Canvas) {
        val t = Anims.clock(SystemClock.elapsedRealtime())
        GlowPainter.draw(cv, 2, 0f, width * 0.1f, width * 0.8f, context.dpf(3f), context.dpf(9f), color, anim, t, 1f, 12, slot = slot)
        // about 30 frames a second, like the real glows, instead of every screen refresh
        if (onScreen) postInvalidateDelayed(33L)
    }
}

object ScreenSize {
    /** Real display size in the current orientation (includes system bars). */
    @Suppress("DEPRECATION")
    fun current(c: Context): Pair<Float, Float> {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        val m = android.util.DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(m)
        return m.widthPixels.toFloat() to m.heightPixels.toFloat()
    }

    fun portrait(c: Context): Pair<Float, Float> {
        val (w, h) = current(c)
        return min(w, h) to maxOf(w, h)
    }
}

/** Base for every screen: dark, edge-to-edge, content in a scroll view with an optional pinned footer. */
abstract class Page : Activity() {
    lateinit var ui: Ui

    /** Light or dark when this screen was built; a change in Settings rebuilds it on return. */
    private var builtLight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        Prefs.init(this)
        builtLight = Theme.apply(this)
        // the window, dialogs and pickers follow the same appearance as Glint's own views
        setTheme(if (builtLight) R.style.Theme_Glint_Light else R.style.Theme_Glint)
        super.onCreate(savedInstanceState)
        F.init(this)
        Store.init(this)
        GlowController.init(this)
        ui = Ui(this)
        edgeToEdge()
    }

    override fun onResume() {
        super.onResume()
        // appearance or contrast changed on another screen: rebuild this one to match
        val light = Theme.apply(this)
        if (light != builtLight || window.decorView.tag != C.contrast) {
            if (window.decorView.tag != null) { recreate(); return }
        }
        window.decorView.tag = C.contrast
    }

    @Suppress("DEPRECATION")
    private fun edgeToEdge() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.decorView.setBackgroundColor(C.BG)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val dark = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (C.light) dark else 0, dark)
        } else {
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (C.light) {
                flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                if (Build.VERSION.SDK_INT >= 27) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            window.decorView.systemUiVisibility = flags
        }
    }

    /** Sets [content] as the page, scrolling, with side gutters and system-bar insets. */
    fun scaffold(content: View, footer: View? = null, header: View? = null): ScrollView {
        val side = dp(24)
        val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true }
        content.setPadding(side, 0, side, dp(40))
        sv.addView(content, ViewGroup.LayoutParams(MATCH, WRAP))
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.BG) }
        if (header != null) {
            // pinned above the scrolling content
            header.setPadding(side, 0, side, 0)
            header.setBackgroundColor(C.BG)
            root.addView(header, lin(MATCH, WRAP))
        }
        root.addView(sv, lin(MATCH, 0, 1f))
        if (footer != null) {
            // use start/end margins (the same fields lin() sets) so the side gutters apply on every layout direction
            footer.layoutParams = lin(MATCH, WRAP, top = dp(8), bottom = dp(16), start = side, end = side)
            root.addView(footer)
        }
        root.setOnApplyWindowInsetsListener { v, ins ->
            val top: Int; val bottom: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                top = b.top; bottom = b.bottom
            } else {
                @Suppress("DEPRECATION")
                run { top = ins.systemWindowInsetTop; bottom = ins.systemWindowInsetBottom }
            }
            v.setPadding(0, top + dp(8), 0, bottom)
            ins
        }
        setContentView(root)
        return sv
    }
}

fun timeAgo(at: Long): String {
    val s = (System.currentTimeMillis() - at) / 1000
    return when {
        s < 60 -> tr("now")
        s < 3600 -> trf("%d min", s / 60)
        s < 86400 -> trf("%d h", s / 3600)
        else -> trf("%d d", s / 86400)
    }
}
