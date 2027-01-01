package app.glint

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** A named set of glows, such as Work: while it is on, only these light. */
data class Mode(val id: String, val name: String, val glows: Set<String>)

/**
 * Modes choose which glows may light without switching any of them off. Messages for the others
 * wait, and light up when the mode ends.
 */
object Modes {
    const val MAX = 8
    const val NAME_MAX = 24
    private const val ACTIVE = "mode_active"

    fun toText(modes: List<Mode>): String = JSONArray(modes.map {
        JSONObject().put("id", it.id).put("name", it.name).put("glows", JSONArray(it.glows.toList()))
    }).toString()

    /** Reads what [toText] wrote; null if any part of it isn't right. */
    fun parse(text: String): List<Mode>? {
        if (text.isBlank()) return emptyList()
        val a = runCatching { JSONArray(text) }.getOrNull() ?: return null
        if (a.length() > MAX) return null
        val out = ArrayList<Mode>()
        for (i in 0 until a.length()) {
            val o = a.opt(i) as? JSONObject ?: return null
            val id = (o.opt("id") as? String)?.takeIf { it.isNotBlank() } ?: return null
            val name = (o.opt("name") as? String)?.trim()?.takeIf { it.isNotEmpty() && it.length <= NAME_MAX } ?: return null
            val g = o.opt("glows") as? JSONArray ?: return null
            val glows = (0 until g.length()).map { (g.opt(it) as? String)?.takeIf { s -> s.isNotBlank() } ?: return null }
            if (out.any { it.id == id }) return null
            out.add(Mode(id, name, glows.toSet()))
        }
        return out
    }

    // asked for every arriving message, so it is read again only when the saved text changed
    private var text: String? = null
    private var list: List<Mode> = emptyList()

    @Synchronized fun all(): List<Mode> {
        val now = Prefs.modes
        if (now != text) { text = now; list = parse(now) ?: emptyList() }
        return list
    }

    fun active(): Mode? = Prefs.raw().getString(ACTIVE, "")?.takeIf { it.isNotEmpty() }?.let { id -> all().firstOrNull { it.id == id } }

    /** True unless a mode is on that leaves [glowId] out. */
    fun allows(glowId: String): Boolean = active()?.let { glowId in it.glows } ?: true

    /** Turns a mode on, or with null lets every glow light again. */
    fun use(c: Context, id: String?) {
        Prefs.raw().edit().putString(ACTIVE, id ?: "").apply()
        GlowController.modeChanged()
        ModeTile.refresh(c)
    }

    fun save(c: Context, mode: Mode) {
        val now = all().toMutableList()
        val at = now.indexOfFirst { it.id == mode.id }
        if (at >= 0) now[at] = mode else now.add(mode)
        Prefs.modes = toText(now)
        GlowController.modeChanged(); ModeTile.refresh(c)
    }

    fun remove(c: Context, id: String) {
        if (active()?.id == id) Prefs.raw().edit().putString(ACTIVE, "").apply()
        Prefs.modes = toText(all().filter { it.id != id })
        GlowController.modeChanged(); ModeTile.refresh(c)
    }

    /** The mode after [id] when stepping through them: each in turn, then none. */
    fun after(modes: List<Mode>, id: String?): String? {
        if (modes.isEmpty()) return null
        val i = modes.indexOfFirst { it.id == id }
        return modes.getOrNull(i + 1)?.id
    }
}

/** Every mode, each opening its own page. */
class ModesActivity : Page() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ui.vbox()
        root.addView(ui.back(this, title = "Modes", size = 28f))
        root.addView(ui.dim("A mode lights only the glows you pick, such as work apps at work. Messages for the others wait, and light up when the mode ends.", 14f),
            lin(top = dp(6), start = dp(4), end = dp(4)))
        list = ui.vbox()
        root.addView(list)
        root.addView(ui.dim("Change modes from the Glows tab, or add the “Glint mode” tile to Quick Settings.", 13f),
            lin(top = dp(14), start = dp(4), end = dp(4)))
        scaffold(root)
    }

    override fun onResume() {
        super.onResume()
        if (!::list.isInitialized) return
        list.removeAllViews()
        val modes = Modes.all()
        val on = Modes.active()?.id
        if (modes.isNotEmpty()) {
            val card = ui.card()
            for (m in modes) {
                val n = m.glows.count { Store.get(it) != null }
                val sub = (if (m.id == on) tr("On now") + " · " else "") + trf(if (n == 1) "%d glow" else "%d glows", n)
                card.add(ui.item(R.drawable.lc_layers, ui.user(m.name), ui.user(sub), ui.chevron()) {
                    startActivity(ModeEditActivity.intent(this, m.id))
                })
            }
            list.addView(card, lin(top = dp(16)))
        }
        if (modes.size < Modes.MAX) list.addView(ui.button("Add a mode", primary = modes.isEmpty(), iconRes = R.drawable.lc_plus) {
            startActivity(ModeEditActivity.intent(this, null))
        }, lin(top = dp(14)))
    }
}

