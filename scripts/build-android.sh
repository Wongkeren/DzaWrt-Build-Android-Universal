#!/usr/bin/env bash
# Build satu APK dex universal DzaWrt.
# Perbaikan run 1: setup-android gagal di runner; SDK bawaan runner dipakai.
# Perbaikan run 2: sdkmanager tidak boleh menggagalkan build. Komponen yang
# sudah ada dilewati, kegagalan sdkmanager hanya peringatan, compileSdk
# disesuaikan dengan platform yang benar-benar terpasang.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
echo "== DzaWrt Android Universal =="
java -version 2>&1 | head -1 || true
gradle --version 2>/dev/null | grep -E '^Gradle' || true

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
if [ ! -d "$SDK" ]; then
  for d in /usr/local/lib/android/sdk "$HOME/Android/Sdk" /opt/android-sdk; do
    [ -d "$d" ] && SDK="$d" && break
  done
fi
test -d "$SDK" || { echo "Android SDK tidak ditemukan"; exit 1; }
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK"
echo "Android SDK: $SDK"
echo "Platform terpasang: $(ls "$SDK/platforms" 2>/dev/null | tr '\n' ' ')"
echo "Build-tools terpasang: $(ls "$SDK/build-tools" 2>/dev/null | tr '\n' ' ')"

need=""
[ -d "$SDK/platform-tools" ] || need="$need platform-tools"
[ -d "$SDK/platforms/android-35" ] || need="$need platforms;android-35"
[ -d "$SDK/build-tools/35.0.0" ] || need="$need build-tools;35.0.0"
if [ -n "$need" ]; then
  SDKMANAGER="$(find "$SDK/cmdline-tools" -name sdkmanager -type f 2>/dev/null | sort | tail -1)"
  if [ -n "$SDKMANAGER" ]; then
    echo "sdkmanager memasang:$need"
    yes 2>/dev/null | "$SDKMANAGER" --licenses >/dev/null 2>&1 || true
    # shellcheck disable=SC2086
    "$SDKMANAGER" $need || echo "PERINGATAN: sdkmanager gagal, lanjut komponen terpasang"
  else
    echo "PERINGATAN: sdkmanager tidak ada, lanjut komponen terpasang"
  fi
fi

if [ ! -d "$SDK/platforms/android-35" ]; then
  for v in 34 33 32 31; do
    if [ -d "$SDK/platforms/android-$v" ]; then
      echo "Platform android-35 tidak ada; compileSdk/targetSdk -> $v"
      sed -i "s/compileSdk 35/compileSdk $v/; s/targetSdk 35/targetSdk $v/" android/app/build.gradle
      break
    fi
  done
fi
echo "sdk.dir=$SDK" > android/local.properties

echo "== Gradle assembleDebug =="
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
