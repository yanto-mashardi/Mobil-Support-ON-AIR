# Pengujian v0.1.0

## Level A — CI

- Gradle wrapper, Android compileSdk 36, JDK 17.
- Unit test URL (valid/invalid), rentang bitrate/FPS, redaksi toString, dan backoff.
- `assembleDebug` menghasilkan APK Android yang bisa dipasang.
- Artifact test dan APK hanya dinyatakan valid setelah workflow sukses; kompilasi belum berarti streaming berhasil.

## Level B — perangkat Android / relay staging

| ID | Skenario | Kriteria lulus |
|---|---|---|
| M01 | Install APK API 26+ | Aplikasi terbuka tanpa crash |
| M02 | Izin kamera/mikrofon ditolak | Tidak streaming, pesan yang jelas |
| M03 | Preview belakang/depan | Video benar, Stop/background menutup preview idle |
| M04 | Start 720p/25fps | Relay menerima H.264; preview stabil |
| M05 | Mic aktif/nonaktif | AAC terdengar saat aktif; tidak ada track audio saat nonaktif |
| M06 | RTMP auth | Credential valid diterima; penolakan jelas tanpa kebocoran URL |
| M07 | RTMPS | Handshake TLS berhasil dengan sertifikat server yang sah |
| M08 | Jaringan putus 30 detik | Retry terjadwal, kembali LIVE setelah jaringan pulih |
| M09 | Stop ketika reconnect | Tidak ada percobaan ulang berikutnya; publisher hilang |
| M10 | Layar mati 30 menit, lalu 2 jam | Relay terus menerima frame; suhu aman; OS tidak menghentikan layanan |
| M11 | Activity keluar dan dibuka ulang | Streaming bertahan, preview muncul kembali, Stop bekerja |
| M12 | 480p/1080p, 15/30/60fps | Format yang didukung perangkat valid; format tidak didukung memberi gagal jelas |
| M13 | Input mikrofon USB/jack | Track audio sesuai perangkat/rute OS |
| M14 | Orientasi portrait/landscape | Receiver menampilkan arah yang benar |
| M15 | Stabilitas 8 jam | Tidak ada watermark, batas waktu buatan, crash, atau kebocoran resource yang teramati |
| M16 | Pengaturan non-secret | Persist antar aplikasi; endpoint/key tidak masuk DataStore |
| M17 | CCTV production baseline | Tidak ada perubahan/pemutusan publisher CCTV atau BIMA2 |

## Hasil pemeriksaan pengembangan awal

- API RootEncoder 2.6.5 (GenericStream, StreamBase, Camera2Source, ConnectChecker, GenericStreamClient, UrlParser) diperiksa pada sumber GitHub resmi.
- Source server dan auth skenario deployment diperiksa dari repository ON-AIR--CCTV.
- CI menemukan wrapper lama dari RootEncoder tidak lolos checksum resmi. Diganti dengan wrapper dan skrip resmi Gradle v8.14.3; validasi CI tetap diaktifkan.
- Build lokal tidak dapat dijalankan hingga selesai karena lingkungan pengembangan tidak dapat mengunduh distribusi Gradle (Network is unreachable). GitHub Actions harus menjalankan Level A.
- CI awal gagal di setup SDK karena paket tools usang; paket SDK ditentukan eksplisit, dan setup SDK pada percobaan ketiga berhasil.
- Level B belum dikerjakan karena membutuhkan perangkat dan relay staging.
