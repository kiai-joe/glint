package app.glint

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Glint's accessibility service. It reads nothing on screen; Android simply allows an
 * accessibility service's windows above the lock screen, so the glows stay visible there.
 */
class GlintAccess : AccessibilityService() {
    companion object {
        @Volatile private var active: GlintAccess? = null
        fun connected(): Boolean = active != null

        /** True when an IME window is on screen. Only the window type is read, never its contents. */
        fun keyboardOpen(): Boolean {
            val s = active ?: return false
            return runCatching {
                s.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            }.getOrDefault(false)
        }

        /**
         * True when an app covers the screen with no system bars (a video, a game, a full-screen
         * reader). Only window types are read, never window contents.
         */
        fun fullscreen(): Boolean {
            val s = active ?: return false
            return runCatching {
                val ws = s.windows ?: return false
                if (ws.isEmpty()) return false
                var app = false
                var bars = false
                val r = Rect()
                for (w in ws) {
                    when (w.type) {
                        AccessibilityWindowInfo.TYPE_APPLICATION -> app = true
                        AccessibilityWindowInfo.TYPE_SYSTEM -> {
                            w.getBoundsInScreen(r)
                            if (!r.isEmpty) bars = true
                        }
                    }
                }
                app && !bars
            }.getOrDefault(false)
        }
    }

    /**
     * Android rarely stops an accessibility service, so it also watches over the notification
     * reader: each time the screen comes on, a dropped reader is reconnected.
     */
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            Waker.screenChanged()
            if (i.action == Intent.ACTION_SCREEN_OFF) GlowController.closePanel(clearRead = false)
            if (i.action == Intent.ACTION_SCREEN_ON) GlowController.resumeFrames()
            if (!EdgeListener.connected()) Keeper.check(c)
        }
    }
    private var watching = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
        F.init(this)
        Store.init(this)
        GlowController.init(this)
        LogBuffer.tag("Access", "lock-screen service connected")
        GlowController.attachAccess(this)
        EdgeListener.ensureBound(this)
        Keeper.schedule(this)
        if (!watching) {
            registerSystemReceiver(this, screen, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
            })
            watching = true
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        LogBuffer.tag("Access", "lock-screen service disconnected")
        if (active === this) active = null
        GlowController.attachAccess(null)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (active === this) active = null
        GlowController.attachAccess(null)
        if (watching) { runCatching { unregisterReceiver(screen) }; watching = false }
        super.onDestroy()
    }
}
