# PERISAI PILOT — prototipe AI follow-me untuk drone DJI

Aplikasi Android (landscape) untuk:

1. **Mengendalikan drone DJI** lewat DJI Mobile SDK v5: take off, land, Virtual Stick, telemetri.
2. **Menyiarkan video kamera drone ke server RTSP** di ponsel, supaya bisa dibuka VLC, ffmpeg, OpenCV/Python, dan klien lain di jaringan yang sama.
3. **AI Assistant**: operator mengetuk satu orang di video untuk menguncinya, lalu AI memutar (dan, kalau diizinkan, memajukan) drone agar orang itu tetap di tengah layar. AI-nya bisa berjalan di ponsel (ML Kit) atau **di laptop** (Python + YOLO, lewat RTSP dan WebSocket, lihat [ai_laptop/README.md](ai_laptop/README.md)).

Ada mode **Simulasi**: drone virtual dengan empat orang berjalan (dua berpakaian sama, kadang ada yang berlari). Seluruh alur (kunci target, follow, STOP, RTSP) bisa diuji tanpa perangkat apa pun.

Dokumentasi lengkap untuk pemula (HTML + Bootstrap) ada di folder `docs/`: buka `docs/index.html` di browser.

Proyek ini berdiri sendiri. Aplikasi PERISAI (monorepo `PRODUCT_Surveilance_Apps`) hanya dipakai sebagai contoh: pola integrasi DJI MSDK v5 dan design system-nya disalin ke sini, dan tidak ada ketergantungan build ke monorepo itu.

## Modul

| Modul | Isi | Kenal `dji.*`? |
|---|---|---|
| `:core:model` | Tipe data drone (status koneksi, telemetri, mode), Kotlin murni. Bentuknya mengikuti domain drone PERISAI. | tidak |
| `:core:designsystem` | Tema, warna, font Orbitron, `TacticalCard`, `TacticalDialog`, elemen HUD. Disalin dari `core:ui` PERISAI. | tidak |
| `:core:aipilot` | Otak AI, Kotlin murni: `TargetTracker`, `FollowController`, `AiPilot`, `StickCommand`. Teruji unit. | tidak |
| `:core:rtsp` | Server RTSP/RTP H.264 di ponsel (`LocalRtspServer`), parser protokol, encoder MediaCodec. | tidak |
| `:core:drone` | Kontrak `PilotDrone`, implementasi DJI (`dji/`) dan simulasi (`sim/`), `DroneHub` untuk memilih mode. | **ya, hanya di sini** |
| `:core:vision` | Detektor orang ML Kit on-device dari frame video. | tidak |
| `:core:remote` | Mode AI LAPTOP: server WebSocket (`RemoteControlServer`), protokol JSON, dan `RemotePilot` yang memeriksa perintah dari laptop. Teruji unit. | tidak |
| `:feature:pilot` | Layar Compose: koneksi, pilot (video + overlay + panel AI/RTSP), pengaturan. | tidak |
| `:app` | Application, manifest DJI, Hilt, packaging `.so`. | tidak (memanggil `DjiSdk` milik `:core:drone`) |

Alurnya: `PilotDrone.frames` → detektor (`DetectionSource`) → `AiPilot` → `StickCommand` → `PilotDrone.send()` (Virtual Stick). Ganti drone (DJI ↔ simulasi) atau detektor (posisi simulator ↔ ML Kit) tanpa menyentuh otak AI.

Untuk mode AI LAPTOP, `AiPilot` diganti `RemotePilot`. Keduanya memenuhi antarmuka `PilotBrain` yang sama, jadi layar, tombol STOP, dan pengiriman ke drone tidak berubah: `RTSP → laptop (YOLO) → WebSocket → RemotePilot → StickCommand → PilotDrone.send()`.

Folder `ai_laptop/` (bukan modul Gradle) berisi program Python untuk laptop.

Konfigurasi build bersama ada di `build-logic/` (plugin `pilot.*`: jvm/android library, application, compose, hilt, feature), versi dependency di `gradle/libs.versions.toml`.

## Build dan jalankan

Butuh JDK 17+ dan Android SDK (lokasinya di `local.properties`, dibuat otomatis oleh Android Studio). Buka folder ini langsung di Android Studio, atau dari terminal:

```bash
./gradlew :app:assembleDebug
```

