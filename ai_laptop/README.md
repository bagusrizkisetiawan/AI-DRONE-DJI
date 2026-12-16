# AI laptop PERISAI PILOT (Python)

Program Python yang berjalan di laptop dan mengendalikan follow-me lewat aplikasi PERISAI PILOT:

```
Drone DJI ─▶ Aplikasi Android ──RTSP (video)──────────────▶ Laptop: pilot_ai.py
                   ▲                                           YOLO → tracker → hitung putar/maju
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

Ukurannya sekitar 1 GB karena PyTorch ikut terpasang. Model `yolo11n.pt` (5 MB) diunduh otomatis saat pertama kali dijalankan. Di Mac Apple Silicon, YOLO otomatis memakai GPU (MPS). Di laptop dengan NVIDIA, otomatis memakai CUDA kalau PyTorch versi CUDA terpasang.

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
| `--device` | otomatis | `cpu`, `mps`, atau `cuda:0` |
| `--conf` | 0.35 | Ambang keyakinan deteksi |
| `--imgsz` | 640 | Ukuran input YOLO |
| `--rate` | 15 | Laju kirim perintah per detik (5–25) |
| `--no-window` | | Tanpa jendela video |

Setiap detik program mencetak satu baris status, misalnya:

```
[ai] app=OK video=OK deteksi=14.4fps orang=2 kunci=4 tracking yaw= -18.3 maju=+0.00
```

## Isi folder

| File | Isi |
|---|---|
| `pilot_ai.py` | Program utama: baca pesan aplikasi, deteksi, keputusan, kirim perintah, jendela |
| `perisai_ai/video.py` | Pembaca RTSP yang hanya menyimpan frame terbaru (tidak menumpuk jeda) |
| `perisai_ai/detector.py` | YOLO, hanya kelas orang |
| `perisai_ai/tracker.py` | Tracker IoU sederhana yang memberi ID tetap ke tiap orang |
| `perisai_ai/follow.py` | Otak follow: kunci target, target hilang, video basi, hitung putar/maju. Sama dengan `:core:aipilot` di aplikasi |
| `perisai_ai/link.py` | Klien WebSocket ke aplikasi, tersambung ulang otomatis |
| `perisai_ai/protocol.py` | Format pesan JSON |
| `tests/` | Unit test logika (tanpa YOLO/OpenCV) |

Jalankan test:

```bash
python3 -m unittest discover -s tests -t .
```

Untuk mengganti AI, cukup ubah `detector.py` (model lain) atau `follow.py` (cara menghitung gerak). Bagian lain tidak perlu disentuh selama pesan `cmd` tetap dikirim.

## Protokol WebSocket (versi 1)

Alamat: `ws://<IP-ponsel>:8765/pilot?token=<TOKEN>`. Hanya satu laptop yang boleh tersambung. Token salah ditolak dengan kode 4401, sambungan kedua ditolak dengan kode 4409.

Semua pesan berupa JSON teks. Koordinat dinormalkan 0–1, `x`,`y` adalah pojok kiri atas kotak.

**Laptop → aplikasi**

```json
{"type":"hello","name":"YOLO yolo11n.pt (mps)","protocol":1}
{"type":"cmd","seq":1042,"yaw":12.5,"forward":0.0,"state":"tracking"}
{"type":"tracks","seq":1041,"boxes":[{"id":3,"x":0.41,"y":0.20,"w":0.12,"h":0.45,"conf":0.87}],"locked":3,"fps":14.4}
```

- `cmd` dikirim terus 10–20x per detik, **juga saat diam** (`yaw` 0). Ini berfungsi sebagai detak jantung.
- `yaw` dalam °/detik (positif = putar kanan), `forward` dalam m/detik (positif = maju).
- `state`: `tracking` (target terlihat), `lost` (target hilang), `stale` (video macet), `none` (belum ada kunci).
- `seq` harus naik. Pesan dengan `seq` lama dibuang.

**Aplikasi → laptop**

```json
{"type":"hello","app":"PERISAI PILOT","protocol":1,"rateHz":10,"limits":{"maxYaw":30,"maxForward":1.0,"allowForward":false}}
{"type":"video","rtsp":["rtsp://perisai:perisai@192.168.1.20:8554/live"]}
{"type":"lock","id":3,"x":0.47,"y":0.38}
{"type":"unlock"}
{"type":"status","follow":true,"drone":{"flying":true,"vs":true,"alt":2.5,"battery":81,"heading":-31},"limits":{"maxYaw":30,"maxForward":1.0,"allowForward":false}}
```

`status` dikirim 5x per detik. `limits` adalah batas dari Pengaturan aplikasi, dan laptop memakainya juga.

## Pengaman (dijalankan aplikasi, bukan laptop)

- Perintah hanya diteruskan ke drone kalau follow menyala, ada target terkunci, dan laptop melaporkan `tracking`. Selain itu drone hover.
- Perintah lebih tua dari 500 ms, atau laptop terputus: drone hover, follow mati, kunci dilepas, status **AI TERPUTUS**.
- Putar dibatasi sesuai Pengaturan. Maju/mundur diabaikan kecuali "izinkan maju" dinyalakan, dan mundur maksimal separuh kecepatan maju.
- **STOP · HOVER · RC** dan RC selalu menang atas laptop.

## Batasan

- **Jeda video.** Laptop melihat video beberapa ratus milidetik lebih lambat dari layar ponsel (encoding RTSP + WiFi). Karena itu kotak di aplikasi sedikit tertinggal, dan putaran drone perlu dibatasi agar tidak berayun. Program hanya mengukur umur frame sejak diterima laptop, bukan sejak direkam kamera.
- **WiFi menentukan.** Kalau sinyal putus lebih dari 500 ms, drone otomatis hover.
- **Tracker sederhana.** Orang yang tertutup atau keluar layar lebih dari 2 detik mendapat ID baru dan harus dikunci ulang.
