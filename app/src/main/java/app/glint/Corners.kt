package app.glint

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Corners: four short touch strips on the left and right edges, near the top and the bottom.
 * Swipe in and a ruler wraps around the corner (or a picker of apps, tools, contacts or glows);
 * a tap and a hold can each run one more thing.
 */
object Corners {
    const val TL = 0
    const val TR = 1
    const val BL = 2
    const val BR = 3
    val IDS = listOf(TL, TR, BL, BR)

    fun name(id: Int): String = when (id) { TL -> "Top left"; TR -> "Top right"; BL -> "Bottom left"; else -> "Bottom right" }
    fun isLeft(id: Int) = id == TL || id == BL
    fun isTop(id: Int) = id == TL || id == TR

    /** What a swipe does. */
    enum class Act(val id: String, val title: String, val sub: String, val icon: String, val glint: Boolean = false) {
        BRIGHTNESS("brightness", "Brightness", "Slide to change screen brightness, below 0 for extra dim", "sun"),
        MEDIA("media", "Media volume", "Slide to change media volume", "volume"),
        APPS("apps", "App launcher", "Slide to an app, lift to open it", "grid"),
        TOOLS("tools", "Quick tools", "Slide to a tool, lift to use it", "sliders"),
        RING("ring", "Ring volume", "Slide to change ringtone volume", "ring"),
        ALARM("alarm", "Alarm volume", "Slide to change alarm volume", "alarm"),
        NOTIF("notif", "Notification volume", "Slide to change notification volume", "bell"),
        TIMER("timer", "Timer", "Slide to a length, lift to start a timer in your clock app", "timer"),
        TIMEOUT("timeout", "Screen timeout", "Slide to how long the screen stays on, lift to set it", "timeout"),
        CALL("call", "Call volume", "Slide to change the volume of calls", "phone"),
        SPEED("speed", "Speed dial", "Slide to a contact, lift to call them", "contact"),
        GLOWS("glows", "Glows", "Slide to a glowing app, lift to read it", "sparkles", glint = true),
        QUIET("quiet", "Quiet the glows", "Slide to a length, lift to pause the glows", "moon", glint = true),
        PROFILE("profile", "Quick profile", "Slide to a recent app or saved app pair, lift to open", "layers");

        val picker: Boolean get() = this == APPS || this == TOOLS || this == SPEED || this == GLOWS || this == PROFILE
        val volume: Boolean get() = this == MEDIA || this == RING || this == ALARM || this == NOTIF || this == CALL

        companion object {
            fun of(id: String?): Act = values().firstOrNull { it.id == id } ?: BRIGHTNESS
        }
    }

    /** One-touch tools, used in the Quick tools picker and as a tap or hold action. */
    enum class Tool(val id: String, val title: String, val sub: String, val icon: String) {
        FLASHLIGHT("flashlight", "Flashlight", "Turns on or off", "flashlight"),
        DND("dnd", "Do Not Disturb", "Turns on or off · needs Do Not Disturb access", "dnd"),
        SOUND("sound", "Sound mode", "Ring › Vibrate › Silent · needs Do Not Disturb access", "bell"),
        ROTATE("rotate", "Auto-rotate", "Turns on or off · needs Modify system settings", "rotate"),
        PLAY("play", "Play / Pause", "Plays or pauses what is playing", "play"),
        NEXT("next", "Next track", "Skips to the next track", "next"),
        PREV("prev", "Previous track", "Goes back a track", "prev"),
        MUTE("mute", "Mute media", "Mutes or restores media sound", "volume_off"),
        VOLUME_PRESET("volume_preset", "Volume preset", "Cycles media volume 25 › 50 › 75 › 100%", "volume"),
        WIFI("wifi", "Wi-Fi", "Opens the Wi-Fi panel or settings", "wifi"),
        BLUETOOTH("bluetooth", "Bluetooth", "Opens the Bluetooth panel or settings", "bluetooth"),
        MOBILE_DATA("mobile_data", "Mobile data", "Opens internet settings to turn mobile data on or off", "signal"),
        AIRPLANE("airplane", "Airplane mode", "Opens the airplane mode setting", "airplane"),
        SCREEN_OFF("screen_off", "Screen off", "Turns the screen off · needs accessibility service", "lock"),
        POWER_MENU("power_menu", "Power menu", "Shows the power menu · needs accessibility service", "power"),
        SCREENSHOT("screenshot", "Screenshot", "Takes a screenshot · needs Android 14+ and accessibility service", "camera"),
        SHADE("shade", "Notification shade", "Opens the notification shade · needs accessibility service", "bell"),
        OPEN_GLINT("open_glint", "Open Glint", "Opens the Glint app", "sparkles"),
        CAMERA("camera", "Open camera", "Opens your camera app", "camera"),
        AWAKE("awake", "Stay awake", "Keeps the screen on until you turn it off · ends when corners pause", "coffee"),
        CODE("code", "Copy latest code", "Copies the newest verification code", "copy");

