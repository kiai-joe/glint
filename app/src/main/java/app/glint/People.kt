package app.glint

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.provider.ContactsContract
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** A person's colour behind their initial. */
fun Ui.personDot(p: Person): View = text(user(p.name.trim().removePrefix("~").trim().let { n ->
    // the first letter, or the whole of an emoji
    if (n.isEmpty()) "?" else n.substring(0, n.offsetByCodePoints(0, 1)).uppercase(L.locale())
}), 16f, C.TEXT, F.semibold).apply {
    gravity = Gravity.CENTER
    background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.argb(38, Color.red(p.color), Color.green(p.color), Color.blue(p.color)))
        setStroke(dp(2), p.color)
    }
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    layoutParams = lin(dp(40), dp(40))
}

/** "Rose · Heartbeat", or "Rose · Moves like the glow". */
fun Person.summary(): String {
    val i = GlowPalette.swatches.indexOf(color)
    val move = if (animation.isEmpty()) tr("Moves like the glow") else tr(animation)
    return if (i >= 0) tr(GlowPalette.names[i]) + " · " + move else move
}

/** One person in a glow: who they are, their colour and how it moves. */
class PersonActivity : Page() {
    companion object {
        private const val PICK_CONTACT = 51
        /** [person] is the name being edited, or null to add someone. */
        /** @param suggest a name to start with when adding someone */
        fun intent(c: Context, id: String, person: String? = null, suggest: String? = null) =
            Intent(c, PersonActivity::class.java).putExtra("id", id).putExtra("person", person).putExtra("suggest", suggest)
    }

    private lateinit var g: Glow
    private var before: Person? = null
    private var name = ""
    private var color = 0
    private var anim = ""

