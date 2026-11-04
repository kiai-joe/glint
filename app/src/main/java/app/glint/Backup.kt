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
    private val SKIP = setOf("glows", "onboarded")

    /** Every setting a backup may carry, with the kind Glint reads it as. Others are ignored. */
    private val KINDS: Map<String, String> = mapOf(
        "tap_open" to "b", "swipe_open" to "b", "open_arrival" to "b", "clear_read" to "b",
        "battery_saver" to "b", "follow_rotation" to "b", "clear_shade_reply" to "b", "lock_glow" to "b",
        "wake" to "b", "clock" to "b", "seen_walkthrough" to "b",
        "wake_bri" to "i", "stay_on" to "i",
        "language" to "s",
        "quiet_apps" to "set"
    )
    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    data class Result(val glows: Int, val missingApps: Int)

    /** A file that passed every check, ready to apply. */
    class Parsed internal constructor(internal val glows: List<Glow>, internal val settings: Map<String, Any>)

    fun fileName(): String = "glint-backup-" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".json"

    /** Main thread: a snapshot of the current setup. */
    fun toJson(c: Context): String {
        val settings = JSONObject()
        for ((k, v) in Prefs.raw().all) {
            if (k in SKIP) continue
            when (v) {
                is Boolean, is Int, is String -> settings.put(k, v)
                is Long -> settings.put(k, v)
                is Float -> settings.put(k, v.toDouble())
                is Set<*> -> settings.put(k, JSONArray(v.map { it.toString() }))
            }
        }
        val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull()
        return JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("app", version ?: "")
            .put("created", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            .put("glows", JSONArray(Store.all().map { it.toJson() }))
            .put("settings", settings)
            .toString(2)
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
        if (arr.length() == 0) return null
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
                val kind = KINDS[k] ?: continue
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
                        i
                    }
                    "s" -> {
                        val textValue = v as? String ?: return null
                        if (k == "language" && textValue !in setOf(L.SYSTEM, L.EN, L.SW)) return null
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
        return Parsed(glows, settings)
    }

    /** Main thread: replaces the current setup with a checked backup. */
    fun apply(p: Parsed): Result {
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
        e.apply()
        Store.replaceAll(p.glows)
        return Result(p.glows.size, p.glows.flatMap { it.pkgs }.distinct().count { !Apps.installed(it) })
    }
}
