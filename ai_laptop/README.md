# AI laptop PERISAI PILOT (Python)

Program Python yang berjalan di laptop dan mengendalikan follow-me lewat aplikasi PERISAI PILOT:

```
Drone DJI ─▶ Aplikasi Android ──RTSP (video)──────────────▶ Laptop: pilot_ai.py
                   ▲                                           YOLO → BoT-SORT → Galeri Orang → hitung putar/maju
                   └──────── WebSocket (perintah 15x/detik) ◀──┘
                   │
       Pengaman di aplikasi: batas kecepatan, watchdog 500 ms, STOP, RC
                   ▼
            Virtual Stick ─▶ drone
```

Operator tetap mengunci orang dengan **mengetuknya di aplikasi**. Laptop hanya menghitung perintah. Aplikasi yang memutuskan apakah perintah itu dijalankan.

## Pasang (sekali)

Butuh Python 3.10 atau lebih baru. Dari folder `ai_laptop`:

```bash
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
```

Ukurannya sekitar 1 GB karena PyTorch ikut terpasang. Saat pertama kali dijalankan, dua model diunduh otomatis (butuh internet sekali saja): `yolo11n.pt` (5 MB, pendeteksi orang) dan `yolo26n-reid.onnx` (9,9 MB, pengenal rupa orang). Keduanya dari Ultralytics di GitHub. Di Mac Apple Silicon, YOLO otomatis memakai GPU (MPS). Di laptop dengan NVIDIA, otomatis memakai CUDA kalau PyTorch versi CUDA terpasang.

## Jalankan

1. Di aplikasi, masuk mode Simulasi atau DJI, lalu di panel **AI ASSISTANT** pilih **LAPTOP**.
2. Kartu **AI LAPTOP** menampilkan token dan perintah yang siap disalin. Siaran RTSP menyala otomatis.
3. Di laptop (WiFi yang sama dengan ponsel), jalankan perintah dari kartu itu, contohnya:

```bash
.venv/bin/python pilot_ai.py --app 192.168.1.20 --token K7QX2M
```

4. Setelah status di aplikasi berubah jadi **TERSAMBUNG**, kotak orang dari YOLO muncul di video aplikasi.
5. Take off, ketuk orang untuk mengunci, lalu tekan **MULAI FOLLOW**.

Di laptop juga muncul jendela video. Klik orang untuk mengunci dari laptop, tekan `U` untuk melepas kunci, dan `Q` untuk keluar. Pakai `--no-window` kalau tidak butuh jendela.

### Dari emulator Android

Emulator tidak bisa dihubungi langsung dari laptop. Teruskan dulu port-nya:

```bash
adb forward tcp:18765 tcp:8765
```

```bash
adb forward tcp:18554 tcp:8554
```

```bash
.venv/bin/python pilot_ai.py --app 127.0.0.1 --ws-port 18765 --rtsp-port 18554 --token K7QX2M
```

### Pilihan

| Pilihan | Default | Arti |
|---|---|---|
| `--app` | (wajib) | IP ponsel |
| `--token` | (wajib) | Token dari kartu AI LAPTOP |
| `--ws-port` | 8765 | Port WebSocket aplikasi |
| `--ws` | | URL WebSocket lengkap, menggantikan `--app`/`--token`/`--ws-port` |
| `--rtsp` | dari aplikasi | URL RTSP lengkap, kalau ingin memakai sumber lain |
| `--rtsp-port` | dari aplikasi | Ganti port RTSP (mis. saat `adb forward`) |
| `--udp` | TCP | RTSP lewat UDP |
| `--model` | `yolo11n.pt` | Model YOLO lain, mis. `yolo11s.pt` (lebih akurat, lebih berat) |
| `--reid-model` | `yolo26n-reid.onnx` | Model pengenal rupa orang |
| `--video` | | Putar berkas video sebagai pengganti RTSP (uji tanpa drone) |
| `--device` | otomatis | `cpu`, `mps`, atau `cuda:0` |
| `--conf` | 0.35 | Ambang keyakinan deteksi |
| `--imgsz` | 640 | Ukuran input YOLO |
| `--rate` | 15 | Laju kirim perintah per detik (5–25) |
| `--no-window` | | Tanpa jendela video |

Setiap detik program mencetak satu baris status, misalnya:

```
[ai] app=OK video=OK deteksi=14.4fps orang=2 kunci=4 tracking  yaw= -18.3 maju=+0.00 cari=- cocok=- ingat=3
```

