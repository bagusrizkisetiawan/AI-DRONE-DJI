"""Pembaca RTSP yang selalu menyimpan frame TERBARU saja.

OpenCV menyangga frame; kalau AI lebih lambat dari video, frame lama menumpuk
dan AI bereaksi pada keadaan beberapa detik lalu. Di sini satu thread terus
membaca dan hanya frame terakhir yang disimpan, jadi AI selalu memproses
gambar paling baru.
"""

from __future__ import annotations

import os
import threading
import time

import cv2


class LatestFrameReader:
    def __init__(self, url: str, transport: str = "tcp", log=print) -> None:
        self.url = url
        self.transport = transport
        self.log = log
        self._lock = threading.Lock()
        self._frame = None
        self._frame_id = 0
        self._captured_at: float | None = None
        self._running = False
        self._thread: threading.Thread | None = None

    def start(self) -> None:
        # Dibaca OpenCV saat membuka stream: RTSP lewat TCP/UDP, tanpa sangga tambahan.
        os.environ["OPENCV_FFMPEG_CAPTURE_OPTIONS"] = f"rtsp_transport;{self.transport}|fflags;nobuffer|flags;low_delay"
        self._running = True
        self._thread = threading.Thread(target=self._run, name="rtsp-reader", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._running = False

    def latest(self):
        """(frame BGR atau None, nomor frame, waktu frame diterima [time.monotonic])."""
        with self._lock:
            return self._frame, self._frame_id, self._captured_at

    def _run(self) -> None:
        reported_error = False
        while self._running:
            cap = cv2.VideoCapture(
                self.url,
                cv2.CAP_FFMPEG,
                [cv2.CAP_PROP_OPEN_TIMEOUT_MSEC, 5000, cv2.CAP_PROP_READ_TIMEOUT_MSEC, 3000],
            )
            if not cap.isOpened():
                if not reported_error:
                    self.log(f"[video] belum bisa membuka {self.url} — pastikan siaran RTSP di aplikasi berjalan. Mencoba lagi…")
                    reported_error = True
                cap.release()
                time.sleep(2)
                continue
            cap.set(cv2.CAP_PROP_BUFFERSIZE, 1)
            self.log(f"[video] tersambung ke {self.url}")
            reported_error = False
            while self._running:
                ok, frame = cap.read()
                if not ok:
                    self.log("[video] siaran terputus, menyambung ulang…")
                    break
                with self._lock:
                    self._frame = frame
                    self._frame_id += 1
                    self._captured_at = time.monotonic()
            cap.release()
            time.sleep(1)
