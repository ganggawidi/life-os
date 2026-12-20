# Tinjauan keamanan Life OS Vault Preview

Gunakan akun contoh sampai pemeriksaan perangkat dan audit independen selesai.
APK uji memiliki ID aplikasi terpisah dan tidak memiliki izin jaringan. Android
memberi Vault direktori privat dan ruang nama Keystore yang berbeda dari Life OS.
Data Vault berada di noBackupFilesDir. APK rilis Life OS tidak menyertakan modul ini.

Tinjauan statis mencakup AES-256-GCM dari Android Keystore dengan IV yang dibuat
provider, autentikasi format file, operasi tulis via AtomicFile, dan pemeriksaan
ukuran file. Kunci dikaitkan dengan biometrik kuat atau kunci layar. Pembukaan
dan penulisan meminta autentikasi sistem. Sesi UI berakhir setelah 60 detik atau
ketika Activity berhenti. Isi Vault tidak dicatat, dikirim, atau disalin ke clipboard.

Cadangan portabel mengenkripsi semua login dengan AES-256-GCM dan kunci acak 256 bit yang ditampilkan sebagai kode pemulihan. Simpan kode terpisah dari berkas. Kehilangan keduanya membuat pemulihan tidak mungkin.
String di memori JVM tidak dapat dihapus secara terjamin. Keyboard pihak ketiga,
layanan aksesibilitas, perangkat yang dikompromikan, dan penyalinan versi file
terenkripsi terdahulu perlu dipertimbangkan dalam model ancaman. Belum tersedia
sandi utama, autofill browser, simpan otomatis, sinkronisasi, passkey, atau ML-KEM.

## Pemeriksaan perangkat sebelum rilis

- Instal berdampingan dengan Life OS produksi. Cocokkan saldo dan riwayat sebelum
  dan setelah pemasangan. Gunakan kredensial contoh dalam seluruh pengujian.
- Uji Android 11 dan versi yang lebih baru, dengan biometrik kuat dan perangkat
  yang hanya memiliki PIN. Cek pembatalan autentikasi, kunci saat layar mati,
  rotasi, batas sesi, dan pembukaan kembali setelah menghentikan proses.
- Uji tambah, ubah, hapus, dan pemulihan setelah interupsi tulis. Pastikan file rusak
  atau kunci hilang menghasilkan pesan kesalahan tanpa membuat vault kosong.
- Pastikan tangkapan layar, preview recent apps, backup Android, dan akses dari
  aplikasi biasa tidak mengungkap isi Vault.
- Uji ekspor ke penyedia berkas dan pulihkan pada perangkat lain. Pastikan penolakan kode salah, berkas rusak, dan target yang berisi login.
  Tinjau ulang autentikasi tujuan sebelum mengaktifkan pengisian lintas aplikasi.

## Autofill native (uji)

Aktifkan penyedia melalui pengaturan Android, lalu kaitkan login secara eksplisit
ke paket aplikasi terpasang dari editor Vault. Paket dan sidik jari sertifikat
penandatangan saat ini tersimpan bersama login terenkripsi. Jika penandatangan
berubah, Vault meminta pengguna melepas tautan sebelum mengaitkan ulang.

Layanan hanya menerima satu pasangan kolom dengan petunjuk username/password
yang eksplisit dan ID resource dari paket peminta. Form ambigu, beberapa window,
dan struktur yang melaporkan WebView atau domain web ditolak. Respons awal
berisi label layanan generik dan tidak membaca nilai kolom. Activity autentikasi
tidak diekspor dan memeriksa ulang paket, sertifikat, kolom, serta masa berlaku
sebelum mengembalikan dataset. Aplikasi tujuan menerima sandi yang dipilih
pengguna dan bertanggung jawab atas penanganannya.

Uji pengisian pada aplikasi native yang mendukung autofill, pembatalan prompt,
penguncian perangkat, form ambigu, WebView, paket yang mirip, dan pergantian
sertifikat dengan paket tetap. Android dan aplikasi klien perlu diuji langsung
untuk memverifikasi daur hidup prompt dan hasil pengisian. Gunakan akun contoh.
