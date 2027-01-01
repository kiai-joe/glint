package app.glint

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Unread notifications per glow, newest first. Lives only in memory, never leaves the phone. */
object NotifBuffer {
    /** One message in a conversation thread. sender is null when the app doesn't name one. */
    data class Msg(val sender: String?, val text: String, val at: Long)

    /** Most messages kept per conversation. */
    const val THREAD_MAX = 50

    /** Messages shown before the thread is expanded. */
    const val THREAD_PREVIEW = 5

    data class Row(
        val key: String,
        val pkg: String,
        val glowId: String,
        val title: String,
        val text: String,
        val at: Long,
        val pi: PendingIntent?,
        /** The app's own "Reply" action (with a text box), when it offers one. */
        val reply: Notification.Action? = null,
        /** The app's own "Reply all" action, when it offers one separately from [reply]. */
        val replyAll: Notification.Action? = null,
        /** Up to [THREAD_MAX] unread messages of this conversation, oldest first. */
        val thread: List<Msg> = emptyList(),
        /** Unread messages older than the ones in [thread]. */
        val earlier: Int = 0,
        /** Several people talking (show who said what). */
        val groupChat: Boolean = false,
        /** The app's own "Mark as read" action, when it offers one. */
        val markRead: Notification.Action? = null,
        /** Other one-tap actions the app offers, such as Archive, Delete, Mute or Call back. */
        val quickActions: List<Notification.Action> = emptyList(),
        /** Who sent the newest message, when known (a group's single message shows it beside the text). */
        val sender: String? = null,
        /** A call nobody answered, not a message. */
        val missedCall: Boolean = false,
        /** How far along a download, delivery or timer is; null for messages. */
        val fill: Fill? = null
    ) {
        /** Messages waiting in this row; an inbox-style row without a thread counts as one. */
        val unread: Int get() = if (fill != null) 0 else maxOf(1, thread.size + earlier)
    }

    /** Words that usually accompany a one-time code: see [Rules] (shared with per-glow filters). */

    /**
     * A one-time code worth a one-tap copy in this row's newest message, or null. Only trusted
     * when the message also names a code ("Your verification code is 123456"), so prices,
     * times and phone numbers don't match.
     */
    fun otpCode(row: Row): String? {
        val texts = sequenceOf(row.text) + row.thread.asReversed().asSequence().map { it.text }
        for (t in texts) {
            if (Rules.looksLikeOtp(t)) {
                Rules.OTP_REGEX.findAll(t).maxByOrNull { it.value.length }?.let { return it.value }
            }
        }
        return null
    }

