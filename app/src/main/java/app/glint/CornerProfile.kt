package app.glint

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout

/**
 * One app profile: while [pkg] is in front, each corner can use a different swipe action.
 * A corner left on "As usual" keeps its normal action. A profile with nothing changed is removed.
 */
class CornerProfileActivity : Page() {
    companion object {
        fun intent(c: Context, pkg: String) = Intent(c, CornerProfileActivity::class.java).putExtra("pkg", pkg)
    }

    private lateinit var pkg: String
    private lateinit var list: LinearLayout
    private val acts = LinkedHashMap<Int, Corners.Act>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra("pkg")?.takeIf { Apps.installed(it) } ?: run { finish(); return }
        CornerPrefs.profileFor(pkg)?.let { acts.putAll(it.acts) }
        val root = ui.vbox()
        root.addView(ui.back(this, title = ui.user(Apps.label(pkg)).toString(), size = 26f))
        root.addView(ui.dim("While this app is open, each corner below uses the action you pick here.", 14f),
            lin(top = dp(4), bottom = dp(8)))
        list = ui.vbox()
        root.addView(list)
        root.addView(ui.button("Remove this profile", primary = false, iconRes = R.drawable.lc_trash_2) {
            acts.clear(); save(); finish()
        }, lin(top = dp(22)))
        scaffold(root, ui.button("Done", iconRes = R.drawable.lc_check) { finish() })
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::list.isInitialized) render()
    }

    private fun render() {
        list.removeAllViews()
        list.addView(ui.section("Corners in this app"))
        val card = ui.card()
        for (id in Corners.IDS) {
            val c = Corners.get(id)
            val act = acts[id]
            val sub = when {
                act != null -> tr(act.title)
                !c.enabled -> trf("As usual (off · %s)", tr(c.act.title))
                else -> trf("As usual (%s)", tr(c.act.title))
            }
            val miss = act?.let { CornerActions.missing(it, this) }
            card.add(ui.item(cornerIcon((act ?: c.act).icon), tr(Corners.name(id)),
                if (miss == null) sub else needsLine(sub, miss), ui.chevron()) { choose(id) })
        }
        list.addView(card)
        if (!Quiet.hasAccess(this)) {
            val k = ui.card()
            k.add(ui.item(R.drawable.lc_shield_check, "Allow usage access",
                needsLine(tr("The profile switches on only when Glint can tell which app is open."), "usage"), ui.chevron()) {
                runCatching { startActivity(Quiet.settingsIntent()) }
            })
            list.addView(k, lin(top = dp(12)))
        }
    }

    private fun choose(id: Int) {
        val options = listOf<Corners.Act?>(null) + Corners.Act.values().toList()
        val labels = options.map { a ->
            if (a == null) trf("As usual (%s)", tr(Corners.get(id).act.title)) else tr(a.title)
        }.toTypedArray()
        val current = options.indexOf(acts[id])
        Dialogs.builder(this)
            .setTitle(tr(Corners.name(id)))
            .setSingleChoiceItems(labels, current) { _, which ->
                val a = options[which]
                if (a == null) acts.remove(id) else acts[id] = a
                save(); render()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun save() {
        val others = CornerPrefs.profiles.filter { it.pkg != pkg }
        CornerPrefs.profiles = if (acts.isEmpty()) others else others + Corners.AppProfile(pkg, LinkedHashMap(acts))
        // the strips pick up the change straight away if this app is the one in front
        CornerController.appChanged()
        Corners.changed()
    }
}
