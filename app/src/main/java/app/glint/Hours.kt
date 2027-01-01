package app.glint

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** "Mon–Fri", "Every day" or "Mon, Wed, Sat". */
fun Schedule.daysText(): String {
    val names = java.text.DateFormatSymbols(L.locale()).shortWeekdays
    fun name(d: Int) = names[if (d == 6) 1 else d + 2]
    val on = (0..6).filter { days shr it and 1 == 1 }
    return when {
        on.size == 7 -> tr("Every day")
        on.size >= 3 && on.last() - on.first() == on.size - 1 -> name(on.first()) + "–" + name(on.last())
        else -> on.joinToString(", ") { name(it) }
    }
}

/** "Mon–Fri · 08:00–17:00". */
fun Schedule.text(c: android.content.Context): String =
    if (start == end) daysText() else daysText() + " · " + SettingsActions.timeLabel(c, start) + "–" + SettingsActions.timeLabel(c, end)

/** Why a glow is dark right now ("Snoozed until 14:30", "Off now · Mon–Fri · 08:00–17:00"), or null. */
fun Glow.restText(c: android.content.Context): String? {
    val until = Snoozes.until(id)
    return when {
        until > 0L -> trf("Snoozed until %s", SettingsActions.clockAt(c, until))
        !schedule.allows(System.currentTimeMillis()) -> tr("Off now") + " · " + schedule.text(c)
        !Modes.allows(id) -> trf("Dark in %s mode", Modes.active()?.name ?: "")
        else -> null
    }
}

/** The days and hours one glow may light. */
fun Page.hoursCard(g: Glow, onChange: () -> Unit): Card {
    val card = ui.card()
    val days = ui.hbox().apply { setPadding(dp(12), dp(4), dp(12), dp(12)) }
    val from = ui.text("", 14f, C.DIM, F.medium)
    val to = ui.text("", 14f, C.DIM, F.medium)
    val names = java.text.DateFormatSymbols(L.locale())
    val dots = ArrayList<TextView>()

    fun paint() {
        val s = g.schedule
        from.text = SettingsActions.timeLabel(this, s.start)
        to.text = SettingsActions.timeLabel(this, s.end) + if (s.end < s.start) " · " + tr("next day") else ""
        dots.forEachIndexed { d, t ->
            val on = s.days shr d and 1 == 1
            t.setTextColor(if (on) C.INK else C.DIM)
            t.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(if (on) C.TEXT else C.SURFACE_HI)
            }
            t.isSelected = on
            t.contentDescription = names.weekdays[if (d == 6) 1 else d + 2] + ", " + tr(if (on) "on" else "off")
        }
    }
    fun change(s: Schedule) { g.schedule = s; paint(); onChange() }
    fun pick(start: Boolean) {
        val now = if (start) g.schedule.start else g.schedule.end
        Dialogs.timePicker(this, { _, h, m ->
            val at = h * 60 + m
            change(if (start) g.schedule.copy(start = at) else g.schedule.copy(end = at))
        }, now / 60, now % 60, android.text.format.DateFormat.is24HourFormat(this)).show()
    }

    for (d in 0..6) {
        val short = names.shortWeekdays[if (d == 6) 1 else d + 2]
        // two letters: with one, Tuesday and Thursday look the same
        val t = ui.text(ui.user(short.take(2)), 13.5f, C.DIM, F.medium).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                val next = g.schedule.days xor (1 shl d)
                // no days at all would be a glow that never lights
                if (next != 0) { Haptics.click(this@hoursCard); change(g.schedule.copy(days = next)) }
            }
        }
        dots.add(t)
        days.addView(android.widget.FrameLayout(this).apply {
            addView(t, android.widget.FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
        }, lin(0, dp(48), 1f))
    }
    val startRow = ui.item(R.drawable.lc_clock, "From", null, from) { pick(true) }
    val endRow = ui.item(R.drawable.lc_clock, "To", null, to) { pick(false) }
    fun show(on: Boolean) {
        val v = if (on) View.VISIBLE else View.GONE
        days.visibility = v; startRow.visibility = v; endRow.visibility = v
        card.tidyDividers()
    }
    card.add(toggleItem(R.drawable.lc_calendar, "Only at certain times",
        "Outside these times messages are kept, and light up when the next one starts.",
        "This glow can light at any time.",
        { g.schedule.on }, { change(g.schedule.copy(on = it)); show(it) }))
    card.add(days); card.add(startRow); card.add(endRow)
    paint(); show(g.schedule.on)
    return card
}

/** Snoozes this glow from its own page, or ends the snooze it's in. */
fun Page.snoozeRow(g: Glow): Pair<View, () -> Unit> {
    lateinit var refresh: () -> Unit
    val row: LinearLayout = ui.item(R.drawable.lc_moon, "Snooze this glow", " ", ui.chevron()) {
        if (Snoozes.until(g.id) > 0L) { GlowController.endSnooze(g.id); refresh() }
        else {
            val choices = GlowController.snoozeChoices()
            Dialogs.builder(this)
                .setTitle(trf("Snooze %s", g.label))
                .setItems(choices.map { it.first }.toTypedArray()) { d, i ->
                    GlowController.snooze(g.id, choices[i].second); d.dismiss(); refresh()
                }
                .setNegativeButton(tr("Cancel"), null)
                .show()
        }
    }
    val sub: TextView? = row.findViewWithTag("sub")
    refresh = {
        val until = Snoozes.until(g.id)
        sub?.text = if (until > 0L) trf("Snoozed until %s. Tap to end it now.", SettingsActions.clockAt(this, until))
            else tr("Messages wait, then light up together. You can also hold the glow itself.")
    }
    refresh()
    return row to refresh
}
