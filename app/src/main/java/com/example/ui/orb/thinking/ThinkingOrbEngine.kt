package com.example.ui.orb.thinking

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Portable 3D thought-orb engine ported directly from Jakub Antalik's thinking-orbs.
 *
 * Core principles:
 * - Truly 3D: rotated, depth-shaded, and z-sorted far to near.
 * - Depth carried by dot radius and ink weight (brightness).
 * - On pure AMOLED dark substrates, inverted ink value (1 - white) yields brilliant luminous depth.
 */
data class OrbDot(
    var x: Float,
    var y: Float,
    var z: Float,
    var r: Float,
    /** Ink value in [0, 1]. On dark substrate, 0 = bright, 1 = dark. */
    var white: Float,
    var a: Float = 1f,
    var customColor: Color? = null
)

data class OrbLine(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val white: Float,
    val a: Float = 1f,
    val w: Float = 1f,
    val customColor: Color? = null
)

data class OrbFrame(
    val dots: List<OrbDot>,
    val lines: List<OrbLine> = emptyList()
)

enum class OrbMode(val displayName: String, val description: String) {
    WAVE("Wave", "Rolling undulating waveform rings"),
    BRAID("Braid", "Three helical strands plaiting in orbit"),
    ORBITS("Orbits", "High-speed particles on tilted orbital tracks"),
    RIBBON("Ribbon", "Undulating multi-lane sash along a great circle"),
    WEB("Web", "Constellation mesh with traveling signal pulses"),
    GLOBE("Globe", "Dotted globe with sweeping scan meridian"),
    RING("Breathing", "Face-on undulating ring with organic breathing")
}

object ThinkingOrbMath {

    fun lerp(a: Float, b: Float, f: Float): Float = a + (b - a) * f

    fun frac(x: Float): Float = x - floor(x)

    fun hashD(a: Float, b: Float): Float {
        val h = sin(a * 12.9898f + b * 78.233f) * 43758.5453f
        return h - floor(h)
    }

    /** Deterministic 2D smooth value noise */
    fun vnoise(x: Float, y: Float): Float {
        val xi = floor(x)
        val yi = floor(y)
        var fx = x - xi
        var fy = y - yi
        fx = fx * fx * (3f - 2f * fx)
        fy = fy * fy * (3f - 2f * fy)
        val a = hashD(xi, yi)
        val b = hashD(xi + 1f, yi)
        val c = hashD(xi, yi + 1f)
        val d = hashD(xi + 1f, yi + 1f)
        return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy
    }

    /** Fibonacci sphere distribution for uniform stable directions */
    fun fibDir(i: Int, n: Int): Triple<Float, Float, Float> {
        val golden = PI.toFloat() * (3f - sqrt(5f))
        val y = 1f - (2f * (i + 0.5f)) / n.toFloat()
        val rad = sqrt((1f - y * y).coerceAtLeast(0f))
        val a = i * golden
        return Triple(rad * cos(a), y, rad * sin(a))
    }

    /** Shortest signed angular distance, wrapped to (-PI, PI] */
    fun angleDelta(a: Float, b: Float): Float {
        return atan2(sin(a - b), cos(a - b))
    }

    /**
     * Projects a 3D coordinate (x, y, z) with yaw rotation, tilt, and scale centered at (cx, cy).
     * Returns Triple(px, py, projectedZ).
     */
    fun project(
        x: Float,
        y: Float,
        z: Float,
        yaw: Float,
        tilt: Float,
        cx: Float,
        cy: Float,
        scale: Float
    ): Triple<Float, Float, Float> {
        val st = sin(tilt)
        val ct = cos(tilt)
        val sy = sin(yaw)
        val cyw = cos(yaw)
        val x1 = x * cyw + z * sy
        val z1 = -x * sy + z * cyw
        val y1 = y * ct - z1 * st
        val z2 = y * st + z1 * ct
        return Triple(cx + x1 * scale, cy - y1 * scale, z2)
    }

