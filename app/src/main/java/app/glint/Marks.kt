package app.glint

import android.graphics.Canvas
import org.json.JSONArray
import org.json.JSONObject

/** Someone (or a group chat) with a colour of their own inside one glow. */
data class Person(
    val name: String,
    val color: Int,
    /** One of [Anims.ALL], or empty to move the way the glow does. */
    val animation: String = ""
) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("color", color).put("anim", animation)

    companion object {
        const val NAME_MAX = 80
        /** Most people one glow can tell apart. */
        const val MAX = 20

        fun fromJson(o: JSONObject): Person? {
            val name = o.optString("name", "").trim().take(NAME_MAX)
            if (name.isEmpty()) return null
            return Person(
                name = name,
                // always solid: a see-through colour would light nothing
                color = o.optInt("color", GlowPalette.swatches[0]) or (0xFF shl 24),
                animation = o.optString("anim", "").let { if (it in Anims.ALL) it else "" }
            )
        }

        fun listFrom(a: JSONArray?): MutableList<Person> {
            val out = mutableListOf<Person>()
            if (a != null) for (i in 0 until a.length()) {
                val p = a.optJSONObject(i)?.let { fromJson(it) } ?: continue
                if (out.size < MAX && out.none { People.key(it.name) == People.key(p.name) }) out.add(p)
            }
            return out
        }
    }
}

/** Matching the names apps put in notifications to the people chosen for a glow. */
object People {
    private val INVISIBLE = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2069\\uFEFF]")
    private val SPACES = Regex("\\s+")

    /** What a name is compared by: case, spacing, WhatsApp's "~ " and invisible marks don't count. */
    fun key(name: String): String =
        name.replace(INVISIBLE, "").replace('\u00A0', ' ').trim().removePrefix("~").trim()
            .replace(SPACES, " ").lowercase()

    /** The last nine digits when [key] is a phone number, so 0712… and +254 712… are the same person. */
    private fun number(key: String): String? {
        if (key.any { it.isLetter() }) return null
        val digits = key.filter { it.isDigit() }
        return if (digits.length >= 9) digits.takeLast(9) else null
    }

    fun same(a: String, b: String): Boolean {
        val x = key(a); val y = key(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val n = number(x) ?: return false
        return n == number(y)
    }

    /** The first of [names] that belongs to one of [people]; put the sender before the chat's title. */
    fun find(people: List<Person>, vararg names: String?): Person? {
        if (people.isEmpty()) return null
        for (n in names) {
            if (n.isNullOrBlank()) continue
            people.firstOrNull { same(it.name, n) }?.let { return it }
        }
        return null
    }
}

/** One piece of light on a glow: a waiting message, or a missed call. */
data class Mark(
    val color: Int, val animation: String, val rank: Int = Marks.PLAIN,
    val tune: Tune = Tune.NORMAL, val fill: Fill? = null
) {
    val call: Boolean get() = rank == Marks.CALL
    /** Changes by itself, frame by frame, until the glow settles. A filled bar only changes with its progress. */
    val moves: Boolean get() = fill == null || !fill.known
}

/** How far along something is: a download by [fraction], a timer by the clock. */
data class Fill(
    val fraction: Float, val from: Long = 0L, val until: Long = 0L,
    /** Grows outward from the middle of its bar instead of from one end. */
    val middle: Boolean = false
) {
    val timer: Boolean get() = until > 0L
    /** False while an app only says it is busy. */
    val known: Boolean get() = timer || fraction >= 0f

    fun at(now: Long): Float = if (timer) {
        if (until <= from) 1f else ((now - from).toFloat() / (until - from)).coerceIn(0f, 1f)
    } else fraction.coerceIn(0f, 1f)

    fun percent(now: Long = System.currentTimeMillis()): Int = (at(now) * 100f).toInt()

    companion object {
        /**
         * What a notification says about its progress, or null if it has none worth showing.
         * An app that is merely busy ("Checking for messages") only counts once it has shown real
         * progress ([before]). A countdown starts full of time: [before] keeps when it began.
         */
        fun read(progress: Int, max: Int, busy: Boolean, countsDownTo: Long, now: Long, before: Fill?): Fill? = when {
            countsDownTo > now + 1000L ->
                if (before != null && before.timer && kotlin.math.abs(before.until - countsDownTo) < 2500L) before
                else Fill(0f, now, countsDownTo)
            max > 0 && !busy -> Fill((progress.toFloat() / max).coerceIn(0f, 1f))
            busy && before != null && !before.timer -> Fill(-1f)
            else -> null
        }
    }
}

