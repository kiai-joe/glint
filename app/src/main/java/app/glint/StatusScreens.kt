package app.glint

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Every permission Glint can use, whether it's on, and whether anything set up right now needs it. */
object Perms {
    enum class Level { NEEDED, RECOMMENDED, FEATURE }

    data class Perm(
        val key: String, val level: Level, val icon: Int, val title: String, val why: String,
        val granted: Boolean, val wanted: Boolean, val go: (Activity) -> Unit,
    )

    fun all(a: Activity): List<Perm> {
        val out = ArrayList<Perm>()
        val nl = GlowController.hasNotificationAccess()
        out += Perm("notif", Level.NEEDED, R.drawable.lc_bell, "Notification access",
            "So Glint can tell which app just spoke up. It only reads the apps you add.", nl, true) {
            it.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        val ov = GlowController.canOverlay()
        val access = LockOverlay.enabled(a)
        out += Perm("draw", Level.NEEDED, R.drawable.lc_app_window, "Display over other apps",
            if (!ov && access) "Glows are showing through the lock-screen setting for now. Allow this too, so they keep working if that's switched off."
            else "Lets the glow sit on the very edge while you use other apps, without covering anything.", ov, true) {
            it.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${it.packageName}")))
        }

        val bat = Reliability.state(a)
        out += Perm("battery", Level.RECOMMENDED, R.drawable.lc_battery_charging, "No battery limits",
            if (bat.restricted) "Android has restricted Glint in the background. Allow unrestricted battery use."
            else "Some phones put background apps to sleep. Without limits, glows arrive on time.", bat.ok, true) {
            SettingsActions.fixReliability(it)
        }
        val needLockWindows = CornerPrefs.on && (CornerPrefs.restKeyboard || CornerPrefs.restFullscreen)
        out += Perm("lock", Level.RECOMMENDED, R.drawable.lc_lock, "Show glows over the lock screen",
            "An accessibility setting that lets glows sit above the lock screen and lets corners notice the keyboard or a fullscreen app. It reads no screen content.",
            access, Prefs.lockGlow || needLockWindows) {
            LockOverlay.explain(it)
        }
        out += Perm("wake", Level.RECOMMENDED, R.drawable.lc_sun, "Wake the screen",
            "Lets Glint light the screen dimly when something arrives while it's off.", LockAccess.ready(a), Prefs.wake) {
            (it as? PermissionsActivity)?.allowLockScreen()
                ?: it.startActivity(Intent(it, PermissionsActivity::class.java))
        }

        val corners = if (CornerPrefs.on) Corners.all().filter { it.enabled } else emptyList()
        val usesTool = { t: Corners.Tool ->
            corners.any { c -> (c.act == Corners.Act.TOOLS && t.id in c.tools) || c.tap.removePrefix("tool:") == t.id || c.hold.removePrefix("tool:") == t.id }
        }
        val needSettings = corners.any { CornerActions.needs(it.act) == "settings" } || usesTool(Corners.Tool.ROTATE)
        val needDnd = usesTool(Corners.Tool.DND) || usesTool(Corners.Tool.SOUND) ||
            corners.any { it.act == Corners.Act.RING || it.act == Corners.Act.NOTIF }
        val needUsage = Prefs.quietApps.isNotEmpty() || (CornerPrefs.on && CornerPrefs.offApps.isNotEmpty())
        val needContacts = Store.all().any { it.starredOnly } || corners.any { it.act == Corners.Act.SPEED }

        out += Perm("usage", Level.FEATURE, R.drawable.lc_chart_column, "Usage access",
            "Tells Glint which app is in front, for \"Quiet while using\" and corners that step aside in chosen apps.",
            Quiet.hasAccess(a), needUsage) { runCatching { it.startActivity(Quiet.settingsIntent()) } }
        out += Perm("contacts", Level.FEATURE, R.drawable.lc_contact, "Contacts",
            "For \"Starred contacts only\" and speed-dial corners. Contacts never leave your phone.",
            Contacts.allowed(a), needContacts) {
            it.requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), PermissionsActivity.REQ_CONTACTS)
        }
        out += Perm("settings", Level.FEATURE, R.drawable.lc_settings, "Modify system settings",
            "For corners that change brightness, screen timeout or auto-rotate.",
            CornerActions.canWriteSettings(a), needSettings) { runCatching { it.startActivity(CornerActions.writeSettingsIntent(it)) } }
        out += Perm("dnd", Level.FEATURE, R.drawable.lc_dnd, "Do Not Disturb access",
            "For the Do Not Disturb and Sound mode quick tools.",
            CornerActions.hasDndAccess(a), needDnd) { runCatching { it.startActivity(CornerActions.dndIntent()) } }
        return out
    }

    /** "On" in green, "Allow" in gold, or a quiet "Not needed". */
    fun pill(c: Context, p: Perm): View {
        val ui = Ui(c)
        val (label, fg, bg) = when {
            p.granted -> Triple("On", C.OK, 0x2286D3A0)
            p.wanted -> Triple("Allow", C.INK, C.ACCENT)
            else -> Triple("Not needed", C.DIM, C.SURFACE_HI)
        }
        return ui.hbox().apply {
            setPadding(c.dp(10), c.dp(5), c.dp(12), c.dp(5))
            background = GradientDrawable().apply { cornerRadius = c.dpf(20f); setColor(bg) }
            if (p.granted) addView(ui.lucide(R.drawable.lc_check, 14, C.OK).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = c.dp(4)
            })
            addView(ui.text(tr(label), 13f, fg, F.semibold).apply { maxLines = 1 })
        }
    }
}

