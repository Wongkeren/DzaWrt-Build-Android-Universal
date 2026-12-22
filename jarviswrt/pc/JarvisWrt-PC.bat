@echo off
rem JarvisWrt PC v3.8 - klik: jendela aplikasi sendiri terbuka (tanpa browser, tanpa PowerShell).
setlocal
if exist "%~dp0JarvisWrtPC.exe" (
  start "" "%~dp0JarvisWrtPC.exe" /launch
  exit /b 0
)
echo GAGAL: JarvisWrtPC.exe tidak ada di folder ini.
echo Jalankan JarvisWrt-PC-Setup.exe dulu, atau ekstrak ulang zip-nya lengkap.
pause
endlocal
