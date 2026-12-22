# JarvisWrt PC v4.0 - Windows 10 ke atas

Dashboard desktop khusus PC (bukan tampilan HP): sidebar
navigasi, kartu status luas, saklar Remote besar, layanan
per kartu, File Manager tabel lebar, pengaturan dua kolom.
Klik shortcut JarvisWrt PC (atau `JarvisWrt-PC.bat`), jendela
aplikasi JarvisWrt sendiri terbuka - berlogo, TANPA browser
dan TANPA jendela CMD hitam (WebView2 bawaan Windows 10/11;
cadangan jendela aplikasi Edge, terakhir browser biasa).

Setiap tombol beranimasi: efek tekan + ripple, loading
berputar dengan tulisan "Sedang ...", lalu berhasil hijau
atau gagal merah bergetar, plus notifikasi dan catatan
aktivitas. Konfirmasi memakai dialog aplikasi sendiri.

Kontrol jendela lengkap: minimize, maximize, perbesar-
perkecil dari tepi jendela, dan tombol X di pojok.
Tombol "Berhenti & Tutup Aplikasi" di sidebar DAN tombol X
sama-sama menutup jendela dan menghentikan SEMUA proses
JarvisWrt PC bersih (jembatan di dalam exe + anak ssh.exe
dihentikan, port bebas, tidak ada sisa di Task Manager;
STB tidak dimatikan, saklar Remote di STB tidak berubah).

Upgrade bersih dari versi lama: installer menutup jendela
dan jembatan versi lama dulu (termasuk v2.6 mojibake dan
v3.0 yang jembatan PowerShell-nya gagal ParserError), baru
memasang v4.0, jadi tampilan lama tidak pernah muncul lagi.
Sejak v3.1 jembatan jalan DI DALAM exe langsung (server
lokal + ssh.exe), TANPA PowerShell sama sekali: shortcut,
diagnosa, dan cleanup juga tanpa PowerShell, jadi antivirus/
AMSI PowerShell bukan lagi titik gagal. Nomor versi
4.0 tampil di sidebar dan judul jendela.

Tombol Terminal SSH terang AKTIF bila port SSH jalur aktif
terjangkau atau status berhasil dibaca lewat SSH, termasuk di
mode Hanya Terminal+File; gelap TIDAK AKTIF bila jalur itu
tidak terjangkau. Header File Manager ringkas kecil supaya
tabel isi folder lebih tinggi, lega, dan luas.

## Koneksi: Lokal atau Jauh (sekali klik)

- Lokal - PC satu jaringan LAN dengan STB, alamat bawaan
  192.168.1.1, tanpa Tailscale.
- Jauh - dari mana saja lewat Tailscale, isi alamat
  Tailscale STB (100.x.x.x).
- Deteksi Otomatis - mengecek mana yang terjangkau
  (TCP 22) dan mengutamakan Lokal bila bisa.

Dua alamat tersimpan terpisah di PC ini. Isi sekali di menu
Pengaturan: alamat Lokal, alamat Jauh, pengguna SSH (root),
password SSH, kunci JarvisWrt (di STB: `jarviswrt key`).
Syarat: agen JarvisWrt terpasang di STB; untuk Jauh,
Tailscale di PC menyala. Bila ssh.exe belum ada, aktifkan
Pengaturan > Aplikasi > Fitur opsional > OpenSSH Client.

Fitur: status STB (hostname, uptime, RAM, suhu, WAN,
Tailscale, perangkat, parental), saklar Remote ON/OFF,
mode Web UI LuCI / Hanya Terminal+File, layanan
OpenClash/Tomato/Nikki/AdGuard (restart/enable/disable,
yang tidak terpasang ditandai jujur), restart
firewall/rpcd/uhttpd, WiFi on/off, buka Web UI LuCI,
Terminal SSH, File Manager ala Tiny File Manager (dibuka
langsung tampil isi folder penuh dalam tabel Name/Size/
Modified/Perms/Owner/Actions, breadcrumb + parent directory,
bisa urut kolom, pencarian, klik folder masuk, download/
upload banyak berkas + seret-lepas/folder baru/rename/hapus
dengan konfirmasi; rename+perms+owner butuh agen 2.9),
reboot/poweroff satu dialog jelas "Yakin reboot STB
sekarang? Ya/Batal" lalu langsung jalan (token keamanan agen
ditukar otomatis di belakang layar, tanpa dialog kedua dan
tanpa hitung mundur).

