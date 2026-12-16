"""Kotak, deteksi, dan tracker IoU.

Logikanya sama dengan TargetTracker di aplikasi (core/aipilot), supaya perilaku
"orang yang sama tetap ID yang sama" tidak berubah saat otak AI pindah dari
ponsel ke laptop. Semua koordinat ternormalisasi 0..1 terhadap frame.
"""

from __future__ import annotations

import math
from dataclasses import dataclass, replace


@dataclass(frozen=True)
class Box:
    left: float
    top: float
    right: float
    bottom: float

    @property
    def width(self) -> float:
        return max(self.right - self.left, 0.0)

    @property
    def height(self) -> float:
        return max(self.bottom - self.top, 0.0)

    @property
    def cx(self) -> float:
        return (self.left + self.right) / 2

    @property
    def cy(self) -> float:
        return (self.top + self.bottom) / 2

    @property
    def area(self) -> float:
        return self.width * self.height

    def contains(self, x: float, y: float) -> bool:
        return self.left <= x <= self.right and self.top <= y <= self.bottom

    def distance_to(self, x: float, y: float) -> float:
        """Jarak titik ke tepi kotak (0 bila di dalam)."""
        dx = max(self.left - x, 0.0, x - self.right)
        dy = max(self.top - y, 0.0, y - self.bottom)
        return math.hypot(dx, dy)

    def iou(self, other: Box) -> float:
        iw = min(self.right, other.right) - max(self.left, other.left)
        ih = min(self.bottom, other.bottom) - max(self.top, other.top)
        if iw <= 0 or ih <= 0:
            return 0.0
        inter = iw * ih
        union = self.area + other.area - inter
        return inter / union if union > 0 else 0.0

    def center_distance(self, other: Box) -> float:
        return math.hypot(self.cx - other.cx, self.cy - other.cy)

    def lerp(self, target: Box, alpha: float) -> Box:
        return Box(
            self.left + (target.left - self.left) * alpha,
            self.top + (target.top - self.top) * alpha,
            self.right + (target.right - self.right) * alpha,
            self.bottom + (target.bottom - self.bottom) * alpha,
        )

    def clamped(self) -> Box:
        def c(v: float) -> float:
            return min(max(v, 0.0), 1.0)

        return Box(c(self.left), c(self.top), c(self.right), c(self.bottom))


@dataclass(frozen=True)
class Detection:
    box: Box
    confidence: float


@dataclass(frozen=True)
class Track:
    id: int
    box: Box
    confidence: float
    last_seen: float
    hits: int


class IouTracker:
    """Memberi ID stabil pada orang lintas frame.

    Pencocokan greedy: pasangan (track, deteksi) dengan IoU tertinggi dulu. Bila
    IoU kecil (orang bergerak cepat / frame terlewat), jarak pusat masih bisa
    mencocokkan selama di bawah ``center_gate``. Track yang tidak terlihat lebih
    dari ``max_missing_s`` detik dihapus.
    """

    def __init__(
        self,
        iou_threshold: float = 0.2,
        center_gate: float = 0.15,
        max_missing_s: float = 2.0,
        smoothing: float = 0.6,
    ) -> None:
        self.iou_threshold = iou_threshold
        self.center_gate = center_gate
        self.max_missing_s = max_missing_s
        self.smoothing = smoothing
        self._next_id = 1
        self._tracks: dict[int, Track] = {}

    def update(self, detections: list[Detection], now: float) -> list[Track]:
        """Perbarui dengan satu frame; mengembalikan track yang terlihat di frame ini."""
        candidates = []
        for track in self._tracks.values():
            for index, det in enumerate(detections):
                score = self._score(track.box, det.box)
                if score > 0:
                    candidates.append((score, track.id, index))
        candidates.sort(key=lambda c: c[0], reverse=True)

        used_tracks: set[int] = set()
        used_dets: set[int] = set()
        for _, track_id, index in candidates:
            if track_id in used_tracks or index in used_dets:
                continue
            used_tracks.add(track_id)
            used_dets.add(index)
            track = self._tracks[track_id]
            det = detections[index]
            self._tracks[track_id] = replace(
                track,
                box=track.box.lerp(det.box, self.smoothing),
                confidence=det.confidence,
                last_seen=now,
                hits=track.hits + 1,
            )

        for index, det in enumerate(detections):
            if index in used_dets:
                continue
            track_id = self._next_id
            self._next_id += 1
            self._tracks[track_id] = Track(track_id, det.box, det.confidence, now, 1)

        self._tracks = {k: t for k, t in self._tracks.items() if now - t.last_seen <= self.max_missing_s}
        return [t for t in self._tracks.values() if t.last_seen == now]

    def get(self, track_id: int) -> Track | None:
        return self._tracks.get(track_id)

    def reset(self) -> None:
        self._tracks.clear()

    def _score(self, track: Box, det: Box) -> float:
        iou = track.iou(det)
        if iou >= self.iou_threshold:
            return 1.0 + iou
        distance = track.center_distance(det)
        return 1.0 - distance / self.center_gate if distance <= self.center_gate else -1.0
