package app.glint

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.Calendar

/**
 * When a glow may light: chosen days, from [start] to [end] in minutes after midnight.
 * An end at or before the start runs past midnight and belongs to the day it began.
 */
data class Schedule(
    val on: Boolean = false,
    /** One bit a day, Monday first. */
    val days: Int = WEEKDAYS,
    val start: Int = 8 * 60,
    val end: Int = 17 * 60
) {
    private fun day(d: Int) = days shr ((d + 7) % 7) and 1 == 1

    /** True when a glow may light on day [d] (0 Monday … 6 Sunday) at [minute]. */
    fun allows(d: Int, minute: Int): Boolean {
        if (!on) return true
        return when {
            start == end -> day(d)
            start < end -> day(d) && minute in start until end
            else -> (day(d) && minute >= start) || (day(d - 1) && minute < end)
        }
    }

    fun allows(at: Long): Boolean {
        if (!on) return true
        val c = Calendar.getInstance().apply { timeInMillis = at }
        return allows((c.get(Calendar.DAY_OF_WEEK) + 5) % 7, c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))
    }

    /** The next moment after [now] when [allows] gives a different answer, or 0 if it never does. */
    fun nextChange(now: Long): Long {
        if (!on) return 0L
        val current = allows(now)
        for (add in 0..8) for (m in sortedSetOf(0, start, end)) {
            val at = Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, add)
                set(Calendar.HOUR_OF_DAY, m / 60); set(Calendar.MINUTE, m % 60)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            if (at > now && allows(at) != current) return at
        }
        return 0L
    }

    fun toJson(): JSONObject = JSONObject().put("on", on).put("days", days).put("start", start).put("end", end)

    companion object {
        const val WEEKDAYS = 0b0011111
        const val ALL = 0b1111111

        fun valid(o: JSONObject): Boolean =
            o.opt("on") is Boolean && o.opt("days") is Int && o.optInt("days") in 1..ALL &&
                o.opt("start") is Int && o.optInt("start") in 0..1439 && o.opt("end") is Int && o.optInt("end") in 0..1439

        fun fromJson(o: JSONObject?): Schedule = if (o == null || !valid(o)) Schedule()
            else Schedule(o.optBoolean("on"), o.optInt("days"), o.optInt("start"), o.optInt("end"))
    }
}

/** Glows put off for a while. Kept on the phone, so a restart doesn't wake them early. */
object Snoozes {
    private const val KEY = "snoozed_glows"
    private var until: HashMap<String, Long>? = null

    private fun map(): HashMap<String, Long> = until ?: HashMap<String, Long>().also { m ->
        until = m
        runCatching {
            val o = JSONObject(Prefs.raw().getString(KEY, "{}") ?: "{}")
            for (k in o.keys()) m[k] = o.getLong(k)
        }
    }

    private fun save() {
        val o = JSONObject()
        for ((k, v) in map()) o.put(k, v)
        Prefs.raw().edit().putString(KEY, o.toString()).apply()
    }

    /** When [id]'s snooze ends, or 0. */
    fun until(id: String, now: Long = System.currentTimeMillis()): Long = map()[id]?.takeIf { it > now } ?: 0L
    fun set(id: String, at: Long) { map()[id] = at; save() }
    fun end(id: String) { if (map().remove(id) != null) save() }
    fun next(): Long = map().values.minOrNull() ?: 0L

    /** Takes out and returns every snooze that has run out by [now]. */
    fun expire(now: Long): List<String> {
        val over = map().filterValues { it <= now }.keys.toList()
        if (over.isNotEmpty()) { over.forEach { map().remove(it) }; save() }
        return over
    }
}

/**
 * Runs [due] at the next moment something is waiting for: a reminder, the end of a snooze, or a
 * glow's hours starting or ending. An alarm covers the time the phone sleeps, a plain timer the
 * time it's awake; whichever comes first wins. Neither needs a permission.
 */
@SuppressLint("StaticFieldLeak")
class NextMoment(private val c: Context, private val due: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val am = c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
    private val alarm = AlarmManager.OnAlarmListener { fire() }
    private val timer = Runnable { fire() }

    private fun fire() { cancel(); due() }

    private fun cancel() {
        main.removeCallbacks(timer)
        runCatching { am?.cancel(alarm) }
    }

    /** @param wake bring a sleeping phone round for it, for glows allowed to wake the screen */
    fun set(at: Long, wake: Boolean) {
        cancel()
        if (at <= 0L) return
        val left = (at - System.currentTimeMillis()).coerceAtLeast(0L)
        main.postDelayed(timer, left + 50L)
        runCatching {
            am?.set(if (wake) AlarmManager.RTC_WAKEUP else AlarmManager.RTC, at, "glint-next", alarm, main)
        }
    }
}
