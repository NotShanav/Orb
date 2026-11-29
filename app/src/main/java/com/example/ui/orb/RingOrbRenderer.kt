package com.example.ui.orb

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.Log
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Single-pass OpenGL ES 3.0 renderer for the "Ring Orb" (assets/shaders/ringorb.frag).
 * Renders into a low-resolution RGBA8 FBO and upscales to the screen with a linear blit, so the
 * background stays exactly (0,0,0). Includes the same adaptive-quality governor as the Fractured
 * Orb: it lowers the scale / march steps when the frame rate drops, and finally asks the host to
 * fall back to the Canvas orb.
 */
class RingOrbRenderer(
    private val context: Context,
    resolutionScale: Float = DEFAULT_RESOLUTION_SCALE,
    marchSteps: Int = DEFAULT_MARCH_STEPS,
    private val onFallbackRequired: (reason: String) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile var targetActive: Float = 0f
    @Volatile var targetTiltX: Float = 0f
    @Volatile var targetTiltY: Float = 0f
    @Volatile var tintR: Float = 1.0f
    @Volatile var tintG: Float = 0.25f
    @Volatile var tintB: Float = 0.1f
    @Volatile var resolutionScale: Float = resolutionScale.coerceIn(MIN_RESOLUTION_SCALE, 1.0f)
    @Volatile var marchSteps: Int = marchSteps.coerceIn(24, 160)
    @Volatile var reducedMotion: Boolean = false

    private var vaoId = 0
    private var fboId = 0
    private var fboTexId = 0
    private var program = 0

    private var locResolution = -1
    private var locTime = -1
    private var locActive = -1
    private var locTint = -1
    private var locTiltX = -1
    private var locTiltY = -1
    private var locMarchSteps = -1
    private var locFit = -1

    private var viewWidth = 0
    private var viewHeight = 0
    private var fboWidth = 0
    private var fboHeight = 0

    private var lastFrameNanos = 0L
    private var elapsedSeconds = 0f
    private var smoothTiltX = 0f
    private var smoothTiltY = 0f
    private var initialized = false
    private var failed = false

    // Adaptive quality governor (GL thread only, except resetPerf)
    private var quality = 1f
    private var windowStartNs = 0L
    private var windowFrames = 0
    private var warmupUntilNs = 0L
    private var lowStreak = 0
    @Volatile private var resetPerf = true

    fun onPauseClock() {
        lastFrameNanos = 0L
        resetPerf = true
    }

    fun onResumeClock() {
        lastFrameNanos = 0L
        resetPerf = true
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        failed = false
        initialized = false
        fboId = 0
        fboTexId = 0
        try {
            val versionStr = GLES30.glGetString(GLES30.GL_VERSION).orEmpty()
            if (!versionStr.contains("OpenGL ES 3.")) {
                triggerFallback("OpenGL ES 3.0 is unavailable ($versionStr).")
                return
            }
            val vert = loadAsset(ASSET_VERTEX)
            val frag = loadAsset(ASSET_FRAGMENT)
            program = createProgram(vert, frag)
            if (program == 0) {
                triggerFallback("Failed to compile Ring Orb shader.")
                return
            }
            locResolution = GLES30.glGetUniformLocation(program, "iResolution")
            locTime = GLES30.glGetUniformLocation(program, "iTime")
            locActive = GLES30.glGetUniformLocation(program, "uActive")
            locTint = GLES30.glGetUniformLocation(program, "uTint")
            locTiltX = GLES30.glGetUniformLocation(program, "uTiltX")
            locTiltY = GLES30.glGetUniformLocation(program, "uTiltY")
            locMarchSteps = GLES30.glGetUniformLocation(program, "uMarchSteps")
            locFit = GLES30.glGetUniformLocation(program, "uFit")

            val vaos = IntArray(1)
            GLES30.glGenVertexArrays(1, vaos, 0)
            vaoId = vaos[0]
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            initialized = true
            lastFrameNanos = 0L
        } catch (t: Throwable) {
            Log.e(TAG, "Shader initialization failure", t)
            triggerFallback("Shader initialization failure: ${t.message}")
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        if (failed || !initialized || width <= 0 || height <= 0) return
        viewWidth = width
        viewHeight = height
        resetPerf = true
        allocateFbo(desiredW(), desiredH())
    }

    override fun onDrawFrame(gl: GL10?) {
        if (failed || !initialized || fboId == 0 || viewWidth <= 0 || viewHeight <= 0) {
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }

        val now = System.nanoTime()
        if (!runQualityGovernor(now)) return

        val wantW = desiredW()
        val wantH = desiredH()
        if (wantW != fboWidth || wantH != fboHeight) {
            allocateFbo(wantW, wantH)
            if (failed || fboId == 0) return
        }

        val dt = if (lastFrameNanos != 0L) {
            ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
        } else {
            0.033f
        }
        lastFrameNanos = now
        elapsedSeconds += dt * (if (reducedMotion) 0.45f else 1.0f)

        val tiltAlpha = 1f - exp(-dt * 7.5f)
        smoothTiltX += (targetTiltX - smoothTiltX) * tiltAlpha
        smoothTiltY += (targetTiltY - smoothTiltY) * tiltAlpha

        // Render the orb into the low-resolution FBO
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glViewport(0, 0, fboWidth, fboHeight)
        GLES30.glUseProgram(program)
        if (locResolution >= 0) GLES30.glUniform3f(locResolution, fboWidth.toFloat(), fboHeight.toFloat(), 1f)
        if (locTime >= 0) GLES30.glUniform1f(locTime, elapsedSeconds)
        if (locActive >= 0) GLES30.glUniform1f(locActive, targetActive.coerceIn(0f, 1f))
        if (locTint >= 0) GLES30.glUniform3f(locTint, tintR, tintG, tintB)
        if (locTiltX >= 0) GLES30.glUniform1f(locTiltX, smoothTiltX)
        if (locTiltY >= 0) GLES30.glUniform1f(locTiltY, smoothTiltY)
        if (locMarchSteps >= 0) GLES30.glUniform1i(locMarchSteps, effectiveMarchSteps())
        if (locFit >= 0) GLES30.glUniform1f(locFit, ORB_FIT)
        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)

        // Upscale to the screen with a linear blit (black stays exactly black)
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, fboId)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
        GLES30.glBlitFramebuffer(
            0, 0, fboWidth, fboHeight,
            0, 0, viewWidth, viewHeight,
            GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_LINEAR
        )
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun effectiveScale(): Float = (resolutionScale * quality).coerceIn(MIN_RESOLUTION_SCALE, 1.0f)
    private fun desiredW(): Int = max(64, (viewWidth * effectiveScale()).roundToInt())
    private fun desiredH(): Int = max(64, (viewHeight * effectiveScale()).roundToInt())
    private fun effectiveMarchSteps(): Int = (marchSteps * quality).roundToInt().coerceAtLeast(MIN_MARCH_STEPS)

    private fun runQualityGovernor(now: Long): Boolean {
        if (resetPerf) {
            resetPerf = false
            windowStartNs = now
            windowFrames = 0
            warmupUntilNs = now + WARMUP_NS
            lowStreak = 0
        }
        if (now < warmupUntilNs) {
            windowStartNs = now
            windowFrames = 0
            return true
        }
        windowFrames++
        val elapsed = now - windowStartNs
        if (elapsed < 1_000_000_000L) return true

        val fps = windowFrames * 1_000_000_000f / elapsed
        val cap = if (reducedMotion) FPS_CAP_REDUCED_MOTION else FPS_CAP
        windowStartNs = now
        windowFrames = 0

        if (fps < cap * 0.8f) {
            if (quality > MIN_QUALITY + 0.01f) {
                quality = max(MIN_QUALITY, quality * 0.75f)
                warmupUntilNs = now + 500_000_000L
                Log.w(TAG, "Low frame rate (%.1f fps); quality -> %.2f (scale %.2f, steps %d)"
                    .format(fps, quality, effectiveScale(), effectiveMarchSteps()))
            } else {
                lowStreak++
                if (fps < cap * 0.5f && lowStreak >= 3) {
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().putBoolean(KEY_TOO_SLOW, true).apply()
                    triggerFallback("Ring Orb too slow on this GPU even at minimum quality (%.1f fps).".format(fps))
                    return false
                }
            }
        } else {
            lowStreak = 0
        }
        return true
    }

    private fun allocateFbo(width: Int, height: Int) {
        deleteFbo()
        fboWidth = width
        fboHeight = height

        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        fboId = fbos[0]
        fboTexId = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexId)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, fboTexId, 0
        )
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            triggerFallback("Offscreen FBO incomplete (status=$status).")
        }
    }

    private fun deleteFbo() {
        if (fboId != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
            fboId = 0
        }
        if (fboTexId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(fboTexId), 0)
            fboTexId = 0
        }
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vertexSource, "RingOrb-vert")
        if (vs == 0) return 0
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragmentSource, "RingOrb-frag")
        if (fs == 0) {
            GLES30.glDeleteShader(vs)
            return 0
        }
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val link = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, link, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (link[0] == GLES20.GL_FALSE) {
            Log.e(TAG, "Program link error: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compile(type: Int, source: String, label: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == GLES20.GL_FALSE) {
            Log.e(TAG, "Shader compile error ($label): ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun loadAsset(path: String): String =
        context.assets.open(path).bufferedReader().use { it.readText() }

    private fun triggerFallback(reason: String) {
        if (failed) return
        failed = true
        Log.w(TAG, "Switching Ring Orb to Canvas fallback: $reason")
        onFallbackRequired(reason)
    }

    companion object {
        private const val TAG = "RingOrbRenderer"
        private const val ASSET_VERTEX = "shaders/fullscreen.vert"
        private const val ASSET_FRAGMENT = "shaders/ringorb.frag"
        private const val WARMUP_NS = 2_000_000_000L
        const val PREFS = "ring_orb"
        const val KEY_TOO_SLOW = "too_slow"

        // ---- Tunables (battery-first) ----
        const val DEFAULT_RESOLUTION_SCALE = 0.4f
        const val MIN_RESOLUTION_SCALE = 0.15f
        const val DEFAULT_MARCH_STEPS = 64
        const val MIN_MARCH_STEPS = 28
        const val MIN_QUALITY = 0.4f
        const val ORB_FIT = 1.3f            // >1 zooms out so the whole ring fits the screen's shorter side
        const val FPS_CAP = 30
        const val FPS_CAP_REDUCED_MOTION = 15
        const val FRAME_INTERVAL_NS = 1_000_000_000L / FPS_CAP
        const val FRAME_INTERVAL_REDUCED_NS = 1_000_000_000L / FPS_CAP_REDUCED_MOTION
    }
}