    fun radiusScale(size: Float, pow: Float = 0.6f): Float {
        return (size / 300f).coerceAtLeast(0.1f).pow(pow)
    }

    /**
     * Filters invisible marks, clamps radii to rMin, and z-sorts dots far to near.
     */
    fun finalizeFrame(dots: List<OrbDot>, lines: List<OrbLine> = emptyList(), rMin: Float = 0.3f): OrbFrame {
        val visible = ArrayList<OrbDot>(dots.size)
        for (d in dots) {
            if (d.a < 0.02f) continue
            d.r = max(rMin, d.r)
            visible.add(d)
        }
        visible.sortBy { it.z }
        val visibleLines = lines.filter { it.a >= 0.02f }
        return OrbFrame(dots = visible, lines = visibleLines)
    }
}

/**
 * Mode frame generators using thinking-orbs mathematical definitions.
 */
object ThinkingOrbGenerators {

    /**
     * DORMANT IEC POWER SYMBOL:
     * Constructed entirely in the thinking-orbs dot format.
     * Features an arc with a top gap, a vertical central line, and a breathing Fibonacci ghost sphere.
     */
    fun framePowerSymbol(
        size: Float,
        t: Float,
        pulseProgress: Float,
        tiltX: Float = 0f,
        tiltY: Float = 0f
    ): OrbFrame {
        val cx = size / 2f
        val cy = size / 2f
        val R = (size / 2f) * 0.72f
        val rs = ThinkingOrbMath.radiusScale(size, 0.6f)

        val dots = ArrayList<OrbDot>(250)
        val yaw = t * 0.08f + tiltX * 0.15f
        val tilt = 0.25f + tiltY * 0.15f

        // 1. Ghost sphere background for 3D holographic presence
        val ghostN = 90
        for (i in 0 until ghostN) {
            val (dx, dy, dz) = ThinkingOrbMath.fibDir(i, ghostN)
            val (px, py, z) = ThinkingOrbMath.project(dx * R, dy * R, dz * R, yaw, tilt, cx, cy, 1f)
            val depth = (z / R + 1f) / 2f
            dots.add(
                OrbDot(
                    x = px,
                    y = py,
                    z = z,
                    r = 0.9f * rs,
                    white = 0.78f,
                    a = (0.08f + 0.18f * depth) * (0.8f + 0.2f * pulseProgress),
                    customColor = Color(0xFF881014)
                )
            )
        }

        // 2. Power symbol circular arc with top gap
        // Arc spans from 40 degrees to 320 degrees (gap at top between 320 and 40)
        val arcDots = 64
        val startDeg = 38f
        val endDeg = 322f
        val arcR = R * 0.75f
        val pulseScale = 1.0f + 0.03f * pulseProgress

        for (i in 0 until arcDots) {
            val frac = i.toFloat() / (arcDots - 1).toFloat()
            val deg = startDeg + frac * (endDeg - startDeg)
            val rad = Math.toRadians(deg.toDouble()).toFloat() - (PI.toFloat() / 2f)

            // Local 3D coordinate (oriented mostly front-facing)
            val lx = cos(rad) * arcR * pulseScale
            val ly = sin(rad) * arcR * pulseScale
            val lz = 0f

            val (px, py, z) = ThinkingOrbMath.project(lx, ly, lz, yaw * 0.3f, tilt * 0.3f, cx, cy, 1f)
            val depth = (z / R + 1f) / 2f

            dots.add(
                OrbDot(
                    x = px,
                    y = py,
                    z = z + 10f, // Slightly biased forward
                    r = (1.6f + 0.8f * depth) * rs,
                    white = 0.15f,
                    a = 0.92f,
                    customColor = Color(0xFFFF2233)
                )
            )
        }

        // 3. Central vertical power line entering top
        val lineDots = 16
        val lineTop = -arcR * 1.05f
        val lineBottom = -arcR * 0.18f

        for (i in 0 until lineDots) {
            val frac = i.toFloat() / (lineDots - 1).toFloat()
            val ly = lineTop + frac * (lineBottom - lineTop)
            val (px, py, z) = ThinkingOrbMath.project(0f, ly, 0f, yaw * 0.3f, tilt * 0.3f, cx, cy, 1f)
            val depth = (z / R + 1f) / 2f

            dots.add(
                OrbDot(
                    x = px,
                    y = py,
                    z = z + 12f,
                    r = (1.7f + 0.8f * depth) * rs,
                    white = 0.10f,
                    a = 0.95f,
                    customColor = Color(0xFFFF3344)
                )
            )
        }

        return ThinkingOrbMath.finalizeFrame(dots, rMin = 0.3f)
    }

