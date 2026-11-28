package com.example.ui.orb

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

private data class DormantMote(
    val initialAngle: Float,
    val distanceRatio: Float,
    val speed: Float,
    val radius: Float,
    val alpha: Float
)

@Composable
fun PowerSymbolCanvas(
    canvasSize: Dp = 260.dp,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "power_symbol_dormant")

    // Breathing pulse for the glowing red power ring
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    // Orbital rotation for dormant motes
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(18000, easing = LinearEasing)
        ),
        label = "mote_rotation"
    )

    val motes = remember {
        List(14) { index ->
            DormantMote(
                initialAngle = (index * 360f / 14f) + (index * 13f % 27f),
                distanceRatio = 0.58f + (index % 4) * 0.12f,
                speed = if (index % 2 == 0) 1.0f else -0.7f,
                radius = 1.5f + (index % 3) * 0.8f,
                alpha = 0.35f + (index % 5) * 0.12f
            )
        }
    }

    Box(
        modifier = modifier.size(canvasSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(canvasSize)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.28f

            // 1. Faint outer dormant circle
            drawCircle(
                color = Color(0xFF330808),
                radius = baseRadius * 1.45f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            // 2. Slow dormant motes floating around the machine
            val rotRad = Math.toRadians(rotation.toDouble()).toFloat()
            for (mote in motes) {
                val currentAngle = Math.toRadians((mote.initialAngle + rotation * mote.speed).toDouble()).toFloat()
                val dist = baseRadius * mote.distanceRatio
                val moteX = center.x + dist * cos(currentAngle)
                val moteY = center.y + dist * sin(currentAngle)

                // Soft glow around particle
                drawCircle(
                    color = Color(0xFFFF2A2A).copy(alpha = mote.alpha * 0.25f * pulse),
                    radius = mote.radius * 2.5f,
                    center = Offset(moteX, moteY)
                )
                // Particle node
                drawCircle(
                    color = Color(0xFFFF5E00).copy(alpha = mote.alpha * pulse),
                    radius = mote.radius,
                    center = Offset(moteX, moteY)
                )
            }

            // 3. Ambient soft red halo behind the power symbol
            val haloRadius = baseRadius * 1.2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFF2A2A).copy(alpha = 0.18f * pulse),
                        Color(0xFFB8001F).copy(alpha = 0.08f * pulse),
                        Color.Transparent
                    ),
                    center = center,
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = center
            )

            // 4. Power Symbol: Outer Arc (IEC 5009 standard: ~300 degree arc with top opening)
            val strokeWidth = 5.dp.toPx()
            val glowStrokeWidth = 11.dp.toPx()
            val startAngle = 120f
            val sweepAngle = 300f
            val arcRect = Size(baseRadius * 2f, baseRadius * 2f)
            val arcTopLeft = Offset(center.x - baseRadius, center.y - baseRadius)

            // Glow layer for arc
            drawArc(
                color = Color(0xFFFF2A2A).copy(alpha = 0.35f * pulse),
                startAngle = startAngle,
                sweepAngle = sweepAngle,
                useCenter = false,
                topLeft = Offset(center.x - baseRadius, center.y - baseRadius),
                size = arcRect,
                style = Stroke(width = glowStrokeWidth, cap = StrokeCap.Round)
            )

            // Crisp inner arc
            drawArc(
                color = Color(0xFFFF3333).copy(alpha = pulse),
                startAngle = startAngle,
                sweepAngle = sweepAngle,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcRect,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )

            // 5. Power Symbol: Center vertical stroke
            val lineTopY = center.y - baseRadius * 1.05f
            val lineBottomY = center.y + baseRadius * 0.1f

            // Glow layer for line
            drawLine(
                color = Color(0xFFFF2A2A).copy(alpha = 0.35f * pulse),
                start = Offset(center.x, lineTopY),
                end = Offset(center.x, lineBottomY),
                strokeWidth = glowStrokeWidth,
                cap = StrokeCap.Round
            )

            // Crisp inner line
            drawLine(
                color = Color(0xFFFF4D4D).copy(alpha = pulse),
                start = Offset(center.x, lineTopY),
                end = Offset(center.x, lineBottomY),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )

            // Central core spark
            drawCircle(
                color = Color(0xFFFFF0E6).copy(alpha = 0.6f * pulse),
                radius = 2.5.dp.toPx(),
                center = Offset(center.x, center.y - baseRadius * 0.45f)
            )
        }
    }
}
