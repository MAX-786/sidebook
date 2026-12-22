package io.github.max786.sidebook.capture

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.max786.sidebook.graph

/** Starts and stops capturing from the quick settings, without leaving the video. */
class CaptureTile : TileService() {
    override fun onTileAdded() = remember(true)

    override fun onTileRemoved() = remember(false)

    private fun remember(isAdded: Boolean) = graph.settings.update { it.copy(tileAdded = isAdded) }

    override fun onStartListening() = show(graph.capture.target.value != null)

    private fun show(isOn: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (isOn) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = if (isOn) "On" else "Off"
        tile.updateTile()
    }

    override fun onClick() {
        if (graph.capture.target.value != null) {
            graph.capture.stop()
            show(false)
        } else if (isLocked) {
            unlockAndRun(::open)
        } else {
            open()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // The replacement came with Android 14.
    private fun open() {
        // A sheet that was left open earlier would still name the video of that time.
        val intent = Intent(this, ShareActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
