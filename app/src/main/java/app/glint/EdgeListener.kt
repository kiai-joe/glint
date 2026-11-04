package app.glint

import android.annotation.SuppressLint
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.lang.ref.WeakReference

class EdgeListener : NotificationListenerService() {

    companion object {
        private var live: WeakReference<EdgeListener>? = null

        private const val IMAGE_MAX = 720

        /** True while Android has Glint's notification reader connected. */
        fun connected(): Boolean = live?.get() != null

        /** Light glows for notifications already sitting in the shade (e.g. right after adding an app). */
        fun rescan() {
            val l = live?.get() ?: return
            Handler(Looper.getMainLooper()).post { l.scanActive() }
        }

        /** After a reply: until when, and with what text, the app's re-post of the chat is treated as an echo. */
        private class Echo(val until: Long, val text: String?)
        private val echoes = HashMap<String, Echo>()

        /** Forgets echo windows that have run out. */
        private fun pruneEchoes() {
            val now = System.currentTimeMillis()
            echoes.entries.removeAll { it.value.until < now }
        }

        /** Photos decode one at a time, off the main thread, never more than a few waiting. */
        private val decoder = java.util.concurrent.ThreadPoolExecutor(
            1, 1, 30L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue(8),
            java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy()
        ).apply { allowCoreThreadTimeOut(true) }

        /**
         * Removes a notification from the notification shade (and its group header once nothing is
         * left under it). After a reply, chat apps often re-post the conversation to show "You: …";
         * for a short while that echo is removed too, while a genuinely new message still shows.
         */
        fun clearFromShade(key: String, replyText: String? = null) {
            if (key.startsWith("glint-test-")) return
            val l = live?.get() ?: return
            pruneEchoes()
            if (replyText != null) echoes[key] = Echo(System.currentTimeMillis() + 20_000, replyText.trim())
            // after a reply, give the app a moment to receive it before its notification goes
            val delay = if (replyText != null || echoes.containsKey(key)) 700L else 0L
            Handler(Looper.getMainLooper()).postDelayed({ l.cancelAndTidy(key) }, delay)
        }

        /** After a reinstall Android sometimes leaves the reader unbound until asked. */
        fun ensureBound(c: Context) {
            if (connected() || !GlowController.hasNotificationAccess()) return
            runCatching { requestRebind(ComponentName(c, EdgeListener::class.java)) }
        }
    }