    /**
     * WAVE MODE: Rolling undulating waveform rings
     */
    fun frameWave(size: Float, t: Float, yawOffset: Float = 0f, tiltOffset: Float = 0f): OrbFrame {
        val cx = size / 2f
        val cy = size / 2f
        val R = (size / 2f) * 0.874f
        val rs = ThinkingOrbMath.radiusScale(size, 0.6f)
        val yaw = t * 0.18f + yawOffset
        val tilt = 0.38f + tiltOffset

        val dots = ArrayList<OrbDot>(700)
        val rings = 17
        val lonDensity = 42

        for (ri in 0..rings) {
            val lat = -PI.toFloat() / 2f + (ri.toFloat() / rings.toFloat()) * PI.toFloat()
            val cosLat = cos(lat)
            val sinLat = sin(lat)

            val w = 0.62f * sin(t * 2.1f - ri * 0.52f) + 0.38f * sin(t * 1.27f + ri * 0.83f)
            val rr = R * (0.88f + 0.105f * w)
            val lonCount = max(1, (Math.abs(cosLat) * lonDensity).toInt())

            for (lj in 0 until lonCount) {
                val lon = (lj.toFloat() / lonCount.toFloat()) * 2f * PI.toFloat()
                val (px, py, z) = ThinkingOrbMath.project(
                    cosLat * cos(lon) * rr,
                    sinLat * rr,
                    cosLat * sin(lon) * rr,
                    yaw,
                    tilt,
                    cx,
                    cy,
                    1f
                )
                val depth = (z / R + 1f) / 2f
                val crest = max(0f, w)

                dots.add(
                    OrbDot(
                        x = px,
                        y = py,
                        z = z,
                        r = (0.7f + 1.8f * depth) * (1f + 0.42f * crest) * rs,
                        white = 0.66f - 0.56f * depth - 0.1f * crest,
                        a = 0.35f + 0.65f * depth
                    )
                )
            }
        }
        return ThinkingOrbMath.finalizeFrame(dots, rMin = 0.3f)
    }

    /**
     * BRAID MODE: Three helical strands plaiting around a ghost sphere
     */
    fun frameBraid(size: Float, t: Float, yawOffset: Float = 0f, tiltOffset: Float = 0f): OrbFrame {
        val cx = size / 2f
        val cy = size / 2f
        val R = (size / 2f) * 0.78f
        val rs = ThinkingOrbMath.radiusScale(size, 0.6f)
        val yaw = t * 0.4f + yawOffset
        val tilt = 0.32f + tiltOffset

        val dots = ArrayList<OrbDot>(350)
        val ghostN = 140
        for (i in 0 until ghostN) {
            val (dx, dy, dz) = ThinkingOrbMath.fibDir(i, ghostN)
            val (px, py, z) = ThinkingOrbMath.project(dx * R, dy * R, dz * R, yaw, tilt, cx, cy, 1f)
            val depth = (z / R + 1f) / 2f
            dots.add(
                OrbDot(
                    x = px,
                    y = py,
                    z = z,
                    r = 0.85f * rs,
                    white = 0.78f,
                    a = 0.12f + 0.22f * depth
                )
            )
        }

        val strandN = 54
        val turns = 3f
        for (s in 0 until 3) {
            val phase = (s.toFloat() / 3f) * 2f * PI.toFloat()
            for (i in 0 until strandN) {
                val u = (ThinkingOrbMath.frac(i.toFloat() / strandN.toFloat() + t * 0.045f) * 2f - 1f) * 0.96f
                val surf = sqrt(max(0f, 1f - u * u))
                val endFade = min(1f, (1f - Math.abs(u)) / 0.1f)
                val a = u * PI.toFloat() * turns + phase
                val weave = 1f + 0.08f * sin(u * PI.toFloat() * turns * 2f + phase * 2f + t * 0.8f)
                val rr = surf * R * weave

                val (px, py, zr) = ThinkingOrbMath.project(
                    cos(a) * rr,
                    u * R * weave,
                    sin(a) * rr,
                    yaw,
                    tilt,
                    cx,
                    cy,
                    1f
                )
                val depth = (zr / R + 1f) / 2f
                dots.add(
                    OrbDot(
                        x = px,
                        y = py,
                        z = zr,
                        r = (1.2f + 1.8f * depth) * rs,
                        white = 0.55f - 0.45f * depth,
                        a = endFade * (0.45f + 0.55f * depth)
                    )
                )
            }
        }
        return ThinkingOrbMath.finalizeFrame(dots, rMin = 0.3f)
    }

