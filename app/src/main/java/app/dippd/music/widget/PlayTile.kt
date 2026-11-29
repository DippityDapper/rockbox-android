package app.dippd.music.widget

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.dippd.music.MusicApp

class PlayTile : TileService() {
    private val container get() = (application as MusicApp).container

    override fun onStartListening() {
        val now = container.player.state.value
        qsTile?.apply {
            state = if (now.isPlaying) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = now.title ?: getString(app.dippd.music.R.string.app_name)
            if (android.os.Build.VERSION.SDK_INT >= 29) subtitle = now.artist ?: "Play"
            updateTile()
        }
    }

    override fun onClick() {
        container.player.togglePlayPause()
        qsTile?.apply {
            state = if (state == Tile.STATE_ACTIVE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            updateTile()
        }
    }
}
