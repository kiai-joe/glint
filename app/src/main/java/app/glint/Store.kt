package app.glint

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * One glow on the edge. A glow belongs to a single app (id == package name)
 * or to a group of apps (id starts with "group:") that share one glow and one panel.
 */
data class Glow(
    val id: String,
    var label: String,
    val pkgs: MutableList<String>,
    var group: Boolean = false,
    var edge: Int = 1,
    var position: Float = 0.16f,
    var length: Float = 0.18f,
    var thickness: Int = 5,
    var bloom: Int = 22,
    var color: Int = GlowPalette.swatches[0],
    var animation: String = "Breathe",
    var enabled: Boolean = true,
    var priority: Boolean = false,
    /** Only glow for messages from starred contacts. */
    var starredOnly: Boolean = false,
    /** Drop messages that look like one-time codes or verification texts. */
    var skipOtp: Boolean = false,
    /** Messages containing any of these words never glow. */
    var muted: MutableList<String> = mutableListOf(),
    /** People with their own colour inside this glow. */
    var people: MutableList<Person> = mutableListOf(),
    /** Speed and intensity for animations that were changed from their usual selves. */
    var tuning: MutableMap<String, Tune> = mutableMapOf(),
    /** The days and hours this glow may light. */
    var schedule: Schedule = Schedule()
) {
    fun tune(anim: String): Tune = tuning[anim] ?: Tune.NORMAL

    fun edgeName(): String = tr(EDGES[edge.coerceIn(0, 3)].lowercase() + " edge")

    fun filter() = Rules.Filter(starredOnly, skipOtp, muted)

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("label", label).put("pkgs", JSONArray(pkgs)).put("group", group)
        .put("edge", edge).put("position", position.toDouble()).put("length", length.toDouble())
        .put("thickness", thickness).put("bloom", bloom).put("color", color)
        .put("animation", animation).put("enabled", enabled).put("priority", priority)
        .put("starred_only", starredOnly).put("skip_otp", skipOtp)
        .put("muted", JSONArray(muted))
        .put("people", JSONArray(people.map { it.toJson() }))
        .put("tuning", JSONObject().also { o ->
            for ((a, t) in tuning) if (t != Tune.NORMAL) o.put(a, JSONArray(listOf(t.speed, t.power)))
        })
        .put("schedule", schedule.toJson())
        // colours saved from here on are exactly what was picked, never a swatch from the first palette
        .put("palette", 2)

    companion object {
        val EDGES = listOf("Left", "Right", "Top", "Bottom")

        private fun bounded(v: Double, fallback: Float, lo: Float, hi: Float): Float {
            val f = v.toFloat()
            return if (f.isFinite()) f.coerceIn(lo, hi) else fallback
        }

        fun fromJson(o: JSONObject): Glow {
            val pk = mutableListOf<String>()
            val arr = o.optJSONArray("pkgs")
            if (arr != null) for (i in 0 until arr.length()) {
                val p = arr.optString(i, "")
                if (p.isNotBlank()) pk.add(p)
            }
            // legacy EdgeLite rows had a single "pkg"
            if (pk.isEmpty() && o.has("pkg")) {
                val p = o.optString("pkg", "")
                if (p.isNotBlank()) pk.add(p)
            }
            val fallback = pk.firstOrNull() ?: "App"
            val id = o.optString("id", fallback).takeIf { it.isNotBlank() } ?: fallback
            return Glow(
                id = id,
                label = o.optString("label", fallback).ifBlank { fallback },
                pkgs = pk,
                group = o.optBoolean("group", false),
                edge = o.optInt("edge", 1).coerceIn(0, 3),
                position = bounded(o.optDouble("position", 0.16), 0.16f, 0f, 1f),
                length = bounded(o.optDouble("length", 0.18), 0.18f, 0.05f, 0.90f),
                thickness = o.optInt("thickness", 5).coerceIn(2, 16),
                bloom = o.optInt("bloom", 22).coerceIn(0, 40),
                color = o.optInt("color", GlowPalette.swatches[0]).let {
                    if (o.optInt("palette", 1) >= 2) it or (0xFF shl 24) else GlowPalette.upgrade(it)
                },
                animation = o.optString("animation", "Breathe").let { if (it in Anims.ALL) it else "Breathe" },
                enabled = o.optBoolean("enabled", true),
                priority = o.optBoolean("priority", false),
                starredOnly = o.optBoolean("starred_only", false),
                skipOtp = o.optBoolean("skip_otp", false),
                muted = mutableListOf<String>().apply {
                    val m = o.optJSONArray("muted")
                    if (m != null) for (i in 0 until m.length()) {
                        val w = m.optString(i, "").trim()
                        if (w.isNotEmpty()) add(w)
                    }
                },
                people = Person.listFrom(o.optJSONArray("people")),
                tuning = mutableMapOf<String, Tune>().apply {
                    val t = o.optJSONObject("tuning")
                    if (t != null) for (a in Anims.ALL) {
                        val v = t.optJSONArray(a) ?: continue
                        put(a, Tune(v.optInt(0, 100).coerceIn(Tune.SPEED), v.optInt(1, 100).coerceIn(Tune.POWER)))
                    }
                },
                schedule = Schedule.fromJson(o.optJSONObject("schedule"))
            )
        }
    }
}

