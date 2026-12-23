package app.glint

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

class PermissionsActivity : Page() {
    private lateinit var groups: LinearLayout
    private lateinit var enter: TextView
    private val first get() = !Prefs.onboarded

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ui.vbox()
        if (first) {
            root.addView(ui.wordmark(), lin(top = dp(22)))
            root.addView(ui.display(tr("Two permissions.\nThe rest is optional."), 40f).apply { markHeading() }, lin(top = dp(36)))
            root.addView(ui.dim("Glint lights a sliver of the screen edge for the apps you pick. Nothing is sent anywhere.", 15f),
                lin(top = dp(12), bottom = dp(8)))
        } else {
            root.addView(ui.back(this, title = tr("Permissions")))
            root.addView(ui.dim("What Glint can use, what it's for, and whether it's on.", 14f), lin(top = dp(6), bottom = dp(8)))
        }
        groups = ui.vbox()
        root.addView(groups)
        // what Glint never asks for
        val never = ui.hbox().apply {
            gravity = android.view.Gravity.TOP
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dpf(18f); setStroke(dp(1), C.LINE) }
        }
        never.addView(ui.lucide(R.drawable.lc_wifi_off, 18, C.DIM))
        never.addView(ui.dim("Glint never asks for internet, location, camera or microphone. Nothing leaves your phone.", 13.5f)
            .apply { setPadding(dp(12), 0, 0, 0) }, lin(0, WRAP, 1f))
        root.addView(never, lin(top = dp(22)))
        enter = ui.button(if (first) "Enter Glint" else "Done", iconRes = if (first) R.drawable.lc_chevrons_right else null) {
            if (first) Prefs.onboarded = true
            finish()
        }
        scaffold(root, enter)
    }

    override fun onResume() {
        super.onResume()
        groups.removeAllViews()
        val all = Perms.all(this)
        val titles = listOf(
            Perms.Level.NEEDED to "Needed for glows",
            Perms.Level.RECOMMENDED to "Recommended",
            Perms.Level.FEATURE to "Only for features you use",
        )
        for ((lvl, title) in titles) {
            val list = all.filter { it.level == lvl }
            if (list.isEmpty()) continue
            groups.addView(ui.section(title))
            val card = ui.card()
            for (p in list) card.add(row(p))
            groups.addView(card)
        }
        val ok = GlowController.hasNotificationAccess() && GlowController.canDraw()
        if (first) ui.setButtonEnabled(enter, ok, if (ok) "Enter Glint" else "Allow the first two to continue")
    }

    private fun row(p: Perms.Perm): View {
        val r = ui.item(p.icon, tr(p.title), tr(p.why), Perms.pill(this, p),
            onClick = if (p.granted && p.level == Perms.Level.NEEDED) null else ({ p.go(this) }))
        r.gravity = android.view.Gravity.TOP
        r.contentDescription = tr(p.title) + ". " + tr(p.why) + ". " +
            tr(if (p.granted) "On" else if (p.wanted) "Allow" else "Not needed")
        return r
    }

    fun allowLockScreen() {
        if (!LockAccess.notificationsAllowed(this)) {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(POST_NOTIFICATIONS), 4)
            } else openNotificationSettings()
            return
        }
        if (!LockAccess.fullScreenAllowed(this)) {
            runCatching { startActivity(LockAccess.fullScreenSettings(this)) }.onFailure { openNotificationSettings() }
        }
    }

    private fun openNotificationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code == REQ_CONTACTS) return  // the row updates itself in onResume
        if (code != 4) return
        // Asked before and refused: Android won't ask again, so send them to the switch.
        if (results.firstOrNull() != PackageManager.PERMISSION_GRANTED) openNotificationSettings()
        else if (!LockAccess.fullScreenAllowed(this)) runCatching { startActivity(LockAccess.fullScreenSettings(this)) }
    }

    companion object {
        const val REQ_CONTACTS = 6
        private const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    }
}