    /** Photo previews by notification key, already scaled down. Oldest go first past [IMAGES_MAX]. */
    private const val IMAGES_MAX = 12
    private val images = object : LinkedHashMap<String, Pair<String, android.graphics.Bitmap>>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<String, android.graphics.Bitmap>>) = size > IMAGES_MAX
    }

    @Synchronized fun image(key: String): android.graphics.Bitmap? = images[key]?.second

    /** Forgets every photo preview (Android is short of memory); the next update loads them again. */
    @Synchronized fun dropImages() = images.clear()
    @Synchronized fun imageSource(key: String): String? = images[key]?.first
    /** Keeps a preview only while its row is still here (it may have been cleared while decoding). */
    @Synchronized fun putImage(key: String, source: String, bmp: android.graphics.Bitmap) {
        if (buf.values.any { l -> l.any { it.key == key } }) images[key] = source to bmp
    }

    private val buf = LinkedHashMap<String, MutableList<Row>>()

    /** Goes up whenever what's waiting changes, so glows know when to work out their pieces again. */
    @Volatile var version = 0
        private set

    /** Who wrote lately, per app, newest first: offered when giving someone a colour. Never saved. */
    private val names = HashMap<String, MutableList<String>>()
    private const val NAMES_MAX = 8

    private fun noteNames(row: Row) {
        if (row.missedCall || row.fill != null || row.key.startsWith("glint-test-")) return
        val list = names.getOrPut(row.pkg) { mutableListOf() }
        val found = listOf(row.title) + row.thread.mapNotNull { it.sender } + listOfNotNull(row.sender)
        for (n in found) {
            val name = n.trim()
            if (name.isEmpty() || name.length > Person.NAME_MAX || People.same(name, Apps.label(row.pkg))) continue
            list.removeAll { People.same(it, name) }
            list.add(0, name)
        }
        while (list.size > NAMES_MAX) list.removeAt(list.size - 1)
    }

    /** People and chats that wrote through [pkgs] since Glint started, newest first. */
    @Synchronized
    fun recentNames(pkgs: Collection<String>): List<String> {
        val out = ArrayList<String>()
        for (p in pkgs) for (n in names[p].orEmpty()) if (out.none { People.same(it, n) }) out.add(n)
        return out.take(NAMES_MAX)
    }

    @Synchronized
    fun push(row: Row) {
        version++
        noteNames(row)
        val list = buf.getOrPut(row.glowId) { mutableListOf() }
        // the same notification may have sat under another glow before (the app moved to a group)
        for ((id, l) in buf) if (id != row.glowId) l.removeAll { it.key == row.key }
        list.removeAll { it.key == row.key }
        list.add(0, row)
        while (list.size > ROWS_MAX) images.remove(list.removeAt(list.size - 1).key)
    }

    private const val ROWS_MAX = 20

    /** Downloads and timers the user cleared: their next update mustn't bring them straight back. */
    private val waved = HashSet<String>()
    @Synchronized fun wavedAway(key: String) = key in waved
    private fun wave(rows: Collection<Row>) { for (r in rows) if (r.fill != null) waved.add(r.key) }

    /**
     * After apps moved between glows (a new group, an app given its own glow, a removed glow):
     * each row goes to the glow its app belongs to now, or away if it has none.
     * Returns every glow id whose rows changed.
     */
    @Synchronized
    fun rehome(owner: (String) -> String?): Set<String> {
        version++
        val touched = HashSet<String>()
        val moved = ArrayList<Row>()
        for ((id, list) in buf) {
            val it = list.iterator()
            while (it.hasNext()) {
                val r = it.next()
                val now = owner(r.pkg)
                if (now == id) continue
                it.remove(); touched.add(id)
                if (now != null) { moved.add(r.copy(glowId = now)); touched.add(now) } else images.remove(r.key)
            }
        }
        for ((id, incoming) in moved.groupBy { it.glowId }) {
            val list = buf.getOrPut(id) { mutableListOf() }
            list.addAll(incoming)
            list.sortByDescending { it.at }
            while (list.size > ROWS_MAX) images.remove(list.removeAt(list.size - 1).key)
        }
        buf.entries.removeAll { it.value.isEmpty() }
        return touched
    }

    @Synchronized
    fun rows(glowId: String): List<Row> = buf[glowId]?.toList() ?: emptyList()

    @Synchronized
    fun find(key: String): Row? = buf.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.key == key } }

    @Synchronized
    fun count(glowId: String): Int = buf[glowId]?.size ?: 0

    /** Unread messages across all rows in a glow, not just the number of conversations. */
    @Synchronized
    fun unreadCount(glowId: String): Int = buf[glowId]?.sumOf { it.unread } ?: 0

    /**
     * What an open panel is showing, so it is rebuilt when any of it changes: a new message in the same
     * chat, a photo that finished loading, or an undo that ran out. Progress counts in steps of 5%, and
     * neither it nor the undo disturbs a reply being typed.
     */
    fun shown(rows: List<Row>, typing: Boolean, undo: Int, photo: (String) -> String? = ::imageSource): List<String> =
        rows.map { r ->
            r.key + when {
                r.fill == null -> ":" + listOf(r.title, r.text, r.thread, r.earlier, photo(r.key)).hashCode()
                typing -> ""
                else -> ":" + r.fill.percent() / 5
            }
        } + if (undo > 0 && !typing) listOf("undo $undo") else emptyList()

    /** One app's slice of a panel: rows shown individually, plus those collapsed behind a count. */
    data class Slot(val visible: List<Row>, val stacked: List<Row>)

    /**
     * Cross-conversation stacking: rows grouped by app, newest first within each app, keeping
     * the overall newest-first order between apps. When one app has more than [show] separate
     * notifications, the older ones collapse into one "N more" entry — unless that app's
     * `pkg` is in [expanded], which shows every row again.
     */
    fun slots(
        rows: List<Row>, show: Int = 3, expanded: Set<String> = emptySet()
    ): List<Slot> {
        val out = ArrayList<Slot>()
        val seen = HashSet<String>()
        // group once in a single pass instead of re-filtering the whole list per app
        val byPkg = rows.groupBy { it.pkg }
        for (r in rows) {
            if (!seen.add(r.pkg)) continue
            val all = byPkg[r.pkg] ?: continue
            if (all.size <= show || r.pkg in expanded) out.add(Slot(all, emptyList()))
            else out.add(Slot(all.take(show), all.drop(show)))
        }
        return out
    }

    /**
     * Drops rows whose notification is no longer in the tray (it was cleared while Glint wasn't
     * listening). Glint's own test rows stay. Returns the glows that lost rows.
     */
    @Synchronized
    fun retainKeys(keys: Set<String>): Set<String> {
        version++
        waved.retainAll(keys)
        val touched = HashSet<String>()
        for ((id, list) in buf) {
            val gone = list.filter { !it.key.startsWith("glint-test-") && it.key !in keys }
            if (gone.isEmpty()) continue
            list.removeAll(gone.toSet()); gone.forEach { images.remove(it.key) }
            touched.add(id)
        }
        return touched
    }

    /** Removes a row by notification key. Returns the glow it belonged to, if any. */
    @Synchronized
    fun dropKey(key: String): String? {
        version++
        waved.remove(key)
        images.remove(key)
        for ((id, list) in buf) if (list.removeAll { it.key == key }) return id
        return null
    }

    @Synchronized
    fun drop(row: Row, keepImage: Boolean = false) {
        version++
        wave(listOf(row))
        if (!keepImage) images.remove(row.key)
        buf[row.glowId]?.removeAll { it.key == row.key }
    }

    @Synchronized
    fun clear(glowId: String, keepImages: Boolean = false) {
        version++
        wave(buf[glowId].orEmpty())
        buf.remove(glowId)?.forEach { if (!keepImages) images.remove(it.key) }
    }

    @Synchronized
    fun restore(rows: List<Row>) {
        version++
        rows.forEach { waved.remove(it.key) }
        val occupied = buf.values.flatMap { it }.mapTo(HashSet()) { it.key }
        for (r in rows) {
            if (!occupied.add(r.key)) continue
            buf.getOrPut(r.glowId) { mutableListOf() }.add(r)
        }
        for (list in buf.values) {
            list.sortByDescending { it.at }
            while (list.size > ROWS_MAX) images.remove(list.removeAt(list.size - 1).key)
        }
    }

    @Synchronized
    fun pruneImages() {
        val live = buf.values.flatMap { it }.mapTo(HashSet()) { it.key }
        images.keys.retainAll(live)
    }

    /** The user dealt with this row in Glint. With the shade setting on, it leaves the notification shade too. */
    fun dismiss(row: Row) {
        drop(row)
        if (Prefs.clearShadeOnReply) EdgeListener.clearFromShade(row.key)
    }

    fun dismissAll(glowId: String) {
        val all = rows(glowId)
        clear(glowId)
        if (Prefs.clearShadeOnReply) all.forEach { EdgeListener.clearFromShade(it.key) }
    }
}

