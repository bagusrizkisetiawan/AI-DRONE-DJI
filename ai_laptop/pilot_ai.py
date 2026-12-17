"""AI laptop PERISAI PILOT.

Alur: video RTSP dari ponsel → YOLO + BoT-SORT mendeteksi dan melacak orang →
Galeri Orang memberi nomor tetap (ciri rupa + warna baju/celana, hanya di RAM) →
Pemburu mengikuti orang yang dikunci, mencarinya kalau hilang, dan mengunci
ulang hanya kalau yakin → perintah putar/maju dikirim ke aplikasi lewat
WebSocket 15x per detik. Aplikasi memeriksa setiap perintah dan tetap menjadi
penentu akhir (batas kecepatan, STOP, RC).

Contoh:
    python pilot_ai.py --app 192.168.1.20 --token K7QX2M

Operator mengunci orang dengan mengetuknya di aplikasi (atau klik di jendela
laptop). Tombol di jendela: U = lepas kunci, Q = keluar.
"""

from __future__ import annotations

import argparse
import queue
import sys
import time

import cv2

from perisai_ai.appearance import Appearance, ReidEncoder, ReidUnavailable, color_signature
from perisai_ai.hunter import Hunter, HunterDecision
from perisai_ai.link import AppLink
from perisai_ai.person_gallery import PersonGallery
from perisai_ai.person_tracker import YoloPersonTracker
from perisai_ai.protocol import PROTOCOL, PROTOCOL_MISMATCH, cmd_message, hello_message, rtsp_url_for, tracks_message
from perisai_ai.tracker import Track

WINDOW = "PERISAI PILOT - AI laptop"


def parse_args() -> argparse.Namespace:
    p = argparse.ArgumentParser(description="AI laptop PERISAI PILOT: baca RTSP dari ponsel, deteksi orang (YOLO), kirim perintah follow lewat WebSocket.")
    p.add_argument("--app", help="IP ponsel, lihat panel AI LAPTOP di aplikasi (mis. 192.168.1.20)")
    p.add_argument("--token", help="token di panel AI LAPTOP")
    p.add_argument("--ws-port", type=int, default=8765, help="port WebSocket aplikasi (default 8765)")
    p.add_argument("--ws", help="URL WebSocket lengkap; menggantikan --app/--token/--ws-port")
    p.add_argument("--rtsp", help="URL RTSP lengkap; default dikirim aplikasi setelah tersambung")
    p.add_argument("--rtsp-port", type=int, help="ganti port RTSP dari aplikasi (mis. saat memakai adb forward)")
    p.add_argument("--video", help="putar berkas video ini (uji tanpa drone); pesan video dari aplikasi diabaikan")
    p.add_argument("--udp", action="store_true", help="RTSP lewat UDP (default TCP, lebih tahan WiFi buruk)")
    p.add_argument("--model", default="yolo11n.pt", help="model YOLO (default yolo11n.pt, diunduh otomatis sekali)")
    p.add_argument("--reid-model", default="yolo26n-reid.onnx", help="model pengenal orang (default yolo26n-reid.onnx)")
    p.add_argument("--device", help="cpu / mps / cuda:0 (default otomatis)")
    p.add_argument("--conf", type=float, default=0.35, help="ambang keyakinan deteksi")
    p.add_argument("--imgsz", type=int, default=640, help="ukuran input YOLO")
    p.add_argument("--rate", type=float, default=15.0, help="laju kirim perintah per detik (10–20)")
    p.add_argument("--no-window", action="store_true", help="tanpa jendela video (mis. di server)")
    args = p.parse_args()
    if not args.ws and not (args.app and args.token):
        p.error("isi --app dan --token (lihat panel AI LAPTOP di aplikasi), atau --ws")
    args.rate = min(max(args.rate, 5.0), 25.0)
    return args


def ws_url(args: argparse.Namespace) -> str:
    return args.ws or f"ws://{args.app}:{args.ws_port}/pilot?token={args.token}"


def app_host(args: argparse.Namespace) -> str:
    if args.app:
        return args.app
    from urllib.parse import urlsplit

    return urlsplit(args.ws).hostname or "127.0.0.1"


class Meter:
    """Laju per jendela 1 detik."""

    def __init__(self) -> None:
        self.count = 0
        self.start = time.monotonic()
        self.rate = 0.0

    def tick(self, now: float) -> float | None:
        self.count += 1
        if now - self.start < 1.0:
            return None
        self.rate = self.count / (now - self.start)
        self.count, self.start = 0, now
        return self.rate


def _dashed_rect(frame, p1, p2, color, dash: int = 8) -> None:
    (x1, y1), (x2, y2) = p1, p2
    for x in range(x1, x2, dash * 2):
        cv2.line(frame, (x, y1), (min(x + dash, x2), y1), color, 2)
        cv2.line(frame, (x, y2), (min(x + dash, x2), y2), color, 2)
    for y in range(y1, y2, dash * 2):
        cv2.line(frame, (x1, y), (x1, min(y + dash, y2)), color, 2)
        cv2.line(frame, (x2, y), (x2, min(y + dash, y2)), color, 2)


