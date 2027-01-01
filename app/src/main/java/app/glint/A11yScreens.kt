package app.glint

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** A row of mutually exclusive choices ("Tap · Swipe in · Both"), read out as radio buttons. */
@SuppressLint("ViewConstructor")
class Segmented(c: Context, private val labels: List<String>, selected: Int, private val onPick: (Int) -> Unit) : LinearLayout(c) {
    private val items = ArrayList<TextView>()
    var selected = selected
        private set

    init {
        orientation = HORIZONTAL
        setPadding(c.dp(4), c.dp(4), c.dp(4), c.dp(4))
        background = GradientDrawable().apply { cornerRadius = c.dpf(24f); setColor(C.SURFACE_HI) }
        val ui = Ui(c)
        labels.forEachIndexed { i, l ->
            val t = ui.text(tr(l), 14f, C.DIM, F.medium).apply {
                gravity = Gravity.CENTER
                minHeight = c.dp(48)
                setPadding(c.dp(8), 0, c.dp(8), 0)
                maxLines = 2
                setOnClickListener { if (this@Segmented.selected != i) { select(i); Haptics.click(c); onPick(i) } }
            }
            items.add(t)
            addView(t, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        select(selected)
    }

    fun select(i: Int) {
        selected = i
        items.forEachIndexed { k, t ->
            val on = k == i
            t.setTextColor(if (on) C.INK else C.DIM)
            t.typeface = if (on) F.semibold else F.medium
            t.background = if (on) GradientDrawable().apply { cornerRadius = context.dpf(20f); setColor(C.TEXT) } else null
            t.isSelected = on
            t.contentDescription = t.text.toString() + ", " + trf("%1\$d of %2\$d", k + 1, items.size) +
                if (on) ", " + tr("selected") else ""
        }
    }
}

/** A titled block holding a [Segmented] choice and a line under it that explains the choice. */
fun Page.choiceItem(icon: Int, title: String, options: List<String>, selected: Int, explain: (Int) -> String, onPick: (Int) -> Unit): View {
    val box = ui.vbox().apply { setPadding(dp(16), dp(14), dp(16), dp(16)) }
    val head = ui.hbox()
    head.addView(ui.lucide(icon, 18, C.TEXT))
    head.addView(ui.text(tr(title), 15.5f, C.TEXT, F.medium).apply { setPadding(dp(12), 0, 0, 0); markHeading() }, lin(0, WRAP, 1f))
    box.addView(head)
    val note = ui.dim(tr(explain(selected)), 13f)
    val seg = Segmented(this, options, selected) { i -> note.text = tr(explain(i)); onPick(i) }
    box.addView(seg, lin(top = dp(12)))
    box.addView(note, lin(top = dp(10)))
    return box
}

/** Quiet hours drawn across a day: the quiet span in gold, and a mark for now. */
class QuietTimeline(c: Context) : View(c) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val span = Paint(Paint.ANTI_ALIAS_FLAG)
    private val now = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.TEXT }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.dpf(11f); typeface = F.medium }
    private val r = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    fun describe() {
        contentDescription = if (!Prefs.quietHours) tr("Quiet hours are off")
            else if (Prefs.quietWeek.isNotEmpty()) tr("Different times each day")
            else trf("Quiet from %1\$s to %2\$s", SettingsActions.timeLabel(context, Prefs.quietStart), SettingsActions.timeLabel(context, Prefs.quietEnd))
        invalidate()
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val barTop = context.dpf(6f); val barH = context.dpf(14f)
        val rad = barH / 2
        track.color = C.SURFACE_HI
        r.set(0f, barTop, w, barTop + barH)
        cv.drawRoundRect(r, rad, rad, track)
        span.color = if (Prefs.quietHours) 0x99F6C66E.toInt() else C.LINE_STRONG
        cv.save()
        cv.clipRect(0f, barTop, w, barTop + barH)
        for ((from, to) in Rules.quietToday()) {
            // parts that run into the next or the last day keep a flat end there
            r.set(if (from == 0) -rad else from / 1440f * w, barTop, if (to == 1440) w + rad else to / 1440f * w, barTop + barH)
            cv.drawRoundRect(r, rad, rad, span)
        }
        cv.restore()
        val cal = java.util.Calendar.getInstance()
        val x = (cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)) / 1440f * w
        cv.drawRect(x - context.dpf(1f), barTop - context.dpf(4f), x + context.dpf(1f), barTop + barH + context.dpf(4f), now)
        label.color = C.DIM
        val y = barTop + barH + context.dpf(18f)
        for ((h, align) in listOf(0 to Paint.Align.LEFT, 6 to Paint.Align.CENTER, 12 to Paint.Align.CENTER, 18 to Paint.Align.CENTER, 24 to Paint.Align.RIGHT)) {
            label.textAlign = align
            cv.drawText(String.format(L.locale(), "%02d", h % 24), h / 24f * w, y, label)
        }
    }
}
