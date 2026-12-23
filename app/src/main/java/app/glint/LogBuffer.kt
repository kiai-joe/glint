package app.glint

/**
 * In-memory ring buffer of recent log events. Glint swallows many failures with [runCatching] so
 * a transient error never breaks the UI; this buffer keeps the last [MAX] events so they can be
 * inspected (e.g. via adb logcat or a hidden developer option) without writing to persistent log.
 */
object LogBuffer {
    private const val MAX = 200
    private val buf = ArrayDeque<String>(MAX)
    /** One formatter for every line (only used inside the lock below). */
    private val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
    /** Debug builds also print to logcat, so `adb logcat -s Glint` shows these lines. */
    @Volatile var debug = false

    fun tag(tag: String, msg: String, t: Throwable? = null) {
        val tail = if (t != null) " · ${t.message}" else ""
        if (debug) android.util.Log.d("Glint", "[$tag] $msg$tail")
        synchronized(this) {
            val line = "${fmt.format(java.util.Date())} [$tag] $msg$tail"
            if (buf.size >= MAX) buf.removeFirst()
            buf.addLast(line)
        }
    }

    /** All entries, newest first. */
    fun snapshot(): List<String> = synchronized(this) { buf.toList().reversed() }

    fun clear() = synchronized(this) { buf.clear() }
}
