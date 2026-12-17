"""Ciri rupa orang: sidik rupa (ReID) dan sidik warna baju/celana.

Wajah tidak dipakai. Ciri hanya dihitung dari potongan kotak orang dan
hanya disimpan di RAM oleh Galeri Orang (lihat person_gallery.py).
"""

from __future__ import annotations

from dataclasses import dataclass

import cv2
import numpy as np

from .tracker import Box

UPPER_BAND = (0.20, 0.55)  # badan atas, proporsi tinggi kotak
LOWER_BAND = (0.55, 0.95)  # badan bawah
SIDE_MARGIN = 0.15  # buang 15% kiri/kanan kotak supaya latar tidak ikut
MIN_PX = 4
HIST_BINS = (12, 4, 4)  # H, S, V
HIST_RANGES = (0, 180, 0, 256, 0, 256)


class ReidUnavailable(RuntimeError):
    """Model pengenal orang tidak bisa dimuat."""


@dataclass(frozen=True)
class ColorSignature:
    upper: np.ndarray
    lower: np.ndarray
    upper_name: str
    lower_name: str


@dataclass(frozen=True)
class Appearance:
    embedding: np.ndarray | None
    colors: ColorSignature | None


def _pixel_rect(frame_bgr, box: Box) -> tuple[int, int, int, int]:
    h, w = frame_bgr.shape[:2]
    return int(round(box.left * w)), int(round(box.top * h)), int(round(box.right * w)), int(round(box.bottom * h))


def _band(frame_bgr, box: Box, band: tuple[float, float]):
    x0, y0, x1, y1 = _pixel_rect(frame_bgr, box)
    bw, bh = x1 - x0, y1 - y0
    top, bottom = y0 + int(bh * band[0]), y0 + int(bh * band[1])
    left, right = x0 + int(bw * SIDE_MARGIN), x1 - int(bw * SIDE_MARGIN)
    if right - left < MIN_PX or bottom - top < MIN_PX:
        return None
    return frame_bgr[top:bottom, left:right]


def _hist(hsv) -> np.ndarray:
    hist = cv2.calcHist([hsv], [0, 1, 2], None, list(HIST_BINS), list(HIST_RANGES)).flatten()
    total = float(hist.sum())
    return hist / total if total > 0 else hist


def color_name(hsv_pixels: np.ndarray) -> str:
    """Nama warna yang paling banyak di piksel HSV OpenCV (H 0–179, S dan V 0–255)."""
    px = np.asarray(hsv_pixels).reshape(-1, 3).astype(np.int32)
    h, s, v = px[:, 0], px[:, 1], px[:, 2]
    names = np.full(len(px), "abu-abu", dtype=object)
    colorful = (s >= 60) & (v >= 50)
    names[(v < 50)] = "hitam"
    names[(v >= 50) & (s < 60) & (v > 190)] = "putih"
    hue_bins = [
        ((h < 8) | (h >= 170), "merah"),
        ((h >= 8) & (h < 20), "oranye"),
        ((h >= 20) & (h < 33), "kuning"),
        ((h >= 33) & (h < 85), "hijau"),
        ((h >= 85) & (h < 130), "biru"),
        ((h >= 130) & (h < 150), "ungu"),
        ((h >= 150) & (h < 170), "merah muda"),
    ]
    for mask, name in hue_bins:
        names[colorful & mask] = name
    # Merah/oranye yang gelap terlihat coklat; merah yang pucat terlihat merah muda.
    names[colorful & ((h < 20) | (h >= 170)) & (v < 130)] = "coklat"
    names[colorful & ((h < 8) | (h >= 170)) & (s < 140) & (v >= 180)] = "merah muda"
    values, counts = np.unique(names, return_counts=True)
    return str(values[int(np.argmax(counts))])


def color_signature(frame_bgr, box: Box) -> ColorSignature | None:
    upper = _band(frame_bgr, box, UPPER_BAND)
    lower = _band(frame_bgr, box, LOWER_BAND)
    if upper is None or lower is None:
        return None
    upper_hsv = cv2.cvtColor(np.ascontiguousarray(upper), cv2.COLOR_BGR2HSV)
    lower_hsv = cv2.cvtColor(np.ascontiguousarray(lower), cv2.COLOR_BGR2HSV)
    return ColorSignature(_hist(upper_hsv), _hist(lower_hsv), color_name(upper_hsv), color_name(lower_hsv))


def color_similarity(a: ColorSignature, b: ColorSignature) -> float:
    """Rata-rata irisan histogram badan atas dan bawah, 0..1."""
    upper = float(np.minimum(a.upper, b.upper).sum())
    lower = float(np.minimum(a.lower, b.lower).sum())
    return min(max((upper + lower) / 2, 0.0), 1.0)


class ReidEncoder:
    """Sidik rupa orang dari model ReID Ultralytics (mis. yolo26n-reid.onnx)."""

    def __init__(self, model: str = "yolo26n-reid.onnx", device: str | None = None) -> None:
        self.model_name = model
        try:
            import onnxruntime  # noqa: F401 - dicek dulu supaya Ultralytics tidak memasang paket sendiri
        except ImportError as exc:
            raise ReidUnavailable(
                f"pengenal orang ({model}) butuh paket onnxruntime: jalankan .venv/bin/pip install -r requirements.txt"
            ) from exc
        try:
            from ultralytics.trackers.utils.reid import ReID

            self._reid = ReID(model, device=device or "cpu")
        except Exception as exc:  # noqa: BLE001 - semua kegagalan muat diperlakukan sama
            raise ReidUnavailable(f"pengenal orang ({model}) tidak bisa dimuat: {exc}") from exc

    def embed(self, frame_bgr, boxes: list[Box]) -> list[np.ndarray | None]:
        """Satu vektor ternormalisasi L2 per kotak; None untuk kotak < 4×4 px."""
        out: list[np.ndarray | None] = [None] * len(boxes)
        dets, index = [], []
        for i, box in enumerate(boxes):
            x0, y0, x1, y1 = _pixel_rect(frame_bgr, box.clamped())
            if x1 - x0 < MIN_PX or y1 - y0 < MIN_PX:
                continue
            dets.append([(x0 + x1) / 2, (y0 + y1) / 2, x1 - x0, y1 - y0])
            index.append(i)
        if not dets:
            return out
        feats = self._reid(frame_bgr, np.asarray(dets, dtype=np.float32))
        for i, feat in zip(index, feats):
            if feat is None:
                continue
            vec = np.asarray(feat, dtype=np.float32).flatten()
            norm = float(np.linalg.norm(vec))
            if norm > 1e-12:
                out[i] = vec / norm
        return out
