"""Kotak dan track orang. Semua koordinat ternormalisasi 0..1 terhadap frame."""

from __future__ import annotations

import math
from dataclasses import dataclass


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
class Track:
    id: int
    box: Box
    confidence: float
    last_seen: float
    hits: int
