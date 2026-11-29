# Offline Orb

**A high-precision, privacy-first Android application for selective per-app internet isolation and notification suppression, featuring an honest 3D procedural thought-orb interface rendered on pure AMOLED black.**

---

## 1. Product Overview & Core Value Proposition

In the modern mobile landscape, focus and digital peace are often disrupted by messaging apps (e.g., WhatsApp, Telegram, Instagram) sending continuous streams of notifications and background network pings. Standard Android "Do Not Disturb" modes silence sounds but still let apps sync data, and airplane mode cuts off the entire phone from the internet.

**Offline Orb** solves this problem cleanly without root access, external servers, or compromise:
- **Surgical Per-App Network Sinking:** Routes network traffic *only* for specifically selected apps into a local device-only packet sink (`10.128.0.2`), dropping their packets instantly without sending a single byte outside the device. Unselected apps (e.g., Spotify, Chrome, YouTube, work tools) stay completely connected at full speed.
- **Synchronized Notification Suppression:** Uses Android's native `NotificationListenerService` to immediately intercept and dismiss incoming notifications from isolated apps (including tricky WhatsApp "You may have new messages" stubs) the millisecond they appear, keeping your notification shade clean.
- **Zero-Network, Local-Only Architecture:** Offline Orb contains zero analytics, zero external API endpoints, zero tracking SDKs, and zero cloud backends. All data and preferences remain strictly on your local device.
- **Timed Isolation & Rigid Mode:** Set focus intervals from seconds to 24 hours with persistent background countdowns. Enable **Rigid Mode** to enforce a commitment lock: the session cannot be prematurely stopped until the countdown completes.
- **Honest 3D Procedural Dot-Matrix Engine:** Inspired by Jakub Antalik's *thinking-orbs*, the central reactor is rendered using true 3D mathematical geometry (yaw, pitch, depth shading, and far-to-near z-sorting) with 7 selectable signature profiles on an energy-saving AMOLED pure black (`#000000`) canvas.

---

## 2. Key Features & Capabilities

### 🛡️ 1. Selective VPN Traffic Sink (`OrbVpnService`)
- Uses Android's `VpnService.Builder.addAllowedApplication(packageName)`.
- Only explicitly blocked apps are captured inside the virtual network interface (`tun0`).
- The VPN interface assigns a loopback IP (`10.128.0.2/32`) with MTU 1500 and no upstream gateway.
- Outgoing packets are read into an in-memory buffer and discarded with minimal CPU overhead (blocking reads, no polling).
- All non-selected apps bypass the VPN interface entirely with direct, unthrottled internet access.

### 🔕 2. Notification Blocker (`OrbNotificationListenerService`)
- Operates during active isolation sessions.
- Automatically dismisses active and incoming notifications from selected packages.
- Protects the user's notifications shade from message pings, previews, and persistent background alerts.
- Does not inspect, record, or store notification contents, titles, or sender contacts.
- Includes a periodic watchdog (`ensureConnected`) and rebind trigger (`triggerRebind`) to survive aggressive OEM background memory killer policies (e.g., Xiaomi HyperOS / MIUI).

### ⏳ 3. Timed Isolation & Rigid Mode Lock
- Dynamic duration slider supporting up to 24 hours (with immediate time-string updates and persistence across restarts).
- Real-time background countdown service with notifications reflecting remaining isolation time.
- **Rigid Mode**: When enabled, the VPN stop button and manual disconnect triggers are locked until the timer expires. Attempts to terminate isolation early are cleanly rejected to protect deep-work focus.
- Automatically tears down the VPN and restores notifications the instant the timer reaches zero.

