package app.glint

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Builds a local text report for troubleshooting from the in-memory [LogBuffer]. It never includes
 * notification text or account data, and writing it uses Android's own document picker, so it needs
 * no storage permission and never leaves the phone unless the person chooses to share the file.
 */
object Diagnostics {
    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun fileName(now: Date = Date()): String =
        "glint-diagnostics-" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now) + ".txt"

    fun build(c: Context): String {
        val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: ""
        val header = listOf(
            "Glint diagnostics",
            "Version: $version",
            "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}",
            "Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}",
            "No notification text is included."
        ).joinToString("\n")
        return report(header, LogBuffer.snapshot())
    }

    /** Pure formatter, so report contents can be tested without Android. */
    internal fun report(header: String, entries: List<String>): String {
        val log = if (entries.isEmpty()) "No events recorded." else entries.joinToString("\n")
        return "$header\n\nRecent Glint events (newest first):\n$log\n"
    }

    fun write(a: Activity, uri: Uri, done: (Boolean) -> Unit) {
        val text = build(a)
        val app = a.applicationContext
        io.execute {
            val ok = runCatching {
                app.contentResolver.openOutputStream(uri, "w")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                true
            }.onFailure { LogBuffer.tag("Diagnostics", "could not save report", it) }.getOrDefault(false)
            main.post { done(ok) }
        }
    }
}
