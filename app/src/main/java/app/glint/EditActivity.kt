package app.glint

import android.annotation.SuppressLint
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
        /** The tab last open, kept across a recreate. */
        private var savedTab = 0
        const val LOOK = 0
        const val BEHAVIOUR = 1
        const val FILTERS = 2
        /** @param tab the tab to open on; left out, the one last used */
        fun intent(c: Context, id: String, tab: Int = -1) =
            Intent(c, EditActivity::class.java).putExtra("id", id).putExtra("tab", tab)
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
    private var mutedSub: TextView? = null
    private var starredSub: TextView? = null
    private val pages = ArrayList<LinearLayout>()
    private val tabItems = ArrayList<TextView>()
    private lateinit var animRow: LinearLayout
    private var shownAnim = ""
    private lateinit var peopleCard: Card
    private lateinit var more: MoreColours
    private lateinit var speed: Triple<View, Slider, TextView>
    private lateinit var power: Triple<View, Slider, TextView>
    private var snoozeState: (() -> Unit)? = null
    private var mutesBox: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        g = Store.get(intent.getStringExtra("id")) ?: run { finish(); return }
        if (savedInstanceState == null) intent.getIntExtra("tab", -1).let { if (it >= 0) savedTab = it }
        build()
    }

    override fun onResume() {
        super.onResume()
        // the group's members or name may have changed while editing it
        if (!::g.isInitialized) return
        val now = Store.get(g.id) ?: run { discarded = true; finish(); return }
        g = now
        if (g.pkgs != shownPkgs || g.label != shownLabel) { recreate(); return }
        // picked from the full animation list
        if (g.animation != shownAnim) { fillAnims(); paintCards() }
        fillPeople()
        snoozeState?.invoke()
        fillMutes()
        phone.invalidate()
        // contact access may have been switched off in Settings meanwhile
        starredSub?.text = starredText()
    }

    /** What "Starred contacts only" is doing right now, including when it can't work. */
    private fun starredText(): CharSequence = tr(
        if (g.starredOnly && !hasContacts())
            "Paused: Glint can't read your contacts, so every message lights this glow. Tap to allow contact access."
        else "Only messages from contacts you starred light this glow.")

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
        top.addView(ui.back(this, ui.action("Remove", R.drawable.lc_trash_2) { confirmRemove() }, ui.user(g.label)))

        // header: name + live phone you can drag the glow on
        val head = ui.hbox().apply { setPadding(0, dp(6), 0, dp(20)) }
        val col = ui.vbox()
        sub = ui.dim("${tr(g.animation)} · ${g.edgeName()}", 13.5f)
        col.addView(sub)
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
        top.addView(tabBar(), lin(bottom = dp(10)))
        top.addView(ui.divider())
        val look = ui.vbox(); val behave = ui.vbox(); val filt = ui.vbox()
        pages.clear(); pages.add(look); pages.add(behave); pages.add(filt)
        for (pg in pages) root.addView(pg)

        if (g.group) {
            look.addView(ui.section("Apps in this group", "Edit", R.drawable.lc_pencil) { startActivity(GroupActivity.intent(this, g.id)) })
            val icons = ui.hbox().apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }
            for (p in g.pkgs.take(7)) icons.addView(ui.icon(p, 34).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10) })
            if (g.pkgs.size > 7) icons.addView(ui.dim("+${g.pkgs.size - 7}"))
            icons.addView(View(this), lin(0, 1, 1f))
            icons.addView(ui.lucide(R.drawable.lc_pencil, 18, C.DIM))
            icons.setOnClickListener { startActivity(GroupActivity.intent(this, g.id)) }
            look.addView(ui.card().add(icons))
        }

        // edge
        look.addView(ui.section("Edge"))
        edgeRow = ui.hbox()
        look.addView(edgeRow, lin(top = dp(2)))
        paintEdges()

        // colour
        look.addView(ui.section("Colour"))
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
        look.addView(sw)
        more = MoreColours(this, g.pkgs.firstOrNull(), { g.color }) { c ->
            g.color = c; commit(); paintSwatches(); minis.forEach { it.color = c }
        }
        look.addView(more.view, lin(top = dp(10)))
        paintSwatches()

        // people with a colour of their own
        look.addView(ui.section("People"))
        look.addView(ui.dim("Give someone their own colour, so you know it's them before you look.", 13.5f),
            lin(bottom = dp(12), start = dp(4), end = dp(4)))
        peopleCard = ui.card()
        look.addView(peopleCard)
        look.addView(ui.button("Add a person", primary = false, iconRes = R.drawable.lc_plus) {
            startActivity(PersonActivity.intent(this, g.id))
        }, lin(top = dp(12)))
        fillPeople()

        // animation
        look.addView(ui.section("Animation"))
        animRow = ui.hbox()
        look.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(animRow) })
        fillAnims()
        animDesc = ui.dim("", 13.5f)
        look.addView(animDesc, lin(top = dp(10), start = dp(4)))
        // each animation keeps its own speed and intensity, so switching between them loses nothing
        val now = g.tune(g.animation)
        speed = slider("Speed", Tune.SPEED.first, Tune.SPEED.last, now.speed, "%") { v -> tune { it.copy(speed = v) } }
        power = slider("Intensity", Tune.POWER.first, Tune.POWER.last, now.power, "%") { v -> tune { it.copy(power = v) } }
        look.addView(ui.card().add(speed.first).add(power.first), lin(top = dp(12)))
        paintCards()

        // when it may light
        behave.addView(ui.section("When it glows"))
        behave.addView(hoursCard(g) { commit(); GlowController.moment() })
        val (snoozeItem, snoozeRefresh) = snoozeRow(g)
        snoozeState = snoozeRefresh
        behave.addView(ui.card().add(snoozeItem), lin(top = dp(12)))

        // priority
        behave.addView(ui.section("Priority"))
        val priorityToggle = Toggle(this).apply { desc = tr("Priority glow"); showState(g.priority) }
        val priorityRow = ui.item(R.drawable.lc_sun, "Priority glow",
            "Wake the screen for this glow when “Wake only for priority glows” is on.", priorityToggle)
        priorityToggle.onChange = { g.priority = it; commit() }
        priorityRow.setOnClickListener { priorityToggle.performClick() }
        behave.addView(ui.card().add(priorityRow))

        // filters: what this glow may light up for
        filt.addView(ui.section("Filters"))
        val filters = ui.card()
        filters.add(ui.note(ui.user(tr("Rules for this glow alone. Anything they turn away never glows, but still arrives in the app's own notifications."))))
        val starredToggle = Toggle(this).apply { desc = tr("Starred contacts only"); showState(g.starredOnly) }
        val starredRow = ui.item(R.drawable.lc_star, "Starred contacts only", starredText(), starredToggle)
        starredSub = starredRow.findViewWithTag("sub")
        starredToggle.onChange = { on ->
            when {
                !on -> { g.starredOnly = false; commit() }
                hasContacts() -> { g.starredOnly = true; commit() }
                else -> askContacts(starredToggle)
            }
            starredSub?.text = starredText()
        }
        // on but paused for lack of access: a tap on the row asks again instead of switching it off
        starredRow.setOnClickListener {
            if (g.starredOnly && !hasContacts()) askContacts(starredToggle) else starredToggle.performClick()
        }
        filters.add(starredRow)
        val otpToggle = Toggle(this).apply { desc = tr("Skip codes & verification"); showState(g.skipOtp) }
        val otpRow = ui.item(R.drawable.lc_shield_check, "Skip codes & verification",
            "One-time codes and \"verify your account\" messages stay silent.", otpToggle)
        otpToggle.onChange = { g.skipOtp = it; commit() }
        otpRow.setOnClickListener { otpToggle.performClick() }
        filters.add(otpRow)
        mutedSub = null
        val mutedRow = ui.item(R.drawable.lc_x, "Muted words", mutedSummary(), ui.chevron()) { editMuted() }
        mutedSub = mutedRow.findViewWithTag("sub")
        filters.add(mutedRow)
        filt.addView(filters)
        mutesBox = ui.vbox().also { filt.addView(it) }
        fillMutes()

        // shape
        look.addView(ui.section("Shape"))
        val (pr, ps, pv) = slider("Position", 0, 100, (g.position * 100).toInt(), "%") { g.position = it / 100f }
        posSlider = ps; posValue = pv
        val shape = ui.card()
        shape.add(pr)
        shape.add(slider("Length", 5, 90, (g.length * 100).toInt(), "%") { g.length = it / 100f }.first)
        shape.add(slider("Thickness", 2, 16, g.thickness, " dp") { g.thickness = it }.first)
        shape.add(slider("Bloom", 0, 40, g.bloom, " dp") { g.bloom = it }.first)
        look.addView(shape)
        if (Store.all().size > 1) look.addView(ui.button("Copy this look to other glows", primary = false, iconRes = R.drawable.lc_copy) {
            commit()
            startActivity(CopyLookActivity.intent(this, g.id))
        }, lin(top = dp(12)))

        // banners
        behave.addView(ui.section("Only on the edge"))
        val who = if (g.group) tr("These apps") else g.label
        val banners = ui.card()
        banners.add(ui.note(ui.user(trf("%s may still pop a banner at the top. That's Android's decision, not Glint's. To keep just the glow, open the notification settings and switch off pop-ups (on Samsung: \"Show as pop-up\"), or set it to Silent. Glint still receives silent notifications.", who))))
        for (p in g.pkgs) {
            val label = if (g.group) ui.user(Apps.label(p)) else "Open notification settings"
            banners.add(ui.item(R.drawable.lc_bell, label, "Its categories show up here once it has sent something.",
                ui.lucide(R.drawable.lc_external_link, 18, C.DIM)) { openNotifSettings(p) })
        }
        behave.addView(banners)

        root.addView(ui.button("Try it on this phone", iconRes = R.drawable.lc_smartphone) {
            if (!GlowController.ready()) startActivity(Intent(this, PermissionsActivity::class.java))
            else GlowController.test(g.id)
        }, lin(top = dp(30)))
        root.addView(ui.button("Done", primary = false, iconRes = R.drawable.lc_check) { finish() }, lin(top = dp(12)))
        scaffold(root, header = top)
        showPage(savedTab.coerceIn(0, 2))
    }

    private fun tune(change: (Tune) -> Tune) {
        val t = change(g.tune(g.animation))
        if (t == Tune.NORMAL) g.tuning.remove(g.animation) else g.tuning[g.animation] = t
    }

    private fun paintTuning() {
        if (!::power.isInitialized) return
        val t = g.tune(g.animation)
        speed.second.showValue(t.speed); speed.third.text = trf("%d%%", t.speed)
        power.second.showValue(t.power); power.third.text = trf("%d%%", t.power)
    }

    /** Look · Behaviour · Filters, pinned under the phone. */
    private fun tabBar(): View {
        val bar = ui.hbox().apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply { cornerRadius = dpf(24f); setColor(C.SURFACE) }
        }
        tabItems.clear()
        listOf("Look", "Behaviour", "Filters").forEachIndexed { i, name ->
            val t = ui.text(tr(name), 14.5f, C.DIM, F.medium).apply {
                gravity = android.view.Gravity.CENTER
                minHeight = dp(44)
                setOnClickListener { showPage(i) }
            }
            tabItems.add(t)
            bar.addView(t, lin(0, WRAP, 1f))
        }
        return bar
    }

    private fun showPage(i: Int) {
        savedTab = i
        pages.forEachIndexed { k, p -> p.visibility = if (k == i) View.VISIBLE else View.GONE }
        tabItems.forEachIndexed { k, t ->
            val on = k == i
            t.setTextColor(if (on) C.INK else C.DIM)
            t.typeface = if (on) F.semibold else F.medium
            t.background = if (on) GradientDrawable().apply { cornerRadius = dpf(20f); setColor(C.TEXT) } else null
            t.isSelected = on
            t.contentDescription = trf("%1\$s, tab %2\$d of %3\$d", t.text, k + 1, tabItems.size) + if (on) ", " + tr("selected") else ""
        }
    }

    /** Chats muted from the panel, each with a way to end it early. */
    private fun fillMutes() {
        val box = mutesBox ?: return
        box.removeAllViews()
        val mutes = ChatMutes.of(g.id)
        if (mutes.isEmpty()) return
        box.addView(ui.section("Muted chats"))
        val card = ui.card()
        for (m in mutes) card.add(ui.item(R.drawable.lc_volume_off, ui.user(m.name),
            ui.user(trf("Until %s. Tap to unmute.", SettingsActions.whenAt(this, m.until)))) {
            ChatMutes.end(g.id, m.name); Haptics.click(this); fillMutes(); EdgeListener.rescan()
        })
        box.addView(card)
    }

    private fun fillPeople() {
        peopleCard.clearRows()
        peopleCard.visibility = if (g.people.isEmpty()) View.GONE else View.VISIBLE
        for (p in g.people) peopleCard.add(ui.item(null, ui.user(p.name), ui.user(p.summary()), ui.chevron(), leading = ui.personDot(p)) {
            startActivity(PersonActivity.intent(this, g.id, p.name))
        })
    }

    /** The chosen animation first, then five more, then a tile that opens all of them. */
    private fun fillAnims() {
        shownAnim = g.animation
        animRow.removeAllViews(); animCards.clear(); minis.clear()
        val show = (listOf(g.animation) + Anims.ALL.filter { it != g.animation }).take(6)
        for (a in show) {
            val card = FrameLayout(this)
            val mini = MiniAnimView(this, a, g.color)
            minis.add(mini)
            card.addView(mini, FrameLayout.LayoutParams(MATCH, MATCH))
            card.addView(ui.text(tr(a), 12f, D.DIM, F.medium).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL or android.view.Gravity.BOTTOM
                setPadding(0, 0, 0, dp(8))
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            card.contentDescription = tr(a)
            card.setOnClickListener { g.animation = a; shownAnim = a; commit(); paintCards() }
            animCards.add(a to card)
            animRow.addView(card, lin(dp(88), dp(64), end = dp(8)))
        }
        val all = ui.vbox().apply {
            gravity = android.view.Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dpf(14f); setColor(C.SURFACE); setStroke(dp(1), C.LINE) }
            addView(ui.lucide(R.drawable.lc_grid, 18, C.TEXT))
            addView(ui.text(trf("See all %d", Anims.ALL.size), 12.5f, C.TEXT, F.medium).apply {
                setPadding(0, dp(4), 0, 0); gravity = android.view.Gravity.CENTER
            }, lin(MATCH, WRAP))
            contentDescription = trf("See all %d animations", Anims.ALL.size)
            setOnClickListener { commit(); startActivity(AnimPickerActivity.intent(this@EditActivity, g.id)) }
        }
        animRow.addView(all, lin(dp(88), dp(64)))
    }

    private fun slider(title: String, min: Int, max: Int, value: Int, unit: String, onSet: (Int) -> Unit): Triple<View, Slider, TextView> {
        val box = ui.vbox().apply { setPadding(dp(16), dp(14), dp(16), dp(6)) }
        val top = ui.hbox()
        top.addView(ui.text(tr(title), 15.5f, C.TEXT, F.medium), lin(0, WRAP, 1f))
        val v = ui.text("$value$unit", 14f, C.DIM, F.medium)
        top.addView(v)
        box.addView(top)
        val s = Slider(this, min, max, value)
        s.desc = tr(title)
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
        if (::more.isInitialized) more.refresh()
        swatches.forEachIndexed { i, v ->
            val col = GlowPalette.swatches[i]
            val sel = col == g.color
            v.background = swatch(col, sel)
        }
    }

    private fun paintCards() {
        for ((a, card) in animCards) {
            val sel = a == g.animation
            card.background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                // a small dark screen, so the glow reads as light in either appearance
                setColor(D.SURFACE)
                setStroke(dp(if (sel) 2 else 1), if (sel) C.ACCENT else C.LINE_STRONG)
            }
        }
        animDesc.text = tr(Anims.DESC[g.animation] ?: "")
        paintTuning()
        for ((a, card) in animCards) card.isSelected = a == g.animation
    }

    private fun openNotifSettings(pkg: String) {
        val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
        runCatching { startActivity(i) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
        }
    }

    // ---------------------------------------------------------------- filters

    private fun hasContacts(): Boolean =
        checkSelfPermission(android.Manifest.permission.READ_CONTACTS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Asks for contact access so "Starred contacts only" can see the starred list. */
    private fun askContacts(toggle: Toggle) {
        Dialogs.builder(this)
            .setTitle(tr("Contacts access"))
            .setMessage(tr("Glint reads only the starred contacts' names and numbers to decide which messages glow. It never sends them anywhere and doesn't read anything else."))
            .setPositiveButton(tr("Allow")) { _, _ ->
                requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), 41)
                pendingStarred = toggle
            }
            .setNegativeButton(tr("Not now")) { _, _ -> toggle.showState(g.starredOnly) }
            .setOnCancelListener { toggle.showState(g.starredOnly) }
            .show()
    }

    private var pendingStarred: Toggle? = null

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 41) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        val toggle = pendingStarred
        pendingStarred = null
        if (granted) {
            Contacts.refresh()
            g.starredOnly = true
            commit()
            toggle?.showState(true)
        } else if (!g.starredOnly) toggle?.showState(false)
        starredSub?.text = starredText()
    }

    private fun mutedSummary(): String {
        val list = g.muted.filter { it.isNotBlank() }
        val joined = list.joinToString(" · ")
        return when {
            list.isEmpty() -> tr("Nothing muted")
            joined.length <= 40 -> joined
            else -> joined.take(38).trimEnd() + "…"
        }
    }

    /** Edits the words this glow never lights for: one per line. */
    private fun editMuted() {
        val input = EditText(this).apply {
            setText(g.muted.joinToString("\n"))
            setSingleLine(false)
            maxLines = 8
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            setSelection(text?.length ?: 0)
            setTextColor(C.TEXT)
            setHintTextColor(C.FAINT)
            typeface = F.body
            setTextSize(15.5f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(MATCH, dp(100))
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(C.BG)
                setStroke(dp(1), C.LINE_STRONG)
            }
        }
        Dialogs.builder(this)
            .setTitle(tr("Muted words"))
            .setMessage(tr("One word or phrase per line. A message containing any of them never lights this glow — useful for offers, OTP spam or group noise."))
            .setView(input)
            .setPositiveButton(tr("Save")) { _, _ ->
                g.muted = input.text?.toString()?.split('\n').orEmpty()
                    .map { it.trim() }.filter { it.isNotEmpty() }.distinct().toMutableList()
                mutedSub?.text = mutedSummary()
                commit()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun confirmRemove() {
        Dialogs.builder(this)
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