def box_label(track: Track, hunter: Hunter) -> str:
    if track.id == hunter.locked_id:
        return f"TARGET #{track.id}"
    if track.id == hunter.candidate_id:
        match = hunter.matches.get(track.id)
        return f"mirip {match:.0%}?" if match is not None else "mirip?"
    return "#?" if track.id < 0 else f"#{track.id}"


def draw(frame, hunter: Hunter, decision: HunterDecision, now: float, link_ok: bool, det_fps: float):
    h, w = frame.shape[:2]
    for track in hunter.tracks:
        b = track.box
        locked = track.id == hunter.locked_id
        candidate = track.id == hunter.candidate_id and not locked
        color = (80, 220, 80) if locked else (0, 200, 255) if candidate else (255, 200, 0)
        p1, p2 = (int(b.left * w), int(b.top * h)), (int(b.right * w), int(b.bottom * h))
        if candidate:
            _dashed_rect(frame, p1, p2, color)
        else:
            cv2.rectangle(frame, p1, p2, color, 3 if locked else 1)
        cv2.putText(frame, box_label(track, hunter), (p1[0], max(p1[1] - 6, 12)), cv2.FONT_HERSHEY_SIMPLEX, 0.5, color, 1, cv2.LINE_AA)
    cv2.drawMarker(frame, (w // 2, h // 2), (200, 200, 200), cv2.MARKER_CROSS, 18, 1)
    state = decision.state.upper()
    if decision.search_left_s is not None:
        state += f" ({decision.search_left_s:.0f} dtk)"
    if hunter.reacquired(now):
        state += " | DITEMUKAN LAGI"
    lines = [
        f"APP {'TERSAMBUNG' if link_ok else 'TERPUTUS'} | deteksi {det_fps:.0f} fps | ingat {hunter.gallery.size} orang",
        f"{state} | kunci {('#' + str(hunter.locked_id)) if hunter.locked_id is not None else '-'} | "
        f"yaw {decision.yaw:+.1f} deg/s | maju {decision.forward:+.2f} m/s",
        f"ciri: {hunter.target_description() or '-'}",
        "klik orang = kunci | U = lepas | Q = keluar",
    ]
    for i, text in enumerate(lines):
        y = 20 + i * 20
        cv2.putText(frame, text, (8, y), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (0, 0, 0), 3, cv2.LINE_AA)
        cv2.putText(frame, text, (8, y), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (255, 255, 255), 1, cv2.LINE_AA)
    return frame


def outgoing_matches(hunter: Hunter, now: float) -> dict[int, float]:
    """Skor kemiripan per kotak untuk aplikasi; saat target baru ditemukan lagi, skornya ikut."""
    matches = dict(hunter.matches)
    if hunter.locked_id is not None and hunter.reacquired(now) and hunter.reacquired_score is not None:
        matches[hunter.locked_id] = hunter.reacquired_score
    return matches


def appearances_for(frame, tracks: list[Track], ids: set[int], encoder: ReidEncoder) -> dict[int, Appearance]:
    """Ciri rupa + warna hanya untuk kotak yang diminta (satu panggilan ReID untuk semuanya)."""
    chosen = [t for t in tracks if t.id in ids]
    if not chosen:
        return {}
    embeddings = encoder.embed(frame, [t.box for t in chosen])
    return {t.id: Appearance(e, color_signature(frame, t.box)) for t, e in zip(chosen, embeddings)}


def main() -> int:
    args = parse_args()
    url = ws_url(args)
    host = app_host(args)

    print(f"[ai] memuat model {args.model}…")
    tracker = YoloPersonTracker(args.model, device=args.device, conf=args.conf, imgsz=args.imgsz)
    print(f"[ai] model siap di {tracker.device}")
    try:
        encoder = ReidEncoder(args.reid_model)
    except ReidUnavailable as exc:
        print(f"[ai] model pengenal orang tidak bisa dimuat: {exc}. Jalankan sekali dengan internet (lihat docs/menjalankan.html).")
        return 2
    print(f"[ai] pengenal orang siap ({args.reid_model})")

    link = AppLink(url, hello=hello_message(f"YOLO {args.model} + ReID ({tracker.device})"))
    link.start()

    gallery = PersonGallery()
    hunter = Hunter(gallery)
    reader = None
    rtsp_url = args.rtsp or args.video
    last_frame_id = 0
    seq = 0
    det_meter = Meter()
    period = 1.0 / args.rate
    last_log = 0.0
    decision = HunterDecision(Hunter.NONE, 0.0, 0.0, None)
    clicks: queue.Queue = queue.Queue()
    last_view = None

    if not args.no_window:
        cv2.namedWindow(WINDOW, cv2.WINDOW_NORMAL)
        cv2.setMouseCallback(WINDOW, lambda event, x, y, *_: clicks.put((x, y)) if event == cv2.EVENT_LBUTTONDOWN else None)

    def start_reader(new_url: str):
        nonlocal reader
        if reader is not None:
            reader.stop()
        from perisai_ai.video import LatestFrameReader

        reader = LatestFrameReader(new_url, transport="udp" if args.udp else "tcp")
        reader.start()

    if rtsp_url:
        start_reader(rtsp_url)

    try:
        while True:
            started = time.monotonic()
            if link.fatal:
                return 2

            # 1. Pesan dari aplikasi.
            while True:
                try:
                    message = link.inbox.get_nowait()
                except queue.Empty:
                    break
                kind = message.get("type")
                if kind in ("_connected", "_disconnected"):
                    # Sesi baru di aplikasi = kunci lama tidak berlaku. Nomor orang tetap diingat.
                    hunter.unlock()
                    tracker.reset()
                    gallery.forget_tracks()
                elif kind == "video" and not (args.rtsp or args.video):
                    new_url = rtsp_url_for(message.get("rtsp") or [], host, args.rtsp_port)
                    if new_url and new_url != rtsp_url:
                        rtsp_url = new_url
                        start_reader(rtsp_url)
                    elif not new_url and rtsp_url is None:
                        print("[ai] siaran RTSP di aplikasi belum berjalan, menunggu…")
                elif kind == "lock":
                    ok = hunter.lock(message.get("id"), message.get("x"), message.get("y"), time.monotonic())
                    print(f"[ai] operator mengunci #{hunter.locked_id}" if ok else "[ai] orang yang diketuk tidak ditemukan")
                elif kind == "unlock":
                    hunter.unlock()
                    print("[ai] kunci dilepas operator")
                elif kind in ("hello", "status"):
                    if kind == "hello" and message.get("protocol") != PROTOCOL:
                        print(f"[app] {PROTOCOL_MISMATCH}")
                        return 2
                    hunter.follow.apply_limits(message.get("limits"))

            # 2. Deteksi pada frame terbaru (sekali per frame baru).
            now = time.monotonic()
            frame, frame_id, captured_at = reader.latest() if reader else (None, 0, None)
            if frame is not None and frame_id != last_frame_id:
                last_frame_id = frame_id
                tracks = tracker.update(frame, now)
                wanted = gallery.wanted_ids(tracks, now)
                if hunter.wanted_ids(now):
                    # Selama mencari, semua orang dinilai terhadap target.
                    wanted |= {t.id for t in tracks}
                appearances = appearances_for(frame, tracks, wanted, encoder)
                gallery.update(tracks, appearances, now)
                labeled = {gallery.label_of(tid): a for tid, a in appearances.items()}
                hunter.on_frame(gallery.label(tracks), labeled, now)
                det_meter.tick(now)
                seq += 1
                target = None
                if hunter.locked_id is not None:
                    target = {"colors": hunter.target_description(), "reacquired": hunter.reacquired(now)}
                link.send(
                    tracks_message(
                        seq,
                        hunter.tracks,
                        hunter.locked_id,
                        det_meter.rate,
                        outgoing_matches(hunter, now),
                        hunter.candidate_id,
                        target,
                    )
                )
                last_view = frame

            # 3. Keputusan, dikirim setiap siklus (juga saat diam) sebagai detak jantung.
            now = time.monotonic()
            video_age = (now - captured_at) if captured_at is not None else None
            decision = hunter.decide(now, video_age)
            seq += 1
            link.send(cmd_message(seq, decision))

            # 4. Jendela laptop.
            if not args.no_window:
                while not clicks.empty():
                    cx, cy = clicks.get()
                    if last_view is not None:
                        vh, vw = last_view.shape[:2]
                        if hunter.lock_at(cx / vw, cy / vh, time.monotonic()):
                            print(f"[ai] dikunci dari laptop: #{hunter.locked_id}")
                if last_view is not None:
                    cv2.imshow(WINDOW, draw(last_view.copy(), hunter, decision, now, link.connected, det_meter.rate))
                key = cv2.waitKey(1) & 0xFF
                if key in (ord("q"), ord("Q")):
                    break
                if key in (ord("u"), ord("U")):
                    hunter.unlock()

            if now - last_log >= 1.0:
                last_log = now
                left = f"{decision.search_left_s:.0f}" if decision.search_left_s is not None else "-"
                best = f"{max(hunter.matches.values()):.2f}" if hunter.matches else "-"
                locked = hunter.locked_id if hunter.locked_id is not None else "-"
                print(
                    f"[ai] app={'OK' if link.connected else '--'} video={'OK' if video_age is not None and video_age < 1 else '--'} "
                    f"deteksi={det_meter.rate:4.1f}fps orang={len(hunter.tracks)} kunci={locked} "
                    f"{decision.state:<9} yaw={decision.yaw:+6.1f} maju={decision.forward:+.2f} "
                    f"cari={left} cocok={best} ingat={gallery.size}",
                    flush=True,
                )

            time.sleep(max(0.0, period - (time.monotonic() - started)))
    except KeyboardInterrupt:
        pass
    finally:
        # Sambungan ditutup → aplikasi langsung membuat drone hover.
        link.stop()
        if reader is not None:
            reader.stop()
        if not args.no_window:
            cv2.destroyAllWindows()
    return 0


if __name__ == "__main__":
    sys.exit(main())
