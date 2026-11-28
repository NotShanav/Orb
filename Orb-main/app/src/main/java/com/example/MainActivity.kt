package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.example.data.AppSettingsRepository
import com.example.remote.RemoteControlController
import com.example.ui.screens.AppSelectionScreen
import com.example.ui.screens.MainOrbScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.OfflineOrbTheme
import com.example.vpn.OrbVpnController
import com.example.vpn.VpnStatus

private enum class CurrentScreen {
    ORB,
    APPS,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            OfflineOrbTheme {
                OfflineOrbApp(activity = this)
            }
        }
    }
}

@Composable
private fun OfflineOrbApp(activity: MainActivity) {
    val repository = remember { AppSettingsRepository.getInstance(activity) }
    val blockedPackages by repository.blockedPackagesFlow.collectAsState()
    val reducedMotion by repository.reducedMotionFlow.collectAsState()
    val vpnStatus by OrbVpnController.status.collectAsState()

    var currentScreen by remember { mutableStateOf(CurrentScreen.ORB) }

    // Launcher for official Android VpnService consent dialog
    val vpnPrepareLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            OrbVpnController.startVpn(activity, blockedPackages)
        } else {
            OrbVpnController.setStatus(
                VpnStatus.Error("VPN permission was declined. Offline Orb requires system VPN consent to isolate selected apps.")
            )
        }
    }

    // Launcher for notification permission (Android 13+)
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Continue regardless of notification permission grant;
        // foreground service will still proceed.
    }

    // Request POST_NOTIFICATIONS on Android 13+ on initial launch
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasPermission = ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPermission) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (repository.remoteControlEnabledFlow.value) {
            RemoteControlController.startServer(activity)
        }
    }

    val requestVpnActivation = {
        val prepareIntent = VpnService.prepare(activity)
        if (prepareIntent != null) {
            // Android official consent dialog is required
            vpnPrepareLauncher.launch(prepareIntent)
        } else {
            // Already prepared, start traffic sink directly
            OrbVpnController.startVpn(activity, blockedPackages)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
    ) {
        Crossfade(
            targetState = currentScreen,
            label = "screen_crossfade"
        ) { screen ->
            when (screen) {
                CurrentScreen.ORB -> {
                    MainOrbScreen(
                        vpnStatus = vpnStatus,
                        blockedPackages = blockedPackages,
                        reducedMotion = reducedMotion,
                        isVisible = (currentScreen == CurrentScreen.ORB),
                        onNavigateToApps = { currentScreen = CurrentScreen.APPS },
                        onNavigateToSettings = { currentScreen = CurrentScreen.SETTINGS },
                        onRequestVpnActivation = requestVpnActivation
                    )
                }
                CurrentScreen.APPS -> {
                    AppSelectionScreen(
                        blockedPackages = blockedPackages,
                        onBack = { currentScreen = CurrentScreen.ORB }
                    )
                }
                CurrentScreen.SETTINGS -> {
                    SettingsScreen(
                        vpnStatus = vpnStatus,
                        blockedPackages = blockedPackages,
                        onBack = { currentScreen = CurrentScreen.ORB },
                        onRequestVpnActivation = requestVpnActivation,
                        onNavigateToApps = { currentScreen = CurrentScreen.APPS }
                    )
                }
            }
        }
    }
}