/** One mode: its name, and the glows that light while it is on. */
class ModeEditActivity : Page() {
    companion object {
        val PRESETS = listOf("Work", "Home", "Sleep")
        fun intent(c: Context, id: String?) = Intent(c, ModeEditActivity::class.java).putExtra("id", id)
    }

    private var before: Mode? = null
    private var name = ""
    private val picked = LinkedHashSet<String>()
    private lateinit var save: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id")
        before = Modes.all().firstOrNull { it.id == id }
        if (id != null && before == null) { finish(); return }
        name = savedInstanceState?.getString("name") ?: before?.name ?: ""
        picked.addAll(savedInstanceState?.getStringArrayList("picked") ?: before?.glows ?: emptySet())

        val root = ui.vbox()
        val remove = if (before == null) null else ui.action("Remove", R.drawable.lc_trash_2) {
            before?.let { Modes.remove(this, it.id) }; finish()
        }
        root.addView(ui.back(this, remove, tr(if (before == null) "New mode" else "Edit mode"), size = 26f))
        lateinit var field: EditText
        field = ui.field("Name") { name = it; update() }
        field.filters = arrayOf(android.text.InputFilter.LengthFilter(Modes.NAME_MAX))
        root.addView(field, lin(top = dp(12)))
        if (before == null) root.addView(ui.pillRow(PRESETS, -1) {
            field.setText(tr(PRESETS[it])); field.setSelection(field.text.length)
        }, lin(top = dp(12)))

        root.addView(ui.section("Glows that light"))
        val card = ui.card()
        for (g in Store.all()) {
            val dot = ui.check(g.id in picked) as CheckDot
            card.add(ui.item(null, ui.user(g.label), if (g.enabled) null else "Off", dot, leading = ui.icon(g.pkgs.first(), 40)) {
                if (!picked.remove(g.id)) picked.add(g.id)
                dot.checked = g.id in picked
                update()
            })
        }
        root.addView(card)
        root.addView(ui.dim("A glow you add later stays dark in this mode until you tick it here.", 13f), lin(top = dp(10), start = dp(4)))
        save = ui.button("Save", iconRes = R.drawable.lc_check) { keep() }
        scaffold(root, save)
        field.setText(name)
        update()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("name", name); out.putStringArrayList("picked", ArrayList(picked))
    }

    private fun update() {
        if (::save.isInitialized) ui.setButtonEnabled(save, name.isNotBlank() && picked.isNotEmpty(), "Save")
    }

    private fun keep() {
        val id = before?.id ?: java.util.UUID.randomUUID().toString().take(8)
        // glows removed since the mode was made drop out here
        Modes.save(this, Mode(id, name.trim(), picked.filter { Store.get(it) != null }.toSet()))
        finish()
    }
}

/** The "Glint mode" Quick Settings tile: each tap steps to the next mode, then back to all glows. */
class ModeTile : TileService() {
    companion object {
        fun refresh(c: Context) {
            runCatching { requestListeningState(c, ComponentName(c, ModeTile::class.java)) }
        }
    }

    override fun onStartListening() { Store.init(this); sync() }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        Store.init(this)
        GlowController.init(this)
        val modes = Modes.all()
        if (modes.isEmpty()) {
            val i = Intent(this, ModesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching {
                if (Build.VERSION.SDK_INT >= 34)
                    startActivityAndCollapse(PendingIntent.getActivity(this, 11, i, PendingIntent.FLAG_IMMUTABLE))
                else @Suppress("DEPRECATION") startActivityAndCollapse(i)
            }
            return
        }
        Modes.use(this, Modes.after(modes, Modes.active()?.id))
        sync()
    }

    private fun sync() {
        val t = qsTile ?: return
        val m = Modes.active()
        t.state = if (m != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = m?.name ?: tr("All glows")
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = tr("Glint mode")
        t.updateTile()
    }
}