- `kunci=4 tracking`: nomor target dan keadaannya. Keadaannya bisa `none` (belum ada kunci), `tracking` (target terlihat), `search` (target keluar frame, sedang dicari), `candidate` (ada orang mirip, menunggu operator), `lost` (menyerah setelah 20 detik), atau `stale` (video macet).
- `cari=`: sisa detik mencari.
- `cocok=`: kemiripan orang paling mirip dengan target (0–1). 0,75 ke atas dianggap orang yang sama.
- `ingat=`: berapa orang yang sedang diingat galeri (paling banyak 50).

Kalau program tidak bisa memuat model pengenal orang, ia berhenti sebelum tersambung ke aplikasi dan menjelaskan sebabnya.

## Isi folder

| File | Isi |
|---|---|
| `pilot_ai.py` | Program utama: baca pesan aplikasi, deteksi, keputusan, kirim perintah, jendela |
| `perisai_ai/video.py` | Pembaca RTSP yang hanya menyimpan frame terbaru (tidak menumpuk jeda) |
| `perisai_ai/person_tracker.py` | YOLO (hanya orang) + tracker BoT-SORT, yang tetap stabil walau kamera berputar |
| `perisai_ai/botsort_perisai.yaml` | Pengaturan BoT-SORT |
| `perisai_ai/appearance.py` | Ciri orang: sidik rupa dari `yolo26n-reid.onnx` + warna baju dan celana |
| `perisai_ai/person_gallery.py` | Galeri Orang: memberi setiap orang **nomor tetap** dan mengingat cirinya |
| `perisai_ai/hunter.py` | Memori target: mencari target yang hilang, kandidat, menyerah setelah 20 detik |
| `perisai_ai/follow.py` | Hitung putar/maju dari posisi kotak target. Sama dengan `:core:aipilot` di aplikasi |
| `perisai_ai/tracker.py` | Tipe data kotak dan orang |
| `perisai_ai/link.py` | Klien WebSocket ke aplikasi, tersambung ulang otomatis |
| `perisai_ai/protocol.py` | Format pesan JSON |
| `tests/` | Unit test logika (tanpa YOLO/OpenCV) |

Jalankan test:

```bash
python3 -m unittest discover -s tests -t .
```

Untuk mengganti AI, cukup ubah `person_tracker.py` (pendeteksi lain) atau `follow.py` (cara menghitung gerak). Bagian lain tidak perlu disentuh selama pesan `cmd` tetap dikirim.

## Nomor tetap

Setiap orang yang terlihat mendapat nomor yang tidak berubah: kalau #3 keluar layar lalu masuk lagi, ia tetap #3.

- Orang yang baru muncul berlabel `#?` paling lama 1 detik, selama AI mencocokkannya dengan orang yang pernah terlihat.
- Nomor lama dipakai lagi hanya kalau kemiripannya ≥ 0,75, unggul ≥ 0,15 dari orang lain, dan menang 3 frame berturut-turut. Kalau ragu, AI memberi **nomor baru**, bukan nomor orang lain.
- Nomor target yang sedang dikunci hanya dikembalikan oleh Memori Target (`hunter.py`), bukan oleh galeri. Orang yang pernah terlihat satu gambar dengan target tidak pernah dikunci ulang otomatis: paling jauh jadi KANDIDAT. Ini mencegah kunci pindah saat dua orang berpapasan.
- Paling banyak 50 orang diingat. Orang yang 10 menit tidak terlihat dilupakan, kecuali target yang sedang dikunci.
- Ciri hanya disimpan di memori selama program berjalan. Tidak ada gambar yang disimpan, dan wajah tidak dipakai.
- Di bawah sekitar 3 fps deteksi, AI tidak sempat mengumpulkan 3 frame dalam 1 detik, jadi orang lebih sering mendapat nomor baru.

## Protokol WebSocket (versi 2)

Alamat: `ws://<IP-ponsel>:8765/pilot?token=<TOKEN>`. Hanya satu laptop yang boleh tersambung. Token salah ditolak dengan kode 4401, sambungan kedua ditolak dengan kode 4409, dan versi protokol yang berbeda ditolak dengan kode 4426 (program AI lalu berhenti dan memberi tahu cara memperbaikinya).

Semua pesan berupa JSON teks. Koordinat dinormalkan 0–1, `x`,`y` adalah pojok kiri atas kotak.

**Laptop → aplikasi**

