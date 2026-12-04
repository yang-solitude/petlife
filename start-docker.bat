@echo off
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\docker-local.ps1" -Action Start %*
if errorlevel 1 (
    echo Start failed. Please check the message above.
    pause
    exit /b 1
)
echo Open http://localhost:8088 in your browser.
pause
