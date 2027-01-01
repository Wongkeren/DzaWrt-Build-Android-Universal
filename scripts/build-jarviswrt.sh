#!/usr/bin/env bash
# Build JarvisWrt: APK Android universal + aplikasi PC Windows (cross-compile).
# APK manual aapt2+javac+d8+zipalign+apksigner, tanpa Gradle/unduhan SDK.
# Signing: bila env JARVISWRT_KEYSTORE_BASE64 terisi (GitHub Secrets),
# keystore itu dipakai agar tanda tangan konsisten. Bila kosong, debug key
# sekali pakai dibuat baru.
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

echo "== Tailscale tertanam (tailscaled userspace, PIE arm64) =="
# v4.3: satu binary daemon+CLI dari sumber resmi Tailscale,
# userspace-networking + SOCKS5 lokal, tunnel hanya JarvisWrt.
TS_VER="v1.106.6"
TS_LIB="$APP/app/jniLibs/arm64-v8a/libtailscale.so"
mkdir -p "$(dirname "$TS_LIB")"
# v4.4: paksa rebuild bila binary lama belum memuat guard nil
# netmap (penanda di samping lib).
if [ -s "$TS_LIB" ] && [ ! -f "$TS_LIB.nilguard" ]; then
  rm -f "$TS_LIB"
fi
if [ ! -s "$TS_LIB" ]; then
  command -v go >/dev/null || { echo "Go tidak ditemukan untuk tailscaled tertanam"; exit 1; }
  TS_SRC="$ROOT/.cache-tailscale-src"
  if [ ! -d "$TS_SRC/.git" ]; then
    rm -rf "$TS_SRC"
    git clone --depth 1 --branch "$TS_VER" \
      https://github.com/tailscale/tailscale.git "$TS_SRC"
  fi
  # v4.4 akar loop login: ipnlocal setControlClientStatusLocked
  # dereference curNetMap nil (local.go:2089) saat status login
  # pertama (Persist/WantRunning) datang sebelum netmap —
  # daemon panic nil pointer sesudah node terdaftar, restart
  # kembali NeedsLogin, login berulang. Guard nil di sumber.
  python3 - "$TS_SRC/ipn/ipnlocal/local.go" <<'PY'
import sys
p = sys.argv[1]
s = open(p).read()
old = """	if prefsChanged {
		// Prefs will be written out if stale; this is not safe unless locked or cloned.
		if err := b.pm.SetPrefs(prefs.View(), ipn.NetworkProfile{
			MagicDNSName: curNetMap.MagicDNSSuffix(),
			DomainName:   curNetMap.DomainName(),
			DisplayName:  curNetMap.TailnetDisplayName(),
		}); err != nil {"""
new = """	if prefsChanged {
		// Prefs will be written out if stale; this is not safe unless locked or cloned.
		// DzaWrt v4.4: curNetMap can be nil on the first login
		// status (before any netmap); guard against nil panic.
		var np ipn.NetworkProfile
		if curNetMap != nil {
			np = ipn.NetworkProfile{
				MagicDNSName: curNetMap.MagicDNSSuffix(),
				DomainName:   curNetMap.DomainName(),
				DisplayName:  curNetMap.TailnetDisplayName(),
			}
		}
		if err := b.pm.SetPrefs(prefs.View(), np); err != nil {"""
if old in s:
    open(p, "w").write(s.replace(old, new, 1))
    print("guard nil netmap diterapkan")
elif "DzaWrt v4.4" in s:
    print("guard nil netmap sudah ada")
else:
    sys.exit("pola local.go tidak ditemukan; guard gagal")
PY
  (cd "$TS_SRC" && GOOS=android GOARCH=arm64 CGO_ENABLED=0 \
    go build -buildmode=pie \
    -tags 'ts_include_cli ts_omit_ssh ts_omit_systray ts_omit_drive ts_omit_webclient ts_omit_acme ts_omit_appconnectors ts_omit_captiveportal ts_omit_bird ts_omit_oauthkey' \
    -trimpath -ldflags '-s -w' -o "$TS_LIB" ./cmd/tailscaled)
  touch "$TS_LIB.nilguard"
fi
ls -lh "$TS_LIB"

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
python3 - "$OUT/with-dex.apk" "$OUT/dex/classes.dex" "$TS_LIB" <<'PY'
import sys, zipfile
apk, dex, tslib = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
    z.write(tslib, "lib/arm64-v8a/libtailscale.so")
PY
"$BT/zipalign" -f -p 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"

