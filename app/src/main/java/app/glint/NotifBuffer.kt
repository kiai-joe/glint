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
    const val THREAD_MAX = 5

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
        /** Up to [THREAD_MAX] unread messages of this conversation, oldest first. */
        val thread: List<Msg> = emptyList(),
        /** Unread messages older than the ones in [thread]. */
        val earlier: Int = 0,
        /** Several people talking (show who said what). */
        val groupChat: Boolean = false,
        /** The app's own "Mark as read" action, when it offers one. */
        val markRead: Notification.Action? = null
    )

    /** Photo previews by notification key, already scaled down. Oldest go first past [IMAGES_MAX]. */
    private const val IMAGES_MAX = 12
    private val images = object : LinkedHashMap<String, Pair<String, android.graphics.Bitmap>>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<String, android.graphics.Bitmap>>) = size > IMAGES_MAX
    }

    @Synchronized fun image(key: String): android.graphics.Bitmap? = images[key]?.second
    @Synchronized fun imageSource(key: String): String? = images[key]?.first
    /** Keeps a preview only while its row is still here (it may have been cleared while decoding). */
    @Synchronized fun putImage(key: String, source: String, bmp: android.graphics.Bitmap) {
        if (buf.values.any { l -> l.any { it.key == key } }) images[key] = source to bmp
    }

    private val buf = LinkedHashMap<String, MutableList<Row>>()

    @Synchronized
    fun push(row: Row) {
        val list = buf.getOrPut(row.glowId) { mutableListOf() }
        // the same notification may have sat under another glow before (the app moved to a group)
        for ((id, l) in buf) if (id != row.glowId) l.removeAll { it.key == row.key }
        list.removeAll { it.key == row.key }
        list.add(0, row)
        while (list.size > ROWS_MAX) images.remove(list.removeAt(list.size - 1).key)
    }

    private const val ROWS_MAX = 20

    /**
     * After apps moved between glows (a new group, an app given its own glow, a removed glow):
     * each row goes to the glow its app belongs to now, or away if it has none.
     * Returns every glow id whose rows changed.
     */
    @Synchronized
    fun rehome(owner: (String) -> String?): Set<String> {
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

    /**
     * Drops rows whose notification is no longer in the tray (it was cleared while Glint wasn't
     * listening). Glint's own test rows stay. Returns the glows that lost rows.
     */
    @Synchronized
    fun retainKeys(keys: Set<String>): Set<String> {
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
        images.remove(key)
        for ((id, list) in buf) if (list.removeAll { it.key == key }) return id
        return null
    }

    @Synchronized
    fun drop(row: Row) { images.remove(row.key); buf[row.glowId]?.removeAll { it.key == row.key } }

    @Synchronized
    fun clear(glowId: String) { buf.remove(glowId)?.forEach { images.remove(it.key) } }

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
    fun send(c: android.content.Context, row: NotifBuffer.Row, text: String): Boolean {
        val a = row.reply ?: return false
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

    /** The app's "Mark as read" action: by its declared meaning, or failing that by its label. */
    fun findMarkRead(n: Notification): Notification.Action? {
        val all = (n.actions?.toList() ?: emptyList()) +
                (runCatching { Notification.WearableExtender(n).actions }.getOrNull() ?: emptyList())
        if (android.os.Build.VERSION.SDK_INT >= 28)
            all.firstOrNull { it.actionIntent != null && it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ }
                ?.let { return it }
        val prefixes = listOf("mark as read", "mark read", "marquer comme lu", "weka kama imesomwa")
        return all.firstOrNull { a ->
            val t = a.title?.toString()?.trim()?.lowercase() ?: return@firstOrNull false
            a.actionIntent != null && a.remoteInputs.isNullOrEmpty() && (t == "read" || prefixes.any { t.startsWith(it) })
        }
    }

    /** The first action that takes free text: the notification's own, or its wearable copy. */
    fun find(n: Notification): Notification.Action? {
        fun ok(a: Notification.Action?) =
            a != null && a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true
        n.actions?.firstOrNull { ok(it) }?.let { return it }
        return runCatching { Notification.WearableExtender(n).actions.firstOrNull { ok(it) } }.getOrNull()
    }
}
