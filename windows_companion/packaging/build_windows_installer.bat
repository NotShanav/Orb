@echo off
setlocal EnableDelayedExpansion
title Build Offline Orb Windows Installer

set "PKG_DIR=%~dp0"
for %%I in ("%PKG_DIR%..") do set "COMPANION_DIR=%%~fI"

echo [1/4] Installing PyInstaller and companion dependencies...
python -m pip install --upgrade pip
if %ERRORLEVEL% NEQ 0 exit /b 1
python -m pip install pyinstaller -r "%COMPANION_DIR%\requirements.txt"
if %ERRORLEVEL% NEQ 0 exit /b 1

echo [2/4] Generating Windows .ico assets...
python "%PKG_DIR%generate_icon.py"
if %ERRORLEVEL% NEQ 0 exit /b 1

echo [3/4] Bundling OfflineOrbHandler.exe with PyInstaller...
pyinstaller --clean --noconfirm ^
  --distpath "%COMPANION_DIR%\dist" ^
  --workpath "%COMPANION_DIR%\build" ^
  "%PKG_DIR%offline_orb_handler.spec"
if %ERRORLEVEL% NEQ 0 exit /b 1

echo [4/4] Building Inno Setup installer...
set "ISCC_EXE="
if exist "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" set "ISCC_EXE=C:\Program Files (x86)\Inno Setup 6\ISCC.exe"
if exist "C:\Program Files\Inno Setup 6\ISCC.exe" set "ISCC_EXE=C:\Program Files\Inno Setup 6\ISCC.exe"

if "%ISCC_EXE%"=="" (
    where ISCC.exe >nul 2>nul
    if %ERRORLEVEL% EQU 0 set "ISCC_EXE=ISCC.exe"
)

if "%ISCC_EXE%"=="" (
    echo Inno Setup 6 was not found. Portable build is ready at:
    echo   %COMPANION_DIR%\dist\OfflineOrbHandler\OfflineOrbHandler.exe
    echo Install Inno Setup 6 from https://jrsoftware.org/isinfo.php to build OfflineOrbHandler-Setup-Windows-x64.exe.
    exit /b 0
)

"%ISCC_EXE%" /DMyAppVersion=1.0.0 "%PKG_DIR%OfflineOrbHandler.iss"
if %ERRORLEVEL% NEQ 0 exit /b 1

echo.
echo Success!
echo   Installer: %COMPANION_DIR%\installer_output\OfflineOrbHandler-Setup-Windows-x64.exe
echo   Portable : %COMPANION_DIR%\dist\OfflineOrbHandler\OfflineOrbHandler.exe