/** Works out which pieces of light a glow shows for what is waiting. */
object Marks {
    /** Most pieces one glow splits into; five means five or more. */
    const val MAX = 5

    // which pieces are kept first when there isn't room for all of them
    const val CALL = 0
    const val PERSON = 1
    const val PROGRESS = 2
    const val PLAIN = 3

    const val CALL_COLOR = 0xFFFF3B5C.toInt()
    const val CALL_ANIM = "Heartbeat"

    private class Waiting(val mark: Mark, val at: Long)

    fun own(g: Glow) = Mark(g.color, g.animation, tune = g.tune(g.animation))
    fun of(g: Glow, p: Person): Mark {
        val a = p.animation.ifEmpty { g.animation }
        return Mark(p.color, a, PERSON, g.tune(a))
    }
    /** A bar that fills; one that is only busy sweeps back and forth instead. */
    fun of(g: Glow, f: Fill) = Mark(g.color, if (f.known) "Steady" else "Scanner", PROGRESS, fill = f)
    val missedCall = Mark(CALL_COLOR, CALL_ANIM, CALL)

    /**
     * The pieces for [rows], oldest first along the edge.
     * With [count] on there is one per message; off, one per different look (the glow's own,
     * each chosen person, a missed call). Missed calls and chosen people are never the ones
     * left out when there are more than [MAX].
     */
    fun build(g: Glow, rows: List<NotifBuffer.Row>, count: Boolean, calls: Boolean): List<Mark> {
        val all = ArrayList<Waiting>()
        fun mark(vararg names: String?): Mark = People.find(g.people, *names)?.let { of(g, it) } ?: own(g)
        for (r in rows) {
            if (r.fill != null) { all.add(Waiting(of(g, r.fill), r.at)); continue }
            if (calls && r.missedCall) { all.add(Waiting(missedCall, r.at)); continue }
            if (r.thread.isEmpty()) { all.add(Waiting(mark(r.sender, r.title), r.at)); continue }
            // apps that list plain lines give them no time of their own
            for (m in r.thread) all.add(Waiting(mark(m.sender, r.title), if (m.at > 0L) m.at else r.at))
            if (r.earlier > 0) {
                val before = mark(r.title)
                val at = (r.thread.first().at.takeIf { it > 0L } ?: r.at) - 1
                repeat(minOf(r.earlier, MAX)) { all.add(Waiting(before, at)) }
            }
        }
        if (all.isEmpty()) return listOf(own(g))
        val shown = if (count) all else
            all.groupBy { it.mark }.values.map { same -> same.maxByOrNull { it.at }!! }
        // newest of the most important, then back into the order they came
        return shown.sortedWith(compareBy<Waiting> { it.mark.rank }.thenByDescending { it.at })
            .take(MAX).sortedBy { it.at }.map { it.mark }
    }

    /** At most [n] of [marks], keeping the important and then the newest, in the same order. */
    fun fit(marks: List<Mark>, n: Int): List<Mark> {
        if (marks.size <= n) return marks
        val keep = marks.indices.sortedWith(compareBy<Int> { marks[it].rank }.thenByDescending { it }).take(maxOf(1, n)).toSet()
        return marks.filterIndexed { i, _ -> i in keep }
    }

    /** How many of [want] pieces, each at least [least] long with [gap] between, go into [len]. */
    fun room(len: Float, want: Int, least: Float, gap: Float): Int =
        ((len + gap) / (least + gap)).toInt().coerceIn(1, maxOf(1, want))

    /** The glow with each of its people, for the phone on its edit screen. */
    fun preview(g: Glow): List<Mark> = listOf(own(g)) + g.people.take(MAX - 1).map { of(g, it) }
}

/** Draws a glow's pieces of light, moving or settled. Shared by the edge, the lock screen and previews. */
object GlowStrip {
    /** How bright a settled glow is, against 1 for a glow at its brightest. */
    private const val SETTLED = 0.55f

