"""Deteksi + tracking orang dengan BoT-SORT bawaan Ultralytics.

Nomor dari BoT-SORT hanya berlaku sebentar (selama track tersambung).
Nomor yang ditampilkan ke operator adalah nomor tetap dari Galeri Orang.
"""

from __future__ import annotations

import os

from .tracker import Box, Track

DEFAULT_TRACKER_CFG = os.path.join(os.path.dirname(os.path.abspath(__file__)), "botsort_perisai.yaml")


def auto_device() -> str:
    try:
        import torch

        if torch.cuda.is_available():
            return "cuda:0"
        if torch.backends.mps.is_available():
            return "mps"
    except Exception:  # noqa: BLE001
        pass
    return "cpu"


def tracks_from_result(boxes_xyxyn: list, ids: list | None, confs: list, now: float) -> list[Track]:
    """Ubah hasil Ultralytics menjadi Track. Kotak tanpa ID (belum dikonfirmasi tracker) dibuang."""
    if ids is None:
        return []
    tracks = []
    for xyxy, track_id, conf in zip(boxes_xyxyn, ids, confs):
        if track_id is None:
            continue
        tracks.append(Track(id=int(track_id), box=Box(*xyxy).clamped(), confidence=float(conf), last_seen=now, hits=1))
    return tracks


class YoloPersonTracker:
    def __init__(
        self,
        model: str,
        device: str | None,
        conf: float,
        imgsz: int,
        tracker_cfg: str = DEFAULT_TRACKER_CFG,
    ) -> None:
        from ultralytics import YOLO

        self.model = YOLO(model)
        self.device = device or auto_device()
        self.conf = conf
        self.imgsz = imgsz
        self.tracker_cfg = tracker_cfg

    def update(self, frame_bgr, now: float) -> list[Track]:
        result = self.model.track(
            frame_bgr,
            persist=True,
            tracker=self.tracker_cfg,
            classes=[0],
            conf=self.conf,
            imgsz=self.imgsz,
            device=self.device,
            verbose=False,
        )[0]
        boxes = result.boxes
        ids = boxes.id.tolist() if boxes.id is not None else None
        return tracks_from_result(boxes.xyxyn.tolist(), ids, boxes.conf.tolist(), now)

    def reset(self) -> None:
        """Kosongkan keadaan tracker (nomor BoT-SORT mulai lagi)."""
        predictor = getattr(self.model, "predictor", None)
        for tracker in getattr(predictor, "trackers", None) or []:
            tracker.reset()
