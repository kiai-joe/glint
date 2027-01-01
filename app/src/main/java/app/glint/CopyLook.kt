package app.glint

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** The parts of a glow's look that can be copied to another. */
enum class LookPart(val title: String) {
    /** With its speed and intensity. */ ANIMATION("Animation"),
    /** Length, thickness and bloom. */ SIZE("Size"),
    EDGE("Edge"), COLOUR("Colour");

    companion object {
        fun copy(from: Glow, to: Glow, parts: Set<LookPart>) {
            if (ANIMATION in parts) {
                to.animation = from.animation
                val t = from.tune(from.animation)
                if (t == Tune.NORMAL) to.tuning.remove(from.animation) else to.tuning[from.animation] = t
            }
            if (SIZE in parts) { to.length = from.length; to.thickness = from.thickness; to.bloom = from.bloom }
            if (EDGE in parts) to.edge = from.edge
            if (COLOUR in parts) to.color = from.color
        }

        /** What a glow looks like now, to put back if the copy wasn't wanted. */
        fun snapshot(g: Glow): Glow = g.copy(tuning = HashMap(g.tuning))
        fun restore(g: Glow, was: Glow) {
            g.animation = was.animation; g.tuning = HashMap(was.tuning)
            g.length = was.length; g.thickness = was.thickness; g.bloom = was.bloom
            g.edge = was.edge; g.color = was.color
        }
    }
}

/** Gives other glows the look of this one. */
class CopyLookActivity : Page() {
    companion object {
        fun intent(c: Context, id: String) = Intent(c, CopyLookActivity::class.java).putExtra("id", id)
    }

    private lateinit var g: Glow
    private val parts = linkedSetOf(LookPart.ANIMATION, LookPart.SIZE)
    private val picked = LinkedHashSet<String>()
    private val checks = LinkedHashMap<String, Pair<CheckDot, View>>()
    private lateinit var go: TextView
    private lateinit var allButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        g = Store.get(intent.getStringExtra("id")) ?: run { finish(); return }
        savedInstanceState?.getStringArrayList("picked")?.let { picked.addAll(it) }
        savedInstanceState?.getStringArrayList("parts")?.let { p -> parts.clear(); parts.addAll(p.map { LookPart.valueOf(it) }) }
        build()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putStringArrayList("picked", ArrayList(picked))
        out.putStringArrayList("parts", ArrayList(parts.map { it.name }))
    }

    private fun build() {
        val root = ui.vbox()
        root.addView(ui.back(this, title = "Copy this look", size = 26f))

        val t = g.tune(g.animation)
        val col = ui.vbox().apply { setPadding(dp(14), 0, 0, 0) }
        col.addView(ui.text(ui.user(g.label), 16f, C.TEXT, F.semibold))
        col.addView(ui.dim(ui.user(if (t.speed == 100) tr(g.animation) else trf("%1\$s at %2\$d%% speed", tr(g.animation), t.speed)), 13.5f), lin(top = dp(4)))
        col.addView(ui.dim(ui.user(trf("%1\$d%% long, %2\$d dp thick, %3\$d dp bloom", (g.length * 100).toInt(), g.thickness, g.bloom)), 13.5f), lin(top = dp(2)))
        val head = ui.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(PhoneView(this@CopyLookActivity, interactive = false).apply {
                glows = listOf(g); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, lin(dp(52), dp(104)))
            addView(col, lin(0, WRAP, 1f))
        }
        root.addView(ui.card().apply { addView(head) }, lin(top = dp(12)))

        root.addView(ui.section("What to copy"))
        val row = ui.hbox()
        for (p in LookPart.values()) row.addView(ui.pill(p.title, false).apply {
            fun paint() {
                val on = p in parts
                setTextColor(if (on) C.INK else C.TEXT); isSelected = on
                (background as android.graphics.drawable.GradientDrawable).apply {
                    setColor(if (on) C.TEXT else C.SURFACE); setStroke(dp(1), if (on) C.TEXT else C.LINE)
                }
                contentDescription = tr(p.title) + if (on) ", " + tr("selected") else ""
            }
            setOnClickListener { if (!parts.remove(p)) parts.add(p); Haptics.click(context); paint(); update() }
            paint()
        }, lin(WRAP, dp(44), end = dp(8)))
        root.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        root.addView(ui.dim("Each glow keeps its own colour and edge unless you pick them.", 13f), lin(top = dp(10), start = dp(4)))

        val others = Store.all().filter { it.id != g.id }
        val top = ui.hbox().apply { gravity = Gravity.BOTTOM }
        top.addView(ui.section("Copy to"), lin(0, WRAP, 1f))
        allButton = ui.text("", 14f, C.ACCENT, F.medium).apply {
            gravity = Gravity.CENTER; minHeight = dp(44); setPadding(dp(12), 0, dp(6), 0)
            setOnClickListener {
                if (picked.size == others.size) picked.clear() else picked.addAll(others.map { it.id })
                update()
            }
        }
        top.addView(allButton)
        root.addView(top)
        val list = ui.card()
        for (o in others) {
            val dot = ui.check(false) as CheckDot
            val trail = ui.hbox().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(EdgeThumb(this@CopyLookActivity).apply { glow = o }, lin(dp(22), dp(38), end = dp(12)))
                addView(dot)
            }
            val r = ui.item(null, ui.user(o.label), ui.user(trf("%1\$s · %2\$s", tr(o.animation), o.edgeName())), trail,
                leading = ui.icon(o.pkgs.first(), 40)) {
                if (!picked.remove(o.id)) picked.add(o.id)
                update()
            }
            checks[o.id] = dot to r
            list.add(r)
        }
        picked.retainAll(checks.keys)
        root.addView(list)
        go = ui.button("Copy", iconRes = R.drawable.lc_copy) { copy() }
        scaffold(root, go)
        update()
    }

    private fun update() {
        for ((id, v) in checks) {
            val on = id in picked
            v.first.checked = on
            v.second.isSelected = on
        }
        allButton.text = tr(if (picked.size == checks.size && picked.isNotEmpty()) "Clear selection" else "Select all")
        ui.setButtonEnabled(go, picked.isNotEmpty() && parts.isNotEmpty(), when (picked.size) {
            0 -> tr("Choose glows")
            1 -> tr("Copy to 1 glow")
            else -> trf("Copy to %d glows", picked.size)
        })
    }

    private fun copy() {
        val targets = picked.mapNotNull { Store.get(it) }
        val was = targets.associate { it.id to LookPart.snapshot(it) }
        for (o in targets) { LookPart.copy(g, o, parts); Store.save(o); GlowController.glowChanged(o.id) }
        Dialogs.builder(this)
            .setTitle(if (targets.size == 1) tr("Copied to 1 glow") else trf("Copied to %d glows", targets.size))
            .setMessage(tr("They have the new look now. Undo puts back what they had."))
            .setPositiveButton(tr("Done")) { _, _ -> finish() }
            .setNegativeButton(tr("Undo")) { _, _ ->
                for ((id, old) in was) Store.get(id)?.let { LookPart.restore(it, old); Store.save(it); GlowController.glowChanged(id) }
                recreate()
            }
            .setCancelable(false)
            .show()
    }
}
