# DzaWrt Build Android Universal

Repo khusus **Muse × Farid** untuk membangun aplikasi Android langsung di GitHub Actions milik Farid (Wongkeren).

## Tujuan
Satu APK untuk semua HP: dex universal, **tanpa split ABI**, tanpa library native khusus arsitektur, jadi tidak ada APK arm64/arm32/x86 terpisah yang membingungkan.

## Cara kerja
1. JDK 17 + Android SDK + Gradle 8.9 di runner GitHub.
2. `gradle assembleDebug` dari source di `android/`.
3. Isi APK diverifikasi: wajib ada `classes*.dex`, dan build **gagal** bila ditemukan `lib/*/*.so` native khusus, supaya klaim universal jujur.
4. Hasil `DzaWrt-Universal.apk` + `SHA256SUMS.txt` diterbitkan ke Release `latest-android`; build baru mengganti yang lama.

## Cara pakai
Tab **Actions** → **Build Android Universal** → **Run workflow** → download APK dari **Releases**.

## Mengganti aplikasi
Source aplikasi lain (mis. JarvisWrt/Jarvis) dapat menggantikan isi `android/` selama tetap tanpa split ABI dan tanpa `.so` khusus. Signing release dan keystore jangan disimpan di repo; gunakan GitHub Secrets bila nanti diperlukan.

## Catatan jujur
APK saat ini build debug template dasar Farid, belum release-signed Play Store. Universal berarti arsitektur CPU, bukan jaminan semua versi Android; minSdk mengikuti `android/app/build.gradle`.
