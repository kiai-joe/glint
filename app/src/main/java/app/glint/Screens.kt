package app.glint

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

/** Shows only the rows whose label contains the query. */
private fun filterRows(rows: List<Pair<String, View>>, q: String) {
    val s = q.trim().lowercase()
    for ((label, v) in rows) v.visibility = if (s.isEmpty() || label.contains(s)) View.VISIBLE else View.GONE
    rows.mapNotNull { it.second.parent as? Card }.toSet().forEach { it.tidyDividers() }
}

// ======================================================================= app picker

/** Gives apps a glow: tick as many as you like, and each starts in its icon's colour in a spot of its own. */
class PickerActivity : Page() {
    private lateinit var list: Card
    private lateinit var recent: Card
    private lateinit var recentHead: View
    private lateinit var add: TextView
    private val rows = ArrayList<Pair<String, View>>()
    /** An app that also sent something today is listed twice; both ticks follow the same choice. */
    private val dots = HashMap<String, MutableList<CheckDot>>()
    private val picked = LinkedHashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getStringArrayList("picked")?.let { picked.addAll(it) }
        val root = ui.vbox()
        root.addView(ui.back(this, title = "Add apps"), lin(bottom = dp(12)))
        root.addView(ui.search("Search apps") {
            if (!::recentHead.isInitialized || !::recent.isInitialized) return@search
            // searching is for finding one app: the short list steps aside
            val searching = it.isNotBlank()
            recentHead.visibility = if (searching || recent.childCount == 0) View.GONE else View.VISIBLE
            recent.visibility = recentHead.visibility
            filterRows(rows, it)
        })
        recentHead = ui.section("Sent you something today").apply { visibility = View.GONE }
        root.addView(recentHead)
        recent = ui.card().apply { visibility = View.GONE }
        root.addView(recent)
        root.addView(ui.section("All apps"))
        list = ui.card()
        list.add(ui.note("Loading apps…"))
        root.addView(list)
        add = ui.button("Add", iconRes = R.drawable.lc_plus) { addPicked() }
        scaffold(root, add)
        update()
        thread {
            val apps = Apps.launchable()
            apps.forEach { Apps.icon(it.pkg) }
            runOnUiThread { if (!isFinishing && !isDestroyed) show(apps) }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putStringArrayList("picked", ArrayList(picked))
    }

    private fun update() {
        ui.setButtonEnabled(add, picked.isNotEmpty(), when (picked.size) {
            0 -> tr("Choose apps")
            1 -> tr("Add 1 app")
            else -> trf("Add %d apps", picked.size)
        })
    }

    private fun tick(a: Apps.Info) {
        if (!picked.remove(a.pkg)) {
            picked.add(a.pkg)
            // its colour is read from the icon now, while there is time
            thread { Apps.iconColor(a.pkg) }
        }
        dots[a.pkg]?.forEach { it.checked = a.pkg in picked }
        update()
    }

