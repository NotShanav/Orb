package com.example.ui.orb

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import com.example.data.AppSettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------
// Palettes: ordered from recessed center valleys (0f) to grazing crests (1f)
// ---------------------------------------------------------------------------

/** Default cool palette: deep cobalt -> electric blue -> periwinkle -> orchid lavender -> luminous sky cyan */
val CoolPalette: List<Color> = listOf(
    Color(0xFF192B86), // deep sapphire belly
    Color(0xFF2D5CFF), // royal cobalt
    Color(0xFF568CFF), // electric periwinkle
    Color(0xFFA678FF), // orchid lavender (lower/side folds)
    Color(0xFF70BAFF), // radiant azure
    Color(0xFF9BE0FF)  // luminous ice cyan (grazing crests)
)

/** Alternative warm palette: deep midnight indigo -> violet -> magenta -> coral -> molten orange -> sunlit gold */
val WarmPalette: List<Color> = listOf(
    Color(0xFF1E1068), // deep midnight indigo belly
    Color(0xFF4B1E8C), // royal violet
    Color(0xFFA82C8A), // rich magenta crease
    Color(0xFFE84868), // vibrant rose-coral
    Color(0xFFFF8418), // molten tangerine orange
    Color(0xFFFFC54A)  // sunlit amber gold (grazing crests)
)

// ---------------------------------------------------------------------------
// Grid & rendering constants (12,012 dots on a smooth, coherent latitude-longitude mesh)
// ---------------------------------------------------------------------------

private const val ROWS = 78
private const val COLS = 156
private const val RINGS = ROWS - 1 // skip exact 0 and PI pole singularities
private const val TOTAL_DOTS = RINGS * COLS // 12,012 dots
private const val Z_SLICES = 6 // back-to-front depth slabs for unambiguous 3D occlusion
private const val COLOR_BUCKETS = 10
private const val CORE_LEVELS = 4
private const val HALO_BUCKETS = 6
private const val BACK_BUCKETS = 6
private const val CAMERA_DISTANCE = 4.6f
private const val TWO_PI = 6.2831855f

// Key light direction (upper-left-front) for crisp 3D sculptural shading
private const val LX = -0.40f
private const val LY = 0.50f
private const val LZ = 0.768f

// ---------------------------------------------------------------------------
// 3D Domain-Warped Fluid Deformation Function
// ---------------------------------------------------------------------------

/**
 * Evaluates a smooth, non-self-intersecting domain-warped 3D harmonic displacement field.
 * Produces liquid undulating swells, continuous folds, and silky perimeter curves.
 */
fun fluid(x: Float, y: Float, z: Float, t: Float): Float {
    val wx = x + 0.22f * sin(1.15f * y - 0.95f * z + t * 0.24f)
    val wy = y + 0.22f * sin(0.95f * z - 1.20f * x - t * 0.21f)
    val wz = z + 0.22f * sin(1.20f * x - 1.05f * y + t * 0.26f)

    val w1 = sin(1.65f * wx + 1.05f * wy + 0.80f * wz + t * 0.34f) * 0.21f
    val w2 = cos(1.15f * wx - 1.80f * wy + 1.25f * wz - t * 0.29f) * 0.18f
    val w3 = sin(2.40f * wx + 1.30f * wy - 1.90f * wz + t * 0.44f) * 0.11f
    val w4 = sin(3.35f * wx - 2.15f * wy + 1.65f * wz - t * 0.56f) * 0.055f

    return w1 + w2 + w3 + w4
}

/**
 * Evaluates fluid(x, y, z, t) together with its exact analytical 3D gradient
 * using the chain rule through the smooth domain warp.
 */
