package com.example.ui.orb

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Two-pass OpenGL ES 3.0 renderer porting Shadertoy "Fractured Orb":
 *   Pass 1 (Buffer A): Offscreen FBO (RGBA16F preferred via EXT_color_buffer_half_float,
 *                      RGBA8 fallback) sampling a 256x256 RGBA8 noise texture as iChannel0.
 *   Pass 2 (Image):    Full-resolution screen composite sampling Buffer A output as iChannel0
 *                      with bokeh depth-of-field, filmic tonemapping, and post-tonemap uActive tint.
 */
class FracturedOrbRenderer(
    private val context: Context,
    resolutionScale: Float = DEFAULT_RESOLUTION_SCALE,
    maxBlurSize: Float = DEFAULT_MAX_BLUR_SIZE,
    marchSteps: Int = DEFAULT_MARCH_STEPS,
    private val onFallbackRequired: (reason: String) -> Unit,
    private val onPrecisionWarning: (message: String) -> Unit = {}
) : GLSurfaceView.Renderer {

    @Volatile
    var targetActive: Float = 0f

    @Volatile
    var targetTiltX: Float = 0f

    @Volatile
    var targetTiltY: Float = 0f

    @Volatile
    var tintR: Float = 1.0f

    @Volatile
    var tintG: Float = 0.25f

    @Volatile
    var tintB: Float = 0.1f

    @Volatile
    var resolutionScale: Float = resolutionScale.coerceIn(MIN_RESOLUTION_SCALE, 1.0f)

    @Volatile
    var maxBlurSize: Float = maxBlurSize.coerceIn(0f, 20f)

    @Volatile
    var marchSteps: Int = marchSteps.coerceIn(24, 300)

    @Volatile
    var reducedMotion: Boolean = false

    @Volatile
    var isHalfFloatFbo: Boolean = false
        private set

    private var vaoId: Int = 0
    private var noiseTexId: Int = 0
    private var fboId: Int = 0
    private var fboTexId: Int = 0

    private var bufferAProgram: Int = 0
    private var imageProgram: Int = 0

    // Buffer A uniform locations
    private var locBufResolution: Int = -1
    private var locBufTime: Int = -1
    private var locBufFrame: Int = -1
    private var locBufChannel0: Int = -1
    private var locBufChannelRes0: Int = -1
    private var locBufTiltX: Int = -1
    private var locBufTiltY: Int = -1
    private var locBufMarchSteps: Int = -1
    private var locBufFit: Int = -1

    // Image pass uniform locations
    private var locImgResolution: Int = -1
    private var locImgChannel0: Int = -1
    private var locImgMaxBlurSize: Int = -1
    private var locImgActive: Int = -1
    private var locImgTint: Int = -1

    private var viewWidth: Int = 0
    private var viewHeight: Int = 0
    private var fboWidth: Int = 0
    private var fboHeight: Int = 0

    private var lastFrameNanos: Long = 0L
    private var elapsedSeconds: Float = 0f
    private var frameCount: Int = 0
    private var smoothTiltX: Float = 0f
    private var smoothTiltY: Float = 0f
    private var initialized: Boolean = false
    private var failed: Boolean = false

    // ---- Adaptive quality governor (GL thread only, except resetPerf) ----
    private var quality: Float = 1f
    private var windowStartNs: Long = 0L
    private var windowFrames: Int = 0
    private var warmupUntilNs: Long = 0L
    private var lowStreak: Int = 0

    @Volatile
    private var resetPerf: Boolean = true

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

        val versionStr = GLES30.glGetString(GLES30.GL_VERSION).orEmpty()
        if (!isOpenGlEs3Supported(versionStr)) {
            triggerFallback("OpenGL ES 3.0 is unavailable ($versionStr).")
            return
        }

        val hwPerf = ENABLE_HW_PROFILE && detectHighEndHardware()
        val headerDefines = buildString {
            append("#define HW_PERFORMANCE ").append(if (hwPerf) 1 else 0).append('\n')
            append("#define DARK_MODE 1\n")
        }

        try {
            val vertSrc = loadAssetText(ASSET_VERTEX)
            val bufFragSrc = injectDefinesAfterVersion(loadAssetText(ASSET_BUFFER_A), headerDefines)
            val imgFragSrc = injectDefinesAfterVersion(loadAssetText(ASSET_IMAGE), headerDefines)

            bufferAProgram = createProgram(vertSrc, bufFragSrc, "BufferA")
            imageProgram = createProgram(vertSrc, imgFragSrc, "Image")
            if (bufferAProgram == 0 || imageProgram == 0) {
                triggerFallback("Failed to compile Fractured Orb GLSL shaders.")
                return
            }

            cacheUniformLocations()
            createVao()
            createNoiseTexture()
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
        allocateOffscreenFbo(desiredFboWidth(), desiredFboHeight())
    }

    override fun onDrawFrame(gl: GL10?) {
        if (failed || !initialized || fboId == 0 || viewWidth <= 0 || viewHeight <= 0) {
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }

        val now = System.nanoTime()
        if (!runQualityGovernor(now)) return

        // Resize the offscreen buffer if the effective scale changed (governor or caller)
        val wantW = desiredFboWidth()
        val wantH = desiredFboHeight()
        if (wantW != fboWidth || wantH != fboHeight) {
            allocateOffscreenFbo(wantW, wantH)
            if (failed || fboId == 0) return
        }

        val dt = if (lastFrameNanos != 0L) {
            ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
        } else {
            0.033f
        }
        lastFrameNanos = now

        val speedScale = if (reducedMotion) 0.45f else 1.0f
        elapsedSeconds += dt * speedScale

        val tiltAlpha = 1f - exp(-dt * 7.5f)
        smoothTiltX += (targetTiltX - smoothTiltX) * tiltAlpha
        smoothTiltY += (targetTiltY - smoothTiltY) * tiltAlpha

        // Pass 1: Buffer A -> Offscreen scaled FBO
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glViewport(0, 0, fboWidth, fboHeight)
        GLES30.glUseProgram(bufferAProgram)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, noiseTexId)
        if (locBufChannel0 >= 0) GLES30.glUniform1i(locBufChannel0, 0)
        if (locBufChannelRes0 >= 0) GLES30.glUniform3f(locBufChannelRes0, NOISE_SIZE.toFloat(), NOISE_SIZE.toFloat(), 1f)
        if (locBufResolution >= 0) GLES30.glUniform3f(locBufResolution, fboWidth.toFloat(), fboHeight.toFloat(), 1f)
        if (locBufTime >= 0) GLES30.glUniform1f(locBufTime, elapsedSeconds)
        if (locBufFrame >= 0) GLES30.glUniform1i(locBufFrame, frameCount)
        if (locBufTiltX >= 0) GLES30.glUniform1f(locBufTiltX, smoothTiltX)
        if (locBufTiltY >= 0) GLES30.glUniform1f(locBufTiltY, smoothTiltY)
        if (locBufMarchSteps >= 0) GLES30.glUniform1i(locBufMarchSteps, effectiveMarchSteps())
        if (locBufFit >= 0) GLES30.glUniform1f(locBufFit, ORB_FIT)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // Pass 2: Image pass (DoF + Tonemap + Active Remap) -> Default screen framebuffer
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glUseProgram(imageProgram)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexId)
        if (locImgChannel0 >= 0) GLES30.glUniform1i(locImgChannel0, 0)
        if (locImgResolution >= 0) GLES30.glUniform3f(locImgResolution, viewWidth.toFloat(), viewHeight.toFloat(), 1f)
        if (locImgMaxBlurSize >= 0) GLES30.glUniform1f(locImgMaxBlurSize, maxBlurSize)
        if (locImgActive >= 0) GLES30.glUniform1f(locImgActive, targetActive.coerceIn(0f, 1f))
        if (locImgTint >= 0) GLES30.glUniform3f(locImgTint, tintR, tintG, tintB)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)

        frameCount++
    }

    private fun effectiveScale(): Float =
        (resolutionScale * quality).coerceIn(MIN_RESOLUTION_SCALE, 1.0f)

    private fun desiredFboWidth(): Int = max(64, (viewWidth * effectiveScale()).roundToInt())

    private fun desiredFboHeight(): Int = max(64, (viewHeight * effectiveScale()).roundToInt())

    private fun effectiveMarchSteps(): Int =
        (marchSteps * quality).roundToInt().coerceAtLeast(MIN_MARCH_STEPS)

    /**
     * Keeps a heavy shader from starving the phone: when the real frame rate falls well below
     * the cap, lower the render scale and march steps step by step. If even the minimum quality
     * can't keep up, give up on the shader and switch to the Canvas orb (remembered across launches).
     * Returns false when the renderer has just switched to fallback.
     */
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
                    triggerFallback("Shader too slow on this GPU even at minimum quality (%.1f fps).".format(fps))
                    return false
                }
            }
        } else {
            lowStreak = 0
        }
        return true
    }

    private fun allocateOffscreenFbo(width: Int, height: Int) {
        deleteFbo()

        fboWidth = width
        fboHeight = height

        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        fboId = fbos[0]
        fboTexId = texs[0]

        val supportsHalfFloat = hasColorBufferHalfFloatExtension()
        var complete = false

        if (supportsHalfFloat) {
            complete = trySetupFboAttachment(
                width = width,
                height = height,
                internalFormat = GLES30.GL_RGBA16F,
                type = GLES30.GL_HALF_FLOAT
            )
            if (complete) {
                isHalfFloatFbo = true
                return
            }
        }

        // Visible-quality fallback warning when RGBA16F / EXT_color_buffer_half_float is unavailable
        val warningMsg =
            "EXT_color_buffer_half_float unavailable; falling back to RGBA8 offscreen FBO (HDR highlights and DoF depth gradients may lose precision)."
        Log.w(TAG, warningMsg)
        onPrecisionWarning(warningMsg)
        isHalfFloatFbo = false

        complete = trySetupFboAttachment(
            width = width,
            height = height,
            internalFormat = GLES30.GL_RGBA8,
            type = GLES30.GL_UNSIGNED_BYTE
        )
        if (!complete) {
            triggerFallback("Offscreen FBO allocation failed for both RGBA16F and RGBA8.")
        }
    }

    private fun trySetupFboAttachment(
        width: Int,
        height: Int,
        internalFormat: Int,
        type: Int
    ): Boolean {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexId)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            internalFormat,
            width,
            height,
            0,
            GLES30.GL_RGBA,
            type,
            null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER,
            GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D,
            fboTexId,
            0
        )

        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return status == GLES30.GL_FRAMEBUFFER_COMPLETE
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

    private fun createNoiseTexture() {
        val pixels = ByteArray(NOISE_SIZE * NOISE_SIZE * 4)
        Random(0x4F52424C).nextBytes(pixels)
        val buffer = ByteBuffer.allocateDirect(pixels.size)
            .order(ByteOrder.nativeOrder())
            .apply {
                put(pixels)
                position(0)
            }

        val texs = IntArray(1)
        GLES30.glGenTextures(1, texs, 0)
        noiseTexId = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, noiseTexId)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            NOISE_SIZE,
            NOISE_SIZE,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            buffer
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun createVao() {
        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        vaoId = vaos[0]
    }

    private fun cacheUniformLocations() {
        locBufResolution = GLES30.glGetUniformLocation(bufferAProgram, "iResolution")
        locBufTime = GLES30.glGetUniformLocation(bufferAProgram, "iTime")
        locBufFrame = GLES30.glGetUniformLocation(bufferAProgram, "iFrame")
        locBufChannel0 = GLES30.glGetUniformLocation(bufferAProgram, "iChannel0")
        locBufChannelRes0 = GLES30.glGetUniformLocation(bufferAProgram, "iChannelResolution[0]")
        locBufTiltX = GLES30.glGetUniformLocation(bufferAProgram, "uTiltX")
        locBufTiltY = GLES30.glGetUniformLocation(bufferAProgram, "uTiltY")
        locBufMarchSteps = GLES30.glGetUniformLocation(bufferAProgram, "uMarchSteps")
        locBufFit = GLES30.glGetUniformLocation(bufferAProgram, "uFit")

        locImgResolution = GLES30.glGetUniformLocation(imageProgram, "iResolution")
        locImgChannel0 = GLES30.glGetUniformLocation(imageProgram, "iChannel0")
        locImgMaxBlurSize = GLES30.glGetUniformLocation(imageProgram, "uMaxBlurSize")
        locImgActive = GLES30.glGetUniformLocation(imageProgram, "uActive")
        locImgTint = GLES30.glGetUniformLocation(imageProgram, "uTint")
    }

    private fun createProgram(vertexSource: String, fragmentSource: String, label: String): Int {
        val vertShader = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource, "$label-vert")
        if (vertShader == 0) return 0
        val fragShader = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource, "$label-frag")
        if (fragShader == 0) {
            GLES30.glDeleteShader(vertShader)
            return 0
        }

        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vertShader)
        GLES30.glAttachShader(program, fragShader)
        GLES30.glLinkProgram(program)

        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
        GLES30.glDeleteShader(vertShader)
        GLES30.glDeleteShader(fragShader)

        if (linkStatus[0] == GLES20.GL_FALSE) {
            val info = GLES30.glGetProgramInfoLog(program)
            Log.e(TAG, "Program link error ($label): $info")
            GLES30.glDeleteProgram(program)
            return 0
        }
        return program
    }

    private fun compileShader(type: Int, source: String, label: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == GLES20.GL_FALSE) {
            val info = GLES30.glGetShaderInfoLog(shader)
            Log.e(TAG, "Shader compile error ($label): $info")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun hasColorBufferHalfFloatExtension(): Boolean {
        val extString = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        if (extString.contains("EXT_color_buffer_half_float") || extString.contains("EXT_color_buffer_float")) {
            return true
        }
        val numExt = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_NUM_EXTENSIONS, numExt, 0)
        for (i in 0 until numExt[0]) {
            val name = GLES30.glGetStringi(GLES30.GL_EXTENSIONS, i).orEmpty()
            if (name.contains("EXT_color_buffer_half_float") || name.contains("EXT_color_buffer_float")) {
                return true
            }
        }
        return false
    }

    private fun detectHighEndHardware(): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val totalRamGb = memInfo.totalMem / (1024L * 1024L * 1024L)
            val isLowRam = am?.isLowRamDevice ?: false
            val cores = Runtime.getRuntime().availableProcessors()
            !isLowRam && cores >= 6 && totalRamGb >= 4L
        } catch (_: Exception) {
            false
        }
    }

    private fun isOpenGlEs3Supported(versionString: String): Boolean {
        if (versionString.contains("OpenGL ES 3.")) return true
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = am?.deviceConfigurationInfo
        return (info?.reqGlEsVersion ?: 0) >= 0x30000
    }

    private fun loadAssetText(assetPath: String): String {
        return context.assets.open(assetPath).bufferedReader().use { it.readText() }
    }

    private fun injectDefinesAfterVersion(source: String, defines: String): String {
        val lines = source.lines()
        if (lines.isNotEmpty() && lines[0].trimStart().startsWith("#version")) {
            return buildString {
                append(lines[0]).append('\n')
                append(defines)
                for (i in 1 until lines.size) {
                    append(lines[i]).append('\n')
                }
            }
        }
        return "$defines\n$source"
    }

    private fun triggerFallback(reason: String) {
        if (failed) return
        failed = true
        Log.w(TAG, "Switching FracturedOrb to Canvas fallback: $reason")
        onFallbackRequired(reason)
    }

    companion object {
        private const val TAG = "FracturedOrbRenderer"
        private const val NOISE_SIZE = 256
        private const val WARMUP_NS = 2_000_000_000L
        const val PREFS = "fractured_orb"
        const val KEY_TOO_SLOW = "too_slow"
        private const val ASSET_VERTEX = "shaders/fullscreen.vert"
        private const val ASSET_BUFFER_A = "shaders/bufferA.frag"
        private const val ASSET_IMAGE = "shaders/image.frag"

        // ---- Tunables (LITE profile, battery-first). Everything perf-related lives here. ----
        const val DEFAULT_RESOLUTION_SCALE = 0.3f   // Buffer A renders at this fraction, upscaled in pass 2
        const val MIN_RESOLUTION_SCALE = 0.15f      // floor, also used by the adaptive governor
        const val DEFAULT_MAX_BLUR_SIZE = 3.0f      // DoF radius cap (desktop original: 10)
        const val DEFAULT_MARCH_STEPS = 64          // raymarch step cap (shader clamps to 16..300)
        const val MIN_MARCH_STEPS = 28
        const val MIN_QUALITY = 0.4f                // governor floor (multiplies scale and steps)
        const val ENABLE_HW_PROFILE = false         // true = high-end devices get 3 dispersion / 4 bounces (heavier)
        // Zoom-out so the whole orb incl. exploding fragments fits any screen (shorter side based).
        // Raise to make the orb smaller on screen, lower to make it bigger (1.0 = old size, clipped on phones).
        const val ORB_FIT = 1.4f
        const val FPS_CAP = 24                      // normal frame cap
        const val FPS_CAP_REDUCED_MOTION = 15       // used when Reduced Motion is on
        // MAX_DISPERSE / MAX_BOUNCE: see top of assets/shaders/bufferA.frag (LITE 2/3, HW 3/4)
        // ------------------------------------------------------------------------------------
        const val FRAME_INTERVAL_NS = 1_000_000_000L / FPS_CAP
        const val FRAME_INTERVAL_REDUCED_NS = 1_000_000_000L / FPS_CAP_REDUCED_MOTION
    }
}
