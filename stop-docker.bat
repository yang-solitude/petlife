@echo off
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\docker-local.ps1" -Action Stop
if errorlevel 1 (
    pause
    exit /b 1
)
echo Stopped. Database and uploads are preserved.
pause
