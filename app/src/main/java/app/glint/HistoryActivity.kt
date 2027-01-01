package app.glint

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import kotlin.concurrent.thread

/**
 * Two lists: what glowed (a searchable log, kept only if history is on) and what didn't, with the
 * reason and a way to change it. Both stay on the phone.
 */
class HistoryActivity : Page() {
    companion object {
        const val GLOWED = 0
        const val DARK = 1
        private const val STEP = 100
        fun intent(c: Context, tab: Int = GLOWED) = Intent(c, HistoryActivity::class.java).putExtra("tab", tab)
    }

    private val main = Handler(Looper.getMainLooper())
    private var tab = GLOWED
    private val tabs = ArrayList<TextView>()
    private lateinit var glowed: LinearLayout
    private lateinit var dark: LinearLayout
    private lateinit var clear: View
    private lateinit var pills: LinearLayout
    private lateinit var pillsScroll: View
    private lateinit var list: LinearLayout
    private var query = ""
    private var app: String? = null
    private var limit = STEP
    private var all: List<History.Entry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = savedInstanceState?.getInt("tab") ?: intent.getIntExtra("tab", GLOWED)
        val root = ui.vbox()
        clear = ui.action("Clear", R.drawable.lc_trash_2) { confirmClear() }
        root.addView(ui.back(this, clear, tr("History"), 28f))

