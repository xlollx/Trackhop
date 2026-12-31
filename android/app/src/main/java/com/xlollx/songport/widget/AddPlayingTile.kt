package com.xlollx.songport.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R

/**
 * Quick Settings tile "Add this song": opens Tools › Add the song that is playing (ui/PlayingPage), which asks the
 * connected accounts what plays. The tile itself asks nobody and knows nothing of the song: the panel can be opened
 * by anyone holding the phone, and on a locked one Android asks to unlock first.
 */
class AddPlayingTile : TileService() {
    override fun onTileAdded() { super.onTileAdded(); added(this, true) }
    override fun onTileRemoved() { added(this, false); super.onTileRemoved() }

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply { state = Tile.STATE_INACTIVE; label = getString(R.string.play_tile); if (Build.VERSION.SDK_INT >= 30) stateDescription = ""; updateTile() }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_ADD_PLAYING).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = Runnable {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
        }
        if (isLocked) unlockAndRun(open) else open.run()
    }

    companion object {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("tiles", Context.MODE_PRIVATE)
        /** Whether the tile is in the panel, as Android last said: its page then stops offering it. */
        fun added(ctx: Context): Boolean = prefs(ctx).getBoolean("playing", false)
        fun added(ctx: Context, there: Boolean) = prefs(ctx).edit().putBoolean("playing", there).apply()
    }
}