/** App-wide settings. Everything is free: there is no Pro gate anywhere. */
object Prefs {
    private lateinit var sp: SharedPreferences
    fun init(c: Context) {
        if (!::sp.isInitialized) sp = c.applicationContext.getSharedPreferences("glint", Context.MODE_PRIVATE)
    }

    private fun b(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun pb(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    private fun i(k: String, d: Int) = sp.getInt(k, d)
    private fun pi(k: String, v: Int) = sp.edit().putInt(k, v).apply()

    var tapToOpen: Boolean get() = b("tap_open", true); set(v) = pb("tap_open", v)
    var swipeToOpen: Boolean get() = b("swipe_open", true); set(v) = pb("swipe_open", v)
    var openOnArrival: Boolean get() = b("open_arrival", false); set(v) = pb("open_arrival", v)
    var clearAfterReading: Boolean get() = b("clear_read", false); set(v) = pb("clear_read", v)
    var language: String get() = sp.getString("language", L.SYSTEM) ?: L.SYSTEM; set(v) = sp.edit().putString("language", v).apply()
    var batterySaver: Boolean get() = b("battery_saver", true); set(v) = pb("battery_saver", v)
    var followRotation: Boolean get() = b("follow_rotation", true); set(v) = pb("follow_rotation", v)
    var clearShadeOnReply: Boolean get() = b("clear_shade_reply", true); set(v) = pb("clear_shade_reply", v)
    var lockGlow: Boolean get() = b("lock_glow", true); set(v) = pb("lock_glow", v)
    var wake: Boolean get() = b("wake", false); set(v) = pb("wake", v)
    var wakeBrightness: Int get() = i("wake_bri", 10); set(v) = pi("wake_bri", v)
    var stayOnSec: Int get() = i("stay_on", 15); set(v) = pi("stay_on", v)
    var showClock: Boolean get() = b("clock", true); set(v) = pb("clock", v)
    var onboarded: Boolean get() = b("onboarded", false); set(v) = pb("onboarded", v)
    var seenWalkthrough: Boolean get() = b("seen_walkthrough", false); set(v) = pb("seen_walkthrough", v)

    var quietApps: Set<String>
        get() = sp.getStringSet("quiet_apps", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("quiet_apps", HashSet(v)).apply()

    var quietHours: Boolean get() = b("quiet_hours", false); set(v) = pb("quiet_hours", v)
    var quietStart: Int get() = i("quiet_start", Rules.DEFAULT_START); set(v) = pi("quiet_start", v)
    var quietEnd: Int get() = i("quiet_end", Rules.DEFAULT_END); set(v) = pi("quiet_end", v)
    var wakeOnlyPriority: Boolean get() = b("priority_only", false); set(v) = pb("priority_only", v)
    /** Double-tapping a glow dismisses it without opening (single taps open slightly later). */
    var doubleTap: Boolean get() = b("double_tap", true); set(v) = pb("double_tap", v)
    /** Glows draw at half strength while quiet hours hold the screen. */
    var nightDim: Boolean get() = b("night_dim", true); set(v) = pb("night_dim", v)
    /** Seconds a glow moves before it holds a soft, still line; 0 keeps it moving. */
    var settleAfter: Int
        get() = i("settle_after", Calm.DEFAULT).takeIf { it in Calm.OPTIONS } ?: Calm.DEFAULT
        set(v) = pi("settle_after", v)
    /** One piece of light for each message waiting. */
    var showCount: Boolean get() = b("show_count", true); set(v) = pb("show_count", v)
    /** Missed calls are always red with a heartbeat. */
    var markCalls: Boolean get() = b("mark_calls", true); set(v) = pb("mark_calls", v)
    /** Fill a glow for downloads, deliveries and timers. */
    var showProgress: Boolean get() = b("show_progress", true); set(v) = pb("show_progress", v)
    /** Light the whole edge while the phone rings. */
    var ringGlow: Boolean get() = b("ring_glow", true); set(v) = pb("ring_glow", v)
    /** Show the battery level for a moment when the phone is plugged in. */
    var chargeGlow: Boolean get() = b("charge_glow", true); set(v) = pb("charge_glow", v)
    /** Warn once when the battery falls to 15%. */
    var lowGlow: Boolean get() = b("low_glow", true); set(v) = pb("low_glow", v)
    /** Say so once when charging is finished. */
    var fullGlow: Boolean get() = b("full_glow", true); set(v) = pb("full_glow", v)
    /** Quiet hours for each day ([QuietWeek]), or empty when every day is the same. */
    var quietWeek: String get() = sp.getString("quiet_week", "") ?: ""; set(v) { sp.edit().putString("quiet_week", v).apply() }
    /** When "until morning" ends, in minutes after midnight. */
    var morning: Int get() = i("morning", Rules.MORNING_HOUR * 60).coerceIn(0, 1439); set(v) = pi("morning", v)
    var morningWeekend: Int get() = i("morning_weekend", Rules.MORNING_HOUR * 60).coerceIn(0, 1439); set(v) = pi("morning_weekend", v)
    /** Saved modes ([Modes]). Which one is on stays on this phone. */
    var modes: String get() = sp.getString("modes", "") ?: ""; set(v) { sp.edit().putString("modes", v).apply() }
    /** Minutes until an unread glow pulses once more; 0 never. */
    var remindAfter: Int
        get() = i("remind_after", 0).takeIf { it in REMIND_OPTIONS } ?: 0
        set(v) = pi("remind_after", v)
    val REMIND_OPTIONS = listOf(0, 10, 30)
    /** Bend glows around the screen's rounded corners. */
    var curveOn: Boolean get() = b("curve_on", true); set(v) = pb("curve_on", v)
    /** Corner size in dp; 0 uses what the phone reports. */
    var curveSize: Int get() = i("curve_size", 0).coerceIn(0, CURVE_MAX); set(v) = pi("curve_size", v)
    const val CURVE_MAX = 80
    /** Softer glows in the dark, stronger in sunlight. */
    var adaptLight: Boolean get() = b("adapt_light", true); set(v) = pb("adapt_light", v)
    /** Keep an on-device log of what arrived. Off until the user turns it on. */
    var historyOn: Boolean get() = b("history_on", false); set(v) = pb("history_on", v)
    // display & accessibility
    /** Appearance: [Theme.SYSTEM], [Theme.LIGHT] or [Theme.DARK]. */
    var theme: String
        get() = sp.getString("theme", Theme.SYSTEM)?.takeIf { it in setOf(Theme.SYSTEM, Theme.LIGHT, Theme.DARK) } ?: Theme.SYSTEM
        set(v) = sp.edit().putString("theme", v).apply()
    var reduceMotion: Boolean get() = b("reduce_motion", false); set(v) = pb("reduce_motion", v)
    var highContrast: Boolean get() = b("high_contrast", false); set(v) = pb("high_contrast", v)
    var wideTouch: Boolean get() = b("wide_touch", false); set(v) = pb("wide_touch", v)
    var announce: Boolean get() = b("announce", true); set(v) = pb("announce", v)
    /** 0 off, 1 light (the usual strengths), 2 strong. */
    var hapticLevel: Int get() = i("haptic_level", 1).coerceIn(0, 2); set(v) = pi("haptic_level", v)
    /** Paused from the Quick Settings tile: nothing lights, wakes or opens until resumed. */
    var paused: Boolean get() = b("paused", false); set(v) = pb("paused", v)

    /** Canned responses shown above the reply box, one per line. */
    var replyTemplates: List<String>
        get() = sp.getString("reply_templates", null)
            ?.split('\n')?.let(ReplyTemplates::clean)
            ?.takeIf { it.isNotEmpty() } ?: DEFAULT_TEMPLATES
        set(v) = sp.edit().putString("reply_templates", ReplyTemplates.clean(v).joinToString("\n")).apply()

    val DEFAULT_TEMPLATES = listOf("On my way", "Later", "👍")

    /**
     * Every persistent user setting that belongs in a backup. Internal/transient keys (glows,
     * onboarding, migration flags, retry attempt, timed-pause end) are deliberately left out.
     * BackupTest checks this list against Backup's schema so a new setting cannot be missed.
     */
    internal val BACKUP_KEYS = setOf(
        "tap_open", "swipe_open", "open_arrival", "clear_read",
        "language", "battery_saver", "follow_rotation", "clear_shade_reply",
        "lock_glow", "wake", "wake_bri", "stay_on", "clock", "seen_walkthrough",
        "quiet_apps", "quiet_hours", "quiet_start", "quiet_end",
        "priority_only", "double_tap", "night_dim", "history_on",
        "reduce_motion", "high_contrast", "wide_touch", "announce", "haptic_level",
        "paused", "reply_templates", "theme",
        "settle_after", "show_count", "mark_calls",
        "show_progress", "ring_glow", "charge_glow", "remind_after",
        "curve_on", "curve_size", "adapt_light",
        "low_glow", "full_glow", "quiet_week", "morning", "morning_weekend", "modes"
    )

    internal fun raw(): SharedPreferences = sp
}

object Store {
    private val glows = LinkedHashMap<String, Glow>()
    private var loaded = false
    private val listeners = mutableListOf<() -> Unit>()

    fun init(c: Context) {
        Prefs.init(c)
        Apps.init(c)
        if (loaded) return
        loaded = true
        runCatching { migrateFromEdgeLite(c) }
        val arr = runCatching { JSONArray(Prefs.raw().getString("glows", "[]") ?: "[]") }.getOrNull() ?: JSONArray()
        for (i in 0 until arr.length()) {
            val g = runCatching { Glow.fromJson(arr.getJSONObject(i)) }.getOrNull() ?: continue
            if (g.id.isNotBlank() && g.pkgs.isNotEmpty()) glows[g.id] = g
        }
    }

    private fun migrateFromEdgeLite(c: Context) {
        if (Prefs.raw().contains("glows")) return
        val old = c.getSharedPreferences("edgelite", Context.MODE_PRIVATE).getString("apps", null) ?: return
        Prefs.raw().edit().putString("glows", old).apply()
    }

    private val main = Handler(Looper.getMainLooper())
    private var persistPending = false
    private val persistTask = Runnable {
        persistPending = false
        commitPersist()
    }

    /** Debounced persist: rapid edits (sliders, toggles) coalesce into one write. */
    private fun persist() {
        if (persistPending) return
        persistPending = true
        main.postDelayed(persistTask, 200L)
    }

    private fun commitPersist() {
        val arr = JSONArray()
        for (g in glows.values) arr.put(g.toJson())
        Prefs.raw().edit().putString("glows", arr.toString()).apply()
        listeners.toList().forEach { it() }
    }

    /** Immediate persist: used by restore/replaceAll where the UI must reflect the change now. */
    fun persistNow() {
        main.removeCallbacks(persistTask)
        persistPending = false
        commitPersist()
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun all(): List<Glow> = glows.values.toList()
    fun get(id: String?): Glow? = if (id == null) null else glows[id]
    fun forPkg(pkg: String): Glow? = glows.values.firstOrNull { pkg in it.pkgs }

    fun save(g: Glow) {
        glows[g.id] = g
        persist()
    }

    /** Swaps the whole setup (used by restore). */
    fun replaceAll(list: List<Glow>) {
        glows.clear()
        for (g in list) glows[g.id] = g
        persist()
    }

    /** Puts the glows in the order of [ids]; any it doesn't name keep their order after the rest. */
    fun reorder(ids: List<String>) {
        val now = LinkedHashMap(glows)
        glows.clear()
        for (id in ids) now.remove(id)?.let { glows[id] = it }
        glows.putAll(now)
        persistNow()
    }

    fun remove(id: String) {
        glows.remove(id)
        persist()
    }

    /** Default spot and colour for a newly added glow: the emptiest place down the right side, then the left. */
    private fun place(g: Glow) {
        val n = glows.size
        val (edge, position) = freeSpot(glows.values.map { it.edge to it.position })
        g.edge = edge
        g.position = position
        // a single-app glow starts in its app's own colour; groups and misses take the palette rotation
        val rotation = GlowPalette.swatches[n % GlowPalette.swatches.size]
        g.color = if (!g.group)
            (g.pkgs.firstOrNull()?.let { Apps.iconColor(it) } ?: rotation)
        else rotation
    }

    fun newApp(pkg: String): Glow {
        glows[pkg]?.let { return it }
        // an app can only belong to one glow
        detach(listOf(pkg))
        val g = Glow(id = pkg, label = Apps.label(pkg), pkgs = mutableListOf(pkg))
        place(g)
        save(g)
        return g
    }

    /** Creates or updates a group. Member apps leave whatever glow they had before. */
    fun saveGroup(existingId: String?, name: String, pkgs: List<String>): Glow {
        val fresh = existingId == null || get(existingId) == null
        val g = get(existingId) ?: Glow(
            id = "group:" + UUID.randomUUID().toString().take(8),
            label = name, pkgs = mutableListOf(), group = true
        ).also { place(it) }
        detach(pkgs, keep = g.id)
        g.label = name
        g.pkgs.clear(); g.pkgs.addAll(pkgs.distinct())
        if (fresh) {
            // a brand-new group takes the first member app's own colour, like single-app glows
            g.color = g.pkgs.firstOrNull()?.let { Apps.iconColor(it) } ?: g.color
        }
        save(g)
        return g
    }

    private fun detach(pkgs: List<String>, keep: String? = null) {
        for (g in glows.values.toList()) {
            if (g.id == keep) continue
            if (g.pkgs.any { it in pkgs }) {
                g.pkgs.removeAll { it in pkgs }
                if (g.pkgs.isEmpty()) glows.remove(g.id)
            }
        }
    }
}

/** Installed launcher apps: labels and icons, cached. */
@SuppressLint("StaticFieldLeak")
object Apps {
    data class Info(val pkg: String, val label: String)

    private lateinit var ctx: Context
    private val labels = HashMap<String, String>()
    /** The most recently used icons; older ones are loaded again when needed. */
    private val icons = object : LinkedHashMap<String, Drawable?>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Drawable?>) = size > 64
    }
    /** Cache of dominant icon colour per package, so the pixel scan runs once per app. */
    private val iconColors = HashMap<String, Int>()

    fun init(c: Context) {
        if (!::ctx.isInitialized) ctx = c.applicationContext
    }

    /** Lets go of cached icons (Android is short of memory). Labels are small and stay. */
    @Synchronized
    fun trim() = icons.clear()

    @Synchronized
    fun label(pkg: String): String = labels.getOrPut(pkg) {
        runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }

    /**
     * The app's icon as a fresh copy for one view. A Drawable keeps its own size and owner, so one
     * shared instance drawn in several places ends up clipped or the wrong size in some of them.
     */
    @Synchronized
    fun icon(pkg: String): Drawable? {
        val cached = icons.getOrPut(pkg) {
            runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()
        } ?: return null
        return cached.constantState?.newDrawable(ctx.resources)?.mutate() ?: cached
    }

    /** Heavy: call off the main thread. */
    fun launchable(): List<Info> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != ctx.packageName }
            .map { Info(it, label(it)) }
            .sortedBy { it.label.lowercase() }
    }