private inline fun evalFluidAndGradient(
    x: Float,
    y: Float,
    z: Float,
    t: Float,
    out: FloatArray
) {
    val a1 = 1.15f * y - 0.95f * z + t * 0.24f
    val a2 = 0.95f * z - 1.20f * x - t * 0.21f
    val a3 = 1.20f * x - 1.05f * y + t * 0.26f

    val wx = x + 0.22f * sin(a1)
    val wy = y + 0.22f * sin(a2)
    val wz = z + 0.22f * sin(a3)

    val c1w = 0.22f * cos(a1)
    val c2w = 0.22f * cos(a2)
    val c3w = 0.22f * cos(a3)

    val dwxDy = 1.15f * c1w
    val dwxDz = -0.95f * c1w
    val dwyDx = -1.20f * c2w
    val dwyDz = 0.95f * c2w
    val dwzDx = 1.20f * c3w
    val dwzDy = -1.05f * c3w

    val p1 = 1.65f * wx + 1.05f * wy + 0.80f * wz + t * 0.34f
    val p2 = 1.15f * wx - 1.80f * wy + 1.25f * wz - t * 0.29f
    val p3 = 2.40f * wx + 1.30f * wy - 1.90f * wz + t * 0.44f
    val p4 = 3.35f * wx - 2.15f * wy + 1.65f * wz - t * 0.56f

    val f = sin(p1) * 0.21f +
        cos(p2) * 0.18f +
        sin(p3) * 0.11f +
        sin(p4) * 0.055f

    val dp1 = 0.21f * cos(p1)
    val dp2 = -0.18f * sin(p2)
    val dp3 = 0.11f * cos(p3)
    val dp4 = 0.055f * cos(p4)

    val dfWx = 1.65f * dp1 + 1.15f * dp2 + 2.40f * dp3 + 3.35f * dp4
    val dfWy = 1.05f * dp1 - 1.80f * dp2 + 1.30f * dp3 - 2.15f * dp4
    val dfWz = 0.80f * dp1 + 1.25f * dp2 - 1.90f * dp3 + 1.65f * dp4

    out[0] = f
    out[1] = dfWx + dfWy * dwyDx + dfWz * dwzDx
    out[2] = dfWx * dwxDy + dfWy + dfWz * dwzDy
    out[3] = dfWx * dwxDz + dfWy * dwyDz + dfWz
}

// ---------------------------------------------------------------------------
// Public Composable: FluidDotOrb
// ---------------------------------------------------------------------------

