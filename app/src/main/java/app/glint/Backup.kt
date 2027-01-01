package app.glint

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Saves every glow and setting to a small JSON file the user picks, and reads one back.
 * Nothing is uploaded anywhere: the file goes wherever the user chooses (Downloads, Drive app, SD card…).
 *
 * File work runs on a background thread; building the snapshot and applying a restore stay on the
 * main thread, where the rest of Glint reads its settings and glows.
 */
object Backup {
    private const val FORMAT = "glint-backup"
    private const val MAX_BYTES = 2_000_000
    private const val LAST_PREFIX = "last_"

    /** Every setting a backup may carry, with the kind Glint reads it as. Others are ignored. */
    internal val KINDS: Map<String, String> = mapOf(
        "tap_open" to "b", "swipe_open" to "b", "open_arrival" to "b", "clear_read" to "b",
        "battery_saver" to "b", "follow_rotation" to "b", "clear_shade_reply" to "b", "lock_glow" to "b",
        "wake" to "b", "clock" to "b", "seen_walkthrough" to "b",
        "quiet_hours" to "b", "priority_only" to "b", "paused" to "b",
        "double_tap" to "b", "night_dim" to "b", "history_on" to "b",
        "reduce_motion" to "b", "high_contrast" to "b", "wide_touch" to "b", "announce" to "b",
        "wake_bri" to "i", "stay_on" to "i", "quiet_start" to "i", "quiet_end" to "i",
        "haptic_level" to "i",
        "settle_after" to "i", "show_count" to "b", "mark_calls" to "b",
        "show_progress" to "b", "ring_glow" to "b", "charge_glow" to "b", "remind_after" to "i",
        "curve_on" to "b", "curve_size" to "i", "adapt_light" to "b",
        "low_glow" to "b", "full_glow" to "b", "quiet_week" to "s", "morning" to "i", "morning_weekend" to "i", "modes" to "s",
        "language" to "s", "reply_templates" to "s", "theme" to "s",
        "quiet_apps" to "set",
        // corners
        "corners" to "s", "corners_on" to "b", "corners_paused" to "b", "corner_hints" to "b", "hint_color" to "i",
        "hint_alpha" to "i", "extra_dim" to "b", "corner_landscape" to "b", "corner_haptic" to "b",
        "corner_off_apps" to "set", "corners_intro" to "b", "tab" to "i",
        "corner_rest_calls" to "b", "corner_rest_keyboard" to "b", "corner_rest_fullscreen" to "b",
        "corner_resume_charge" to "b", "corner_resume_after_call" to "b", "corner_resume_apps" to "set",
        "corner_timeout_stops" to "s", "corner_timer_stops" to "s", "corner_volume_stops" to "s",
        "corner_profiles" to "s", "corner_app_pairs" to "s"
    )

    /** Corners remember the last brightness/volume level per action under `last_<act.id>`. */
    internal fun kindOf(key: String): String? {
        KINDS[key]?.let { return it }
        if (key.startsWith(LAST_PREFIX)) {
            val id = key.removePrefix(LAST_PREFIX)
            if (Corners.Act.values().any { it.id == id }) return "i"
        }
        return null
    }

    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    data class Result(val glows: Int, val missingApps: Int)

    /** A file that passed every check, ready to apply. */
    class Parsed internal constructor(
        internal val glows: List<Glow>,
        internal val settings: Map<String, Any>,
        val created: String? = null,
        val appVersion: String? = null
    )

    fun fileName(): String = "glint-backup-" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".json"

