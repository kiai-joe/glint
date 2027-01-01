package app.glint

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * An optional, local, searchable log of what arrived: which app, when, and what it said. Off
 * until the user turns it on ([Prefs.historyOn]). Plain JSON lines in the app's private
 * storage — nothing leaves the phone, it is not part of backups, and messages that look like
 * one-time codes are never written.
 */
object History {
    private const val FILE = "history.jsonl"
    private const val MAX = 400
    private const val TEXT_MAX = 400

    data class Entry(val at: Long, val pkg: String, val glow: String, val title: String, val text: String,
                     /** The Android notification it came from, to open the message itself while it is still there. */
                     val key: String = "")

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()

    /**
     * Last newest-text recorded per notification key, so an app's repeated updates log once per
     * message. Filled from the file's tail the first time, so a restart doesn't log everything again.
     */
    private val seen = LinkedHashMap<String, String>()
    private var seenLoaded = false
    /** Lines in the file, counted once at load, so saving a line never has to read the file. */
    private var lines = 0

    /**
     * Records one arrival when history is on. [key] identifies the Android notification (updates
     * keep the same key) and [newest] the latest unread text, so only genuinely new content is
     * written. One-time codes and verification texts are skipped.
     */
    fun record(c: Context, key: String, pkg: String, glow: String, title: String, newest: String) {
        if (!Prefs.historyOn) return
        if (Rules.looksLikeOtp(newest) || Rules.looksLikeOtp(title)) return
        val app = c.applicationContext
        io.execute {
            synchronized(lock) {
                runCatching {
                    loadSeen(app)
                    if (seen[key] == newest) return@runCatching
                    seen[key] = newest
                    if (seen.size > 300) {
                        val iter = seen.entries.iterator()
                        repeat(100) { if (iter.hasNext()) { iter.next(); iter.remove() } }
                    }
                    val line = JSONObject()
                        .put("at", System.currentTimeMillis())
                        .put("key", key)
                        .put("pkg", pkg).put("glow", glow)
                        .put("title", title.take(TEXT_MAX))
                        .put("text", newest.take(TEXT_MAX))
                    append(app, line)
                }
            }
        }
    }

    /** Newest first. Reads the file: call off the main thread. */
    fun entries(c: Context): List<Entry> {
        val f = file(c)
        if (!f.exists()) return emptyList()
        return synchronized(lock) {
            runCatching {
                f.readLines().reversed().mapNotNull { l ->
                    runCatching {
                        val o = JSONObject(l)
                        Entry(o.optLong("at"), o.optString("pkg"), o.optString("glow"),
                            o.optString("title"), o.optString("text"), o.optString("key"))
                    }.getOrNull()
                }
            }.getOrDefault(emptyList())
        }
    }

    /** Deletes the log; [done] runs on the main thread once it is gone. */
    fun clear(c: Context, done: (() -> Unit)? = null) {
        val app = c.applicationContext
        io.execute {
            synchronized(lock) {
                runCatching { file(app).delete() }
                seen.clear()
                seenLoaded = true
                lines = 0
            }
            if (done != null) main.post(done)
        }
    }

    private fun file(c: Context) = java.io.File(c.filesDir, FILE)

    private fun loadSeen(c: Context) {
        if (seenLoaded) return
        seenLoaded = true
        val f = file(c)
        if (!f.exists()) return
        runCatching {
            val all = f.readLines()
            lines = all.size
            for (l in all.takeLast(300)) {
                val o = JSONObject(l)
                val k = o.optString("key")
                if (k.isNotEmpty()) seen[k] = o.optString("text")
            }
        }
    }

    /** Appends one line, trimming the file from its head when it grows past [MAX]. */
    private fun append(c: Context, line: JSONObject) {
        val f = file(c)
        f.appendText(line.toString() + "\n")
        lines++
        // trim in batches: the file is read and rewritten once every 50 messages, not every time
        if (lines > MAX + 50) {
            val keep = f.readLines().takeLast(MAX)
            f.writeText(keep.joinToString("\n") + "\n")
            lines = keep.size
        }
    }

    /**
     * "47 this week · 60% WhatsApp", or null when nothing arrived in the last seven days.
     * Reads the log in the background; [done] gets the answer on the main thread.
     */
    fun weekSummary(c: Context, done: (String?) -> Unit) {
        val app = c.applicationContext
        io.execute {
            val text = runCatching { summarise(app) }.getOrNull()
            main.post { done(text) }
        }
    }

    private fun summarise(c: Context): String? {
        val weekAgo = System.currentTimeMillis() - 7 * 86_400_000L
        val all = entries(c).filter { it.at >= weekAgo }
        if (all.isEmpty()) return null
        val top = all.groupingBy { it.pkg }.eachCount().maxByOrNull { it.value }
        val topLabel = top?.let { Apps.label(it.key) } ?: return trf("%d this week", all.size)
        val pct = (top.value * 100 / all.size).coerceIn(1, 100)
        return trf("%d this week · %d%% %s", all.size, pct, topLabel)
    }
}
