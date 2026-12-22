// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.mpastilles.justeson.AppLanguage
import io.github.mpastilles.justeson.R
import io.github.mpastilles.justeson.devices.DeviceActions

/**
 * Quick Settings tile (D58): the main switch of the home screen, from the notification shade. Active = automatic
 * correction running (subtitle: profile of the current output); inactive = paused. Same pause as the home switch
 * ([EqService.shutdown] / [EqService.resume]): nothing restarts while paused.
 */
class CorrectionTileService : TileService() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onStartListening() {
        super.onStartListening()
        update()
    }

    override fun onClick() {
        super.onClick()
        if (EqService.isPaused(this)) EqService.resume(this) else EqService.shutdown(this)
        update()
    }

    private fun update() {
        val tile = qsTile ?: return
        val paused = EqService.isPaused(this)
        tile.state = if (paused) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = getString(R.string.tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_eq)
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (paused) getString(R.string.tile_paused)
            else runCatching { DeviceActions.currentDevice(this) }.getOrNull()
                ?.takeIf { it.enabled }?.activeProfile?.name ?: getString(R.string.tile_no_profile)
        }
        tile.updateTile()
    }

    companion object {
        /** Asks the system to redraw the tile (main switch changed in the app). */
        fun refresh(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, CorrectionTileService::class.java)) }
        }
    }
}