### 🔮 4. 3D Procedural Thought-Orb Engine (`ThinkingOrbEngine`)
- **Dormant Inactive State:** Fine-point IEC power symbol (circular arc with 38°–322° gap + central vertical indicator) encircled by a breathing Fibonacci distributed ghost sphere.
- **Active State:** True 3D point cloud projected onto a 2D canvas with far-to-near z-sorting, depth-shaded radii, and inverted ink lighting (`1 - white`).
- **7 Interchangeable Mathematical Profiles:**
  1. **Wave:** Rolling undulating waveform rings with multi-frequency radial displacement.
  2. **Braid:** 3 helical strands intertwining in an infinite orbital dance.
  3. **Orbits:** High-speed orbital particle tracks with speed-stretched depth trails.
  4. **Ribbon:** Continuous undulating multi-lane sash wrapped around a great circle.
  5. **Web:** Constellation mesh with traveling signal pulses and interconnecting geodesics.
  6. **Globe:** Dotted sphere with an active 360-degree meridian radar scan.
  7. **Breathing Ring:** Face-on pulsating ring with organic radial expansion.
- **Hermite C1 Smoothstep Transitions:** $3p^2 - 2p^3$ morphing between dormant and active states.
- **Hardware Gyroscope Parallax:** Responsive real-time tilt using the device accelerometer/gyroscope.

### ✨ 4a. Fractured Orb (GPU shader, default renderer)
- **Renderer:** A two-pass OpenGL ES 3.0 port of the Shadertoy "Fractured Orb" (`FracturedOrbView.kt`, `FracturedOrbRenderer.kt`, `assets/shaders/`). Pass 1 raymarches the orb into an offscreen FBO (RGBA16F when available, RGBA8 otherwise); pass 2 adds bokeh depth of field and tonemapping. No AGSL, so it works on API 24+.
- **Pure black:** Background output is exactly `(0,0,0)`, so AMOLED pixels are fully off.
- **Active tint:** When network blocking is on, the orb eases (~0.8 s) from its original spectral colors to a warm orange-red, luminance-mapped so black stays black. The color is one constant: `Color(1.0f, 0.25f, 0.1f)`, a stronger red-orange (`tintColor` default in `FracturedOrbView.kt`, the single place to tweak it). Idle (`uActive = 0`) colors are unchanged and black stays exactly black.
- **Tilt:** `DeviceTiltSensor` yaw/pitch (smoothed) rotates the camera slightly around the orb. The sensor is registered only while the orb is visible.
- **Lite profile (default):** 2 dispersion samples, 3 bounces, DoF radius 3, 0.3x render scale upscaled, 24 fps cap (15 fps with Reduced Motion). All knobs live in `FracturedOrbRenderer.Companion` and the top of `bufferA.frag`. The heavier `HW_PERFORMANCE=1` profile (3 dispersion / 4 bounces) is off unless you set `ENABLE_HW_PROFILE = true`.
- **Auto-fit:** The camera is sized from the shorter screen side and zoomed out by `ORB_FIT` (1.4), so the orb and its fracture animation stay fully on screen in portrait, landscape and on tablets.
- **Adaptive quality:** If the real frame rate drops below ~80% of the cap, the renderer lowers its scale and march steps automatically. If even the minimum can't keep up, it switches to the Canvas orb and remembers that (`fractured_orb` preference `too_slow`; clear the app's data to retry the shader).
- **Battery:** The render loop stops on `onPause`, screen-off, and when the orb screen is not visible, so there is no GPU work in the background.
- **Fallback:** If GLES 3.0 is unavailable or shader compilation fails, the app logs the error and automatically shows the Canvas orb (`ProceduralOrbCanvas.kt`, `ThinkingOrbEngine.kt`).

### 🔵 4c. Orb styles
Settings → **ORB STYLE** switches between **Fractured Orb** (default) and **Ring Orb** (a core sphere circled by 15 small spheres; single pass, lighter on the GPU). Both share the active tint, tilt, auto-fit, pure-black background, adaptive-quality governor and Canvas fallback. Ring Orb has no floor or background glow, so unlit pixels stay exactly black. Its tunables (`ORB_FIT`, scale, steps) live in `RingOrbRenderer.Companion`.

