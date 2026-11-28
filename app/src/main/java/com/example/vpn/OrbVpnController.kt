package com.example.vpn

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object OrbVpnController {
    private const val TAG = "OrbVpnController"

    private val _status = MutableStateFlow<VpnStatus>(VpnStatus.Disconnected)
    val status: StateFlow<VpnStatus> = _status.asStateFlow()

    private val _packetsDropped = MutableStateFlow<Long>(0L)
    val packetsDropped: StateFlow<Long> = _packetsDropped.asStateFlow()

    fun setStatus(newStatus: VpnStatus) {
        Log.d(TAG, "VPN Status changed to: $newStatus")
        _status.value = newStatus
    }

    fun incrementDroppedPackets() {
        _packetsDropped.value += 1
    }

    fun resetDroppedPackets() {
        _packetsDropped.value = 0L
    }

    fun startVpn(context: Context, packages: Set<String>) {
        val validPackages = packages.filter { it != context.packageName }.toSet()
        if (validPackages.isEmpty()) {
            setStatus(VpnStatus.Error("No apps selected to isolate. Please select at least one app in Settings."))
            return
        }

        setStatus(VpnStatus.Connecting)
        val intent = Intent(context, OrbVpnService::class.java).apply {
            action = OrbVpnService.ACTION_START
            putStringArrayListExtra(OrbVpnService.EXTRA_PACKAGES, ArrayList(validPackages))
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start VPN service", e)
            setStatus(VpnStatus.Error("Failed to start isolation service: ${e.message}"))
        }
        com.example.quicksettings.OrbQuickSettingsTileService.requestSync(context)
    }

    fun isRigidLocked(context: Context): Boolean {
        val repo = com.example.data.AppSettingsRepository.getInstance(context)
        return (_status.value is VpnStatus.Active) && repo.isCurrentlyRigidLocked()
    }

    fun stopVpn(context: Context, force: Boolean = false): Boolean {
        if (_status.value is VpnStatus.Disconnected) return true

        if (!force && isRigidLocked(context)) {
            Log.w(TAG, "Deactivation rejected: Rigid Mode is active and locked.")
            return false
        }

        setStatus(VpnStatus.Disconnecting)
        val intent = Intent(context, OrbVpnService::class.java).apply {
            action = OrbVpnService.ACTION_STOP
            putExtra(OrbVpnService.EXTRA_FORCE_STOP, force)
        }
        try {
            context.startService(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop VPN service with intent, forcing stop", e)
            setStatus(VpnStatus.Disconnected)
        }
        com.example.quicksettings.OrbQuickSettingsTileService.requestSync(context)
        return true
    }

    fun updatePackagesIfActive(context: Context, packages: Set<String>) {
        val validPackages = packages.filter { it != context.packageName }.toSet()
        val currentStatus = _status.value

        if (currentStatus is VpnStatus.Active) {
            if (validPackages.isEmpty()) {
                stopVpn(context)
                return
            }
            val intent = Intent(context, OrbVpnService::class.java).apply {
                action = OrbVpnService.ACTION_UPDATE_PACKAGES
                putStringArrayListExtra(OrbVpnService.EXTRA_PACKAGES, ArrayList(validPackages))
            }
            try {
                context.startService(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send update packages intent", e)
            }
        }
        com.example.quicksettings.OrbQuickSettingsTileService.requestSync(context)
    }
}
