package app.glint

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * First-run setup, one thing per screen: notification access, drawing on the edge
 * (with the lock screen as an optional extra), the first apps, then a test glow.
 */
class SetupActivity : Page() {
    private var step = 0
    private lateinit var body: LinearLayout
    private lateinit var progress: LinearLayout
    private lateinit var stepLabel: TextView
    private lateinit var footer: LinearLayout
    /** Sent to Android's settings: move on by itself once it's allowed. */
    private var waitingFor = -1
    private val chosen = LinkedHashSet<String>()
    private var backCallback: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        step = savedInstanceState?.getInt("step") ?: firstStep()
        val root = ui.vbox()
        val top = ui.hbox().apply { setPadding(0, dp(18), 0, 0) }
        top.addView(ui.wordmark(24f), lin(0, WRAP, 1f))
        stepLabel = ui.text("", 13f, C.DIM, F.medium)
        top.addView(stepLabel)
        root.addView(top)
        progress = ui.hbox().apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        root.addView(progress, lin(top = dp(14)))
        body = ui.vbox()
        root.addView(body, lin(top = dp(30)))
        footer = ui.vbox()
        scaffold(root, footer)
        if (Build.VERSION.SDK_INT >= 33) {
            val cb = OnBackInvokedCallback { back() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            backCallback = cb
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("step", step)
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) (backCallback as? OnBackInvokedCallback)?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        super.onDestroy()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = back()

    private fun back() { if (step > 0 && step < 3) show(step - 1) else finish() }

    override fun onResume() {
        super.onResume()
        // back from Android's settings with the switch on: carry on
        if (waitingFor == 0 && GlowController.hasNotificationAccess()) { waitingFor = -1; show(1); return }
        if (waitingFor == 1 && GlowController.canDraw()) { waitingFor = -1; show(2); return }
        waitingFor = -1
        show(step)
    }

    private fun firstStep() = when {
        !GlowController.hasNotificationAccess() -> 0
        !GlowController.canDraw() -> 1
        else -> 2
    }

    @Suppress("DEPRECATION")
    private fun show(s: Int) {
        val moved = s != step
        step = s
        body.removeAllViews(); footer.removeAllViews()
        progress.removeAllViews()
        for (k in 0..3) progress.addView(View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dpf(3f); setColor(if (k <= s) C.ACCENT else C.LINE_STRONG) }
        }, lin(0, dp(5), 1f, start = if (k == 0) 0 else dp(3), end = if (k == 3) 0 else dp(3)))
        stepLabel.text = if (s < 3) trf("Step %1\$d of %2\$d", s + 1, 3) else tr("Done")
        when (s) {
            0 -> notifications()
            1 -> drawing()
            2 -> apps()
            else -> done()
        }
        if (moved) body.announceForAccessibility(stepLabel.text)
    }

    private fun heading(icon: Int, title: String, text: String) {
        body.addView(ui.alertIcon(icon).apply {
            (background as? GradientDrawable)?.setColor(0x29F6C66E)
            (this as? android.view.ViewGroup)?.getChildAt(0)?.let { (it as? android.widget.ImageView)?.setColorFilter(C.ACCENT) }
        })
        body.addView(ui.display(tr(title), 34f).apply { markHeading() }, lin(top = dp(18)))
        body.addView(ui.dim(text, 15f), lin(top = dp(10)))
    }

    private fun bottomButtons(primary: TextView, secondary: TextView? = null) {
        footer.addView(primary)
        if (secondary != null) footer.addView(secondary, lin(top = dp(10)))
    }

    // ---------------------------------------------------------------- 1. notifications

    private fun notifications() {
        heading(R.drawable.lc_bell, "Let Glint see notifications",
            "Glint needs to know when an app you've added has something new. On the next screen, find Glint and turn it on.")
        body.addView(fakeSwitch(), lin(top = dp(22)))
        val card = ui.card()
        card.add(point(R.drawable.lc_check, C.OK, "Reads only the apps you add"))
        card.add(point(R.drawable.lc_check, C.OK, "Keeps everything on your phone"))
        card.add(point(R.drawable.lc_x, C.DIM, "Never sends anything anywhere: Glint has no internet permission"))
        body.addView(card, lin(top = dp(18)))
        val ok = GlowController.hasNotificationAccess()
        bottomButtons(
            if (ok) ui.button("Continue", iconRes = R.drawable.lc_chevrons_right) { show(1) }
            else ui.button("Open notification access") {
                waitingFor = 0
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
    }

    /** What Android's own switch will look like, so it's easy to find. */
    private fun fakeSwitch(): View {
        val row = ui.hbox().apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply { cornerRadius = dpf(18f); setColor(0xFFF2F1EE.toInt()); setStroke(dp(1), C.LINE_STRONG) }
            contentDescription = tr("Example: the Glint switch in Android's notification access list, turned on")
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        row.addView(ui.lucide(R.drawable.ic_stat_glint, 22, 0xFF1A1A1F.toInt()))
        row.addView(ui.text("Glint", 16f, 0xFF1A1A1F.toInt(), F.medium).apply { setPadding(dp(14), 0, 0, 0) }, lin(0, WRAP, 1f))
        val track = LinearLayout(this).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply { cornerRadius = dpf(14f); setColor(0xFF3D6FD8.toInt()) }
            addView(View(this@SetupActivity).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFFFFFF.toInt()) }
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
        }
        row.addView(track, LinearLayout.LayoutParams(dp(46), dp(26)))
        return ui.vbox().apply {
            addView(ui.text(tr("Look for this").uppercase(L.locale()), 11.5f, C.DIM, F.medium).apply { letterSpacing = 0.09f },
                lin(bottom = dp(8)))
            addView(row)
        }
    }

    private fun point(icon: Int, tint: Int, text: String): View = ui.hbox().apply {
        gravity = Gravity.TOP
        setPadding(dp(16), dp(13), dp(16), dp(13))
        addView(ui.lucide(icon, 18, tint))
        addView(ui.text(tr(text), 14.5f, C.TEXT).apply { setPadding(dp(12), 0, 0, 0) }, lin(0, WRAP, 1f))
    }

    // ---------------------------------------------------------------- 2. drawing on the edge

    private fun drawing() {
        heading(R.drawable.lc_app_window, "Let glows show on the edge",
            "Glint draws a thin light on the edge of the screen, over whatever app you're using. It never covers what you're doing or takes your taps.")
        val ok = GlowController.canDraw()
        // optional: over the lock screen
        val lock = ui.vbox().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply { cornerRadius = dpf(20f); setColor(C.SURFACE); setStroke(dp(1), C.LINE) }
        }
        val head = ui.hbox()
        head.addView(ui.lucide(R.drawable.lc_lock, 18, C.TEXT))
        head.addView(ui.text(tr("Glows on the lock screen"), 15f, C.TEXT, F.semibold).apply { setPadding(dp(12), 0, 0, 0) }, lin(0, WRAP, 1f))
        head.addView(ui.text(tr("Optional"), 12f, C.DIM, F.medium).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4)); maxLines = 1
            background = GradientDrawable().apply { cornerRadius = dpf(12f); setColor(C.SURFACE_HI) }
        })
        lock.addView(head)
        val on = LockOverlay.enabled(this)
        lock.addView(ui.dim(if (on) tr("On. Glows show right on the lock screen.")
            else tr("An accessibility setting lets glows show above the lock screen and corners notice keyboard or fullscreen windows. It reads no screen content."), 13.5f), lin(top = dp(8)))
        if (!on) lock.addView(ui.button("Turn on", primary = false) { LockOverlay.explain(this) }, lin(top = dp(12)))
        body.addView(lock, lin(top = dp(26)))

        bottomButtons(
            if (ok) ui.button("Continue", iconRes = R.drawable.lc_chevrons_right) { show(2) }
            else ui.button("Allow display over other apps") {
                waitingFor = 1
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            },
            ui.button("Back", primary = false) { show(0) })
    }

    // ---------------------------------------------------------------- 3. first apps

    private fun apps() {
        heading(R.drawable.lc_sparkles, "Pick your first apps",
            "Each one gets its own colour and a spot on the edge. You can change both, or add more, any time.")
        val have = Store.all().flatMap { it.pkgs }.toSet()
        val picks = EmptyGlows.SUGGEST.filter { Apps.installed(it) && it !in have }.distinct().take(6)
        if (chosen.isEmpty() && picks.isNotEmpty()) chosen.addAll(picks.take(3))
        if (picks.isEmpty()) {
            body.addView(ui.dim(if (have.isEmpty()) tr("Tap \"Choose apps\" to pick from everything on your phone.")
                else trf("%d apps already glow. You can add more now or later.", have.size), 14f), lin(top = dp(22)))
        } else {
            val card = ui.card()
            for (pkg in picks) {
                val box = CheckMark(this).apply { checked = pkg in chosen }
                val row = ui.item(null, Apps.label(pkg), null, box, leading = ui.icon(pkg, 40))
                fun sync() {
                    box.checked = pkg in chosen
                    row.contentDescription = Apps.label(pkg) + ", " + tr(if (pkg in chosen) "selected" else "not selected")
                }
                row.setOnClickListener {
                    if (!chosen.remove(pkg)) chosen.add(pkg)
                    sync(); updateAddButton()
                }
                sync()
                card.add(row)
            }
            body.addView(card, lin(top = dp(22)))
        }
        body.addView(ui.button("Choose other apps", primary = false, iconRes = R.drawable.lc_search) {
            startActivity(Intent(this, PickerActivity::class.java))
        }, lin(top = dp(14)))
        addBtn = ui.button("Add") { addChosen(); show(3) }
        bottomButtons(addBtn!!, ui.button("Skip for now", primary = false) { show(3) })
        updateAddButton()
    }

    private var addBtn: TextView? = null

    private fun updateAddButton() {
        val b = addBtn ?: return
        val n = chosen.size
        if (n == 0) {
            b.text = tr("Continue")
            b.setOnClickListener { show(3) }
        } else {
            b.text = if (n == 1) tr("Add 1 app") else trf("Add %d apps", n)
            b.setOnClickListener { addChosen(); show(3) }
        }
    }

    private fun addChosen() {
        if (chosen.isEmpty()) return
        val before = Store.all().map { it.id }
        for (pkg in chosen) Store.newApp(pkg)
        chosen.clear()
        GlowController.syncAll(before)
        EdgeListener.rescan()
    }

    // ---------------------------------------------------------------- 4. done

    private fun done() {
        val glows = Store.all()
        heading(R.drawable.lc_circle_check, "You're all set.",
            if (glows.isEmpty()) "Add an app from the Glows tab whenever you're ready."
            else "Send yourself a test glow to see how it looks. It lights for a few seconds, then goes out.")
        if (glows.isNotEmpty()) {
            val list = ui.card()
            for (g in glows.take(4)) list.add(ui.item(null, ui.user(g.label), trf("%1\$s · %2\$s", tr(g.animation), g.placeName()),
                EdgeThumb(this).apply { glow = g }.also { it.layoutParams = LinearLayout.LayoutParams(dp(22), dp(38)) },
                leading = ui.icon(g.pkgs.first(), 40)))
            body.addView(list, lin(top = dp(22)))
            body.addView(ui.button("Send a test glow", primary = false, iconRes = R.drawable.lc_zap) {
                GlowController.test(glows.first().id)
            }, lin(top = dp(14)))
        }
        bottomButtons(ui.button("Open Glint", iconRes = R.drawable.lc_chevrons_right) {
            Prefs.onboarded = true
            finish()
        })
    }
}

/** A round tick box for lists you choose from. */
class CheckMark(private val c: android.content.Context) : android.widget.FrameLayout(c) {
    private val tick = Ui(c).lucide(R.drawable.lc_check, 16, C.INK)
    var checked = false
        set(v) {
            field = v
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (v) setColor(C.ACCENT) else setStroke(c.dp(2), C.LINE_STRONG)
            }
            tick.visibility = if (v) View.VISIBLE else View.INVISIBLE
        }
    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(tick, LayoutParams(c.dp(16), c.dp(16), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(c.dp(26), c.dp(26))
        checked = false
    }
}
