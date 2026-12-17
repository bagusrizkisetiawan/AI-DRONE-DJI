"""AI laptop untuk PERISAI PILOT: deteksi orang dari RTSP dan perintah follow lewat WebSocket."""

import os

# Ultralytics memasang paket yang kurang sendiri (pip) saat model dimuat. Di sini
# dimatikan: semua paket dipasang lewat requirements.txt, supaya tidak ada unduhan
# diam-diam saat program berjalan di lapangan.
os.environ.setdefault("YOLO_AUTOINSTALL", "false")
