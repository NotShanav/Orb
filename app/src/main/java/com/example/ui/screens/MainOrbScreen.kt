package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.AppSettingsRepository
import com.example.data.OrbPaletteMode
import com.example.sensor.DeviceTiltSensor
import com.example.data.OrbRenderStyle
import com.example.ui.orb.FracturedOrbView
import com.example.ui.orb.RingOrbView
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.PowerRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.vpn.OrbVpnController
import com.example.vpn.VpnStatus
import kotlinx.coroutines.launch

@Composable
fun MainOrbScreen(
    vpnStatus: VpnStatus,
    blockedPackages: Set<String>,
    reducedMotion: Boolean,
    onNavigateToApps: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onRequestVpnActivation: () -> Unit,
    isVisible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember { AppSettingsRepository.getInstance(context) }
    val orbGyroEnabled by repository.orbGyroEnabledFlow.collectAsState()
    val orbRenderStyle by repository.orbRenderStyleFlow.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Tilt sensor for subtle gyroscope parallax
    val tiltSensor = remember { DeviceTiltSensor(context) }
    val tiltState by tiltSensor.tiltFlow.collectAsState()

    var isActivityResumed by remember { mutableStateOf(true) }
    val shouldUseGyro = isActivityResumed && !reducedMotion && orbGyroEnabled

    // Lifecycle observer to stop sensors & animation loop when backgrounded
    DisposableEffect(lifecycleOwner, shouldUseGyro) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isActivityResumed = true
                    if (!reducedMotion && orbGyroEnabled) {
                        tiltSensor.startListening()
                    }
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isActivityResumed = false
                    tiltSensor.stopListening()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            tiltSensor.stopListening()
        }
    }

    // Toggle sensor listening based on active screen visibility, gyro setting, and reduced-motion setting
    LaunchedEffect(shouldUseGyro) {
        if (shouldUseGyro) {
            tiltSensor.startListening()
        } else {
            tiltSensor.stopListening()
        }
    }

    // Unified animation progress:
    // 0.0f = Dormant Red Power Symbol
    // 1.0f = Full Active JARVIS Holographic Golden Reactor
    val activationAnim = remember { Animatable(if (vpnStatus is VpnStatus.Active) 1f else 0f) }

    // Synchronize animation with verified VPN service state
    LaunchedEffect(vpnStatus) {
        when (vpnStatus) {
            is VpnStatus.Connecting -> {
                // Ignite core and spin up inner mechanical rings up to 85%
                activationAnim.animateTo(
                    targetValue = 0.85f,
                    animationSpec = tween(durationMillis = 500, easing = LinearOutSlowInEasing)
                )
            }
            is VpnStatus.Active -> {
                // Verified active traffic sink: lock outer caliper structures into full 100% reactor
                activationAnim.animateTo(
                    targetValue = 1.0f,
                    animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing)
                )
            }
            is VpnStatus.Disconnecting -> {
                // Contracting outer rings, fading filaments
                activationAnim.animateTo(
                    targetValue = 0.25f,
                    animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing)
                )
            }
            is VpnStatus.Disconnected, is VpnStatus.Error -> {
                // Reconstruct calm red power symbol
                activationAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    val handleReactorTap: () -> Unit = {
        when {
            vpnStatus is VpnStatus.Active -> {
                // If Rigid Mode is active and locked, ignore tap
                // Main orb remains visually clean (no lock badge, no countdown overlay, no popup)
                if (!OrbVpnController.isRigidLocked(context)) {
                    // Tap to restore: initiate clean shutdown
                    OrbVpnController.stopVpn(context)
                }
            }
            vpnStatus is VpnStatus.Disconnected || vpnStatus is VpnStatus.Error -> {
                if (blockedPackages.isEmpty()) {
                    onNavigateToApps()
                } else {
                    onRequestVpnActivation()
                }
            }
            else -> {
                // Transitioning, ignore rapid duplicate taps
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
    ) {
        // LAYER 1: CENTER VISUAL CORE
        // Positioned with top padding so it does not interfere with the top bar touch region
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 76.dp, bottom = 24.dp, start = 16.dp, end = 16.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = handleReactorTap
                )
                .testTag("power_toggle_button"),
            contentAlignment = Alignment.Center
        ) {
            val isOrbActive = vpnStatus is VpnStatus.Active
            when (orbRenderStyle) {
                OrbRenderStyle.FRACTURED -> FracturedOrbView(
                    isActive = isOrbActive,
                    tiltX = if (shouldUseGyro) tiltState.tiltX else 0f,
                    tiltY = if (shouldUseGyro) tiltState.tiltY else 0f,
                    isVisible = isVisible && isActivityResumed,
                    reducedMotion = reducedMotion,
                    modifier = Modifier.fillMaxSize()
                )
                OrbRenderStyle.RING -> RingOrbView(
                    isActive = isOrbActive,
                    tiltX = if (shouldUseGyro) tiltState.tiltX else 0f,
                    tiltY = if (shouldUseGyro) tiltState.tiltY else 0f,
                    isVisible = isVisible && isActivityResumed,
                    reducedMotion = reducedMotion,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // LAYER 2: TOP CONTROLS (Z-Index above canvas to ensure unhindered touch dispatch)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .zIndex(10f),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onNavigateToApps,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .testTag("apps_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Apps,
                    contentDescription = stringResource(R.string.cd_app_selection),
                    tint = TextSecondary,
                    modifier = Modifier.size(24.dp)
                )
            }

            IconButton(
                onClick = onNavigateToSettings,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .testTag("settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.cd_settings),
                    tint = TextSecondary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // LAYER 3: TRANSIENT ERROR BANNER (Honest, non-blocking notification of any VPN error/revocation)
        if (vpnStatus is VpnStatus.Error) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(20.dp)
                    .zIndex(15f),
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF1E0A0A),
                tonalElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = PowerRed,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.size(12.dp))
                    Text(
                        text = vpnStatus.message,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    IconButton(
                        onClick = { OrbVpnController.setStatus(VpnStatus.Disconnected) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