if [ -n "${JARVISWRT_KEYSTORE_BASE64:-}" ]; then
  echo "== sign (keystore dari GitHub Secrets) =="
  printf '%s' "$JARVISWRT_KEYSTORE_BASE64" | base64 -d > "$OUT/release.keystore"
  "$BT/apksigner" sign --ks "$OUT/release.keystore" \
    --ks-pass "pass:${JARVISWRT_KEYSTORE_PASSWORD:-android}" \
    --key-pass "pass:${JARVISWRT_KEY_PASSWORD:-${JARVISWRT_KEYSTORE_PASSWORD:-android}}" \
    --out dist/JarvisWrt-v4.4.apk "$OUT/aligned.apk"
  rm -f "$OUT/release.keystore"
else
  echo "== sign (debug key sekali pakai) =="
  keytool -genkeypair -v -keystore "$OUT/debug.keystore" \
    -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=DzaWrt,C=ID" >/dev/null 2>&1
  "$BT/apksigner" sign --ks "$OUT/debug.keystore" --ks-pass pass:android \
    --key-pass pass:android --out dist/JarvisWrt-v4.4.apk "$OUT/aligned.apk"
fi

echo "== verifikasi APK =="
"$BT/apksigner" verify --verbose dist/JarvisWrt-v4.4.apk
"$BT/aapt2" dump badging dist/JarvisWrt-v4.4.apk > "$OUT/badging.txt"
head -5 "$OUT/badging.txt"
python3 - <<'PY' | tee dist/isi-apk.txt
import zipfile
with zipfile.ZipFile("dist/JarvisWrt-v4.4.apk") as z:
    for n in z.namelist():
        print(n)
PY
grep -q '^classes.*\.dex$' dist/isi-apk.txt
grep -q '^lib/arm64-v8a/libtailscale\.so$' dist/isi-apk.txt || {
  echo 'libtailscale.so tertanam tidak ada di APK'; exit 1; }
rm -f dist/*.idsig

echo "== build PC Windows (Go cross-compile) =="
command -v go >/dev/null || { echo "Go tidak ditemukan"; exit 1; }
go version
(cd jarviswrt/pc && GOOS=windows GOARCH=amd64 CGO_ENABLED=0 \
  go build -trimpath -ldflags "-s -w -H windowsgui" \
  -o "$ROOT/dist/JarvisWrt-PC-Setup.exe" .)
ls -lh dist/JarvisWrt-PC-Setup.exe

cd dist && sha256sum JarvisWrt-v4.4.apk JarvisWrt-PC-Setup.exe > SHA256SUMS.txt
{
  echo "# JarvisWrt HP v4.4 + PC v4.4"
  echo
  echo "## What's new"
  echo
  echo "- JarvisWrt for Android v4.4 and JarvisWrt for Windows PC v4.4 in one release."
  echo "- Fixed embedded Tailscale login loop: daemon nil-netmap panic after registration patched at source; same login URL is not reopened."
  echo "- Embedded Tailscale daemon restarts automatically (max 3x) if it crashes after login; full panic log shown on failure."
  echo "- Embedded Tailscale daemon auto-starts when the app opens; login page opens instantly (streaming) like OpenWrt login, with fast failure messages."
  echo "- Embedded Tailscale (userspace, JarvisWrt-only tunnel): remote mode connects without opening the Tailscale app; first login via browser or auth key."
  echo "- Remote OpenWrt control from phone and PC: status, voice and button commands, SSH terminal, LuCI Web UI, and File Manager."
  echo "- Local mode on LAN and Remote mode over Tailscale, with automatic Local-first detection."
  echo "- Reboot and poweroff actions with confirmation."
  echo
  echo "## Pembaruan"
  echo
  echo "- JarvisWrt Android v4.4 dan JarvisWrt PC Windows v4.4 dalam satu rilis."
  echo "- Loop login Tailscale tertanam diperbaiki: panic nil-netmap daemon sesudah registrasi dipatch di sumber; URL login sama tidak dibuka berulang."
  echo "- Daemon Tailscale tertanam restart otomatis (maks 3x) bila crash sesudah login; log panic utuh tampil bila gagal."
  echo "- Daemon Tailscale tertanam langsung aktif saat aplikasi dibuka; halaman login langsung terbuka (streaming) seperti login OpenWrt, gagal-cepat dengan pesan jelas."
  echo "- Tailscale tertanam (userspace, tunnel khusus JarvisWrt): mode Jauh konek tanpa membuka aplikasi Tailscale; login pertama lewat browser atau auth key."
  echo "- Kontrol OpenWrt jarak jauh dari HP dan PC: status, perintah suara dan tombol, terminal SSH, Web UI LuCI, dan File Manager."
  echo "- Mode Lokal di LAN dan mode Jauh lewat Tailscale, dengan deteksi otomatis Lokal lebih dulu."
  echo "- Aksi reboot dan poweroff dengan konfirmasi."
  echo
  echo "## SHA256SUMS"
  echo
  sed 's/^/    /' SHA256SUMS.txt
} > notes.md
echo "Selesai: dist/JarvisWrt-v4.4.apk + dist/JarvisWrt-PC-Setup.exe"
