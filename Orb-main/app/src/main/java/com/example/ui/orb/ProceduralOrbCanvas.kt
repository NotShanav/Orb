package com.example.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.example.data.AppSettingsRepository
import com.example.sensor.TiltState
import com.example.ui.orb.thinking.OrbDot
import com.example.ui.orb.thinking.OrbFrame
import com.example.ui.orb.thinking.OrbLine
import com.example.ui.orb.thinking.OrbMode
import com.example.ui.orb.thinking.ThinkingOrbGenerators
import kotlin.math.sin

/**
 * Unified 3D dotted thought-orb renderer based directly on Jakub Antalik's thinking-orbs.
 *
 * Visual States:
 * - Dormant (activationProgress == 0f): High-tech IEC power symbol formed from luminous red dots
 *   surrounded by a 3D breathing Fibonacci ghost sphere.
 * - Active (activationProgress == 1f): 3D dotted thought-orb (Wave, Braid, Orbits, Ribbon, Web, Globe, or Ring)
 *   with depth shading and z-sorting.
 * - Transition (0f < activationProgress < 1f): Smooth Hermite blending between dormant and active states.
 */
@Composable
fun UnifiedReactorCanvas(
    activationProgress: Float, // 0.0f = Dormant Red Power Symbol, 1.0f = Active Thinking Orb
    tiltState: TiltState = TiltState(),
    reducedMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember { AppSettingsRepository.getInstance(context) }
    val currentOrbMode by repository.orbModeFlow.collectAsState()

    // Monotonic real-time animation clock in seconds (double precision prevents drift)
    var elapsedSeconds by remember { mutableDoubleStateOf(0.0) }

    LaunchedEffect(reducedMotion) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameTimeNanos ->
                if (lastNanos != 0L) {
                    val dt = (frameTimeNanos - lastNanos) / 1_000_000_000.0
                    val safeDt = dt.coerceIn(0.0, 0.1)
                    val speed = if (reducedMotion) 0.5 else 1.0
                    elapsedSeconds += safeDt * speed
                }
                lastNanos = frameTimeNanos
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val contentWidth = maxWidth
        val contentHeight = maxHeight
        val minDim = min(contentWidth, contentHeight)
        // 55.2% of minDim maintains the calibrated centered composition
        val targetDiameter = minDim * 0.552f

        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasW = size.width
            val canvasH = size.height
            val orbSizePx = targetDiameter.toPx()
            val offsetX = (canvasW - orbSizePx) / 2f
            val offsetY = (canvasH - orbSizePx) / 2f
            val t = elapsedSeconds.toFloat()

            val p = activationProgress.coerceIn(0f, 1f)
            // Hermite C1 smoothstep interpolation: 3p^2 - 2p^3
            val morph = p * p * (3f - 2f * p)

            // Tilt parallax (suppressed if reduced motion is active)
            val tiltX = if (reducedMotion) 0f else tiltState.tiltX
            val tiltY = if (reducedMotion) 0f else tiltState.tiltY

            // Dormant breathing pulse for power symbol (smooth sine oscillation between 0f and 1f)
            val dormantPulse = 0.5f + 0.5f * sin(t * 2.5f)

            // 1. DORMANT FRAME (Power symbol)
            val dormantAlpha = (1f - morph * 1.4f).coerceIn(0f, 1f)
            if (dormantAlpha > 0.01f) {
                val dormantFrame = ThinkingOrbGenerators.framePowerSymbol(
                    size = orbSizePx,
                    t = t,
                    pulseProgress = dormantPulse,
                    tiltX = tiltX,
                    tiltY = tiltY
                )
                renderOrbFrame(
                    frame = dormantFrame,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    globalAlpha = dormantAlpha,
                    isDormant = true
                )
            }

            // 2. ACTIVE FRAME (Thinking Orb mode)
            val activeAlpha = (morph * 1.4f - 0.2f).coerceIn(0f, 1f)
            if (activeAlpha > 0.01f) {
                val activeFrame = ThinkingOrbGenerators.buildActiveFrame(
                    mode = currentOrbMode,
                    size = orbSizePx,
                    t = t,
                    yawOffset = tiltX * 0.15f,
                    tiltOffset = tiltY * 0.15f
                )
                renderOrbFrame(
                    frame = activeFrame,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    globalAlpha = activeAlpha,
                    isDormant = false
                )
            }
        }
    }
}

/**
 * Draws an OrbFrame onto the Canvas DrawScope with depth-aware coloring.
 * Implements thinking-orbs ink-weight depth shading on AMOLED black substrate.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.renderOrbFrame(
    frame: OrbFrame,
    offsetX: Float,
    offsetY: Float,
    globalAlpha: Float,
    isDormant: Boolean
) {
    // 1. Draw connecting lines (for WEB mode)
    for (line in frame.lines) {
        val lineAlpha = (line.a * globalAlpha).coerceIn(0f, 1f)
        if (lineAlpha < 0.02f) continue

        val ink = (1f - line.white.coerceIn(0f, 1f))
        val lineColor = line.customColor ?: Color(
            red = 1f,
            green = 0.72f * ink + 0.18f,
            blue = 0.15f * ink,
            alpha = lineAlpha
        )

        drawLine(
            color = lineColor.copy(alpha = lineAlpha),
            start = Offset(line.x1 + offsetX, line.y1 + offsetY),
            end = Offset(line.x2 + offsetX, line.y2 + offsetY),
            strokeWidth = line.w
        )
    }

    // 2. Draw dots (z-sorted far to near)
    for (dot in frame.dots) {
        val dotAlpha = (dot.a * globalAlpha).coerceIn(0f, 1f)
        if (dotAlpha < 0.02f) continue

        // On dark substrate (AMOLED Black), inverted ink (1 - white) represents brightness:
        // High ink = near, luminous, energetic
        // Low ink = far, deep, ambient
        val ink = (1f - dot.white.coerceIn(0f, 1f))

        val dotColor = if (isDormant) {
            dot.customColor ?: Color(0xFFFF2233)
        } else {
            dot.customColor ?: run {
                // High-tech thinking-orb warm holographic palette
                when {
                    ink > 0.72f -> {
                        // Brilliant white-gold highlight
                        val f = (ink - 0.72f) / 0.28f
                        Color(
                            red = 1f,
                            green = 0.88f + 0.12f * f,
                            blue = 0.50f + 0.50f * f
                        )
                    }
                    ink > 0.38f -> {
                        // Radiant warm gold / amber
                        val f = (ink - 0.38f) / 0.34f
                        Color(
                            red = 1f,
                            green = 0.62f + 0.26f * f,
                            blue = 0.12f + 0.38f * f
                        )
                    }
                    else -> {
                        // Deep crimson / amber foundation
                        val f = (ink / 0.38f).coerceIn(0f, 1f)
                        Color(
                            red = 0.88f + 0.12f * f,
                            green = 0.22f + 0.40f * f,
                            blue = 0.06f + 0.06f * f
                        )
                    }
                }
            }
        }

        drawCircle(
            color = dotColor.copy(alpha = dotAlpha),
            radius = dot.r,
            center = Offset(dot.x + offsetX, dot.y + offsetY)
        )
    }
}
