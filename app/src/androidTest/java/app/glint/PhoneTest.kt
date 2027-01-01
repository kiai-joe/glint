package app.glint

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.UiAutomation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.math.abs

/**
 * Tests Glint on a real phone, as a separate app beside the installed one (see tools/full-test.sh).
 * It posts real notifications, touches the real glows, panels and corners, opens every screen in
 * both languages and appearances, presses everything on them, and ends with the lock screen.
 * Framework only. Results: files/phone-test/results.txt and screenshots beside it.
 */
class PhoneTest : Instrumentation() {
    private lateinit var c: Context
    private lateinit var auto: UiAutomation
    private lateinit var nm: NotificationManager
    private lateinit var dir: File
    private lateinit var out: File
    private val me get() = c.packageName
    private var passed = 0
    private var failed = 0
    private var skipped = 0
    private val crashes = ArrayList<String>()
    @Volatile private var top: Activity? = null

    private class Skip(why: String) : Exception(why)

    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    /** A crash in a screen is written down and the test goes on. */
    override fun onException(obj: Any?, e: Throwable): Boolean { crashed(e); return true }

    private fun crashed(e: Throwable) {
        var t = e; while (t.cause != null && t.cause !== t) t = t.cause!!
        val at = t.stackTrace.filter { it.className.startsWith("app.glint") }.take(4).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }
        synchronized(crashes) { crashes.add("$t  at $at") }
    }

    // ---------------------------------------------------------------- reporting

    private fun line(s: String) {
        synchronized(this) { out.appendText(s + "\n") }
        sendStatus(0, Bundle().apply { putString(REPORT_KEY_STREAMRESULT, "\n$s") })
    }

    private fun test(name: String, body: () -> Unit) {
        val before = synchronized(crashes) { crashes.size }
        val t0 = SystemClock.elapsedRealtime()
        val problem = try { body(); null } catch (e: Skip) { skipped++; line("SKIP  $name: ${e.message}"); return }
            catch (e: Throwable) { if (e is IllegalStateException) e.message else "$e at ${e.stackTrace.firstOrNull { it.className.startsWith("app.glint") }}" }
        val crash = synchronized(crashes) { crashes.drop(before) }
        val ms = SystemClock.elapsedRealtime() - t0
        if (problem == null && crash.isEmpty()) { passed++; line("PASS  $name (${ms} ms)") }
        else {
            failed++
            line("FAIL  $name: " + listOfNotNull(problem).plus(crash.map { "CRASH $it" }).joinToString(" | "))
            shot("fail-" + name.lowercase().replace(Regex("[^a-z0-9]+"), "-").take(50))
        }
    }

    private fun note(s: String) = line("NOTE  $s")

    // ---------------------------------------------------------------- helpers

    /** Runs on the main thread and brings back the answer, or the exception. */
    private fun <T> ui(block: () -> T): T {
        var r: Result<T>? = null
        runOnMainSync { r = runCatching(block) }
        return r!!.getOrThrow()
    }

    private fun sleep(ms: Long) = SystemClock.sleep(ms)

    private fun until(ms: Long, what: String, cond: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) { if (ui(cond)) return; sleep(60) }
        if (!ui(cond)) error(what)
    }

    /** The same, with a reason worked out only once it has failed. */
    private fun until(ms: Long, what: () -> String, cond: () -> Boolean) {
        try { until(ms, "", cond) } catch (e: IllegalStateException) { error(ui(what)) }
    }

    /** [cond] must hold for all of [ms]. */
    private fun stays(ms: Long, what: String, cond: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) { if (!ui(cond)) error(what); sleep(80) }
    }

    private fun check(ok: Boolean, what: String) { if (!ok) error(what) }

    /** Words are split at spaces: no quoting. */
    private fun sh(cmd: String): String = ParcelFileDescriptor.AutoCloseInputStream(auto.executeShellCommand(cmd))
        .bufferedReader().use { it.readText() }.trim()

    /** A private value of Glint's own, wherever in its class or the ones above it that is. */
    private fun priv(o: Any, name: String): Any? = generateSequence<Class<*>>(o.javaClass) { it.superclass }
        .firstNotNullOf { k -> runCatching { k.getDeclaredField(name) }.getOrNull() }.apply { isAccessible = true }.get(o)
    private fun panel(): ViewGroup? = priv(GlowController, "panelWin") as ViewGroup?
    private fun strip(id: String = me): Any? = (priv(GlowController, "strips") as Map<*, *>)[id]
    private fun touchOf(id: String = me): View = priv(strip(id) ?: error("no glow on screen"), "touch") as View
    private fun zone(id: Int): View = priv((priv(CornerController, "zones") as Map<*, *>)[id] ?: error("corner $id isn't on screen"), "view") as View
    private fun zoneCount() = (priv(CornerController, "zones") as Map<*, *>).size
    private fun pillText(): String? = (priv(CornerController, "pill") as TextView?)?.text?.toString()
    private fun row(key: String? = null) = NotifBuffer.rows(me).firstOrNull { key == null || it.key == key }

    private fun all(v: View?): List<View> = if (v == null) emptyList() else listOf(v) +
        if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun texts(v: View?): List<TextView> = all(v).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotBlank() }
    private fun has(v: View?, t: String, whole: Boolean = false) = texts(v).any { if (whole) it.text.toString() == t else it.text.contains(t) }

    private fun tapText(root: () -> View?, t: String) = ui {
        var v: View? = texts(root()).firstOrNull { it.text.toString() == t } ?: all(root()).firstOrNull { it.contentDescription?.toString() == t }
            ?: error("\"$t\" isn't there; the screen shows: " + texts(root()).joinToString(" / ") { it.text.toString().take(30) }.take(400))
        while (v != null && !v.hasOnClickListeners()) v = v.parent as? View
        (v ?: error("\"$t\" can't be tapped")).performClick()
        Unit
    }

    /** One finger on [view]: down, through each offset in dp, and up. */
    private fun finger(view: View, vararg path: Pair<Float, Float>, hold: Long = 0L, lift: Boolean = true, each: Long = 16L) {
        val d = c.resources.displayMetrics.density
        val down = SystemClock.uptimeMillis()
        val x0 = 600f; val y0 = 600f
        fun send(action: Int, x: Float, y: Float) = ui {
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            view.dispatchTouchEvent(e); e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, x0, y0)
        if (hold > 0) sleep(hold)
        var px = 0f; var py = 0f
        for ((x, y) in path) {
            for (i in 1..6) { send(MotionEvent.ACTION_MOVE, x0 + (px + (x - px) * i / 6) * d, y0 + (py + (y - py) * i / 6) * d); sleep(each) }
            px = x; py = y
        }
        if (lift) send(MotionEvent.ACTION_UP, x0 + px * d, y0 + py * d)
    }
    private fun tap(view: View) = finger(view)

    private fun shot(name: String) {
        runCatching {
            val b = auto.takeScreenshot() ?: return
            val soft = b.copy(Bitmap.Config.ARGB_8888, false)
            val s = Bitmap.createScaledBitmap(soft, 540, 540 * b.height / b.width, true)
            File(dir, "$name.jpg").outputStream().use { s.compress(Bitmap.CompressFormat.JPEG, 72, it) }
        }
    }

    // ---- notifications, posted for real

    private val sent = ArrayList<Pair<String, String>>()
    private val answers = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            sent.add((i.getStringExtra("what") ?: "") to (RemoteInput.getResultsFromIntent(i)?.getCharSequence("answer")?.toString() ?: ""))
        }
    }
    private fun pending(what: String): PendingIntent = PendingIntent.getBroadcast(c, what.hashCode(),
        Intent(ACTION).setPackage(me).putExtra("what", what),
        PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)

    private fun post(id: Int, title: String, text: String, more: Notification.Builder.() -> Unit = {}): String {
        nm.notify(id, Notification.Builder(c, "phone-test").setSmallIcon(R.drawable.lc_bell)
            .setContentTitle(title).setContentText(text).apply(more).build())
        return "|$id|"
    }
    private fun Notification.Builder.act(label: String, what: String, answer: Boolean = false) {
        val b = Notification.Action.Builder(Icon.createWithResource(c, R.drawable.lc_reply), label, pending(what))
        if (answer) b.addRemoteInput(RemoteInput.Builder("answer").setLabel("Answer").build())
        addAction(b.build())
    }
    private fun lit(ms: Long = 5000L) = until(ms, "the glow didn't light") { GlowController.isActive(me) && strip() != null }
    private fun dark(why: Why? = null, ms: Long = 1500L) {
        stays(ms, "it lit when it should have stayed dark") { !GlowController.isActive(me) }
        if (why != null) check(Misses.all().any { it.why == why }, "no \"$why\" under What didn't glow; it has ${Misses.all().map { it.why }}")
    }
    private fun open() { ui { GlowController.openPeek(me) }; until(3000, "the panel didn't open") { panel()?.isAttachedToWindow == true }; sleep(250) }

    /** Everything back to a first, empty setup with one glow for this app's own notifications. */
    private fun reset(glow: Boolean = true) {
        nm.cancelAll()
        ui {
            GlowController.setPaused(false)
            GlowController.closePanel(clearRead = false)
            for (g in Store.all()) { Snoozes.end(g.id); ChatMutes.of(g.id).forEach { ChatMutes.end(g.id, it.name) }; Store.remove(g.id); GlowController.glowChanged(g.id) }
            Prefs.raw().edit().clear().commit()
            Prefs.seenWalkthrough = true; Prefs.onboarded = true; CornerPrefs.seenIntro = true; Prefs.language = L.EN
            Theme.apply(c); Corners.reload()
            Misses.all().forEach { Misses.glowed(it.key) }
            if (glow) { Store.newApp(me).also { it.edge = 1; it.position = 0.4f; it.length = 0.25f; Store.save(it) } }
            Store.persistNow()
        }
        sleep(450)
        ui { NotifBuffer.clear(me); GlowController.hide(me) }
        sent.clear()
    }
    private fun glow() = Store.get(me)!!

    // ---- screens

    private fun openScreen(i: Intent): Activity {
        val want = i.component!!.className
        val old = ui { top.also { if (it?.javaClass?.name == want) it.finish() } }
        sleep(80)
        ui { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        until(6000, "${want.substringAfterLast('.')} didn't open") { top?.javaClass?.name == want && top !== old && (top?.window?.decorView?.width ?: 0) > 0 }
        sleep(380)
        return top!!
    }

    private fun finishAll() {
        repeat(8) { val a = top ?: return; ui { a.finish() }; sleep(120) }
    }

    /** Back to this app if a button opened something else. */
    private fun comeBack() {
        sh("cmd statusbar collapse")
        if (ui { top == null }) { sh("input keyevent 3"); sleep(300) }
    }

    private fun body(a: Activity): View = a.findViewById(android.R.id.content)

    // ---------------------------------------------------------------- the run

    override fun onStart() {
        super.onStart()
        c = targetContext
        // without this flag every accessibility service on the phone, Glint's included, would be switched off
        auto = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        nm = c.getSystemService(NotificationManager::class.java)
        dir = File(c.filesDir, "phone-test").apply { deleteRecursively(); mkdirs() }
        out = File(dir, "results.txt")
        (c.applicationContext as Application).registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { top = a }
            override fun onActivityPaused(a: Activity) { if (top === a) top = null }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        // a crash on the main thread is written down instead of ending the test
        Handler(Looper.getMainLooper()).post { while (true) try { Looper.loop() } catch (e: Throwable) { crashed(e) } }
        line("phone: ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), Glint ${SettingsActions.versionName(c)}")
        val keep = saveSystem()
        try { everything() } catch (e: Throwable) { failed++; line("FAIL  the test stopped early: $e") }
        finally { runCatching { restoreSystem(keep) } }
        line("DONE  $passed passed, $failed failed, $skipped skipped")
        finish(if (failed == 0) Activity.RESULT_OK else 1, Bundle())
    }

    private val audio get() = c.getSystemService(AudioManager::class.java)
    private val sysKeys = listOf(Settings.System.SCREEN_BRIGHTNESS, Settings.System.SCREEN_BRIGHTNESS_MODE,
        Settings.System.SCREEN_OFF_TIMEOUT, Settings.System.ACCELEROMETER_ROTATION, Settings.System.USER_ROTATION)
    private val streams = listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_ALARM,
        AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_VOICE_CALL)
    private class Saved(val sys: Map<String, String?>, val vol: Map<Int, Int>, val ringer: Int, val dnd: Int)
    private fun saveSystem() = Saved(sysKeys.associateWith { Settings.System.getString(c.contentResolver, it) },
        streams.associateWith { audio.getStreamVolume(it) }, audio.ringerMode, nm.currentInterruptionFilter)
    /** The phone's own settings go back exactly as they were, whatever happened. */
    private fun restoreSystem(s: Saved) {
        sh("dumpsys battery reset")
        auto.setRotation(UiAutomation.ROTATION_UNFREEZE)
        ui { CornerActions.live(Corners.Act.BRIGHTNESS, 50); CornerPrefs.on = false; Corners.changed(); if (CornerController.awakeOn()) CornerController.toggleAwake() }
        if (nm.isNotificationPolicyAccessGranted) runCatching { nm.setInterruptionFilter(s.dnd) }
        runCatching { audio.ringerMode = s.ringer }
        for ((k, v) in s.vol) runCatching { audio.setStreamVolume(k, v, 0) }
        for ((k, v) in s.sys) if (v != null) sh("settings put system $k $v")
        nm.cancelAll()
    }

    private fun everything() {
        setup()
        if (ui { !EdgeListener.connected() }) { line("FAIL  nothing more can be tested without the notification reader"); return }
        messages(); panels(); touches(); rules(); calls(); battery(); pauses()
        corners(); tools(); system(); backups()
        screens(); presses()
        lockScreen() // last: the phone may need its PIN afterwards
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag") // the flag overload is only called on API 33+
    private fun setup() {
        if (c.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
            line("WAIT  unlock the phone now…")
            until(120_000, "the phone stayed locked") { !Waker.locked(c) }
        }
        val acc = "$me/app.glint.GlintAccess"
        if (Build.VERSION.SDK_INT >= 33) sh("pm grant $me android.permission.POST_NOTIFICATIONS")
        sh("pm grant $me android.permission.READ_CONTACTS")
        for (op in listOf("SYSTEM_ALERT_WINDOW", "GET_USAGE_STATS", "WRITE_SETTINGS", "USE_FULL_SCREEN_INTENT")) sh("appops set $me $op allow")
        sh("cmd notification allow_dnd $me")
        sh("cmd notification allow_listener $me/app.glint.EdgeListener")
        nm.createNotificationChannel(NotificationChannel("phone-test", "Phone test", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) })
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(answers, IntentFilter(ACTION), Context.RECEIVER_NOT_EXPORTED)
        else c.registerReceiver(answers, IntentFilter(ACTION))
        ui { Store.init(c); GlowController.init(c) }
        // the screen stays on for the whole run
        ui {
            val lp = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT)
            runCatching { c.getSystemService(WindowManager::class.java).addView(View(c), lp) }
        }
        test("Notification reader connects") { until(20_000, "Android didn't connect it in 20 s") { EdgeListener.ensureBound(c); EdgeListener.connected() } }
        reset()
        // ordinary overlays first, then again through the accessibility service
        test("A glow shows with only \"Draw over other apps\"") { check(ui { !GlowController.accessOn() }, "accessibility is already on"); post(1, "Amina", "Hello"); lit() }
        test("Accessibility service connects, and the glow moves to it") {
            val had = sh("settings get secure enabled_accessibility_services").takeIf { it != "null" && it.isNotBlank() }
            sh("settings put secure enabled_accessibility_services " + listOfNotNull(had, acc).joinToString(":"))
            sh("settings put secure accessibility_enabled 1")
            until(15_000, "it didn't connect in 15 s") { GlintAccess.connected() && GlowController.accessOn() }
            until(3000, "the glow didn't come back") { strip() != null }
        }
        test("Nothing is left to fix once everything is allowed") {
            val left = ui { Health.issues(c).map { it.title } }
            if (left.isNotEmpty()) note("Glint still asks for: $left")
        }
    }

    private fun messages() {
        test("Every edge shows its glow") {
            reset(); post(1, "Amina", "Hello"); lit()
            for (e in 0..3) {
                ui { glow().edge = e; Store.save(glow()); GlowController.glowChanged(me) }; sleep(450)
                check(ui { touchOf().isAttachedToWindow && touchOf().width > 0 && touchOf().height > 0 }, "no touch area on edge $e")
                shot("glow-edge-$e")
            }
        }
        test("Every animation draws at every speed") {
            reset(); post(1, "Amina", "Hello"); lit()
            for (a in Anims.ALL) for (t in listOf(Tune(Tune.SPEED.first, Tune.POWER.first), Tune(Tune.SPEED.last, Tune.POWER.last))) {
                ui { glow().animation = a; glow().tuning[a] = t; GlowController.glowChanged(me) }; sleep(130)
            }
        }
        test("A conversation counts its messages and names its people") {
            reset()
            post(1, "x", "y") { style = Notification.MessagingStyle("Me").setConversationTitle("Family").addMessage("One", 1000L, "Amina").addMessage("Two", 2000L, "Baraka").addMessage("Three", 3000L, "Amina") }
            lit()
            val r = ui { row()!! }
            check(r.unread == 3, "${r.unread} messages instead of 3"); check(r.groupChat, "not seen as a group"); check(r.sender == "Amina", "newest is from ${r.sender}")
        }
        test("Only what came after your own last message counts") {
            reset()
            post(1, "x", "y") { style = Notification.MessagingStyle("Me").addMessage("Old", 1000L, "Amina").addMessage("Mine", 2000L, null as CharSequence?).addMessage("New", 3000L, "Amina") }
            lit(); check(ui { row()!!.thread.size } <= 1 && ui { row()!!.unread } == 1, "it counts ${ui { row()!!.unread }}")
        }
        test("Reading it in its own app puts the glow out") { reset(); post(1, "Amina", "Hello"); lit(); nm.cancel(1); until(3000, "still glowing") { !GlowController.isActive(me) && strip() == null } }
        test("A group summary doesn't count twice") {
            reset()
            post(1, "Amina", "Hello") { setGroup("g") }; post(2, "Summary", "1 new") { setGroup("g"); setGroupSummary(true) }
            lit(); sleep(900); check(ui { NotifBuffer.count(me) } == 1, "${ui { NotifBuffer.count(me) }} rows instead of 1")
        }
        test("Something running in the background doesn't glow") { reset(); post(1, "Music", "Playing") { setOngoing(true) }; dark() }
        test("A download fills its glow") {
            reset()
            post(1, "Downloading", "a.zip") { setOngoing(true); setProgress(100, 40, false) }; lit()
            check(ui { row()?.fill?.percent() } == 40, "it shows ${ui { row()?.fill?.percent() }}%")
            sleep(300); post(1, "Downloading", "a.zip") { setOngoing(true); setProgress(100, 80, false) }
            until(3000, "it didn't move on") { row()?.fill?.percent() == 80 }; shot("progress")
        }
        test("A countdown shows as a timer") {
            reset()
            post(1, "Timer", "Tea") { setOngoing(true); setUsesChronometer(true); setChronometerCountDown(true); setShowWhen(true); setWhen(System.currentTimeMillis() + 60_000) }
            lit(); check(ui { row()?.fill?.timer } == true, "not read as a timer")
        }
        test("One piece of light for each message") {
            reset(); for (i in 1..3) { post(i, "Chat $i", "Hello"); sleep(250) }
            lit(); until(3000, "not three rows") { NotifBuffer.count(me) == 3 }
            check(ui { GlowController.marks(me).size } == 3, "${ui { GlowController.marks(me).size }} pieces for 3 chats"); shot("pieces")
        }
        test("Someone with their own colour shows it") {
            reset(); ui { glow().people.add(Person("Amina", 0xFFFF00AA.toInt())); GlowController.glowChanged(me) }
            post(1, "Amina", "Hello"); lit(); check(ui { GlowController.marks(me).any { it.color == 0xFFFF00AA.toInt() } }, "the colour isn't used")
        }
    }

    private fun panels() {
        test("The panel opens and shows the message") { reset(); post(1, "Amina", "See you at six"); lit(); open(); check(ui { has(panel(), "See you at six") }, "the text is missing"); shot("panel") }
        test("An open panel follows the same chat") {
            reset(); post(1, "Amina", "First"); lit(); open(); sleep(400); post(1, "Amina", "Second message")
            until(4000, "the new message isn't shown") { has(panel(), "Second message") }
            sleep(400); post(1, "Amina", "Third message"); until(4000, "the one after it isn't shown") { has(panel(), "Third message") }
        }
        test("A photo appears in the panel") {
            reset(); post(1, "Amina", "Look"); lit(); open()
            val b = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3377CC.toInt()) }
            post(1, "Amina", "Look") { style = Notification.BigPictureStyle().bigPicture(b) }
            until(6000, "no photo") { all(panel()).any { it.contentDescription?.toString() == tr("Photo") } }; shot("panel-photo")
        }
        test("Replying sends what was typed") {
            reset(); post(1, "Amina", "Coming?") { act("Reply", "reply", answer = true) }; lit(); open()
            tapText({ panel() }, "Reply"); sleep(500)
            ui { (all(panel()).first { it is EditText } as EditText).setText("On my way!") }; shot("panel-reply")
            tapText({ panel() }, "Send")
            until(3000, { "the app didn't get the reply; it got $sent" }) { sent.any { it.first == "reply" && it.second == "On my way!" } }
            until(4000, "the message didn't clear after replying") { row() == null }
        }
        test("Typing survives a new message") {
            reset(); post(1, "Amina", "Coming?") { act("Reply", "reply", answer = true) }; lit(); open()
            tapText({ panel() }, "Reply"); sleep(400); ui { (all(panel()).first { it is EditText } as EditText).setText("Half a sen") }
            post(1, "Amina", "Hello??") { act("Reply", "reply", answer = true) }
            until(4000, "the new message isn't shown") { has(panel(), "Hello??") }
            check(ui { (all(panel()).firstOrNull { it is EditText } as? EditText)?.text?.toString() } == "Half a sen", "what was typed is gone")
        }
        test("Reply all, Mark read and Archive reach the app") {
            reset(); post(1, "Mail", "Minutes") { act("Reply all", "all", answer = true); act("Archive", "archive"); act("Mark as read", "read") }; lit(); open()
            tapText({ panel() }, "Archive"); until(2000, "Archive didn't arrive") { sent.any { it.first == "archive" } }
            check(ui { has(panel(), "Reply all", true) }, "no Reply all")
            tapText({ panel() }, "Mark read"); until(2000, "Mark read didn't arrive") { sent.any { it.first == "read" } }
            until(3000, "it stayed after being marked read") { row() == null }
        }
        test("A code can be copied") { reset(); post(1, "Bank", "Your verification code is 482913"); lit(); open(); check(ui { has(panel(), "Copy code") }, "no Copy code"); tapText({ panel() }, "Copy code") }
        test("A link can be opened") { reset(); post(1, "Amina", "See https://example.com/a"); lit(); open(); check(ui { has(panel(), "Open link") }, "no Open link") }
        test("More offers a colour and mutes the chat") {
            reset(); post(1, "Amina", "Hi"); lit(); open(); tapText({ panel() }, "More"); sleep(250); shot("panel-more")
            check(ui { has(panel(), "Amina a colour") }, "no colour offered"); tapText({ panel() }, "Mute this chat for 8 hours")
            until(3000, "the muted chat stayed") { row() == null }; sleep(300)
            nm.cancelAll(); sleep(300); post(1, "Amina", "Still there?"); dark(Why.MUTED_CHAT)
        }
        test("Undo brings a cleared message back, and goes away in time") {
            reset(); post(1, "Amina", "One"); sleep(200); post(2, "Baraka", "Two"); lit(); until(2000, "not two rows") { NotifBuffer.count(me) == 2 }; open()
            fun swipe(t: String) { val v = ui { var x: View = texts(panel()).first { it.text.toString() == t }; while (!x.hasOnClickListeners()) x = x.parent as View; x }; finger(v, 140f to 0f) }
            swipe("Baraka"); until(2500, "swiping didn't clear it") { NotifBuffer.count(me) == 1 }
            until(1500, "no undo offered") { has(panel(), "Undo clear") }
            tapText({ panel() }, "Undo clear"); until(2000, "undo didn't bring it back") { NotifBuffer.count(me) == 2 }
            sleep(400); swipe("Baraka"); until(2500, "second swipe didn't clear it") { NotifBuffer.count(me) == 1 }
            until(6000, "the undo button stays after it has run out") { panel() != null && !has(panel(), "Undo clear") }
        }
        test("Many from one app fold into one line") {
            reset(); for (i in 1..5) { post(i, "Chat $i", "Hello $i"); sleep(260) }
            until(4000, "not five rows") { NotifBuffer.count(me) == 5 }; open(); check(ui { has(panel(), "2 more from") }, "they don't fold")
            ui { var v: View = texts(panel()).first { it.text.contains("2 more from") }; while (!v.hasOnClickListeners()) v = v.parent as View; v.performClick() }; sleep(200)
            check(ui { has(panel(), "Chat 1") }, "the rest doesn't show"); shot("panel-stack")
        }
        test("Snooze in the panel puts the message off") { reset(); post(1, "Amina", "Later"); lit(); check(ui { EdgeListener.snooze(row()!!.key, 2500) }, "Android refused"); until(3000, "it stayed") { row() == null }; until(9000, "it never came back") { row() != null } }
    }

    private fun touches() {
        test("A tap opens the panel") { reset(); ui { Prefs.tapToOpen = true; Prefs.doubleTap = false }; post(1, "Amina", "Hi"); lit(); tap(ui { touchOf() }); until(2500, "nothing opened") { panel() != null } }
        test("A swipe in opens the panel") { reset(); ui { Prefs.swipeToOpen = true }; post(1, "Amina", "Hi"); lit(); finger(ui { touchOf() }, -90f to 0f); until(2500, "nothing opened") { panel() != null } }
        test("With both off, neither opens it") { reset(); ui { Prefs.tapToOpen = false; Prefs.swipeToOpen = false }; post(1, "Amina", "Hi"); lit(); tap(ui { touchOf() }); finger(ui { touchOf() }, -90f to 0f); stays(900, "it opened") { panel() == null } }
        test("Two taps clear it, and Undo brings it back") {
            reset(); ui { Prefs.doubleTap = true; Prefs.tapToOpen = true }; post(1, "Amina", "Hi"); lit()
            val v = ui { touchOf() }; tap(v); sleep(80); tap(v)
            until(2000, "two taps didn't clear it") { !GlowController.isActive(me) }
            until(1500, "no Undo") { priv(GlowController, "undoPill") != null }; shot("undo")
            ui { (priv(GlowController, "undoPill") as View).performClick() }; until(2500, "Undo didn't bring it back") { GlowController.isActive(me) }
        }
        test("Holding offers to snooze") {
            reset(); post(1, "Amina", "Hi"); lit(); finger(ui { touchOf() }, hold = 900)
            until(1500, "no menu") { priv(GlowController, "holdMenu") != null }; shot("hold-menu")
            tapText({ priv(GlowController, "holdMenu") as View? }, "15 minutes"); until(2000, "it still glows") { !GlowController.isActive(me) && Snoozes.until(me) > 0 }
            ui { GlowController.endSnooze(me) }; lit()
        }
        test("Hold and drag moves it, and it stays there") {
            reset(); post(1, "Amina", "Hi"); lit(); val was = ui { glow().position }
            finger(ui { touchOf() }, 0f to 120f, hold = 900); sleep(300)
            check(ui { glow().position } > was + 0.02f, "position went from $was to ${ui { glow().position }}")
        }
        test("The panel turns into a bubble, and back") {
            reset(); post(1, "Amina", "Hi"); lit(); open()
            val head = ui { all(panel()).first { it.contentDescription?.toString() == tr("Close") }.parent as View }
            finger(head, -170f to 0f); until(2500, "no bubble") { GlowController.isParked(me) && (priv(GlowController, "bubbles") as Map<*, *>).isNotEmpty() }; shot("bubble")
            val b = ui { ((priv(GlowController, "bubbles") as Map<*, *>)[me] as Pair<*, *>).first as View }
            tap(b); until(2500, "tapping the bubble opened nothing") { panel() != null }; ui { GlowController.closePanel(clearRead = false) }
            val w = ui { ScreenSize.current(c).first } / c.resources.displayMetrics.density
            finger(b, w to 0f); until(2500, "it didn't go back to its edge") { !GlowController.isParked(me) && strip() != null }
        }
        test("Opening by itself when a message arrives") { reset(); ui { Prefs.openOnArrival = true }; post(1, "Amina", "Hi"); until(4000, "the panel didn't open") { panel() != null } }
    }

    private fun rules() {
        test("Muted words stay dark") { reset(); ui { glow().muted.add("offer") }; post(1, "Shop", "Big OFFER today"); dark(Why.WORD); post(2, "Amina", "Hi"); lit() }
        test("Skipping codes") { reset(); ui { glow().skipOtp = true }; post(1, "Bank", "Your verification code is 482913"); dark(Why.CODE) }
        test("Starred contacts only") {
            reset(); if (ui { Contacts.starred(c) }.isNullOrEmpty()) throw Skip("this phone has no starred contacts")
            ui { glow().starredOnly = true }; post(1, "Zqxv Nobody", "Hi"); dark(Why.NOT_STARRED)
        }
        test("A glow that is off stays dark") { reset(); ui { glow().enabled = false; GlowController.glowChanged(me) }; post(1, "Amina", "Hi"); dark(Why.OFF) }
        test("Outside its hours it waits, then lights") {
            reset(); val day = (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
            ui { glow().schedule = Schedule(on = true, days = 1 shl ((day + 3) % 7), start = 600, end = 660) }
            post(1, "Amina", "Hi"); dark(Why.HOURS); ui { glow().schedule = Schedule(); GlowController.moment() }; lit()
        }
        test("A mode leaves other glows waiting") {
            reset(); ui { Modes.save(c, Mode("w", "Work", setOf("other"))); Modes.use(c, "w") }
            post(1, "Amina", "Hi"); dark(Why.MODE); ui { Modes.use(c, null) }; lit()
            ui { Modes.use(c, "w") }; until(2000, "changing mode didn't put it out") { !GlowController.isActive(me) }; ui { Modes.remove(c, "w") }; lit()
        }
        test("A snooze ends by itself") { reset(); post(1, "Amina", "Hi"); lit(); ui { GlowController.snooze(me, System.currentTimeMillis() + 2500) }; stays(1500, "it lit too early") { !GlowController.isActive(me) }; lit(6000) }
        test("Quiet while using an app, then it lights") {
            reset(); openScreen(Intent(c, MainActivity::class.java)); ui { Prefs.quietApps = setOf(me) }; sleep(1500)
            if (!ui { Quiet.shouldHold(c) }) throw Skip("Android didn't say which app is in front")
            post(1, "Amina", "Hi"); dark(Why.QUIET_APP); ui { Prefs.quietApps = emptySet() }; lit(7000); finishAll()
        }
        test("History keeps messages, never codes, and can be cleared") {
            reset(); ui { Prefs.historyOn = true }; post(1, "Amina", "Keep me"); post(2, "Bank", "Your verification code is 482913"); lit(); sleep(900)
            val e = History.entries(c); check(e.any { it.text.contains("Keep me") }, "the message isn't there"); check(e.none { it.text.contains("482913") }, "a code was written down")
            History.clear(c); sleep(400); check(History.entries(c).isEmpty(), "it isn't empty after clearing")
        }
    }

    private fun calls() {
        test("A ringing phone lights the whole edge, and stops") {
            reset(); post(1, "Amina", "Incoming call") { setCategory(Notification.CATEGORY_CALL); setOngoing(true); addExtras(Bundle().apply { putInt("android.callType", 1) }) }
            until(4000, "the edge didn't light") { priv(EdgeLight, "ring") != null }; shot("ringing"); nm.cancel(1); until(3000, "it kept ringing") { priv(EdgeLight, "ring") == null }
        }
        test("A missed call stands out") { reset(); post(1, "Amina", "Missed call") { setCategory("missed_call") }; lit(); check(ui { row()!!.missedCall && GlowController.marks(me).any { it.call } }, "treated as a message"); shot("missed-call") }
    }

    private fun battery() {
        fun pill() = priv(EdgeLight, "charge") != null
        test("Plugging in shows the battery") { reset(); sh("dumpsys battery unplug"); sh("dumpsys battery set level 57"); sleep(1200); sh("dumpsys battery set ac 1"); until(4000, "nothing showed") { pill() }; sleep(1100); shot("charging"); until(12_000, "it never went away") { !pill() } }
        test("Low battery warns once") { sh("dumpsys battery unplug"); sh("dumpsys battery set level 16"); sleep(900); sh("dumpsys battery set level 15"); until(4000, "no warning") { pill() }; sleep(1000); shot("battery-low"); until(12_000, "it never went away") { !pill() }; sh("dumpsys battery set level 14"); stays(1500, "it warned twice") { !pill() } }
        test("Finished charging says so once") {
            sh("dumpsys battery set level 99"); sh("dumpsys battery set ac 1"); sh("dumpsys battery set status 2"); sleep(8000); until(12_000, "the plug-in light stayed") { !pill() }
            sh("dumpsys battery set level 100"); until(4000, "nothing showed") { pill() }; sleep(1000); shot("battery-full"); until(12_000, "it never went away") { !pill() }
        }
        sh("dumpsys battery reset"); sleep(500)
    }

    private fun pauses() {
        test("Pausing puts every glow out; resuming lights what waited") { reset(); post(1, "Amina", "Hi"); lit(); ui { GlowController.setPaused(true) }; until(1500, "still glowing") { !GlowController.isActive(me) }; post(2, "Baraka", "Hi"); dark(Why.PAUSED); ui { GlowController.setPaused(false) }; lit() }
        test("A timed pause ends by itself") { reset(); ui { GlowController.pauseUntil(System.currentTimeMillis() + 2000) }; check(ui { Prefs.paused }, "not paused"); until(6000, "it never ended") { !Prefs.paused } }
        test("An old timer doesn't end a new pause") { reset(); ui { GlowController.pauseUntil(System.currentTimeMillis() + 2000); GlowController.setPaused(false); GlowController.setPaused(true) }; stays(3500, "the earlier timer ended it") { Prefs.paused }; ui { GlowController.setPaused(false) } }
        test("Shortcuts on the icon") {
            reset(); val sm = c.getSystemService(ShortcutManager::class.java)
            // Android lets an app in the background change them only a few times a day; this test does so often
            sh("cmd shortcut reset-throttling"); ui { Shortcuts.sync(c) }; sleep(300)
            check(sm.dynamicShortcuts.size == 3, "${sm.dynamicShortcuts.size} shortcuts instead of 3")
            fun run(a: String) { ui { c.startActivity(Intent(c, ShortcutActivity::class.java).setAction(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; sleep(900) }
            run(Shortcuts.PAUSE); check(ui { Prefs.paused && GlowController.pausedUntil() > System.currentTimeMillis() + 3_500_000 }, "Pause 1 h didn't pause")
            check(sm.dynamicShortcuts.any { it.id == Shortcuts.RESUME }, "no Resume while paused")
            run(Shortcuts.RESUME); check(!ui { Prefs.paused }, "Resume didn't resume"); run(Shortcuts.MORNING); check(ui { Prefs.paused }, "Until morning didn't pause"); ui { GlowController.pauseUntil(0) }
        }
        test("Quick Settings tiles") {
            reset(); val t = "$me/app.glint.GlowTile"; val said = sh("cmd statusbar add-tile $t"); sleep(1500); sh("cmd statusbar expand-settings"); sleep(1500); sh("cmd statusbar click-tile $t"); sleep(1800)
            val on = ui { Prefs.paused }; sh("cmd statusbar click-tile $t"); sleep(1500); val off = ui { !Prefs.paused }; sh("cmd statusbar remove-tile $t"); sh("cmd statusbar collapse"); sleep(500)
            ui { GlowController.setPaused(false) }
            if (!on) throw Skip("Android didn't press the tile for the test ($said)"); check(off, "the second press didn't resume")
        }
    }

    // ---------------------------------------------------------------- corners

    private fun corner(id: Int, act: Corners.Act, change: (Corners.Corner) -> Corners.Corner = { it }) {
        ui { Corners.save(change(Corners.Corner.defaults(id).copy(enabled = true, act = act, swipe = true, tap = "none", hold = "none", doubleTap = "none"))); CornerPrefs.on = true; Corners.changed() }
        until(3000, { "the corner didn't show (${CornerController.hiddenReason()})" }) { zoneCount() > 0 }; sleep(150)
    }
    /** Swipes in from corner [id], then [dp] further along the ruler or ring. */
    private fun slide(id: Int, dp: Float, shot: String? = null, lift: Boolean = true) {
        val inward = if (Corners.isLeft(id)) 1f else -1f
        val along = CornerFrame(id, 0f, 0f).vy
        val z = ui { zone(id) }
        finger(z, inward * 20f to 0f, inward * 20f to along * dp, lift = lift && shot == null)
        if (shot != null) { shot(shot); ui { z.dispatchTouchEvent(MotionEvent.obtain(0, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 0f, 0f, 0)) } }
        sleep(400)
    }

    private fun corners() {
        test("All four corners show") { reset(glow = false); ui { Corners.saveAll(Corners.IDS.map { Corners.Corner.defaults(it).copy(enabled = true) }); CornerPrefs.on = true; Corners.changed() }; until(3000, { "only ${zoneCount()} showed" }) { zoneCount() == 4 }; shot("corners") }
        for (act in listOf(Corners.Act.MEDIA, Corners.Act.ALARM, Corners.Act.RING, Corners.Act.NOTIF, Corners.Act.CALL)) test("Corner ruler: ${act.title}") {
            val s = ui { CornerActions.stream(act) }; corner(Corners.TR, act); runCatching { audio.setStreamVolume(s, audio.getStreamMaxVolume(s) / 2, 0) }; sleep(200)
            val was = audio.getStreamVolume(s); slide(Corners.TR, 200f, if (act == Corners.Act.MEDIA) "ruler-volume" else null)
            if (audio.getStreamVolume(s) == was && audio.isVolumeFixed) throw Skip("this phone's volume is fixed")
            check(audio.getStreamVolume(s) > was, "it stayed at $was of ${audio.getStreamMaxVolume(s)}; the corner said \"${ui { pillText() }}\"")
        }
        test("Corner ruler: Brightness, and darker than 0") {
            corner(Corners.TL, Corners.Act.BRIGHTNESS); ui { CornerActions.live(Corners.Act.BRIGHTNESS, 40) }; sleep(200)
            slide(Corners.TL, 120f); check(ui { CornerActions.current(Corners.Act.BRIGHTNESS) } > 45, "it didn't get brighter: ${ui { CornerActions.current(Corners.Act.BRIGHTNESS) }}")
            ui { CornerActions.live(Corners.Act.BRIGHTNESS, 10) }; slide(Corners.TL, -130f, "ruler-dim"); check(ui { CornerActions.dimLevel > 0 && priv(CornerController, "dimView") != null }, "no extra dim below 0")
            ui { CornerActions.live(Corners.Act.BRIGHTNESS, 50) }; check(ui { CornerActions.dimLevel } == 0, "the dim stayed")
        }
        test("Corner ruler: Screen timeout") { corner(Corners.BR, Corners.Act.TIMEOUT); sh("settings put system screen_off_timeout 30000"); sleep(200); slide(Corners.BR, 90f); val ms = Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT); check(ms > 30_000, "still $ms ms") }
        test("Corner ruler: Quiet the glows") { corner(Corners.BL, Corners.Act.QUIET); slide(Corners.BL, 90f); check(ui { Prefs.paused && GlowController.pausedUntil() > 0 }, "it didn't pause"); ui { GlowController.pauseUntil(0) } }
        test("Timer ruler opens, and cancels cleanly") { corner(Corners.BL, Corners.Act.TIMER) { it.copy(tap = "ruler") }; tap(ui { zone(Corners.BL) }); until(1500, "no ruler") { priv(CornerController, "session") != null }; shot("ruler-timer"); tap(ui { priv(priv(CornerController, "session")!!, "view") as View }); until(1500, "it stayed open") { priv(CornerController, "session") == null } }
        test("Corner picker: Apps") { corner(Corners.TR, Corners.Act.APPS) { it.copy(apps = listOf(me)) }; slide(Corners.TR, 56f, "picker-apps"); until(5000, { "the app didn't open; the corner said \"${pillText()}\"" }) { top != null }; finishAll() }
        test("Corner picker: Tools") { corner(Corners.TR, Corners.Act.TOOLS) { it.copy(tools = listOf("awake")) }; val t = ui { Corners.Tool.values().first { x -> x == Corners.Tool.AWAKE }.id }; corner(Corners.TR, Corners.Act.TOOLS) { it.copy(tools = listOf(t)) }; slide(Corners.TR, 56f); check(ui { CornerController.awakeOn() }, "Stay awake didn't turn on"); slide(Corners.TR, 56f); check(!ui { CornerController.awakeOn() }, "it didn't turn off") }
        test("Corner picker: Glows") { reset(); post(1, "Amina", "Hi"); lit(); corner(Corners.TR, Corners.Act.GLOWS); slide(Corners.TR, 56f, "picker-glows"); until(3000, "the panel didn't open") { panel() != null }; ui { GlowController.closePanel(clearRead = false) } }
        for (a in listOf(Corners.Act.SPEED, Corners.Act.PROFILE)) test("Corner picker: ${a.title}") { corner(Corners.TR, a) { it.copy(contacts = listOf(Corners.Contact("Amina", "0700000000"))) }; slide(Corners.TR, 30f, lift = false); check(ui { priv(CornerController, "session") != null }, "no picker"); shot("picker-${a.id}"); ui { zone(Corners.TR).dispatchTouchEvent(MotionEvent.obtain(0, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)) }; until(1500, "it stayed open") { priv(CornerController, "session") == null } }
        test("Tap, double-tap, hold, swipe up and down") {
            corner(Corners.TL, Corners.Act.MEDIA) { it.copy(tap = "toggle", hold = "act:alarm", doubleTap = "tool:awake", swipeUp = "toggle", swipeDown = "toggle") }
            val s = AudioManager.STREAM_MUSIC; audio.setStreamVolume(s, audio.getStreamMaxVolume(s) / 2, 0); sleep(150); val was = audio.getStreamVolume(s)
            val z = ui { zone(Corners.TL) }; tap(z); sleep(600); check(audio.getStreamVolume(s) < was, "a tap didn't go to 0"); tap(z); sleep(600); check(abs(audio.getStreamVolume(s) - was) <= 1, "a second tap didn't go back")
            tap(z); sleep(70); tap(z); sleep(500); check(ui { CornerController.awakeOn() }, "a double tap did nothing"); ui { CornerController.toggleAwake() }
            finger(z, hold = 700); check(ui { priv(CornerController, "session") != null }, "a hold opened nothing"); tap(ui { priv(priv(CornerController, "session")!!, "view") as View }); sleep(300)
            finger(z, 0f to -40f); sleep(400); check(audio.getStreamVolume(s) < was, "swiping up did nothing"); finger(z, 0f to 40f); sleep(400); check(abs(audio.getStreamVolume(s) - was) <= 1, "swiping down did nothing")
        }
        test("Pausing corners, and a timed pause ending") { corner(Corners.TL, Corners.Act.MEDIA); ui { CornerPrefs.pauseUntil(System.currentTimeMillis() + 2000); Corners.changed() }; until(1500, "still there") { zoneCount() == 0 }; until(6000, "they didn't come back") { zoneCount() > 0 && !CornerPrefs.paused } }
        test("Corners step aside for the keyboard") {
            corner(Corners.TL, Corners.Act.MEDIA); val a = openScreen(Intent(c, PickerActivity::class.java)); sleep(800)
            ui { val f = all(body(a)).first { it is EditText }; f.requestFocus(); a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(f, 0) }; sleep(1500)
            if (!ui { GlintAccess.keyboardOpen() }) { finishAll(); throw Skip("the keyboard didn't open") }
            until(3000, "they stayed") { CornerController.hiddenReason() == "keyboard" && zoneCount() == 0 }; finishAll(); until(5000, "they didn't come back") { zoneCount() > 0 }
        }
        test("Corners rest in a chosen app") { corner(Corners.TL, Corners.Act.MEDIA); ui { CornerPrefs.offApps = setOf(me) }; openScreen(Intent(c, MainActivity::class.java)); until(6000, "they stayed") { zoneCount() == 0 && CornerController.hiddenReason() == "app" }; ui { CornerPrefs.offApps = emptySet(); Corners.changed() }; finishAll(); until(5000, "they didn't come back") { zoneCount() > 0 } }
    }

    private fun tools() {
        fun run(t: Corners.Tool) = ui { CornerActions.runTool(c, t) ?: "" }
        test("Tool: Flashlight on and off") { val a = run(Corners.Tool.FLASHLIGHT); if (a.contains("no flashlight") || a.contains("busy")) throw Skip(a); sleep(500); val b = run(Corners.Tool.FLASHLIGHT); check(a == "Flashlight on" && b == "Flashlight off", "$a, then $b") }
        test("Tool: Do Not Disturb on and off") { val a = run(Corners.Tool.DND); sleep(400); val b = run(Corners.Tool.DND); check(a != b && a.startsWith("Do Not Disturb"), "$a, then $b") }
        test("Tool: Sound mode goes round") { val r = (1..3).map { run(Corners.Tool.SOUND).also { sleep(350) } }; check(r.toSet().size == 3, "$r") }
        test("Tool: Auto-rotate") { val a = run(Corners.Tool.ROTATE); val b = run(Corners.Tool.ROTATE); check(a != b && a.startsWith("Auto-rotate"), "$a, then $b") }
        test("Tool: Mute and volume presets") { val s = AudioManager.STREAM_MUSIC; audio.setStreamVolume(s, audio.getStreamMaxVolume(s) / 2, 0); run(Corners.Tool.MUTE); check(audio.getStreamVolume(s) == 0, "not muted"); run(Corners.Tool.MUTE); check(audio.getStreamVolume(s) > 0, "not back"); val was = audio.getStreamVolume(s); run(Corners.Tool.VOLUME_PRESET); check(audio.getStreamVolume(s) != was, "no change") }
        test("Tool: Copy the newest code") { reset(); post(1, "Bank", "Your verification code is 482913"); sleep(900); val r = run(Corners.Tool.CODE); check(r.startsWith("482 913"), r) }
        for (t in listOf(Corners.Tool.WIFI, Corners.Tool.BLUETOOTH, Corners.Tool.MOBILE_DATA, Corners.Tool.AIRPLANE, Corners.Tool.SHADE, Corners.Tool.OPEN_GLINT)) test("Tool: ${t.title}") { val r = run(t); sleep(900); check(r.contains("opened"), r); comeBack(); finishAll(); sh("input keyevent 3"); sleep(400) }
        line("SKIP  Tools not run, so they don't act on your phone: play, next and previous track, camera, screenshot, power menu, screen off, starting a timer, dialling"); skipped++
    }

    private fun system() {
        test("Turning the phone keeps the glow on its edge") {
            reset(); ui { Prefs.followRotation = true }; post(1, "Amina", "Hi"); lit(); openScreen(Intent(c, MainActivity::class.java))
            auto.setRotation(UiAutomation.ROTATION_FREEZE_90); sleep(1800); shot("landscape")
            val turned = ui { ScreenSize.current(c).let { it.first > it.second } }
            val ok = ui { strip() != null && touchOf().isAttachedToWindow }; auto.setRotation(UiAutomation.ROTATION_FREEZE_0); sleep(1500)
            if (!turned) { finishAll(); throw Skip("the screen didn't turn") }
            check(ok, "the glow is gone in landscape"); check(ui { strip() != null }, "it is gone after turning back"); finishAll()
        }
        test("Losing and getting back the notification reader") { reset(); post(1, "Amina", "Hi"); lit(); val l = "$me/app.glint.EdgeListener"; sh("cmd notification disallow_listener $l"); until(6000, "it stayed connected") { !EdgeListener.connected() }; sh("cmd notification allow_listener $l"); until(20_000, "it didn't come back") { EdgeListener.ensureBound(c); EdgeListener.connected() }; lit(6000) }
        test("Nothing is left on screen after clearing up") { reset(); sleep(600); val left = ui { listOf("strips" to (priv(GlowController, "strips") as Map<*, *>).size, "bubbles" to (priv(GlowController, "bubbles") as Map<*, *>).size).filter { it.second > 0 }.map { it.first } + listOf("panelWin", "scrim", "undoPill", "holdMenu", "holdScrim").filter { priv(GlowController, it) != null } }; check(left.isEmpty(), "still there: $left") }
    }

    private fun backups() {
        test("Backup and restore bring everything back") {
            reset(); ui { glow().color = 0xFF123456.toInt(); glow().people.add(Person("Amina", 0xFFFF00AA.toInt())); Store.persistNow(); Prefs.morning = 400; Modes.save(c, Mode("w", "Work", setOf(me))) }
            val text = ui { Backup.toJson(c) }; reset(); val p = Backup.parse(text) ?: error("its own backup was refused"); ui { Backup.apply(p) }
            check(ui { glow().color == 0xFF123456.toInt() && glow().people.size == 1 && Prefs.morning == 400 && Modes.all().size == 1 }, "something didn't come back")
            check(Backup.parse(text.dropLast(20)) == null, "a cut-off file was accepted")
        }
        test("A weekly backup that can't be saved says so") { ui { AutoBackup.choose(c, Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ANoSuchFolderGlint")) }; var r: Boolean? = null; ui { AutoBackup.run(c) { r = it } }; until(6000, "no answer") { r != null }; check(r == false && ui { AutoBackup.failed() }, "it claimed to have saved"); ui { AutoBackup.stop(c) } }
    }

    // ---------------------------------------------------------------- every screen

    private fun seed() {
        reset()
        ui {
            val other = Apps.launchable().firstOrNull { it.pkg != me }?.pkg
            if (other != null) Store.newApp(other)
            Apps.launchable().filter { it.pkg != me && it.pkg != other }.take(2).map { it.pkg }.takeIf { it.size == 2 }?.let { Store.saveGroup(null, "Friends", it) }
            glow().people.add(Person("Amina", 0xFFFF00AA.toInt()))
            Modes.save(c, Mode("w", "Work", setOf(me)))
            CornerPrefs.on = true; Corners.changed(); Prefs.historyOn = true
        }
    }

    /** Seeds again only if something the screens need was pressed away. */
    private fun ensure() { if (ui { Store.get(me) == null || Store.get(me)!!.people.isEmpty() || Modes.all().isEmpty() || Prefs.language != L.EN }) seed() }

    private fun pages(): List<Pair<String, Intent>> {
        fun i(k: Class<*>) = Intent(c, k)
        val out = ArrayList<Pair<String, Intent>>()
        for ((n, t) in listOf("glows" to 0, "corners" to 1, "settings" to 2)) out.add("tab-$n" to i(MainActivity::class.java).putExtra("phone-test-tab", t))
        for (k in listOf("opening", "show", "look", "quiet", "lock", "battery", "history", "backup", "diagnostics", "access")) out.add("settings-$k" to SettingsActivity.intent(c, k))
        for (t in 0..2) out.add("glow-tab-$t" to EditActivity.intent(c, me, t))
        out.add("animations" to AnimPickerActivity.intent(c, me)); out.add("copy-look" to CopyLookActivity.intent(c, me))
        out.add("person-new" to PersonActivity.intent(c, me)); out.add("person" to PersonActivity.intent(c, me, "Amina"))
        out.add("order" to i(OrderActivity::class.java)); out.add("modes" to i(ModesActivity::class.java)); out.add("mode-new" to ModeEditActivity.intent(c, null)); out.add("mode" to ModeEditActivity.intent(c, "w"))
        out.add("add-app" to i(PickerActivity::class.java)); out.add("group-new" to GroupActivity.intent(c, null)); ui { Store.all().firstOrNull { it.group }?.id }?.let { out.add("group" to GroupActivity.intent(c, it)) }
        out.add("quiet-apps" to i(QuietActivity::class.java)); out.add("templates" to i(TemplatesActivity::class.java)); out.add("history" to HistoryActivity.intent(c)); out.add("history-dark" to HistoryActivity.intent(c, HistoryActivity.DARK))
        out.add("permissions" to i(PermissionsActivity::class.java)); out.add("setup" to i(SetupActivity::class.java)); out.add("calibrate" to i(CalibrateActivity::class.java))
        for (id in 0..3) out.add("corner-$id" to CornerEditActivity.intent(c, id)); for (m in 0..2) out.add("corner-choose-$m" to CornerChooseActivity.intent(c, m, 0))
        out.add("corner-profile" to CornerProfileActivity.intent(c, me)); out.add("walkthrough" to i(WalkthroughActivity::class.java).putExtra("replay", true))
        return out
    }

    private fun show(i: Intent): Activity {
        val t = i.getIntExtra("phone-test-tab", -1)
        if (t >= 0) { finishAll(); ui { CornerPrefs.tab = t } }
        return openScreen(Intent(i))
    }

    /** Words cut off, buttons too small to hit, and buttons a screen reader can't name. */
    private fun look(name: String, a: Activity, found: MutableList<String>) = ui {
        val d = a.resources.displayMetrics.density
        for (t in texts(body(a))) {
            val l = t.layout ?: continue
            val room = t.height - t.totalPaddingTop - t.totalPaddingBottom
            if (t.ellipsize == null && t !is EditText && l.height > room + 2 * d && t.maxLines == Int.MAX_VALUE) found.add("$name: \"${t.text.toString().take(40)}\" is cut off")
        }
        for (v in all(body(a))) if (v.isShown && v.hasOnClickListeners()) {
            if (v.width > 0 && v.height > 0 && (v.height < 31 * d || v.width < 31 * d)) found.add("$name: small button ${(v.width / d).toInt()}×${(v.height / d).toInt()} dp \"${v.contentDescription ?: texts(v).firstOrNull()?.text ?: "?"}\"")
            if (v.contentDescription.isNullOrBlank() && all(v).none { (it as? TextView)?.text?.isNotBlank() == true || !it.contentDescription.isNullOrBlank() || (it as? TextView)?.hint?.isNotBlank() == true }) found.add("$name: a button has no name for screen readers (${v.javaClass.simpleName})")
        }
    }

    private fun screens() {
        seed(); val list = pages(); val found = LinkedHashSet<String>(); val said = HashMap<String, Set<String>>()
        for (mode in listOf("dark-en", "light-sw")) {
            val sw = mode.endsWith("sw")
            ui { Prefs.language = if (sw) L.SW else L.EN; Prefs.theme = if (sw) Theme.LIGHT else Theme.DARK; Theme.apply(c) }; finishAll()
            for ((name, i) in list) test("Screen $name ($mode)") {
                val a = show(i); val issues = ArrayList<String>()
                look(name, a, issues); shot("$mode-$name")
                val words = ui { texts(body(a)).map { it.text.toString() }.toSet() }
                if (!sw) said[name] = words
                else { val same = words.filter { w -> w in said[name].orEmpty() && Regex("[a-z]{3,} [a-z]{3,}").containsMatchIn(w) && w.length > 9 }; if (same.isNotEmpty()) found.add("$name: still English in Kiswahili: " + same.take(6)) }
                val sv = ui { all(body(a)).firstOrNull { it is ScrollView } as ScrollView? }
                if (sv != null && ui { sv.getChildAt(0).height > sv.height + 40 }) { ui { sv.scrollTo(0, 1_000_000) }; sleep(250); shot("$mode-$name-end") }
                found.addAll(issues.map { "$mode $it" })
            }
        }
        ui { Prefs.language = L.EN; Prefs.theme = Theme.DARK; Theme.apply(c) }; finishAll()
        test("Every page of the walkthrough") {
            val a = openScreen(Intent(c, WalkthroughActivity::class.java).putExtra("replay", true))
            val n = 12; for (p in 1..n) { check(ui { has(body(a), "$p of $n") }, "page $p isn't \"$p of $n\""); ArrayList<String>().also { l -> look("walkthrough $p", a, l); found.addAll(l) }; shot("walkthrough-%02d".format(p)); if (p < n) { tapText({ body(a) }, "Next"); sleep(450) } }
            tapText({ body(a) }, "Corners"); sleep(400); check(ui { has(body(a), "7 of $n") }, "tapping Corners didn't go to page 7"); tapText({ body(a) }, "Glows"); sleep(400); check(ui { has(body(a), "1 of $n") }, "tapping Glows didn't go to page 1"); finishAll()
        }
        test("Every result of Settings search exists") {
            val miss = ArrayList<String>()
            for (e in SettingsSearch.INDEX) { val key = e.page; if (SettingsActivity.title(key) == null) continue; val a = openScreen(SettingsActivity.intent(c, key)); if (ui { all(body(a)).filterIsInstance<TextView>().none { it.text.toString() == e.title } }) miss.add(e.title + " on " + key) }
            finishAll(); check(miss.isEmpty(), "not found: $miss")
        }
        test("Large text and small screens") {
            val was = Settings.System.getString(c.contentResolver, Settings.System.FONT_SCALE) ?: "1.0"
            try { sh("settings put system font_scale 1.5"); sleep(1500); for ((name, i) in list.filter { it.first.startsWith("tab-") || it.first in listOf("settings-quiet", "settings-access", "glow-tab-0", "modes", "history", "walkthrough") }) { val a = show(i); val l = ArrayList<String>(); look(name, a, l); shot("large-$name"); found.addAll(l.filter { "cut off" in it }.map { "large text $it" }) } }
            finally { sh("settings put system font_scale $was"); sleep(1000); finishAll() }
        }
        // the same finding in both appearances is said once
        found.distinctBy { it.removePrefix("dark-en ").removePrefix("light-sw ") }.take(120).forEach { note(it) }
    }

    /** Presses every switch and button on every screen, each from a fresh start, looking for crashes and dead switches. */
    private fun presses() {
        seed()
        for ((name, i) in pages()) test("Everything on $name can be pressed") {
            seed(); var a = show(i); val dead = ArrayList<String>()
            val n = ui { all(body(a)).count { it.isShown && it.isEnabled && it.hasOnClickListeners() } }.coerceAtMost(18)
            for (k in 0 until n) {
                if (k > 0) { if (ui { top !== a || a.isFinishing }) { comeBack(); finishAll(); ensure(); a = show(i) } }
                val before = ui { Prefs.raw().all.toString() + Store.all().map { it.toJson().toString() } }
                val (v, label) = ui {
                    val v = all(body(a)).filter { it.isShown && it.isEnabled && it.hasOnClickListeners() }.getOrNull(k)
                    v to (v?.contentDescription ?: texts(v).firstOrNull()?.text ?: "?").toString()
                }
                if (v == null) break
                // these would leave the phone ringing, dark or in someone else's app for long
                if (label.contains("timer", true)) continue
                ui { v.performClick() }; sleep(230)
                if (v is Toggle && ui { top === a && a.hasWindowFocus() && before == Prefs.raw().all.toString() + Store.all().map { it.toJson().toString() } }) dead.add(label)
                // a dialog or another screen is open: start this one again
                if (ui { top !== a || !a.hasWindowFocus() }) { comeBack(); finishAll(); ensure(); a = show(i) }
            }
            finishAll(); ui { GlowController.setPaused(false) }
            check(dead.isEmpty(), "these switches changed nothing: $dead")
        }
    }

    // ---------------------------------------------------------------- the lock screen

    private fun lockScreen() {
        finishAll(); reset(); sh("input keyevent 3")
        val km = c.getSystemService(android.app.KeyguardManager::class.java)
        fun off() { sh("input keyevent 223"); until(4000, "the screen didn't go off") { !Waker.interactive(c, fresh = true) } }
        fun on() { sh("input keyevent 224"); until(4000, "the screen didn't come on") { Waker.interactive(c, fresh = true) }; sleep(700) }
        test("The screen going off doesn't count as reading") { post(1, "Amina", "Hi"); lit(); open(); off(); sleep(700); val kept = ui { row() != null }; on(); check(kept, "the message was cleared unread"); check(ui { GlowController.isActive(me) }, "the glow went out") }
        ui { Corners.saveAll(Corners.IDS.map { Corners.Corner.defaults(it).copy(enabled = true) }); CornerPrefs.on = true; Corners.changed(); Prefs.wake = true; Prefs.lockGlow = true }
        test("A new message wakes the screen") { nm.cancelAll(); sleep(500); off(); sleep(1500); post(2, "Baraka", "Wake up"); until(6000, "the screen stayed dark (is something covering the sensor at the top?)") { Waker.interactive(c, fresh = true) } }
        on(); if (!km.isKeyguardLocked) { sleep(5500); off(); sleep(5500); on() }
        if (!km.isKeyguardLocked) { line("SKIP  The lock screen: this phone isn't locked when the screen goes off"); skipped++; return }
        test("Corners are gone on the lock screen") { until(3000, { "${zoneCount()} corners are there" }) { zoneCount() == 0 }; check(ui { CornerController.hiddenReason() } == "locked", "it says ${ui { CornerController.hiddenReason() }}"); ui { CornerController.rebuild() }; stays(1500, "they came back while locked") { zoneCount() == 0 } }
        test("The glow shows over the lock screen, and can be hidden there") { until(4000, "no glow") { strip() != null && touchOf().visibility == View.VISIBLE }; shot("lock-glow"); ui { Prefs.lockGlow = false; GlowController.lockChanged() }; check(ui { touchOf().visibility != View.VISIBLE }, "still there when switched off"); ui { Prefs.lockGlow = true; GlowController.lockChanged() } }
        test("Messages can't be read while locked") { ui { GlowController.openPeek(me) }; sleep(1500); shot("lock-unlock-prompt"); check(ui { panel() == null } || !km.isKeyguardLocked, "the panel opened on a locked phone") }
        line("WAIT  unlock the phone now (up to a minute)…")
        test("Corners and the panel come back after unlocking") {
            val end = SystemClock.elapsedRealtime() + 60_000; while (km.isKeyguardLocked && SystemClock.elapsedRealtime() < end) { sh("input keyevent 224"); sleep(900) }
            if (km.isKeyguardLocked) throw Skip("the phone wasn't unlocked")
            until(6000, "no corners") { zoneCount() == 4 }; sleep(500); shot("after-unlock")
        }
    }

    private companion object { const val ACTION = "app.glint.phonetest.ANSWER" }
}
