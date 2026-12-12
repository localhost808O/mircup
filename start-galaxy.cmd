@echo off
pwsh.exe -NoProfile -File "%~dp0preview\launch.ps1"
if errorlevel 1 pause
