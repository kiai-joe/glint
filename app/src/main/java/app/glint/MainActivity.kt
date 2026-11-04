package app.glint

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

fun Ui.wordmark(size: Float = 30f): View = hbox().apply {
    addView(android.widget.ImageView(c).apply {
        // the launcher icon, drawn with the phone's own icon shape
        setImageResource(R.mipmap.ic_launcher)
        contentDescription = null
    }, lin(c.dp(size * 1.15f), c.dp(size * 1.15f), end = c.dp(10)))
    addView(display("Glint", size))
}

/** Applies a typeface to part of a text (works on every Android version Glint supports). */
class FontSpan(private val tf: android.graphics.Typeface) : android.text.style.MetricAffectingSpan() {
    override fun updateMeasureState(p: android.text.TextPaint) { p.typeface = tf }
    override fun updateDrawState(p: android.text.TextPaint) { p.typeface = tf }
}

/** "A glint at the edge." with "glint" in gold italic (in whichever language). */
fun heroLine(): CharSequence {
    val text = tr("A glint\nat the edge.")
    val word = tr("glint")
    val s = android.text.SpannableString(text)
    val at = text.indexOf(word)
    if (at >= 0) {
        s.setSpan(FontSpan(F.displayItalic), at, at + word.length, 0)
        s.setSpan(android.text.style.ForegroundColorSpan(C.ACCENT), at, at + word.length, 0)
    }
    return s
}