```bash
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
```

Test unit dan cek gaya kode:

```bash
./gradlew test spotlessCheck
```

APK hanya untuk `arm64-v8a` (library native DJI), jadi emulator harus image arm64, misalnya di Mac Apple Silicon. Ukurannya sekitar 158 MB karena library DJI.

### Package, kunci DJI, dan tanda tangan

Semua yang dibutuhkan ada di folder proyek ini. Build tidak membaca apa pun dari monorepo PERISAI.

| | Nilai | Letak |
|---|---|---|
| applicationId | `id.co.tigabersama.surveillance` (sama dengan PERISAI FLY) | `app/build.gradle.kts` |
| Kunci DJI | `DJI_API_KEY` | `secrets.properties` di akar proyek (tidak masuk git) |
| Tanda tangan (debug dan rilis) | keystore uji DJI MSDK, sama dengan PERISAI FLY | `app/msdkkeystore.jks` (tidak masuk git) |

Hal yang perlu diketahui:

- Kunci DJI terikat ke applicationId. Kunci di `secrets.properties` terdaftar untuk `id.co.tigabersama.surveillance`, jadi package dan kunci harus diganti bersamaan.
- Di komputer lain, salin `msdkkeystore.jks` dari proyek PERISAI FLY (`app/drone/`) ke `app/msdkkeystore.jks`. Berkas ini sengaja tidak masuk git karena repo-nya publik.
- Di komputer lain, salin `secrets.properties.example` menjadi `secrets.properties` lalu isi `DJI_API_KEY`. Kalau kosong, build tetap jalan dengan peringatan, dan hanya mode Simulasi yang berguna. Nilai kunci tidak pernah dicetak di log build.
- **PILOT dan PERISAI FLY tidak bisa terpasang bersamaan di satu ponsel.** Package dan tanda tangannya sama, jadi memasang yang satu menggantikan yang lain (data aplikasi tetap). Untuk kembali ke PERISAI FLY, pasang ulang APK PERISAI FLY.
- Untuk memasang berdampingan, pakai package lain dan isi `DJI_API_KEY` dengan kunci yang terdaftar untuk package itu:

```bash
./gradlew :app:assembleDebug -PpilotApplicationId=id.co.alphanusa.perisaipilot
```

### Memakai drone asli

1. Pasang APK ke ponsel yang akan dicolok ke RC DJI.
2. Buka aplikasi dan tekan **SIAPKAN SDK**. Izinkan akses lokasi (dipakai DJI untuk zona terbang). Registrasi pertama butuh internet, dan diulang otomatis saat internet kembali.
3. Colok RC lewat USB dan nyalakan drone. Status **PESAWAT** berubah menjadi TERHUBUNG.
4. Tekan **MASUK LIVE**. Uji dulu dengan DJI Simulator (Pengaturan → DJI Simulator) dengan baling-baling dilepas.
5. Saklar mode RC harus di posisi **N** (Normal) supaya Virtual Stick diterima drone.

## Mode

| Mode | Butuh | Untuk menguji |
|---|---|---|
| **Simulasi** | tidak ada | Logika AI, UI, RTSP, STOP |
| **DJI + DJI Simulator** (Pengaturan → DJI Simulator) | RC + drone, **baling-baling dilepas** | Koneksi SDK, Virtual Stick, arah sumbu, jeda |
| **DJI Live** | RC + drone | Terbang sungguhan |

Urutan uji yang disarankan: Simulasi → DJI Simulator di meja → dalam ruangan, mode putar saja, kecepatan rendah → luar ruangan.

## RTSP

Tekan **MULAI SIARAN** di panel RTSP. URL tampil di panel dan bisa disalin. Default-nya port `8554`, user `perisai`, sandi `perisai` (bisa diubah di Pengaturan).

- Simulasi: `rtsp://perisai:perisai@<IP-ponsel>:8554/live` (server RTSP milik aplikasi, H.264 640×360, 15 fps).
- DJI: `rtsp://perisai:perisai@<IP-ponsel>:8554/streaming/live/1` (server RTSP bawaan MSDK).

Coba dari laptop di WiFi yang sama:

```bash
ffplay -rtsp_transport tcp "rtsp://perisai:perisai@192.168.1.20:8554/live"
```

