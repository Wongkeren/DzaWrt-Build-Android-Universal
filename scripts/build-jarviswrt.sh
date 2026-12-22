#!/usr/bin/env bash
# Build JarvisWrt: APK Android universal + aplikasi PC Windows (cross-compile).
# APK manual aapt2+javac+d8+zipalign+apksigner, tanpa Gradle/unduhan SDK.
# Signing: bila env JARVISWRT_KEYSTORE_BASE64 terisi (GitHub Secrets),
# keystore itu dipakai agar tanda tangan konsisten. Bila kosong, debug key
# sekali pakai dibuat baru dan catatan Release menyatakan jujur tanda
# tangannya berbeda dari build lokal.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
APP="$ROOT/jarviswrt/android"
echo "== JarvisWrt Android + PC (build manual) =="
java -version 2>&1 | head -1

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
if [ ! -d "$SDK" ]; then
  for d in /usr/local/lib/android/sdk "$HOME/Android/Sdk" /opt/android-sdk \
           "$HOME/workspace/jarvis-apk/toolchain/sdk"; do
    [ -d "$d" ] && SDK="$d" && break
  done
fi
test -d "$SDK" || { echo "Android SDK tidak ditemukan"; exit 1; }
BT=""
for d in $(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V -r); do
  if [ -x "${d}aapt2" ] && [ -x "${d}d8" ] && [ -x "${d}zipalign" ] && [ -x "${d}apksigner" ]; then
    BT="${d%/}"; break
  fi
done
test -n "$BT" || { echo "build-tools lengkap tidak ditemukan"; exit 1; }
PLATFORM_DIR=""
for d in $(ls -d "$SDK"/platforms/android-*/ 2>/dev/null | sort -V -r); do
  [ -f "${d}android.jar" ] && PLATFORM_DIR="${d%/}" && break
done
test -n "$PLATFORM_DIR" || { echo "platform android.jar tidak ditemukan"; exit 1; }
ANDROID_JAR="$PLATFORM_DIR/android.jar"
echo "Build-tools: $BT"
echo "Platform: $PLATFORM_DIR"

echo "== aset biner (.b64) + library JSch =="
# Aset biner disimpan sebagai teks base64 di repo; decode sebelum build.
for b in "$APP"/app/res/mipmap-*/ic_launcher.png.b64 \
         "$ROOT"/jarviswrt/pc/jarviswrt.ico.b64 \
         "$ROOT"/jarviswrt/pc/jarviswrt-logo.png.b64 \
         "$ROOT"/jarviswrt/pc/rsrc_windows_amd64.syso.b64; do
  [ -f "${b%.b64}" ] || base64 -d "$b" > "${b%.b64}"
done
JSCH_SHA="c474d2eaebc8b7d9ff019d9bec37ede5d8d9a102ceae5fcec39b79cee0402c98"
if [ ! -f "$APP/app/lib-jars/jsch-2.28.9.jar" ]; then
  curl -fsSL -o "$APP/app/lib-jars/jsch-2.28.9.jar" \
    "https://repo1.maven.org/maven2/com/github/mwiede/jsch/2.28.9/jsch-2.28.9.jar"
fi
echo "$JSCH_SHA  $APP/app/lib-jars/jsch-2.28.9.jar" | sha256sum -c -

OUT="$ROOT/build-jarviswrt"
rm -rf "$OUT"
mkdir -p "$OUT/compiled" "$OUT/classes" "$OUT/dex" dist
JSCH="$APP/app/lib-jars/jsch-2.28.9.jar"

echo "== aapt2 compile+link =="
"$BT/aapt2" compile --dir "$APP/app/res" -o "$OUT/compiled/res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest "$APP/app/AndroidManifest.xml" "$OUT/compiled/res.zip"

echo "== javac =="
find "$APP/app/src" -name '*.java' > "$OUT/sources.txt"
javac -source 11 -target 11 -encoding UTF-8 \
  -classpath "$ANDROID_JAR:$JSCH" -d "$OUT/classes" @"$OUT/sources.txt"

echo "== d8 (aplikasi + JSch kelas dasar) =="
mkdir -p "$OUT/jarclasses"
(cd "$OUT/jarclasses" && jar xf "$JSCH")
rm -rf "$OUT/jarclasses/META-INF"
python3 "$APP/tools/strip-method-parameters.py" \
  $(find "$OUT/jarclasses" -name '*.class') > /dev/null
"$BT/d8" --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" \
  $(find "$OUT/classes" "$OUT/jarclasses" -name '*.class')
test -f "$OUT/dex/classes.dex"
cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
python3 - "$OUT/with-dex.apk" "$OUT/dex/classes.dex" <<'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
PY
"$BT/zipalign" -f -p 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"

SIGNING="debug-sekali-pakai"
if [ -n "${JARVISWRT_KEYSTORE_BASE64:-}" ]; then
  echo "== sign (keystore dari GitHub Secrets) =="
  printf '%s' "$JARVISWRT_KEYSTORE_BASE64" | base64 -d > "$OUT/release.keystore"
  "$BT/apksigner" sign --ks "$OUT/release.keystore" \
    --ks-pass "pass:${JARVISWRT_KEYSTORE_PASSWORD:-android}" \
    --key-pass "pass:${JARVISWRT_KEY_PASSWORD:-${JARVISWRT_KEYSTORE_PASSWORD:-android}}" \
    --out dist/JarvisWrt-v3.9.apk "$OUT/aligned.apk"
  rm -f "$OUT/release.keystore"
  SIGNING="keystore-secrets"
