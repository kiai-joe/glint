package app.glint

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

// ======================================================================= edit one corner

class CornerEditActivity : Page() {
    companion object {
        private const val REQ_CONTACT = 41
        fun intent(c: Context, id: Int) = Intent(c, CornerEditActivity::class.java).putExtra("id", id)
    }

    private var id = 0
    private val corner get() = Corners.get(id)
    private lateinit var body: LinearLayout
    private val changed: () -> Unit = { runOnUiThread { if (!sliding) render() } }
    private var sliding = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getIntExtra("id", 0).coerceIn(0, 3)
        body = ui.vbox()
        scaffold(body)
    }

    override fun onResume() {
        super.onResume()
        Corners.addListener(changed)
        render()
    }

    override fun onPause() {
        Corners.removeListener(changed)
        super.onPause()
    }

    private fun save(c: Corners.Corner) = Corners.save(c)

    private fun render() {
        val c = corner
        body.removeAllViews()
        val use = Toggle(this).apply { desc = tr("Use this corner") }
        use.showState(c.enabled)
        use.onChange = { save(corner.copy(enabled = it)) }
        body.addView(ui.back(this, use, tr(Corners.name(id))))
        if (!CornerPrefs.on) body.addView(ui.dim("Corners are off. Turn them on in the Corners tab to use this one.", 14f), lin(top = dp(6)))

        val phone = CornerPhoneView(this).apply { lit = setOf(id) }
        val pw = (resources.displayMetrics.widthPixels * 0.2f).toInt()
        body.addView(phone, lin(pw, (pw * 1.85f).toInt(), top = dp(18)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        // what the swipe controls
        body.addView(ui.section("What it controls"))
        val acts = ui.card()
        for (a in Corners.Act.values()) {
            val dot = ui.check(a == c.act)
            val title: CharSequence = if (a.glint) android.text.SpannableStringBuilder(tr(a.title)).apply {
                append("  ")
                val s = length
                append("GLINT")
                setSpan(android.text.style.ForegroundColorSpan(C.ACCENT), s, length, 0)
                setSpan(android.text.style.RelativeSizeSpan(0.7f), s, length, 0)
            } else a.title
            // say on the action itself what it still needs, not only in the warning card
            val miss = CornerActions.missing(a, this)
            val sub = if (miss == null) tr(a.sub)
                else tr(a.sub) + "\n" + trf("Needs %s", tr(CornerActions.permissionTitle(miss)))
            val row = ui.item(cornerIcon(a.icon), title, sub, dot) {
                if (a == corner.act) return@item
                save(fixGestures(corner.copy(act = a), a))
            }
            if (miss != null) row.findViewWithTag<TextView>("sub")?.let { warnTail(it) }
            acts.add(row)
        }
        body.addView(acts)
        extra(c)

        // gestures
        body.addView(ui.section("Gestures"))
        val g = ui.card()
        g.add(toggleItem(null, "Swipe in", trf("Opens %s", tr(c.act.title).lowercase(L.locale())), "Swipes are ignored on this corner",
            read = { corner.swipe }, write = { save(corner.copy(swipe = it)) }))
        g.add(gestureRow("Tap", c.tap) { save(corner.copy(tap = it)) })
        g.add(gestureRow("Double-tap", c.doubleTap) { save(corner.copy(doubleTap = it)) })
        g.add(gestureRow("Hold", c.hold) { save(corner.copy(hold = it)) })
        g.add(gestureRow("Swipe up", c.swipeUp) { save(corner.copy(swipeUp = it)) })
        g.add(gestureRow("Swipe down", c.swipeDown) { save(corner.copy(swipeDown = it)) })
        g.add(ui.note("Each gesture can open this swipe action, another ruler or picker, toggle brightness or volume, or run any tool."))
        body.addView(g)

        // where it sits
        body.addView(ui.section("Where it sits"))
        val w = ui.card()
        val fromWhat = if (Corners.isTop(id)) "Distance from the top" else "Distance from the bottom"
        w.add(slider(fromWhat, 0, 45, (c.offset * 100).toInt(), { "$it%" }) { save(corner.copy(offset = it / 100f)) })
        w.add(slider("Length", 2, 25, (c.length * 100).toInt(), { "$it%" }) { save(corner.copy(length = it / 100f)) })
        w.add(slider("Width", 6, 48, c.width, { trf("%d dp", it) }) { save(corner.copy(width = it)) })
        w.add(slider("Distance from the edge", 0, 60, c.inset, { trf("%d dp", it) }) { save(corner.copy(inset = it, tested = 0)) })
        w.add(ui.note("If swiping here opens Back instead, move it a little away from the edge, or use Calibrate corners."))
        val other = if (Corners.isTop(id)) id + 2 else id - 2
        val atTop = Corners.isTop(id)
        w.add(ui.item(R.drawable.lc_layers,
            if (atTop) "Place at the bottom" else "Place at the top",
            trf("Moves this setup to %s and swaps with the corner there.", tr(Corners.name(other)))) {
            Corners.saveAll(Corners.swap(Corners.all(), id, other))
            id = other
            render()
        })
        w.add(ui.item(R.drawable.lc_copy, "Copy this corner to…",
            "Apply this setup to one or more of the other corners.") { copyDialog(c) })
        body.addView(w)

        overlapWarning(c)?.let { msg ->
            body.addView(ui.vbox().apply {
                background = GradientDrawable().apply { cornerRadius = dpf(18f); setColor(0x14F2B36B); setStroke(dp(1), 0x40F2B36B) }
                setPadding(dp(16), dp(14), dp(16), dp(14))
                addView(ui.text(msg, 13.5f, C.TEXT))
            }, lin(top = dp(14)))
        }

        body.addView(ui.button("Reset this corner", primary = false) {
            Corners.reset(id)
        }, lin(top = dp(22)))
    }

    private fun slider(title: String, min: Int, max: Int, value: Int, f: (Int) -> String, set: (Int) -> Unit): View =
        sliderItem(null, title, min, max, value, f, onMove = { sliding = true }) { sliding = false; set(it) }

    /** Multi-choice dialog to copy this corner's setup to other corners. */
    private fun copyDialog(c: Corners.Corner) {
        val targets = Corners.IDS.filter { it != c.id }
        val picked = BooleanArray(targets.size)
        val box = ui.vbox().apply {
            background = GradientDrawable().apply { cornerRadius = dpf(18f); setColor(C.BG); setStroke(dp(1), C.LINE) }
        }
        targets.forEachIndexed { i, id ->
            val t = Toggle(this).apply { desc = tr(Corners.name(id)) }
            t.showState(false)
            t.onChange = { picked[i] = it }
            box.addView(ui.item(null, tr(Corners.name(id)), null, t))
        }
        Dialogs.builder(this)
            .setTitle(tr("Copy this corner to…"))
            .setView(box)
            .setPositiveButton(tr("Copy")) { d, _ ->
                val set = targets.filterIndexed { i, _ -> picked[i] }.toSet()
                d.dismiss()
                if (set.isNotEmpty()) {
                    Corners.saveAll(Corners.copyTo(Corners.all(), c.id, set))
                    render()
                }
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    /** The box under the list: apps, tools or contacts for picker actions; a note for others. */
    private fun extra(c: Corners.Corner) {
        when (c.act) {
            Corners.Act.APPS, Corners.Act.TOOLS -> {
                val apps = c.act == Corners.Act.APPS
                val n = if (apps) c.apps.size else c.tools.size
                val card = ui.card()
                val strip = ui.hbox().apply { setPadding(dp(16), 0, dp(16), dp(16)) }
                if (apps) c.apps.filter { Apps.installed(it) }.take(7).forEach { strip.addView(ui.icon(it, 34), lin(dp(34), dp(34), end = dp(8))) }
                else c.tools.mapNotNull { Corners.Tool.of(it) }.take(8).forEach {
                    strip.addView(ui.lucide(cornerIcon(it.icon), 20), lin(dp(20), dp(20), end = dp(14)))
                }
                val count = ui.text(n.toString(), 14f, C.DIM, F.medium).apply { setPadding(0, 0, dp(6), 0) }
                val row = ui.item(null, if (apps) "Apps on this corner" else "Tools on this corner",
                    if (n == 0) (if (apps) "None chosen yet. Tap to add apps." else "None chosen yet. Tap to add tools.") else null,
                    ui.hbox().apply { addView(count); addView(ui.chevron()) }) {
                    startActivity(CornerChooseActivity.intent(this, if (apps) CornerChooseActivity.APPS else CornerChooseActivity.TOOLS, id))
                }
                card.addView(row)
                if (n > 0) card.addView(strip)
                body.addView(card, lin(top = dp(12)))
            }
            Corners.Act.SPEED -> {
                val card = ui.card()
                card.add(ui.item(null, "Contacts on this corner", trf("%d of %d", c.contacts.size, Corners.MAX_CONTACTS)))
                c.contacts.forEachIndexed { i, p ->
                    val lead = TextView(this).apply {
                        text = initialsOf(p.name); gravity = Gravity.CENTER; setTextColor(C.TEXT); typeface = F.semibold; textSize = 13f
                        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(C.SURFACE_HI) }
                        layoutParams = lin(dp(36), dp(36))
                    }
                    card.add(ui.item(null, ui.user(p.name), p.number,
                        ui.action("Remove", R.drawable.lc_minus) { save(corner.copy(contacts = corner.contacts.filterIndexed { j, _ -> j != i })) },
                        leading = lead))
                }
                if (c.contacts.size < Corners.MAX_CONTACTS) card.add(ui.vbox().apply {
                    setPadding(dp(16), dp(12), dp(16), dp(16))
                    addView(ui.button("Add contact", primary = false, iconRes = R.drawable.lc_plus) {
                        val i = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                        runCatching { @Suppress("DEPRECATION") startActivityForResult(i, REQ_CONTACT) }
                    })
                    addView(ui.dim("Lifting on a contact opens your phone app with their number ready. Tap call to dial.", 12.5f), lin(top = dp(10)))
                })
                body.addView(card, lin(top = dp(12)))
            }
            Corners.Act.PROFILE -> {
                val card = ui.card()
                card.add(ui.note("Slide to a recent app or an app pair you saved, lift to open it. Recent apps need usage access."))
                val pairs = CornerPrefs.appPairs
                pairs.forEachIndexed { i, pair ->
                    card.add(ui.item(R.drawable.lc_layers, Apps.label(pair.first) + " + " + Apps.label(pair.second),
                        tr("Opens both apps together"),
                        ui.action("", R.drawable.lc_minus) {
                            CornerPrefs.appPairs = pairs.filterIndexed { j, _ -> j != i }
                            render()
                        }.apply { contentDescription = tr("Remove") }))
                }
                if (pairs.size < 6) card.add(ui.vbox().apply {
                    setPadding(dp(16), dp(12), dp(16), dp(16))
                    addView(ui.button("Add app pair", primary = false, iconRes = R.drawable.lc_plus) { addPairDialog() })
                    addView(ui.dim("Pick two apps to open side by side. Android decides if it can split the screen.", 12.5f), lin(top = dp(10)))
                })
                if (!Quiet.hasAccess(this)) card.add(ui.item(R.drawable.lc_shield_check, "Allow usage access",
                    "Recent apps stay hidden without it.", ui.chevron()) {
                    runCatching { startActivity(Quiet.settingsIntent()) }
                })
                body.addView(card, lin(top = dp(12)))
            }
            else -> {
                val note = when (c.act) {
                    Corners.Act.BRIGHTNESS -> if (CornerPrefs.extraDim)
                        "Past 0, Glint lays a dark layer over the screen. Slide back above 0 and it lifts. Turn it off under Corners › Extra dim."
                        else "Extra dim is off, so brightness stops at 0."
                    Corners.Act.GLOWS -> "Shows the apps that are glowing right now. Lift on one to read and reply, the same as tapping its glow."
                    Corners.Act.QUIET -> "Off, 15 minutes up to 4 hours, or until 7:00 tomorrow. Glows come back on their own."
                    Corners.Act.TIMER -> "Lift to start a timer in your clock app. Glint doesn't run the timer itself."
                    else -> null
                }
                val card = ui.card()
                if (note != null) card.add(ui.note(note))
                val missing = CornerActions.needsFor(c).filter { !CornerActions.granted(it, this) }
                for (need in missing) {
                    val (title, sub) = when (need) {
                        "settings" -> "Allow Modify system settings" to "Android only lets apps change brightness, screen timeout and auto-rotate with this."
                        "access" -> "Allow accessibility service" to "Needed for screen off, power menu, screenshot and the notification shade. Window-type checks only."
                        "usage" -> "Allow usage access" to "Needed to tell which app is open, for app profiles and recent apps."
                        else -> "Works best with Do Not Disturb access" to "While Do Not Disturb is on, Android only lets apps with this access change this volume."
                    }
                    card.add(ui.item(R.drawable.lc_shield_check, tr(title), tr(sub), ui.chevron()) {
                        runCatching { startActivity(permissionIntent(need)) }
                    })
                }
                if (card.childCount > 0) body.addView(card, lin(top = dp(12)))
            }
        }
    }

    private fun permissionIntent(need: String): Intent = when (need) {
        "settings" -> CornerActions.writeSettingsIntent(this)
        "access" -> Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
        "usage" -> Quiet.settingsIntent()
        else -> CornerActions.dndIntent()
    }

    /** Two-step chooser from installed launcher apps to save an app pair. */
    private fun addPairDialog() {
        val list = Apps.launchable()
        if (list.size < 2) {
            android.widget.Toast.makeText(this, tr("Not enough apps to make a pair"), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val names = list.map { it.label }.toTypedArray()
        fun pick(title: String, skip: String?, done: (String) -> Unit) {
            val idx = list.mapIndexedNotNull { i, info -> if (info.pkg != skip) i else null }
            Dialogs.builder(this)
                .setTitle(tr(title))
                .setSingleChoiceItems(idx.map { names[it] }.toTypedArray(), -1) { d, which ->
                    d.dismiss(); done(list[idx[which]].pkg)
                }
                .setNegativeButton(tr("Cancel"), null)
                .show()
        }
        pick("First app", null) { first ->
            pick("Second app", first) { second ->
                val pair = Corners.AppPair(first, second)
                val pairs = CornerPrefs.appPairs
                val key = listOf(first, second).sorted().joinToString("|")
                if (pairs.none { listOf(it.first, it.second).sorted().joinToString("|") == key })
                    CornerPrefs.appPairs = (pairs + pair).take(6)
                render()
            }
        }
    }

    private fun fixGestures(c: Corners.Corner, act: Corners.Act): Corners.Corner {
        fun clean(g: String): String = when {
            g == "toggle" && act != Corners.Act.BRIGHTNESS && !act.volume -> "none"
            g.startsWith("act:") && g.removePrefix("act:") == act.id -> "ruler"
            else -> g
        }
        return c.copy(
            act = act, tap = clean(c.tap), hold = clean(c.hold),
            doubleTap = clean(c.doubleTap), swipeUp = clean(c.swipeUp), swipeDown = clean(c.swipeDown)
        )
    }

    private fun gestureRow(title: String, value: String, set: (String) -> Unit): View {
        val v = ui.text(tr(Corners.gestureTitle(value)), 14f, C.ACCENT, F.medium).apply { setPadding(dp(10), 0, dp(4), 0) }
        val miss = gestureMissing(value)
        val sub = tr(Corners.gestureSub(value, corner))
        return ui.item(null, title, if (miss == null) sub else needsLine(sub, miss), ui.hbox().apply { addView(v); addView(ui.chevron()) }) {
            val choices = Corners.gestureChoices(corner)
            if (value !in choices) {
                // A gesture saved on another action can stay valid until it is changed.
                val names = (listOf(value) + choices).map { choiceName(it) }.toTypedArray()
                val all = listOf(value) + choices
                Dialogs.builder(this)
                    .setTitle(tr(title))
                    .setSingleChoiceItems(names, 0) { d, which -> set(all[which]); d.dismiss() }
                    .setNegativeButton(tr("Cancel"), null)
                    .show()
            } else {
                val names = choices.map { choiceName(it) }.toTypedArray()
                Dialogs.builder(this)
                    .setTitle(tr(title))
                    .setSingleChoiceItems(names, choices.indexOf(value)) { d, which ->
                        set(choices[which]); d.dismiss()
                    }
                    .setNegativeButton(tr("Cancel"), null)
                    .show()
            }
        }
    }

    /** The permission a gesture's tool or action still needs, or null. */
    private fun gestureMissing(g: String): String? = when {
        g.startsWith("tool:") -> Corners.Tool.of(g.removePrefix("tool:"))?.let { CornerActions.missing(it, this) }
        g.startsWith("act:") -> CornerActions.missing(Corners.Act.of(g.removePrefix("act:")), this)
        else -> null
    }

    /** A gesture's name in the chooser, with "needs …" when it can't work yet. */
    private fun choiceName(g: String): CharSequence {
        val name = tr(Corners.gestureTitle(g))
        val miss = gestureMissing(g) ?: return name
        return needsLine(name, miss)
    }

    /** A glow or another corner on the same side that shares this corner's spot. */
    private fun overlapWarning(c: Corners.Corner): String? {
        if (!c.enabled) return null
        val out = ArrayList<String>()
        for ((a, b) in Corners.overlapPairs()) {
            if (a.id == c.id || b.id == c.id) {
                val other = if (a.id == c.id) b else a
                out.add(trf("This corner overlaps %s. Move one of them so both can be reached.", tr(Corners.name(other.id))))
            }
        }
        val left = Corners.isLeft(id)
        val a0 = if (Corners.isTop(id)) c.offset else 1f - c.offset - c.length
        val a1 = a0 + c.length
        for (g in Store.all()) {
            if (!g.enabled) continue
            val e = GlowController.screenEdge(g).first
            if (e != (if (left) 0 else 1)) continue
            val s = g.position * (1f - g.length)
            if (s < a1 && s + g.length > a0)
                out.add(trf("Your %s glow sits inside this corner. Move the glow or the corner so both can be reached.", g.label))
        }
        return if (out.isEmpty()) null else out.joinToString("\n")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_CONTACT || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val picked = runCatching {
            contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null)?.use { cur ->
                if (!cur.moveToFirst()) null
                else Corners.Contact(cur.getString(0) ?: "", cur.getString(1) ?: "")
            }
        }.getOrNull() ?: return
        if (picked.number.isBlank()) return
        val c = corner
        if (c.contacts.any { it.number == picked.number }) return
        save(c.copy(contacts = (c.contacts + picked.copy(name = picked.name.ifBlank { picked.number })).take(Corners.MAX_CONTACTS)))
    }
}

// ======================================================================= choose apps, tools, or apps to rest in

class CornerChooseActivity : Page() {
    companion object {
        const val APPS = 0
        const val TOOLS = 1
        const val OFF_APPS = 2
        const val RESUME_APPS = 3
        fun intent(c: Context, mode: Int, id: Int) = Intent(c, CornerChooseActivity::class.java).putExtra("mode", mode).putExtra("id", id)
    }

    private var mode = APPS
    private var id = 0
    private val chooser get() = mode == OFF_APPS || mode == RESUME_APPS
    private lateinit var onCorner: Card
    private lateinit var more: Card
    private lateinit var access: Card
    private val rows = ArrayList<Pair<String, View>>()
    private var apps: List<Apps.Info> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent.getIntExtra("mode", APPS)
        id = intent.getIntExtra("id", 0).coerceIn(0, 3)
        val root = ui.vbox()
        root.addView(ui.back(this, title = tr(when (mode) {
            APPS -> "Choose apps"; TOOLS -> "Choose tools"; OFF_APPS -> "Step aside"; else -> "Resume in apps"
        })), lin(bottom = dp(6)))
        if (mode == OFF_APPS) {
            root.addView(ui.dim("Times when corners get out of the way. They come back by themselves.", 14.5f))
            root.addView(ui.card().apply {
                add(toggleItem(R.drawable.lc_rotate_cw_square, "While the phone is sideways",
                    "Corners sleep in landscape, for games and videos.",
                    "Corners work whichever way the phone is turned.",
                    read = { CornerPrefs.restLandscape }, write = { CornerPrefs.restLandscape = it; CornerController.rebuild() }))
                add(toggleItem(R.drawable.lc_phone, "While in a call",
                    "Corners step aside during calls.",
                    "Corners stay on during calls.",
                    read = { CornerPrefs.restCalls }, write = { CornerPrefs.restCalls = it; CornerController.rebuild() }))
                add(toggleItem(R.drawable.lc_app_window, "While typing",
                    "Corners step aside while the keyboard is open.",
                    "Corners stay on while typing.",
                    read = { CornerPrefs.restKeyboard }, write = { CornerPrefs.restKeyboard = it; CornerController.rebuild() }))
                add(toggleItem(R.drawable.lc_tv_play, "Fullscreen video & games",
                    "Corners step aside when an app hides the system bars.",
                    "Corners stay on in fullscreen apps.",
                    read = { CornerPrefs.restFullscreen }, write = { CornerPrefs.restFullscreen = it; CornerController.rebuild() }))
                add(ui.note("Keyboard and fullscreen detection uses Glint's accessibility service, which checks window types only. Calls and landscape work without it."))
            }, lin(top = dp(16)))
            root.addView(ui.section("In these apps"))
            root.addView(ui.dim("While one of these apps is on screen, corners step out of the way. Handy for the camera, games and drawing apps.", 13.5f),
                lin(bottom = dp(10), start = dp(4)))
            access = ui.card()
            root.addView(access)
        } else if (mode == RESUME_APPS) {
            root.addView(ui.dim("While corners are paused, they come back as soon as one of these apps is open.", 14.5f))
            root.addView(ui.section("Resume in these apps"))
            access = ui.card()
            root.addView(access)
        } else {
            root.addView(ui.section("On this corner · drag to reorder"))
            onCorner = ui.card()
            root.addView(onCorner)
        }
        root.addView(ui.section(if (mode == TOOLS) "More tools" else "All apps"))
        if (mode != TOOLS) root.addView(ui.search("Search apps") { q ->
            val s = q.trim().lowercase()
            for ((label, v) in rows) v.visibility = if (s.isEmpty() || label.contains(s)) View.VISIBLE else View.GONE
            more.tidyDividers()
        }, lin(bottom = dp(12)))
        more = ui.card()
        root.addView(more)
        scaffold(root)
        if (mode == TOOLS) render()
        else {
            more.add(ui.note("Loading apps…"))
            thread {
                val list = Apps.launchable()
                list.forEach { Apps.icon(it.pkg) }
                runOnUiThread { apps = list; render() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (chooser) {
            access.clearRows()
            if (Quiet.hasAccess(this)) access.add(ui.item(R.drawable.lc_circle_check, "Usage access is on",
                "Glint can tell which app is in front. That's all it checks, and it stays on your phone."))
            else {
                access.add(ui.item(R.drawable.lc_moon, "Allow usage access",
                    "Android only tells Glint which app is open if this is switched on. Glint checks that and nothing else."))
                access.add(ui.vbox().apply {
                    setPadding(dp(16), dp(14), dp(16), dp(16))
                    addView(ui.button("Open settings", iconRes = R.drawable.lc_external_link) { runCatching { startActivity(Quiet.settingsIntent()) } })
                })
            }
        }
    }

    private fun chosen(): List<String> = when (mode) {
        APPS -> Corners.get(id).apps
        TOOLS -> Corners.get(id).tools
        OFF_APPS -> CornerPrefs.offApps.toList()
        else -> CornerPrefs.resumeApps.toList()
    }

    private fun setChosen(l: List<String>) {
        when (mode) {
            APPS -> Corners.save(Corners.get(id).copy(apps = l.take(Corners.MAX_APPS)))
            TOOLS -> Corners.save(Corners.get(id).copy(tools = l))
            OFF_APPS -> { CornerPrefs.offApps = l.toSet(); CornerController.rebuild() }
            else -> { CornerPrefs.resumeApps = l.toSet(); CornerController.rebuild() }
        }
    }

    private fun lead(key: String): View = if (mode == TOOLS) ui.iconBox(cornerIcon(Corners.Tool.of(key)?.icon ?: ""))
        else ui.icon(key, 36)

    private fun title(key: String): CharSequence = if (mode == TOOLS) tr(Corners.Tool.of(key)?.title ?: key) else ui.user(Apps.label(key))
    private fun sub(key: String): CharSequence? {
        if (mode != TOOLS) return null
        val t = Corners.Tool.of(key) ?: return null
        val miss = CornerActions.missing(t, this) ?: return tr(CornerActions.plainSub(t))
        return needsLine(tr(CornerActions.plainSub(t)), miss)
    }

    private fun render() {
        val list = chosen()
        if (!chooser) {
            onCorner.clearRows()
            if (list.isEmpty()) onCorner.add(ui.note(if (mode == APPS) "Tap + on an app below to add it." else "Tap + on a tool below to add it."))
            list.forEachIndexed { i, key -> onCorner.add(chosenRow(key, i)) }
        }
        more.clearRows(); rows.clear()
        val pool: List<Pair<String, CharSequence>> = if (mode == TOOLS) Corners.Tool.values().map { it.id to tr(it.title) }
            else apps.map { it.pkg to ui.user(it.label) }
        for ((key, label) in pool) {
            if (!chooser && key in list) continue
            val trail: View = if (chooser) ui.check(key in list) else ui.lucide(R.drawable.lc_plus, 20, C.ACCENT)
            val v = ui.item(null, label, sub(key), trail, leading = lead(key)) {
                val cur = chosen().toMutableList()
                if (chooser) { if (!cur.remove(key)) cur.add(key) }
                else {
                    if (mode == APPS && cur.size >= Corners.MAX_APPS) {
                        android.widget.Toast.makeText(this, trf("Up to %d apps on one corner", Corners.MAX_APPS), android.widget.Toast.LENGTH_SHORT).show()
                        return@item
                    }
                    cur.add(key)
                }
                setChosen(cur); render()
            }
            rows.add(label.toString().lowercase() to v)
            more.add(v)
        }
        if (mode == APPS && Corners.get(id).apps.size >= Corners.MAX_APPS) more.add(ui.note(trf("Up to %d apps on one corner", Corners.MAX_APPS)))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun chosenRow(key: String, index: Int): View {
        val trail = ui.hbox()
        trail.addView(ui.action("", R.drawable.lc_minus) {
            setChosen(chosen().filter { it != key }); render()
        }.apply { contentDescription = tr("Remove") })
        val grip = ui.lucide(R.drawable.lc_grip, 20, C.FAINT).apply { setPadding(dp(8), dp(8), 0, dp(8)); contentDescription = tr("Drag to reorder") }
        trail.addView(grip, lin(dp(36), dp(36)))
        val row = ui.item(null, title(key), sub(key), trail, leading = lead(key))
        var y0 = 0f
        var rows: List<View> = emptyList()
        var me = 0
        var target = 0
        var gap = 0
        var minDy = 0f
        var maxDy = 0f
        val shifted = HashMap<View, Float>()

        /** Where the dragged row ends up if dropped now, and the room the others make for it. */
        fun layoutFor(dy: Float) {
            val center = row.top + row.height / 2f + dy
            var t = me
            for (i in rows.indices) {
                if (i == me) continue
                val c = rows[i].top + rows[i].height / 2f
                if (i < me && center < c) { t = i; break }
                if (i > me && center > c) t = i
            }
            if (t != target) {
                target = t
                Haptics.tick(row.context)
            }
            val slot = (row.height + gap).toFloat()
            for (i in rows.indices) {
                if (i == me) continue
                val want = when {
                    i in (me + 1)..target -> -slot
                    i in target until me -> slot
                    else -> 0f
                }
                if (shifted[rows[i]] != want) {
                    shifted[rows[i]] = want
                    rows[i].animate().translationY(want).setDuration(160).start()
                }
            }
        }

        grip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    y0 = e.rawY
                    row.parent?.requestDisallowInterceptTouchEvent(true)
                    rows = (0 until onCorner.childCount step 2).map { onCorner.getChildAt(it) }
                    me = rows.indexOf(row).coerceAtLeast(0)
                    target = me
                    gap = if (onCorner.childCount > 1) onCorner.getChildAt(1).height else 0
                    minDy = (rows.first().top - row.top).toFloat()
                    maxDy = (rows.last().bottom - row.bottom).toFloat()
                    shifted.clear()
                    // hairlines would jump around while rows slide, so hide them for the drag
                    for (i in 1 until onCorner.childCount step 2) onCorner.getChildAt(i).animate().alpha(0f).setDuration(120).start()
                    row.elevation = dpf(8f)
                    row.background = GradientDrawable().apply { cornerRadius = dpf(16f); setColor(C.SURFACE_HI) }
                    row.animate().scaleX(1.02f).scaleY(1.02f).setDuration(120).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (e.rawY - y0).coerceIn(minDy, maxDy)
                    row.translationY = dy
                    layoutFor(dy)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    row.parent?.requestDisallowInterceptTouchEvent(false)
                    val drop = if (e.actionMasked == MotionEvent.ACTION_UP) target else me
                    if (drop == me) for (v in shifted.keys) v.animate().translationY(0f).setDuration(160).start()
                    // slide the row into its new place, then rebuild the list once the touch is over
                    val finalY = when {
                        drop > me -> (rows[drop].bottom - row.bottom).toFloat()
                        drop < me -> (rows[drop].top - row.top).toFloat()
                        else -> 0f
                    }
                    row.animate().translationY(finalY).scaleX(1f).scaleY(1f).setDuration(160).withEndAction {
                        grip.post {
                            if (drop != me) {
                                val cur = chosen().toMutableList()
                                val from = cur.indexOf(key)
                                if (from >= 0) {
                                    val to = (from + (drop - me)).coerceIn(0, cur.size - 1)
                                    if (to != from) { cur.removeAt(from); cur.add(to, key); setChosen(cur) }
                                }
                            }
                            render()
                        }
                    }.start()
                }
            }
            true
        }
        return row
    }
}

// ======================================================================= calibrate

class CalibrateActivity : Page() {
    private lateinit var testCard: LinearLayout
    private lateinit var list: Card
    private var testing = -1
    private var guide = false
    private var guideIds: List<Int> = emptyList()
    private var guideIndex = -1
    private var backCallback: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ui.vbox()
        root.addView(ui.back(this, title = tr("Calibrate corners")))
        root.addView(ui.dim("Some phones put their own Back gesture on the screen edges, which can swallow a corner swipe. Test each corner here. If Back takes it, Glint moves that corner a little away from the edge and you try again.", 14.5f),
            lin(top = dp(6)))
        root.addView(ui.button("Guided test", iconRes = R.drawable.lc_play) { startGuide() }, lin(top = dp(14)))
        testCard = ui.vbox()
        root.addView(testCard)
        root.addView(ui.section("Corners"))
        list = ui.card()
        root.addView(list)
        scaffold(root)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onPause() {
        stopTest()
        super.onPause()
    }

    private fun render() {
        list.clearRows()
        for (c in Corners.all()) {
            val status = when {
                !c.enabled || !CornerPrefs.on -> tr("Off")
                testing == c.id -> trf("Testing now · %d dp from the edge", c.inset)
                c.tested == 1 -> trf("Works · %d dp from the edge", c.inset)
                c.tested == -1 -> trf("Back took it · now %d dp from the edge", c.inset)
                else -> trf("Not tested · %d dp from the edge", c.inset)
            }
            val btn = ui.chipButton(if (testing == c.id) "Testing" else "Test") { guide = false; startTest(c.id) }
            btn.isEnabled = c.enabled && CornerPrefs.on && testing != c.id
            btn.alpha = if (btn.isEnabled) 1f else 0.4f
            list.add(ui.item(cornerIcon(c.act.icon), Corners.name(c.id), status, btn))
        }
        testCard.removeAllViews()
        if (testing < 0) return
        val c = Corners.get(testing)
        val box = ui.vbox().apply {
            background = GradientDrawable().apply { cornerRadius = dpf(22f); setColor(C.SURFACE); setStroke(dp(1), C.ACCENT) }
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        if (guide) box.addView(ui.text(trf("Guided test · %d of %d", guideIndex + 1, guideIds.size).uppercase(L.locale()), 11.5f, C.ACCENT, F.medium)
            .apply { letterSpacing = 0.08f }, lin(bottom = dp(8)))
        box.addView(ui.text(trf("Swipe in from this corner now: %s", tr(Corners.name(c.id))), 15.5f, C.TEXT, F.semibold))
        box.addView(ui.dim(trf("Start right at the lit line, %d dp from the edge, and swipe inward.", c.inset), 13f), lin(top = dp(6)))
        if (c.tested == -1) {
            val hint = if (c.inset >= 60)
                tr("Back took it at 60 dp, the furthest Glint can move it. Try again, or make the corner shorter.")
            else trf("Back took it. Glint suggested and applied %d dp from the edge. Swipe again from the new spot.", c.inset)
            box.addView(ui.text(hint, 13.5f, C.WARN, F.medium), lin(top = dp(8)))
        }
        val row = ui.hbox()
        row.addView(ui.button("Back opened instead") { backTook() }.apply { textSize = 14f; setPadding(dp(16), dp(12), dp(16), dp(12)) },
            lin(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (guide) row.addView(ui.button("Skip", primary = false) { skipGuide() }.apply { textSize = 14f; setPadding(dp(16), dp(12), dp(16), dp(12)) },
            lin(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, start = dp(8)))
        row.addView(ui.button("Cancel", primary = false) { guide = false; stopTest(); render() }.apply { textSize = 14f; setPadding(dp(16), dp(12), dp(16), dp(12)) },
            lin(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, start = dp(8)))
        box.addView(row, lin(top = dp(14)))
        testCard.addView(box, lin(top = dp(20)))
    }

    private fun startGuide() {
        val ids = Corners.all().filter { it.enabled }.map { it.id }
        if (!CornerPrefs.on || ids.isEmpty()) {
            android.widget.Toast.makeText(this, tr("Turn on at least one corner first"), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        stopTest()
        guide = true
        guideIds = ids
        guideIndex = 0
        startTest(ids[0])
    }

    private fun nextGuide() {
        stopTest()
        guideIndex++
        if (guideIndex < guideIds.size) startTest(guideIds[guideIndex])
        else {
            guide = false
            guideIds = emptyList(); guideIndex = -1
            render()
        }
    }

    private fun skipGuide() {
        if (!guide) { stopTest(); render(); return }
        nextGuide()
    }

    private fun startTest(id: Int) {
        testing = id
        CornerController.onTest = { got ->
            runOnUiThread {
                if (got == testing) {
                    Corners.save(Corners.get(got).copy(tested = 1))
                    android.widget.Toast.makeText(this, trf("%s works", tr(Corners.name(got))), android.widget.Toast.LENGTH_SHORT).show()
                    if (guide) nextGuide()
                    else { stopTest(); render() }
                }
            }
        }
        // the phone's own Back gesture would close this screen: while testing it counts as "Back took it"
        if (Build.VERSION.SDK_INT >= 33 && backCallback == null) {
            val cb = android.window.OnBackInvokedCallback { backTook() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb)
            backCallback = cb
        }
        render()
    }

    private fun stopTest() {
        testing = -1
        CornerController.onTest = null
        if (Build.VERSION.SDK_INT >= 33) (backCallback as? android.window.OnBackInvokedCallback)?.let {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
        }
        backCallback = null
    }

    private fun backTook() {
        val id = testing
        if (id < 0) return
        val c = Corners.get(id)
        val next = Corners.nextInset(c.inset)
        Corners.save(c.copy(inset = next, tested = -1))
        if (c.inset >= 60) {
            android.widget.Toast.makeText(this, tr("Back still took it at 60 dp. Try a shorter corner."), android.widget.Toast.LENGTH_SHORT).show()
        } else {
            android.widget.Toast.makeText(this, trf("Moved to %d dp from the edge", next), android.widget.Toast.LENGTH_SHORT).show()
        }
        render()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    @SuppressLint("GestureBackNavigation") // API 33+ back is handled by the OnBackInvokedCallback above
    override fun onBackPressed() {
        if (testing >= 0) backTook() else super.onBackPressed()
    }
}

/** "Description\nNeeds X" with the second line in the warning colour. */
fun needsLine(text: String, need: String): CharSequence = android.text.SpannableStringBuilder(text).apply {
    append("\n")
    val s = length
    append(trf("Needs %s", tr(CornerActions.permissionTitle(need))))
    setSpan(android.text.style.ForegroundColorSpan(C.WARN), s, length, 0)
}

/** Colours the last line of a subtitle (the "Needs …" note) in the warning colour. */
fun warnTail(t: TextView) {
    val text = t.text.toString()
    val at = text.lastIndexOf('\n')
    if (at < 0) return
    t.text = android.text.SpannableStringBuilder(text).apply {
        setSpan(android.text.style.ForegroundColorSpan(C.WARN), at + 1, length, 0)
    }
}
