# DzaWrt Build Android Universal

Build aplikasi Android profesional oleh **DzaWrt** — developer mandiri OpenWrt dan aplikasi pendamping router. Satu APK universal untuk semua arsitektur HP, dibangun dan diverifikasi langsung di GitHub Actions.

## Keahlian

- Aplikasi Android pendamping perangkat OpenWrt
- Build APK universal tanpa split ABI
- Verifikasi isi APK secara otomatis di pipeline build
- Otomasi build dan rilis yang rapi dan dapat diulang

## Aplikasi

- **JarvisWrt** (`jarviswrt/`) — remote OpenWrt untuk HP Android v4.4 dan PC Windows v4.0: status, perintah suara/tombol, terminal SSH, Web UI LuCI, File Manager, mode Lokal (LAN) dan Jauh (Tailscale). Versi HP v4.4 membawa daemon Tailscale tertanam supaya bisa tersambung dari jauh tanpa membuka aplikasi Tailscale terpisah (login tailnet sekali, sesudah itu otomatis), tombol Simpan IP + Key sekali simpan, dan versi tampil di tampilan utama. Ini aplikasi asli DzaWrt; detail di `jarviswrt/README.md`. Catatan jujur: v4.4 sudah terbit resmi di Release, bukti uji di HP menyusul.
- **Contoh universal** (`android/`) — aplikasi contoh/template pembuktian jalur build satu APK untuk semua arsitektur.

## Fitur

- Satu APK tanpa split ABI — tidak ada APK arm64/arm32/x86 terpisah yang membingungkan. Contoh universal murni dex tanpa library native. JarvisWrt HP sejak v4.4 memuat satu library native, daemon Tailscale tertanam `lib/arm64-v8a/libtailscale.so`, jadi mode Jauh tertanam khusus HP arm64; mode Lokal tetap jalan dari dex-nya.
- Verifikasi otomatis: APK wajib berisi `classes*.dex`. Contoh universal **gagal** build bila ditemukan library native khusus (`lib/*/*.so`); JarvisWrt wajib memuat `lib/arm64-v8a/libtailscale.so`.
- Hasil build diterbitkan ke Release baru bertag unik: JarvisWrt `jarviswrt-<tanggal>-run<id>` (APK HP + exe PC + `SHA256SUMS.txt`), contoh universal `android-<tanggal>-run<id>`.
- Tiap run menerbitkan Release baru bertag unik; Release lama tetap tersimpan di GitHub; builder tidak pernah menghapus atau menimpa hasil apa pun, penghapusan hanya manual oleh pemilik repo.

## Cara kerja

1. JDK 17 dan Android SDK bawaan runner GitHub dipakai apa adanya, tanpa unduhan tambahan.
2. APK dibangun manual dengan aapt2 + javac + d8 + zipalign + apksigner dari source aplikasi terpilih; aplikasi PC Windows di-cross-compile dengan Go.
3. Isi APK diverifikasi sesuai aturan universal di atas.
4. APK dan checksum diterbitkan ke Release.

## Cara pakai

Buka tab **Actions** → **Build Android Universal** → **Run workflow** → pilih aplikasi (`jarviswrt` atau `contoh-universal`) → unduh hasil dari **Releases**, verifikasi SHA256, lalu pasang.

## Syarat dan langkah pasang (pemula)

Syarat JarvisWrt: HP Android 8.0 ke atas (minSdk 26; mode Jauh tertanam butuh HP arm64) atau PC Windows 64-bit, plus agen JarvisWrt di OpenWrt. Mode Jauh HP bisa memakai Tailscale tertanam di aplikasi (login sekali) atau aplikasi Tailscale terpisah; mode Jauh PC tetap memakai Tailscale di PC dan OpenWrt. Syarat contoh universal: HP Android 7.0 ke atas (minSdk 24).

Langkah berurutan:

1. Unduh file aplikasi pilihan Anda dan `SHA256SUMS.txt` dari Release, cocokkan SHA256-nya.
2. Buka file APK di HP. Bila diminta, izinkan pasang aplikasi dari sumber ini (browser/file manager Anda).
3. Tekan Pasang, lalu Buka.
4. Bila memasang build baru ditolak karena tanda tangan berbeda, hapus aplikasi lama dulu, baru pasang yang baru. Ini terjadi bila build memakai debug key sekali pakai (GitHub Secrets keystore belum diisi pemilik repo).

## Mengganti aplikasi

Source aplikasi lain dapat menggantikan isi folder `android/` selama tetap tanpa split ABI dan tanpa library native khusus. Keystore dan kredensial signing tidak disimpan di repositori; gunakan GitHub Secrets bila diperlukan.

## Catatan penting

- APK belum ditandatangani untuk distribusi Play Store. Signing konsisten hanya bila pemilik repo mengisi GitHub Secrets keystore JarvisWrt; tanpa itu debug key sekali pakai dipakai dan catatan Release menyatakannya.
- Universal berarti satu APK tanpa split ABI, bukan jaminan semua versi Android. Versi Android minimum mengikuti `minSdk` aplikasi terpilih, dan Tailscale tertanam JarvisWrt khusus arm64.
- Pasang APK hanya dari Release repositori ini dan selalu verifikasi checksum-nya.

## Dukungan

Pertanyaan, laporan masalah, dan permintaan fitur silakan dibuka melalui tab **Issues** di repositori ini. Sertakan model HP, versi Android, dan keterangan masalah agar dapat ditindaklanjuti dengan cepat.

---

**DzaWrt** — OpenWrt builder & developer mandiri untuk STB Amlogic dan jaringan rumahan.

## Lisensi

Kode DzaWrt di repositori ini dilisensikan di bawah GNU General Public License v3.0 (GPL-3.0), lihat file `LICENSE`. Komponen pihak ketiga yang dipakai atau dibundel tetap tunduk pada lisensi masing-masing.