    private lateinit var field: EditText
    private lateinit var save: TextView
    private lateinit var more: MoreColours
    private val chips = ArrayList<Pair<String, TextView>>()
    private val swatches = ArrayList<Pair<Int, View>>()
    private val cards = ArrayList<Triple<String, FrameLayout, MiniAnimView>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        g = Store.get(intent.getStringExtra("id")) ?: run { finish(); return }
        val editing = intent.getStringExtra("person")
        before = editing?.let { n -> g.people.firstOrNull { it.name == n } }
        if (editing != null && before == null) { finish(); return }
        name = savedInstanceState?.getString("name") ?: before?.name ?: intent.getStringExtra("suggest")?.trim()?.take(Person.NAME_MAX) ?: ""
        color = savedInstanceState?.getInt("color") ?: before?.color ?: freeColour()
        anim = savedInstanceState?.getString("anim") ?: before?.animation ?: ""
        build()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("name", name); out.putInt("color", color); out.putString("anim", anim)
    }

    /** The first colour neither the glow nor anyone in it uses yet. */
    private fun freeColour(): Int {
        val used = g.people.map { it.color } + g.color
        return GlowPalette.swatches.firstOrNull { it !in used } ?: GlowPalette.swatches[0]
    }

    private fun build() {
        val root = ui.vbox()
        val remove = if (before == null) null else ui.action("Remove", R.drawable.lc_trash_2) { remove() }
        root.addView(ui.back(this, remove, tr(if (before == null) "Add a person" else "Edit person"), size = 26f))

        root.addView(ui.section("Who"))
        field = ui.field("Name") { name = it; update() }
        field.filters = arrayOf(android.text.InputFilter.LengthFilter(Person.NAME_MAX))
        root.addView(field)
        val recent = NotifBuffer.recentNames(g.pkgs)
            .filter { n -> g.people.none { it !== before && People.same(it.name, n) } }
        if (recent.isNotEmpty()) {
            val row = ui.hbox()
            for (n in recent) {
                // names are the sender's own words: never translated
                val chip = ui.pill("", false).apply {
                    text = ui.user(Rules.shorten(n, 24)); contentDescription = n
                    setOnClickListener { fill(n) }
                }
                chips.add(n to chip)
                row.addView(chip, lin(WRAP, dp(44), end = dp(8)))
            }
            root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }, lin(top = dp(10)))
        }
        root.addView(ui.button("From contacts", primary = false, iconRes = R.drawable.lc_contact) { pickContact() }, lin(top = dp(10)))
        root.addView(ui.dim(
            if (recent.isEmpty()) "Use the name exactly as it appears in the notification. A group chat's name works too."
            else "Use the name exactly as it appears in the notification. The names above wrote to you recently.", 13f),
            lin(top = dp(10), start = dp(4), end = dp(4)))

        root.addView(ui.section("Their colour"))
        root.addView(swatchGrid())
        more = MoreColours(this, null, { color }) { color = it; paint() }
        root.addView(more.view, lin(top = dp(10)))
        root.addView(ui.section("Their animation"))
        val row = ui.hbox()
        for (a in listOf("") + Anims.ALL) {
            val label = if (a.isEmpty()) "Same as glow" else a
            val mini = MiniAnimView(this, a.ifEmpty { g.animation }, color)
            val card = FrameLayout(this)
            card.addView(mini, FrameLayout.LayoutParams(MATCH, MATCH))
            card.addView(ui.text(tr(label), 12f, D.TEXT, F.medium).apply {
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM; setPadding(0, 0, 0, dp(8))
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            card.setOnClickListener { anim = a; Haptics.click(this); paint() }
            cards.add(Triple(a, card, mini))
            row.addView(card, lin(dp(104), dp(72), end = dp(8)))
        }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })

        save = ui.button("Save", iconRes = R.drawable.lc_check) { keep() }
        scaffold(root, save)
        field.setText(name)
        field.setSelection(field.text.length)
        paint()
        update()
    }

    private fun swatchGrid(): View {
        val box = ui.vbox().apply {
            setPadding(dp(6), dp(12), dp(6), dp(8))
            background = GradientDrawable().apply { cornerRadius = dpf(22f); setColor(C.SURFACE) }
        }
        var line = ui.hbox()
        GlowPalette.swatches.forEachIndexed { i, c ->
            if (i % 6 == 0) { line = ui.hbox(); box.addView(line) }
            val cell = ui.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(2), 0, dp(6)) }
            val v = View(this)
            cell.addView(v, lin(dp(40), dp(40)))
            cell.addView(ui.text(tr(GlowPalette.names[i]), 11f, C.DIM, F.medium).apply {
                gravity = Gravity.CENTER; isSingleLine = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, lin(MATCH, WRAP, top = dp(4)))
            cell.setOnClickListener { color = c; Haptics.click(this); paint() }
            swatches.add(c to v)
            line.addView(cell, lin(0, WRAP, 1f))
        }
        return box
    }

    private fun paint() {
        swatches.forEachIndexed { i, (c, v) ->
            val on = c == color
            v.background = swatch(c, on)
            (v.parent as LinearLayout).apply {
                isSelected = on
                contentDescription = tr(GlowPalette.names[i]) + if (on) ", " + tr("selected") else ""
            }
        }
        more.refresh()
        for ((a, card, mini) in cards) {
            val on = a == anim
            mini.color = color
            mini.invalidate()
            card.isSelected = on
            card.contentDescription = tr(if (a.isEmpty()) "Same as glow" else a) + if (on) ", " + tr("selected") else ""
            card.background = GradientDrawable().apply {
                cornerRadius = dpf(14f); setColor(D.SURFACE)
                setStroke(dp(if (on) 2 else 1), if (on) C.ACCENT else C.LINE_STRONG)
            }
        }
    }

    private fun update() {
        // the field reports its first text before the rest of the screen exists
        if (!::save.isInitialized) return
        ui.setButtonEnabled(save, People.key(name).isNotEmpty(), "Save")
        for ((n, chip) in chips) {
            val on = People.same(n, name)
            chip.setTextColor(if (on) C.INK else C.TEXT)
            chip.isSelected = on
            (chip.background as GradientDrawable).apply {
                setColor(if (on) C.TEXT else C.SURFACE); setStroke(dp(1), if (on) C.TEXT else C.LINE)
            }
        }
    }

    private fun fill(n: String) {
        Haptics.click(this)
        field.setText(n)
        field.setSelection(field.text.length)
    }

    /** Android's own contact list: it hands Glint the one person picked, so no permission is needed. */
    private fun pickContact() {
        val i = Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI)
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(i, PICK_CONTACT) }.onFailure {
            Toast.makeText(this, tr("No contacts app found. Type the name instead."), Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_CONTACT || resultCode != Activity.RESULT_OK || !::field.isInitialized) return
        val picked = data?.data?.let { uri ->
            runCatching {
                contentResolver.query(uri, arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
        }
        if (picked.isNullOrBlank())
            Toast.makeText(this, tr("That contact has no name. Type it instead."), Toast.LENGTH_SHORT).show()
        else fill(picked)
    }

    private fun keep() {
        val p = Person(name.trim(), color, anim)
        val now = Store.get(g.id) ?: run { finish(); return }
        val twin = now.people.firstOrNull { it != before && People.same(it.name, p.name) }
        if (twin != null) {
            Toast.makeText(this, trf("%s already has a colour here.", twin.name), Toast.LENGTH_SHORT).show()
            return
        }
        val list = now.people.toMutableList()
        val at = list.indexOf(before)
        if (at >= 0) list[at] = p else {
            if (list.size >= Person.MAX) {
                Toast.makeText(this, trf("A glow can tell %d people apart. Remove someone first.", Person.MAX), Toast.LENGTH_SHORT).show()
                return
            }
            list.add(p)
        }
        store(now, list)
    }

    private fun remove() {
        val now = Store.get(g.id) ?: run { finish(); return }
        store(now, now.people.filter { it != before }.toMutableList())
    }

    private fun store(glow: Glow, list: MutableList<Person>) {
        glow.people = list
        Store.save(glow)
        GlowController.glowChanged(glow.id)
        finish()
    }
}

/** A colour swatch, ringed when chosen. */
fun Context.swatch(color: Int, selected: Boolean): android.graphics.drawable.Drawable =
    android.graphics.drawable.LayerDrawable(arrayOf(
        GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0); if (selected) setStroke(dp(2), C.TEXT) },
        GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
    )).apply {
        val inset = dp(if (selected) 5 else 3)
        setLayerGravity(0, Gravity.CENTER); setLayerSize(0, dp(36), dp(36))
        setLayerGravity(1, Gravity.CENTER); setLayerSize(1, dp(36) - 2 * inset, dp(36) - 2 * inset)
    }

/** A dark tile with a glow down its left side, showing how a setting looks. */
@SuppressLint("ViewConstructor")
class GlowSample(
    c: Context, private val marks: List<Mark>, private val label: String? = null,
    /** Read again for every frame, for samples that change while they are shown. */
    private val live: (() -> List<Mark>)? = null
) : View(c) {
    private val mem = GlowStrip.Memory()
    private val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = D.DIM; typeface = F.medium; textSize = c.dpf(13f); textAlign = android.graphics.Paint.Align.RIGHT
    }

    init {
        background = GradientDrawable().apply { cornerRadius = c.dpf(14f); setColor(D.BG) }
        clipToOutline = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(cv: Canvas) {
        val still = GlowController.lowPower
        val pad = context.dpf(8f)
        GlowStrip.draw(cv, 0, 0f, pad, height - 2 * pad, context.dpf(5f), context.dpf(18f),
            resources.displayMetrics.density, live?.invoke() ?: marks, Anims.clock(SystemClock.elapsedRealtime()), mem, still = still, least = 8f, space = 2f)
        if (label != null) cv.drawText(label, width - context.dpf(12f), height - context.dpf(12f), ink)
        if (isShown && !still) postInvalidateDelayed(33L)
    }
}