    private fun addPicked() {
        // an app in a group only gets its own glow by leaving the group: say so first
        val leaving = picked.mapNotNull { p -> Store.forPkg(p)?.takeIf { it.group }?.let { p to it } }
        if (leaving.isEmpty()) { finishAdding(); return }
        val (p, group) = leaving.first()
        Dialogs.builder(this)
            .setTitle(if (leaving.size == 1) trf("Give %s its own glow?", Apps.label(p)) else trf("Take %d apps out of their groups?", leaving.size))
            .setMessage(when {
                leaving.size > 1 -> tr("Each will glow on its own, and its unread messages move with it. A group with no apps left goes away.")
                group.pkgs.size == 1 -> trf("%1\$s is the only app in %2\$s, so the group goes away and %1\$s glows on its own.", Apps.label(p), group.label)
                else -> trf("%1\$s will leave %2\$s and glow on its own. Its unread messages move with it.", Apps.label(p), group.label)
            })
            .setPositiveButton(tr("Add")) { _, _ -> finishAdding() }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun finishAdding() {
        val before = Store.all().map { it.id }
        val made = picked.map { Store.newApp(it) }
        GlowController.syncAll(before)
        EdgeListener.rescan()
        // one app: straight to its page, to style it. Several: back to the list they are now in.
        if (made.size == 1) startActivity(EditActivity.intent(this, made[0].id, EditActivity.LOOK))
        else android.widget.Toast.makeText(this, trf("%d glows added", made.size), android.widget.Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun row(a: Apps.Info): View {
        val existing = Store.forPkg(a.pkg)
        if (existing != null && !existing.group)
            return ui.item(null, ui.user(a.label), "Already glowing", ui.chevron(), leading = ui.icon(a.pkg, 40)) {
                startActivity(EditActivity.intent(this, existing.id)); finish()
            }
        val dot = ui.check(a.pkg in picked) as CheckDot
        dots.getOrPut(a.pkg) { mutableListOf() }.add(dot)
        val sub = existing?.let { ui.user(trf("In %s. Tick to give it its own glow.", it.label)) }
        return ui.item(null, ui.user(a.label), sub, dot, leading = ui.icon(a.pkg, 40)) { tick(a) }
    }

    private fun show(apps: List<Apps.Info>) {
        list.clearRows(); rows.clear(); dots.clear()
        picked.retainAll(apps.map { it.pkg }.toSet())
        val byPkg = apps.associateBy { it.pkg }
        for ((p, _) in Misses.without().take(6)) if (Store.forPkg(p) == null) byPkg[p]?.let { recent.add(row(it)) }
        if (recent.childCount > 0) { recent.visibility = View.VISIBLE; recentHead.visibility = View.VISIBLE }
        for (a in apps) {
            val r = row(a)
            rows.add(a.label.lowercase() to r)
            list.add(r)
        }
        update()
    }
}

// ======================================================================= groups

class GroupActivity : Page() {
    companion object {
        fun intent(c: Context, id: String?) = Intent(c, GroupActivity::class.java).putExtra("id", id)
        val PRESETS = listOf("Social", "Messaging", "Work", "Family", "News", "Shop")
    }

    private var editing: Glow? = null
    private val picked = LinkedHashSet<String>()
    private var name = ""
    private lateinit var nameField: EditText
    private lateinit var countHolder: LinearLayout
    private lateinit var list: Card
    private lateinit var create: TextView
    private val rows = ArrayList<Pair<String, View>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editing = Store.get(intent.getStringExtra("id"))?.takeIf { it.group }
        editing?.let { picked.addAll(it.pkgs); name = it.label }

        val root = ui.vbox()
        root.addView(ui.back(this, title = if (editing == null) "New group" else "Edit group"))
        root.addView(ui.dim("Several apps share one glow and one panel.", 14.5f), lin(top = dp(6), bottom = dp(20)))
        nameField = ui.field("Name") { name = it; update() }
        nameField.setText(name)
        root.addView(nameField)
        root.addView(ui.pillRow(PRESETS, -1) { nameField.setText(tr(PRESETS[it])); nameField.setSelection(nameField.text.length) },
            lin(top = dp(12)))
        countHolder = ui.vbox()
        root.addView(countHolder)
        root.addView(ui.search("Search apps") { filterRows(rows, it) }, lin(bottom = dp(12)))
        list = ui.card()
        list.add(ui.note("Loading apps…"))
        root.addView(list)
        create = ui.button(if (editing == null) "Create group" else "Save group", iconRes = R.drawable.lc_layers) { save() }
        scaffold(root, create)
        update()
        thread {
            val apps = Apps.launchable()
            apps.forEach { Apps.icon(it.pkg) }
            runOnUiThread { show(apps) }
        }
    }

    private fun show(apps: List<Apps.Info>) {
        list.clearRows(); rows.clear()
        // members first when editing
        val sorted = apps.sortedBy { if (it.pkg in picked) 0 else 1 }
        for (a in sorted) {
            val other = Store.forPkg(a.pkg)?.takeIf { it.id != editing?.id }
            val sub: CharSequence? = when {
                other == null -> null
                other.group -> ui.user(trf("In %s, moves here", other.label))
                else -> "Has its own glow, moves here"
            }
            val chk = ui.check(a.pkg in picked) as CheckDot
            val r = ui.item(null, ui.user(a.label), sub, chk, leading = ui.icon(a.pkg, 40)) {
                if (!picked.remove(a.pkg)) picked.add(a.pkg)
                chk.checked = a.pkg in picked
                update()
            }
            rows.add(a.label.lowercase() to r)
            list.add(r)
        }
    }

    private fun update() {
        // the Name field reports its first text before the rest of the screen exists
        if (!::countHolder.isInitialized || !::create.isInitialized) return
        countHolder.removeAllViews()
        countHolder.addView(ui.section(if (picked.isEmpty()) "Apps" else trf("Apps · %d", picked.size)))
        val ok = name.isNotBlank() && picked.isNotEmpty()
        val label = if (editing == null) "Create group" else "Save group"
        ui.setButtonEnabled(create, ok, label)
    }

    private fun save() {
        val before = Store.all().map { it.id }
        val g = Store.saveGroup(editing?.id, name.trim(), picked.toList())
        GlowController.syncAll(before)
        EdgeListener.rescan()
        if (editing == null) startActivity(EditActivity.intent(this, g.id))
        finish()
    }
}

// ======================================================================= quiet while using

class QuietActivity : Page() {
    private lateinit var access: Card
    private lateinit var suggested: Card
    private lateinit var list: Card
    private val rows = ArrayList<Pair<String, View>>()
    private val checks = HashMap<String, MutableList<CheckDot>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ui.vbox()
        root.addView(ui.back(this, title = "Quiet while using"))
        root.addView(ui.dim("While one of these apps is on screen, glows wait. Anything that arrives in the meantime lights up as soon as you leave it.", 14.5f),
            lin(top = dp(6), bottom = dp(6)))
        root.addView(ui.section("Usage access"))
        access = ui.card()
        root.addView(access)
        root.addView(ui.section("Suggested"))
        suggested = ui.card()
        root.addView(suggested)
        root.addView(ui.section("All apps"))
        root.addView(ui.search("Search apps") { filterRows(rows, it) }, lin(bottom = dp(12)))
        list = ui.card()
        list.add(ui.note("Loading apps…"))
        root.addView(list)
        scaffold(root)
        thread {
            val apps = Apps.launchable()
            apps.forEach { Apps.icon(it.pkg) }
            runOnUiThread { show(apps) }
        }
    }

    override fun onResume() {
        super.onResume()
        access.clearRows()
        if (Quiet.hasAccess(this)) {
            access.add(ui.item(R.drawable.lc_circle_check, "Usage access is on",
                "Glint can tell which app is in front. That's all it checks, and it stays on your phone."))
        } else {
            access.add(ui.item(R.drawable.lc_moon, "Allow usage access",
                "Android only tells Glint which app is open if this is switched on. Glint checks that and nothing else, and it never leaves your phone."))
            val btn = ui.button("Open settings", iconRes = R.drawable.lc_external_link) {
                runCatching { startActivity(Quiet.settingsIntent()) }
            }
            access.add(ui.vbox().apply {
                setPadding(dp(16), dp(14), dp(16), dp(16))
                addView(btn)
            })
        }
    }

    private fun item(a: Apps.Info): View {
        val chk = ui.check(a.pkg in Prefs.quietApps) as CheckDot
        checks.getOrPut(a.pkg) { mutableListOf() }.add(chk)
        return ui.item(null, ui.user(a.label), null, chk, leading = ui.icon(a.pkg, 40)) {
            val s = Prefs.quietApps.toMutableSet()
            if (!s.remove(a.pkg)) s.add(a.pkg)
            Prefs.quietApps = s
            checks[a.pkg]?.forEach { it.checked = a.pkg in s }
        }
    }

    private fun show(apps: List<Apps.Info>) {
        suggested.clearRows(); list.clearRows(); rows.clear(); checks.clear()
        val sug = apps.filter { it.pkg in Quiet.SUGGESTED }
        if (sug.isEmpty()) suggested.add(ui.note("No video or game apps found. Pick any app below."))
        for (a in sug) suggested.add(item(a))
        for (a in apps) {
            val v = item(a)
            rows.add(a.label.lowercase() to v)
            list.add(v)
        }
    }
}
