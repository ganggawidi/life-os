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

## Pusat Keamanan dan autentikator (uji)

Peringatan sandi dihitung lokal saat Vault terbuka. Pemeriksaan mencakup
panjang kurang dari 15 karakter, daftar kecil sandi umum, dan pemakaian
ulang dengan perbandingan persis. Pemeriksaan ini bukan estimasi entropi
atau deteksi kebocoran.

TOTP menerima kunci Base32 secara manual untuk akun yang memakai HMAC-SHA1,
enam digit, dan periode 30 detik sesuai RFC 6238. Kunci ikut terenkripsi
dalam berkas Vault dan cadangan, dan tidak disertakan dalam hasil autofill.
Kode bergantung pada jam perangkat. Pengguna yang memerlukan faktor
terpisah dapat menyimpan autentikator di perangkat atau aplikasi lain.
Tes memeriksa vektor RFC 6238, peringatan sandi, dan pemulihan kunci TOTP
dari cadangan. UI dan perangkat tetap perlu diuji sebelum rilis.

## Transfer antarperangkat X-Wing (uji)

Tink Android 1.24.0 menjalankan HPKE dengan X-Wing (ML-KEM-768 + X25519),
HKDF-SHA-256 dan ChaCha20-Poly1305. Vault menerima hanya satu kunci publik
dengan parameter transfer yang ditentukan. Vault tidak beralih ke algoritma
lain jika X-Wing tidak tersedia. Dukungan Android memerlukan perangkat
yang kompatibel dengan persyaratan Conscrypt di dokumentasi Tink.

Penerima membuat permintaan berisi kunci publik. Pengirim harus mencocokkan
kode berkas permintaan dari layar penerima sebelum membuat paket. Penerima
harus mencocokkan kode berkas paket dari layar pengirim sebelum memulihkan.
Kode adalah 128 bit pertama dari SHA-256 atas berkas yang bersangkutan.
Bandingkan lewat layar perangkat lain atau saluran tepercaya yang terpisah
dari pengiriman berkas. HPKE sendiri tidak membuktikan identitas pengirim.
Kunci privat penerima hanya ada di memori sesi dan tidak dipulihkan setelah
proses berhenti atau layar Transfer dibuat ulang. Sesi berakhir setelah 10 menit.

Transfer memerlukan autentikasi perangkat dan hanya dapat dipulihkan ke
Vault kosong. Pengiriman berkas memakai pemilih dokumen Android. Modul
Vault tetap tanpa izin jaringan. Sinkronisasi otomatis, Supabase, pencabutan
perangkat, dan audit eksternal belum tersedia. Uji interoperabilitas di dua
perangkat Android yang kompatibel sebelum penggunaan kredensial asli.

Tes interoperabilitas unit memakai distribusi Tink JVM dengan Conscrypt JCE.
APK tetap memakai Tink Android. Perbedaan provider tersebut perlu diuji di HP.

## Integrasi Life OS

Rilis Life OS menampilkan pintasan Vault di Sistem & Pembaruan pada Android 11
atau lebih baru. Database bisnis dan migrasi utama tidak berubah. Vault di rilis
Life OS menyimpan berkas dalam noBackupFilesDir dan memakai alias Keystore
tersendiri, tetapi berbagi identitas aplikasi dan izin proses dengan Life OS.
Pemisahan tersebut tidak memberikan batas keamanan antar-UID. APK preview
terpisah masih memiliki identitas berbeda. Pindahkan data contoh melalui
cadangan terenkripsi bila perlu. Vault di rilis utama tetap berlabel uji.
