package app.glint

import android.annotation.SuppressLint
import android.app.NotificationManager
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
        else -> null
    }

    fun needs(t: Corners.Tool): String? = when (t) {
        Corners.Tool.ROTATE -> "settings"
        Corners.Tool.DND, Corners.Tool.SOUND -> "dnd"
        else -> null
    }

    fun granted(need: String?, c: Context = ctx): Boolean = when (need) {
        "settings" -> canWriteSettings(c)
        "dnd" -> hasDndAccess(c)
        else -> true
    }

    // ------------------------------------------------------------------ the ruler's scales

    val TIMEOUTS = intArrayOf(15, 30, 60, 120, 300, 600, 1800)
    val TIMER_MIN = intArrayOf(1, 2, 3, 4, 5, 10, 15, 20, 25, 30, 45, 60, 90, 120)
    /** Quiet the glows: 0 = off, then minutes, then -1 = until morning. */
    val QUIET_MIN = intArrayOf(0, 15, 30, 60, 120, 240, -1)

    class Scale(
        val min: Int, val max: Int,
        /** Spacing of one step on the tape, in dp. */
        val stepDp: Float,
        val stops: Boolean,
        val title: (Int) -> String,
        val big: (Int) -> String,
        val label: (Int) -> String?,
        val amber: (Int) -> Boolean = { false }
    ) {
        fun major(v: Int) = stops || v % 10 == 0
        fun mid(v: Int) = !stops && v % 5 == 0
    }

    fun scale(a: Corners.Act): Scale = when (a) {
        Corners.Act.BRIGHTNESS -> Scale(if (CornerPrefs.extraDim) -30 else 0, 100, 4.5f, false,
            { if (it < 0) tr("Extra dim") else tr("Brightness") }, { if (it < 0) "−" + (-it) else it.toString() },
            { if (it % 10 == 0) (if (it < 0) "−" + (-it) else it.toString()) else null }, { it < 0 })
        Corners.Act.TIMEOUT -> Scale(0, TIMEOUTS.size - 1, 40f, true, { tr("Screen timeout") },
            { secondsLabel(TIMEOUTS[it]) }, { secondsLabel(TIMEOUTS[it]) })
        Corners.Act.TIMER -> Scale(0, TIMER_MIN.size - 1, 34f, true, { tr("Timer") },
            { minutesLabel(TIMER_MIN[it]) }, { minutesLabel(TIMER_MIN[it]) })
        Corners.Act.QUIET -> Scale(0, QUIET_MIN.size - 1, 40f, true, { tr("Quiet glows") },
            { quietLabel(QUIET_MIN[it], true) }, { quietLabel(QUIET_MIN[it], false) }, { it > 0 })
        else -> Scale(0, 100, 4.5f, false, { tr(volumeWord(a)) }, { it.toString() },
            { if (it % 10 == 0) it.toString() else null })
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
            val m = QUIET_MIN[v]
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
            TIMEOUTS.indices.minByOrNull { Math.abs(TIMEOUTS[it] * 1000 - ms) } ?: 2
        }.getOrDefault(2)
        a == Corners.Act.TIMER -> TIMER_MIN.indexOf(5)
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
            if (!canWriteSettings()) tr("Allow Modify system settings in Glint")
            else {
                runCatching { Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, TIMEOUTS[v] * 1000) }
                trf("Screen stays on for %s", secondsLabel(TIMEOUTS[v]))
            }
        }
        Corners.Act.TIMER -> startTimer(c, TIMER_MIN[v])
        Corners.Act.QUIET -> {
            val m = QUIET_MIN[v]
            if (m == 0) { GlowController.pauseUntil(0L); tr("Glows are on") }
            else { val at = quietUntil(m); GlowController.pauseUntil(at); trf("Glows quiet until %s", clock(at)) }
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

    fun openApp(c: Context, pkg: String): Boolean {
        val i = c.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { c.startActivity(i) }.isSuccess
    }

    /** Opens the phone app with the number ready; Glint never places the call itself. */
    fun dial(c: Context, number: String): Boolean {
        val i = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { c.startActivity(i) }.isSuccess
    }

    // ------------------------------------------------------------------ tools

    private var torchOn = false
    private var torchWatching = false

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
        if (!granted(needs(t))) return when (needs(t)) {
            "dnd" -> tr("Allow Do Not Disturb access in Glint")
            else -> tr("Allow Modify system settings in Glint")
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
                nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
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
                runCatching { Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, if (on) 0 else 1) }
                if (on) tr("Auto-rotate off") else tr("Auto-rotate on")
            }
            Corners.Tool.PLAY -> { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); tr("Play / Pause") }
            Corners.Tool.NEXT -> { mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT); tr("Next track") }
            Corners.Tool.PREV -> { mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS); tr("Previous track") }
            Corners.Tool.WIFI -> {
                val i = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
                open(c, i); null
            }
            Corners.Tool.BLUETOOTH -> { open(c, Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); null }
            Corners.Tool.AIRPLANE -> { open(c, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)); null }
            Corners.Tool.AWAKE -> {
                val on = CornerController.toggleAwake()
                if (on) tr("Screen stays on") else tr("Screen sleeps as usual")
            }
            Corners.Tool.CODE -> copyLatestCode(c)
        }
    }

    private fun open(c: Context, i: Intent) {
        runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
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
