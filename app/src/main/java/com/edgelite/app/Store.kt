package com.edgelite.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class EdgeApp(
    val pkg: String,
    val label: String,
    var edge: Int = 0,
    var position: Float = 0.10f,
    var length: Float = 0.30f,
    var thickness: Int = 6,
    var bloom: Int = 20,
    var color: Int = 0,
    var animation: String = "Breathe",
    var enabled: Boolean = true
) {
    companion object {
        fun fromJson(o: JSONObject): EdgeApp = EdgeApp(
            pkg = o.getString("pkg"),
            label = o.optString("label", o.getString("pkg")),
            edge = o.optInt("edge", 0),
            position = o.optDouble("position", 0.10).toFloat(),
            length = o.optDouble("length", 0.30).toFloat(),
            thickness = o.optInt("thickness", 6),
            bloom = o.optInt("bloom", 20),
            color = o.optInt("color", 0xFFFF8A5C.toInt()),
            animation = o.optString("animation", "Breathe"),
            enabled = o.optBoolean("enabled", true)
        )
    }

    fun toJson(): JSONObject = JSONObject()
        .put("pkg", pkg)
        .put("label", label)
        .put("edge", edge)
        .put("position", position.toDouble())
        .put("length", length.toDouble())
        .put("thickness", thickness)
        .put("bloom", bloom)
        .put("color", color)
        .put("animation", animation)
        .put("enabled", enabled)

    fun edgeName(): String = when (edge) {
        0 -> "left"; 1 -> "right"; 2 -> "top"; else -> "bottom"
    }
}

object GlowPalette {
    val swatches = intArrayOf(
        0xFFF5347C.toInt(), 0xFFFF8A5C.toInt(), 0xFFFBC02D.toInt(), 0xFF46E27F.toInt(),
        0xFF35D6DE.toInt(), 0xFF5B8DEF.toInt(), 0xFF7C6AF2.toInt(), 0xFFB487F8.toInt()
    )
    fun name(c: Int): String = when (c) {
        0xFFF5347C.toInt() -> "Pink"; 0xFFFF8A5C.toInt() -> "Coral"
        0xFFFBC02D.toInt() -> "Amber"; 0xFF46E27F.toInt() -> "Mint"
        0xFF35D6DE.toInt() -> "Cyan"; 0xFF5B8DEF.toInt() -> "Blue"
        0xFF7C6AF2.toInt() -> "Indigo"; else -> "Violet"
    }
}

object Store {
    private var sp: android.content.SharedPreferences? = null
    private val apps = LinkedHashMap<String, EdgeApp>()

    fun init(c: Context) {
        if (sp == null) {
            sp = c.getSharedPreferences("edgelite", Context.MODE_PRIVATE)
            loadJson()
        }
    }

    private fun loadJson() {
        apps.clear()
        val arr = JSONArray(sp?.getString("apps", "[]") ?: "[]")
        for (i in 0 until arr.length()) {
            val a = EdgeApp.fromJson(arr.getJSONObject(i))
            apps[a.pkg] = a
        }
    }

    private fun saveJson() {
        val arr = JSONArray()
        for (a in apps.values) arr.put(a.toJson())
        sp?.edit()?.putString("apps", arr.toString())?.apply()
    }

    fun all(): List<EdgeApp> = apps.values.toList()
    fun byPkg(pkg: String): EdgeApp? = apps[pkg]

    fun add(a: EdgeApp) {
        apps[a.pkg] = a
        saveJson()
    }

    fun remove(pkg: String) {
        apps.remove(pkg)
        saveJson()
    }

    fun sizesDflt(count: Int): EdgeApp.() -> Unit = {
        edge = count % 4
        color = GlowPalette.swatches[(count + 1) % GlowPalette.swatches.size]
    }
}