        companion object {
            fun of(id: String?): Tool? = values().firstOrNull { it.id == id }
        }
    }

    /** A saved speed-dial contact. Only the name and number are kept. */
    data class Contact(val name: String, val number: String)

    /** Two apps opened together from Quick profile (best-effort side by side). */
    data class AppPair(val first: String, val second: String) {
        fun toJson(): JSONObject = JSONObject().put("first", first).put("second", second)
        companion object {
            fun fromJson(o: JSONObject): AppPair? {
                val a = o.optString("first").trim()
                val b = o.optString("second").trim()
                if (a.isEmpty() || b.isEmpty() || a == b) return null
                return AppPair(a, b)
            }
        }
    }

    /** Per-app corner profile: while [pkg] is in front, corners in [acts] use that swipe action. */
    data class AppProfile(val pkg: String, val acts: Map<Int, Act>) {
        fun toJson(): JSONObject = JSONObject().put("pkg", pkg).put("acts", JSONObject().apply {
            for ((id, act) in acts) put(id.toString(), act.id)
        })

        companion object {
            fun fromJson(o: JSONObject): AppProfile? {
                val pkg = o.optString("pkg").trim()
                if (pkg.isEmpty()) return null
                val a = o.optJSONObject("acts") ?: return null
                val acts = LinkedHashMap<Int, Act>()
                for (key in a.keys()) {
                    val id = key.toIntOrNull() ?: return null
                    if (id !in IDS) return null
                    val act = Act.values().firstOrNull { it.id == a.optString(key) } ?: return null
                    acts[id] = act
                }
                if (acts.isEmpty()) return null
                return AppProfile(pkg, acts)
            }
        }
    }

    // Ruler stop options. Users choose subsets in "Ruler stops".
    val TIMEOUT_OPTIONS = intArrayOf(15, 30, 60, 120, 300, 600, 1800)
    val TIMER_OPTIONS = intArrayOf(1, 2, 3, 4, 5, 10, 15, 20, 25, 30, 45, 60, 90, 120)
    val VOLUME_OPTIONS = intArrayOf(0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100)
    val DEFAULT_TIMEOUT_STOPS: List<Int> = TIMEOUT_OPTIONS.toList()
    val DEFAULT_TIMER_STOPS: List<Int> = TIMER_OPTIONS.toList()
    val DEFAULT_VOLUME_STOPS: List<Int> = VOLUME_OPTIONS.toList()