    /**
     * ORBITS MODE: Tilted circular tracks with energetic particles
     */
    fun frameOrbits(size: Float, t: Float, yawOffset: Float = 0f, tiltOffset: Float = 0f): OrbFrame {
        val cx = size / 2f
        val cy = size / 2f
        val R = (size / 2f) * 0.82f
        val rs = ThinkingOrbMath.radiusScale(size, 0.6f)
        val yaw = t * 0.14f + yawOffset
        val tilt = 0.32f + tiltOffset

        val dots = ArrayList<OrbDot>(550)
        val orbitN = 12
        val ghostN = 36
        val particles = 3

        for (orb in 0 until orbitN) {
            val h1 = ThinkingOrbMath.hashD(orb.toFloat(), 1.7f)
            val h2 = ThinkingOrbMath.hashD(orb.toFloat(), 5.2f)
            val h3 = ThinkingOrbMath.hashD(orb.toFloat(), 8.9f)
            val ro = R * (0.45f + 0.52f * h1)
            val th = h1 * 2f * PI.toFloat()
            val phi = acos(2f * h2 - 1f)

            val nx = sin(phi) * cos(th)
            val ny = cos(phi)
            val nz = sin(phi) * sin(th)
            var ux = -ny
            var uy = nx
            val uz = 0f
            val ul = max(1e-6f, sqrt(ux * ux + uy * uy))
            ux /= ul
            uy /= ul
            val vx = ny * uz - nz * uy
            val vy = nz * ux - nx * uz
            val vz = nx * uy - ny * ux
            val speed = (0.28f + 0.55f * h3) * (if (h3 > 0.5f) 1f else -1f)

            // Ghost track
            for (k in 0 until ghostN) {
                val a = (k.toFloat() / ghostN.toFloat()) * 2f * PI.toFloat()
                val lx = (ux * cos(a) + vx * sin(a)) * ro
                val ly = (uy * cos(a) + vy * sin(a)) * ro
                val lz = (uz * cos(a) + vz * sin(a)) * ro
                val (px, py, z) = ThinkingOrbMath.project(lx, ly, lz, yaw, tilt, cx, cy, 1f)
                val depth = (z / ro + 1f) / 2f
                dots.add(
                    OrbDot(
                        x = px,
                        y = py,
                        z = z,
                        r = 0.9f * rs,
                        white = 0.72f,
                        a = 0.45f * (0.4f + 0.6f * depth)
                    )
                )
            }

            // Running particles
            for (m in 0 until particles) {
                val a = t * speed + (m.toFloat() / particles.toFloat()) * 2f * PI.toFloat() + h2 * 6f
                val lx = (ux * cos(a) + vx * sin(a)) * ro
                val ly = (uy * cos(a) + vy * sin(a)) * ro
                val lz = (uz * cos(a) + vz * sin(a)) * ro
                val (px, py, z) = ThinkingOrbMath.project(lx, ly, lz, yaw, tilt, cx, cy, 1f)
                val depth = (z / ro + 1f) / 2f
                dots.add(
                    OrbDot(
                        x = px,
                        y = py,
                        z = z + 4f,
                        r = (1.3f + 1.8f * depth) * rs,
                        white = 0.28f - 0.24f * depth,
                        a = 0.95f
                    )
                )
            }
        }
        return ThinkingOrbMath.finalizeFrame(dots, rMin = 0.3f)
    }

