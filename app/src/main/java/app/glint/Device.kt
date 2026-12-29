package app.glint

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.net.Uri
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

/** "Quiet while using": hold glows while a chosen app is in front. */
object Quiet {
    val SUGGESTED = listOf(
        "com.google.android.youtube", "com.netflix.mediaclient", "com.amazon.avod.thirdpartyclient",
        "com.disney.disneyplus", "com.showmax.app", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "tv.twitch.android.app", "org.videolan.vlc", "com.mxtech.videoplayer.ad", "com.google.android.apps.youtube.music",
        "com.tencent.ig", "com.activision.callofduty.shooter", "com.dts.freefireth", "jp.konami.pesam",
        "com.ea.gp.fifamobile", "com.supercell.clashofclans", "com.mojang.minecraftpe", "com.roblox.client",
        "com.dstv.now", "com.primevideo"
    )

    fun hasAccess(c: Context): Boolean {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun settingsIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    // what was in front at [fgAt], so each check only reads the events since the last one
    private var fgPkg: String? = null
    private var fgAt = 0L

    /**
     * Package that is currently in front. The first look goes back a day, so a long film or game
     * still counts; after that only the events since the previous look are read.
     */
    @Suppress("DEPRECATION")
    @Synchronized
    fun foreground(c: Context): String? {
        val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val now = System.currentTimeMillis()
        val day = 24 * 60 * 60 * 1000L
        val from = if (fgAt == 0L || now - fgAt > day) { fgPkg = null; now - day } else fgAt - 1000L
        val ev = runCatching { usm.queryEvents(from, now) }.getOrNull() ?: return fgPkg
        val e = UsageEvents.Event()
        var fg = fgPkg
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> fg = e.packageName
                UsageEvents.Event.MOVE_TO_BACKGROUND -> if (fg == e.packageName) fg = null
            }
        }
        fgPkg = fg; fgAt = now
        return fg
    }

    fun shouldHold(c: Context): Boolean {
        val quiet = Prefs.quietApps
        if (quiet.isEmpty() || !hasAccess(c)) return false
        val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) return false
        // on the lock screen nothing is being watched or played
        if ((c.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked) return false
        val fg = foreground(c) ?: return false
        return fg in quiet
    }
}

/** Android's two background restrictions that can stop glows without any in-app sign. */
object Reliability {
    data class State(val optimized: Boolean, val restricted: Boolean) {
        val ok: Boolean get() = optimized && !restricted
    }

    fun state(c: Context): State {
        val pm = c.getSystemService(PowerManager::class.java)
        return State(
            optimized = pm != null && pm.isIgnoringBatteryOptimizations(c.packageName),
            restricted = backgroundRestricted(c)
        )
    }

    private fun backgroundRestricted(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        val am = c.getSystemService(android.app.ActivityManager::class.java)
        return am?.isBackgroundRestricted == true
    }

    @SuppressLint("BatteryLife")
    fun ignoreBatteryIntent(c: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}"))

    fun appInfoIntent(c: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))
}

/** Lock screen glow and waking the screen for new notifications. */
object Waker {
    private val main = Handler(Looper.getMainLooper())

    fun locked(c: Context): Boolean =
        (c.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    // asking Android is a call into the system; the animation asks 30 times a second, so the
    // answer is kept briefly (screen on/off broadcasts update it straight away via [screenChanged])
    @Volatile private var interactiveAt = 0L
    @Volatile private var interactiveNow = true

    fun interactive(c: Context, fresh: Boolean = false): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (fresh || now - interactiveAt > 500L) {
            interactiveNow = (c.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
            interactiveAt = now
        }
        return interactiveNow
    }

    /** The screen turned on or off: forget the kept answer. */
    fun screenChanged() { interactiveAt = 0L }

    /** A new notification lit a glow. */
    fun onArrival(c: Context) {
        if (!interactive(c, fresh = true)) {
            if (Prefs.wake) ifNotInPocket(c) {
                wakeBriefly(c)
                // With accessibility drawing over the lock screen, let the phone show its own lock screen.
                if (Prefs.lockGlow && !GlowController.overLock()) LockActivity.start(c, wake = true)
            }
        } else if (locked(c)) {
            // the accessibility service already draws glows over the lock screen
            if (GlowController.overLock()) return
            if (LockActivity.showing) LockActivity.refresh()
            else if (Prefs.lockGlow) LockActivity.start(c, wake = false)
        }
    }

    /** The user turned the screen on. */
    fun onScreenOn(c: Context) {
        if (!Prefs.lockGlow || LockActivity.showing || GlowController.overLock()) return
        main.postDelayed({
            if (locked(c) && GlowController.activeIds().isNotEmpty() && !LockActivity.showing)
                LockActivity.start(c, wake = false)
        }, 120)
    }

    /** Wakes the screen so the phone's own lock screen can show the glow. */
    @Suppress("DEPRECATION")
    private fun wakeBriefly(c: Context) {
        runCatching {
            val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "glint:wake")
                .acquire(2500)
        }
    }

