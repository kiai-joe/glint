package app.glint

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Quiet hours that differ by day. A night belongs to the day it starts on, so Friday's can end late on Saturday. */
object QuietWeek {
    /** One night: from [start] to [end] in minutes after midnight, or null for no quiet time. */
    data class Night(val start: Int, val end: Int)

    /** Seven nights, Monday first: "1320-420,1320-420,…,off". */
    fun toText(week: List<Night?>): String = week.joinToString(",") { if (it == null) "off" else "${it.start}-${it.end}" }

    fun parse(text: String): List<Night?>? {
        val parts = text.split(",")
        if (parts.size != 7) return null
        return parts.map { p ->
            if (p == "off") return@map null
            val n = p.split("-").map { it.toIntOrNull() ?: return null }
            if (n.size != 2 || n.any { it !in 0..1439 } || n[0] == n[1]) return null
            Night(n[0], n[1])
        }
    }

    /** Whether day [d] (0 Monday) at [minute] is quiet: tonight has started, or last night isn't over. */
    fun quiet(week: List<Night?>, d: Int, minute: Int): Boolean = spans(week, d).any { minute in it.first until it.second }

    /** The quiet parts of day [d], from midnight to midnight, for the timeline. */
    fun spans(week: List<Night?>, d: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        week[(d + 6) % 7]?.let { if (it.start > it.end && it.end > 0) out.add(0 to it.end) }
        week[d]?.let { out.add(it.start to if (it.start < it.end) it.end else 1440) }
        return out
    }

    fun today(): Int = (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
}

/** Seven nights to set one by one; [onChange] runs after each change. */
fun Page.quietDays(onChange: () -> Unit): Pair<View, () -> Unit> {
    val box: LinearLayout = ui.vbox()
    val names = java.text.DateFormatSymbols(L.locale()).weekdays
    val values = ArrayList<TextView>()

    fun week() = QuietWeek.parse(Prefs.quietWeek) ?: List(7) { QuietWeek.Night(Prefs.quietStart, Prefs.quietEnd) }
    fun label(n: QuietWeek.Night?) = if (n == null) tr("Off")
        else SettingsActions.timeLabel(this, n.start) + "–" + SettingsActions.timeLabel(this, n.end)
    fun paint() = week().forEachIndexed { d, n -> values[d].text = label(n) }
    fun set(d: Int, n: QuietWeek.Night?) {
        Prefs.quietWeek = QuietWeek.toText(week().toMutableList().also { it[d] = n })
        paint(); onChange()
    }

    fun edit(d: Int) {
        val day = names[if (d == 6) 1 else d + 2].replaceFirstChar { it.uppercase(L.locale()) }
        val now = week()[d]
        fun pick(title: String, at: Int, done: (Int) -> Unit) =
            Dialogs.timePicker(this, { _, h, m -> done(h * 60 + m) }, at / 60, at % 60,
                android.text.format.DateFormat.is24HourFormat(this)).apply { setTitle(title) }.show()
        fun times() {
            val from = now ?: QuietWeek.Night(Prefs.quietStart, Prefs.quietEnd)
            pick(tr("Quiet from"), from.start) { s ->
                pick(tr("Quiet until"), from.end) { e ->
                    if (s == e) android.widget.Toast.makeText(this, tr("Choose two different times."), android.widget.Toast.LENGTH_SHORT).show()
                    else set(d, QuietWeek.Night(s, e))
                }
            }
        }
        if (now == null) { times(); return }
        Dialogs.builder(this)
            .setTitle(trf("%s night", day))
            .setItems(arrayOf(tr("Change the times"), tr("No quiet time"), tr("Use these times every day"))) { dlg, i ->
                dlg.dismiss()
                when (i) {
                    0 -> times()
                    1 -> set(d, null)
                    else -> { Prefs.quietWeek = QuietWeek.toText(List(7) { now }); paint(); onChange() }
                }
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    for (d in 0..6) {
        val v = ui.text("", 14f, C.DIM, F.medium)
        values.add(v)
        val day = names[if (d == 6) 1 else d + 2].replaceFirstChar { it.uppercase(L.locale()) }
        if (d > 0) box.addView(View(this).apply { setBackgroundColor(C.LINE) }, lin(MATCH, maxOf(1, dp(0.8f)), start = dp(16), end = dp(16)))
        box.addView(ui.item(null, ui.user(day), null, v) { edit(d) }.apply { minimumHeight = dp(52); setPadding(dp(16), dp(8), dp(16), dp(8)) })
    }
    paint()
    return box to { paint() }
}