    /**
     * RIBBON MODE: Multi-lane undulating sash
     */
    fun frameRibbon(size: Float, t: Float, faceOn: Boolean = false, yawOffset: Float = 0f, tiltOffset: Float = 0f): OrbFrame {
        val cx = size / 2f
        val cy = size / 2f
        val R = (size / 2f) * 0.78f
        val rs = ThinkingOrbMath.radiusScale(size, 0.6f)
        val camTilt = 0.30f
        val yaw = if (faceOn) 0f else (t * 0.1f + yawOffset)
        val tilt = if (faceOn) 0f else (camTilt + tiltOffset)

        val dots = ArrayList<OrbDot>(500)
        val ghostN = if (faceOn) 0 else 120
        for (i in 0 until ghostN) {
            val (dx, dy, dz) = ThinkingOrbMath.fibDir(i, ghostN)
            val (px, py, z) = ThinkingOrbMath.project(dx * R, dy * R, dz * R, yaw, tilt, cx, cy, 1f)
            val depth = (z / R + 1f) / 2f
            dots.add(
                OrbDot(
                    x = px,
                    y = py,
                    z = z,
                    r = 0.8f * rs,
                    white = 0.78f,
                    a = 0.1f + 0.22f * depth
                )
            )
        }

        val spin = if (faceOn) 0f else 1f
        val ya = t * 0.24f * spin
        val ta = if (faceOn) -camTilt else (0.55f + 0.3f * sin(t * 0.18f) * spin)
        val ux = cos(ya)
        val uy = 0f
        val uz = sin(ya)
        val vx = -uz * sin(ta)
        val vy = cos(ta)
        val vz = ux * sin(ta)
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx

        val wobAmp = 0.23f
        val baseR = if (faceOn) R / (1f + 0.85f * wobAmp) else R
        val lanes = 5
        val segs = 76

        for (w in 0 until lanes) {
            val laneOff = (w - (lanes - 1) / 2f) * 0.075f
            val edge = Math.abs(w - (lanes - 1) / 2f) / max(1f, (lanes - 1) / 2f)
            for (k in 0 until segs) {
                val a = (k.toFloat() / segs.toFloat()) * 2f * PI.toFloat()
                val wob = (0.16f * sin(a * 3f - t * 1.7f + w * 0.22f) + 0.07f * sin(a * 5f + t * 1.1f))
                val radial = if (faceOn) 1f + wob else 1f
                val off = if (faceOn) laneOff else (laneOff + wob)

                val x = ux * cos(a) + vx * sin(a) + nx * off
                val y = uy * cos(a) + vy * sin(a) + ny * off
                val z = uz * cos(a) + vz * sin(a) + nz * off
                val l = sqrt(x * x + y * y + z * z)
                val rr = baseR * radial

                val (px, py, zr) = ThinkingOrbMath.project((x / l) * rr, (y / l) * rr, (z / l) * rr, yaw, tilt, cx, cy, 1f)
                val depth = (zr / R + 1f) / 2f
                dots.add(
                    OrbDot(
                        x = px,
                        y = py,
                        z = zr,
                        r = ((1.1f + 1.7f * depth) * (1f - 0.25f * edge)) * rs,
                        white = 0.52f - 0.44f * depth + 0.18f * edge,
                        a = 0.4f + 0.6f * depth
                    )
                )
            }
        }
        return ThinkingOrbMath.finalizeFrame(dots, rMin = 0.3f)
    }

