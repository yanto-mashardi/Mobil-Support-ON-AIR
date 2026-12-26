# Integrasi VPS tanpa mengganggu produksi

## Temuan dari kode server

Repository [ON-AIR--CCTV](https://github.com/yanto-mashardi/ON-AIR--CCTV) branch main memuat:

- `config/mediamtx.yml`: baseline relay RTMP pada 127.0.0.1:1936 dan path `broadcast-test`.
- `scripts/prepare-live.py`: membentuk konfigurasi runtime dengan `rtmpAddress: 0.0.0.0:1936`, auth internal publisher camera, read loopback, path `broadcast-test` dengan `overridePublisher: false`.
- `docs/LIVE_CCTV.md`: publisher VIGI mengirim ke relay 1936 menggunakan query `user=camera&pass=...`. Dashboard membaca RTMP lokal, mengirim ke YouTube.
- BIMA2 menggunakan relay sendiri. Jangan mengubah 1935/8554 atau layanan BIMA2.

Ini hasil membaca repository, bukan inspeksi runtime sebenarnya.

## Tahapan penerimaan

1. Administrator VPS memeriksa konfigurasi efektif dan status `broadcast-relay.service` secara read-only. Pastikan firewall, auth, resource dan publisher CCTV.
2. Untuk staging, gunakan relay lokal/terpisah yang sah. Apabila akan menambah path `live/mobile-01` pada relay produksi, lakukan setelah persetujuan eksplisit dan backup. Buat kredensial publisher khusus mobile yang hanya diizinkan pada path tersebut; pembaca dibatasi ke loopback atau jaringan privat. Jangan mengizinkan anonymous publish, jangan buka firewall secara global, jangan mengubah publisher CCTV.
3. Di HP: URL `rtmp://IP-VPS:1936/live/mobile-01?user=mobile&pass=PASSWORD` (placeholder), 720p/25fps/1500kbps, audio sesuai tujuan.
4. Jalankan Start dan konfirmasi relay menerima H.264 serta AAC bila diaktifkan. Contoh read-only (dengan path staging yang benar) melalui terminal VPS:

   ```bash
   timeout 15s ffprobe -v error -show_entries stream=codec_type,codec_name,width,height,r_frame_rate -of json rtmp://127.0.0.1:1936/live/mobile-01
   ```

5. Putuskan jaringan HP, sambungkan kembali, amati retry dan pemulihan. Tekan Stop dan pastikan publisher sudah hilang. Uji layar mati 30 menit, kemudian 2 jam, periksa suhu serta hasil receiver.
6. Integrasi pemilihan input dashboard/server merupakan tahap terpisah setelah uji penerimaan berhasil. Tidak ada perubahan deployment yang dilakukan oleh repo mobile.

## Catatan protokol

RootEncoder 2.6.5 parser memisahkan RTMP app dan stream name. Untuk query credential gunakan path minimal dua segmen seperti `live/mobile-01`. Path lama satu segmen `broadcast-test` memiliki parsing query yang berbeda; jangan menganggap kompatibilitas terverifikasi. Tes media server memastikan query sampai ke MediaMTX dan auth bekerja. Gunakan VPN atau RTMPS untuk akses publik bila konfigurasi server mendukung; jangan mempublikasikan credential.

Rollback: hentikan aplikasi mobile. Untuk perubahan server di masa depan, restore hanya konfigurasi staged yang diubah sesuai persetujuan operator; jangan restart servis lain.