Tombol pilihan/status: yang AKTIF terang berwarna, yang
tidak aktif GELAP redup - mode akses, Enable/Disable Web UI,
saklar Remote, Enable/Disable layanan, dan juga Buka Web UI
LuCI (terang bila aktif untuk jalur Lokal/Jauh saat ini) +
Terminal SSH (terang bila SSH STB mendengarkan), lengkap
dengan label AKTIF/TIDAK AKTIF sesudah Cek Status.

Tanpa kedip CMD (v3.9): sekali klik shortcut langsung jendela
aplikasi. Semua proses anak (ssh, netstat, taskkill, tasklist,
reg) jalan tanpa jendela konsol, dan askpass kini helper exe GUI
bukan .bat (askpass .bat lama dipanggil SSH tiap permintaan dan
itulah kedip CMD-nya). Terminal SSH membuka konsolnya sendiri lewat helper
jarviswrt-terminal.exe (CONIN$/CONOUT$ eksplisit + ssh -tt),
jadi prompt STB benar-benar tampil, tidak hitam blank seperti
v3.6. Pra-cek login memakai penanda (bukan perintah "exit"
yang di STB tertentu keluar kode 1 tanpa pesan walau dashboard
jalan): kegagalan tertentu seperti password salah, koneksi
ditolak, STB tidak terjangkau, atau kunci berubah ditampilkan
sebagai sebab jelas di aplikasi, bukan "exit status 1" mentah.
Kegagalan ambigu (SSH berhenti tanpa pesan, PTY/shell ditolak,
koneksi ditutup STB) tetap membuka terminal interaktif dan
helper mencoba shell langsung /bin/ash sebagai cadangan.

Terminal SSH diperbaiki: berkas askpass kini menetap di
folder aplikasi (isinya hanya membaca password dari
environment, password tidak ditulis ke berkas), tidak lagi
dihapus sebelum ssh di jendela baru memakainya - error
"CreateProcessW ssh_askpass ... No such file" hilang.

Bila gagal jalan, aplikasi tidak hilang diam: muncul kotak
pesan berisi sebabnya dan log di
`%LOCALAPPDATA%\JarvisWrtPC\jarviswrt-pc.log`. Ada shortcut
Diagnosa JarvisWrt PC di Desktop.

Kunci keamanan STB berubah (habis flash ulang): aplikasi
menampilkan dialog persetujuan yang jelas. Setujui hanya
bila STB memang baru kamu flash; kunci lama dihapus dari
known_hosts lalu koneksi dilanjutkan otomatis.

Tombol WiFi ON/OFF di Layanan otomatis mengikuti status WiFi
STB sungguhan: halaman Layanan dibuka atau Cek Status ditekan,
PC membaca radio UCI + interface wireless langsung lewat SSH
(perintah tetap baca-saja), jadi WiFi hidup tombol ON langsung
terang dan OFF gelap tanpa klik dulu, WiFi mati sebaliknya.
Ini jalan juga dengan agen lama yang belum melaporkan status
WiFi, tidak perlu menunggu agen baru.

Catatan jujur: v4.0 diuji di sandbox (build Windows PE32+
sukses, go vet bersih Linux+Windows, uji jembatan Go PASS:
ping/versi, halaman, probe, whitelist perintah), belum
dicoba di PC pengguna. Installer belum ditandatangani, jadi Windows
SmartScreen mungkin memperingatkan - pilih "More info" >
"Run anyway" bila yakin. Jembatan hanya mendengar di
127.0.0.1 PC ini. Password SSH dipakai lewat SSH_ASKPASS
dari environment proses ssh dan tidak ditulis ke berkas.

Deteksi Tiny File Manager (v3.9): tombol TinyFM LuCI di halaman
File Manager memindai dulu di mana TinyFM berada di STB — path
hasil pindai agen (menu.d/controller, mis. admin/Nas/tinyfm)
dicoba paling dulu, lalu berurutan admin/system/tinyfm,
admin/Nas/tinyfm, dan variasi lain. Link yang dibuka mengikuti
lokasi yang ketemu; jalur yang ketemu ditampilkan di halaman.

Layanan benar-benar aktif (v4.0): Enable OpenClash/Nikki/Tomato/
AdGuard Home menyalakan flag UCI layanan (enabled/enable) dulu,
lalu init enable + start, lalu proses diverifikasi di STB sampai
10 detik. Berhasil hanya bila proses benar jalan; gagal tampil
sebabnya. Disable mematikan flag UCI + stop + disable dan
memverifikasi proses berhenti. Jalan juga dengan agen lama.