/** Sends a reply through the app's own notification action, exactly like replying from the shade. */
object Replier {
    /** Replies to [row]; with "Clear from shade after replying" on, also removes it from the notification shade. */
    fun send(c: android.content.Context, row: NotifBuffer.Row, text: String, replyAll: Boolean = false): Boolean {
        val a = (if (replyAll) row.replyAll else row.reply) ?: return false
        val ok = send(c, a, text)
        if (ok && Prefs.clearShadeOnReply) EdgeListener.clearFromShade(row.key, text)
        return ok
    }

    fun send(c: android.content.Context, a: Notification.Action, text: String): Boolean = runCatching {
        val inputs = a.remoteInputs ?: return false
        val intent = android.content.Intent().addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND)
        val results = android.os.Bundle()
        for (ri in inputs) if (ri.allowFreeFormInput) results.putCharSequence(ri.resultKey, text)
        android.app.RemoteInput.addResultsToIntent(inputs, intent, results)
        if (android.os.Build.VERSION.SDK_INT >= 28)
            android.app.RemoteInput.setResultsSource(intent, android.app.RemoteInput.SOURCE_FREE_FORM_INPUT)
        a.actionIntent.send(c, 0, intent)
        true
    }.getOrDefault(false)

    /** Fires an action with no text, e.g. "Mark as read". */
    fun fire(c: android.content.Context, a: Notification.Action): Boolean =
        runCatching { a.actionIntent.send(c, 0, android.content.Intent()); true }.getOrDefault(false)

    private fun allActions(n: Notification): List<Notification.Action> =
        (n.actions?.toList() ?: emptyList()) +
                (runCatching { Notification.WearableExtender(n).actions.toList() }.getOrNull() ?: emptyList())

    private fun titleKey(a: Notification.Action): String? =
        a.title?.toString()?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /** The app's "Mark as read" action: by its declared meaning, or failing that by its label. */
    fun findMarkRead(n: Notification): Notification.Action? {
        val all = allActions(n)
        if (android.os.Build.VERSION.SDK_INT >= 28)
            all.firstOrNull { it.actionIntent != null && it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ }
                ?.let { return it }
        val prefixes = listOf("mark as read", "mark read", "marquer comme lu", "weka kama imesomwa")
        return all.firstOrNull { a ->
            val t = titleKey(a) ?: return@firstOrNull false
            a.actionIntent != null && a.remoteInputs.isNullOrEmpty() && (t == "read" || prefixes.any { t.startsWith(it) })
        }
    }

    /**
     * The notification's free-text reply actions: the ordinary "Reply" action, plus its
     * "Reply all" action when the app offers that separately.
     */
    fun findReplies(n: Notification): Pair<Notification.Action?, Notification.Action?> {
        fun ok(a: Notification.Action?) =
            a != null && a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true
        val freeText = allActions(n).filter { ok(it) }
        val replyAll = freeText.firstOrNull { isReplyAll(it) }
        val reply = freeText.firstOrNull { !isReplyAll(it) }
        return reply to replyAll
    }

    /**
     * One-tap actions worth surfacing beside Reply: Archive, Delete, Mute/Unmute and Call back.
     * Keeps at most three, and avoids duplicating the actions already shown as dedicated chips.
     */
    fun findQuickActions(n: Notification, used: List<Notification.Action?>): List<Notification.Action> {
        val skip = used.filterNotNull().mapNotNull { titleKey(it) }.toSet()
        val out = ArrayList<Notification.Action>(3)
        val seen = HashSet<String>()
        for (a in allActions(n)) {
            if (out.size == 3) break
            if (a.actionIntent == null || !a.remoteInputs.isNullOrEmpty()) continue
            val label = titleKey(a) ?: continue
            if (label in skip || !seen.add(label) || !isQuickAction(a)) continue
            out.add(a)
        }
        return out
    }

    @android.annotation.SuppressLint("InlinedApi") // constants only read behind an API 28 check in isQuickAction
    private val quickActionSemantics = setOf(
        Notification.Action.SEMANTIC_ACTION_ARCHIVE,
        Notification.Action.SEMANTIC_ACTION_DELETE,
        Notification.Action.SEMANTIC_ACTION_MUTE,
        Notification.Action.SEMANTIC_ACTION_UNMUTE,
        Notification.Action.SEMANTIC_ACTION_CALL
    )

    private val quickActionLabels = listOf(
        "archive", "archiver", "archivar", "archivieren", "archivia", "hifadhi",
        "delete", "trash", "supprimer", "eliminar", "löschen", "elimina", "futa",
        "mute", "unmute", "silence", "silenciar", "stumm", "nyamaza",
        "call", "call back", "callback", "appeler", "llamar", "anrufen", "chiama", "piga"
    )

    private fun isQuickAction(a: Notification.Action): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 28 && a.semanticAction in quickActionSemantics) return true
        val label = titleKey(a) ?: return false
        return quickActionLabels.any { label == it || label.startsWith("$it ") || label.startsWith("$it (") }
    }

    private val replyAllLabels = listOf(
        "reply all", "reply to all", "reply-all",
        "jibu wote", "jibu kila mtu",
        "répondre à tous", "repondre a tous",
        "responder a todos", "allen antworten", "rispondi a tutti"
    )

    private fun isReplyAll(a: Notification.Action): Boolean {
        val label = a.title?.toString()?.trim()?.lowercase() ?: return false
        return replyAllLabels.any { label == it || label.startsWith("$it ") || label.startsWith("$it (") }
    }
}
