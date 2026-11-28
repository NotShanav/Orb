package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppSettingsRepository
import com.example.vpn.OrbVpnController
import com.example.vpn.VpnStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun testAppNameResource() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Offline Orb", appName)
    }

    @Test
    fun testSettingsRepository_neverAllowsSelfPackage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppSettingsRepository(context)

        repo.setPackageBlocked(context.packageName, true)
        val blocked = repo.blockedPackagesFlow.value
        assertFalse(blocked.contains(context.packageName))
    }

    @Test
    fun testSettingsRepository_togglePackage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppSettingsRepository(context)

        repo.setPackageBlocked("com.whatsapp", true)
        assertTrue(repo.blockedPackagesFlow.value.contains("com.whatsapp"))

        repo.setPackageBlocked("com.whatsapp", false)
        assertFalse(repo.blockedPackagesFlow.value.contains("com.whatsapp"))
    }

    @Test
    fun testOrbVpnController_emptyPackagesDoesNotStart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        OrbVpnController.setStatus(VpnStatus.Disconnected)

        OrbVpnController.startVpn(context, emptySet())
        assertTrue(OrbVpnController.status.value is VpnStatus.Error)
    }

    @Test
    fun testOrbVpnController_statusTransitions() {
        OrbVpnController.setStatus(VpnStatus.Disconnected)
        assertEquals(VpnStatus.Disconnected, OrbVpnController.status.value)

        OrbVpnController.setStatus(VpnStatus.Connecting)
        assertEquals(VpnStatus.Connecting, OrbVpnController.status.value)

        val active = VpnStatus.Active(1, setOf("com.whatsapp"))
        OrbVpnController.setStatus(active)
        assertEquals(active, OrbVpnController.status.value)
        assertTrue(OrbVpnController.status.value.isActive)
    }

    @Test
    fun testDeviceTiltSensorLifecycle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sensor = com.example.sensor.DeviceTiltSensor(context)
        assertEquals(0f, sensor.tiltFlow.value.tiltX, 0.001f)
        assertEquals(0f, sensor.tiltFlow.value.tiltY, 0.001f)

        // Verifies startListening and stopListening operate safely without crash
        sensor.startListening()
        sensor.stopListening()
        assertEquals(0f, sensor.tiltFlow.value.tiltX, 0.001f)
        assertEquals(0f, sensor.tiltFlow.value.tiltY, 0.001f)
    }

    @Test
    fun testTimerRepository_defaultsAndBounds() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppSettingsRepository(context)

        assertEquals(1800L, repo.timerDurationSecondsFlow.value)
        assertFalse(repo.isTimerEnabledFlow.value)
        assertFalse(repo.isRigidModeFlow.value)

        // Clamping check: below minimum (5s)
        repo.setTimerDurationSeconds(2L)
        assertEquals(5L, repo.timerDurationSecondsFlow.value)

        // Clamping check: above maximum (86399s)
        repo.setTimerDurationSeconds(100_000L)
        assertEquals(86399L, repo.timerDurationSecondsFlow.value)

        // Valid assignment
        repo.setTimerDurationSeconds(3600L)
        assertEquals(3600L, repo.timerDurationSecondsFlow.value)
    }

    @Test
    fun testRigidMode_cannotEnableWithoutTimer() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppSettingsRepository(context)

        repo.setTimerEnabled(false)
        val enabledResult = repo.setRigidModeEnabled(true)
        assertFalse("Rigid mode must not be enabled when timer is off", enabledResult)
        assertFalse(repo.isRigidModeFlow.value)

        // Turn timer ON, then rigid mode should succeed
        repo.setTimerEnabled(true)
        val successResult = repo.setRigidModeEnabled(true)
        assertTrue("Rigid mode should enable when timer is active", successResult)
        assertTrue(repo.isRigidModeFlow.value)

        // Turning timer OFF should also disable rigid mode
        repo.setTimerEnabled(false)
        assertFalse(repo.isTimerEnabledFlow.value)
        assertFalse(repo.isRigidModeFlow.value)
    }

    @Test
    fun testRigidModeLock_preventsManualStopUntilExpiredOrForced() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppSettingsRepository.getInstance(context)

        repo.setTimerEnabled(true)
        repo.setRigidModeEnabled(true)
        repo.startTimerSession(1800L)

        OrbVpnController.setStatus(VpnStatus.Active(1, setOf("com.whatsapp")))
        assertTrue(OrbVpnController.isRigidLocked(context))

        // Normal manual stop must be rejected while rigidly locked
        val stopped = OrbVpnController.stopVpn(context, force = false)
        assertFalse("Manual stop must be rejected while rigid locked", stopped)
        assertTrue(OrbVpnController.status.value is VpnStatus.Active)

        // Forced stop (e.g. system or timer expiry) must succeed
        val forceStopped = OrbVpnController.stopVpn(context, force = true)
        assertTrue("Forced stop must be allowed", forceStopped)

        // Clearing session releases the lock
        repo.clearTimerSession()
        assertFalse(OrbVpnController.isRigidLocked(context))
    }

    @Test
    fun testTimerSession_persistenceAcrossRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = AppSettingsRepository(context)

        repo1.setTimerEnabled(true)
        repo1.setTimerDurationSeconds(2400L)
        repo1.setRigidModeEnabled(true)
        repo1.startTimerSession(2400L)
        val expiryMs = repo1.sessionExpiryEpochMsFlow.value
        assertTrue(expiryMs > System.currentTimeMillis())

        // Recreate repository as on app restart or activity recreation
        val repo2 = AppSettingsRepository(context)
        assertTrue(repo2.isTimerEnabledFlow.value)
        assertEquals(2400L, repo2.timerDurationSecondsFlow.value)
        assertTrue(repo2.isRigidModeFlow.value)
        assertEquals(expiryMs, repo2.sessionExpiryEpochMsFlow.value)
        assertTrue(repo2.isCurrentlyRigidLocked())

        // Clean up
        repo2.clearTimerSession()
        assertFalse(repo2.isCurrentlyRigidLocked())
    }

    @Test
    fun testTimerDuration_persistenceFor3Hours30Minutes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = AppSettingsRepository(context)

        // 3 hours, 30 minutes = 3 * 3600 + 30 * 60 = 12600 seconds
        val threeHoursThirtyMinSec = (3 * 3600) + (30 * 60L)
        repo1.setTimerDurationSeconds(threeHoursThirtyMinSec)
        assertEquals(12600L, repo1.timerDurationSecondsFlow.value)

        // Simulate returning to the app or navigating away and back:
        // A fresh or re-queried repository must load the persisted 12600L and not reset to 1800L
        val repo2 = AppSettingsRepository(context)
        assertEquals(12600L, repo2.timerDurationSecondsFlow.value)
    }

    @Test
    fun testNotificationSuppression_shouldSuppressOnlySelectedApps() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ownPackage = context.packageName
        val selectedApps = setOf("com.whatsapp", "com.instagram.android")

        // 1. Selected app must be suppressed
        assertTrue(
            com.example.notification.OrbNotificationListenerService.shouldSuppress(
                "com.whatsapp",
                selectedApps,
                ownPackage
            )
        )
        assertTrue(
            com.example.notification.OrbNotificationListenerService.shouldSuppress(
                "com.instagram.android",
                selectedApps,
                ownPackage
            )
        )

        // 2. Unselected apps must NOT be suppressed
        assertFalse(
            com.example.notification.OrbNotificationListenerService.shouldSuppress(
                "com.google.android.youtube",
                selectedApps,
                ownPackage
            )
        )
        assertFalse(
            com.example.notification.OrbNotificationListenerService.shouldSuppress(
                "com.android.chrome",
                selectedApps,
                ownPackage
            )
        )

        // 3. Own package (Offline Orb) must NEVER be suppressed
        assertFalse(
            com.example.notification.OrbNotificationListenerService.shouldSuppress(
                ownPackage,
                selectedApps,
                ownPackage
            )
        )

        // 4. Null and blank packages must not be suppressed
        assertFalse(
            com.example.notification.OrbNotificationListenerService.shouldSuppress(
                null,
                selectedApps,
                ownPackage
            )
        )
        assertFalse(
            com.example.notification.OrbNotificationListenerService.shouldSuppress(
                "",
                selectedApps,
                ownPackage
            )
        )
        assertFalse(
            com.example.notification.OrbNotificationListenerService.shouldSuppress(
                "   ",
                selectedApps,
                ownPackage
            )
        )
    }

    @Test
    fun testNotificationSuppression_dynamicPackageToggle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppSettingsRepository.getInstance(context)
        val ownPackage = context.packageName

        // Initially add WhatsApp
        repo.setPackageBlocked("com.whatsapp", true)
        var blocked = repo.blockedPackagesFlow.value
        assertTrue(com.example.notification.OrbNotificationListenerService.shouldSuppress("com.whatsapp", blocked, ownPackage))

        // Deselect WhatsApp
        repo.setPackageBlocked("com.whatsapp", false)
        blocked = repo.blockedPackagesFlow.value
        assertFalse(com.example.notification.OrbNotificationListenerService.shouldSuppress("com.whatsapp", blocked, ownPackage))
    }

    @Test
    fun testNotificationAccessCheck_runsSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Ensure isNotificationAccessGranted executes safely without exceptions
        val hasAccess = com.example.notification.OrbNotificationListenerService.isNotificationAccessGranted(context)
        // In Robolectric test runner default environment without settings configured, it should return false
        assertFalse(hasAccess)
    }

    @Test
    fun testIsolationActivePersistence() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = AppSettingsRepository(context)
        assertFalse(repo1.isIsolationActive())

        repo1.setIsolationActive(true)
        assertTrue(repo1.isIsolationActive())
        assertTrue(repo1.isIsolationActiveFlow.value)

        // Recreate repository as on background restart
        val repo2 = AppSettingsRepository(context)
        assertTrue(repo2.isIsolationActive())
        assertTrue(repo2.isIsolationActiveFlow.value)

        repo2.setIsolationActive(false)
        assertFalse(repo2.isIsolationActive())
    }

    @Test
    fun testNotificationListenerWatchdog_runsSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Ensure triggerRebind and ensureConnected run without throwing
        com.example.notification.OrbNotificationListenerService.triggerRebind(context)
        com.example.notification.OrbNotificationListenerService.ensureConnected(context)
    }

    @Test
    fun testThinkingOrbGenerators_allModesProduceDots() {
        val size = 300f
        val timeSec = 1.5f

        // Power symbol dormant frame
        val dormantFrame = com.example.ui.orb.thinking.ThinkingOrbGenerators.framePowerSymbol(
            size = size,
            t = timeSec,
            pulseProgress = 0.5f,
            tiltX = 0f,
            tiltY = 0f
        )
        assertTrue("Power symbol must generate dots", dormantFrame.dots.isNotEmpty())

        // Test all active modes
        for (mode in com.example.ui.orb.thinking.OrbMode.values()) {
            val frame = com.example.ui.orb.thinking.ThinkingOrbGenerators.buildActiveFrame(
                mode = mode,
                size = size,
                t = timeSec,
                yawOffset = 0.1f,
                tiltOffset = -0.1f
            )
            assertTrue("Mode ${mode.name} must generate dots", frame.dots.isNotEmpty())
            assertTrue("Mode ${mode.name} must have valid dot coordinates", frame.dots.all { it.x.isFinite() && it.y.isFinite() && it.r > 0f })
        }
    }

    @Test
    fun testSettingsRepository_orbModePersistence() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = AppSettingsRepository(context)

        // Default should be WAVE
        assertEquals(com.example.ui.orb.thinking.OrbMode.WAVE, repo1.orbModeFlow.value)

        // Change mode to BRAID
        repo1.setOrbMode(com.example.ui.orb.thinking.OrbMode.BRAID)
        assertEquals(com.example.ui.orb.thinking.OrbMode.BRAID, repo1.orbModeFlow.value)

        // Recreate repository to verify persistent SharedPreferences storage
        val repo2 = AppSettingsRepository(context)
        assertEquals(com.example.ui.orb.thinking.OrbMode.BRAID, repo2.orbModeFlow.value)
    }

    @Test
    fun testFluidDotOrb_fluidMathAndPalettes() {
        // Validate fluid deformation function returns continuous finite numbers
        val disp1 = com.example.ui.orb.fluid(0f, 1f, 0f, 0f)
        assertTrue(disp1.isFinite())

        val disp2 = com.example.ui.orb.fluid(0.5f, -0.3f, 0.8f, 1.2f)
        assertTrue(disp2.isFinite())

        // Palettes must be populated with at least 5 stops
        assertTrue(com.example.ui.orb.CoolPalette.size >= 5)
        assertTrue(com.example.ui.orb.WarmPalette.size >= 5)
    }

    @Test
    fun testSettingsRepository_orbPaletteModePersistence() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = AppSettingsRepository(context)

        // Default should be DYNAMIC
        assertEquals(com.example.data.OrbPaletteMode.DYNAMIC, repo1.orbPaletteModeFlow.value)

        // Change to WARM and verify persistence across repository recreation
        repo1.setOrbPaletteMode(com.example.data.OrbPaletteMode.WARM)
        assertEquals(com.example.data.OrbPaletteMode.WARM, repo1.orbPaletteModeFlow.value)

        val repo2 = AppSettingsRepository(context)
        assertEquals(com.example.data.OrbPaletteMode.WARM, repo2.orbPaletteModeFlow.value)
    }

    @Test
    fun testFluidDotOrb_boundedCoherentGeometry() {
        // Sample across unit sphere directions and times to ensure displacement never inverts geometry
        for (i in 0..12) {
            val theta = (Math.PI * i / 12.0).toFloat()
            val st = kotlin.math.sin(theta)
            val ct = kotlin.math.cos(theta)
            for (j in 0..12) {
                val phi = (2.0 * Math.PI * j / 12.0).toFloat()
                val x = st * kotlin.math.cos(phi)
                val y = ct
                val z = st * kotlin.math.sin(phi)
                val disp = com.example.ui.orb.fluid(x, y, z, i * 0.7f)
                assertTrue("Displacement must be finite", disp.isFinite())
                assertTrue("Displacement must remain bounded to avoid self-intersection", kotlin.math.abs(disp) <= 0.60f)
            }
        }
    }

    @Test
    fun testSettingsRepository_orbSupportTogglesAndQuickSettingsSync() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = AppSettingsRepository(context)

        assertTrue(repo1.orbGlowEnabledFlow.value)
        assertTrue(repo1.orbGyroEnabledFlow.value)

        repo1.setOrbGlowEnabled(false)
        repo1.setOrbGyroEnabled(false)

        val repo2 = AppSettingsRepository(context)
        assertFalse(repo2.orbGlowEnabledFlow.value)
        assertFalse(repo2.orbGyroEnabledFlow.value)

        // Ensure Quick Settings tile sync call handles test environment safely
        com.example.quicksettings.OrbQuickSettingsTileService.requestSync(context)
    }
}