    /** Strict parse of a saved CSV stop list; empty/invalid entries fall back to [fallback]. */
    fun stops(text: String?, pool: IntArray, fallback: List<Int>): List<Int> {
        if (text.isNullOrBlank()) return fallback
        val picked = text.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in pool }.toSet()
        val out = pool.filter { it in picked }
        return if (out.isEmpty()) fallback else out
    }

    fun validStops(text: String, pool: IntArray): Boolean {
        val parts = text.split(',').map { it.trim() }
        if (parts.isEmpty() || parts.any { it.isEmpty() }) return false
        val nums = parts.map { it.toIntOrNull() ?: return false }
        if (nums.size != nums.toSet().size) return false
        return nums.all { it in pool }
    }

    fun stopsText(stops: List<Int>): String = stops.joinToString(",")

    /**
     * A gesture can be "none", "ruler" (opens this corner's swipe action), "toggle" (toggle back),
     * "act:<id>" (open another swipe action), or "tool:<id>".
     */
    data class Corner(
        val id: Int,
        val enabled: Boolean,
        val act: Act,
        val swipe: Boolean = true,
        val tap: String = "none",
        val hold: String = "none",
        /** Distance of the strip from the top (or the bottom, for bottom corners), as a share of the height. */
        val offset: Float = 0.06f,
        /** Length of the strip, as a share of the screen height. */
        val length: Float = 0.06f,
        /** Touch width in dp. */
        val width: Int = 16,
        /** Distance from the edge in dp (moved in when the phone's Back gesture takes the swipe). */
        val inset: Int = 0,
        val apps: List<String> = emptyList(),
        val tools: List<String> = listOf("flashlight", "sound", "rotate", "play", "wifi", "bluetooth", "airplane"),
        val contacts: List<Contact> = emptyList(),
        /** Calibration result: 0 untested, 1 works, -1 Back took it. */
        val tested: Int = 0,
        val doubleTap: String = "none",
        val swipeUp: String = "none",
        val swipeDown: String = "none"
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id).put("enabled", enabled).put("act", act.id).put("swipe", swipe)
            .put("tap", tap).put("hold", hold)
            .put("doubleTap", doubleTap).put("swipeUp", swipeUp).put("swipeDown", swipeDown)
            .put("offset", offset.toDouble()).put("length", length.toDouble())
            .put("width", width).put("inset", inset)
            .put("apps", JSONArray(apps)).put("tools", JSONArray(tools))
            .put("contacts", JSONArray(contacts.map { JSONObject().put("name", it.name).put("number", it.number) }))
            .put("tested", tested)

        companion object {
            fun defaults(id: Int): Corner = when (id) {
                TL -> Corner(TL, true, Act.BRIGHTNESS, tap = "ruler", hold = "toggle")
                TR -> Corner(TR, true, Act.MEDIA, tap = "ruler", hold = "toggle")
                BL -> Corner(BL, true, Act.TOOLS, tap = "ruler", offset = 0.16f, inset = 20)
                else -> Corner(BR, false, Act.APPS, tap = "ruler", offset = 0.16f, inset = 20)
            }

            /** Strict: returns null for anything out of range, so a bad backup is refused. */
            fun fromJson(o: JSONObject): Corner? {
                val id = o.optInt("id", -1)
                if (id !in 0..3) return null
                val offset = o.optDouble("offset", 0.06)
                val length = o.optDouble("length", 0.06)
                val width = o.optInt("width", 16)
                val inset = o.optInt("inset", 0)
                if (!offset.isFinite() || offset !in 0.0..0.45 || !length.isFinite() || length !in 0.02..0.25) return null
                if (width !in 6..48 || inset !in 0..60) return null
                val act = Act.values().firstOrNull { it.id == o.optString("act") } ?: return null
                fun strings(k: String): List<String>? {
                    val a = o.optJSONArray(k) ?: return emptyList()
                    return (0 until a.length()).map { a.opt(it) as? String ?: return null }.filter { it.isNotBlank() }.distinct()
                }
                val tools = strings("tools") ?: return null
                if (tools.any { Tool.of(it) == null }) return null
                val tap = o.optString("tap", "none")
                val hold = o.optString("hold", "none")
                val doubleTap = o.optString("doubleTap", "none")
                val swipeUp = o.optString("swipeUp", "none")
                val swipeDown = o.optString("swipeDown", "none")
                if (!gestureOk(tap) || !gestureOk(hold) || !gestureOk(doubleTap) ||
                    !gestureOk(swipeUp) || !gestureOk(swipeDown)) return null
                val ca = o.optJSONArray("contacts") ?: JSONArray()
                val contacts = ArrayList<Contact>()
                for (i in 0 until ca.length()) {
                    val c = ca.opt(i) as? JSONObject ?: return null
                    val number = c.optString("number").trim()
                    if (number.isEmpty()) return null
                    contacts.add(Contact(c.optString("name").ifBlank { number }, number))
                }
                return Corner(
                    id, o.optBoolean("enabled", true), act, o.optBoolean("swipe", true), tap, hold,
                    offset.toFloat(), length.toFloat(), width, inset,
                    strings("apps") ?: return null, tools, contacts.take(MAX_CONTACTS),
                    o.optInt("tested", 0).coerceIn(-1, 1),
                    doubleTap, swipeUp, swipeDown
                )
            }

            private fun gestureOk(g: String): Boolean =
                g == "none" || g == "ruler" || g == "toggle" ||
                    (g.startsWith("tool:") && Tool.of(g.removePrefix("tool:")) != null) ||
                    (g.startsWith("act:") && Act.values().any { it.id == g.removePrefix("act:") })
        }
    }

    const val MAX_CONTACTS = 8
    const val MAX_APPS = 12

    private val listeners = mutableListOf<() -> Unit>()
    private var cache: List<Corner>? = null

    fun all(): List<Corner> {
        cache?.let { return it }
        val raw = Prefs.raw().getString("corners", null)
        val parsed = raw?.let { parse(it) }
        var list = IDS.map { id -> parsed?.firstOrNull { it.id == id } ?: Corner.defaults(id) }
        // once: a tap on the line now shows the ruler or picker (a hold keeps toggle-back)
        if (!Prefs.raw().getBoolean("tap_shows_v1", false)) {
            list = list.map { c ->
                if (c.tap != "none" && c.tap != "toggle") c
                else c.copy(tap = "ruler", hold = if (c.hold == "none" && c.tap == "toggle") "toggle" else c.hold)
            }
            Prefs.raw().edit().putBoolean("tap_shows_v1", true)
                .putString("corners", JSONArray(list.map { it.toJson() }).toString()).apply()
        }
        cache = list
        return list
    }

    fun get(id: Int): Corner = all()[id]

    fun save(c: Corner) {
        val list = all().map { if (it.id == c.id) c else it }
        Prefs.raw().edit().putString("corners", JSONArray(list.map { it.toJson() }).toString()).apply()
        cache = list
        changed()
    }

    fun reset(id: Int) = save(Corner.defaults(id).copy(enabled = get(id).enabled))

    /** Saves all four corners in one change, used by presets and bulk calibration. */
    fun saveAll(list: List<Corner>) {
        val byId = list.associateBy { it.id }
        val next = IDS.map { byId[it] ?: get(it) }
        Prefs.raw().edit().putString("corners", JSONArray(next.map { it.toJson() }).toString()).apply()
        cache = next
        changed()
    }

    /** Resets every corner to its starting setup; global preferences stay as they are. */
    fun resetAll() { saveAll(IDS.map { Corner.defaults(it) }) }

    /** Swaps the setup of two corners, keeping each physical corner id. */
    fun swap(list: List<Corner>, a: Int, b: Int): List<Corner> {
        if (a == b) return list
        val ca = list.firstOrNull { it.id == a } ?: return list
        val cb = list.firstOrNull { it.id == b } ?: return list
        return IDS.map { id ->
            when (id) {
                a -> cb.copy(id = a)
                b -> ca.copy(id = b)
                else -> list.firstOrNull { it.id == id } ?: Corner.defaults(id)
            }
        }
    }

    /** Mirrors left and right: top-left swaps with top-right, bottom-left with bottom-right. */
    fun mirror(list: List<Corner>): List<Corner> = swap(swap(list, TL, TR), BL, BR)

    /** Copies one corner's setup to each target corner in [targets]. */
    fun copyTo(list: List<Corner>, from: Int, targets: Set<Int>): List<Corner> {
        val src = list.firstOrNull { it.id == from } ?: return list
        return IDS.map { id ->
            if (id in targets && id != from) src.copy(id = id)
            else list.firstOrNull { it.id == id } ?: Corner.defaults(id)
        }
    }

    /** Profiles are stored as a small JSON array and validated strictly. */
    fun parseProfiles(text: String?): List<AppProfile>? {
        if (text.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return null
        val out = ArrayList<AppProfile>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.opt(i) as? JSONObject ?: return null
            val p = AppProfile.fromJson(o) ?: return null
            if (!seen.add(p.pkg)) return null
            out.add(p)
            if (out.size > 40) return null
        }
        return out
    }

    fun profilesJson(list: List<AppProfile>): String = JSONArray(list.map { it.toJson() }).toString()

    fun parsePairs(text: String?): List<AppPair>? {
        if (text.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return null
        val out = ArrayList<AppPair>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.opt(i) as? JSONObject ?: return null
            val p = AppPair.fromJson(o) ?: return null
            val key = listOf(p.first, p.second).sorted().joinToString("|")
            if (!seen.add(key)) return null
            out.add(p)
            if (out.size > 12) return null
        }
        return out
    }

    fun pairsJson(list: List<AppPair>): String = JSONArray(list.map { it.toJson() }).toString()

    /** True when two corners on the same side would grab the same touch area. */
    fun overlaps(a: Corner, b: Corner): Boolean {
        if (a.id == b.id || !a.enabled || !b.enabled) return false
        if (isLeft(a.id) != isLeft(b.id)) return false
        val a0 = if (isTop(a.id)) a.offset else 1f - a.offset - a.length
        val b0 = if (isTop(b.id)) b.offset else 1f - b.offset - b.length
        if (a0 + a.length <= b0 || b0 + b.length <= a0) return false
        // If one is pulled well away from the physical edge they can share the same span.
        return maxOf(a.inset, b.inset) < minOf(a.inset + a.width, b.inset + b.width)
    }

    fun overlapPairs(list: List<Corner> = all()): List<Pair<Corner, Corner>> {
        val out = ArrayList<Pair<Corner, Corner>>()
        for (i in list.indices) for (j in i + 1 until list.size) {
            if (overlaps(list[i], list[j])) out.add(list[i] to list[j])
        }
        return out
    }

    /** Touch width in dp, widened when "Easier to tap" is on. */
    fun touchWidth(c: Corner, wide: Boolean): Int =
        if (wide) (maxOf(c.width, 16) + 16).coerceAtMost(64) else c.width

    /** The next inset to try after Android Back took a swipe. */
    fun nextInset(current: Int): Int {
        val steps = intArrayOf(16, 24, 32, 40, 48, 56, 60)
        return steps.firstOrNull { it > current } ?: 60
    }

    /** What a gesture row can be set to: nothing, this action, toggle back, any action or tool. */
    fun gestureChoices(c: Corner): List<String> {
        val out = mutableListOf("none", "ruler")
        if (c.act == Act.BRIGHTNESS || c.act.volume) out.add("toggle")
        Act.values().forEach { a -> if (a != c.act) out.add("act:" + a.id) }
        Tool.values().forEach { out.add("tool:" + it.id) }
        return out
    }

    fun gestureSub(g: String, c: Corner): String = when {
        g == "ruler" -> if (c.act.picker) "Shows the picker. Drag to choose, lift to open." else "Shows the ruler. Drag to change, lift to set."
        g == "toggle" -> toggleSub(c.act)
        g.startsWith("act:") -> {
            val a = Act.of(g.removePrefix("act:"))
            if (a.picker) "Shows the picker. Drag to choose, lift to open." else "Shows the ruler. Drag to change, lift to set."
        }
        g.startsWith("tool:") -> Tool.of(g.removePrefix("tool:"))?.sub ?: ""
        else -> "Does nothing"
    }

    /** The quick presets on the Corners tab. */
    enum class Preset(val title: String) {
        RIGHT("Right-handed"),
        LEFT("Left-handed"),
        BACK_SAFE("Back-gesture friendly"),
        MUSIC("Music"),
        MINIMAL("Minimal")
    }

    /** Presets change which corners are on, their gestures and safe insets; picks stay on each corner. */
    fun preset(p: Preset, current: List<Corner> = all()): List<Corner> {
        val old = current.associateBy { it.id }
        val base = { id: Int -> old[id] ?: Corner.defaults(id) }
        fun clean(c: Corner, enabled: Boolean) = c.copy(
            enabled = enabled, swipe = true, tap = "ruler", hold = "none",
            doubleTap = "none", swipeUp = "none", swipeDown = "none", tested = 0
        )
        return when (p) {
            Preset.RIGHT -> IDS.map { id ->
                if (id == TR || id == BR) clean(base(id), true) else base(id).copy(enabled = false)
            }
            Preset.LEFT -> IDS.map { id ->
                if (id == TL || id == BL) clean(base(id), true) else base(id).copy(enabled = false)
            }
            Preset.BACK_SAFE -> IDS.map { id ->
                clean(base(id), true).copy(inset = maxOf(base(id).inset, 24))
            }
            Preset.MUSIC -> IDS.map { id ->
                when (id) {
                    TR -> clean(base(TR), true)
                    BR -> clean(base(BR), true).copy(
                        act = Act.TOOLS, offset = 0.16f, inset = maxOf(base(BR).inset, 24),
                        tools = listOf("play", "next", "prev", "sound"), hold = "tool:play"
                    )
                    else -> base(id).copy(enabled = false)
                }
            }
            Preset.MINIMAL -> IDS.map { id ->
                if (id == TL) clean(base(TL), true).copy(length = 0.08f, hold = "toggle")
                else base(id).copy(enabled = false)
            }
        }
    }

    /** For backups: a list of four valid corners, or null. */
    fun parse(text: String): List<Corner>? {
        val a = runCatching { JSONArray(text) }.getOrNull() ?: return null
        val out = ArrayList<Corner>()
        for (i in 0 until a.length()) {
            val o = a.opt(i) as? JSONObject ?: return null
            out.add(Corner.fromJson(o) ?: return null)
        }
        if (out.map { it.id }.toSet().size != out.size) return null
        return out
    }

    /** Settings were restored from a backup. */
    fun reload() { cache = null; changed() }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    /**
     * Tells screens and the strips about a change on the next frame, never in the middle of the
     * touch that caused it: rebuilding a screen while its slider or switch is still handling the
     * finger lifting crashes Android's touch dispatch.
     */
    fun changed() {
        main.post {
            listeners.toList().forEach { it() }
            CornerController.rebuild()
        }
    }

    /** A swipe action's own words for tap = "toggle". */
    fun toggleSub(a: Act): String = when {
        a == Act.BRIGHTNESS -> "Goes to 0, tap again for your last level"
        a.volume -> "Mutes, tap again for your last level"
        else -> "Not available for this action"
    }

    fun gestureTitle(g: String): String = when {
        g == "none" -> "Nothing"
        g == "ruler" -> "Shows it"
        g == "toggle" -> "Toggle back"
        g.startsWith("act:") -> {
            val a = Act.of(g.removePrefix("act:"))
            "Open " + a.title
        }
        else -> Tool.of(g.removePrefix("tool:"))?.title ?: "Nothing"
    }

    /** From every opening of an app, oldest first, the apps by when each was last used, newest first. */
    internal fun lastUsed(openings: List<String>, limit: Int, wanted: (String) -> Boolean): List<String> =
        openings.asReversed().asSequence().distinct().filter(wanted).take(limit).toList()

    /** Hint line colours: gold, warm white, grey, teal. */
    val HINT_COLORS = intArrayOf(0xFFF6C66E.toInt(), 0xFFEFEDE6.toInt(), 0xFF8C8C93.toInt(), 0xFF3FD8C4.toInt())
}