    /**
     * WEB MODE: Constellation mesh with traveling signals
     */
    fun frameWeb(size: Float, t: Float, yawOffset: Float = 0f, tiltOffset: Float = 0f): OrbFrame {
        val cx = size / 2f
        val cy = size / 2f
        val R = (size / 2f) * 0.80f
        val rs = ThinkingOrbMath.radiusScale(size, 0.6f)
        val yaw = t * 0.12f + yawOffset
        val tilt = 0.32f + tiltOffset

        val nodeN = 30
        val thr = 0.72f
        val nodes = ArrayList<Triple<Float, Float, Float>>(nodeN)

        for (i in 0 until nodeN) {
            val (dx, dy, dz) = ThinkingOrbMath.fibDir(i, nodeN)
            val vx = dx + 0.3f * (ThinkingOrbMath.vnoise(i * 0.31f + 9f, t * 0.24f) - 0.5f) * 2f
            val vy = dy + 0.3f * (ThinkingOrbMath.vnoise(i * 0.53f + 27f, t * 0.21f) - 0.5f) * 2f
            val vz = dz + 0.3f * (ThinkingOrbMath.vnoise(i * 0.77f + 55f, t * 0.27f) - 0.5f) * 2f
            val l = sqrt(vx * vx + vy * vy + vz * vz)
            nodes.add(Triple(vx / l, vy / l, vz / l))
        }

        val lines = ArrayList<OrbLine>()
        val dots = ArrayList<OrbDot>()

        // Connecting lines
        for (i in 0 until nodeN) {
            for (j in (i + 1) until nodeN) {
                val dx = nodes[i].first - nodes[j].first
                val dy = nodes[i].second - nodes[j].second
                val dz = nodes[i].third - nodes[j].third
                val dist = sqrt(dx * dx + dy * dy + dz * dz)
                if (dist < thr) {
                    val (x1, y1, z1) = ThinkingOrbMath.project(nodes[i].first * R, nodes[i].second * R, nodes[i].third * R, yaw, tilt, cx, cy, 1f)
                    val (x2, y2, z2) = ThinkingOrbMath.project(nodes[j].first * R, nodes[j].second * R, nodes[j].third * R, yaw, tilt, cx, cy, 1f)
                    val depth = ((z1 + z2) / (2f * R) + 1f) / 2f
                    lines.add(
                        OrbLine(
                            x1 = x1,
                            y1 = y1,
                            x2 = x2,
                            y2 = y2,
                            white = 0.42f,
                            a = (1f - dist / thr) * (0.35f + 0.55f * depth),
                            w = max(0.8f, 1.2f * rs)
                        )
                    )
                }
            }
        }

        // Nodes
        for (i in 0 until nodeN) {
            val (px, py, z) = ThinkingOrbMath.project(nodes[i].first * R, nodes[i].second * R, nodes[i].third * R, yaw, tilt, cx, cy, 1f)
            val depth = (z / R + 1f) / 2f
            val pulse = 1f + 0.25f * sin(t * 1.4f + i * 2.7f)
            dots.add(
                OrbDot(
                    x = px,
                    y = py,
                    z = z,
                    r = (1.4f + 1.8f * depth) * pulse * rs,
                    white = 0.55f - 0.45f * depth,
                    a = 0.85f
                )
            )
        }

        // Signal packets
        val signals = 5
        for (s in 0 until signals) {
            val seg = floor(t * 0.55f + s * 7.31f)
            val a = floor(ThinkingOrbMath.hashD(seg, s * 3.1f + 1.7f) * nodeN).toInt().coerceIn(0, nodeN - 1)
            val b = floor(ThinkingOrbMath.hashD(seg, s * 5.7f + 4.2f) * nodeN).toInt().coerceIn(0, nodeN - 1)
            if (a == b) continue
            val f = ThinkingOrbMath.frac(t * 0.55f + s * 7.31f)
            val lx = ThinkingOrbMath.lerp(nodes[a].first, nodes[b].first, f)
            val ly = ThinkingOrbMath.lerp(nodes[a].second, nodes[b].second, f)
            val lz = ThinkingOrbMath.lerp(nodes[a].third, nodes[b].third, f)
            val l = max(1e-6f, sqrt(lx * lx + ly * ly + lz * lz))
            val (px, py, zr) = ThinkingOrbMath.project((lx / l) * R, (ly / l) * R, (lz / l) * R, yaw, tilt, cx, cy, 1f)
            val depth = (zr / R + 1f) / 2f
            dots.add(
                OrbDot(
                    x = px,
                    y = py,
                    z = zr + 6f,
                    r = (2.2f + 2.0f * depth) * rs,
                    white = 0.05f,
                    a = 0.7f + 0.3f * depth
                )
            )
        }

        return ThinkingOrbMath.finalizeFrame(dots, lines, rMin = 0.3f)
    }

