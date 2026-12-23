package app.glint

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.accessibility.AccessibilityEvent

/**
 * Glint's accessibility service. It reads nothing on screen; Android simply allows an
 * accessibility service's windows above the lock screen, so the glows stay visible there.
 */
class GlintAccess : AccessibilityService() {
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
        GlowController.attachAccess(null)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        GlowController.attachAccess(null)
        if (watching) { runCatching { unregisterReceiver(screen) }; watching = false }
        super.onDestroy()
    }
}