    fun installed(pkg: String): Boolean =
        runCatching { ctx.packageManager.getApplicationInfo(pkg, 0); true }.getOrDefault(false)

    /**
     * The dominant colour of [pkg]'s launcher icon, bright enough to glow — used as the
     * default glow colour so each new glow already looks like its app. Null when the icon is
     * flat grey, missing, or unreadable; callers then fall back to the palette rotation.
     */
    @Synchronized
    fun iconColor(pkg: String): Int? {
        if (!::ctx.isInitialized) return null
        val cached = iconColors[pkg]
        if (cached != null) return cached
        val d = icon(pkg) ?: return null
        return runCatching {
            val s = 24
            val bmp = android.graphics.Bitmap.createBitmap(s, s, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            d.setBounds(0, 0, s, s)
            d.draw(canvas)
            val votes = IntArray(GlowPalette.swatches.size)
            // sums per swatch, so the winner can be the icon's own shade rather than the nearest preset
            val sums = Array(votes.size) { IntArray(3) }
            val hsv = FloatArray(3)
            for (y in 0 until s) for (x in 0 until s) {
                val px = bmp.getPixel(x, y)
                if (android.graphics.Color.alpha(px) < 200) continue
                android.graphics.Color.colorToHSV(px, hsv)
                // only saturated, visible pixels vote: greys, whites and blacks keep the palette default
                if (hsv[1] < 0.25f || hsv[2] < 0.2f) continue
                val at = GlowPalette.closestIndex(hsv[0], hsv[1], hsv[2])
                votes[at]++
                sums[at][0] += android.graphics.Color.red(px)
                sums[at][1] += android.graphics.Color.green(px)
                sums[at][2] += android.graphics.Color.blue(px)
            }
            val result = votes.indices.maxByOrNull { votes[it] }
                ?.takeIf { votes[it] > 0 }
                ?.let {
                    android.graphics.Color.RGBToHSV(sums[it][0] / votes[it], sums[it][1] / votes[it], sums[it][2] / votes[it], hsv)
                    // light on a screen edge: a dull or dark shade would hardly show
                    hsv[1] = maxOf(hsv[1], 0.45f); hsv[2] = maxOf(hsv[2], 0.78f)
                    android.graphics.Color.HSVToColor(hsv)
                }
            bmp.recycle()
            result
        }.getOrNull()?.let {
            iconColors[pkg] = it
            it
        }
    }
}
