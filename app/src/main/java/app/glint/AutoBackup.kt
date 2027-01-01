package app.glint

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import java.util.concurrent.Executors

/**
 * Saves a backup once a week to a folder the user chose, and keeps the newest few. It uses
 * Android's own folder access, so it needs no storage permission, and it only ever deletes files
 * it made itself.
 */
object AutoBackup {
    const val KEEP = 4
    private const val WEEK = 7 * 86_400_000L
    private const val DAY = 86_400_000L
    private const val TREE = "auto_backup_tree"
    private const val LAST = "auto_backup_at"
    private const val TRIED = "auto_backup_tried"
    private const val FILES = "auto_backup_files"
    private const val FAILED = "auto_backup_failed"

    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    val on: Boolean get() = tree() != null
    fun tree(): Uri? = Prefs.raw().getString(TREE, null)?.let { Uri.parse(it) }
    fun lastAt(): Long = Prefs.raw().getLong(LAST, 0L)
    fun failed(): Boolean = Prefs.raw().getBoolean(FAILED, false)

    /** Due a week after the last one; after a failure, tried again a day later. A clock set back counts as due. */
    fun due(last: Long, tried: Long, now: Long): Boolean = when {
        last > now || tried > now -> true
        now - last < WEEK -> false
        else -> now - tried >= DAY
    }

    /** Which files go, oldest first, so that [KEEP] remain. */
    fun surplus(files: List<String>): List<String> = files.dropLast(KEEP)

    /** The folder's name, for people. */
    fun folderName(uri: Uri): String = runCatching {
        DocumentsContract.getTreeDocumentId(uri).substringAfter(':').trimEnd('/').substringAfterLast('/')
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: tr("the chosen folder")

    fun choose(c: Context, uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { c.contentResolver.takePersistableUriPermission(uri, flags) }
        val old = tree()
        if (old != null && old != uri) runCatching { c.contentResolver.releasePersistableUriPermission(old, flags) }
        val e = Prefs.raw().edit().putString(TREE, uri.toString()).putBoolean(FAILED, false)
        // files in another folder are left there for good
        if (old != uri) e.remove(FILES)
        e.apply()
    }

    fun stop(c: Context) {
        tree()?.let {
            runCatching {
                c.contentResolver.releasePersistableUriPermission(it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        }
        Prefs.raw().edit().remove(TREE).remove(LAST).remove(TRIED).remove(FILES).remove(FAILED).apply()
    }

    /** Called on the main thread every so often; does nothing until a backup is due. */
    fun maybe(c: Context) {
        val p = Prefs.raw()
        if (on && due(p.getLong(LAST, 0L), p.getLong(TRIED, 0L), System.currentTimeMillis())) run(c)
    }

    /** Main thread: saves now. [done] hears whether it worked. */
    fun run(c: Context, done: ((Boolean) -> Unit)? = null) {
        val folder = tree() ?: run { done?.invoke(false); return }
        // an empty setup must never push good backups out
        if (Store.all().isEmpty()) { done?.invoke(false); return }
        val app = c.applicationContext
        val json = Backup.toJson(app)
        Prefs.raw().edit().putLong(TRIED, System.currentTimeMillis()).apply()
        io.execute {
            val made = runCatching {
                val r = app.contentResolver
                val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
                val file = DocumentsContract.createDocument(r, parent, "application/json", Backup.fileName())!!
                val ok = runCatching { r.openOutputStream(file, "wt")!!.use { it.write(json.toByteArray(Charsets.UTF_8)) } }.isSuccess
                if (!ok) { runCatching { DocumentsContract.deleteDocument(r, file) }; error("couldn't write") }
                file.toString()
            }.onFailure { LogBuffer.tag("AutoBackup", "couldn't save the weekly backup", it) }.getOrNull()
            if (made != null) {
                val files = (Prefs.raw().getString(FILES, "") ?: "").lines().filter { it.isNotBlank() } + made
                val gone = surplus(files)
                for (f in gone) runCatching { DocumentsContract.deleteDocument(app.contentResolver, Uri.parse(f)) }
                Prefs.raw().edit().putString(FILES, (files - gone.toSet()).joinToString("\n"))
                    .putLong(LAST, System.currentTimeMillis()).putBoolean(FAILED, false).apply()
            } else Prefs.raw().edit().putBoolean(FAILED, true).apply()
            if (done != null) main.post { done(made != null) }
        }
    }
}
