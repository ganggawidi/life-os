package com.personal.lifeos.vpn

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.personal.lifeos.MainActivity

class LifeOsVpnTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val running = VpnStateHolder.state.value.isRunning
        if (running) {
            LifeOsVpnService.stop(this)
            refreshTile(forceActive = false)
            return
        }
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent == null) {
            LifeOsVpnService.start(this)
            refreshTile(forceActive = true)
        } else {
            val openApp = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(LifeOsVpnService.EXTRA_OPEN_QUANTUM_VPN, true)
            }
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(
                    android.app.PendingIntent.getActivity(
                        this,
                        12,
                        openApp,
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(openApp)
            }
        }
    }

    private fun refreshTile(forceActive: Boolean? = null) {
        val tile = qsTile ?: return
        val active = forceActive ?: VpnStateHolder.state.value.isRunning
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Quantum Shield"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) VpnStateHolder.state.value.activeKind.shortBadge else "Nonaktif"
        }
        tile.updateTile()
    }
}
