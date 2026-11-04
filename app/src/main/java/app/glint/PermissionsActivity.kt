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
    private lateinit var rows: Card
    private lateinit var enter: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ui.vbox()
        root.addView(ui.wordmark(), lin(top = dp(22)))
        root.addView(ui.display("Two permissions.\nThat's all.", 50f), lin(top = dp(44)))
        root.addView(ui.dim("Glint lights a sliver of the screen edge for the apps you pick, and lets you peek at what arrived without leaving what you're doing. Nothing is sent anywhere.", 15f),
            lin(top = dp(14), bottom = dp(28)))
        rows = ui.card()
        root.addView(rows)
        enter = ui.button("Enter Glint", iconRes = R.drawable.lc_chevrons_right) { Prefs.onboarded = true; finish() }
        scaffold(root, enter)
    }

    override fun onResume() {
        super.onResume()
        val nl = GlowController.hasNotificationAccess()
        // the overlay permission on its own: the accessibility service can stand in for it, but only while it's on
        val ov = GlowController.canOverlay()
        val access = LockOverlay.enabled(this)
        val bat = Reliability.state(this)
        rows.clearRows()
        rows.add(perm("01", "Notification access",
            "So Glint can tell which app just spoke up. It only reads the apps you add.", nl) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        rows.add(perm("02", "Draw over other apps",
            if (!ov && access) "Glows are showing through Glint's accessibility service for now. Allow this too, so they keep working if that's ever switched off."
            else "The glow sits on the very edge while the screen is on, without covering anything.", ov) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        rows.add(perm("03", "Battery, optional",
            when {
                bat.restricted -> "Android has restricted Glint in the background. Open App info and allow unrestricted battery use."
                bat.optimized -> "Battery optimisation is already off for Glint."
                else -> "Some phones put background apps to sleep. Turning this off keeps glows on time."
            }, bat.ok) {
            if (bat.restricted) {
                startActivity(Reliability.appInfoIntent(this))
            } else {
                @SuppressLint("BatteryLife")
                val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                runCatching { startActivity(i) }.onFailure {
                    runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                }
            }
        })
        val overLock = LockOverlay.enabled(this)
        rows.add(perm("04", "Lock screen, optional",
            if (overLock) "Your glows show right on the lock screen."
            else "Turn on Glint in Accessibility settings so glows can show on the lock screen. It reads nothing on screen.",
            overLock) { LockOverlay.explain(this) }
        )
        val wakeOk = LockAccess.ready(this)
        rows.add(perm("05", "Waking the screen, optional",
            if (wakeOk) "Glint can light the screen dimly when something arrives while it's off."
            else "Lets Glint light the screen dimly when something arrives while it's off. Glint posts a silent notification only for this.",
            wakeOk) { allowLockScreen() }
        )
        val ok = nl && (ov || access)
        ui.setButtonEnabled(enter, ok, if (ok) "Enter Glint" else "Allow the first two to continue")
    }

    private fun perm(num: String, title: String, body: String, done: Boolean, go: () -> Unit): View {
        val icon = when (num) {
            "01" -> R.drawable.lc_bell
            "02" -> R.drawable.lc_app_window
            "03" -> R.drawable.lc_battery_charging
            "04" -> R.drawable.lc_lock
            else -> R.drawable.lc_sun
        }
        val status = ui.hbox().apply {
            setPadding(dp(10), dp(5), dp(12), dp(5))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(if (done) 0x2286D3A0 else C.TEXT)
            }
            if (done) addView(ui.lucide(R.drawable.lc_check, 14, C.OK).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(4)
            })
            addView(ui.text(tr(if (done) "Done" else "Allow"), 13f, if (done) C.OK else C.INK, F.semibold))
        }
        val clickable = !done || num != "01" && num != "02"
        val row = ui.item(icon, title, body, status, onClick = if (clickable) go else null)
        row.gravity = android.view.Gravity.TOP
        return row
    }

    private fun allowLockScreen() {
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
        if (code != 4) return
        // Asked before and refused: Android won't ask again, so send them to the switch.
        if (results.firstOrNull() != PackageManager.PERMISSION_GRANTED) openNotificationSettings()
        else if (!LockAccess.fullScreenAllowed(this)) runCatching { startActivity(LockAccess.fullScreenSettings(this)) }
    }

    private companion object {
        const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    }
}
