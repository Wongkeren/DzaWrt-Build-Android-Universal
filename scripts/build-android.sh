#!/usr/bin/env bash
# Build satu APK dex universal DzaWrt.
# Perbaikan run pertama (2026-12-20): android-actions/setup-android@v3
# gagal di runner; SDK Android bawaan runner dipakai langsung, komponen
# yang kurang dipasang lewat sdkmanager bawaan SDK itu.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
if [ ! -d "$SDK" ]; then
  for d in /usr/local/lib/android/sdk "$HOME/Android/Sdk" /opt/android-sdk; do
    [ -d "$d" ] && SDK="$d" && break
  done
fi
test -d "$SDK" || { echo "Android SDK tidak ditemukan"; exit 1; }
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK"
echo "Android SDK: $SDK"

SDKMANAGER="$(find "$SDK/cmdline-tools" -name sdkmanager -type f 2>/dev/null | sort | tail -1)"
if [ -n "$SDKMANAGER" ]; then
  yes | "$SDKMANAGER" --licenses >/dev/null 2>&1 || true
  "$SDKMANAGER" "platform-tools" "platforms;android-35" "build-tools;35.0.0" >/dev/null
fi
echo "sdk.dir=$SDK" > android/local.properties

cd android
gradle --no-daemon assembleDebug
cd "$ROOT"

mkdir -p dist
cp android/app/build/outputs/apk/debug/app-debug.apk dist/DzaWrt-Universal.apk
unzip -l dist/DzaWrt-Universal.apk | tee dist/isi-apk.txt
grep -q 'classes.*\.dex' dist/isi-apk.txt
if unzip -l dist/DzaWrt-Universal.apk | grep -q 'lib/.*/.*\.so'; then
  echo 'Ada library native khusus; APK tidak diklaim universal penuh.'; exit 1
fi
cd dist && sha256sum DzaWrt-Universal.apk > SHA256SUMS.txt
printf 'APK dex universal DzaWrt. Tanpa split ABI.\n' > notes.md
echo "Selesai: dist/DzaWrt-Universal.apk"
