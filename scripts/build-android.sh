#!/usr/bin/env bash
# Build satu APK dex universal DzaWrt.
# Run 1-3 gagal di jalur setup-android/sdkmanager/Gradle (unduhan plugin &
# komponen SDK di runner). Build manual ini hanya memakai JDK + SDK yang
# sudah terpasang di runner: aapt2 + javac + d8 + zipalign + apksigner.
# Tanpa sdkmanager, tanpa Gradle, tanpa unduhan apa pun.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
echo "== DzaWrt Android Universal (build manual) =="
java -version 2>&1 | head -1

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
if [ ! -d "$SDK" ]; then
  for d in /usr/local/lib/android/sdk "$HOME/Android/Sdk" /opt/android-sdk; do
    [ -d "$d" ] && SDK="$d" && break
  done
fi
test -d "$SDK" || { echo "Android SDK tidak ditemukan"; exit 1; }
echo "Android SDK: $SDK"
echo "Platform terpasang: $(ls "$SDK/platforms" 2>/dev/null | tr '\n' ' ')"
echo "Build-tools terpasang: $(ls "$SDK/build-tools" 2>/dev/null | tr '\n' ' ')"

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
TARGET_SDK="$(basename "$PLATFORM_DIR" | sed 's/android-//')"
ANDROID_JAR="$PLATFORM_DIR/android.jar"
echo "Build-tools: $BT"
echo "Platform: $PLATFORM_DIR (targetSdk $TARGET_SDK)"

OUT="$ROOT/build-manual"
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" dist

echo "== aapt2 link =="
# aapt2 manual butuh atribut package (di Gradle diisi dari namespace).
sed 's/<manifest /<manifest package="id.dzawrt.universal" /' \
  android/app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
"$BT/aapt2" link \
  -o "$OUT/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --version-code 1 --version-name 1.0 \
  --min-sdk-version 24 --target-sdk-version "$TARGET_SDK"

echo "== javac =="
find android/app/src/main/java -name '*.java' > "$OUT/sources.txt"
test -s "$OUT/sources.txt"
javac -source 11 -target 11 -encoding UTF-8 \
  -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "== d8 =="
# shellcheck disable=SC2046
"$BT/d8" --min-api 24 --lib "$ANDROID_JAR" \
  --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
test -f "$OUT/dex/classes.dex"

echo "== masukkan classes.dex =="
cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
python3 - "$OUT/with-dex.apk" "$OUT/dex/classes.dex" <<'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
PY

echo "== zipalign =="
"$BT/zipalign" -f -p 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"

echo "== sign (debug key) =="
KEYSTORE="$OUT/debug.keystore"
keytool -genkeypair -v \
  -keystore "$KEYSTORE" -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Android Debug,O=DzaWrt,C=ID" >/dev/null 2>&1
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android \
  --key-pass pass:android --out dist/DzaWrt-Universal.apk "$OUT/aligned.apk"

echo "== verifikasi =="
"$BT/apksigner" verify --verbose dist/DzaWrt-Universal.apk
"$BT/aapt2" dump badging dist/DzaWrt-Universal.apk | head -5
python3 - <<'PY' | tee dist/isi-apk.txt
import zipfile
with zipfile.ZipFile("dist/DzaWrt-Universal.apk") as z:
    for n in z.namelist():
        print(n)
PY
grep -q '^classes.*\.dex$' dist/isi-apk.txt
if grep -q '^lib/.*/.*\.so$' dist/isi-apk.txt; then
  echo 'Ada library native khusus; APK tidak diklaim universal penuh.'; exit 1
fi
rm -f dist/*.idsig
cd dist && sha256sum DzaWrt-Universal.apk > SHA256SUMS.txt
{
  echo "## Download"
  echo
  echo "[Download APK Android Universal di Release ini](https://github.com/Wongkeren/DzaWrt-Build-Android-Universal/releases/tag/android)"
  echo
  echo "## Hasil build"
  echo
  echo "- Satu APK dex universal DzaWrt 1.0 (versionCode 1), minSdk 24, targetSdk $TARGET_SDK."
  echo "- File: \`DzaWrt-Universal.apk\` ($(du -h DzaWrt-Universal.apk | cut -f1)), tanpa split ABI dan tanpa library native khusus (.so), terverifikasi dari isi APK."
  echo "- Tanggal build (UTC): $(date -u '+%Y-%m-%d %H:%M')"
  echo
  echo "## Update / isi"
  echo
  echo "- Aplikasi contoh/template pembuktian jalur build Android universal DzaWrt, bukan aplikasi final."
  echo "- Tiap run menerbitkan Release baru bertag unik; Release lama tetap tersimpan di GitHub; builder tidak pernah menghapus atau menimpa hasil apa pun, penghapusan hanya manual oleh pemilik repo."
  echo
  echo "## Syarat dan langkah pasang"
  echo
  echo "Syarat: HP Android 7.0 ke atas. APK ini aplikasi contoh/template, bukan aplikasi final."
  echo
  echo "1. Unduh DzaWrt-Universal.apk, cocokkan SHA256."
  echo "2. Buka file APK, izinkan pasang dari sumber ini bila diminta."
  echo "3. Tekan Pasang, lalu Buka."
  echo "4. Build baru ditolak karena tanda tangan beda: hapus aplikasi lama dulu, baru pasang."
  echo
  echo "## Kelemahan / belum teruji"
  echo
  echo "- Ditandatangani debug key yang dibuat baru tiap build, jadi memasang build berikutnya di atas build lama bisa ditolak Android; hapus aplikasi lama dulu bila begitu."
  echo "- Belum diuji di semua merek/model HP; klaim universal hanya soal arsitektur, bukan jaminan semua perangkat."
  echo "- Isi aplikasi masih contoh sederhana."
  echo
  echo "## SHA256"
  echo
  echo '```'
  cat SHA256SUMS.txt
  echo '```'
} > notes.md
ls -lh DzaWrt-Universal.apk
echo "Selesai: dist/DzaWrt-Universal.apk"
