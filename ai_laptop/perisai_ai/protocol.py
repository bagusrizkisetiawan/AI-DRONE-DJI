"""Pesan WebSocket AI laptop ↔ aplikasi PERISAI PILOT (protokol versi 2).

Spesifikasi lengkap ada di README.md folder ini. Ringkasnya, tiap pesan satu
frame teks JSON dengan field "type"; koordinat ternormalisasi 0..1.

Versi 2: ``id`` kotak adalah nomor tetap dari Galeri Orang (negatif +
``pending`` untuk kotak yang belum dikenal), ditambah ``match``,
``candidate``, ``target``, dan ``searchLeft``. Aplikasi dan AI dengan versi
berbeda tidak boleh tersambung.
"""

from __future__ import annotations

import json
from typing import TYPE_CHECKING
from urllib.parse import urlsplit, urlunsplit

from .tracker import Track

if TYPE_CHECKING:
    from .hunter import HunterDecision

PROTOCOL = 2
PROTOCOL_MISMATCH = (
    "Ditolak aplikasi: versi protokol berbeda. Pastikan aplikasi dan program AI sama-sama versi terbaru."
)


def hello_message(name: str) -> str:
    return json.dumps({"type": "hello", "name": name, "protocol": PROTOCOL})


def cmd_message(seq: int, decision: HunterDecision) -> str:
    message = {
        "type": "cmd",
        "seq": seq,
        "yaw": round(decision.yaw, 2),
        "forward": round(decision.forward, 3),
        "state": decision.state,
    }
    if decision.search_left_s is not None:
        message["searchLeft"] = round(decision.search_left_s, 1)
    return json.dumps(message, allow_nan=False)


def tracks_message(
    seq: int,
    tracks: list[Track],
    locked_id: int | None,
    fps: float | None,
    matches: dict[int, float] | None = None,
    candidate_id: int | None = None,
    target: dict | None = None,
) -> str:
    matches = matches or {}
    boxes = []
    for t in tracks:
        box = {
            "id": t.id,
            "x": round(t.box.left, 4),
            "y": round(t.box.top, 4),
            "w": round(t.box.width, 4),
            "h": round(t.box.height, 4),
            "conf": round(t.confidence, 3),
        }
        if t.id < 0:
            box["pending"] = True
        if t.id in matches:
            box["match"] = round(matches[t.id], 3)
        boxes.append(box)
    message = {"type": "tracks", "seq": seq, "boxes": boxes, "locked": locked_id, "candidate": candidate_id}
    if target is not None:
        message["target"] = {"colors": target.get("colors"), "reacquired": bool(target.get("reacquired"))}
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