    /** What a view remembers between frames, so unchanged pieces reuse their shaders. */
    class Memory {
        internal val moving = Array(Marks.MAX) { GlowPainter.Slot() }
        internal val steady = Array(Marks.MAX) { GlowPainter.Slot() }
    }

    /**
     * @param calm 0 while the glow moves, 1 once it has settled, between the two while it changes over
     * @param still hold every piece steady (battery saver, reduced motion)
     * @param dim night dimming, 1 for none
     */
    fun draw(
        cv: Canvas, edge: Int, edgeLine: Float, start: Float, len: Float,
        thick: Float, bloom: Float, density: Float, marks: List<Mark>, t: Float, mem: Memory,
        boost: Float = 1f, age: Float = 99f, calm: Float = 0f, still: Boolean = false,
        dim: Float = 1f, pulse: Float = 0f, least: Float = 14f, space: Float = 3f,
        bend: Bend? = null, fade: Float = 0.28f, wall: Long = System.currentTimeMillis()
    ) {
        val gap = space * density
        val n = Marks.room(len, minOf(marks.size, Marks.MAX), least * density, gap)
        val shown = Marks.fit(marks, n)
        val piece = (len - gap * (shown.size - 1)) / shown.size
        for (i in shown.indices) {
            val m = shown[i]
            // a missed call keeps beating until it has been seen
            val fill = m.fill?.takeIf { it.known }?.at(wall) ?: -1f
            val k = if (m.call || still || fill >= 0f) 0f else calm
            val at = start + i * (piece + gap)
            val th = if (m.call) thick * CALL_THICKER else thick
            if (k < 1f) GlowPainter.draw(
                cv, edge, edgeLine, at, piece, th, bloom, m.color,
                if (still) "Steady" else m.animation, t * m.tune.speed / 100f,
                // a filling bar holds one brightness, so only its length says anything
                (if (fill >= 0f) 1.1f else boost) * dim * (1f - k) * m.tune.power / 100f, age = age,
                slot = mem.moving[i], pulse = pulse, bend = bend, fill = fill, middle = m.fill?.middle == true,
                fade = if (fill >= 0f) 0.05f else fade
            )
            // dimming a settled glow twice would make it vanish, so it stops at a visible floor
            if (k > 0f) GlowPainter.draw(
                cv, edge, edgeLine, at, piece, th, bloom, m.color, "Steady", t,
                maxOf(SETTLED * dim * m.tune.power / 100f, 0.4f) * k, slot = mem.steady[i],
                pulse = if (k < 1f) 0f else pulse, bend = bend, fade = fade
            )
        }
    }

    const val CALL_THICKER = 1.3f
}

/** The phone's own calling app. */
object Calls {
    fun phoneApp(c: android.content.Context): String? = runCatching {
        c.getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage
    }.getOrNull()?.takeIf { it.isNotBlank() }
}

/**
 * How long a glow has been moving. Only time with the screen on counts: a message that lands
 * while the phone lies dark still moves when it is picked up.
 */
class Calm {
    private class State(var since: Long, var done: Boolean = false)
    private val states = HashMap<String, State>()

    /** A new message (or the first): start moving from now. */
    fun fresh(id: String, now: Long) { states[id] = State(now) }
    fun known(id: String) = states.containsKey(id)
    fun forget(id: String) { states.remove(id) }

    /** The screen came back on: glows that hadn't settled yet get their full time again. */
    fun screenOn(now: Long) { for (s in states.values) if (!s.done) s.since = now }

    /** Every glow moves again (a setting changed). */
    fun restart(now: Long) { for (s in states.values) { s.since = now; s.done = false } }

    /** 0 moving … 1 settled, easing over [FADE_MS]. [limitMs] of 0 means never settle. */
    fun level(id: String, now: Long, limitMs: Long): Float {
        if (limitMs <= 0L) return 0f
        val s = states[id] ?: return 0f
        if (s.done) return 1f
        return ((now - s.since - limitMs).toFloat() / FADE_MS).coerceIn(0f, 1f)
    }

    fun settle(id: String) { states[id]?.done = true }
    fun settled(id: String, limitMs: Long) = limitMs > 0L && states[id]?.done == true

    companion object {
        const val FADE_MS = 1500f
        /** Choices for "Settle down after", in seconds; 0 is never. */
        val OPTIONS = listOf(0, 30, 60, 300)
        const val DEFAULT = 60
    }
}
