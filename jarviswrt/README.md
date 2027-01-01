# JarvisWrt — Remote OpenWrt untuk HP dan PC

Aplikasi pendamping **DzaWrt** untuk mengendalikan OpenWrt dari HP Android
dan PC Windows. Ringan, tanpa otak AI, tanpa API key, tanpa kuota.
Bicara ke router lewat alamat aktif: Lokal (LAN rumah, tanpa Tailscale)
atau Jauh (Tailscale), deteksi otomatis mengutamakan Lokal.

## Isi folder

- `android/` — JarvisWrt HP v4.4, package `id.dzawrt.jarviswrt`,
  versionCode 34, minSdk 26. Satu APK tanpa split ABI, memuat daemon
  Tailscale tertanam (`lib/arm64-v8a/libtailscale.so`, userspace) supaya
  mode Jauh bisa konek tanpa membuka aplikasi Tailscale terpisah;
  login tailnet sekali, sesudah itu otomatis. Tombol Simpan IP + Key
  menyimpan sekali, versi tampil di tampilan utama. Library SSH JSch 2.28.9
  (`com.github.mwiede:jsch`, lisensi Revised BSD) di `android/app/lib-jars/`.
- `pc/` — JarvisWrt PC Windows v4.0 (Go, WebView2), jendela aplikasi
  sendiri, bukan jendela CMD.

## Fitur

- Status router, perangkat online, kontrol layanan yang terdeteksi
  terpasang (Nikki, OpenClash, Tomato Tunnel, AdGuard Home, layanan sistem).
- Perintah suara Bahasa Indonesia di HP, semua wajib konfirmasi dulu.
- Terminal SSH seperti Termius, Web UI LuCI di dalam aplikasi,
  File Manager, reboot/poweroff selalu dengan konfirmasi.
- Saklar Remote manual bawaan OFF; router boot bersih ke LuCI dulu.
- Rahasia (kunci agen, password SSH) tersimpan terenkripsi di perangkat,
  tidak pernah masuk repositori ini.

## Build

Di GitHub: tab **Actions** → **Build Android Universal** →
**Run workflow** → aplikasi `jarviswrt`. Hasil `JarvisWrt-v4.4.apk` dan
`JarvisWrt-PC-Setup.exe` beserta `SHA256SUMS.txt` terbit di Release baru
bertag unik; Release lama tidak dihapus builder.

Lokal: `bash scripts/build-jarviswrt.sh` dari akar repositori
(butuh JDK, Android SDK, dan Go).

## Signing APK

Keystore tidak disimpan di repositori. Bila pemilik repo mengisi GitHub
Secrets `JARVISWRT_KEYSTORE_BASE64`, `JARVISWRT_KEYSTORE_PASSWORD`, dan
`JARVISWRT_KEY_PASSWORD`, APK ditandatangani keystore itu dan tanda
tangannya konsisten antar build. Bila Secrets kosong, build memakai
debug key sekali pakai: tanda tangannya berbeda dari build sebelumnya,
sehingga memasang di atas aplikasi lama bisa ditolak Android dan
aplikasi lama harus dihapus dulu.

## Syarat

- HP Android 8.0 ke atas (mode Jauh tertanam butuh HP arm64), atau
  PC Windows 64-bit.
- OpenWrt dengan agen JarvisWrt terpasang (dari builder Package DzaWrt).
- Mode Jauh HP: Tailscale tertanam di aplikasi (login sekali) atau
  aplikasi Tailscale terpisah, plus Tailscale di OpenWrt. Mode Jauh PC
  tetap membutuhkan Tailscale di PC dan di OpenWrt.
- Catatan jujur: v4.4 sudah terbit resmi di Release, bukti uji di HP
  menyusul.
