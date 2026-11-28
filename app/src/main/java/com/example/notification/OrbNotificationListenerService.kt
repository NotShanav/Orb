package com.example.notification

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.example.data.AppSettingsRepository
import com.example.vpn.OrbVpnController
import com.example.vpn.VpnStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Service that suppresses and dismisses notifications from apps selected for isolation.
 *
 * Privacy Guarantee:
 * Strictly inspects StatusBarNotification.packageName to match against the local isolated
 * package set. Does NOT read notification titles, text bodies, contact names, or extras,
 * and never persists or transmits any notification data.
 */
class OrbNotificationListenerService : NotificationListenerService() {

    private var serviceScope: CoroutineScope? = null
    @Volatile
    private var currentActivePackages: Set<String> = emptySet()
    @Volatile
    private var isIsolationActive: Boolean = false

    override fun onCreate() {
        super.onCreate()
        activeServiceInstance = this
        Log.d(TAG, "OrbNotificationListenerService created")
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeServiceInstance = this
        isListenerConnected = true
        Log.i(TAG, "Notification listener connected to system service")

        val repo = AppSettingsRepository.getInstance(applicationContext)

        // 1. Synchronously initialize state immediately so incoming notifications
        // arriving right as the service binds are not missed
        currentActivePackages = repo.blockedPackagesFlow.value.filter { it != packageName }.toSet()
        isIsolationActive = repo.isIsolationActive() || (OrbVpnController.status.value is VpnStatus.Active)
        if (isIsolationActive) {
            dismissExistingActiveNotifications(currentActivePackages)
        }

        // 2. Re-create a clean, uncancelled CoroutineScope to collect state updates
        serviceScope?.cancel()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        serviceScope = scope

        scope.launch {
            combine(
                OrbVpnController.status,
                repo.isIsolationActiveFlow,
                repo.blockedPackagesFlow
            ) { vpnStatus, repoActive, blockedPackages ->
                Triple(vpnStatus, repoActive, blockedPackages)
            }.collect { (vpnStatus, repoActive, blockedPackages) ->
                val active = (vpnStatus is VpnStatus.Active) || repoActive
                isIsolationActive = active
                currentActivePackages = blockedPackages.filter { it != packageName }.toSet()

                if (active) {
                    dismissExistingActiveNotifications(currentActivePackages)
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isListenerConnected = false
        if (activeServiceInstance === this) {
            activeServiceInstance = null
        }
        serviceScope?.cancel()
        serviceScope = null
        Log.i(TAG, "Notification listener disconnected; requesting rebind")

        // Prompt the system to rebind if unbind was triggered by memory pressure,
        // sleep, or OEM background pause
        triggerRebind(this)
    }

    override fun onDestroy() {
        if (activeServiceInstance === this) {
            activeServiceInstance = null
        }
        isListenerConnected = false
        serviceScope?.cancel()
        serviceScope = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val repo = AppSettingsRepository.getInstance(applicationContext)
        val active = isIsolationActive || repo.isIsolationActive() || (OrbVpnController.status.value is VpnStatus.Active)
        if (!active) return

        val targetPackage = sbn.packageName
        val activePackages = if (currentActivePackages.isNotEmpty()) {
            currentActivePackages
        } else {
            repo.blockedPackagesFlow.value.filter { it != packageName }.toSet()
        }

        if (shouldSuppress(targetPackage, activePackages, packageName)) {
            Log.d(TAG, "Dismissing incoming notification from isolated package: $targetPackage (key=${sbn.key})")
            cancelNotificationSafely(sbn)

            // For WhatsApp chained FCM pushes, background alerts ("You may have new messages"),
            // or group message updates, clean up any related group notifications for this package.
            cleanNotificationsForPackage(targetPackage)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // No action needed when notification is removed
    }

    /**
     * Safely cancels a notification by key, with package/tag/id fallback for OEM environments.
     */
    private fun cancelNotificationSafely(sbn: StatusBarNotification) {
        var cancelled = false
        try {
            cancelNotification(sbn.key)
            cancelled = true
        } catch (e: Exception) {
            Log.w(TAG, "cancelNotification(key) failed for ${sbn.key}", e)
        }

        if (!cancelled) {
            try {
                @Suppress("DEPRECATION")
                cancelNotification(sbn.packageName, sbn.tag, sbn.id)
            } catch (e: Exception) {
                Log.w(TAG, "cancelNotification(pkg, tag, id) fallback failed", e)
            }
        }
    }

    /**
     * Dismisses any active notifications for a specific isolated package, preventing
     * lingering group summaries or chained FCM alerts.
     */
    private fun cleanNotificationsForPackage(targetPkg: String) {
        try {
            val activeList = activeNotifications ?: return
            for (activeSbn in activeList) {
                if (activeSbn.packageName == targetPkg) {
                    cancelNotificationSafely(activeSbn)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error cleaning active notifications for $targetPkg", e)
        }
    }

    /**
     * Iterates through currently active notifications and dismisses any belonging to
     * isolated apps.
     */
    fun dismissExistingActiveNotifications(isolatedPackages: Set<String>) {
        if (isolatedPackages.isEmpty()) return
        try {
            val activeNotificationsList = activeNotifications ?: return
            var dismissedCount = 0
            for (sbn in activeNotificationsList) {
                val pkg = sbn.packageName
                if (shouldSuppress(pkg, isolatedPackages, packageName)) {
                    cancelNotificationSafely(sbn)
                    dismissedCount++
                }
            }
            if (dismissedCount > 0) {
                Log.i(TAG, "Dismissed $dismissedCount existing notifications from isolated apps")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to inspect or dismiss active notifications", e)
        }
    }

    companion object {
        private const val TAG = "OrbNotificationListener"

        @Volatile
        var activeServiceInstance: OrbNotificationListenerService? = null
            private set

        @Volatile
        var isListenerConnected: Boolean = false
            internal set

        /**
         * Requests the system to rebind the listener service on API 24+.
         */
        fun triggerRebind(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    requestRebind(ComponentName(context, OrbNotificationListenerService::class.java))
                    Log.d(TAG, "requestRebind submitted successfully")
                } catch (e: Exception) {
                    Log.w(TAG, "requestRebind failed: ${e.message}")
                }
            }
        }

        /**
         * Watchdog to ensure the notification listener is active if permission was granted.
         */
        fun ensureConnected(context: Context) {
            if (isNotificationAccessGranted(context) && activeServiceInstance == null) {
                Log.i(TAG, "ensureConnected: Access granted but instance is null. Requesting rebind.")
                triggerRebind(context)
            }
        }

        /**
         * Pure filtering logic:
         * Returns true only if targetPackage is non-blank, not self, and in the selectedPackages set.
         */
        fun shouldSuppress(
            targetPackage: String?,
            selectedPackages: Set<String>,
            ownPackage: String
        ): Boolean {
            if (targetPackage.isNullOrBlank()) return false
            if (targetPackage == ownPackage) return false
            return selectedPackages.contains(targetPackage)
        }

        /**
         * Checks whether notification listener access is currently enabled for this app.
         */
        fun isNotificationAccessGranted(context: Context): Boolean {
            // Check via NotificationManagerCompat
            try {
                val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
                if (enabledPackages.contains(context.packageName)) {
                    return true
                }
            } catch (_: Exception) {
            }

            // Fallback via Settings.Secure
            return try {
                val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                if (!flat.isNullOrEmpty()) {
                    val ownPkg = context.packageName
                    flat.split(":").any { name ->
                        val cn = ComponentName.unflattenFromString(name)
                        cn != null && cn.packageName == ownPkg
                    }
                } else {
                    false
                }
            } catch (_: Exception) {
                false
            }
        }
    }
}