class MainActivity : Page() {

    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var phone: PhoneView
    private lateinit var appsHead: LinearLayout
    private lateinit var appsCard: Card
    private lateinit var quietSub: TextView
    private lateinit var quietAction: TextView
    private lateinit var lockAction: TextView
    private lateinit var lockSub: TextView
    private lateinit var reliabilitySub: TextView
    private lateinit var reliabilityAction: TextView
    private val changed: () -> Unit = { runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
        when {
            // first launch: the walkthrough, which then hands over to permissions
            !Prefs.seenWalkthrough && !Prefs.onboarded -> startActivity(Intent(this, WalkthroughActivity::class.java))
            !GlowController.ready() && !Prefs.onboarded -> startActivity(Intent(this, PermissionsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        EdgeListener.ensureBound(this)
        Keeper.schedule(this)
        Store.addListener(changed)
        GlowController.addListener(changed)
        refresh()
    }

    override fun onPause() {
        Store.removeListener(changed)
        GlowController.removeListener(changed)
        super.onPause()
    }

    private fun build() {
        val root = ui.vbox()

        // header: wordmark + status chip
        val head = ui.hbox().apply { setPadding(0, dp(14), 0, dp(6)) }
        head.addView(ui.wordmark(), lin(0, WRAP, 1f))
        val chip = ui.hbox().apply {
            setPadding(dp(14), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply { cornerRadius = dpf(30f); setColor(C.SURFACE); setStroke(dp(1), C.LINE_STRONG) }
            setOnClickListener { startActivity(Intent(this@MainActivity, PermissionsActivity::class.java)) }
        }
        statusDot = ui.dot(C.OK, 8).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8) }
        statusText = ui.text(tr("Ready"), 13.5f, C.DIM, F.medium)
        chip.addView(statusDot); chip.addView(statusText)
        head.addView(chip)
        root.addView(head)

        // hero
        root.addView(ui.display(heroLine(), 54f), lin(top = dp(40)))
        root.addView(ui.dim("Give each app its own sliver of the screen edge. When it has something for you, that sliver lights up. Swipe it in to read.", 15f),
            lin(top = dp(14)))
        phone = PhoneView(this)
        val pw = (resources.displayMetrics.widthPixels * 0.36f).toInt()
        root.addView(phone, lin(pw, (pw * 2.0f).toInt(), top = dp(32), bottom = dp(8)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        // apps
        appsHead = ui.vbox()
        root.addView(appsHead)
        appsCard = ui.card()
        root.addView(appsCard)

        // notifications
        root.addView(ui.section("Notifications"))
        val n = ui.card()
        n.add(toggleRow(R.drawable.lc_pointer, "Tap to open",
            on = "A tap on the glow opens it.",
            off = "Taps on the glow are ignored, so typing near the edge never opens it by accident.",
            read = { Prefs.tapToOpen }, write = { Prefs.tapToOpen = it }))
        n.add(toggleRow(R.drawable.lc_chevrons_right, "Swipe to open",
            on = "Swipe the glow inward to open it.",
            off = "Swiping the glow does nothing. Use tap to open instead.",
            read = { Prefs.swipeToOpen }, write = { Prefs.swipeToOpen = it }))
        n.add(toggleRow(R.drawable.lc_zap, "Open on arrival",
            on = "A new notification opens its panel straight away.",
            off = "A new notification only glows. Open it when you're ready to read.",
            read = { Prefs.openOnArrival }, write = { Prefs.openOnArrival = it }))
        n.add(toggleRow(R.drawable.lc_check_check, "Clear after reading",
            on = "Once you've opened a panel, what you saw is cleared.",
            off = "Messages stay until you clear them, or read them in their own app.",
            read = { Prefs.clearAfterReading }, write = { Prefs.clearAfterReading = it }))
        n.add(toggleRow(R.drawable.lc_reply, "Clear from the notification shade too",
            on = "Messages you reply to, open or clear in Glint also leave the notification shade.",
            off = "The notification shade keeps its own copy until you clear it there.",
            read = { Prefs.clearShadeOnReply }, write = { Prefs.clearShadeOnReply = it }))
        quietAction = ui.text(tr("Set up"), 14f, C.TEXT, F.medium).apply { setPadding(dp(10), 0, dp(4), 0) }
        val quietTrail = ui.hbox().apply { addView(quietAction); addView(ui.chevron()) }
        val quiet = ui.item(R.drawable.lc_moon, "Quiet while using",
            "Watching or playing? Pick apps where glows wait until you leave.", quietTrail) {
            startActivity(Intent(this, QuietActivity::class.java))
        }
        quietSub = quiet.findViewWithTag("sub")
        n.add(quiet)
        root.addView(n)
        root.addView(ui.para("Glow in the way? Press and hold it, then slide it along the edge. It stays where you leave it. Pull an open panel further in and it becomes a bubble you can park anywhere; drop the bubble back on its edge to dock it again."))

        // lock screen
        root.addView(ui.section("Lock screen & screen off"))
        val l = ui.card()
        lockAction = ui.text(tr("Turn on"), 14f, C.TEXT, F.medium).apply { setPadding(dp(10), 0, dp(4), 0) }
        val lockTrail = ui.hbox().apply { addView(lockAction); addView(ui.chevron()) }
        val over = ui.item(R.drawable.lc_shield_check, "Show glows over the lock screen",
            "Turn on Glint in Accessibility settings.", lockTrail) { LockOverlay.explain(this) }
        lockSub = over.findViewWithTag("sub")
        l.add(over)
        l.add(toggleRow(R.drawable.lc_lock, "Glow on the lock screen",
            on = "Lit glows show while the phone is locked.",
            off = "Glows stay hidden while the phone is locked and come back when you unlock.",
            read = { Prefs.lockGlow }, write = {
                Prefs.lockGlow = it
                GlowController.lockChanged()
                if (it && !LockOverlay.enabled(this)) LockOverlay.explain(this)
            }))
        l.add(toggleRow(R.drawable.lc_sun, "Wake for new notifications",
            on = "If the screen is off, it lights up dimly for a moment. Stays dark in a pocket.",
            off = "The screen stays off. You'll see the glow the next time you turn it on.",
            read = { Prefs.wake }, write = {
                Prefs.wake = it
                if (it && !LockOverlay.enabled(this) && !LockAccess.ready(this)) startActivity(Intent(this, PermissionsActivity::class.java))
            }))
        l.add(sliderRow(R.drawable.lc_sparkles, "Brightness", 1, 60, Prefs.wakeBrightness, "%") { Prefs.wakeBrightness = it })
        l.add(sliderRow(R.drawable.lc_timer, "Stay on for", 5, 60, Prefs.stayOnSec, " s") { Prefs.stayOnSec = it })
        l.add(toggleRow(R.drawable.lc_clock, "Show the clock", null, null, read = { Prefs.showClock }, write = { Prefs.showClock = it }))
        root.addView(l)

        // about
        // battery & screen
        root.addView(ui.section("Battery & screen"))
        val bs = ui.card()
        reliabilityAction = ui.text("", 14f, C.TEXT, F.medium).apply { setPadding(dp(10), 0, dp(4), 0) }
        val relTrail = ui.hbox().apply { addView(reliabilityAction); addView(ui.chevron()) }
        val rel = ui.item(R.drawable.lc_battery_charging, "Background reliability", "", relTrail) {
            fixReliability()
        }
        reliabilitySub = rel.findViewWithTag("sub")
        bs.add(rel)
        bs.add(toggleRow(R.drawable.lc_battery_low, "Battery saver",
            on = "Below 15% battery, or in power-saving mode, glows stop animating and show a steady line.",
            off = "Glows always animate, whatever the battery level.",
            read = { Prefs.batterySaver }, write = { Prefs.batterySaver = it; GlowController.refreshPower() }))
        bs.add(toggleRow(R.drawable.lc_rotate_cw_square, "Keep glows on their edge",
            on = "Turn the phone sideways and each glow stays on the same physical edge of the phone.",
            off = "Glows stick to the same side of the screen, whichever way the phone is turned.",
            read = { Prefs.followRotation }, write = { Prefs.followRotation = it; GlowController.refit() }))
        root.addView(bs)

        // backup
        root.addView(ui.section("Backup"))
        val bk = ui.card()
        bk.add(ui.item(R.drawable.lc_download, "Back up to a file",
            "Saves your glows, groups and settings to a file you choose. Nothing is uploaded.", ui.chevron()) {
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, Backup.fileName())
            runCatching { @Suppress("DEPRECATION") startActivityForResult(i, REQ_BACKUP) }
        })
        bk.add(ui.item(R.drawable.lc_upload, "Restore from a file",
            "Brings back a backup, on this phone or a new one. Replaces your current setup.", ui.chevron()) {
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(tr("Restore a backup?"))
                .setMessage(tr("Your current glows, groups and settings will be replaced by the ones in the file."))
                .setPositiveButton(tr("Choose file")) { _, _ ->
                    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
                    runCatching { @Suppress("DEPRECATION") startActivityForResult(i, REQ_RESTORE) }
                }
                .setNegativeButton(tr("Cancel"), null)
                .show()
        })
        root.addView(bk)

        root.addView(ui.section("Glint"))
        val a = ui.card()
        val langName = when (Prefs.language) { L.EN -> "English"; L.SW -> "Kiswahili"; else -> "System" }
        a.add(ui.item(R.drawable.lc_languages, "Language", langName, ui.chevron()) { chooseLanguage() })
        a.add(ui.item(R.drawable.lc_sparkles, "Walkthrough", "A quick tour of what Glint can do.", ui.chevron()) {
            startActivity(Intent(this, WalkthroughActivity::class.java).putExtra("replay", true))
        })
        a.add(ui.item(R.drawable.lc_shield_check, "Free, all of it",
            "Every feature is open. No trial, no ads, no accounts, and no internet permission. Notifications never leave your phone."))
        a.add(ui.item(R.drawable.lc_bell, "Permissions", "Notification access, drawing over apps, battery, lock screen.", ui.chevron()) {
            startActivity(Intent(this, PermissionsActivity::class.java))
        })
        root.addView(a)
        root.addView(ui.dim(trf("Glint %s", versionName()), 12f).apply { gravity = Gravity.CENTER }, lin(top = dp(24)))

        scaffold(root)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_BACKUP -> {
                val wait = busy("Saving backup…")
                Backup.write(this, uri) { ok ->
                    wait.dismiss()
                    toast(tr(if (ok) "Backup saved" else "Couldn't save the backup"))
                }
            }
            REQ_RESTORE -> {
                val wait = busy("Reading backup…")
                Backup.read(this, uri) { parsed ->
                    wait.dismiss()
                    if (isFinishing || isDestroyed) return@read
                    // nothing is touched unless the whole file checked out
                    if (parsed == null) { toast(tr("That file isn't a Glint backup, or it's damaged. Nothing was changed.")); return@read }
                    val before = Store.all().map { it.id }
                    val r = Backup.apply(parsed)
                    GlowController.syncAll(before)
                    GlowController.refreshPower()
                    GlowController.refit()
                    GlowController.lockChanged()
                    EdgeListener.rescan()
                    toast(if (r.missingApps > 0) trf("Restored %1\$d glows. %2\$d of their apps aren't on this phone yet.", r.glows, r.missingApps)
                          else trf("Restored %d glows", r.glows))
                    recreate()
                }
            }
        }
    }

    /** English, Kiswahili, or whatever the phone uses. The screen redraws in the new language. */
    private fun chooseLanguage() {
        val codes = arrayOf(L.SYSTEM, L.EN, L.SW)
        val names = arrayOf(tr("System"), "English", "Kiswahili")
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("Language"))
            .setSingleChoiceItems(names, codes.indexOf(Prefs.language).coerceAtLeast(0)) { d, which ->
                Prefs.language = codes[which]
                d.dismiss()
                recreate()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    /** A small "working on it" box that can't be dismissed by accident. */
    private fun busy(msg: String): android.app.AlertDialog {
        val row = ui.hbox().apply { setPadding(dp(24), dp(22), dp(24), dp(22)) }
        row.addView(android.widget.ProgressBar(this).apply { isIndeterminate = true }, lin(dp(28), dp(28), end = dp(16)))
        row.addView(ui.text(tr(msg), 15f, C.TEXT, F.medium))
        return android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setView(row).setCancelable(false).show()
    }

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show()

    private companion object {
        const val REQ_BACKUP = 41
        const val REQ_RESTORE = 42
    }

    private fun versionName(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""

    private fun toggleRow(icon: Int, title: String, on: String?, off: String?, read: () -> Boolean, write: (Boolean) -> Unit): View {
        val saved = read()
        val t = Toggle(this)
        t.showState(saved)
        val row = ui.item(icon, title, if (on == null) null else (if (saved) on else off), t)
        val sub: TextView? = row.findViewWithTag("sub")
        t.onChange = { v -> write(v); sub?.text = tr((if (v) on else off) ?: "") }
        row.setOnClickListener { t.performClick() }
        return row
    }

    private fun sliderRow(icon: Int, title: String, min: Int, max: Int, value: Int, unit: String, onSet: (Int) -> Unit): View {
        val box = ui.vbox().apply { setPadding(0, 0, 0, dp(8)) }
        val v = ui.text("$value$unit", 14f, C.DIM, F.medium)
        box.addView(ui.item(icon, title, null, v).apply { setPadding(dp(16), dp(14), dp(16), dp(2)) })
        val s = Slider(this, min, max, value)
        s.onChange = { v.text = trf("%d%s", it, unit) }
        s.onRelease = { onSet(it) }
        box.addView(s, lin(start = dp(56), end = dp(4)))
        return box
    }

    private fun fixReliability() {
        val s = Reliability.state(this)
        val intent = when {
            s.restricted -> Reliability.appInfoIntent(this)
            !s.optimized -> Reliability.ignoreBatteryIntent(this)
            else -> Reliability.appInfoIntent(this)
        }
        runCatching { startActivity(intent) }.onFailure {
            if (!s.optimized) runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    private fun refresh() {
        val ready = GlowController.ready()
        val live = EdgeListener.connected()
        (statusDot.background as GradientDrawable).setColor(if (ready && live) C.OK else C.WARN)
        statusText.text = tr(when {
            !ready -> "Set up"
            !live -> "Connecting…"
            else -> "Ready"
        })

        val rel = Reliability.state(this)
        reliabilitySub.text = tr(when {
            rel.restricted -> "Android has restricted Glint in the background. Open App info and allow unrestricted battery use."
            !rel.optimized -> "Battery optimisation may pause glows in the background."
            else -> "Battery optimisation is off. Android is not holding Glint back."
        })
        reliabilityAction.text = tr(when {
            rel.restricted -> "Open"
            !rel.optimized -> "Allow"
            else -> "Ready"
        })
        reliabilityAction.setTextColor(if (rel.ok) C.OK else C.WARN)

        val glows = Store.all()
        phone.glows = glows

        appsHead.removeAllViews()
        appsHead.addView(ui.section(if (glows.isEmpty()) "Apps" else trf("Apps · %d", glows.size), "Add", R.drawable.lc_plus) {
            startActivity(Intent(this, PickerActivity::class.java))
        })
        appsCard.clearRows()
        if (glows.isEmpty()) appsCard.add(ui.note("Nothing here yet. Add an app, then give it a colour and a spot on the edge."))
        for (g in glows) appsCard.add(appRow(g))
        appsCard.add(ui.item(R.drawable.lc_plus, "Add an app", null, ui.chevron()) {
            startActivity(Intent(this, PickerActivity::class.java))
        })
        appsCard.add(ui.item(R.drawable.lc_layers, "New group", "Social, Work… several apps, one glow.", ui.chevron()) {
            startActivity(Intent(this, GroupActivity::class.java))
        })

        val q = Prefs.quietApps.filter { Apps.installed(it) }
        val held = GlowController.heldIds().size
        quietAction.text = if (q.isEmpty()) tr("Set up") else trf(if (q.size == 1) "%d app" else "%d apps", q.size)
        val onLock = LockOverlay.enabled(this)
        lockAction.text = tr(if (onLock) "On" else "Turn on")
        lockAction.setTextColor(if (onLock) C.OK else C.TEXT)
        lockSub.text = tr(if (onLock) "Glows sit right on your lock screen. Tap one to read and reply."
            else "Turn on Glint in Accessibility settings. Without it Glint shows its own dark screen instead, which some phones block.")

        quietSub.text = when {
            held > 0 -> trf(if (held == 1) "%d glow is waiting until you leave." else "%d glows are waiting until you leave.", held)
            q.isNotEmpty() && !Quiet.hasAccess(this) -> tr("Needs usage access to work. Tap to allow it.")
            else -> tr("Watching or playing? Pick apps where glows wait until you leave.")
        }
    }

    private fun appRow(g: Glow): View {
        val pct = (g.length * 100).toInt()
        val sub = if (g.group) trf("%1\$d apps · %2\$s · %3\$s", g.pkgs.size, tr(g.animation), g.edgeName())
        else trf("%1\$s · %2\$s · %3\$d%%", tr(g.animation), g.edgeName(), pct)
        val trail = ui.hbox()
        val lit = GlowController.isActive(g.id)
        trail.addView(ui.dot(g.color, 8).apply { alpha = if (lit || g.enabled) 1f else 0.3f })
        val t = Toggle(this)
        t.showState(g.enabled)
        t.onChange = { on ->
            g.enabled = on; Store.save(g); GlowController.glowChanged(g.id)
            if (on) EdgeListener.rescan()
        }
        trail.addView(t)
        return ui.item(null, ui.user(g.label), sub, trail, leading = ui.icon(g.pkgs.first(), 40)) {
            startActivity(EditActivity.intent(this, g.id))
        }
    }
}
