# DzaWrt Build Android Universal

Build aplikasi Android profesional oleh **DzaWrt** — developer mandiri OpenWrt dan aplikasi pendamping router. Satu APK universal untuk semua arsitektur HP, dibangun dan diverifikasi langsung di GitHub Actions.

## Keahlian

- Aplikasi Android pendamping perangkat OpenWrt
- Build APK universal tanpa split ABI
- Verifikasi isi APK secara otomatis di pipeline build
- Otomasi build dan rilis yang rapi dan dapat diulang

## Fitur

- Satu APK untuk semua HP: dex universal, **tanpa split ABI**, tanpa library native khusus arsitektur — tidak ada APK arm64/arm32/x86 terpisah yang membingungkan.
- Verifikasi otomatis: APK wajib berisi `classes*.dex`, dan build **gagal** bila ditemukan library native khusus (`lib/*/*.so`), sehingga klaim universal dapat dipertanggungjawabkan.
- Hasil `DzaWrt-Universal.apk` beserta `SHA256SUMS.txt` diterbitkan ke Release `latest-android`.
- Rilis terbaru saja: build sukses berikutnya mengganti rilis sebelumnya.

## Cara kerja

1. JDK 17, Android SDK, dan Gradle 8.9 disiapkan di runner GitHub.
2. `gradle assembleDebug` dijalankan dari source di folder `android/`.
3. Isi APK diverifikasi sesuai aturan universal di atas.
4. APK dan checksum diterbitkan ke Release.

## Cara pakai

Buka tab **Actions** → **Build Android Universal** → **Run workflow** → unduh APK dari **Releases**, verifikasi SHA256, lalu pasang di HP Anda.

## Mengganti aplikasi

Source aplikasi lain dapat menggantikan isi folder `android/` selama tetap tanpa split ABI dan tanpa library native khusus. Keystore dan kredensial signing tidak disimpan di repositori; gunakan GitHub Secrets bila diperlukan.

## Catatan penting

- APK saat ini adalah build debug dan belum ditandatangani untuk distribusi Play Store.
- Universal berarti arsitektur CPU, bukan jaminan semua versi Android. Versi Android minimum mengikuti `minSdk` di `android/app/build.gradle`.
- Pasang APK hanya dari Release repositori ini dan selalu verifikasi checksum-nya.

## Dukungan

Pertanyaan, laporan masalah, dan permintaan fitur silakan dibuka melalui tab **Issues** di repositori ini. Sertakan model HP, versi Android, dan keterangan masalah agar dapat ditindaklanjuti dengan cepat.

---

**DzaWrt** — OpenWrt builder & developer mandiri untuk STB Amlogic dan jaringan rumahan.
