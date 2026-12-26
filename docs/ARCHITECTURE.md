# Arsitektur dan keputusan teknis

Android Activity (Compose) → bound/started StreamingService → GenericStream (RootEncoder) → MediaMTX → dashboard/relay ON-AIR CCTV.

1. Activity meminta izin kamera/mikrofon. Preview membutuhkan izin kamera saja.
2. StreamingService mengelola satu GenericStream dan status StateFlow. Aktivasi publisher terjadi hanya setelah perintah Start dari Activity yang terlihat. Service dipromosikan ke foreground dengan tipe camera dan, bila diperlukan, microphone.
3. Saat UI berhenti terlihat, Surface preview dilepas; publisher yang aktif tetap hidup, service memegang wake lock. Saat UI kembali, Surface baru dilekatkan.
4. Callback koneksi menggunakan generation token untuk mencegah callback encoder lama memulai retry lagi sesudah Stop. Watchdog mendeteksi 35 detik tanpa byte baru. Reconnect membangun ulang engine dengan delay yang dibatasi. Auth error eksplisit menghentikan percobaan. Tidak ada auto-start setelah boot/process death.
5. Stop menghapus retry, melepas engine, wake lock, foreground notification, dan service. UI dapat memulai sesi baru secara eksplisit.
6. Endpoint lengkap tidak ditulis ke DataStore/Log aplikasi, repository, atau CI. URL dapat berisi credential dalam path, query, atau userinfo; jangan gunakan URL produksi saat merekam layar atau membagikan log. Log internal dependency harus diperiksa pada pengujian perangkat sebelum log dibagikan.
7. DataStore menyimpan konfigurasi non-secret. UI menonaktifkan perubahan setting ketika siaran aktif; untuk mengubah kamera/format, Stop lalu Start agar encoding stabil.
8. Statistik byte menggunakan buffer telemetry RootEncoder dan dikumulasi antar koneksi; bukan tagihan bandwidth operator. Status LIVE berarti publisher menerima konfirmasi koneksi, bukan bukti bahwa YouTube menerima siaran.
9. Foreground service dan partial wake lock meningkatkan peluang streaming layar mati, tidak menjamin Android/OEM tidak membunuh process. Doze, thermal throttling, memori dan kebijakan hemat baterai perlu diuji.

## Batas v0.1.0

Belum ada adaptive bitrate, multi-profile server, pemilihan audio input eksplisit, remote camera control, auto-start boot, monitoring suhu, maupun signing release. FPS maksimal yang bisa dicapai tergantung kamera/MediaCodec. Portrait video menggunakan rotation RootEncoder; hasil orientasi wajib diverifikasi pada perangkat.