### 🎨 4b. Icon notes
- App icon: adaptive icon with a pure black `#000000` background, halftone-sphere foreground, and legacy mipmaps for API 24-25.
- Status-bar icon: `drawable-nodpi/ic_stat_orb.png` (96x96, white on transparent; 12-dot ring with a gap at the top plus a center dot) is used by both the VPN and timer/companion notifications.
- Themed icon: `drawable-nodpi/ic_launcher_monochrome.png` (432x432, white with brightness-as-alpha, artwork inside the central ~66%) is the adaptive icon's `<monochrome>` layer.
- The timer notification uses the system chronometer (count down), so the app does not wake up each second.

---

## 3. Architecture & Codebase Breakdown

```
app/src/main/java/com/example/
├── MainActivity.kt                      # Jetpack Compose entry point, edge-to-edge layout, top-bar navigation
├── data/
│   └── AppSettingsRepository.kt         # Local SharedPreferences persistence (blocked apps, timers, rigid mode, orb mode)
├── notification/
│   └── OrbNotificationListenerService.kt# Android NotificationListenerService implementation with HyperOS watchdog
├── sensor/
│   └── DeviceTiltSensor.kt              # Gyroscope & accelerometer sensor listener for orb tilt parallax
├── vpn/
│   ├── OrbVpnController.kt              # High-level state machine, rigid mode locking, start/stop intents
│   ├── OrbVpnService.kt                 # Android VpnService implementation & packet-drop background loop
│   └── VpnStatus.kt                     # Sealed interface representing VPN connection states
└── ui/
    ├── orb/
    │   ├── ProceduralOrbCanvas.kt       # Unified Compose Canvas host, 60fps frame loop, tilt interpolation
    │   └── thinking/
    │       └── ThinkingOrbEngine.kt     # 3D math engine, projection, z-sorting, dot generators for all 7 modes
    ├── screens/
    │   ├── AppSelectionScreen.kt        # Searchable installed app list with fast toggles for network isolation
    │   ├── MainOrbScreen.kt             # Central AMOLED black screen hosting the interactive 3D orb & session HUD
    │   └── SettingsScreen.kt            # Timed isolation slider, Rigid Mode toggle, notification status, Thought-Orb mode picker
    └── theme/
        ├── Color.kt                     # AMOLED black (#000000), crimson dormant, glowing active gold/amber
        ├── Theme.kt                     # Material 3 dark color scheme
        └── Type.kt                      # Typography definitions
```

---

## 4. Deep Dive: How the Components Work

### 4.1 VPN Packet Sinking Mechanism (`OrbVpnService.kt`)

```kotlin
// Android VpnService Builder configuration
val builder = Builder()
    .setSession("Offline Orb")
    .setMtu(1500)
    .addAddress("10.128.0.2", 32)
    .addRoute("0.0.0.0", 0)

// Route ONLY the selected packages through this TUN interface
for (pkg in packagesToBlock) {
    builder.addAllowedApplication(pkg)
}

vpnInterface = builder.establish()
```

- When `addAllowedApplication(pkg)` is invoked for specific packages, Android's Linux kernel network routing table directs IP packets originating from those UIDs to the `tun0` file descriptor.
- The service launches a background thread that reads packets into an 8KB byte buffer and simply discards them. Because no socket sends them out over Wi-Fi or cellular networks, the target apps experience total packet loss (infinite timeout) while the rest of the phone operates at normal gigabit/5G speeds.

### 4.2 Rigid Mode Locking (`OrbVpnController.kt`)

```kotlin
fun isRigidLocked(context: Context): Boolean {
    val repo = AppSettingsRepository.getInstance(context)
    return repo.isCurrentlyRigidLocked() && _status.value.isActive
}

fun stopVpn(context: Context, force: Boolean = false): Boolean {
    if (!force && isRigidLocked(context)) {
        Log.w(TAG, "Stop VPN rejected: Rigid Mode is active!")
        return false
    }
    // Proceed with disconnection
}
```

- Rigid Mode enforces user discipline. Once started with an active countdown, the session cannot be cancelled from the UI or quick toggles. Only session expiration or internal forced termination (e.g. system emergency) can release the isolation.

### 4.3 3D Thought-Orb Projection Pipeline (`ThinkingOrbEngine.kt`)

1. **3D Coordinate Generation:**
   Each mode creates spatial points $(x, y, z)$ based on spherical harmonics, Fibonacci lattices, or helical equations.