else
  echo "== sign (debug key sekali pakai) =="
  keytool -genkeypair -v -keystore "$OUT/debug.keystore" \
    -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=DzaWrt,C=ID" >/dev/null 2>&1
  "$BT/apksigner" sign --ks "$OUT/debug.keystore" --ks-pass pass:android \
    --key-pass pass:android --out dist/JarvisWrt-v3.9.apk "$OUT/aligned.apk"
fi

echo "== verifikasi APK =="
"$BT/apksigner" verify --verbose dist/JarvisWrt-v3.9.apk
"$BT/aapt2" dump badging dist/JarvisWrt-v3.9.apk > "$OUT/badging.txt"
head -5 "$OUT/badging.txt"
python3 - <<'PY' | tee dist/isi-apk.txt
import zipfile
with zipfile.ZipFile("dist/JarvisWrt-v3.9.apk") as z:
    for n in z.namelist():
        print(n)
PY
grep -q '^classes.*\.dex$' dist/isi-apk.txt
if grep -q '^lib/.*/.*\.so$' dist/isi-apk.txt; then
  echo 'Ada library native khusus; APK tidak diklaim universal penuh.'; exit 1
fi
rm -f dist/*.idsig

echo "== build PC Windows (Go cross-compile) =="
command -v go >/dev/null || { echo "Go tidak ditemukan"; exit 1; }
go version
(cd jarviswrt/pc && GOOS=windows GOARCH=amd64 CGO_ENABLED=0 \
  go build -trimpath -ldflags "-s -w -H windowsgui" \
  -o "$ROOT/dist/JarvisWrt-PC-Setup.exe" .)
ls -lh dist/JarvisWrt-PC-Setup.exe

cd dist && sha256sum JarvisWrt-v3.9.apk JarvisWrt-PC-Setup.exe > SHA256SUMS.txt
if [ "$SIGNING" = "keystore-secrets" ]; then
  SIGN_NOTE="APK ditandatangani keystore dari GitHub Secrets pemilik repo, tanda tangan konsisten antar build."
else
  SIGN_NOTE="APK ditandatangani debug key sekali pakai yang dibuat baru pada build ini, jadi tanda tangannya BERBEDA dari APK JarvisWrt lokal sebelumnya. Bila memasang di atas aplikasi lama ditolak Android, hapus aplikasi lama dulu (pengaturan tersimpan ikut hilang), baru pasang yang baru."
fi
{
  echo "## Download"
  echo
  echo "[Download JarvisWrt HP dan PC di Release ini](https://github.com/Wongkeren/DzaWrt-Build-Android-Universal/releases/tag/jarviswrt)"
  echo
  echo "## Hasil build"
  echo
  echo "- JarvisWrt HP v3.9 (versionCode 28), package id.dzawrt.jarviswrt, minSdk 26, satu APK universal tanpa split ABI dan tanpa library native khusus (.so), terverifikasi dari isi APK."
  echo "- JarvisWrt PC Windows v4.0 (JarvisWrt-PC-Setup.exe, 64-bit)."
  echo "- Tanggal build (UTC): $(date -u '+%Y-%m-%d %H:%M')"
  echo
  echo "## Update / isi"
  echo
  echo "- Remote OpenWrt dari HP dan PC: status, perintah suara/tombol, terminal SSH, Web UI LuCI, File Manager, reboot/poweroff berkonfirmasi. Mode Lokal (LAN, tanpa Tailscale) dan Jauh (Tailscale), deteksi otomatis Lokal dulu."
  echo "- Agen JarvisWrt di OpenWrt dipasang terpisah dari builder Package DzaWrt; saklar Remote bawaan OFF."
  echo "- Tiap run menerbitkan Release baru bertag unik; Release lama tetap tersimpan; penghapusan hanya manual pemilik repo."
  echo
  echo "## Syarat dan langkah pasang"
  echo
  echo "HP: Android 8.0 ke atas. PC: Windows 64-bit. OpenWrt dengan agen JarvisWrt terpasang."
  echo
  echo "1. Unduh JarvisWrt-v3.9.apk dan/atau JarvisWrt-PC-Setup.exe beserta SHA256SUMS.txt, cocokkan SHA256."
  echo "2. HP: buka APK, izinkan pasang dari sumber ini bila diminta, tekan Pasang."
  echo "3. PC: jalankan JarvisWrt-PC-Setup.exe, ikuti pemasangan sampai jendela aplikasi terbuka."
  echo "4. Isi alamat Lokal/Jauh dan password SSH root di Pengaturan, lalu nyalakan saklar Remote di OpenWrt."
  echo
  echo "## Kelemahan / belum teruji"
  echo
  echo "- $SIGN_NOTE"
  echo "- Build GitHub ini belum diuji di HP/PC nyata; yang teruji build dan isi paketnya."
  echo "- Aplikasi PC belum ditandatangani code-signing Windows, jadi SmartScreen bisa memberi peringatan."
  echo
  echo "## SHA256"
  echo
  echo '```'
  cat SHA256SUMS.txt
  echo '```'
} > notes.md
echo "Selesai: dist/JarvisWrt-v3.9.apk + dist/JarvisWrt-PC-Setup.exe"
