# Offline Orb — Windows Handler

Control Offline Orb app isolation on your Android phone directly from your Windows 10/11 laptop over the same local Wi-Fi network.

## Option A: Install via Windows Installer (No Python Needed)
Download **`OfflineOrbHandler-Setup-Windows-x64.exe`** (or **`OfflineOrbHandler-Portable-Windows-x64.zip`**) from the repository's **GitHub Releases** or **GitHub Actions → OfflineOrb-Windows-Installer** artifact and run the installer wizard. It bundles Python, `zeroconf`, system tray support, Start Menu shortcuts, optional Windows startup launch, and a standard Windows uninstaller.

To build the `.exe` and installer locally on Windows:
```bat
windows_companion\packaging\build_windows_installer.bat
```

## Option B: Run Directly from Source
- Windows 10 or Windows 11 with **Python 3.9+** (`tkinter` is included with standard Windows Python).
- Phone and Windows PC connected to the **same Wi-Fi network** (LAN client isolation / "AP isolation" disabled on router).
- Optional (for background Windows system tray icon & `python-zeroconf` discovery):
  ```bat
  pip install -r requirements.txt
  ```

## Quick Setup
1. On your Android phone, open **Offline Orb → Settings → Desktop Handler (LAN Remote)**.
2. Turn **ON** the **Desktop Handler (LAN Remote)** switch. Note the IP/port shown (e.g., `192.168.1.42:8765`).
3. Tap **Copy** next to the **Pairing Key (HMAC-SHA256)** (or reveal & type it).
4. Make sure you have tapped the orb on the phone at least once so Android's one-time **VPN connection consent** dialog has been accepted.
5. On Windows, double-click **`Start_Offline_Orb_Handler.bat`** (or run `python offline_orb_handler.py`).
6. Click **Auto-Discover on Wi-Fi** (or paste your phone's IP), paste the **Pairing Key**, and click **Save & Test Connection**.
7. Click the mini-orb or **ENABLE PHONE ISOLATION** anytime to block/unblock selected phone apps from Windows!

## Security Architecture
- **No cloud relay**: All communication stays strictly on your private Wi-Fi subnet (`192.168.x.x` / `10.x.x.x` / `172.16–31.x.x`).
- **Signed commands**: Every request is signed with **HMAC-SHA256** (`X-Orb-Timestamp`, `X-Orb-Nonce`, `X-Orb-Signature`), checked with a ±60s clock window and a nonce replay cache.
- **Rigid Mode protection**: If Rigid Mode is active on your phone, remote disable is blocked (`HTTP 423`) unless you explicitly enable **Desktop Master Key (Unlock Rigid Mode)** in phone Settings.
