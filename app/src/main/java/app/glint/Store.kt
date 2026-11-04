package app.glint

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.Drawable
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
    var enabled: Boolean = true
) {
    fun edgeName(): String = tr(EDGES[edge.coerceIn(0, 3)].lowercase() + " edge")

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("label", label).put("pkgs", JSONArray(pkgs)).put("group", group)
        .put("edge", edge).put("position", position.toDouble()).put("length", length.toDouble())
        .put("thickness", thickness).put("bloom", bloom).put("color", color)
        .put("animation", animation).put("enabled", enabled)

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
                color = GlowPalette.upgrade(o.optInt("color", GlowPalette.swatches[0])),
                animation = o.optString("animation", "Breathe").let { if (it in Anims.ALL) it else "Breathe" },
                enabled = o.optBoolean("enabled", true)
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

    private fun persist() {
        val arr = JSONArray()
        for (g in glows.values) arr.put(g.toJson())
        Prefs.raw().edit().putString("glows", arr.toString()).apply()
        listeners.toList().forEach { it() }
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

    fun remove(id: String) {
        glows.remove(id)
        persist()
    }

    /** Default spot for a newly added glow: right edge, stepping down so new glows don't stack. */
    private fun place(g: Glow) {
        val n = glows.size
        g.edge = 1
        g.position = listOf(0.16f, 0.42f, 0.68f, 0.92f)[n % 4]
        g.color = GlowPalette.swatches[n % GlowPalette.swatches.size]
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
        val g = get(existingId) ?: Glow(
            id = "group:" + UUID.randomUUID().toString().take(8),
            label = name, pkgs = mutableListOf(), group = true
        ).also { place(it) }
        detach(pkgs, keep = g.id)
        g.label = name
        g.pkgs.clear(); g.pkgs.addAll(pkgs.distinct())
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
    private val icons = HashMap<String, Drawable?>()

    fun init(c: Context) {
        if (!::ctx.isInitialized) ctx = c.applicationContext
    }

    @Synchronized
    fun label(pkg: String): String = labels.getOrPut(pkg) {
        runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }

    @Synchronized
    fun icon(pkg: String): Drawable? = icons.getOrPut(pkg) {
        runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()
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
}