    private var screenReceiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        GlowController.init(this)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        live = WeakReference(this)
        Keeper.cancelRetry(this)
        if (screenReceiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (i.action) {
                        // catch up on anything that slipped past while the phone slept
                        Intent.ACTION_SCREEN_ON -> {
                            scanActive(); GlowController.lockChanged(); GlowController.resumeFrames(); Waker.onScreenOn(c)
                        }
                        Intent.ACTION_SCREEN_OFF -> { GlowController.closePanel(); GlowController.lockChanged() }
                        Intent.ACTION_USER_PRESENT -> GlowController.lockChanged()
                    }
                }
            }
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
            }
            registerSystemReceiver(this, r, f)
            screenReceiver = r
        }
        scanActive()
        Keeper.schedule(this)
        GlowController.changed()
    }

    override fun onListenerDisconnected() {
        if (live?.get() === this) live = null
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        GlowController.closePanel(clearRead = false)
        super.onListenerDisconnected()
        GlowController.changed()
        // Android dropped the connection: ask for it back now, then retry briefly if it stays away
        Keeper.check(this)
    }

    override fun onDestroy() {
        if (live?.get() === this) live = null
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        GlowController.closePanel(clearRead = false)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val key = sbn.key
        pruneEchoes()
        val echo = echoes[key]
        if (echo != null) {
            if (System.currentTimeMillis() < echo.until && isOwnEcho(sbn, echo)) {
                // the app re-posted the conversation to show our reply: keep it out of the shade
                cancelAndTidy(key)
                return
            }
            // a genuinely new message: show it as normal
            echoes.remove(key)
        }
        val before = NotifBuffer.find(key)
        val id = take(sbn, activeOrEmpty()) ?: return
        val after = NotifBuffer.find(key)
        // an update that adds nothing new (or that the app marks "alert once") glows without waking or popping open
        val repeat = before != null && after != null && (
            (sbn.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0 ||
            (before.title == after.title && before.text == after.text && before.thread == after.thread))
        GlowController.arrive(id, quietly = repeat || !interrupts(sbn))
    }

    /** False while Do Not Disturb holds this notification back: then it only glows, the screen stays dark. */
    private fun interrupts(sbn: StatusBarNotification): Boolean = runCatching {
        val r = Ranking()
        if (currentRanking?.getRanking(sbn.key, r) != true) return true
        r.matchesInterruptionFilter()
    }.getOrDefault(true)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // Read or dismissed in its own app: it leaves Glint too.
        val id = NotifBuffer.dropKey(sbn.key ?: "${sbn.packageName}:${sbn.id}") ?: return
        GlowController.rowsChanged(id)
    }

    /**
     * True when a re-posted conversation just echoes our own reply (its newest message is from
     * the user). Apps without message details: only within the first few seconds.
     */
    /** Cancels one notification, then its group summary if that summary is all that's left. */
    private fun cancelAndTidy(key: String) {
        val before = activeOrEmpty()
        val target = before.firstOrNull { it.key == key }
        runCatching { cancelNotification(key) }
        val pkg = target?.packageName ?: return
        val group = target.groupKey
        Handler(Looper.getMainLooper()).postDelayed({
            val now = activeOrEmpty().filter { it.packageName == pkg && it.groupKey == group }
            val children = now.filter { (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
            if (children.isEmpty()) now.forEach { runCatching { cancelNotification(it.key) } }
        }, 400)
    }

    private class PersonInfo(val name: String?, val present: Boolean)

    @Suppress("DEPRECATION")
    private fun personInfo(bundle: android.os.Bundle?, key: String): PersonInfo {
        if (bundle == null || android.os.Build.VERSION.SDK_INT < 28) return PersonInfo(null, false)
        val p = runCatching { bundle.get(key) as? android.app.Person }.getOrNull()
        return PersonInfo(p?.name?.toString(), p != null)
    }

    private fun isOwnEcho(sbn: StatusBarNotification, echo: Echo): Boolean {
        val ex = sbn.notification?.extras
        // newest line of the chat is exactly what we just sent
        val newestText = runCatching {
            @Suppress("DEPRECATION")
            (ex?.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? android.os.Bundle)
                ?.getCharSequence("text")?.toString()?.trim()
        }.getOrNull() ?: ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        if (echo.text != null && newestText != null &&
            (newestText == echo.text || newestText.endsWith(": " + echo.text))) return true
        @Suppress("DEPRECATION")
        val last = runCatching { ex?.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? android.os.Bundle }.getOrNull()
        if (last != null) {
            // in a conversation, the user's own lines carry no sender, or the user's own Person / name
            val sender = last.getCharSequence("sender")?.toString()
            val person = personInfo(last, "sender_person")
            val me = personInfo(ex, "android.messagingUser").name
            @Suppress("DEPRECATION")
            val self = ex?.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()
            val name = person.name ?: sender
            if (sender == null && !person.present) return true
            if (name != null && (name == me || name == self)) return true
            return false
        }
        // no conversation details: only the first few seconds after the reply count as an echo
        return System.currentTimeMillis() < echo.until - 15_000
    }

    private fun activeOrEmpty(): Array<StatusBarNotification> =
        runCatching { activeNotifications }.getOrNull() ?: emptyArray()

    /** Picks up whatever is already in the shade for the apps Glint watches, quietly (no wake, no auto-open). */
    fun scanActive() {
        // null means Android didn't answer: then keep what Glint has rather than clearing it
        val all = runCatching { activeNotifications }.getOrNull() ?: return
        // what was cleared from the tray while Glint wasn't listening goes from Glint too
        val gone = NotifBuffer.retainKeys(all.mapNotNull { it.key }.toSet())
        val lit = LinkedHashSet<String>()
        for (sbn in all.sortedBy { it.postTime }) take(sbn, all)?.let { lit.add(it) }
        for (id in lit) {
            // light what isn't lit yet; ones already glowing just refresh, without a fresh arrival flash
            if (GlowController.isActive(id)) GlowController.rowsChanged(id) else GlowController.arrive(id, quietly = true)
        }
        for (id in gone - lit) GlowController.rowsChanged(id)
    }

    /** Stores the notification if a glow wants it. Returns that glow's id. */
    @SuppressLint("InlinedApi")
    private fun take(sbn: StatusBarNotification, active: Array<StatusBarNotification>): String? {
        val glow = Store.forPkg(sbn.packageName) ?: return null
        if (!glow.enabled) return null
        val n: Notification = sbn.notification ?: return null
        if (sbn.isOngoing) return null
        if (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            // A summary only repeats its children (Gmail, WhatsApp…). Use it only when it stands alone.
            val hasChild = active.any {
                it.packageName == sbn.packageName && it.key != sbn.key && it.groupKey == sbn.groupKey &&
                        (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
            }
            if (hasChild) return null
        }
        val ex = n.extras ?: return null
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString() ?: ""
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()
            ?: n.tickerText?.toString()
            ?: ""
        val th = unreadThread(ex)
        NotifBuffer.push(
            NotifBuffer.Row(
                key = sbn.key ?: "${sbn.packageName}:${sbn.id}",
                pkg = sbn.packageName,
                glowId = glow.id,
                title = title.ifBlank { Apps.label(sbn.packageName) },
                text = text,
                at = sbn.postTime,
                pi = n.contentIntent,
                reply = Replier.find(n),
                thread = th.first,
                earlier = th.second,
                groupChat = ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ||
                        th.first.mapNotNull { it.sender }.distinct().size > 1,
                markRead = Replier.findMarkRead(n)
            )
        )
        loadImage(sbn.key ?: "${sbn.packageName}:${sbn.id}", glow.id, n)
        return glow.id
    }

    /**
     * Finds a photo in the notification (the newest image in a chat, or a "big picture") and
     * loads a scaled-down copy off the main thread. The panel shows it once it's ready.
     */
    private fun loadImage(key: String, glowId: String, n: Notification) {
        val ex = n.extras ?: return
        @Suppress("DEPRECATION")
        val chatUri = runCatching {
            ex.getParcelableArray(Notification.EXTRA_MESSAGES)?.mapNotNull { it as? android.os.Bundle }
                ?.lastOrNull { (it.getString("type") ?: "").startsWith("image/") && it.get("uri") != null }
                ?.get("uri") as? android.net.Uri
        }.getOrNull()
        @Suppress("DEPRECATION")
        val picture = runCatching { ex.getParcelable<android.os.Parcelable>(Notification.EXTRA_PICTURE) as? android.graphics.Bitmap }.getOrNull()
        val pictureIcon = if (android.os.Build.VERSION.SDK_INT >= 31) runCatching {
            @Suppress("DEPRECATION")
            ex.getParcelable<android.os.Parcelable>("android.pictureIcon") as? android.graphics.drawable.Icon
        }.getOrNull() else null
        val source = chatUri?.toString() ?: picture?.let { "picture:${it.width}x${it.height}:${it.generationId}" }
            ?: pictureIcon?.let { "icon:${it.hashCode()}" } ?: return
        if (NotifBuffer.imageSource(key) == source) return
        val app = applicationContext
        decoder.execute {
            val bmp = runCatching {
                when {
                    chatUri != null -> decodeUri(app, chatUri)
                    picture != null -> picture
                    else -> (pictureIcon?.loadDrawable(app) as? android.graphics.drawable.BitmapDrawable)?.bitmap
                }
            }.getOrNull()?.let { scaleDown(it, IMAGE_MAX) } ?: return@execute
            Handler(Looper.getMainLooper()).post {
                NotifBuffer.putImage(key, source, bmp)
                GlowController.rowsChanged(glowId)
            }
        }
    }

    private fun decodeUri(c: Context, uri: android.net.Uri): android.graphics.Bitmap? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= IMAGE_MAX || bounds.outHeight / (sample * 2) >= IMAGE_MAX) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        return c.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun scaleDown(b: android.graphics.Bitmap, max: Int): android.graphics.Bitmap {
        val big = maxOf(b.width, b.height)
        if (big <= max) return b
        val f = max.toFloat() / big
        return android.graphics.Bitmap.createScaledBitmap(b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    }

    /**
     * The conversation's unread messages: everything after the user's own last message,
     * newest five kept (plus how many earlier ones there were). Inbox-style notifications
     * (several emails in one) use their lines instead.
     */
    private fun unreadThread(ex: android.os.Bundle): Pair<List<NotifBuffer.Msg>, Int> {
        @Suppress("DEPRECATION")
        val raw = runCatching { ex.getParcelableArray(Notification.EXTRA_MESSAGES) }.getOrNull()
        if (raw != null && raw.isNotEmpty()) {
            @Suppress("DEPRECATION")
            val me = personInfo(ex, "android.messagingUser").name
                ?: ex.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()
            val all = raw.mapNotNull { p ->
                val b = p as? android.os.Bundle ?: return@mapNotNull null
                val text = b.getCharSequence("text")?.toString()?.trim().orEmpty()
                val person = personInfo(b, "sender_person")
                val sender = person.name ?: b.getCharSequence("sender")?.toString()
                val mine = (sender == null && !person.present) || (me != null && sender == me)
                Triple(NotifBuffer.Msg(sender, text, b.getLong("time")), mine, text.isNotEmpty())
            }
            // only what came in after the user last wrote
            val lastMine = all.indexOfLast { it.second }
            val unread = all.drop(lastMine + 1).filter { it.third }.map { it.first }
            val kept = unread.takeLast(NotifBuffer.THREAD_MAX)
            return kept to (unread.size - kept.size)
        }
        val lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (lines != null && lines.size > 1) {
            val all = lines.map { it.toString().trim() }.filter { it.isNotEmpty() }
            val kept = all.takeLast(NotifBuffer.THREAD_MAX).map { NotifBuffer.Msg(null, it, 0L) }
            return kept to (all.size - kept.size)
        }
        return emptyList<NotifBuffer.Msg>() to 0
    }
}