    /** Parses the timestamp written by [snapshot]; null if missing or unreadable. */
    internal fun savedAt(created: String?): Date? = created?.let {
        runCatching { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).parse(it) }.getOrNull()
    }

    /**
     * Pure snapshot builder, so backup/restore round-trips can be tested without Android.
     * Only keys in the backup schema are written; internal keys never leave the phone.
     */
    internal fun snapshot(glows: List<Glow>, prefs: Map<String, *>, appVersion: String?,
                          created: String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date())): String {
        val settings = JSONObject()
        for ((k, v) in prefs) {
            if (kindOf(k) == null || v == null) continue
            // a pause that ends by itself is over by the time a backup comes back: never restore it as one without an end
            val ends = when (k) { "paused" -> "paused_until"; "corners_paused" -> "corner_paused_until"; else -> null }
            if (v == true && ends != null && (prefs[ends] as? Long ?: 0L) != 0L) { settings.put(k, false); continue }
            when (v) {
                is Boolean, is Int, is String -> settings.put(k, v)
                is Long -> settings.put(k, v)
                is Float -> settings.put(k, v.toDouble())
                is Set<*> -> settings.put(k, JSONArray(v.map { it.toString() }))
            }
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("app", appVersion ?: "")
            .put("created", created)
            .put("glows", JSONArray(glows.map { it.toJson() }))
            .put("settings", settings)
            .toString(2)
    }

    /** Main thread: a snapshot of the current setup. */
    fun toJson(c: Context): String {
        val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull()
        return snapshot(Store.all(), Prefs.raw().all, version)
    }

    /** Saves to [uri] in the background; [done] runs on the main thread with true when it worked. */
    fun write(a: Activity, uri: Uri, done: (Boolean) -> Unit) {
        val json = toJson(a)
        val app = a.applicationContext
        io.execute {
            val ok = runCatching {
                app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                true
            }.getOrDefault(false)
            main.post { done(ok) }
        }
    }

    /** Reads and checks [uri] in the background; [done] gets null when it isn't a usable Glint backup. */
    fun read(a: Activity, uri: Uri, done: (Parsed?) -> Unit) {
        val app = a.applicationContext
        io.execute {
            val parsed = runCatching {
                val text = app.contentResolver.openInputStream(uri)?.use { readLimited(it) }
                    ?: return@runCatching null
                parse(text)
            }.getOrNull()
            main.post { done(parsed) }
        }
    }

    private fun readLimited(input: java.io.InputStream): String? {
        val out = ByteArrayOutputStream(8192)
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > MAX_BYTES) return null
            out.write(buffer, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * Strict check: the right tag, a "glows" list where every entry is a valid glow, and settings of
     * the kinds Glint writes. Anything else is refused, so a broken file can never wipe the setup.
     */
    fun parse(text: String): Parsed? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (o.optString("format") != FORMAT) return null
        val arr = o.opt("glows") as? JSONArray ?: return null
        if (o.has("version") && o.optInt("version", 0) > 1) return null
        val glows = ArrayList<Glow>()
        val ids = HashSet<String>()
        val packages = HashSet<String>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i) as? JSONObject ?: return null
            if (!item.has("id") || !item.has("pkgs")) return null
            val rawPkgs = item.optJSONArray("pkgs") ?: return null
            if (rawPkgs.length() == 0) return null
            val local = HashSet<String>()
            for (j in 0 until rawPkgs.length()) {
                val p = rawPkgs.opt(j) as? String ?: return null
                if (p.isBlank() || !local.add(p)) return null
            }
            val edge = item.optInt("edge", 1)
            val position = item.optDouble("position", 0.16)
            val length = item.optDouble("length", 0.18)
            val thickness = item.optInt("thickness", 5)
            val bloom = item.optInt("bloom", 22)
            if (edge !in 0..3 || !position.isFinite() || position !in 0.0..1.0 ||
                !length.isFinite() || length !in 0.05..0.90 || thickness !in 2..16 || bloom !in 0..40) return null
            if (item.optString("animation", "Breathe") !in Anims.ALL) return null
            if (item.has("people")) {
                val people = item.opt("people") as? JSONArray ?: return null
                if (people.length() > Person.MAX) return null
                for (j in 0 until people.length()) {
                    val p = people.opt(j) as? JSONObject ?: return null
                    if ((p.opt("name") as? String).isNullOrBlank() || p.opt("color") !is Number) return null
                    if (p.optString("anim", "").let { it.isNotEmpty() && it !in Anims.ALL }) return null
                }
            }
            if (item.has("tuning")) {
                val tuning = item.opt("tuning") as? JSONObject ?: return null
                for (a in tuning.keys()) {
                    val v = tuning.opt(a) as? JSONArray ?: return null
                    if (a !in Anims.ALL || v.length() != 2 || v.opt(0) !is Int || v.opt(1) !is Int) return null
                    if (v.getInt(0) !in Tune.SPEED || v.getInt(1) !in Tune.POWER) return null
                }
            }
            if (item.has("schedule") && (item.opt("schedule") as? JSONObject)?.let { Schedule.valid(it) } != true) return null
            val g = runCatching { Glow.fromJson(item) }.getOrNull() ?: return null
            if (g.id.isBlank() || g.label.isBlank() || !ids.add(g.id)) return null
            if (g.pkgs.size != rawPkgs.length()) return null
            if (g.group) {
                if (!g.id.startsWith("group:") || g.id.length <= "group:".length) return null
            } else if (g.pkgs.size != 1 || g.id != g.pkgs[0]) return null
            for (p in g.pkgs) if (!packages.add(p)) return null
            glows.add(g)
        }
        val settings = LinkedHashMap<String, Any>()
        when (val s = o.opt("settings")) {
            null -> {}
            is JSONObject -> for (k in s.keys()) {
                val kind = kindOf(k) ?: continue
                val v = s.get(k)
                // a setting of the wrong kind would crash Glint later: refuse the whole file
                settings[k] = when (kind) {
                    "b" -> v as? Boolean ?: return null
                    "i" -> {
                        val i = when (v) {
                            is Int -> v
                            is Long -> if (v in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) v.toInt() else return null
                            else -> return null
                        }
                        if (k == "wake_bri" && i !in 1..100) return null
                        if (k == "stay_on" && i !in 3..120) return null
                        if ((k == "quiet_start" || k == "quiet_end") && i !in 0..1439) return null
                        if (k == "hint_color" && i !in 0..3) return null
                        if (k == "hint_alpha" && i !in 10..100) return null
                        if (k == "tab" && i !in 0..2) return null
                        if (k == "haptic_level" && i !in 0..2) return null
                        if (k == "settle_after" && i !in Calm.OPTIONS) return null
                        if (k == "remind_after" && i !in Prefs.REMIND_OPTIONS) return null
                        if (k == "curve_size" && i !in 0..Prefs.CURVE_MAX) return null
                        if ((k == "morning" || k == "morning_weekend") && i !in 0..1439) return null
                        if (k.startsWith(LAST_PREFIX) && i !in -1..100) return null
                        i
                    }
                    "s" -> {
                        val textValue = v as? String ?: return null
                        if (k == "language" && textValue !in setOf(L.SYSTEM, L.EN, L.SW)) return null
                        if (k == "theme" && textValue !in setOf(Theme.SYSTEM, Theme.LIGHT, Theme.DARK)) return null
                        if (k == "reply_templates" && textValue.lines().count { it.isNotBlank() } > 5) return null
                        if (k == "quiet_week" && textValue.isNotEmpty() && QuietWeek.parse(textValue) == null) return null
                        if (k == "modes" && Modes.parse(textValue) == null) return null
                        if (k == "corners" && Corners.parse(textValue) == null) return null
                        if (k == "corner_timeout_stops" && !Corners.validStops(textValue, Corners.TIMEOUT_OPTIONS)) return null
                        if (k == "corner_timer_stops" && !Corners.validStops(textValue, Corners.TIMER_OPTIONS)) return null
                        if (k == "corner_volume_stops" && !Corners.validStops(textValue, Corners.VOLUME_OPTIONS)) return null
                        if (k == "corner_profiles" && Corners.parseProfiles(textValue) == null) return null
                        if (k == "corner_app_pairs" && Corners.parsePairs(textValue) == null) return null
                        textValue
                    }
                    else -> {
                        val a = v as? JSONArray ?: return null
                        val set = (0 until a.length()).map { a.opt(it) as? String ?: return null }.toSet()
                        if (set.any { it.isBlank() }) return null
                        set
                    }
                }
            }
            else -> return null
        }
        val created = (o.opt("created") as? String)?.takeIf { it.isNotBlank() }
        val appVersion = (o.opt("app") as? String)?.takeIf { it.isNotBlank() }
        return Parsed(glows, settings, created, appVersion)
    }

    /** Main thread: replaces the current setup with a checked backup. */
    fun apply(p: Parsed): Result {
        val wasPaused = Prefs.paused
        val e = Prefs.raw().edit()
        for ((k, v) in p.settings) {
            @Suppress("UNCHECKED_CAST")
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is String -> e.putString(k, v)
                is Set<*> -> e.putStringSet(k, v as Set<String>)
            }
        }
        // Timed pauses are transient and never travel in a backup; don't let an old timer
        // immediately undo a restored paused/resumed state.
        e.putLong("paused_until", 0L)
        e.putLong("corner_paused_until", 0L)
        e.apply()
        Store.replaceAll(p.glows)
        Corners.reload()
        GlowController.checkPause()
        // Restored "paused" hides anything currently lit; resuming is handled by the caller's rescan.
        if (Prefs.paused && wasPaused != Prefs.paused) GlowController.setPaused(true)
        return Result(p.glows.size, p.glows.flatMap { it.pkgs }.distinct().count { !Apps.installed(it) })
    }
}
