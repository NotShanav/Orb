package com.example.quicksettings

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.example.MainActivity
import com.example.R
import com.example.data.AppSettingsRepository
import com.example.vpn.OrbVpnController
import com.example.vpn.VpnStatus

/**
 * Android Quick Settings Tile that lets the user toggle Offline Orb app isolation
 * directly from the system Quick Settings shade while keeping state strictly truthful.
 */
class OrbQuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val currentStatus = OrbVpnController.status.value
        val repo = AppSettingsRepository.getInstance(applicationContext)
        val blockedPackages = repo.blockedPackagesFlow.value

        when (currentStatus) {
            is VpnStatus.Active -> {
                if (OrbVpnController.isRigidLocked(applicationContext)) {
                    // Rigid Mode prevents deactivation; open the app cleanly
                    openMainActivity()
                } else {
                    OrbVpnController.stopVpn(applicationContext)
                }
            }
            is VpnStatus.Connecting, is VpnStatus.Disconnecting -> {
                // Transition in progress; ignore rapid double-tap
            }
            is VpnStatus.Disconnected, is VpnStatus.Error -> {
                val needsVpnConsent = VpnService.prepare(applicationContext) != null
                if (blockedPackages.isEmpty() || needsVpnConsent) {
                    openMainActivity()
                } else {
                    OrbVpnController.startVpn(applicationContext, blockedPackages)
                }
            }
        }
        syncTileState()
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val status = OrbVpnController.status.value
        val repo = AppSettingsRepository.getInstance(applicationContext)
        val blockedCount = repo.blockedPackagesFlow.value.size

        tile.label = getString(R.string.app_name)
        when (status) {
            is VpnStatus.Active -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = if (status.isolatedPackageCount == 1) {
                        "1 app isolated"
                    } else {
                        "${status.isolatedPackageCount} apps isolated"
                    }
                }
            }
            is VpnStatus.Connecting -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Connecting…"
                }
            }
            is VpnStatus.Disconnecting -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Restoring…"
                }
            }
            is VpnStatus.Disconnected, is VpnStatus.Error -> {
                tile.state = if (blockedCount > 0) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = if (blockedCount > 0) {
                        "Standby ($blockedCount ready)"
                    } else {
                        "Select apps"
                    }
                }
            }
        }
        tile.updateTile()
    }

    private fun openMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val TAG = "OrbQuickSettingsTile"

        fun requestSync(context: Context) {
            try {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, OrbQuickSettingsTileService::class.java)
                )
            } catch (e: Exception) {
                Log.d(TAG, "Tile sync skipped: ${e.message}")
            }
        }
    }
}
