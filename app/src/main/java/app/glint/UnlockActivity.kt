package app.glint

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager

/**
 * Asks for the PIN or fingerprint after a glow is tapped on the lock screen, then runs what was
 * tapped. Android only takes that request from an activity, so this one is see-through: the
 * wallpaper stays behind the phone's own unlock prompt instead of a black screen.
 */
class UnlockActivity : Activity() {

    companion object {
        private var pending: (() -> Unit)? = null
        @Volatile private var showing = false

        /** Ask to unlock, then run [action]. A second tap while asking replaces the first. */
        fun unlockThen(c: Context, action: () -> Unit) {
            pending = action
            val i = Intent(c, UnlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            if (runCatching { c.startActivity(i) }.isSuccess) {
                Handler(Looper.getMainLooper()).postDelayed({
                    if (!showing && pending != null) LockAccess.postFullScreen(c, i)
                }, 450)
                return
            }
            LockAccess.postFullScreen(c, i)
        }
    }

    private val main = Handler(Looper.getMainLooper())
    /** The phone's unlock prompt is up. */
    private var asking = false

    /** The screen went off while asking: forget the tap, so nothing opens at a later unlock. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = cancel()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showing = true
        LockAccess.cancel(this)
        // Ask Android to show the unlock prompt without showing this activity over the lock screen:
        // showWhenLocked would occlude the prompt and cancel our request on Android 16.
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        // if a phone closes its prompt without telling us, a touch gets back to the lock screen
        setContentView(View(this).apply { setOnClickListener { cancel() } })
        registerSystemReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        ask()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        LockAccess.cancel(this)
        ask()
    }

    private fun ask() {
        if (asking) return
        if (pending == null) { close(); return }
        val km = getSystemService(KeyguardManager::class.java)
        if (km == null || !km.isKeyguardLocked) { done(); return }
        asking = true
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = unlocked()
            override fun onDismissCancelled() = cancel()
            override fun onDismissError() = cancel()
        })
    }

    /** Android reports the unlock a moment before the lock screen has gone; wait, or it asks twice. */
    private fun unlocked(tries: Int = 0) {
        if (isFinishing || isDestroyed) return
        if (Waker.locked(this) && tries < 20) main.postDelayed({ unlocked(tries + 1) }, 50)
        else done()
    }

    private fun done() {
        asking = false
        val action = pending
        pending = null
        action?.invoke() // before closing: Android lets a visible activity open other apps
        close()
    }

    private fun cancel() {
        asking = false
        pending = null
        close()
    }

    @Suppress("DEPRECATION")
    private fun close() {
        if (isFinishing) return
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOff) }
        LockAccess.cancel(this)
        main.removeCallbacksAndMessages(null)
        showing = false
        super.onDestroy()
    }
}
