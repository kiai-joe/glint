package app.glint

import org.json.JSONObject

/** Why a message that has a glow stayed dark. */
enum class Why {
    /** Its glow is switched off. */ OFF,
    WORD, CODE, NOT_STARRED, MUTED_CHAT,
    // these only wait: the glow lights when the reason ends
    SNOOZED, HOURS, /** Left out of the mode that is on. */ MODE, PAUSED, QUIET_APP, NO_PERMISSION;

    val waits: Boolean get() = this >= SNOOZED
}

/**
 * What didn't glow since Glint started, so "why did I miss that?" has an answer. Held in memory
 * only, with the sender's name but never what was written.
 */
object Misses {
    data class Entry(val key: String, val at: Long, val pkg: String, val glowId: String, val who: String,
                     val why: Why, /** The muted word, when that was the reason. */ val word: String = "")

    const val MAX = 60
    private val list = ArrayList<Entry>()

    /** Apps with no glow that sent something today: how many times. */
    private val others = LinkedHashMap<String, Int>()
    private var day = 0L

    @Synchronized fun add(e: Entry) {
        // an app repeating itself is one entry, moved up to when it last happened
        list.removeAll { it.key == e.key }
        list.add(e)
        list.sortByDescending { it.at }
        while (list.size > MAX) list.removeAt(list.size - 1)
    }

    /** This notification glows after all. */
    @Synchronized fun glowed(key: String) { list.removeAll { it.key == key } }

    /** A glow that was waiting has lit: what it held back has been shown. */
    @Synchronized fun lit(glowId: String) { list.removeAll { it.glowId == glowId && it.why.waits } }

    @Synchronized fun forget(glowId: String) { list.removeAll { it.glowId == glowId } }
    @Synchronized fun all(): List<Entry> = list.toList()

    @Synchronized fun sent(pkg: String, now: Long = System.currentTimeMillis()) {
        val today = dayOf(now)
        if (today != day) { others.clear(); day = today }
        others[pkg] = (others[pkg] ?: 0) + 1
    }

    /** Apps without a glow that sent something today, busiest first. */
    @Synchronized fun without(now: Long = System.currentTimeMillis()): List<Pair<String, Int>> =
        if (dayOf(now) != day) emptyList() else others.toList().sortedByDescending { it.second }

    private fun dayOf(at: Long): Long {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = at }
        return c.get(java.util.Calendar.YEAR) * 1000L + c.get(java.util.Calendar.DAY_OF_YEAR)
    }
}

/** Chats put on mute from the panel. Each ends by itself; the app's own mute is left alone. */
object ChatMutes {
    data class Mute(val glowId: String, val name: String, val until: Long)
    private const val KEY = "muted_chats"
    private var mutes: MutableList<Mute>? = null

    /** The mute covering [name] in [glowId] at [now], if there is one. */
    fun find(all: List<Mute>, glowId: String, name: String, now: Long): Mute? =
        all.firstOrNull { it.glowId == glowId && it.until > now && People.same(it.name, name) }

    @Synchronized private fun load(): MutableList<Mute> = mutes ?: ArrayList<Mute>().also { out ->
        mutes = out
        runCatching {
            val a = org.json.JSONArray(Prefs.raw().getString(KEY, "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Mute(o.getString("glow"), o.getString("name"), o.getLong("until")))
            }
        }
    }

    @Synchronized private fun save() {
        val now = System.currentTimeMillis()
        load().removeAll { it.until <= now }
        val a = org.json.JSONArray()
        for (m in load()) a.put(JSONObject().put("glow", m.glowId).put("name", m.name).put("until", m.until))
        Prefs.raw().edit().putString(KEY, a.toString()).apply()
    }

    @Synchronized fun mute(glowId: String, name: String, until: Long) {
        load().removeAll { it.glowId == glowId && People.same(it.name, name) }
        load().add(Mute(glowId, name.trim(), until)); save()
    }
    @Synchronized fun end(glowId: String, name: String) {
        load().removeAll { it.glowId == glowId && People.same(it.name, name) }; save()
    }
    /** When the mute on [name] ends, or 0 if it isn't muted. */
    @Synchronized fun until(glowId: String, name: String): Long =
        find(load(), glowId, name, System.currentTimeMillis())?.until ?: 0L
    @Synchronized fun of(glowId: String): List<Mute> =
        System.currentTimeMillis().let { now -> load().filter { it.glowId == glowId && it.until > now } }
}
