@echo off
rem Diagnosa JarvisWrt PC v3.8 - satu klik: cek ssh.exe, port, berkas, log.
setlocal
if exist "%~dp0JarvisWrtPC.exe" (
  "%~dp0JarvisWrtPC.exe" /diagnosa
  exit /b %errorlevel%
)
if exist "%LOCALAPPDATA%\Programs\JarvisWrtPC\JarvisWrtPC.exe" (
  "%LOCALAPPDATA%\Programs\JarvisWrtPC\JarvisWrtPC.exe" /diagnosa
  exit /b %errorlevel%
)
echo JarvisWrt PC belum terpasang. Jalankan JarvisWrt-PC-Setup.exe dulu.
pause
endlocal
