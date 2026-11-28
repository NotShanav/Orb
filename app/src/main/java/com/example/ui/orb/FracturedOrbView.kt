package com.example.ui.orb

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.opengl.GLSurfaceView
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.sensor.TiltState

/**
 * Jetpack Compose host for the two-pass OpenGL ES 3.0 Fractured Orb.
 *
 * - Renders via GLSurfaceView (GLES 3.0) at [resolutionScale] (~0.5x) upscaled in Pass 2.
 * - Animates uActive cleanly over ~0.8s ease-in-out when [isActive] toggles.
 * - Caps frame submission at ~30 fps via RENDERMODE_WHEN_DIRTY for battery efficiency.
 * - Automatically pauses on Lifecycle ON_PAUSE/ON_STOP, screen-off broadcasts, or ![isVisible].
 * - Falls back seamlessly to [UnifiedReactorCanvas] (ProceduralOrbCanvas.kt) if GLES 3.0 or shaders fail.
 */
@Composable
fun FracturedOrbView(
    isActive: Boolean,
    modifier: Modifier = Modifier,
    tiltX: Float = 0f,
    tiltY: Float = 0f,
    tintColor: Color = Color(1.0f, 0.25f, 0.1f),
    isVisible: Boolean = true,
    reducedMotion: Boolean = false,
    resolutionScale: Float = FracturedOrbRenderer.DEFAULT_RESOLUTION_SCALE,
    maxBlurSize: Float = FracturedOrbRenderer.DEFAULT_MAX_BLUR_SIZE,
    marchSteps: Int = FracturedOrbRenderer.DEFAULT_MARCH_STEPS
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val gles3Available = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        (am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000
    }

    val tooSlowBefore = remember(context) {
        context.getSharedPreferences(FracturedOrbRenderer.PREFS, Context.MODE_PRIVATE)
            .getBoolean(FracturedOrbRenderer.KEY_TOO_SLOW, false)
    }
    var shaderFallbackActive by remember { mutableStateOf(!gles3Available || tooSlowBefore) }
    var isLifecycleResumed by remember { mutableStateOf(true) }
    var isScreenInteractive by remember {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        mutableStateOf(pm?.isInteractive ?: true)
    }

    val animatedActive by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "fracturedOrbActive"
    )

    if (shaderFallbackActive) {
        UnifiedReactorCanvas(
            activationProgress = animatedActive,
            tiltState = TiltState(tiltX = tiltX, tiltY = tiltY),
            reducedMotion = reducedMotion,
            modifier = modifier.fillMaxSize()
        )
        return
    }

    val renderer = remember(context) {
        FracturedOrbRenderer(
            context = context.applicationContext,
            resolutionScale = resolutionScale,
            maxBlurSize = maxBlurSize,
            marchSteps = marchSteps,
            onFallbackRequired = {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    shaderFallbackActive = true
                }
            }
        )
    }

    // Keep renderer uniforms synced without recreating the GL surface
    renderer.targetActive = animatedActive
    renderer.targetTiltX = tiltX
    renderer.targetTiltY = tiltY
    renderer.tintR = tintColor.red
    renderer.tintG = tintColor.green
    renderer.tintB = tintColor.blue
    renderer.resolutionScale = resolutionScale.coerceAtLeast(FracturedOrbRenderer.MIN_RESOLUTION_SCALE)
    renderer.maxBlurSize = maxBlurSize
    renderer.marchSteps = marchSteps
    renderer.reducedMotion = reducedMotion

    var glSurfaceView by remember { mutableStateOf<GLSurfaceView?>(null) }

    // Track screen ON/OFF broadcasts so GPU work stops immediately when locked
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> isScreenInteractive = false
                    Intent.ACTION_SCREEN_ON -> isScreenInteractive = true
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
        }
    }

    val shouldRender = isVisible && isLifecycleResumed && isScreenInteractive && !shaderFallbackActive

    // Sync GLSurfaceView lifecycle cleanly on ON_RESUME / ON_PAUSE / visibility changes
    DisposableEffect(lifecycleOwner, glSurfaceView, isVisible, isScreenInteractive) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isLifecycleResumed = true
                    if (isVisible && isScreenInteractive) {
                        renderer.onResumeClock()
                        glSurfaceView?.onResume()
                    }
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isLifecycleResumed = false
                    renderer.onPauseClock()
                    glSurfaceView?.onPause()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        val view = glSurfaceView
        if (view != null) {
            if (isVisible && isLifecycleResumed && isScreenInteractive) {
                renderer.onResumeClock()
                view.onResume()
            } else {
                renderer.onPauseClock()
                view.onPause()
            }
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            renderer.onPauseClock()
            glSurfaceView?.onPause()
        }
    }

    // Battery-friendly 30 fps frame driver (or ~15 fps under Reduced Motion) using RENDERMODE_WHEN_DIRTY
    LaunchedEffect(shouldRender, reducedMotion, glSurfaceView) {
        val view = glSurfaceView ?: return@LaunchedEffect
        if (!shouldRender) return@LaunchedEffect

        val minFrameIntervalNs = if (reducedMotion) FracturedOrbRenderer.FRAME_INTERVAL_REDUCED_NS else FracturedOrbRenderer.FRAME_INTERVAL_NS
        var lastRequestNs = 0L
        view.requestRender()
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastRequestNs == 0L || (frameNanos - lastRequestNs) >= minFrameIntervalNs) {
                    lastRequestNs = frameNanos
                    view.requestRender()
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    preserveEGLContextOnPause = true
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    glSurfaceView = this
                }
            },
            onRelease = { view ->
                renderer.onPauseClock()
                view.onPause()
                if (glSurfaceView === view) {
                    glSurfaceView = null
                }
            }
        )
    }
}
