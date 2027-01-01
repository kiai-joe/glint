package app.glint

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.os.Bundle
import android.widget.Toast
import java.util.concurrent.Executors

/** What holding Glint's icon on the Home Screen offers. */
object Shortcuts {
    const val PAUSE = "app.glint.PAUSE_HOUR"
    const val MORNING = "app.glint.PAUSE_MORNING"
    const val RESUME = "app.glint.RESUME"
    const val HISTORY = "app.glint.HISTORY"

    @Volatile private var shown = ""
    // ShortcutManager's writes are worker-thread calls (and may do IPC): one queue keeps their order.
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "glint-shortcuts").apply { isDaemon = true }
    }

    /** Puts up the shortcuts that make sense now: Resume while paused, otherwise two lengths of pause. */
    fun sync(c: Context) {
        val paused = Prefs.paused
        val want = "$paused/${L.locale()}"
        if (want == shown) return
        val app = c.applicationContext
        val sm = app.getSystemService(ShortcutManager::class.java) ?: return
        val list = ArrayList<ShortcutInfo>()
        if (paused) list.add(make(app, RESUME, "Resume glows", R.drawable.lc_play))
        else {
            list.add(make(app, PAUSE, "Pause 1 h", R.drawable.lc_pause))
            list.add(make(app, MORNING, "Until morning", R.drawable.lc_moon))
        }
        list.add(make(app, HISTORY, "History", R.drawable.lc_history))
        worker.execute {
            if (want == shown) return@execute
            // Android limits how often a background app may change these: try again next time
            if (runCatching { sm.setDynamicShortcuts(list) }.getOrDefault(false)) shown = want
        }
    }

    private fun make(c: Context, action: String, label: String, icon: Int): ShortcutInfo {
        val i = Intent(c, ShortcutActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return ShortcutInfo.Builder(c, action)
            .setShortLabel(tr(label)).setLongLabel(tr(label))
            .setIcon(Icon.createWithAdaptiveBitmap(picture(c, icon)))
            .setIntent(i).build()
    }

    /** The app's own icon style, gold on near-black, since launchers show shortcut icons as they are. */
    private fun picture(c: Context, res: Int): Bitmap {
        val size = c.dp(108)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.drawColor(D.BG)
        val d = c.getDrawable(res)?.mutate() ?: return b
        d.setTint(D.ACCENT)
        val pad = c.dp(36)
        d.setBounds(pad, pad, size - pad, size - pad)
        d.draw(cv)
        return b
    }
}

/** Runs a shortcut and is gone again; it never shows a screen of its own. */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        GlowController.init(this)
        fun pause(until: Long) {
            GlowController.pauseUntil(until)
            Toast.makeText(this, trf("Glows are paused until %s.", SettingsActions.whenAt(this, until)), Toast.LENGTH_SHORT).show()
        }
        when (intent?.action) {
            Shortcuts.PAUSE -> pause(System.currentTimeMillis() + 3_600_000L)
            Shortcuts.MORNING -> pause(Rules.morning())
            Shortcuts.RESUME -> {
                GlowController.pauseUntil(0L)
                Toast.makeText(this, tr("Glows are back on."), Toast.LENGTH_SHORT).show()
            }
            Shortcuts.HISTORY -> startActivity(HistoryActivity.intent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}
