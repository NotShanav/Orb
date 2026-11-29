package com.example.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class OrbPaletteMode(val displayName: String, val description: String) {
    DYNAMIC("Dynamic", "Cool astral orb on standby; ignites into molten ember when blocking is active"),
    WARM("Warm Ember", "Always glowing indigo, magenta, coral, and sunlit amber folds"),
    COOL("Cool Astral", "Always serene cobalt, orchid lavender, and luminous cyan folds")
}

enum class OrbRenderStyle(val displayName: String, val description: String) {
    FRACTURED("Fractured Orb", "Glass orb that cracks apart and re-forms (GPU shader, spectral colors)"),
    RING("Ring Orb", "A glowing core circled by 15 small spheres (GPU shader, lighter than Fractured)")
}

class AppSettingsRepository(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _blockedPackagesFlow = MutableStateFlow<Set<String>>(emptySet())
    val blockedPackagesFlow: StateFlow<Set<String>> = _blockedPackagesFlow.asStateFlow()

    private val _reducedMotionFlow = MutableStateFlow(false)
    val reducedMotionFlow: StateFlow<Boolean> = _reducedMotionFlow.asStateFlow()

    private val _isTimerEnabledFlow = MutableStateFlow(false)
    val isTimerEnabledFlow: StateFlow<Boolean> = _isTimerEnabledFlow.asStateFlow()

    private val _timerDurationSecondsFlow = MutableStateFlow(DEFAULT_TIMER_DURATION_SECONDS)
    val timerDurationSecondsFlow: StateFlow<Long> = _timerDurationSecondsFlow.asStateFlow()

    private val _isRigidModeFlow = MutableStateFlow(false)
    val isRigidModeFlow: StateFlow<Boolean> = _isRigidModeFlow.asStateFlow()

    private val _isIsolationActiveFlow = MutableStateFlow(false)
    val isIsolationActiveFlow: StateFlow<Boolean> = _isIsolationActiveFlow.asStateFlow()

    private val _orbModeFlow = MutableStateFlow(com.example.ui.orb.thinking.OrbMode.WAVE)
    val orbModeFlow: StateFlow<com.example.ui.orb.thinking.OrbMode> = _orbModeFlow.asStateFlow()

    private val _orbRenderStyleFlow = MutableStateFlow(OrbRenderStyle.FRACTURED)
    val orbRenderStyleFlow: StateFlow<OrbRenderStyle> = _orbRenderStyleFlow.asStateFlow()

    private val _orbPaletteModeFlow = MutableStateFlow(OrbPaletteMode.DYNAMIC)
    val orbPaletteModeFlow: StateFlow<OrbPaletteMode> = _orbPaletteModeFlow.asStateFlow()

    private val _orbGlowEnabledFlow = MutableStateFlow(true)
    val orbGlowEnabledFlow: StateFlow<Boolean> = _orbGlowEnabledFlow.asStateFlow()

    private val _orbGyroEnabledFlow = MutableStateFlow(true)
    val orbGyroEnabledFlow: StateFlow<Boolean> = _orbGyroEnabledFlow.asStateFlow()

    private val _remoteControlEnabledFlow = MutableStateFlow(false)
    val remoteControlEnabledFlow: StateFlow<Boolean> = _remoteControlEnabledFlow.asStateFlow()

    private val _remoteMasterKeyEnabledFlow = MutableStateFlow(false)
    val remoteMasterKeyEnabledFlow: StateFlow<Boolean> = _remoteMasterKeyEnabledFlow.asStateFlow()

    private val _remotePairingSecretFlow = MutableStateFlow("")
    val remotePairingSecretFlow: StateFlow<String> = _remotePairingSecretFlow.asStateFlow()

    private val _sessionExpiryEpochMsFlow = MutableStateFlow(0L)
    val sessionExpiryEpochMsFlow: StateFlow<Long> = _sessionExpiryEpochMsFlow.asStateFlow()

    init {
        initializeSettings()
    }

    private fun initializeSettings() {
        val isFirstRun = prefs.getBoolean(KEY_FIRST_RUN, true)
        val ownPackage = context.packageName

        val initialSet: Set<String>
        if (isFirstRun) {
            val defaultBlocked = mutableSetOf<String>()
            if (isPackageInstalled(WHATSAPP_PACKAGE)) {
                defaultBlocked.add(WHATSAPP_PACKAGE)
            }
            defaultBlocked.remove(ownPackage)
            prefs.edit()
                .putBoolean(KEY_FIRST_RUN, false)
                .putStringSet(KEY_BLOCKED_PACKAGES, defaultBlocked)
                .apply()
            initialSet = defaultBlocked
        } else {
            val stored = prefs.getStringSet(KEY_BLOCKED_PACKAGES, emptySet()) ?: emptySet()
            val filtered = stored.toMutableSet().apply { remove(ownPackage) }
            initialSet = filtered
        }

        _blockedPackagesFlow.value = initialSet
        _reducedMotionFlow.value = prefs.getBoolean(KEY_REDUCED_MOTION, false)
        _isTimerEnabledFlow.value = prefs.getBoolean(KEY_TIMER_ENABLED, false)
        _timerDurationSecondsFlow.value = prefs.getLong(KEY_TIMER_DURATION_SECONDS, DEFAULT_TIMER_DURATION_SECONDS)
        _isRigidModeFlow.value = prefs.getBoolean(KEY_RIGID_MODE_ENABLED, false)
        _isIsolationActiveFlow.value = prefs.getBoolean(KEY_IS_ISOLATION_ACTIVE, false)

        val savedModeName = prefs.getString(KEY_ORB_MODE, com.example.ui.orb.thinking.OrbMode.WAVE.name)
            ?: com.example.ui.orb.thinking.OrbMode.WAVE.name
        _orbModeFlow.value = try {
            com.example.ui.orb.thinking.OrbMode.valueOf(savedModeName)
        } catch (_: Exception) {
            com.example.ui.orb.thinking.OrbMode.WAVE
        }

        _orbRenderStyleFlow.value = try {
            OrbRenderStyle.valueOf(prefs.getString(KEY_ORB_RENDER_STYLE, OrbRenderStyle.FRACTURED.name) ?: OrbRenderStyle.FRACTURED.name)
        } catch (_: Exception) {
            OrbRenderStyle.FRACTURED
        }

        val savedPaletteName = prefs.getString(KEY_ORB_PALETTE_MODE, OrbPaletteMode.DYNAMIC.name)
            ?: OrbPaletteMode.DYNAMIC.name
        _orbPaletteModeFlow.value = try {
            OrbPaletteMode.valueOf(savedPaletteName)
        } catch (_: Exception) {
            OrbPaletteMode.DYNAMIC
        }

        _orbGlowEnabledFlow.value = prefs.getBoolean(KEY_ORB_GLOW_ENABLED, true)
        _orbGyroEnabledFlow.value = prefs.getBoolean(KEY_ORB_GYRO_ENABLED, true)
        _remoteControlEnabledFlow.value = prefs.getBoolean(KEY_REMOTE_CONTROL_ENABLED, false)
        _remoteMasterKeyEnabledFlow.value = prefs.getBoolean(KEY_REMOTE_MASTER_KEY_ENABLED, false)

        val storedSecret = prefs.getString(KEY_REMOTE_PAIRING_SECRET, null)
        _remotePairingSecretFlow.value = if (storedSecret.isNullOrBlank()) {
            generateAndPersistSecret()
        } else {
            storedSecret
        }

        val storedExpiry = prefs.getLong(KEY_SESSION_EXPIRY_MS, 0L)
        if (storedExpiry > System.currentTimeMillis()) {
            _sessionExpiryEpochMsFlow.value = storedExpiry
        } else if (storedExpiry != 0L) {
            // Expired while process was inactive
            prefs.edit().putLong(KEY_SESSION_EXPIRY_MS, 0L).apply()
            _sessionExpiryEpochMsFlow.value = 0L
        }
    }

    fun setPackageBlocked(packageName: String, shouldBlock: Boolean) {
        if (packageName == context.packageName) return // Never block self

        val current = _blockedPackagesFlow.value.toMutableSet()
        if (shouldBlock) {
            current.add(packageName)
        } else {
            current.remove(packageName)
        }
        val immutableSet = current.toSet()
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, immutableSet).apply()
        _blockedPackagesFlow.value = immutableSet
    }

    fun setAllPackages(packages: Set<String>) {
        val filtered = packages.filter { it != context.packageName }.toSet()
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, filtered).apply()
        _blockedPackagesFlow.value = filtered
    }

    fun setReducedMotion(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REDUCED_MOTION, enabled).apply()
        _reducedMotionFlow.value = enabled
    }

    fun setOrbMode(mode: com.example.ui.orb.thinking.OrbMode) {
        _orbModeFlow.value = mode
        prefs.edit().putString(KEY_ORB_MODE, mode.name).apply()
    }

    fun setOrbRenderStyle(style: OrbRenderStyle) {
        _orbRenderStyleFlow.value = style
        prefs.edit().putString(KEY_ORB_RENDER_STYLE, style.name).apply()
    }

    fun setOrbPaletteMode(mode: OrbPaletteMode) {
        _orbPaletteModeFlow.value = mode
        prefs.edit().putString(KEY_ORB_PALETTE_MODE, mode.name).apply()
    }

    fun setOrbGlowEnabled(enabled: Boolean) {
        _orbGlowEnabledFlow.value = enabled
        prefs.edit().putBoolean(KEY_ORB_GLOW_ENABLED, enabled).apply()
    }

    fun setOrbGyroEnabled(enabled: Boolean) {
        _orbGyroEnabledFlow.value = enabled
        prefs.edit().putBoolean(KEY_ORB_GYRO_ENABLED, enabled).apply()
    }

    fun setRemoteControlEnabled(enabled: Boolean) {
        _remoteControlEnabledFlow.value = enabled
        prefs.edit().putBoolean(KEY_REMOTE_CONTROL_ENABLED, enabled).apply()
    }

    fun setRemoteMasterKeyEnabled(enabled: Boolean) {
        _remoteMasterKeyEnabledFlow.value = enabled
        prefs.edit().putBoolean(KEY_REMOTE_MASTER_KEY_ENABLED, enabled).apply()
    }

    fun regenerateRemotePairingSecret(): String {
        val next = generateAndPersistSecret()
        _remotePairingSecretFlow.value = next
        return next
    }

    private fun generateAndPersistSecret(): String {
        val bytes = ByteArray(16)
        java.security.SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_REMOTE_PAIRING_SECRET, hex).apply()
        return hex
    }

    fun isCurrentlyRigidLocked(): Boolean {
        return _isRigidModeFlow.value && _isTimerEnabledFlow.value && _sessionExpiryEpochMsFlow.value > System.currentTimeMillis()
    }

    fun setTimerEnabled(enabled: Boolean): Boolean {
        if (isCurrentlyRigidLocked() && !enabled) {
            return false // Cannot disable while rigid locked
        }
        _isTimerEnabledFlow.value = enabled
        val editor = prefs.edit().putBoolean(KEY_TIMER_ENABLED, enabled)
        if (!enabled) {
            _isRigidModeFlow.value = false
            editor.putBoolean(KEY_RIGID_MODE_ENABLED, false)
        }
        editor.apply()
        return true
    }

    fun setTimerDurationSeconds(seconds: Long): Boolean {
        if (isCurrentlyRigidLocked()) {
            return false // Cannot alter duration while rigid locked
        }
        val clamped = seconds.coerceIn(5L, 86399L)
        _timerDurationSecondsFlow.value = clamped
        prefs.edit().putLong(KEY_TIMER_DURATION_SECONDS, clamped).apply()
        return true
    }

    fun setRigidModeEnabled(enabled: Boolean): Boolean {
        if (isCurrentlyRigidLocked() && !enabled) {
            return false // Cannot disable while rigid locked
        }
        if (enabled) {
            if (!_isTimerEnabledFlow.value || _timerDurationSecondsFlow.value <= 0) {
                return false // Rigid mode requires Timer to be enabled with positive duration
            }
        }
        _isRigidModeFlow.value = enabled
        prefs.edit().putBoolean(KEY_RIGID_MODE_ENABLED, enabled).apply()
        return true
    }

    fun startTimerSession(durationSeconds: Long) {
        val expiryMs = System.currentTimeMillis() + (durationSeconds * 1000L)
        _sessionExpiryEpochMsFlow.value = expiryMs
        prefs.edit().putLong(KEY_SESSION_EXPIRY_MS, expiryMs).apply()
    }

    fun clearTimerSession() {
        _sessionExpiryEpochMsFlow.value = 0L
        prefs.edit().putLong(KEY_SESSION_EXPIRY_MS, 0L).apply()
    }

    fun setIsolationActive(active: Boolean) {
        _isIsolationActiveFlow.value = active
        prefs.edit().putBoolean(KEY_IS_ISOLATION_ACTIVE, active).apply()
    }

    fun isIsolationActive(): Boolean {
        return _isIsolationActiveFlow.value || prefs.getBoolean(KEY_IS_ISOLATION_ACTIVE, false)
    }

    fun isPackageInstalled(packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    suspend fun getInstalledLaunchableApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfoList = pm.queryIntentActivities(intent, 0)
        val ownPackage = context.packageName
        val currentlyBlocked = _blockedPackagesFlow.value

        val apps = mutableListOf<AppInfo>()
        val seenPackages = mutableSetOf<String>()

        for (resolveInfo in resolveInfoList) {
            val pkg = resolveInfo.activityInfo.packageName
            if (pkg == ownPackage || seenPackages.contains(pkg)) continue
            seenPackages.add(pkg)

            val label = try {
                resolveInfo.loadLabel(pm).toString()
            } catch (_: Exception) {
                pkg
            }

            val iconBitmap = try {
                val drawable = resolveInfo.loadIcon(pm)
                drawableToImageBitmap(drawable)
            } catch (_: Exception) {
                null
            }

            val isSystem = (resolveInfo.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

            apps.add(
                AppInfo(
                    packageName = pkg,
                    appName = label,
                    icon = iconBitmap,
                    isSystemApp = isSystem,
                    isBlocked = currentlyBlocked.contains(pkg)
                )
            )
        }

        // Sort: blocked first, then alphabetically by app name
        apps.sortedWith(
            compareByDescending<AppInfo> { currentlyBlocked.contains(it.packageName) }
                .thenBy { it.appName.lowercase() }
        )
    }

    private fun drawableToImageBitmap(drawable: Drawable): ImageBitmap? {
        return try {
            if (drawable is BitmapDrawable && drawable.bitmap != null) {
                return drawable.bitmap.asImageBitmap()
            }
            val width = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 96
            val height = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 96
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val PREFS_NAME = "offline_orb_settings"
        const val KEY_FIRST_RUN = "is_first_run"
        const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        const val KEY_REDUCED_MOTION = "reduced_motion"
        const val KEY_TIMER_ENABLED = "timer_enabled"
        const val KEY_TIMER_DURATION_SECONDS = "timer_duration_seconds"
        const val KEY_RIGID_MODE_ENABLED = "rigid_mode_enabled"
        const val KEY_SESSION_EXPIRY_MS = "session_expiry_ms"
        const val KEY_IS_ISOLATION_ACTIVE = "is_isolation_active"
        const val KEY_ORB_MODE = "orb_mode"
        const val KEY_ORB_RENDER_STYLE = "orb_render_style"
        const val KEY_ORB_PALETTE_MODE = "orb_palette_mode"
        const val KEY_ORB_GLOW_ENABLED = "orb_glow_enabled"
        const val KEY_ORB_GYRO_ENABLED = "orb_gyro_enabled"
        const val KEY_REMOTE_CONTROL_ENABLED = "remote_control_enabled"
        const val KEY_REMOTE_MASTER_KEY_ENABLED = "remote_master_key_enabled"
        const val KEY_REMOTE_PAIRING_SECRET = "remote_pairing_secret"
        const val DEFAULT_TIMER_DURATION_SECONDS = 1800L // 30 minutes default
        const val WHATSAPP_PACKAGE = "com.whatsapp"

        @Volatile
        private var instance: AppSettingsRepository? = null

        fun getInstance(context: Context): AppSettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: AppSettingsRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
