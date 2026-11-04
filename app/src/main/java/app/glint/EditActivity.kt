package app.glint

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

class EditActivity : Page() {
    companion object {
        fun intent(c: Context, id: String) = Intent(c, EditActivity::class.java).putExtra("id", id)
    }

    private lateinit var g: Glow
    private var discarded = false
    private var shownPkgs: List<String> = emptyList()
    private var shownLabel = ""
    private lateinit var phone: PhoneView
    private lateinit var sub: TextView
    private val animCards = ArrayList<Pair<String, FrameLayout>>()
    private val minis = ArrayList<MiniAnimView>()
    private val swatches = ArrayList<View>()
    private lateinit var animDesc: TextView
    private lateinit var edgeRow: LinearLayout
    private lateinit var posSlider: Slider
    private lateinit var posValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        g = Store.get(intent.getStringExtra("id")) ?: run { finish(); return }
        build()
    }

    override fun onResume() {
        super.onResume()
        // the group's members or name may have changed while editing it
        if (!::g.isInitialized) return
        val now = Store.get(g.id) ?: run { discarded = true; finish(); return }
        g = now
        if (g.pkgs != shownPkgs || g.label != shownLabel) recreate()
    }

    override fun onPause() {
        super.onPause()
        // a drag can be interrupted without a release, so save whatever is on screen
        if (::phone.isInitialized && !discarded) commit()
    }

    /** Live preview while a slider moves: the glow on the phone and on screen update, nothing is written yet. */
    private fun preview() {
        GlowController.glowChanged(g.id)
        phone.invalidate()
    }

    private fun commit() {
        if (discarded || Store.get(g.id) !== g) return
        Store.save(g)
        GlowController.glowChanged(g.id)
        sub.text = trf("%s · %s", tr(g.animation), g.edgeName())
        phone.invalidate()
    }

    private fun build() {
        shownPkgs = g.pkgs.toList()
        shownLabel = g.label
        val root = ui.vbox()
        // back row, name and the live phone stay pinned while the settings scroll under them
        val top = ui.vbox()
        top.addView(ui.back(this, ui.action("Remove", R.drawable.lc_trash_2) { confirmRemove() }))

        // header: name + live phone you can drag the glow on
        val head = ui.hbox().apply { setPadding(0, dp(6), 0, dp(20)) }
        val col = ui.vbox()
        col.addView(ui.display(ui.user(g.label), 38f))
        sub = ui.dim("${tr(g.animation)} · ${g.edgeName()}", 13.5f)
        col.addView(sub, lin(top = dp(6)))
        col.addView(ui.dim("Drag the glow on the phone, or tap another edge.", 13.5f), lin(top = dp(4)))
        head.addView(col, lin(0, WRAP, 1f, end = dp(12)))
        phone = PhoneView(this, interactive = true)
        phone.glows = listOf(g)
        phone.onPlace = { edge, pos ->
            val edgeChanged = edge != g.edge
            g.edge = edge; g.position = pos
            preview()
            if (edgeChanged) paintEdges()
            posSlider.showValue((pos * 100).toInt()); posValue.text = trf("%d%%", (pos * 100).toInt())
        }
        phone.onPlaced = { commit() }
        head.addView(phone, lin(dp(112), dp(224)))
        top.addView(head)
        top.addView(ui.divider())

        if (g.group) {
            root.addView(ui.section("Apps in this group", "Edit", R.drawable.lc_pencil) { startActivity(GroupActivity.intent(this, g.id)) })
            val icons = ui.hbox().apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }
            for (p in g.pkgs.take(7)) icons.addView(ui.icon(p, 34).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10) })
            if (g.pkgs.size > 7) icons.addView(ui.dim("+${g.pkgs.size - 7}"))
            icons.addView(View(this), lin(0, 1, 1f))
            icons.addView(ui.lucide(R.drawable.lc_pencil, 18, C.DIM))
            icons.setOnClickListener { startActivity(GroupActivity.intent(this, g.id)) }
            root.addView(ui.card().add(icons))
        }

        // edge
        root.addView(ui.section("Edge"))
        edgeRow = ui.hbox()
        root.addView(edgeRow, lin(top = dp(2)))
        paintEdges()

        // colour
        root.addView(ui.section("Colour"))
        // two rows of six, each swatch named
        val sw = ui.vbox().apply {
            setPadding(dp(6), dp(12), dp(6), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dpf(22f); setColor(C.SURFACE) }
        }
        var line = ui.hbox()
        GlowPalette.swatches.forEachIndexed { i, col2 ->
            if (i % 6 == 0) { line = ui.hbox(); sw.addView(line) }
            val cell = ui.vbox().apply { gravity = android.view.Gravity.CENTER_HORIZONTAL; setPadding(0, dp(2), 0, dp(6)) }
            val v = View(this)
            v.contentDescription = GlowPalette.names[i]
            val pick = { g.color = col2; commit(); paintSwatches(); minis.forEach { it.color = col2 } }
            cell.setOnClickListener { pick() }
            swatches.add(v)
            cell.addView(v, lin(dp(40), dp(40)))
            cell.addView(ui.text(tr(GlowPalette.names[i]), 11f, C.DIM, F.medium).apply {
                gravity = android.view.Gravity.CENTER; isSingleLine = true
            }, lin(MATCH, WRAP, top = dp(4)))
            line.addView(cell, lin(0, WRAP, 1f))
        }
        root.addView(sw)
        paintSwatches()

        // animation
        root.addView(ui.section("Animation"))
        val cards = ui.hbox()
        for (a in Anims.ALL) {
            val card = FrameLayout(this)
            val mini = MiniAnimView(this, a, g.color)
            minis.add(mini)
            card.addView(mini, FrameLayout.LayoutParams(MATCH, MATCH))
            card.addView(ui.text(tr(a), 12f, C.DIM, F.medium).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL or android.view.Gravity.BOTTOM
                setPadding(0, 0, 0, dp(8))
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            card.setOnClickListener { g.animation = a; commit(); paintCards() }
            animCards.add(a to card)
            cards.addView(card, lin(dp(88), dp(64), end = dp(8)))
        }
        root.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(cards) })
        animDesc = ui.dim("", 13.5f)
        root.addView(animDesc, lin(top = dp(10), start = dp(4)))
        paintCards()

        // shape
        root.addView(ui.section("Shape"))
        val (pr, ps, pv) = slider("Position", 0, 100, (g.position * 100).toInt(), "%") { g.position = it / 100f }
        posSlider = ps; posValue = pv
        val shape = ui.card()
        shape.add(pr)
        shape.add(slider("Length", 5, 90, (g.length * 100).toInt(), "%") { g.length = it / 100f }.first)
        shape.add(slider("Thickness", 2, 16, g.thickness, " dp") { g.thickness = it }.first)
        shape.add(slider("Bloom", 0, 40, g.bloom, " dp") { g.bloom = it }.first)
        root.addView(shape)

        // banners
        root.addView(ui.section("Only on the edge"))
        val who = if (g.group) tr("These apps") else g.label
        val banners = ui.card()
        banners.add(ui.note(ui.user(trf("%s may still pop a banner at the top. That's Android's decision, not Glint's. To keep just the glow, open the notification settings and switch off pop-ups (on Samsung: \"Show as pop-up\"), or set it to Silent. Glint still receives silent notifications.", who))))
        for (p in g.pkgs) {
            val label = if (g.group) ui.user(Apps.label(p)) else "Open notification settings"
            banners.add(ui.item(R.drawable.lc_bell, label, "Its categories show up here once it has sent something.",
                ui.lucide(R.drawable.lc_external_link, 18, C.DIM)) { openNotifSettings(p) })
        }
        root.addView(banners)

        root.addView(ui.button("Try it on this phone", iconRes = R.drawable.lc_smartphone) {
            if (!GlowController.ready()) startActivity(Intent(this, PermissionsActivity::class.java))
            else GlowController.test(g.id)
        }, lin(top = dp(30)))
        root.addView(ui.button("Done", primary = false, iconRes = R.drawable.lc_check) { finish() }, lin(top = dp(12)))
        scaffold(root, header = top)
    }

    private fun slider(title: String, min: Int, max: Int, value: Int, unit: String, onSet: (Int) -> Unit): Triple<View, Slider, TextView> {
        val box = ui.vbox().apply { setPadding(dp(16), dp(14), dp(16), dp(6)) }
        val top = ui.hbox()
        top.addView(ui.text(tr(title), 15.5f, C.TEXT, F.medium), lin(0, WRAP, 1f))
        val v = ui.text("$value$unit", 14f, C.DIM, F.medium)
        top.addView(v)
        box.addView(top)
        val s = Slider(this, min, max, value)
        // move: update the glow live; let go: save
        s.onChange = { v.text = trf("%d%s", it, unit); onSet(it); preview() }
        s.onRelease = { onSet(it); commit() }
        box.addView(s, lin(top = dp(4)))
        return Triple(box, s, v)
    }

    private fun paintEdges() {
        edgeRow.removeAllViews()
        Glow.EDGES.forEachIndexed { i, n ->
            val p = ui.pill(n, i == g.edge)
            p.setOnClickListener { g.edge = i; commit(); paintEdges() }
            edgeRow.addView(p, lin(WRAP, dp(40), end = dp(10)))
        }
    }

    private fun paintSwatches() {
        swatches.forEachIndexed { i, v ->
            val col = GlowPalette.swatches[i]
            val sel = col == g.color
            v.background = android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0); if (sel) setStroke(dp(2), C.TEXT)
                },
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col) }
            )).apply {
                val inset = if (sel) dp(5) else dp(3)
                setLayerGravity(0, android.view.Gravity.CENTER); setLayerSize(0, dp(36), dp(36))
                setLayerGravity(1, android.view.Gravity.CENTER); setLayerSize(1, dp(36) - 2 * inset, dp(36) - 2 * inset)
            }
        }
    }

    private fun paintCards() {
        for ((a, card) in animCards) {
            val sel = a == g.animation
            card.background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(C.SURFACE)
                setStroke(dp(if (sel) 2 else 1), if (sel) C.TEXT else C.LINE)
            }
        }
        animDesc.text = tr(Anims.DESC[g.animation] ?: "")
    }

    private fun openNotifSettings(pkg: String) {
        val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
        runCatching { startActivity(i) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
        }
    }

    private fun confirmRemove() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(trf("Remove %s?", g.label))
            .setMessage(tr(if (g.group) "The group and its glow go away. The apps themselves stay on your phone." else "Its glow goes away. You can add it again any time."))
            .setPositiveButton(tr("Remove")) { _, _ ->
                discarded = true
                Store.remove(g.id)
                GlowController.glowChanged(g.id)
                finish()
            }
            .setNegativeButton(tr("Keep"), null)
            .show()
    }
}
