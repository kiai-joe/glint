package app.glint

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent

/**
 * Everything a corner can change or run. Values on the ruler are whole numbers:
 * brightness and volumes in percent (brightness below 0 is extra dim), timeout, timer and
 * quiet-the-glows as an index into their list of stops.
 */
@SuppressLint("StaticFieldLeak") // stores applicationContext only
object CornerActions {
    private lateinit var ctx: Context
    private val main = Handler(Looper.getMainLooper())

    fun init(c: Context) {
        if (::ctx.isInitialized) return
        ctx = c.applicationContext
        watchTorch()
    }

    // ------------------------------------------------------------------ permissions

    fun canWriteSettings(c: Context = ctx): Boolean = Settings.System.canWrite(c)
    fun writeSettingsIntent(c: Context): Intent =
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + c.packageName))

    fun hasDndAccess(c: Context = ctx): Boolean =
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted
    fun dndIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    /** The permission a swipe action needs, or null. */
    fun needs(a: Corners.Act): String? = when (a) {
        Corners.Act.BRIGHTNESS, Corners.Act.TIMEOUT -> "settings"
        Corners.Act.TOOLS -> null
        else -> null
    }

    fun needs(t: Corners.Tool): String? = when (t) {
        Corners.Tool.ROTATE -> "settings"
        Corners.Tool.DND, Corners.Tool.SOUND -> "dnd"
        Corners.Tool.SCREEN_OFF, Corners.Tool.POWER_MENU, Corners.Tool.SCREENSHOT, Corners.Tool.SHADE -> "access"
        else -> null
    }

    /** Every permission one corner (swipe action, picker tools and gestures) can ask for. */
    fun needsFor(c: Corners.Corner): Set<String> {
        val out = LinkedHashSet<String>()
        needs(c.act)?.let { out.add(it) }
        if (c.act == Corners.Act.RING || c.act == Corners.Act.NOTIF) out.add("dnd")
        if (c.act == Corners.Act.PROFILE) out.add("usage")
        if (c.act == Corners.Act.TOOLS) for (id in c.tools) Corners.Tool.of(id)?.let { t -> needs(t)?.let { out.add(it) } }
        for (g in listOf(c.tap, c.hold, c.doubleTap, c.swipeUp, c.swipeDown)) {
            if (g.startsWith("tool:")) Corners.Tool.of(g.removePrefix("tool:"))?.let { t -> needs(t)?.let { out.add(it) } }
            if (g.startsWith("act:")) {
                val act = Corners.Act.of(g.removePrefix("act:"))
                needs(act)?.let { out.add(it) }
                if (act == Corners.Act.RING || act == Corners.Act.NOTIF) out.add("dnd")
                if (act == Corners.Act.PROFILE) out.add("usage")
            }
        }
        return out
    }

    fun granted(need: String?, c: Context = ctx): Boolean = when (need) {
        "settings" -> canWriteSettings(c)
        "dnd" -> hasDndAccess(c)
        "access" -> LockOverlay.enabled(c)
        "usage" -> Quiet.hasAccess(c)
        else -> true
    }

    /** What a swipe action needs that isn't allowed yet, or null when it's ready. */
    fun missing(a: Corners.Act, c: Context = ctx): String? {
        val need = needs(a) ?: if (a == Corners.Act.PROFILE) "usage" else null
        return need?.takeIf { !granted(it, c) }
    }

    /** What a tool needs that isn't allowed yet, or null when it's ready. */
    fun missing(t: Corners.Tool, c: Context = ctx): String? = needs(t)?.takeIf { !granted(it, c) }

    /** Where to allow [need]. */
    fun permissionIntent(c: Context, need: String): Intent = when (need) {
        "settings" -> writeSettingsIntent(c)
        "dnd" -> dndIntent()
        "usage" -> Quiet.settingsIntent()
        "access" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        else -> Intent(c, PermissionsActivity::class.java)
    }

    /** A tool's description without its "· needs …" note; the screen shows what's missing instead. */
    fun plainSub(t: Corners.Tool): String = t.sub.substringBefore(" · needs").substringBefore(" · Needs")

    fun permissionTitle(need: String): String = when (need) {
        "draw" -> "Draw over other apps"
        "settings" -> "Modify system settings"
        "dnd" -> "Do Not Disturb access"
        "access" -> "Accessibility service"
        "usage" -> "Usage access"
        else -> need
    }

    // ------------------------------------------------------------------ the ruler's scales

    val QUIET_MIN = intArrayOf(0, 15, 30, 60, 120, 240, -1)

    fun timeoutStops(): List<Int> = CornerPrefs.timeoutStops
    fun timerStops(): List<Int> = CornerPrefs.timerStops
    fun volumeStops(): List<Int> = CornerPrefs.volumeStops

    class Scale(
        val min: Int, val max: Int,
        /** Spacing of one step on the tape, in dp. */
        val stepDp: Float,
        val stops: Boolean,
        val title: (Int) -> String,
        val big: (Int) -> String,
        val label: (Int) -> String?,
        val amber: (Int) -> Boolean = { false },
        /** For continuous scales with custom labelled marks, e.g. chosen volume steps. */
        val marks: Set<Int>? = null
    ) {
        fun major(v: Int) = if (marks != null) v in marks else stops || v % 10 == 0
        fun mid(v: Int) = if (marks != null) v % 5 == 0 && v !in marks else !stops && v % 5 == 0
    }

    fun scale(a: Corners.Act): Scale = when (a) {
        Corners.Act.BRIGHTNESS -> Scale(if (CornerPrefs.extraDim) -30 else 0, 100, 4.5f, false,
            { if (it < 0) tr("Extra dim") else tr("Brightness") }, { if (it < 0) "−" + (-it) else it.toString() },
            { if (it % 10 == 0) (if (it < 0) "−" + (-it) else it.toString()) else null }, { it < 0 })
        Corners.Act.TIMEOUT -> {
            val list = timeoutStops()
            Scale(0, (list.size - 1).coerceAtLeast(0), 40f, true, { tr("Screen timeout") },
                { secondsLabel(list.getOrElse(it) { list.last() }) }, { secondsLabel(list.getOrElse(it) { list.last() }) })
        }
        Corners.Act.TIMER -> {
            val list = timerStops()
            Scale(0, (list.size - 1).coerceAtLeast(0), 34f, true, { tr("Timer") },
                { minutesLabel(list.getOrElse(it) { list.last() }) }, { minutesLabel(list.getOrElse(it) { list.last() }) })
        }
        Corners.Act.QUIET -> Scale(0, QUIET_MIN.size - 1, 40f, true, { tr("Quiet glows") },
            { quietLabel(QUIET_MIN[it], true) }, { quietLabel(QUIET_MIN[it], false) }, { it > 0 })
        else -> {
            val marks = volumeStops().toSet()
            Scale(0, 100, 4.5f, false, { tr(volumeWord(a)) }, { it.toString() }, { it.toString() },
                marks = marks)
        }
    }

    private fun volumeWord(a: Corners.Act) = when (a) {
        Corners.Act.RING -> "Ring"
        Corners.Act.ALARM -> "Alarm"
        Corners.Act.NOTIF -> "Notifications"
        Corners.Act.CALL -> "Call"
        else -> "Volume"
    }

    fun secondsLabel(s: Int): String = if (s < 60) trf("%d s", s) else trf("%d min", s / 60)
    fun minutesLabel(m: Int): String = if (m < 60) trf("%d min", m) else if (m % 60 == 0) trf("%d h", m / 60) else trf("%d h %d min", m / 60, m % 60)
    private fun quietLabel(m: Int, big: Boolean): String = when {
        m == 0 -> tr("Off")
        m < 0 -> tr("Morning")
        m < 60 -> if (big) trf("%d min", m) else trf("%dm", m)
        else -> trf("%d h", m / 60)
    }

    /** A line under the big number, e.g. "Glows come back at 17:52". */
    fun detail(a: Corners.Act, v: Int): String? = when (a) {
        Corners.Act.QUIET -> {
            val m = QUIET_MIN[v.coerceIn(0, QUIET_MIN.size - 1)]
            if (m == 0) tr("Glows stay on") else trf("Glows come back at %s", clock(quietUntil(m)))
        }
        Corners.Act.TIMER -> tr("Lift to start the timer")
        else -> null
    }

    private fun clock(at: Long): String = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(at))

    fun quietUntil(minutes: Int): Long {
        if (minutes > 0) return System.currentTimeMillis() + minutes * 60_000L
        return Rules.nextMorning()
    }

    // ------------------------------------------------------------------ reading and setting levels

    private val audio get() = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun stream(a: Corners.Act): Int = when (a) {
        Corners.Act.RING -> AudioManager.STREAM_RING
        Corners.Act.ALARM -> AudioManager.STREAM_ALARM
        Corners.Act.NOTIF -> AudioManager.STREAM_NOTIFICATION
        Corners.Act.CALL -> AudioManager.STREAM_VOICE_CALL
        else -> AudioManager.STREAM_MUSIC
    }

    /** Where the ruler starts. */
    fun current(a: Corners.Act): Int = when {
        a == Corners.Act.BRIGHTNESS -> if (dimLevel > 0) -dimLevel else runCatching {
            val b = Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            Math.round(b * 100f / 255f)
        }.getOrDefault(50)
        a.volume -> runCatching {
            val s = stream(a)
            val max = audio.getStreamMaxVolume(s).coerceAtLeast(1)
            Math.round(audio.getStreamVolume(s) * 100f / max)
        }.getOrDefault(50)
        a == Corners.Act.TIMEOUT -> runCatching {
            val ms = Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT)
            val list = timeoutStops()
            list.indices.minByOrNull { Math.abs(list[it] * 1000 - ms) } ?: 0
        }.getOrDefault(0)
        a == Corners.Act.TIMER -> {
            val list = timerStops()
            list.indices.minByOrNull { Math.abs(list[it] - 5) } ?: 0
        }
        a == Corners.Act.QUIET -> 0
        else -> 0
    }

    /**
     * Applied while sliding (brightness and volumes), so the change is seen and heard at once.
     * Returns a short problem to show, or null.
     */
    fun live(a: Corners.Act, v: Int): String? = when {
        a == Corners.Act.BRIGHTNESS -> setBrightness(v)
        a.volume -> setVolume(a, v)
        else -> null
    }

    /** Lift: anything that only happens at the end. Returns a note to show, or null. */
    fun commit(c: Context, a: Corners.Act, v: Int): String? = when (a) {
        Corners.Act.TIMEOUT -> {
            val list = timeoutStops()
            val secs = list.getOrElse(v) { list.last() }
            if (!canWriteSettings()) tr("Allow Modify system settings in Glint")
            else {
                val ok = runCatching { Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, secs * 1000) }.isSuccess
                if (ok) trf("Screen stays on for %s", secondsLabel(secs))
                else tr("Android did not let Glint change the screen timeout")
            }
        }
        Corners.Act.TIMER -> {
            val list = timerStops()
            startTimer(c, list.getOrElse(v) { list.last() })
        }
        Corners.Act.QUIET -> {
            val m = QUIET_MIN[v.coerceIn(0, QUIET_MIN.size - 1)]
            if (m == 0) { GlowController.pauseUntil(0L); tr("Glows are on") }
            else { val at = quietUntil(m); GlowController.pauseUntil(at); trf("Glows quiet until %s", clock(at)) }
        }
        else -> null
    }

    /** A short confirmation for actions that had no lift-time message of their own. */
    fun confirmation(a: Corners.Act, v: Int): String? = when {
        a == Corners.Act.BRIGHTNESS || a.volume -> {
            val s = scale(a)
            val cur = v.coerceIn(s.min, s.max)
            s.title(cur) + " · " + s.big(cur)
        }
        else -> null
    }

    private var lastBrightAt = 0L

    private fun setBrightness(v: Int): String? {
        if (!canWriteSettings()) return tr("Allow Modify system settings in Glint")
        val cr = ctx.contentResolver
        runCatching {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, if (v <= 0) 1 else Math.round(v * 255f / 100f).coerceIn(1, 255))
        }
        setDim(if (v < 0) -v else 0)
        lastBrightAt = SystemClock.elapsedRealtime()
        return null
    }

    private fun setVolume(a: Corners.Act, v: Int): String? {
        val s = stream(a)
        val max = audio.getStreamMaxVolume(s)
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(s) else 0
        val target = Math.round(v * max / 100f).coerceIn(min, max)
        return runCatching { audio.setStreamVolume(s, target, 0); null as String? }
            .getOrElse { tr("Allow Do Not Disturb access in Glint") }
    }

    // ------------------------------------------------------------------ extra dim

    /** 0..30 below zero; drawn as a dark layer over everything. */
    var dimLevel = 0
        private set

    private fun setDim(level: Int) {
        if (level == dimLevel) return
        dimLevel = level
        CornerController.setDim(level)
    }

    // ------------------------------------------------------------------ toggle back

    /** Tap with "Toggle back": to 0, and back to where it was. Returns what to show. */
    fun toggleBack(a: Corners.Act): String? {
        if (a != Corners.Act.BRIGHTNESS && !a.volume) return null
        val now = current(a)
        val sc = scale(a)
        val target = if (now > 0) { CornerPrefs.setLastLevel(a, now); 0 }
        else CornerPrefs.lastLevel(a).takeIf { it > 0 } ?: 50
        live(a, target)?.let { return it }
        return sc.title(target) + " · " + sc.big(target)
    }

    // ------------------------------------------------------------------ timer, apps, contacts

    private fun startTimer(c: Context, minutes: Int): String? {
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .putExtra(AlarmClock.EXTRA_MESSAGE, tr("Glint timer"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (runCatching { c.startActivity(i) }.isSuccess) trf("Timer set for %s", minutesLabel(minutes))
        else tr("No clock app could start a timer")
    }

    private fun launchIntent(c: Context, pkg: String): Intent? =
        c.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        )

    fun openApp(c: Context, pkg: String): Boolean {
        val i = launchIntent(c, pkg) ?: return false
        return runCatching { c.startActivity(i) }.isSuccess
    }

    /** Opens both apps in a saved pair, best-effort adjacent when Android allows it. */
    fun openPair(c: Context, pair: Corners.AppPair): String {
        val first = launchIntent(c, pair.first) ?: return trf("%s is not installed", Apps.label(pair.first))
        val second = launchIntent(c, pair.second) ?: return trf("%s is not installed", Apps.label(pair.second))
        if (runCatching { c.startActivity(first) }.isFailure) return trf("Could not open %s", Apps.label(pair.first))
        main.postDelayed({
            if (Waker.locked(c)) return@postDelayed
            second.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
            if (runCatching { c.startActivity(second) }.isFailure) {
                launchIntent(c, pair.second)?.let { runCatching { c.startActivity(it) } }
            }
        }, 260)
        return trf("Opening %s & %s", Apps.label(pair.first), Apps.label(pair.second))
    }

    /** Most recent launchable apps first, for Quick profile (needs usage access). */
    fun recentApps(c: Context, limit: Int = 5): List<String> {
        if (!Quiet.hasAccess(c)) return emptyList()
        val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyList()
        val now = System.currentTimeMillis()
        val ev = runCatching { usm.queryEvents(now - 24 * 60 * 60 * 1000L, now) }.getOrNull() ?: return emptyList()
        val e = UsageEvents.Event()
        val out = ArrayList<String>()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType != UsageEvents.Event.MOVE_TO_FOREGROUND) continue
            val p = e.packageName ?: continue
            if (p == c.packageName || p in out) continue
            if (c.packageManager.getLaunchIntentForPackage(p) == null) continue
            out.add(p)
        }
        return out.reversed().take(limit)
    }

    /** Opens the phone app with the number ready; Glint never places the call itself. */
    fun dial(c: Context, number: String): Boolean {
        val i = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { c.startActivity(i) }.isSuccess
    }

    // ------------------------------------------------------------------ tools

    private var torchOn = false
    private var torchWatching = false
    private var lastMediaVolume = -1

    private fun watchTorch() {
        if (torchWatching) return
        torchWatching = true
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        runCatching {
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { torchOn = enabled }
            }, main)
        }
    }

    /** Runs a tool and returns what to show beside the corner. */
    fun runTool(c: Context, t: Corners.Tool): String? {
        val need = needs(t)
        if (!granted(need, c)) return when (need) {
            "dnd" -> tr("Allow Do Not Disturb access in Glint")
            "access" -> tr("Allow accessibility service in Glint")
            "settings" -> tr("Allow Modify system settings in Glint")
            else -> tr("This tool is not allowed yet")
        }
        return when (t) {
            Corners.Tool.FLASHLIGHT -> {
                watchTorch()
                val cm = c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val id = runCatching {
                    cm.cameraIdList.firstOrNull {
                        cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    }
                }.getOrNull() ?: return tr("This phone has no flashlight")
                val next = !torchOn
                if (runCatching { cm.setTorchMode(id, next) }.isFailure) return tr("The camera is busy")
                torchOn = next
                if (next) tr("Flashlight on") else tr("Flashlight off")
            }
            Corners.Tool.DND -> {
                val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val on = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
                runCatching { nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY) }
                    .getOrElse { return tr("Allow Do Not Disturb access in Glint") }
                if (on) tr("Do Not Disturb off") else tr("Do Not Disturb on")
            }
            Corners.Tool.SOUND -> {
                val next = when (audio.ringerMode) {
                    AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
                    AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
                    else -> AudioManager.RINGER_MODE_NORMAL
                }
                if (runCatching { audio.ringerMode = next }.isFailure) return tr("Allow Do Not Disturb access in Glint")
                when (next) {
                    AudioManager.RINGER_MODE_NORMAL -> tr("Ring")
                    AudioManager.RINGER_MODE_VIBRATE -> tr("Vibrate")
                    else -> tr("Silent")
                }
            }
            Corners.Tool.ROTATE -> {
                val cr = c.contentResolver
                val on = Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
                if (runCatching { Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, if (on) 0 else 1) }.isFailure)
                    return tr("Allow Modify system settings in Glint")
                if (on) tr("Auto-rotate off") else tr("Auto-rotate on")
            }
            Corners.Tool.PLAY -> { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); tr("Play / Pause") }
            Corners.Tool.NEXT -> { mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT); tr("Next track") }
            Corners.Tool.PREV -> { mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS); tr("Previous track") }
            Corners.Tool.MUTE -> toggleMuteMedia()
            Corners.Tool.VOLUME_PRESET -> cycleVolumePreset()
            Corners.Tool.WIFI -> {
                val i = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
                if (openFirst(c, listOf(i, Intent(Settings.ACTION_WIFI_SETTINGS)))) tr("Wi-Fi panel opened")
                else tr("Could not open Wi-Fi settings")
            }
            Corners.Tool.BLUETOOTH -> {
                if (openFirst(c, listOf(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)))) tr("Bluetooth settings opened")
                else tr("Could not open Bluetooth settings")
            }
            Corners.Tool.MOBILE_DATA -> {
                val list = if (Build.VERSION.SDK_INT >= 29) listOf(
                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
                    Intent(Settings.ACTION_DATA_ROAMING_SETTINGS),
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                ) else listOf(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
                if (openFirst(c, list)) tr("Internet settings opened")
                else tr("Could not open internet settings")
            }
            Corners.Tool.AIRPLANE -> {
                if (openFirst(c, listOf(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)))) tr("Airplane mode settings opened")
                else tr("Could not open airplane mode settings")
            }
            Corners.Tool.SCREEN_OFF -> {
                if (Build.VERSION.SDK_INT < 28) tr("Screen off needs Android 9 or newer")
                else globalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, tr("Screen off"), tr("Could not turn the screen off"))
            }
            Corners.Tool.POWER_MENU -> globalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG,
                tr("Power menu opened"), tr("Power menu is not available"))
            Corners.Tool.SCREENSHOT -> {
                if (Build.VERSION.SDK_INT < 34) tr("Screenshot needs Android 14 or newer")
                else globalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, tr("Screenshot taken"), tr("Screenshot is not available"))
            }
            Corners.Tool.SHADE -> globalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
                tr("Notification shade opened"), tr("Could not open the notification shade"))
            Corners.Tool.OPEN_GLINT -> {
                val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                if (runCatching { c.startActivity(i) }.isSuccess) tr("Glint opened") else tr("Could not open Glint")
            }
            Corners.Tool.CAMERA -> {
                val list = listOf(
                    Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                    Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)
                )
                if (openFirst(c, list)) tr("Camera opened") else tr("No camera app could open")
            }
            Corners.Tool.AWAKE -> {
                val on = CornerController.toggleAwake()
                if (on) tr("Screen stays on") else tr("Screen sleeps as usual")
            }
            Corners.Tool.CODE -> copyLatestCode(c)
        }
    }

    private fun globalAction(action: Int, ok: String, fail: String): String {
        if (!GlintAccess.connected()) return tr("Accessibility service is not connected")
        return if (GlintAccess.globalAction(action)) ok else fail
    }

    private fun toggleMuteMedia(): String {
        val s = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(s).coerceAtLeast(1)
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(s) else 0
        val cur = runCatching { audio.getStreamVolume(s) }.getOrDefault(max / 2)
        return if (cur > min) {
            lastMediaVolume = cur
            runCatching { audio.setStreamVolume(s, min, 0) }.fold(
                onSuccess = { tr("Media muted") },
                onFailure = { tr("Allow Do Not Disturb access in Glint") }
            )
        } else {
            val restore = lastMediaVolume.takeIf { it > min } ?: Math.round(max * 0.5f).toInt().coerceAtLeast(min + 1)
            val target = restore.coerceIn(min, max)
            runCatching { audio.setStreamVolume(s, target, 0) }.fold(
                onSuccess = { trf("Media volume %d%%", Math.round(target * 100f / max)) },
                onFailure = { tr("Allow Do Not Disturb access in Glint") }
            )
        }
    }

    private fun cycleVolumePreset(): String {
        val s = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(s).coerceAtLeast(1)
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(s) else 0
        val cur = runCatching { Math.round(audio.getStreamVolume(s) * 100f / max) }.getOrDefault(0)
        val presets = intArrayOf(25, 50, 75, 100)
        val next = presets.firstOrNull { it > cur } ?: presets.first()
        val target = Math.round(next * max / 100f).coerceIn(min, max)
        return runCatching { audio.setStreamVolume(s, target, 0) }.fold(
            onSuccess = { trf("Media volume %d%%", next) },
            onFailure = { tr("Allow Do Not Disturb access in Glint") }
        )
    }

    private fun openFirst(c: Context, intents: List<Intent>): Boolean {
        for (i in intents) {
            val copy = Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { c.startActivity(copy); true }.getOrDefault(false)) return true
        }
        return false
    }

    private fun mediaKey(code: Int) {
        runCatching {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    /** Copies the newest verification code from the notification shade (last 15 minutes). */
    fun copyLatestCode(c: Context): String {
        val found = EdgeListener.latestCode(15 * 60_000L) ?: return tr("No recent code to copy")
        val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(tr("Code"), found.code)
        // keep the code out of keyboard suggestions and clipboard previews where Android allows it
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        runCatching { cm.setPrimaryClip(clip) }
        val spaced = if (found.code.length == 6) found.code.substring(0, 3) + " " + found.code.substring(3) else found.code
        return trf("%s copied", spaced) + "\n" + Apps.label(found.pkg) + " · " + timeAgo(found.at)
    }
}
