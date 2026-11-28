package com.example.vpn

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.IOException

class OrbVpnService : VpnService() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + Job())
    private var vpnInterface: ParcelFileDescriptor? = null
    private var packetDropJob: Job? = null
    private var timerPendingIntent: PendingIntent? = null
    private var isolatedCount: Int = 0
    private var currentPackages: Set<String> = emptySet()
    @Volatile
    private var isLoopRunning = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY
        Log.d(TAG, "onStartCommand action=$action")

        when (action) {
            ACTION_START -> {
                val packages = intent.getStringArrayListExtra(EXTRA_PACKAGES)?.toSet() ?: emptySet()
                startIsolation(packages)
            }
            ACTION_STOP -> {
                val force = intent.getBooleanExtra(EXTRA_FORCE_STOP, false)
                val repo = AppSettingsRepository.getInstance(applicationContext)
                if (!force && repo.isCurrentlyRigidLocked()) {
                    Log.w(TAG, "ACTION_STOP rejected: Rigid Mode is active and locked.")
                    return START_NOT_STICKY
                }
                repo.clearTimerSession()
                stopIsolation()
            }
            ACTION_TIMER_EXPIRED -> {
                Log.i(TAG, "Timer alarm fired. Auto-restoring network and clearing session.")
                AppSettingsRepository.getInstance(applicationContext).clearTimerSession()
                stopIsolation()
            }
            ACTION_UPDATE_PACKAGES -> {
                val packages = intent.getStringArrayListExtra(EXTRA_PACKAGES)?.toSet() ?: emptySet()
                updateIsolation(packages)
            }
        }

        return START_NOT_STICKY
    }

    private fun startIsolation(packages: Set<String>) {
        val validPackages = packages.filter { it != packageName }.toSet()
        if (validPackages.isEmpty()) {
            Log.e(TAG, "No valid packages provided for isolation")
            OrbVpnController.setStatus(VpnStatus.Error("No valid apps selected to isolate."))
            stopSelf()
            return
        }

        // Clean up previous tunnel if any was running
        closeTunnel()

        // Start foreground notification immediately
        startForegroundServiceNotification(validPackages.size)

        val success = establishTunnel(validPackages)
        if (!success) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun updateIsolation(packages: Set<String>) {
        val validPackages = packages.filter { it != packageName }.toSet()
        if (validPackages.isEmpty()) {
            Log.d(TAG, "Updated package list is empty, stopping isolation")
            stopIsolation()
            return
        }

        Log.d(TAG, "Rebuilding isolation tunnel for ${validPackages.size} packages")
        closeTunnel()
        startForegroundServiceNotification(validPackages.size)
        val success = establishTunnel(validPackages)
        if (!success) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun establishTunnel(packages: Set<String>): Boolean {
        try {
            val builder = Builder()
            builder.setSession("Offline Orb Traffic Sink")
            builder.setMtu(1500)

            // IPv4 traffic sink configuration
            builder.addAddress("10.120.0.1", 32)
            builder.addRoute("0.0.0.0", 0)

            // IPv6 traffic sink configuration to prevent IPv6 leak / bypass
            builder.addAddress("fd00:1:fd00:1::1", 128)
            builder.addRoute("::", 0)

            // Route DNS requests into the sink so DNS queries fail locally without leaking
            builder.addDnsServer("10.120.0.1")
            builder.addDnsServer("fd00:1:fd00:1::1")

            var validAppCount = 0
            val pm = packageManager
            for (pkg in packages) {
                try {
                    pm.getPackageInfo(pkg, 0)
                    // CRITICAL: ONLY the packages being isolated are passed to addAllowedApplication!
                    // All other apps bypass this VPN and use the normal network.
                    builder.addAllowedApplication(pkg)
                    validAppCount++
                } catch (e: PackageManager.NameNotFoundException) {
                    Log.w(TAG, "Package $pkg not found on device, skipping")
                }
            }

            if (validAppCount == 0) {
                OrbVpnController.setStatus(VpnStatus.Error("None of the selected apps are currently installed."))
                return false
            }

            builder.setBlocking(true)
            val pfd = builder.establish()

            if (pfd == null) {
                Log.e(TAG, "Builder.establish() returned null. Possible VPN conflict or revoked permission.")
                OrbVpnController.setStatus(
                    VpnStatus.Error("Could not establish VPN tunnel. Another VPN may be active or permission was revoked.")
                )
                return false
            }

            vpnInterface = pfd
            currentPackages = packages

            // Start the packet read/drop loop
            startPacketDropLoop(pfd)

            // TRUTHFUL STATE: Only report ACTIVE after TUN interface is verified established and drop loop started
            OrbVpnController.setStatus(VpnStatus.Active(validAppCount, packages))
            com.example.quicksettings.OrbQuickSettingsTileService.requestSync(applicationContext)
            Log.i(TAG, "Isolation tunnel established successfully for $validAppCount apps")

            val repo = AppSettingsRepository.getInstance(applicationContext)
            repo.setIsolationActive(true)

            // Ensure notification listener service is connected and clear existing notifications
            com.example.notification.OrbNotificationListenerService.ensureConnected(applicationContext)
            com.example.notification.OrbNotificationListenerService.activeServiceInstance?.dismissExistingActiveNotifications(packages)

            // Initialize or resume timer if enabled
            if (repo.isTimerEnabledFlow.value) {
                val currentExpiry = repo.sessionExpiryEpochMsFlow.value
                val now = System.currentTimeMillis()
                val targetExpiry = if (currentExpiry > now) {
                    currentExpiry
                } else {
                    val durationSec = repo.timerDurationSecondsFlow.value
                    repo.startTimerSession(durationSec)
                    now + (durationSec * 1000L)
                }
                scheduleTimerAutoStop(targetExpiry)
                // One-time notification refresh: the system chronometer ticks the countdown itself
                notifyCountdown(targetExpiry)
            }
            return true

        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException while establishing VPN tunnel", e)
            OrbVpnController.setStatus(VpnStatus.Error("VPN permission not granted: ${e.message}"))
            return false
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error establishing VPN tunnel", e)
            OrbVpnController.setStatus(VpnStatus.Error("Tunnel error: ${e.message}"))
            return false
        }
    }

    private fun startPacketDropLoop(pfd: ParcelFileDescriptor) {
        isLoopRunning = true
        packetDropJob?.cancel()

        packetDropJob = serviceScope.launch {
            val buffer = ByteArray(32768)
            val inputStream = FileInputStream(pfd.fileDescriptor)
            try {
                while (isActive && isLoopRunning) {
                    val bytesRead = inputStream.read(buffer)
                    if (bytesRead <= 0) {
                        break
                    }
                    // Traffic sink: Discard packet immediately.
                    // Outbound packets from isolated apps are absorbed and dropped here.
                    OrbVpnController.incrementDroppedPackets()
                }
            } catch (e: IOException) {
                // Expected when ParcelFileDescriptor is closed upon disconnection
                Log.d(TAG, "Packet drop loop IO stream closed: ${e.message}")
            } catch (e: Exception) {
                if (isActive) {
                    Log.e(TAG, "Exception in packet drop loop", e)
                }
            } finally {
                isLoopRunning = false
            }
        }
    }

    /**
     * Single AlarmManager alarm for session end (no per-second work, no coroutine delay that
     * would drift while the CPU sleeps). Uses the inexact, permission-free Doze-aware API, so
     * expiry may land slightly late under heavy Doze but never needs SCHEDULE_EXACT_ALARM.
     */
    private fun scheduleTimerAutoStop(expiryEpochMs: Long) {
        cancelTimerAlarm()
        val pi = PendingIntent.getService(
            this,
            1,
            Intent(this, OrbVpnService::class.java).setAction(ACTION_TIMER_EXPIRED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        timerPendingIntent = pi
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, expiryEpochMs, pi)
    }

    private fun cancelTimerAlarm() {
        timerPendingIntent?.let {
            (getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(it)
        }
        timerPendingIntent = null
    }

    private fun notifyCountdown(expiryEpochMs: Long) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(isolatedCount, expiryEpochMs))
    }

    private fun closeTunnel() {
        isLoopRunning = false
        packetDropJob?.cancel()
        packetDropJob = null
        cancelTimerAlarm()

        try {
            vpnInterface?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing VPN parcel file descriptor", e)
        } finally {
            vpnInterface = null
        }
    }

    private fun stopIsolation() {
        Log.d(TAG, "Stopping isolation service")
        val repo = AppSettingsRepository.getInstance(applicationContext)
        repo.setIsolationActive(false)
        closeTunnel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        OrbVpnController.setStatus(VpnStatus.Disconnected)
        com.example.quicksettings.OrbQuickSettingsTileService.requestSync(applicationContext)
    }

    override fun onRevoke() {
        Log.w(TAG, "VPN service revoked by system or another VPN connected")
        val repo = AppSettingsRepository.getInstance(applicationContext)
        repo.clearTimerSession()
        repo.setIsolationActive(false)
        closeTunnel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        OrbVpnController.setStatus(
            VpnStatus.Error("VPN was disconnected by the system or another active VPN.")
        )
        com.example.quicksettings.OrbQuickSettingsTileService.requestSync(applicationContext)
        super.onRevoke()
    }

    override fun onDestroy() {
        Log.d(TAG, "OrbVpnService onDestroy")
        val repo = AppSettingsRepository.getInstance(applicationContext)
        repo.clearTimerSession()
        repo.setIsolationActive(false)
        closeTunnel()
        serviceScope.cancel()
        OrbVpnController.setStatus(VpnStatus.Disconnected)
        super.onDestroy()
    }

    private fun startForegroundServiceNotification(count: Int) {
        isolatedCount = count
        val notification = buildNotification(count, 0L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(isolatedCount: Int, expiryEpochMs: Long): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val appText = if (isolatedCount == 1) "1 app isolated" else "$isolatedCount apps isolated"

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.vpn_notification_title))
            .setContentText("Local traffic sink active • $appText")
            .setSmallIcon(R.drawable.ic_stat_orb)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOnlyAlertOnce(true)

        if (expiryEpochMs > System.currentTimeMillis()) {
            // System-rendered countdown: zero app wakeups for per-second updates
            builder.setWhen(expiryEpochMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        } else {
            builder.setShowWhen(false)
        }
        return builder.build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_channel_desc)
                setShowBadge(false)
                enableVibration(false)
                enableLights(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "OrbVpnService"
        const val ACTION_START = "com.example.vpn.ACTION_START"
        const val ACTION_STOP = "com.example.vpn.ACTION_STOP"
        const val ACTION_TIMER_EXPIRED = "com.example.vpn.ACTION_TIMER_EXPIRED"
        const val ACTION_UPDATE_PACKAGES = "com.example.vpn.ACTION_UPDATE_PACKAGES"
        const val EXTRA_PACKAGES = "extra_packages"
        const val EXTRA_FORCE_STOP = "extra_force_stop"

        private const val CHANNEL_ID = "offline_orb_vpn_channel"
        private const val NOTIFICATION_ID = 4040
    }
}