    /**
     * GLOBE MODE: Scan meridian sweep
     */
    fun frameGlobe(size: Float, t: Float, yawOffset: Float = 0f, tiltOffset: Float = 0f): OrbFrame {
        val cx = size / 2f
        val cy = size / 2f
        val R = (size / 2f) * 0.82f
        val rs = ThinkingOrbMath.radiusScale(size, 0.6f)
        val spin = 0.5f
        val yaw = t * spin + yawOffset
        val tilt = 0.4f + 0.06f * sin(t * 0.35f) + tiltOffset
        val scan = t * (spin + (1.7f - spin) * 4.08f)

        val dots = ArrayList<OrbDot>(650)
        val latRings = 17
        val lonDensity = 42

        for (li in 0..latRings) {
            val lat = -PI.toFloat() / 2f + (li.toFloat() / latRings.toFloat()) * PI.toFloat()
            val cosLat = cos(lat)
            val sinLat = sin(lat)
            val lonCount = max(1, (Math.abs(cosLat) * lonDensity).toInt())

            for (lj in 0 until lonCount) {
                val lon = (lj.toFloat() / lonCount.toFloat()) * 2f * PI.toFloat()
                val (px, py, z) = ThinkingOrbMath.project(
                    cosLat * cos(lon) * R,
                    sinLat * R,
                    cosLat * sin(lon) * R,
                    yaw,
                    tilt,
                    cx,
                    cy,
                    1f
                )
                val depth = (z / R + 1f) / 2f
                val d = ThinkingOrbMath.angleDelta(lon + t * spin, scan)
                val boost = exp(-(d * d) / 0.18f) * max(0f, z / R)
                dots.add(
                    OrbDot(
                        x = px,
                        y = py,
                        z = z,
                        r = (0.6f + 1.7f * depth + 1.0f * boost) * rs,
                        white = 0.62f - 0.54f * depth,
                        a = 0.45f + 0.55f * min(1f, boost)
                    )
                )
            }
        }
        return ThinkingOrbMath.finalizeFrame(dots, rMin = 0.3f)
    }

    /**
     * Unified active frame builder that delegates to the requested OrbMode.
     */
    fun buildActiveFrame(
        mode: OrbMode,
        size: Float,
        t: Float,
        yawOffset: Float = 0f,
        tiltOffset: Float = 0f
    ): OrbFrame {
        return when (mode) {
            OrbMode.WAVE -> frameWave(size, t, yawOffset, tiltOffset)
            OrbMode.BRAID -> frameBraid(size, t, yawOffset, tiltOffset)
            OrbMode.ORBITS -> frameOrbits(size, t, yawOffset, tiltOffset)
            OrbMode.RIBBON -> frameRibbon(size, t, faceOn = false, yawOffset, tiltOffset)
            OrbMode.WEB -> frameWeb(size, t, yawOffset, tiltOffset)
            OrbMode.GLOBE -> frameGlobe(size, t, yawOffset, tiltOffset)
            OrbMode.RING -> frameRibbon(size, t, faceOn = true, yawOffset, tiltOffset)
        }
    }
}