2. **Rotation (Yaw & Pitch Tilt):**
   $$\begin{aligned}
   x_1 &= x \cos(\text{yaw}) + z \sin(\text{yaw}) \\
   z_1 &= -x \sin(\text{yaw}) + z \cos(\text{yaw}) \\
   y_1 &= y \cos(\text{tilt}) - z_1 \sin(\text{tilt}) \\
   z_2 &= y \sin(\text{tilt}) + z_1 \cos(\text{tilt})
   \end{aligned}$$
3. **Screen Projection:**
   $$px = c_x + x_1 \cdot \text{scale}, \quad py = c_y - y_1 \cdot \text{scale}$$
4. **Depth Shading & Z-Sorting:**
   The dots are sorted ascending by $z_2$ so that far dots are drawn first and near dots are drawn last. Dot radius $r$ and ink brightness $(1 - \text{white})$ scale proportionally with depth:
   $$r = (r_{\text{base}} + \Delta_r \cdot \text{depth}) \cdot \text{scale}_{\text{radius}}$$
   $$\text{brightness} = (1.0 - \text{white}) \cdot (0.4 + 0.6 \cdot \text{depth})$$

---

## 5. Building & Installing

### Requirements
- **JDK 21** (or JDK 17+)
- **Android SDK:** `compileSdk = 36`, `minSdk = 24`, `targetSdk = 36`
- **Gradle:** 9.3.1 Wrapper (`./gradlew`) with Android Gradle Plugin 9.1.1

### Automated GitHub Builds (APKs & Windows Installer)
Pushing to GitHub or creating a version tag (e.g. `git tag v1.0.0 && git push origin v1.0.0`) automatically runs `.github/workflows/build-and-release.yml`:
1. **`android-apk` job (`ubuntu-latest`)**:
   - Restores `debug.keystore` from `debug.keystore.base64`
   - Runs `./gradlew :app:testDebugUnitTest`
   - Builds `OfflineOrb-debug.apk`, `OfflineOrb-release.apk`, and `OfflineOrb-release.aab`
   - Optional GitHub Repository Secrets for production release signing (`alias: upload`): `RELEASE_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`. (If unset, CI signs the release build with an ephemeral upload key so every run outputs valid installable APKs.)
2. **`windows-installer` job (`windows-latest`)**:
   - Generates the multi-resolution `.ico` (`windows_companion/packaging/generate_icon.py`)
   - Bundles `OfflineOrbHandler.exe` via PyInstaller (`windows_companion/packaging/offline_orb_handler.spec`)
   - Compiles the native Windows setup wizard `OfflineOrbHandler-Setup-Windows-x64.exe` via Inno Setup 6 (`OfflineOrbHandler.iss`) plus `OfflineOrbHandler-Portable-Windows-x64.zip`
3. **`github-release` job**: On `v*` tags (or manual workflow dispatch with `create_release=true`), attaches all APKs, AAB, Windows Installer EXE, and Portable ZIP directly to the GitHub Release.

### Build Locally via Command Line
```bash
# Restore debug keystore (first clone only)
base64 -d debug.keystore.base64 > debug.keystore

# Build the installable debug APK
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Run local unit tests
./gradlew :app:testDebugUnitTest
```

For Windows Installer local builds on Windows 10/11, run:
```bat
windows_companion\packaging\build_windows_installer.bat
```

---

## 6. Permissions & Privacy Notice

Offline Orb operates **100% locally** with zero cloud servers or telemetry:
1. `android.permission.BIND_VPN_SERVICE`: Establishes the local loopback traffic sink for selected apps.
2. `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`: Dismisses alerts/notifications from isolated apps while isolation is active.
3. `android.permission.INTERNET` & `CHANGE_WIFI_MULTICAST_STATE` (LAN Companion only): Used strictly on your private Wi-Fi subnet (`_offlineorb._tcp.`) when you enable **Desktop Handler (LAN Remote)** in Settings, protected by `HMAC-SHA256`, timestamp windowing, and nonce replay prevention.