```json
{"type":"hello","name":"YOLO yolo11n.pt + ReID (mps)","protocol":2}
{"type":"cmd","seq":1042,"yaw":12.5,"forward":0.0,"state":"tracking"}
{"type":"cmd","seq":1043,"yaw":15.0,"forward":0.0,"state":"search","searchLeft":18.4}
{"type":"tracks","seq":1041,"boxes":[{"id":3,"x":0.41,"y":0.20,"w":0.12,"h":0.45,"conf":0.87},{"id":-12,"x":0.70,"y":0.25,"w":0.10,"h":0.40,"conf":0.80,"pending":true},{"id":5,"x":0.10,"y":0.22,"w":0.11,"h":0.42,"conf":0.84,"match":0.62}],"locked":3,"fps":14.4,"candidate":5,"target":{"colors":"baju merah, celana hitam","reacquired":false}}
```

- `cmd` dikirim terus 10–20x per detik, **juga saat diam** (`yaw` 0). Ini berfungsi sebagai detak jantung.
- `yaw` dalam °/detik (positif = putar kanan), `forward` dalam m/detik (positif = maju).
- `state`: `tracking` (target terlihat), `search` (target keluar frame, dicari), `candidate` (ada orang mirip, menunggu operator), `lost` (menyerah setelah 20 detik), `stale` (video macet), `none` (belum ada kunci).
- `searchLeft`: sisa detik mencari, hanya saat `search`/`candidate`.
- `id` di kotak adalah **nomor tetap**. Kotak yang belum dikenal memakai nomor negatif sementara dan `"pending":true` (label `#?` di aplikasi).
- `match`: kemiripan kotak itu dengan target (0–1), dikirim saat mencari. `candidate`: nomor orang mirip yang menunggu konfirmasi, atau `null`.
- `target`: ciri target (`colors`) dan apakah baru saja ditemukan lagi (`reacquired`). Tidak dikirim kalau belum ada kunci.
- `seq` harus naik. Pesan dengan `seq` lama dibuang.

**Aplikasi → laptop**

```json
{"type":"hello","app":"PERISAI PILOT","protocol":2,"rateHz":10,"limits":{"maxYaw":30,"maxForward":1.0,"allowForward":false}}
{"type":"video","rtsp":["rtsp://perisai:perisai@192.168.1.20:8554/live"]}
{"type":"lock","id":3,"x":0.47,"y":0.38}
{"type":"unlock"}
{"type":"status","follow":true,"drone":{"flying":true,"vs":true,"alt":2.5,"battery":81,"heading":-31},"limits":{"maxYaw":30,"maxForward":1.0,"allowForward":false}}
```

`status` dikirim 5x per detik. `limits` adalah batas dari Pengaturan aplikasi, dan laptop memakainya juga.

## Pengaman (dijalankan aplikasi, bukan laptop)

- Perintah hanya diteruskan ke drone kalau follow menyala, ada target terkunci, dan laptop melaporkan `tracking`. Saat `search`, hanya putaran yang diteruskan (tanpa maju). Saat `candidate` drone hover. Saat `lost` drone hover dan follow dimatikan. Selain itu drone hover.
- Perintah lebih tua dari 500 ms, atau laptop terputus: drone hover, follow mati, kunci dilepas, status **AI TERPUTUS**.
- Putar dibatasi sesuai Pengaturan. Maju/mundur diabaikan kecuali "izinkan maju" dinyalakan, dan mundur maksimal separuh kecepatan maju.
- **STOP · HOVER · RC** dan RC selalu menang atas laptop.

## Batasan

- **Jeda video.** Laptop melihat video beberapa ratus milidetik lebih lambat dari layar ponsel (encoding RTSP + WiFi). Karena itu kotak di aplikasi sedikit tertinggal, dan putaran drone perlu dibatasi agar tidak berayun. Program hanya mengukur umur frame sejak diterima laptop, bukan sejak direkam kamera.
- **WiFi menentukan.** Kalau sinyal putus lebih dari 500 ms, drone otomatis hover.
- **Pengenalan ulang tidak 100% tepat.** Orang yang jauh, ganti jaket, atau terus membelakangi kamera bisa mendapat nomor baru. Kalau ragu, AI menandai kotak "mirip NN%?" dan menunggu operator mengetuknya, daripada mengikuti orang yang salah.
- **Setelah HILANG** (20 detik tidak ditemukan), AI tidak mengunci ulang sendiri. Operator memilih lagi lalu menekan MULAI FOLLOW.