/** The sheet behind the status chip: what's wrong, a checklist of what Glint needs, and a way to fix it. */
object StatusSheet {
    fun show(a: Page) {
        val ui = Ui(a)
        val d = Dialog(a)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = ui.vbox().apply {
            setPadding(a.dp(22), a.dp(12), a.dp(22), a.dp(24))
            background = GradientDrawable().apply {
                val r = a.dpf(28f)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(C.BG); setStroke(a.dp(1), C.LINE_STRONG)
            }
        }
        // grab handle
        box.addView(View(a).apply {
            background = GradientDrawable().apply { cornerRadius = a.dpf(3f); setColor(C.LINE_STRONG) }
        }, LinearLayout.LayoutParams(a.dp(40), a.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = a.dp(18) })

        val issues = Health.issues(a)
        val title = when (issues.size) {
            0 -> tr("All set")
            1 -> tr("One thing needs you")
            else -> trf("%d things need you", issues.size)
        }
        box.addView(ui.display(title, 28f).apply { markHeading() })
        box.addView(ui.dim(if (issues.isEmpty()) tr("Glint has everything it needs to light your glows.")
            else tr("Fix these and your glows will arrive on time."), 14f), lin(top = a.dp(6), bottom = a.dp(16)))

        for (i in issues) {
            val card = ui.vbox().apply {
                setPadding(a.dp(16), a.dp(16), a.dp(16), a.dp(16))
                background = GradientDrawable().apply { cornerRadius = a.dpf(22f); setColor(C.SURFACE); setStroke(a.dp(1), C.LINE_STRONG) }
            }
            val top = ui.hbox().apply { gravity = Gravity.TOP }
            top.addView(ui.alertIcon(i.icon))
            val col = ui.vbox().apply { setPadding(a.dp(14), 0, 0, 0) }
            col.addView(ui.text(tr(i.title), 15f, C.TEXT, F.semibold))
            col.addView(ui.dim(i.body, 13.5f).apply { setPadding(0, a.dp(4), 0, 0) })
            top.addView(col, lin(0, WRAP, 1f))
            card.addView(top)
            card.addView(ui.button(i.action) { d.dismiss(); Health.fix(a, i) }, lin(top = a.dp(14)))
            box.addView(card, lin(bottom = a.dp(12)))
        }

        // checklist
        val list = ui.card()
        val perms = Perms.all(a).filter { it.level != Perms.Level.FEATURE || it.wanted }
        for (p in perms) {
            val row = ui.item(p.icon, tr(p.title), null, Perms.pill(a, p),
                onClick = if (p.granted && p.level == Perms.Level.NEEDED) null else ({ d.dismiss(); p.go(a) }))
            row.contentDescription = tr(p.title) + ", " + tr(if (p.granted) "On" else if (p.wanted) "Allow" else "Not needed")
            list.add(row)
        }
        list.add(ui.item(R.drawable.lc_zap, tr("Listening for notifications"),
            null, ui.text(tr(if (EdgeListener.connected()) "Live" else "Connecting…"), 13f,
                if (EdgeListener.connected()) C.OK else C.WARN, F.semibold)))
        box.addView(list)

        val actions = ui.hbox()
        actions.addView(ui.button("All permissions", primary = false) {
            d.dismiss(); a.startActivity(Intent(a, PermissionsActivity::class.java))
        }, lin(0, WRAP, 1f, end = a.dp(6)))
        actions.addView(ui.button("Done") { d.dismiss() }, lin(0, WRAP, 1f, start = a.dp(6)))
        box.addView(actions, lin(top = a.dp(18)))

        val sv = ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(box) }
        d.setContentView(sv)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(0))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.6f)
        }
        d.show()
    }
}

