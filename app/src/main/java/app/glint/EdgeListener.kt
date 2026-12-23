package app.glint

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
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
        private const val EXTRA_UNREAD_COUNT = "android.conversationUnreadMessageCount"

        /** True while Android has Glint's notification reader connected. */
        fun connected(): Boolean = live?.get() != null

        /** True when [key] is still in the notification shade, or when that cannot be checked. */
        fun inShade(key: String): Boolean {
            if (key.startsWith("glint-test-")) return true
            val keys = shadeKeys() ?: return true
            return key in keys
        }

        /** Keys of everything in the notification shade, in one look; null when that can't be checked. */
        fun shadeKeys(): Set<String>? {
            val l = live?.get() ?: return null
            return runCatching { l.activeNotifications.mapNotNullTo(HashSet()) { it.key } }.getOrNull()
        }

        class FoundCode(val code: String, val pkg: String, val at: Long)

        /**
         * The newest one-time code in the notification shade, from any app, posted in the last
         * [withinMs]. Only messages that also name a code count (see [Rules.looksLikeOtp]).
         */
        fun latestCode(withinMs: Long): FoundCode? {
            val l = live?.get() ?: return null
            val now = System.currentTimeMillis()
            val list = runCatching { l.activeNotifications.toList() }.getOrNull() ?: return null
            for (sbn in list.sortedByDescending { it.postTime }) {
                if (now - sbn.postTime > withinMs) break
                val x = sbn.notification.extras ?: continue
                val texts = ArrayList<String>()
                x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { texts.add(it.toString()) }
                x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { texts.add(it.toString()) }
                x.getCharSequence(Notification.EXTRA_TEXT)?.let { texts.add(it.toString()) }
                for (t in texts) if (Rules.looksLikeOtp(t)) {
                    val code = Rules.OTP_REGEX.findAll(t).maxByOrNull { it.value.length }?.value ?: continue
                    return FoundCode(code, sbn.packageName, sbn.postTime)
                }
            }
            return null
        }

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
            if (replyText != null) echoes[key] = Echo(System.currentTimeMillis() + 3_000, replyText.trim())
            // after a reply, give the app a moment to receive it before its notification goes
            val delay = if (replyText != null || echoes.containsKey(key)) 700L else 0L
            Handler(Looper.getMainLooper()).postDelayed({ l.cancelAndTidy(key) }, delay)
        }

        /** Snoozes a notification through Android so it comes back later. */
        fun snooze(key: String, durationMs: Long): Boolean {
            if (key.startsWith("glint-test-")) return false
            val l = live?.get() ?: return false
            return runCatching { l.snoozeNotification(key, durationMs); true }.getOrDefault(false)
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
        LogBuffer.tag("Listener", "notification reader connected")
        live = WeakReference(this)
        Keeper.cancelRetry(this)
        if (screenReceiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    Waker.screenChanged()
                    when (i.action) {
                        // catch up on anything that slipped past while the phone slept
                        Intent.ACTION_SCREEN_ON -> {
                            scanActive(); GlowController.lockChanged(); GlowController.resumeFrames(); Waker.onScreenOn(c)
                            CornerController.rebuild() // a second route, in case the corners' own event is late
                        }
                        Intent.ACTION_SCREEN_OFF -> { GlowController.closePanel(); GlowController.lockChanged() }
                        Intent.ACTION_USER_PRESENT -> { GlowController.lockChanged(); CornerController.rebuild() }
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
        LogBuffer.tag("Listener", "notification reader disconnected")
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
        // most notifications are from apps without a glow (downloads, music, maps…): stop here,
        // before any work, unless an earlier version of this one is glowing
        if (before == null && Store.forPkg(sbn.packageName) == null) return
        // the whole shade is only fetched if this turns out to be a group summary
        val id = take(sbn, lazy { activeOrEmpty() }) ?: run {
            // an update Glint now turns away (a filter, or a summary that gained its own messages):
            // the earlier version of this notification mustn't stay behind glowing
            if (before != null) NotifBuffer.dropKey(key)?.let { GlowController.rowsChanged(it) }
            LogBuffer.tag("EdgeListener", "turned away a notification from ${sbn.packageName}")
            return
        }
        val after = NotifBuffer.find(key)
        // an update that adds nothing new (or that the app marks "alert once") glows without waking or popping open
        val repeat = before != null && after != null && (
            (sbn.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0 ||
            (before.title == after.title && before.text == after.text && before.thread == after.thread))
        GlowController.arrive(id, quietly = repeat || !interrupts(sbn))
    }

    /**
     * False while Do Not Disturb holds this notification back or its channel is silent/muted:
     * then it only glows, the screen stays dark.
     */
    private fun interrupts(sbn: StatusBarNotification): Boolean = runCatching {
        val r = Ranking()
        if (currentRanking?.getRanking(sbn.key, r) != true) return true
        val loud = r.importance == NotificationManager.IMPORTANCE_UNSPECIFIED ||
                r.importance >= NotificationManager.IMPORTANCE_DEFAULT
        r.matchesInterruptionFilter() && loud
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
        // no conversation details: only suppress if the text matches our own reply exactly
        // (the app echoing our reply back). New messages from the sender always show.
        if (newestText != null && echo.text != null && newestText == echo.text) return true
        return false
    }

    private fun activeOrEmpty(): Array<StatusBarNotification> =
        runCatching { activeNotifications }.getOrNull() ?: emptyArray()

    /** Picks up whatever is already in the shade for the apps Glint watches, quietly (no wake, no auto-open). */
    fun scanActive() {
        // null means Android didn't answer: then keep what Glint has rather than clearing it
        val all = runCatching { activeNotifications }.getOrNull() ?: run {
            LogBuffer.tag("EdgeListener", "activeNotifications returned null; keeping existing rows")
            return
        }
        // what was cleared from the tray while Glint wasn't listening goes from Glint too
        val gone = NotifBuffer.retainKeys(all.mapNotNull { it.key }.toSet())
        val lit = LinkedHashSet<String>()
        val turnedAway = HashSet<String>()
        for (sbn in all.sortedBy { it.postTime }) {
            val id = take(sbn, lazyOf(all))
            if (id != null) lit.add(id)
            // still in the tray but no longer wanted (filters changed, summary gained children)
            else sbn.key?.let { k -> NotifBuffer.dropKey(k)?.let { turnedAway.add(it) } }
        }
        for (id in lit) {
            // light what isn't lit yet; ones already glowing just refresh, without a fresh arrival flash
            if (GlowController.isActive(id)) GlowController.rowsChanged(id) else GlowController.arrive(id, quietly = true)
        }
        for (id in (gone + turnedAway) - lit) GlowController.rowsChanged(id)
    }

    /** Stores the notification if a glow wants it. Returns that glow's id. */
    @SuppressLint("InlinedApi")
    private fun take(sbn: StatusBarNotification, active: Lazy<Array<StatusBarNotification>>): String? {
        val glow = Store.forPkg(sbn.packageName) ?: return null
        if (!glow.enabled) return null
        val n: Notification = sbn.notification ?: return null
        if (sbn.isOngoing) return null
        if (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            // A summary only repeats its children (Gmail, WhatsApp…). Use it only when it stands alone.
            val hasChild = active.value.any {
                it.packageName == sbn.packageName && it.key != sbn.key && it.groupKey == sbn.groupKey &&
                        (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
            }
            if (hasChild) return null
        }
        val ex = n.extras ?: return null
        val rawTitle = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString() ?: ""
        // the group's name alone; the sender WhatsApp tucked into the title is kept separately
        val title = Rules.cleanTitle(rawTitle)
        val titleSender = Rules.titleSender(rawTitle)
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()
            ?: n.tickerText?.toString()
            ?: ""
        val th = unreadThread(ex, n.number)
        // per-glow filters: muted words, OTP drops, starred-contacts-only
        val senders = th.first.mapNotNull { it.sender }.toSet().ifEmpty { setOfNotNull(titleSender ?: title) }
        val texts = buildList {
            add(title); add(text)
            th.first.forEach { add(it.text) }
        }.filter { it.isNotBlank() }
        val filter = glow.filter()
        // contacts are only read when this glow actually asks for starred senders
        val starred = if (filter.starredOnly) Contacts.starred(applicationContext) else null
        if (!Rules.allowed(filter, senders, texts, starred)) return null
        val (reply, replyAll) = Replier.findReplies(n)
        val markRead = Replier.findMarkRead(n)
        val quickActions = Replier.findQuickActions(n, listOf(reply, replyAll, markRead))
        val key2 = sbn.key ?: "${sbn.packageName}:${sbn.id}"
        NotifBuffer.push(
            NotifBuffer.Row(
                key = key2,
                pkg = sbn.packageName,
                glowId = glow.id,
                title = title.ifBlank { Apps.label(sbn.packageName) },
                text = text,
                at = sbn.postTime,
                pi = n.contentIntent,
                reply = reply,
                replyAll = replyAll,
                thread = th.first,
                earlier = th.second,
                groupChat = ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ||
                        th.first.mapNotNull { it.sender }.distinct().size > 1 || titleSender != null,
                markRead = markRead,
                quickActions = quickActions,
                sender = th.first.lastOrNull()?.sender ?: titleSender
            )
        )
        History.record(
            applicationContext, key2, sbn.packageName, glow.id,
            title.ifBlank { Apps.label(sbn.packageName) },
            th.first.lastOrNull()?.text?.takeIf { it.isNotBlank() } ?: text
        )
        loadImage(key2, glow.id, n)
        return glow.id
    }

    /**
     * Finds a photo in the notification (the newest image in a chat, or a "big picture") and
     * loads a scaled-down copy off the main thread. The panel shows it once it's ready.
     */
    private fun loadImage(key: String, glowId: String, n: Notification) {
        val ex = n.extras ?: return
        @Suppress("DEPRECATION")
        val chatUriAny = runCatching {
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
        // only content shared through Android's content system, never a raw file path
        val chatUri = chatUriAny?.takeIf { it.scheme == "content" }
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
        // unreadable or absurdly large: skip rather than decode it whole
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth.toLong() * bounds.outHeight > 100_000_000L) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= IMAGE_MAX || bounds.outHeight / (sample * 2) >= IMAGE_MAX) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sample
            // photos have no transparency: half the memory per preview
            if (bounds.outMimeType == "image/jpeg") inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }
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
    private fun unreadThread(ex: android.os.Bundle, number: Int): Pair<List<NotifBuffer.Msg>, Int> {
        // apps trim MessagingStyle history, so trust their own unread count when it is higher
        val reported = ex.getInt(EXTRA_UNREAD_COUNT, 0).takeIf { it > 0 } ?: number.coerceAtLeast(0)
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
            return kept to (maxOf(unread.size, reported) - kept.size).coerceAtLeast(0)
        }
        val lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (lines != null && lines.size > 1) {
            val all = lines.map { it.toString().trim() }.filter { it.isNotEmpty() }
            val kept = all.takeLast(NotifBuffer.THREAD_MAX).map { NotifBuffer.Msg(null, it, 0L) }
            return kept to (maxOf(all.size, reported) - kept.size).coerceAtLeast(0)
        }
        return emptyList<NotifBuffer.Msg>() to 0
    }
}