@Composable
fun FluidDotOrb(
    modifier: Modifier = Modifier,
    palette: List<Color> = CoolPalette,
    active: Boolean = false,
    tiltX: Float = 0f,
    tiltY: Float = 0f
) {
    val context = LocalContext.current
    val fallbackGlowFlow = remember { MutableStateFlow(true) }
    val glowFlow = remember(context) {
        try {
            AppSettingsRepository.getInstance(context).orbGlowEnabledFlow
        } catch (_: Throwable) {
            fallbackGlowFlow
        }
    }
    val glowEnabled by glowFlow.collectAsState()

    // Precompute unit-sphere grid once (12,012 dots) plus pole convergence softening
    val sphereData = remember {
        val dirs = FloatArray(TOTAL_DOTS * 3)
        val poleWeight = FloatArray(TOTAL_DOTS)
        var dIdx = 0
        var pIdx = 0
        for (i in 1 until ROWS) {
            val theta = PI.toFloat() * i / ROWS
            val st = sin(theta)
            val ct = cos(theta)
            val pw = (st * 2.8f).coerceIn(0.20f, 1.0f)
            for (j in 0 until COLS) {
                val phi = TWO_PI * j / COLS
                dirs[dIdx++] = st * cos(phi)
                dirs[dIdx++] = ct
                dirs[dIdx++] = st * sin(phi)
                poleWeight[pIdx++] = pw
            }
        }
        SphereGridData(dirs, poleWeight)
    }

    // Pre-allocated bucket buffers for zero-list-allocation frame rendering
    val buckets = remember { OrbRenderBuckets() }
    val gradScratch = remember { FloatArray(4) }

    // Smooth palette crossfade when switching between CoolPalette and WarmPalette
    val prevCoreColors = remember { Array(COLOR_BUCKETS) { Color.Black } }
    val targetCoreColors = remember { Array(COLOR_BUCKETS) { Color.Black } }
    val activeCoreColors = remember { Array(COLOR_BUCKETS) { Color.Black } }

    val prevHaloColors = remember { Array(HALO_BUCKETS) { Color.Black } }
    val targetHaloColors = remember { Array(HALO_BUCKETS) { Color.Black } }
    val activeHaloColors = remember { Array(HALO_BUCKETS) { Color.Black } }

    val prevBackColors = remember { Array(BACK_BUCKETS) { Color.Black } }
    val targetBackColors = remember { Array(BACK_BUCKETS) { Color.Black } }
    val activeBackColors = remember { Array(BACK_BUCKETS) { Color.Black } }

    val paletteInitialized = remember { booleanArrayOf(false) }
    val colorMixAnim = remember { Animatable(1f) }

    LaunchedEffect(palette) {
        val stops = if (palette.size >= 2) palette else CoolPalette
        if (!paletteInitialized[0]) {
            fillPaletteBuckets(stops, targetCoreColors)
            fillPaletteBuckets(stops, prevCoreColors)
            fillPaletteBuckets(stops, activeCoreColors)
            fillPaletteBuckets(stops, targetHaloColors)
            fillPaletteBuckets(stops, prevHaloColors)
            fillPaletteBuckets(stops, activeHaloColors)
            fillPaletteBuckets(stops, targetBackColors)
            fillPaletteBuckets(stops, prevBackColors)
            fillPaletteBuckets(stops, activeBackColors)
            paletteInitialized[0] = true
        } else {
            val currentMix = colorMixAnim.value
            for (i in 0 until COLOR_BUCKETS) {
                prevCoreColors[i] = lerp(prevCoreColors[i], targetCoreColors[i], currentMix)
            }
            for (i in 0 until HALO_BUCKETS) {
                prevHaloColors[i] = lerp(prevHaloColors[i], targetHaloColors[i], currentMix)
            }
            for (i in 0 until BACK_BUCKETS) {
                prevBackColors[i] = lerp(prevBackColors[i], targetBackColors[i], currentMix)
            }
            fillPaletteBuckets(stops, targetCoreColors)
            fillPaletteBuckets(stops, targetHaloColors)
            fillPaletteBuckets(stops, targetBackColors)
            colorMixAnim.snapTo(0f)
            colorMixAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing)
            )
        }
    }

    val activity by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "orbActivity"
    )

    val tiltXTarget = rememberUpdatedState(tiltX)
    val tiltYTarget = rememberUpdatedState(tiltY)

    val time = remember { mutableFloatStateOf(0f) }
    val smoothTiltX = remember { mutableFloatStateOf(0f) }
    val smoothTiltY = remember { mutableFloatStateOf(0f) }

    // Continuous vsync clock (integrated speed avoids phase jumps when toggling active)
    LaunchedEffect(Unit) {
        var last = 0L
        var t = 0.0
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    t += dt * (1f + 0.85f * activity)
                    time.floatValue = t.toFloat()
                    val k = 1f - exp(-dt * 5.5f)
                    smoothTiltX.floatValue += (tiltXTarget.value - smoothTiltX.floatValue) * k
                    smoothTiltY.floatValue += (tiltYTarget.value - smoothTiltY.floatValue) * k
                }
                last = now
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val t = time.floatValue
        val act = activity
        val tx = smoothTiltX.floatValue
        val ty = smoothTiltY.floatValue
        val mix = colorMixAnim.value

        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Update interpolated color tables in place
        for (i in 0 until COLOR_BUCKETS) {
            activeCoreColors[i] = lerp(prevCoreColors[i], targetCoreColors[i], mix)
        }
        for (i in 0 until HALO_BUCKETS) {
            activeHaloColors[i] = lerp(prevHaloColors[i], targetHaloColors[i], mix)
        }
        for (i in 0 until BACK_BUCKETS) {
            activeBackColors[i] = lerp(prevBackColors[i], targetBackColors[i], mix)
        }

        val minDim = min(w, h)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val baseScale = minDim * 0.335f
        val amp = 0.38f + 0.12f * act
        val breath = 1f + 0.025f * sin(t * 0.80f)

        // Weightless multi-axis Lissajous liquid drift + gyro tilt
        val yaw = t * 0.055f + 0.24f * sin(t * 0.14f) + ty * 0.42f
        val pitch = 0.36f + 0.16f * cos(t * 0.11f) + tx * 0.42f
        val roll = 0.14f * sin(t * 0.085f)

        val cyw = cos(yaw); val syw = sin(yaw)
        val cpt = cos(pitch); val spt = sin(pitch)
        val crl = cos(roll); val srl = sin(roll)

        buckets.clear()

        val dirs = sphereData.dirs
        val poleWeight = sphereData.poleWeight
        var dIdx = 0

        for (i in 0 until TOTAL_DOTS) {
            val px = dirs[dIdx++]
            val py = dirs[dIdx++]
            val pz = dirs[dIdx++]

            evalFluidAndGradient(px, py, pz, t, gradScratch)
            val disp = gradScratch[0]
            val gx = gradScratch[1]
            val gy = gradScratch[2]
            val gz = gradScratch[3]

            // Coherent non-self-intersecting radial membrane extrusion
            val rho = (breath + disp * amp).coerceIn(0.68f, 1.36f)
            val ox = px * rho
            val oy = py * rho
            val oz = pz * rho

            // Tangential gradient on the unit sphere for exact surface normal
            val gDotP = gx * px + gy * py + gz * pz
            val txGrad = gx - gDotP * px
            val tyGrad = gy - gDotP * py
            val tzGrad = gz - gDotP * pz

            // True analytical surface normal: n = normalize(p - grad_tan(rho) / rho)
            // Bounded kNormal ensures normals curve cleanly along folds without flipping inside-out
            val kNormal = amp * 0.95f / rho
            var nx = px - txGrad * kNormal
            var ny = py - tyGrad * kNormal
            var nz = pz - tzGrad * kNormal
            val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz + 1e-8f)
            nx *= invLen; ny *= invLen; nz *= invLen

            // Rotate position: Yaw (Y) -> Pitch (X) -> subtle Roll (Z)
            val x1 = ox * cyw + oz * syw
            val z1 = -ox * syw + oz * cyw
            val y2 = oy * cpt - z1 * spt
            val z2 = oy * spt + z1 * cpt
            val rx = x1 * crl - y2 * srl
            val ry = x1 * srl + y2 * crl

            // Rotate normal through same matrix
            val nx1 = nx * cyw + nz * syw
            val nz1 = -nx * syw + nz * cyw
            val ny2 = ny * cpt - nz1 * spt
            val nz2 = ny * spt + nz1 * cpt
            val rnx = nx1 * crl - ny2 * srl
            val rny = nx1 * srl + ny2 * crl

            // Perspective projection
            val persp = CAMERA_DISTANCE / (CAMERA_DISTANCE - z2)
            val sx = cx + rx * persp * baseScale
            val sy = cy - ry * persp * baseScale
            val pt = Offset(sx, sy)

            val rim = (1f - abs(nz2)).coerceIn(0f, 1f)
            val rimCurve = rim * sqrt(rim)
            val crest = ((disp + 0.34f) / 0.68f).coerceIn(0f, 1f)
            val flow = 0.5f + 0.5f * sin(1.35f * px + 1.05f * py - 1.25f * pz + disp * 1.8f + t * 0.24f)

            // Smooth color distribution: center valleys stay deep & dark; folds & rims glow hot
            val u = (0.48f * rimCurve + 0.30f * crest + 0.22f * flow).coerceIn(0f, 1f)
            val pw = poleWeight[i]

            if (nz2 > -0.10f) {
                // Front-facing / grazing membrane, sorted into back-to-front Z slices
                val lam = (rnx * LX + rny * LY + nz2 * LZ).coerceIn(-1f, 1f) * 0.5f + 0.5f
                val depthFade = 0.74f + 0.26f * ((z2 + 1.25f) / 2.50f).coerceIn(0f, 1f)
                val edgeFeather = smoothStep(-0.14f, 0.16f, nz2)

                var lum = (0.28f + 0.26f * lam + 0.44f * rimCurve + 0.14f * crest) *
                    depthFade * edgeFeather * pw * (1f + 0.08f * act)
                lum = lum.coerceIn(0f, 1f)

                if (lum > 0.08f) {
                    val zNorm = ((z2 + 1.25f) / 2.50f).coerceIn(0f, 0.999f)
                    val zSlice = (zNorm * Z_SLICES).toInt().coerceIn(0, Z_SLICES - 1)
                    val cIdx = (u * (COLOR_BUCKETS - 1) + 0.5f).toInt().coerceIn(0, COLOR_BUCKETS - 1)
                    val lIdx = (lum * (CORE_LEVELS - 1) + 0.5f).toInt().coerceIn(0, CORE_LEVELS - 1)

                    val bucketIdx = (zSlice * COLOR_BUCKETS + cIdx) * CORE_LEVELS + lIdx
                    buckets.core[bucketIdx].add(pt)

                    if (glowEnabled && lum > 0.42f) {
                        val hIdx = (u * (HALO_BUCKETS - 1) + 0.5f).toInt().coerceIn(0, HALO_BUCKETS - 1)
                        buckets.haloInner[hIdx].add(pt)
                        if (lum > 0.58f) {
                            buckets.haloOuter[hIdx].add(pt)
                        }
                    }
                }
            } else {
                // Back-facing side: suppress behind dark central belly so center stays clean;
                // allow outer back lobes to peek softly around the perimeter silhouette
                val screenR = sqrt(rx * rx + ry * ry)
                val silhouettePeek = ((screenR - 0.50f) / 0.48f).coerceIn(0f, 1f)
                val backEdge = smoothStep(-0.48f, -0.08f, nz2)
                val backVis = silhouettePeek * backEdge * pw
                if (backVis > 0.08f) {
                    val bIdx = (u * (BACK_BUCKETS - 1) + 0.5f).toInt().coerceIn(0, BACK_BUCKETS - 1)
                    buckets.back[bIdx].add(pt)
                }
            }
        }

        // Scale dot diameters relative to orb radius so density stays razor-sharp on any DPI/screen
        val baseDot = (baseScale * 0.0106f).coerceAtLeast(2.1f)

        // PASS 1: Soft dim back-side lobes peeking past the perimeter
        val backStroke = baseDot * 0.72f
        for (b in 0 until BACK_BUCKETS) {
            val pts = buckets.back[b]
            if (pts.isNotEmpty()) {
                drawPoints(
                    points = pts,
                    pointMode = PointMode.Points,
                    color = activeBackColors[b].copy(alpha = 0.22f),
                    strokeWidth = backStroke,
                    cap = StrokeCap.Round,
                    blendMode = BlendMode.SrcOver
                )
            }
        }

        // PASS 2 & 3: Additive halo bloom (toggled by Luminous Halo Glow option)
        if (glowEnabled) {
            val haloOuterStroke = baseDot * 3.1f
            for (h in 0 until HALO_BUCKETS) {
                val pts = buckets.haloOuter[h]
                if (pts.isNotEmpty()) {
                    drawPoints(
                        points = pts,
                        pointMode = PointMode.Points,
                        color = activeHaloColors[h].copy(alpha = 0.048f),
                        strokeWidth = haloOuterStroke,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Plus
                    )
                }
            }

            val haloInnerStroke = baseDot * 1.75f
            for (h in 0 until HALO_BUCKETS) {
                val pts = buckets.haloInner[h]
                if (pts.isNotEmpty()) {
                    drawPoints(
                        points = pts,
                        pointMode = PointMode.Points,
                        color = activeHaloColors[h].copy(alpha = 0.115f),
                        strokeWidth = haloInnerStroke,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Plus
                    )
                }
            }
        }

        // PASS 4: Crisp pinpoint cores rendered strictly back-to-front (zSlice 0 -> Z_SLICES - 1)
        // so near folds ALWAYS occlude rear lobes cleanly without geometry confusion
        for (zSlice in 0 until Z_SLICES) {
            for (l in 0 until CORE_LEVELS) {
                val levelFrac = l / (CORE_LEVELS - 1f)
                val dotStroke = baseDot * (0.76f + 0.42f * levelFrac)
                val alpha = 0.54f + 0.46f * levelFrac
                val dimScale = 0.62f + 0.38f * levelFrac

                for (c in 0 until COLOR_BUCKETS) {
                    val pts = buckets.core[(zSlice * COLOR_BUCKETS + c) * CORE_LEVELS + l]
                    if (pts.isEmpty()) continue

                    val baseCol = activeCoreColors[c]
                    val shadedCol = Color(
                        red = (baseCol.red * dimScale).coerceIn(0f, 1f),
                        green = (baseCol.green * dimScale).coerceIn(0f, 1f),
                        blue = (baseCol.blue * dimScale).coerceIn(0f, 1f),
                        alpha = alpha
                    )
                    val finalCol = if (l == CORE_LEVELS - 1 && c >= COLOR_BUCKETS - 3) {
                        lerp(shadedCol, Color.White.copy(alpha = alpha), 0.22f)
                    } else {
                        shadedCol
                    }

                    drawPoints(
                        points = pts,
                        pointMode = PointMode.Points,
                        color = finalCol,
                        strokeWidth = dotStroke,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.SrcOver
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Internal helpers & pre-allocated containers
// ---------------------------------------------------------------------------

private class SphereGridData(
    val dirs: FloatArray,
    val poleWeight: FloatArray
)

private class OrbRenderBuckets {
    val back = Array(BACK_BUCKETS) { ArrayList<Offset>(320) }
    val haloOuter = Array(HALO_BUCKETS) { ArrayList<Offset>(900) }
    val haloInner = Array(HALO_BUCKETS) { ArrayList<Offset>(1200) }
    val core = Array(Z_SLICES * COLOR_BUCKETS * CORE_LEVELS) { ArrayList<Offset>(160) }

    fun clear() {
        for (i in back.indices) back[i].clear()
        for (i in haloOuter.indices) haloOuter[i].clear()
        for (i in haloInner.indices) haloInner[i].clear()
        for (i in core.indices) core[i].clear()
    }
}

private fun fillPaletteBuckets(palette: List<Color>, target: Array<Color>) {
    val count = target.size
    for (i in 0 until count) {
        val u = if (count <= 1) 0f else i / (count - 1f)
        target[i] = samplePalette(palette, u)
    }
}

private fun samplePalette(palette: List<Color>, u: Float): Color {
    if (palette.isEmpty()) return Color.White
    if (palette.size == 1) return palette[0]
    val clamped = u.coerceIn(0f, 1f)
    val scaled = clamped * (palette.size - 1)
    val i0 = scaled.toInt().coerceAtMost(palette.size - 2)
    val f = scaled - i0
    return lerp(palette[i0], palette[i0 + 1], f)
}

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