/** General corner settings. */
object CornerPrefs {
    /** Every persistent corner setting; `last_<action>` remembered levels are covered by prefix. */
    internal val BACKUP_KEYS = setOf(
        "corners", "corners_on", "corners_paused", "corner_hints", "hint_color", "hint_alpha",
        "extra_dim", "corner_landscape", "corner_off_apps", "corner_haptic", "corners_intro", "tab",
        "corner_rest_calls", "corner_rest_keyboard", "corner_rest_fullscreen",
        "corner_resume_charge", "corner_resume_after_call", "corner_resume_apps",
        "corner_timeout_stops", "corner_timer_stops", "corner_volume_stops", "corner_profiles",
        "corner_app_pairs"
    )

    /** Sentinel for "paused until the next unlock" in [pausedUntil]. */
    const val PAUSE_UNLOCK = -1L

    private val sp get() = Prefs.raw()
    var on: Boolean get() = sp.getBoolean("corners_on", false); set(v) = sp.edit().putBoolean("corners_on", v).apply()
    var paused: Boolean get() = sp.getBoolean("corners_paused", false); set(v) = sp.edit().putBoolean("corners_paused", v).apply()
    /** When a timed pause ends (wall-clock millis), [PAUSE_UNLOCK], or 0 for "until I resume". */
    var pausedUntil: Long get() = sp.getLong("corner_paused_until", 0L); set(v) = sp.edit().putLong("corner_paused_until", v).apply()
    var restLandscape: Boolean get() = sp.getBoolean("corner_landscape", false); set(v) = sp.edit().putBoolean("corner_landscape", v).apply()
    var restCalls: Boolean get() = sp.getBoolean("corner_rest_calls", true); set(v) = sp.edit().putBoolean("corner_rest_calls", v).apply()
    var restKeyboard: Boolean get() = sp.getBoolean("corner_rest_keyboard", true); set(v) = sp.edit().putBoolean("corner_rest_keyboard", v).apply()
    var restFullscreen: Boolean get() = sp.getBoolean("corner_rest_fullscreen", true); set(v) = sp.edit().putBoolean("corner_rest_fullscreen", v).apply()
    var resumeCharging: Boolean get() = sp.getBoolean("corner_resume_charge", false); set(v) = sp.edit().putBoolean("corner_resume_charge", v).apply()
    var resumeAfterCall: Boolean get() = sp.getBoolean("corner_resume_after_call", false); set(v) = sp.edit().putBoolean("corner_resume_after_call", v).apply()
    var resumeApps: Set<String>
        get() = sp.getStringSet("corner_resume_apps", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("corner_resume_apps", HashSet(v)).apply()
    var timeoutStops: List<Int>
        get() = Corners.stops(sp.getString("corner_timeout_stops", null), Corners.TIMEOUT_OPTIONS, Corners.DEFAULT_TIMEOUT_STOPS)
        set(v) = sp.edit().putString("corner_timeout_stops", Corners.stopsText(v)).apply()
    var timerStops: List<Int>
        get() = Corners.stops(sp.getString("corner_timer_stops", null), Corners.TIMER_OPTIONS, Corners.DEFAULT_TIMER_STOPS)
        set(v) = sp.edit().putString("corner_timer_stops", Corners.stopsText(v)).apply()
    var volumeStops: List<Int>
        get() = Corners.stops(sp.getString("corner_volume_stops", null), Corners.VOLUME_OPTIONS, Corners.DEFAULT_VOLUME_STOPS)
        set(v) = sp.edit().putString("corner_volume_stops", Corners.stopsText(v)).apply()
    var profiles: List<Corners.AppProfile>
        get() = Corners.parseProfiles(sp.getString("corner_profiles", null)) ?: emptyList()
        set(v) = sp.edit().putString("corner_profiles", Corners.profilesJson(v)).apply()
    fun profileFor(pkg: String?): Corners.AppProfile? =
        if (pkg.isNullOrBlank()) null else profiles.firstOrNull { it.pkg == pkg }
    var appPairs: List<Corners.AppPair>
        get() = Corners.parsePairs(sp.getString("corner_app_pairs", null)) ?: emptyList()
        set(v) = sp.edit().putString("corner_app_pairs", Corners.pairsJson(v)).apply()

    fun pauseUntil(at: Long) {
        if (at == PAUSE_UNLOCK) { paused = true; pausedUntil = PAUSE_UNLOCK; return }
        if (at in 1..System.currentTimeMillis()) { clearPause(); return }
        paused = true
        pausedUntil = at.coerceAtLeast(0L)
    }

    fun clearPause() { paused = false; pausedUntil = 0L }

    /** True while the pause is actually holding corners back (without changing saved state). */
    fun pauseActive(c: Context): Boolean {
        if (!paused) return false
        val until = pausedUntil
        if (until == PAUSE_UNLOCK) return true
        if (until > 0 && System.currentTimeMillis() >= until) return false
        if (resumeCharging && charging(c)) return false
        val apps = resumeApps
        if (apps.isNotEmpty() && Quiet.hasAccess(c)) {
            val fg = runCatching { Quiet.foreground(c) }.getOrNull()
            if (fg != null && fg in apps) return false
        }
        return true
    }

    /** Clears a paused state that a timer, charger or chosen app has already ended. */
    fun settlePause(c: Context): Boolean {
        if (paused && !pauseActive(c)) { clearPause(); return true }
        return false
    }

    fun charging(c: Context): Boolean = runCatching {
        val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }.getOrDefault(false)

    fun pauseLabel(c: Context, until: Long = pausedUntil): String = when {
        until == PAUSE_UNLOCK -> tr("Paused until unlock")
        until > 0 -> trf("Paused until %s", SettingsActions.clockAt(c, until))
        else -> tr("Paused")
    }
    var hints: Boolean get() = sp.getBoolean("corner_hints", true); set(v) = sp.edit().putBoolean("corner_hints", v).apply()
    var hintColor: Int get() = sp.getInt("hint_color", 0).coerceIn(0, 3); set(v) = sp.edit().putInt("hint_color", v).apply()
    var hintAlpha: Int get() = sp.getInt("hint_alpha", 60).coerceIn(10, 100); set(v) = sp.edit().putInt("hint_alpha", v).apply()
    var extraDim: Boolean get() = sp.getBoolean("extra_dim", true); set(v) = sp.edit().putBoolean("extra_dim", v).apply()
    var haptics: Boolean get() = sp.getBoolean("corner_haptic", true); set(v) = sp.edit().putBoolean("corner_haptic", v).apply()
    var offApps: Set<String>
        get() = sp.getStringSet("corner_off_apps", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("corner_off_apps", HashSet(v)).apply()
    var seenIntro: Boolean get() = sp.getBoolean("corners_intro", false); set(v) = sp.edit().putBoolean("corners_intro", v).apply()
    /** Remembered levels for "toggle back", per swipe action. */
    fun lastLevel(a: Corners.Act): Int = sp.getInt("last_" + a.id, -1)
    fun setLastLevel(a: Corners.Act, v: Int) = sp.edit().putInt("last_" + a.id, v).apply()
    var tab: Int get() = sp.getInt("tab", 0); set(v) = sp.edit().putInt("tab", v).apply()
}
