"""Pesan WebSocket AI laptop ↔ aplikasi PERISAI PILOT (protokol versi 1).

Spesifikasi lengkap ada di README.md folder ini. Ringkasnya, tiap pesan satu
frame teks JSON dengan field "type"; koordinat ternormalisasi 0..1.
"""

from __future__ import annotations

import json
from urllib.parse import urlsplit, urlunsplit

from .tracker import Track

PROTOCOL = 1


def hello_message(name: str) -> str:
    return json.dumps({"type": "hello", "name": name, "protocol": PROTOCOL})


def cmd_message(seq: int, yaw: float, forward: float, state: str) -> str:
    return json.dumps(
        {"type": "cmd", "seq": seq, "yaw": round(yaw, 2), "forward": round(forward, 3), "state": state},
        allow_nan=False,
    )


def tracks_message(seq: int, tracks: list[Track], locked_id: int | None, fps: float | None) -> str:
    message = {
        "type": "tracks",
        "seq": seq,
        "boxes": [
            {
                "id": t.id,
                "x": round(t.box.left, 4),
                "y": round(t.box.top, 4),
                "w": round(t.box.width, 4),
                "h": round(t.box.height, 4),
                "conf": round(t.confidence, 3),
            }
            for t in tracks
        ],
        "locked": locked_id,
    }
    if fps is not None:
        message["fps"] = round(fps, 1)
    return json.dumps(message, allow_nan=False)


def rtsp_url_for(urls: list, app_host: str, port_override: int | None = None) -> str | None:
    """URL RTSP dari pesan "video" aplikasi, diarahkan ke ``app_host``.

    Aplikasi mengirim satu URL per alamat IP ponsel. Pakai yang host-nya sama
    dengan alamat yang dipakai laptop untuk WebSocket; bila tidak ada (mis.
    lewat adb forward ke 127.0.0.1), ganti host URL pertama.
    """
    urls = [u for u in urls if isinstance(u, str) and u.startswith("rtsp://")]
    if not urls:
        return None
    chosen = next((u for u in urls if urlsplit(u).hostname == app_host), urls[0])
    parts = urlsplit(chosen)
    userinfo = parts.netloc.rsplit("@", 1)[0] + "@" if "@" in parts.netloc else ""
    port = port_override or parts.port
    netloc = f"{userinfo}{app_host}" + (f":{port}" if port else "")
    return urlunsplit((parts.scheme, netloc, parts.path, parts.query, parts.fragment))
