# -*- mode: python ; coding: utf-8 -*-

from pathlib import Path
from PyInstaller.utils.hooks import collect_submodules

companion_root = Path(SPECPATH).resolve().parent
script_path = str(companion_root / "offline_orb_handler.py")
icon_path = companion_root / "assets" / "offline_orb.ico"

datas = []
if icon_path.exists():
    datas.append((str(icon_path), "assets"))

hiddenimports = [
    "PIL",
    "PIL.Image",
    "PIL.ImageDraw",
    "pystray",
]
try:
    hiddenimports += collect_submodules("zeroconf")
except Exception:
    hiddenimports += ["zeroconf"]

try:
    hiddenimports += collect_submodules("pystray")
except Exception:
    pass

a = Analysis(
    [script_path],
    pathex=[str(companion_root)],
    binaries=[],
    datas=datas,
    hiddenimports=hiddenimports,
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    noarchive=False,
    optimize=0,
)
pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    [],
    exclude_binaries=True,
    name="OfflineOrbHandler",
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=True,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=str(icon_path) if icon_path.exists() else None,
)

coll = COLLECT(
    exe,
    a.binaries,
    a.datas,
    strip=False,
    upx=True,
    upx_exclude=[],
    name="OfflineOrbHandler",
)