Dari emulator, teruskan port dulu (`adb forward tcp:18554 tcp:8554`), lalu buka `rtsp://perisai:perisai@127.0.0.1:18554/live`.

Python/OpenCV:

```python
import cv2

cap = cv2.VideoCapture("rtsp://perisai:perisai@192.168.1.20:8554/live", cv2.CAP_FFMPEG)
while True:
    ok, frame = cap.read()
    if not ok:
        break
    cv2.imshow("PERISAI PILOT", frame)
    if cv2.waitKey(1) == ord("q"):
        break
```

## AI LAPTOP (Python)

Pilih **LAPTOP** di panel AI ASSISTANT. Aplikasi menyalakan server WebSocket (port `8765`) dan siaran RTSP, lalu kartu **AI LAPTOP** menampilkan token dan perintah yang siap disalin, misalnya:

```bash
python pilot_ai.py --app 192.168.1.20 --token K7QX2M
```

Token dibuat acak sekali dan disimpan. Port dan token bisa diganti di Pengaturan → AI LAPTOP.

Di mode ini setiap orang mendapat **nomor tetap**: AI laptop mengingat rupa dan warna pakaian setiap orang, jadi orang yang keluar layar lalu kembali tetap memakai nomornya. Kalau target hilang, AI mencarinya selama 20 detik (status MENCARI), lalu mengikutinya lagi kalau yakin (DITEMUKAN LAGI). Kalau ragu, AI bertanya lewat kotak "mirip NN%?" (KANDIDAT?). Cara kerjanya ada di `docs/perhitungan-ai.html`. Cara memasang, menjalankan (termasuk dari emulator), dan spesifikasi protokolnya ada di [ai_laptop/README.md](ai_laptop/README.md).

## Pengaman

- **Default "putar saja"**: drone hanya berputar (yaw), tidak maju/mundur. Maju/mundur diaktifkan di Pengaturan.
- Follow hanya bisa dinyalakan kalau ada target terkunci dan drone sedang terbang.
- Target hilang, video macet, atau tidak ada perintah selama 500 ms membuat drone **hover**.
- **STOP · HOVER · RC** mematikan follow, mengirim hover, dan mematikan Virtual Stick sehingga kendali kembali ke RC. Operator tetap wajib memegang RC.
- **Mode AI LAPTOP**: aplikasi tetap penentu akhir. Perintah laptop dibatasi kecepatannya, dibuang kalau lebih tua dari 500 ms, dan hanya dipakai kalau follow menyala dan target terlihat. Saat AI mencari target, hanya putaran yang diteruskan (tidak pernah maju). KANDIDAT? = hover. TARGET HILANG = hover dan follow mati, tanpa kunci ulang otomatis. Laptop terputus = follow mati, kunci dilepas, drone hover. Hanya satu laptop dengan token yang benar dan versi protokol yang sama (sekarang versi 2) yang bisa tersambung.

## Belum terverifikasi

- **Arah sumbu Virtual Stick** (roll = maju, pitch = kanan pada mode BODY + VELOCITY) belum dicek di drone. Uji dulu di DJI Simulator sebelum mengizinkan maju/mundur.
- **Mode DJI Live belum diuji di perangkat.** Build yang berhasil tidak membuktikan MSDK ter-register: itu baru terbukti saat aplikasi dijalankan dengan RC + drone dan kunci yang valid.
- **Mode AI LAPTOP sudah tersambung ke DJI Mini 3 asli** (video RTSP + deteksi YOLO lewat USB dan WiFi), tapi follow belum diuji sambil terbang. Jeda RTSP bawaan MSDK bisa lebih besar dari simulasi, jadi mulai dengan batas putar rendah.
- **Nomor tetap dan pencarian target belum diuji dengan orang sungguhan.** Di simulasi, YOLO hanya 35–60% yakin pada gambar orang buatan, di bawah batas 60% untuk menyimpan ciri, jadi nomor orang lain di simulasi masih sering berganti. Uji sebenarnya ada di uji Level 1 dengan drone asli.
- **ML Kit bukan detektor orang khusus.** Ia mendeteksi objek umum, lalu kotak tegak dianggap orang. Hasilnya kurang stabil untuk orang kecil atau jauh. Untuk lapangan, pertimbangkan model khusus orang (mis. TFLite/MediaPipe) lewat antarmuka `DetectionSource` yang sama.
