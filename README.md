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
- Hasil `DzaWrt-Universal.apk` beserta `SHA256SUMS.txt` diterbitkan ke Release baru bertag unik `android-<tanggal>-run<id>`.
- Tiap run menerbitkan Release baru bertag unik; Release lama tetap tersimpan di GitHub; builder tidak pernah menghapus atau menimpa hasil apa pun, penghapusan hanya manual oleh pemilik repo.

## Cara kerja

1. JDK 17 dan Android SDK bawaan runner GitHub dipakai apa adanya, tanpa unduhan tambahan.
2. APK dibangun manual dengan aapt2 + javac + d8 + zipalign + apksigner dari source di folder `android/`.
3. Isi APK diverifikasi sesuai aturan universal di atas.
4. APK dan checksum diterbitkan ke Release.

## Cara pakai

Buka tab **Actions** → **Build Android Universal** → **Run workflow** → unduh APK dari **Releases**, verifikasi SHA256, lalu pasang di HP Anda.

## Syarat dan langkah pasang (pemula)

Syarat: HP Android 7.0 ke atas (minSdk 24), ruang kosong secukupnya. APK ini aplikasi contoh/template, bukan aplikasi final.

Langkah berurutan:

1. Unduh `DzaWrt-Universal.apk` dan `SHA256SUMS.txt` dari Release, cocokkan SHA256-nya.
2. Buka file APK di HP. Bila diminta, izinkan pasang aplikasi dari sumber ini (browser/file manager Anda).
3. Tekan Pasang, lalu Buka.
4. Bila memasang build baru ditolak karena tanda tangan berbeda, hapus aplikasi lama dulu, baru pasang yang baru. Ini karena APK contoh ditandatangani debug key yang dibuat baru tiap build.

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
