package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.notification.OrbNotificationListenerService
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppSettingsRepository
import com.example.data.OrbPaletteMode
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.DarkOutline
import com.example.ui.theme.DarkSurfaceContainer
import com.example.ui.theme.OrbAmber
import com.example.ui.theme.OrbOrange
import com.example.ui.theme.OrbRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.settings.DurationWheelPicker
import com.example.vpn.OrbVpnController
import com.example.vpn.VpnStatus

import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon as AndroidIcon
import android.os.Build
import com.example.quicksettings.OrbQuickSettingsTileService
import com.example.remote.RemoteControlController
import com.example.remote.RemoteServerStatus

@Composable
fun SettingsScreen(
    vpnStatus: VpnStatus,
    blockedPackages: Set<String>,
    onBack: () -> Unit,
    onRequestVpnActivation: () -> Unit = {},
    onNavigateToApps: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember { AppSettingsRepository.getInstance(context) }
    val reducedMotion by repository.reducedMotionFlow.collectAsState()
    val packetsDropped by OrbVpnController.packetsDropped.collectAsState()
    val isTimerEnabled by repository.isTimerEnabledFlow.collectAsState()
    val timerDurationSeconds by repository.timerDurationSecondsFlow.collectAsState()
    val isRigidMode by repository.isRigidModeFlow.collectAsState()
    val sessionExpiryEpochMs by repository.sessionExpiryEpochMsFlow.collectAsState()
    val currentPaletteMode by repository.orbPaletteModeFlow.collectAsState()
    val currentRenderStyle by repository.orbRenderStyleFlow.collectAsState()
    val orbGlowEnabled by repository.orbGlowEnabledFlow.collectAsState()
    val orbGyroEnabled by repository.orbGyroEnabledFlow.collectAsState()
    val remoteControlEnabled by repository.remoteControlEnabledFlow.collectAsState()
    val remoteMasterKeyEnabled by repository.remoteMasterKeyEnabledFlow.collectAsState()
    val remotePairingSecret by repository.remotePairingSecretFlow.collectAsState()
    val remoteStatus by RemoteControlController.status.collectAsState()
    val lastRemoteClient by RemoteControlController.lastConnectedClient.collectAsState()
    val clipboardManager = LocalClipboardManager.current

    val handleBack = {
        // Enforce immediate persistence of current timer duration before exiting
        repository.setTimerDurationSeconds(timerDurationSeconds)
        onBack()
    }

    BackHandler(onBack = handleBack)

    DisposableEffect(Unit) {
        onDispose {
            repository.setTimerDurationSeconds(timerDurationSeconds)
        }
    }

    val isLocked = (vpnStatus is VpnStatus.Active) && isRigidMode && isTimerEnabled && (sessionExpiryEpochMs > System.currentTimeMillis())
    var rigidModeError by remember { mutableStateOf<String?>(null) }
    var diagnosticFeedback by remember { mutableStateOf<String?>(null) }
    var qsTileFeedback by remember { mutableStateOf<String?>(null) }
    var pairingSecretVisible by remember { mutableStateOf(false) }
    var pairingKeyFeedback by remember { mutableStateOf<String?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var hasNotificationAccess by remember {
        mutableStateOf(OrbNotificationListenerService.isNotificationAccessGranted(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = OrbNotificationListenerService.isNotificationAccessGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val openNotificationAccessSettings = {
        try {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val intent = Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
        }
    }

    val recheckDiagnostics = {
        val prepareIntent = VpnService.prepare(context)
        hasNotificationAccess = OrbNotificationListenerService.isNotificationAccessGranted(context)
        diagnosticFeedback = if (prepareIntent == null) {
            "Android VPN system consent is granted. Tunnel subsystem is ready."
        } else {
            "VPN consent required. Tap the power symbol on the main screen to authorize."
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        // TOP APP BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = handleBack,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = TextPrimary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Settings & Diagnostics",
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // STATUS CARD
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "TRAFFIC SINK STATUS",
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val statusColor = when (vpnStatus) {
                        is VpnStatus.Active -> OrbRed
                        is VpnStatus.Connecting -> OrbAmber
                        is VpnStatus.Disconnecting -> OrbOrange
                        is VpnStatus.Disconnected -> TextMuted
                        is VpnStatus.Error -> Color(0xFFFF4444)
                    }
                    val statusText = when (vpnStatus) {
                        is VpnStatus.Active -> "ACTIVE (${vpnStatus.isolatedPackageCount} APPS ISOLATED)"
                        is VpnStatus.Connecting -> "CONNECTING TUNNEL..."
                        is VpnStatus.Disconnecting -> "DISCONNECTING..."
                        is VpnStatus.Disconnected -> "STANDBY (ALL NETWORKS NORMAL)"
                        is VpnStatus.Error -> "ERROR: ${vpnStatus.message}"
                    }

                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(statusColor, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = statusText,
                        color = statusColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Packets Dropped by Sink: $packetsDropped",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "TUN IPv4: 10.120.0.1/32 • IPv6: fd00:1:fd00:1::1/128",
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // TIMER & RIGID MODE SECTION CARD
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "TIMED ISOLATION & RIGID MODE",
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
                Spacer(modifier = Modifier.height(14.dp))

                // UPPER SWITCH: TIMER
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = null,
                            tint = if (isTimerEnabled) OrbAmber else TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Timer",
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Auto-disconnects isolation when duration expires",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Switch(
                        checked = isTimerEnabled,
                        onCheckedChange = { checked ->
                            if (!isLocked) {
                                repository.setTimerEnabled(checked)
                                if (!checked) {
                                    rigidModeError = null
                                }
                            }
                        },
                        enabled = !isLocked,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = OrbAmber,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = Color(0xFF222226),
                            uncheckedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier.testTag("timer_switch")
                    )
                }

                // DURATION PICKER (REVEALED WHEN TIMER IS ENABLED)
                if (isTimerEnabled) {
                    Spacer(modifier = Modifier.height(16.dp))

                    val hours = timerDurationSeconds / 3600
                    val minutes = (timerDurationSeconds % 3600) / 60
                    val seconds = timerDurationSeconds % 60
                    val durationText = String.format("%02dh %02dm %02ds", hours, minutes, seconds)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "DURATION",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = durationText,
                            color = if (isLocked) OrbAmber else TextPrimary,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    DurationWheelPicker(
                        totalSeconds = timerDurationSeconds,
                        onDurationChange = { newDuration ->
                            if (!isLocked) {
                                repository.setTimerDurationSeconds(newDuration)
                            }
                        },
                        enabled = !isLocked
                    )

                    if (isLocked) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Duration locked during active rigid session",
                            color = OrbAmber,
                            fontSize = 11.sp,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // LOWER SWITCH: RIGID MODE
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = if (isRigidMode) OrbRed else TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Rigid Mode",
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Prevents deactivating isolation from the orb until timer ends",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Switch(
                        checked = isRigidMode,
                        onCheckedChange = { checked ->
                            if (!isLocked) {
                                if (checked && (!isTimerEnabled || timerDurationSeconds <= 0)) {
                                    rigidModeError = "Rigid Mode requires Timer to be enabled with a positive duration."
                                } else {
                                    rigidModeError = null
                                    repository.setRigidModeEnabled(checked)
                                }
                            }
                        },
                        enabled = !isLocked,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = OrbRed,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = Color(0xFF222226),
                            uncheckedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier.testTag("rigid_mode_switch")
                    )
                }

                if (rigidModeError != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF281810), RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = OrbAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = rigidModeError!!,
                            color = OrbAmber,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }

                if (isLocked) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF261214), RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = OrbRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Rigid Mode is active. Isolation cannot be manually deactivated from the main orb until the timer expires.",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // START / STOP ISOLATION BUTTON UNDER RIGID MODE
                val isConnecting = vpnStatus is VpnStatus.Connecting
                val isActive = vpnStatus is VpnStatus.Active

                val (btnLabel, btnContainerColor, btnContentColor, btnIcon) = when {
                    isActive && isLocked -> Quadruple(
                        "ISOLATION ACTIVE • RIGID LOCKED",
                        Color(0xFF281416),
                        OrbRed,
                        Icons.Default.Lock
                    )
                    isActive -> Quadruple(
                        "DEACTIVATE ISOLATION",
                        Color(0xFF2A1618),
                        Color(0xFFFF5252),
                        Icons.Default.PowerSettingsNew
                    )
                    isConnecting -> Quadruple(
                        "CONNECTING ISOLATION SINK...",
                        Color(0xFF261D12),
                        OrbAmber,
                        Icons.Default.Refresh
                    )
                    else -> Quadruple(
                        "START ISOLATION",
                        OrbAmber,
                        AmoledBlack,
                        Icons.Default.PlayArrow
                    )
                }

                Button(
                    onClick = {
                        when {
                            isActive -> {
                                if (!isLocked) {
                                    OrbVpnController.stopVpn(context, force = false)
                                }
                            }
                            isConnecting -> {
                                // Transitioning
                            }
                            else -> {
                                if (blockedPackages.isEmpty()) {
                                    onNavigateToApps()
                                } else {
                                    onRequestVpnActivation()
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("settings_start_isolation_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = btnContainerColor,
                        contentColor = btnContentColor,
                        disabledContainerColor = btnContainerColor.copy(alpha = 0.5f),
                        disabledContentColor = btnContentColor.copy(alpha = 0.5f)
                    ),
                    enabled = !(isActive && isLocked) && !isConnecting
                ) {
                    Icon(
                        imageVector = btnIcon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = btnLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }
            }
        }

        // NOTIFICATION SUPPRESSION CARD
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "NOTIFICATION SUPPRESSION",
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val statusColor = if (hasNotificationAccess) OrbAmber else OrbOrange
                    val statusLabel = if (hasNotificationAccess) "ACCESS GRANTED & READY" else "SYSTEM ACCESS NOT GRANTED"

                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(statusColor, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = statusLabel,
                        color = statusColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (hasNotificationAccess) {
                        "Incoming notifications and heads-up alerts from your isolated apps are automatically silenced and dismissed while isolation is running. Notifications from unselected apps and Offline Orb are never touched."
                    } else {
                        "To suppress incoming notifications and alert banners from isolated apps during focus sessions, Android requires Notification Access. Network isolation remains 100% active even without this permission."
                    },
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = openNotificationAccessSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("notification_access_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasNotificationAccess) Color(0xFF1E1E24) else OrbAmber,
                        contentColor = if (hasNotificationAccess) TextPrimary else AmoledBlack
                    )
                ) {
                    Icon(
                        imageVector = if (hasNotificationAccess) Icons.Default.CheckCircle else Icons.Default.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (hasNotificationAccess) "Manage Notification Access" else "Enable Notification Access",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (!hasNotificationAccess) {
                        "Xiaomi / HyperOS note: If system displays 'Restricted setting', go to Settings > Apps > Offline Orb > tap 3 dots in upper right > select 'Allow restricted settings'."
                    } else {
                        "Xiaomi / HyperOS tip: For unbroken suppression during deep sleep, set App Info > Battery saver to 'No restrictions'."
                    },
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }

        // ARCHITECTURE SPECIFICATION CARD
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = OrbOrange,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Zero-Cloud Local Isolation",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Offline Orb operates entirely on-device without any remote servers or cloud relays. Using Android's official per-app VPN routing, only the packages selected by you are bound to the local TUN sink. Unselected apps (YouTube, browsers, system) bypass this completely and retain full internet access.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            }
        }

        // ONE VPN AT A TIME RULE CARD
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = OrbAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Android VPN Conflict Rule",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "The Android operating system permits only one active VPN service at a time. Offline Orb will never silently overwrite or terminate an existing corporate or security VPN. If another VPN is engaged, Offline Orb will pause cleanly.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            }
        }

        // PERFORMANCE & MOTION PREFERENCE
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.BatterySaver,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Battery Saver / Reduced Motion",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Dampens simulation clocks and turns off gyroscope parallax",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
                Switch(
                    checked = reducedMotion,
                    onCheckedChange = { repository.setReducedMotion(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = OrbRed,
                        uncheckedThumbColor = TextMuted,
                        uncheckedTrackColor = Color(0xFF222226),
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }
        }

        // ORB STYLE CARD
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "ORB STYLE",
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    com.example.data.OrbRenderStyle.values().forEach { style ->
                        val isSelected = currentRenderStyle == style
                        Surface(
                            onClick = { repository.setOrbRenderStyle(style) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) OrbAmber else Color(0xFF1E1E24),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = style.displayName,
                                    color = if (isSelected) Color(0xFF101010) else TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = currentRenderStyle.description,
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        // FLUID ORB PALETTE CARD
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = OrbAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "FLUID ORB PALETTE",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        )
                        Text(
                            text = "3D dotted fluid membrane color profile",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrbPaletteMode.values().forEach { mode ->
                        val isSelected = currentPaletteMode == mode
                        Surface(
                            onClick = { repository.setOrbPaletteMode(mode) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) OrbAmber else Color(0xFF1E1E24),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.displayName,
                                    color = if (isSelected) Color(0xFF101010) else TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = currentPaletteMode.description,
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                )
            }
        }

        // QUICK SETTINGS & ORB SUPPORT CARD
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Widgets,
                        contentDescription = null,
                        tint = OrbAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "QUICK SETTINGS & ORB SUPPORT",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        )
                        Text(
                            text = "Orb optical effects, parallax, and shade tile",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Toggle 1: Luminous Halo Glow
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.BlurOn,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Luminous Halo Glow",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Soft additive light bloom along fluid folds",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Switch(
                        checked = orbGlowEnabled,
                        onCheckedChange = { repository.setOrbGlowEnabled(it) },
                        modifier = Modifier.testTag("orb_glow_toggle"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = OrbAmber,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = Color(0xFF222226),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Toggle 2: Gyroscope 3D Tilt Parallax
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ScreenRotation,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Gyroscope 3D Tilt",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Subtle spatial parallax when tilting device",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Switch(
                        checked = orbGyroEnabled,
                        onCheckedChange = { repository.setOrbGyroEnabled(it) },
                        modifier = Modifier.testTag("orb_gyro_toggle"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = OrbAmber,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = Color(0xFF222226),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            try {
                                val sbm = context.getSystemService(StatusBarManager::class.java)
                                sbm?.requestAddTileService(
                                    ComponentName(context, OrbQuickSettingsTileService::class.java),
                                    context.getString(R.string.app_name),
                                    AndroidIcon.createWithResource(context, R.drawable.ic_orb_qs_tile),
                                    context.mainExecutor
                                ) { resultCode ->
                                    qsTileFeedback = when (resultCode) {
                                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                                            "Offline Orb tile added to Android Quick Settings."
                                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                                            "Offline Orb tile is already in Quick Settings."
                                        else ->
                                            "Quick Settings tile prompt dismissed. You can add it from the shade editor."
                                    }
                                }
                            } catch (e: Exception) {
                                qsTileFeedback = "Open the Quick Settings shade editor to add the Offline Orb tile."
                            }
                        } else {
                            qsTileFeedback = "Swipe down Quick Settings twice, tap Edit, and drag Offline Orb into your active tiles."
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("add_qs_tile_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF1E1E24),
                        contentColor = TextPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Widgets,
                        contentDescription = null,
                        tint = OrbAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Add Offline Orb to Quick Settings",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (qsTileFeedback != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = qsTileFeedback!!,
                        color = TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }
        }

        // DESKTOP HANDLER (LAN REMOTE) CARD
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSurfaceContainer
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = if (remoteControlEnabled) OrbAmber else TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "DESKTOP HANDLER (LAN REMOTE)",
                                color = TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )
                            Text(
                                text = "Control isolation from your Windows PC on the same Wi-Fi",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Switch(
                        checked = remoteControlEnabled,
                        onCheckedChange = { enabled ->
                            repository.setRemoteControlEnabled(enabled)
                            if (enabled) {
                                RemoteControlController.startServer(context)
                            } else {
                                RemoteControlController.stopServer(context)
                            }
                        },
                        modifier = Modifier.testTag("remote_control_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = OrbAmber,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = Color(0xFF222226),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                val (remoteStatusColor, remoteStatusLabel) = when (val st = remoteStatus) {
                    is RemoteServerStatus.Running -> {
                        val endpoint = if (!st.ipAddress.isNullOrBlank()) {
                            "${st.ipAddress}:${st.port}"
                        } else {
                            "Port ${st.port} (Wi-Fi LAN)"
                        }
                        OrbAmber to "LISTENING • $endpoint • mDNS _offlineorb._tcp."
                    }
                    is RemoteServerStatus.Starting -> OrbOrange to "STARTING LAN LISTENER..."
                    is RemoteServerStatus.Error -> Color(0xFFFF5252) to "ERROR: ${st.message}"
                    is RemoteServerStatus.Stopped -> TextMuted to if (remoteControlEnabled) {
                        "WAITING TO BIND PORT"
                    } else {
                        "LISTENER STOPPED (LOCAL ONLY)"
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF141418), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .background(remoteStatusColor, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = remoteStatusLabel,
                            color = remoteStatusColor,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (lastRemoteClient != null) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Last signed PC command from: $lastRemoteClient",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "PAIRING KEY (HMAC-SHA256)",
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF141418), RoundedCornerShape(10.dp))
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        tint = OrbAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (pairingSecretVisible) {
                            remotePairingSecret
                        } else {
                            "••••••••••••••••••••••••••••••••"
                        },
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { pairingSecretVisible = !pairingSecretVisible },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("toggle_pairing_key_visibility")
                    ) {
                        Icon(
                            imageVector = if (pairingSecretVisible) {
                                Icons.Default.VisibilityOff
                            } else {
                                Icons.Default.Visibility
                            },
                            contentDescription = if (pairingSecretVisible) "Hide pairing key" else "Reveal pairing key",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(remotePairingSecret))
                            pairingKeyFeedback = "Pairing key copied to clipboard."
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("copy_pairing_key_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy pairing key",
                            tint = OrbAmber,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            repository.regenerateRemotePairingSecret()
                            pairingKeyFeedback = "Generated new pairing key. Update your Windows handler."
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("rotate_pairing_key_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Rotate pairing key",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (pairingKeyFeedback != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = pairingKeyFeedback!!,
                        color = OrbAmber,
                        fontSize = 11.sp
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = if (remoteMasterKeyEnabled) OrbAmber else TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Desktop Master Key (Unlock Rigid Mode)",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Allow your paired PC to end an active Rigid Mode lock remotely",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Switch(
                        checked = remoteMasterKeyEnabled,
                        onCheckedChange = { repository.setRemoteMasterKeyEnabled(it) },
                        modifier = Modifier.testTag("remote_master_key_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = OrbAmber,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = Color(0xFF222226),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Only accepts signed LAN commands from private Wi-Fi subnets. One-time VPN system consent must still be granted on the phone first.",
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }

        // DIAGNOSTIC RECHECK ACTION
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Button(
                onClick = recheckDiagnostics,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("recheck_diagnostics_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1E1E24),
                    contentColor = TextPrimary
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Recheck System Permissions & Tunnel")
            }

            if (diagnosticFeedback != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF141418), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = OrbAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = diagnosticFeedback!!,
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)

