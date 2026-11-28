@echo off
title Offline Orb - Windows Handler
cd /d "%~dp0"
where python >nul 2>nul
if %ERRORLEVEL% NEQ 0 (
    echo Python 3 was not found in PATH. Install Python 3.10+ from python.org or the Microsoft Store.
    pause
    exit /b 1
)
start "" pythonw "%~dp0offline_orb_handler.py"
if %ERRORLEVEL% NEQ 0 (
    python "%~dp0offline_orb_handler.py"
)
