"""Sambungan WebSocket ke aplikasi PERISAI PILOT di ponsel.

Satu thread menerima pesan dan memasukkannya ke ``inbox``; loop utama
mengirim perintah lewat ``send``. Kalau sambungan putus, thread menyambung
ulang tiap 2 detik. Selama putus, aplikasi membuat drone hover sendiri.
"""

from __future__ import annotations

import json
import queue
import struct
import threading
import time

import websocket

from .protocol import PROTOCOL_MISMATCH

CLOSE_UNAUTHORIZED = 4401
CLOSE_BUSY = 4409
CLOSE_PROTOCOL = 4426


class AppLink:
    def __init__(self, url: str, hello: str, log=print) -> None:
        self.url = url
        self.hello = hello
        self.log = log
        self.inbox: queue.Queue = queue.Queue()
        self.connected = False
        self.fatal: str | None = None
        self._ws = None
        self._running = False

    def start(self) -> None:
        self._running = True
        threading.Thread(target=self._run, name="app-link", daemon=True).start()

    def stop(self) -> None:
        self._running = False
        ws = self._ws
        if ws is not None:
            try:
                ws.close()
            except Exception:
                pass

    def send(self, text: str) -> None:
        ws = self._ws
        if ws is None:
            return
        try:
            ws.send(text)
        except Exception:
            # Thread penerima yang akan menyadari putusnya sambungan dan menyambung ulang.
            pass

    def _run(self) -> None:
        reported = None
        while self._running:
            try:
                ws = websocket.create_connection(self.url, timeout=5, enable_multithread=True)
            except Exception as exc:  # noqa: BLE001 - semua galat sambung diperlakukan sama
                message = str(exc) or exc.__class__.__name__
                if message != reported:
                    self.log(f"[app] belum tersambung ke {self._safe_url()}: {message}. Mencoba lagi…")
                    reported = message
                time.sleep(2)
                continue

            reported = None
            self._ws = ws
            self.connected = True
            self.log(f"[app] tersambung ke {self._safe_url()}")
            self.inbox.put({"type": "_connected"})
            self.send(self.hello)
            try:
                self._receive(ws)
            except Exception as exc:  # noqa: BLE001
                if self._running:
                    self.log(f"[app] sambungan putus: {exc or exc.__class__.__name__}")
            finally:
                self._ws = None
                self.connected = False
                self.inbox.put({"type": "_disconnected"})
                try:
                    ws.close()
                except Exception:
                    pass
            if self.fatal:
                self._running = False
                break
            time.sleep(1)

    def _receive(self, ws) -> None:
        while self._running:
            opcode, frame = ws.recv_data_frame(True)
            data = getattr(frame, "data", frame)
            if opcode == websocket.ABNF.OPCODE_TEXT:
                text = data.decode("utf-8") if isinstance(data, (bytes, bytearray)) else data
                try:
                    message = json.loads(text)
                except ValueError:
                    continue
                if isinstance(message, dict):
                    self.inbox.put(message)
            elif opcode == websocket.ABNF.OPCODE_CLOSE:
                code, reason = _close_info(data)
                if code == CLOSE_UNAUTHORIZED:
                    self.fatal = f"Ditolak aplikasi: {reason or 'token salah'}. Cek token di panel AI LAPTOP."
                    self.log(f"[app] {self.fatal}")
                elif code == CLOSE_PROTOCOL:
                    self.fatal = PROTOCOL_MISMATCH
                    self.log(f"[app] {self.fatal}")
                elif code == CLOSE_BUSY:
                    self.log(f"[app] Ditolak aplikasi: {reason or 'sudah ada AI lain'}. Mencoba lagi…")
                else:
                    self.log(f"[app] aplikasi menutup sambungan ({code} {reason})")
                return

    def _safe_url(self) -> str:
        # Jangan tampilkan token di log.
        return self.url.split("?", 1)[0]


def _close_info(data) -> tuple[int | None, str]:
    if not isinstance(data, (bytes, bytearray)) or len(data) < 2:
        return None, ""
    code = struct.unpack("!H", bytes(data[:2]))[0]
    return code, bytes(data[2:]).decode("utf-8", errors="replace")