    /** Runs [go] unless the proximity sensor says the phone is covered. Decides within ~400 ms. */
    private fun ifNotInPocket(c: Context, go: () -> Unit) {
        val sm = c.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val prox = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        if (prox == null) { go(); return }
        var done = false
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (done) return
                done = true
                sm.unregisterListener(this)
                val near = e.values[0] < minOf(prox.maximumRange, 4f)
                if (!near) go()
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.registerListener(l, prox, SensorManager.SENSOR_DELAY_FASTEST)
        main.postDelayed({
            if (!done) { done = true; sm.unregisterListener(l); go() }
        }, 400)
    }
}

/** Screen on/off and unlock broadcasts come from the system; newer Android wants the export flag stated. */
@SuppressLint("UnspecifiedRegisterReceiverFlag")
fun registerSystemReceiver(c: Context, r: android.content.BroadcastReceiver, f: android.content.IntentFilter) {
    // system broadcasts still arrive; other apps can't reach this receiver
    if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED)
    else c.registerReceiver(r, f)
}

/** What Glint needs to put its own screen over the lock screen reliably. */
object LockAccess {
    private const val CHANNEL = "glint_lock"
    private const val NOTIF_ID = 7301

    fun notificationsAllowed(c: Context): Boolean =
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()

    /** Android 14+ lets people switch full-screen notifications off per app. */
    fun fullScreenAllowed(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return runCatching { nm.javaClass.getMethod("canUseFullScreenIntent").invoke(nm) as Boolean }.getOrDefault(false)
    }

    fun ready(c: Context) = notificationsAllowed(c) && fullScreenAllowed(c)

    fun fullScreenSettings(c: Context): Intent =
        Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", Uri.parse("package:" + c.packageName))

    fun postFullScreen(c: Context, target: Intent) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.areNotificationsEnabled()) return
        val ch = NotificationChannel(CHANNEL, tr("Lock screen glow"), NotificationManager.IMPORTANCE_HIGH).apply {
            description = tr("Lets Glint show its dark screen with your glows over the lock screen. Silent.")
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        nm.createNotificationChannel(ch)
        val pi = PendingIntent.getActivity(c, 1, target,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_glint)
            .setContentTitle("Glint")
            .setContentText(tr("A glow is waiting"))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setTimeoutAfter(20_000)
            .build()
        runCatching { nm.notify(NOTIF_ID, n) }
    }

    fun cancel(c: Context) {
        runCatching { (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIF_ID) }
    }
}

/** Turning on Glint's accessibility service, which lets glows show over the lock screen. */
object LockOverlay {
    fun enabled(c: Context): Boolean {
        val flat = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = android.content.ComponentName(c, GlintAccess::class.java)
        return flat.split(":").any { android.content.ComponentName.unflattenFromString(it) == me }
    }

    fun settingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    /** Explains what the accessibility service is for before sending people to switch it on. */
    fun explain(a: android.app.Activity) {
        Dialogs.builder(a)
            .setTitle(tr("Glows on the lock screen"))
            .setMessage(tr("Android only lets an accessibility service draw above the lock screen. Glint also checks window types there so corners can step aside for the keyboard or a fullscreen app. It never reads your screen, what you type or any other content.\n\nIn the next screen, open Glint (it may be under Installed apps or Downloaded apps) and switch it on. If it's greyed out, go to App info for Glint, tap ⋮ and choose Allow restricted settings, then try again."))
            .setPositiveButton(tr("Open settings")) { _, _ -> runCatching { a.startActivity(settingsIntent()) } }
            .setNegativeButton(tr("Not now"), null)
            .show()
    }
}