        val bar = ui.hbox().apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply { cornerRadius = dpf(24f); setColor(C.SURFACE) }
        }
        listOf("Glowed", "Didn't glow").forEachIndexed { i, name ->
            val t = ui.text(tr(name), 14.5f, C.DIM, F.medium).apply {
                gravity = Gravity.CENTER; minHeight = dp(44)
                setOnClickListener { show(i) }
            }
            tabs.add(t); bar.addView(t, lin(0, WRAP, 1f))
        }
        root.addView(bar, lin(top = dp(8)))

        glowed = ui.vbox()
        glowed.addView(ui.search("Search") { query = it.trim(); limit = STEP; render() }, lin(top = dp(14)))
        pills = ui.hbox()
        pillsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pills) }
        glowed.addView(pillsScroll, lin(top = dp(12)))
        list = ui.vbox()
        glowed.addView(list)
        root.addView(glowed)
        dark = ui.vbox()
        root.addView(dark)
        scaffold(root)
        show(tab)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("tab", tab) }

    override fun onResume() {
        super.onResume()
        if (!::dark.isInitialized) return
        // back from changing a filter or a glow: the reasons may be out of date
        load()
        renderDark()
    }

    private fun show(i: Int) {
        tab = i
        glowed.visibility = if (i == GLOWED) View.VISIBLE else View.GONE
        dark.visibility = if (i == DARK) View.VISIBLE else View.GONE
        clear.visibility = if (i == GLOWED && all.isNotEmpty()) View.VISIBLE else View.INVISIBLE
        tabs.forEachIndexed { k, t ->
            val on = k == i
            t.setTextColor(if (on) C.INK else C.DIM)
            t.typeface = if (on) F.semibold else F.medium
            t.background = if (on) GradientDrawable().apply { cornerRadius = dpf(20f); setColor(C.TEXT) } else null
            t.isSelected = on
            t.contentDescription = trf("%1\$s, tab %2\$d of %3\$d", t.text, k + 1, tabs.size) + if (on) ", " + tr("selected") else ""
        }
    }

    // ---------------------------------------------------------------- what glowed

    private fun load() {
        thread {
            val entries = History.entries(this)
            main.post {
                if (isFinishing || isDestroyed) return@post
                all = entries
                if (app != null && all.none { it.pkg == app }) app = null
                show(tab)
                paintPills()
                render()
            }
        }
    }

    private fun paintPills() {
        pills.removeAllViews()
        val apps = all.groupingBy { it.pkg }.eachCount().toList().sortedByDescending { it.second }.map { it.first }
        pillsScroll.visibility = if (apps.size > 1) View.VISIBLE else View.GONE
        for (p in listOf<String?>(null) + apps) {
            val on = p == app
            // app names are never translated
            val name = if (p == null) tr("All") else Apps.label(p)
            pills.addView(ui.pill("", on).apply {
                text = ui.user(name); isSelected = on
                contentDescription = name + if (on) ", " + tr("selected") else ""
                setOnClickListener { app = p; limit = STEP; Haptics.click(context); paintPills(); render() }
            }, lin(WRAP, dp(44), end = dp(8)))
        }
    }

    private fun render() {
        list.removeAllViews()
        if (!Prefs.historyOn) {
            list.addView(ui.card().add(ui.note("History is off, so nothing is written down. Turn it on to see what glowed, on this phone only.")), lin(top = dp(14)))
            list.addView(ui.button("Keep a history", iconRes = R.drawable.lc_history) { Prefs.historyOn = true; load() }, lin(top = dp(12)))
            return
        }
        val q = query.lowercase()
        val shown = all.filter { e ->
            (app == null || e.pkg == app) && (q.isEmpty() || e.title.lowercase().contains(q) ||
                e.text.lowercase().contains(q) || Apps.label(e.pkg).lowercase().contains(q))
        }
        if (shown.isEmpty()) {
            list.addView(ui.card().add(ui.note(if (all.isEmpty()) "Nothing here yet. When a glow lights up, what arrived shows up here."
                else "Nothing matches that search.")), lin(top = dp(14)))
            return
        }
        val time = android.text.format.DateFormat.getTimeFormat(this)
        for ((day, entries) in shown.take(limit).groupBy { dayName(it.at) }) {
            list.addView(ui.section(day))
            val card = ui.card()
            for (e in entries) {
                val title = e.title.ifBlank { Apps.label(e.pkg) }
                val stamp = time.format(Date(e.at))
                val r = ui.item(null, ui.user(title), e.text.takeIf { it.isNotBlank() }?.let { ui.user(it) },
                    ui.dim(stamp, 12.5f), leading = ui.icon(e.pkg, 38)) { open(e) }
                r.findViewWithTag<TextView>("sub")?.apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
                r.contentDescription = ui.user(listOf(title, e.text, stamp).filter { it.isNotBlank() }.joinToString(". "))
                card.add(r)
            }
            list.addView(card)
        }
        if (shown.size > limit) list.addView(ui.button("Show older", primary = false) { limit += STEP; render() }, lin(top = dp(14)))
        else list.addView(ui.dim("Tap a message to open its app.", 13f).apply { gravity = Gravity.CENTER }, lin(top = dp(14)))
    }

    private fun dayName(at: Long): String {
        val then = Calendar.getInstance().apply { timeInMillis = at }
        val now = Calendar.getInstance()
        fun same() = then.get(Calendar.YEAR) == now.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        if (same()) return tr("Today")
        now.add(Calendar.DAY_OF_YEAR, -1)
        if (same()) return tr("Yesterday")
        return SimpleDateFormat("EEEE d MMMM", L.locale()).format(Date(at))
    }

    /** The message itself while its notification is still waiting, otherwise the app it came from. */
    private fun open(e: History.Entry) {
        val row = NotifBuffer.find(e.key)
        if (row != null && GlowController.openRow(this, row)) return
        val i = packageManager.getLaunchIntentForPackage(e.pkg)
        if (i == null || runCatching { startActivity(i) }.isFailure)
            Toast.makeText(this, trf("%s can't be opened from here.", Apps.label(e.pkg)), Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- what didn't

    private fun renderDark() {
        dark.removeAllViews()
        dark.addView(ui.dim("What stayed dark since Glint last started, and why. Only the sender is kept, never the message.", 13.5f),
            lin(top = dp(14), start = dp(4), end = dp(4), bottom = dp(12)))
        val time = android.text.format.DateFormat.getTimeFormat(this)
        val entries = Misses.all().filter { Store.get(it.glowId) != null }
        val card = ui.card()
        if (entries.isEmpty()) card.add(ui.note("Nothing has stayed dark. Messages a filter, a snooze or a quiet time holds back show up here."))
        for (e in entries) {
            val (reason, fix, act) = explain(e)
            val sub = time.format(Date(e.at)) + ". " + reason
            card.add(ui.item(null, ui.user(e.who), ui.user(sub), fixChip(fix, act), leading = ui.icon(e.pkg, 40)) { act() })
        }
        dark.addView(card)

        val others = Misses.without().filter { (p, _) ->
            Store.forPkg(p) == null && packageManager.getLaunchIntentForPackage(p) != null
        }.take(8)
        if (others.isEmpty()) return
        dark.addView(ui.section("No glow yet"))
        val more = ui.card()
        for ((p, n) in others) {
            val add = {
                val before = Store.all().map { it.id }
                Store.newApp(p)
                GlowController.syncAll(before)
                EdgeListener.rescan()
                Toast.makeText(this, trf("%s has a glow now.", Apps.label(p)), Toast.LENGTH_SHORT).show()
                renderDark()
            }
            more.add(ui.item(null, ui.user(Apps.label(p)), ui.user(trf("%d today", n)), fixChip("Add", add), leading = ui.icon(p, 40)) { add() })
        }
        dark.addView(more)
    }

    private fun fixChip(label: String, act: () -> Unit): View = ui.text(tr(label), 13.5f, C.TEXT, F.medium).apply {
        gravity = Gravity.CENTER
        minHeight = dp(36)
        setPadding(dp(14), 0, dp(14), 0)
        background = GradientDrawable().apply { cornerRadius = dpf(18f); setColor(0); setStroke(dp(1), C.LINE_STRONG) }
        setOnClickListener { act() }
    }

    /** The reason in words, and what puts it right. */
    private fun explain(e: Misses.Entry): Triple<String, String, () -> Unit> {
        val g = Store.get(e.glowId)
        // read or cleared in its own app meanwhile: then nothing is waiting any more
        val waiting = NotifBuffer.find(e.key) != null
        fun edit(tab: Int): () -> Unit = { startActivity(EditActivity.intent(this, e.glowId, tab)) }
        return when (e.why) {
            Why.OFF -> if (g?.enabled == true) Triple(tr("Its glow was off. It's on now."), "Change", edit(EditActivity.LOOK))
                else Triple(tr("Its glow is switched off."), "Turn on") {
                    if (g != null) { g.enabled = true; Store.save(g); GlowController.glowChanged(g.id); Misses.forget(g.id); EdgeListener.rescan() }
                    renderDark()
                }
            Why.WORD -> Triple(trf("It has the muted word “%s”.", e.word), "Change", edit(EditActivity.FILTERS))
            Why.CODE -> Triple(tr("It was a code or a verification message, and this glow skips those."), "Change", edit(EditActivity.FILTERS))
            Why.NOT_STARRED -> Triple(tr("Only your starred contacts light this glow."), "Change", edit(EditActivity.FILTERS))
            Why.MUTED_CHAT -> {
                val until = ChatMutes.until(e.glowId, e.who)
                if (until == 0L) Triple(tr("This chat was on mute."), "Change", edit(EditActivity.FILTERS))
                else Triple(trf("You muted this chat until %s.", SettingsActions.whenAt(this, until)), "Unmute") {
                    ChatMutes.end(e.glowId, e.who); Misses.glowed(e.key); EdgeListener.rescan(); renderDark()
                }
            }
            Why.SNOOZED -> Triple(Snoozes.until(e.glowId).let {
                if (it > 0L && waiting) trf("Snoozed until %s, and waiting.", SettingsActions.clockAt(this, it)) else tr("This glow was snoozed.")
            }, "End") { GlowController.endSnooze(e.glowId); renderDark() }
            Why.HOURS -> Triple((g?.schedule?.nextChange(System.currentTimeMillis()) ?: 0L).let {
                if (it > 0L && waiting && g?.schedule?.allows(System.currentTimeMillis()) == false) trf("Outside its hours. It waits until %s.", SettingsActions.whenAt(this, it))
                else tr("It came outside this glow's hours.")
            }, "Change", edit(EditActivity.BEHAVIOUR))
            Why.MODE -> {
                val m = Modes.active()
                if (m != null && e.glowId !in m.glows) Triple(trf("It isn't part of %s mode, which is on.", m.name), "Change") {
                    startActivity(ModeEditActivity.intent(this, m.id))
                } else Triple(tr("A mode that leaves this glow out was on."), "Change") { startActivity(Intent(this, ModesActivity::class.java)) }
            }
            Why.PAUSED -> if (Prefs.paused) Triple(tr(if (waiting) "Glows are paused, so it's waiting." else "Glows are paused."), "Resume") { GlowController.pauseUntil(0L); renderDark() }
                else Triple(tr("Glows were paused."), "Change") { startActivity(SettingsActivity.intent(this, "quiet")) }
            Why.QUIET_APP -> Triple(tr("You were using an app that holds glows back."), "Change") { startActivity(Intent(this, QuietActivity::class.java)) }
            Why.NO_PERMISSION -> Triple(tr("Glint isn't allowed to draw over other apps."), "Fix") { startActivity(Intent(this, PermissionsActivity::class.java)) }
        }
    }

    private fun confirmClear() {
        Dialogs.builder(this)
            .setTitle(tr("Clear history"))
            .setMessage(tr("Everything in the log goes away. Nothing outside Glint is affected."))
            .setPositiveButton(tr("Clear")) { _, _ -> History.clear(this) { load() } }
            .setNegativeButton(tr("Keep"), null)
            .show()
    }
}
