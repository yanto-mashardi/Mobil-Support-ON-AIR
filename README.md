# ON-AIR Mobile

Aplikasi Android untuk mengirim video dan audio kamera langsung ke MediaMTX melalui RTMP/RTMPS. Bagian mobile dari ekosistem [ON-AIR CCTV](https://github.com/yanto-mashardi/ON-AIR--CCTV), dengan kode dan proses pengujian independen.

**Status v0.1.0:** baseline implementasi untuk uji perangkat. Build Android dan uji penerimaan VPS merupakan gate sebelum dinyatakan siap produksi.

## Fitur

- Kamera depan/belakang, pratinjau lokal, H.264, 480p/720p/1080p, 15/25/30/60 FPS, pilihan bitrate 500–4000 kbps.
- Mikrofon opsional, AAC mono 44,1 kHz, 128 kbps. Video-only menggunakan NoAudioSource. Mikrofon eksternal mengikuti rute audio Android; pemilihan input USB/Bluetooth belum diuji.
- RTMP/RTMPS, koneksi ulang otomatis dengan backoff 2/5/10/20/30 detik, watchdog tanpa progres 35 detik.
- Foreground service milik pengguna, notifikasi Stop, partial wake lock selama siaran; dukungan layar mati dibatasi kebijakan perangkat.
- Durasi sesi, bitrate yang dilaporkan RootEncoder, estimasi byte terkirim, status koneksi dan jumlah percobaan ulang.
- DataStore menyimpan profil resolusi, bitrate, FPS, kamera, audio, orientasi, auto reconnect. Endpoint lengkap (yang mungkin memuat stream key) sengaja tidak disimpan.
- Tanpa watermark atau batas durasi yang dirancang aplikasi. Perangkat, jaringan, dan server masih dapat membatasi durasi.

## Instalasi APK (GitHub Actions)

1. Buka tab **Actions** repository ini.
2. Pilih workflow *Build Android APK* pada commit terbaru; pastikan semua langkah sukses.
3. Ambil artifact **ON-AIR-Mobile-v0.1.5-debug**, ekstrak ZIP, instal APK di Android 8.0 (API 26) atau lebih baru.
4. Beri izin kamera; berikan izin mikrofon bila audio hendak dikirim. Izinkan notifikasi agar kontrol Stop mudah dijangkau.
5. Masukkan URL publisher yang sah, pilih **Pratinjau kamera**, lalu **START STREAMING**.
6. Tekan **STOP STREAMING** di aplikasi atau notifikasi untuk menghentikan kamera, mikrofon, jaringan, dan wake lock.

APK debug hanya untuk pengujian internal. Signing rilis yang stabil diperlukan untuk distribusi rutin dan update lintas build. Jangan masukkan secret signing key maupun password ke Git.

## Konfigurasi awal

| Pengaturan | Nilai rekomendasi |
|---|---|
| Video | H.264 1280×720, 25 FPS, 1500 kbps |
| Audio | AAC mono 128 kbps atau nonaktif untuk sumber CCTV tanpa suara |
| Keyframe | 2 detik |
| Orientasi | Landscape |
| Automatic reconnect | Aktif |
| URL uji | `rtmp://IP-VPS:1936/live/mobile-01?user=mobile&pass=PASSWORD` |

URL adalah contoh, bukan endpoint yang otomatis ada. Gunakan path yang diberi izin publisher/read pada relay uji. Bila server mendukung, utamakan RTMPS atau jaringan VPN privat. RTMP biasa tidak mengenkripsi video atau kredensial.

**Jangan langsung publishing ke `broadcast-test` di VPS produksi:** path itu saat ini diperuntukkan bagi publisher CCTV. Kompatibilitas query auth MediaMTX, khususnya path satu segmen, harus diuji secara terisolasi. Dokumen [integrasi](docs/VPS-INTEGRATION.md) berisi langkah dan batasan.

## Build dari Android Studio atau terminal

Prasyarat: JDK 17, Android SDK platform 36, koneksi ke Google Maven, Maven Central, Gradle distributions, dan JitPack.

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Windows:

```bat
gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Teknologi

- Kotlin 2.2.20, Android Gradle Plugin 8.13.0, Gradle wrapper 8.14.3, Jetpack Compose Material 3, DataStore.
- RootEncoder **2.6.5**, pinned untuk konsistensi toolchain dan API yang diperiksa pada tag upstream. Dependency Apache-2.0: [RootEncoder](https://github.com/pedroSG94/RootEncoder/tree/2.6.5). Gradle Wrapper resmi berasal dari [Gradle v8.14.3](https://github.com/gradle/gradle/tree/v8.14.3).
- MediaMTX: penerima stream. Tidak ada konfigurasi produksi atau service server yang diubah oleh project ini.
- [Uji penerimaan](docs/TEST-PLAN.md), [arsitektur](docs/ARCHITECTURE.md).

## v0.1.1 — VPS multisource

Use server `rtmp://IP-VPS:1936`, path `live/mobile-01`, and its individual RTMP username/password from the VPS migration. The app builds the RTMP query privately. Connection success alone is not streaming; the status switches to MENGIRIM after video frames have been sent locally. Confirm the input in the dashboard. In v0.1.2, save the profile once or press Hubungkan to save automatically. RTMP credentials are encrypted using Android Keystore and persist through normal app restarts and compatible APK updates. After video has started, transient network failures retry with capped backoff until stopped; three initial failures or explicit authentication rejection stop retries.

### Signed upgrades

For operational APKs use the permanent signing procedure in [docs/SIGNING.md](docs/SIGNING.md).
The owner runs `scripts/setup-signing.sh` once on a trusted computer to create and back up
the PKCS#12 keystore outside Git, configure encrypted GitHub Actions secrets and pin the
public certificate SHA-256. The script dispatches the Signed Android Release workflow.
Download operational builds only from [GitHub Releases](https://github.com/yanto-mashardi/Mobil-Support-ON-AIR/releases).
The workflow rejects an unexpected signer or non-increasing versionCode. Debug artifacts
are for tests only. The first production-signed APK may require uninstalling an older debug
APK. Subsequent upgrades must use the same package, signer, and increasing versionCode.

## v0.1.3 — Kontrol layar dan pembaruan
Saat streaming, layar tetap aktif. Tombol MATIKAN LAYAR / HEMAT BATERAI meredupkan layar, menyembunyikan preview dan mengizinkan timeout layar Android. Tekan tombol daya HP untuk mematikan layar segera. Setelah membuka kunci, pilih AKTIFKAN LAYAR untuk kembali ke kontrol. Streaming foreground tetap aktif; verifikasi pada perangkat fisik, khususnya pembatasan baterai OEM. Tombol periksa pembaruan memakai API GitHub publik, tidak meminta token, dan menampilkan hasil jika belum ada APK resmi.

## v0.1.4 — Rotasi fisik dan stabilitas pengiriman
Format encoder tetap portrait/landscape sesuai profil. Rotasi GL mengikuti sensor posisi HP; saat kamera tegak dengan output landscape, tampilan dipaskan dengan bidang kosong agar tidak miring atau berubah rasio. Koreksi 90° tersedia saat preview/stream. Bitrate pilihan adalah batas maksimum; start hingga 1000 kbps, turun saat antrean penuh/frame terbuang, naik perlahan saat stabil. Gangguan terakhir ditampilkan tanpa membocorkan endpoint, dan watchdog mengukur progres frame serta byte. Uji orientasi dan jaringan nyata tetap diperlukan.

## v0.1.5 — Bingkai penuh
Bingkai penuh (default) memakai viewport center-crop yang sama pada preview dan encoder: sumber tegak pada output landscape tetap tegak, tanpa sisi hitam, dengan pemotongan atas/bawah. Pilihan Tampilkan utuh mempertahankan seluruh bidang dengan letterbox jika berbeda rasio. Rotasi koreksi dan pilihan bingkai disimpan ke DataStore tanpa menulis ulang kredensial; dapat diubah saat live, tetap berlaku saat reconnect. Uji fisik perangkat tetap diperlukan.

### OSD video (v0.1.6)

Buka **Pengaturan OSD / nama dan waktu**. Aktifkan nama kamera, tanggal, hari,
atau jam secara independen; pilih posisi nama dan kelompok waktu (empat sudut),
format tanggal, ukuran, warna dan bayangan. Tekan **Simpan OSD** (tidak mengubah
profil RTMP), lalu **Pratinjau kamera** atau **Hubungkan**. Pengaturan OSD
disimpan di DataStore dan awalnya nonaktif untuk pengguna yang memperbarui APK.
Jam memakai waktu dan zona waktu lokal HP. Saat posisi nama dan waktu sama,
keduanya ditumpuk. Mode fit menempatkan teks di dalam konten video; mode fill
mengompensasi crop agar teks tidak terpotong.

Filter OpenGL RootEncoder 2.6.5 beroperasi pada video sebelum encoder H.264
dan preview, menggunakan waktu lokal pada GL thread. Bitmap transparan dan
tekstur digunakan ulang, diperbarui ketika teks/geometri berubah; tidak ada
komposisi atau perubahan VPS. Pengaturan OSD dapat diubah saat tidak streaming;
koreksi rotasi/framing tetap dapat dipakai saat streaming.

**Uji perangkat (belum dilakukan oleh CI):** pasang APK signed sebagai update;
periksa profil tetap tersimpan; aktifkan empat elemen; periksa setiap sudut
pada preview dan hasil RTMP/YouTube; uji portrait, landscape, kamera depan/belakang,
fill/fit, koreksi 90/180/270, koneksi ulang, dan siaran 5 menit dengan layar
dimatikan. Periksa jam masih bergerak pada video VPS serta tidak ada teks terbalik,
terpotong atau membeku. CI memeriksa model, format, geometri, build dan signing;
CI bukan bukti keberhasilan perangkat fisik atau kestabilan jaringan.
