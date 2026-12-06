# Tata Ujian

Aplikasi Android admin/guru dengan server ujian lokal. Peserta membuka halaman melalui browser pada jaringan Wi-Fi yang sama.

## Fondasi MVP
- Android admin dengan Kotlin dan Jetpack Compose.
- Server HTTP lokal port 8080.
- Portal browser peserta awal dan endpoint `/health`.
- GitHub Actions membangun APK debug.

## Build APK
Buka tab Actions, jalankan workflow **Build Android APK**, lalu unduh artefak `Tata-Ujian-debug-apk`.

## Uji lokal
1. Instal APK pada HP admin.
2. Sambungkan HP admin dan peserta ke Wi-Fi/hotspot yang sama.
3. Tekan Mulai Server.
4. Buka alamat IP yang tampil pada browser peserta.

Fondasi ini belum merupakan sistem ujian lengkap. Login, bank soal, penyimpanan jawaban, timer, dan laporan ditambahkan pada tahap berikutnya.
