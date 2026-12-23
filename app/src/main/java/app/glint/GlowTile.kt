package app.glint

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * The "Pause glows" Quick Settings tile: one tap in the shade to silence every glow
 * (no lighting, no waking, no panels) and one more to bring them back.
 */
class GlowTile : TileService() {

    override fun onStartListening() {
        Store.init(this)
        sync()
    }

    override fun onClick() {
        Store.init(this)
        GlowController.init(this)
        val paused = !Prefs.paused
        Prefs.paused = paused
        GlowController.setPaused(paused)
        sync()
    }

    private fun sync() {
        val t = qsTile ?: return
        t.state = if (Prefs.paused) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = tr(if (Prefs.paused) "Glows paused" else "Pause glows")
        t.updateTile()
    }
}
