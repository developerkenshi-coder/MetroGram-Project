package com.metrowin.metrogram.notify

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.metrowin.metrogram.telegram.TelegramActivity

/** The quick settings tile "Saved messages" (idea 92): one tap opens the app on the chat with oneself. It holds no data; the lock of the app asks for the code as for any other start. */
class SavedTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    // Below API 34 only the Intent form exists; the other branch uses the PendingIntent one.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val open = open(this)
        // The phone is unlocked first when it must be; the shade closes with the start.
        unlockAndRun {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            else @Suppress("DEPRECATION") startActivityAndCollapse(open)
        }
    }

    companion object {
        fun open(context: android.content.Context) = Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_SAVED).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