/** A phone outline with a dashed gold space on its left edge, where the first glow will go. */
class EmptySlotView(c: Context) : View(c) {
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = C.LINE_STRONG; strokeWidth = c.dpf(1.5f) }
    private val slot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = C.ACCENT; strokeWidth = c.dpf(3f); strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(c.dpf(5f), c.dpf(5f)), 0f)
    }
    private val r = RectF()
    init { contentDescription = tr("An empty phone edge, waiting for its first glow") }
    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val pw = h * 0.5f
        val left = (w - pw) / 2f
        r.set(left, frame.strokeWidth, left + pw, h - frame.strokeWidth)
        cv.drawRoundRect(r, context.dpf(18f), context.dpf(18f), frame)
        val x = left + context.dpf(1f)
        cv.drawLine(x, h * 0.3f, x, h * 0.52f, slot)
    }
}

/** The Glows tab before any app is added: a picture, one line, a big button and one-tap suggestions. */
object EmptyGlows {
    val SUGGEST = listOf(
        "com.whatsapp", "com.google.android.gm", "com.google.android.apps.messaging",
        "org.telegram.messenger", "com.instagram.android", "com.facebook.orca",
        "com.android.mms", "com.samsung.android.messaging",
    )

    fun build(a: Page): View {
        val ui = Ui(a)
        val box = ui.vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(a.dp(20), a.dp(28), a.dp(20), a.dp(24))
            background = GradientDrawable().apply { cornerRadius = a.dpf(26f); setColor(C.SURFACE) }
        }
        box.addView(EmptySlotView(a), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.dp(150)))
        val head = android.text.SpannableString(tr("No glows yet."))
        val yet = tr("yet")
        val at = head.indexOf(yet)
        if (at >= 0) {
            head.setSpan(FontSpan(F.displayItalic), at, at + yet.length, 0)
            head.setSpan(android.text.style.ForegroundColorSpan(C.ACCENT), at, at + yet.length, 0)
        }
        box.addView(ui.display(head, 30f).apply { gravity = Gravity.CENTER; markHeading() }, lin(top = a.dp(20)))
        box.addView(ui.dim(tr("Add an app and Glint gives it a colour and a spot on the edge. You can change both any time."), 14f)
            .apply { gravity = Gravity.CENTER }, lin(top = a.dp(8), bottom = a.dp(20)))
        box.addView(ui.button("Add your first app", iconRes = R.drawable.lc_plus) {
            a.startActivity(Intent(a, PickerActivity::class.java))
        }, lin(MATCH, WRAP))

        val picks = SUGGEST.filter { Apps.installed(it) }.distinct().take(4)
        if (picks.isNotEmpty()) {
            box.addView(ui.text(tr("Or start with").uppercase(L.locale()), 11.5f, C.DIM, F.medium).apply {
                letterSpacing = 0.09f; gravity = Gravity.CENTER
            }, lin(top = a.dp(22), bottom = a.dp(10)))
            val row = ui.hbox()
            picks.forEachIndexed { i, pkg ->
                row.addView(chip(a, ui, pkg), lin(WRAP, WRAP, end = if (i < picks.size - 1) a.dp(8) else 0))
            }
            box.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
        return box
    }

    private fun chip(a: Page, ui: Ui, pkg: String): View = ui.hbox().apply {
        setPadding(a.dp(8), a.dp(6), a.dp(14), a.dp(6))
        minimumHeight = a.dp(48)
        background = GradientDrawable().apply { cornerRadius = a.dpf(24f); setColor(C.SURFACE_HI); setStroke(a.dp(1), C.LINE) }
        addView(ui.icon(pkg, 28))
        addView(ui.text(Apps.label(pkg), 14f, C.TEXT, F.medium).apply { setPadding(a.dp(8), 0, 0, 0); maxLines = 1 })
        contentDescription = trf("Add %s", Apps.label(pkg))
        setOnClickListener {
            val before = Store.all().map { it.id }
            Store.newApp(pkg)
            GlowController.syncAll(before)
            EdgeListener.rescan()
        }
    }
}

/** Tells screen readers this text is a heading (Android 9 and newer). */
fun View.markHeading() { if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }
