"""Kontroler follow: perintah putar/maju untuk kotak target.

Rumusnya sama dengan FollowController dan AiPilot di aplikasi:
- Target di kanan frame → putar kanan, di kiri → putar kiri.
- Kotak target lebih kecil dari ``desired_target_height`` → maju, lebih besar
  → mundur (maks separuh kecepatan maju). Maju diredam saat target jauh dari
  tengah: hadapkan dulu, baru kejar.
- Setiap keraguan (belum ada target, video putus, target hilang) → diam.

Aplikasi tetap memotong usulan di sini ke batas yang dipilih operator.
"""

from __future__ import annotations

from dataclasses import dataclass

from .tracker import Box, Track

TAP_TOLERANCE = 0.06
BACKWARD_RATIO = 0.5


@dataclass
class FollowConfig:
    max_yaw_dps: float = 30.0
    max_forward_mps: float = 1.0
    allow_forward: bool = False
    desired_target_height: float = 0.45
    yaw_gain_dps: float = 45.0
    forward_gain_mps: float = 3.0
    horizontal_deadzone: float = 0.06
    size_deadzone: float = 0.04
    stale_video_s: float = 0.8

    def apply_limits(self, limits: dict | None) -> None:
        """Ikuti batas yang dikirim aplikasi (pesan hello/status)."""
        if not isinstance(limits, dict):
            return
        if isinstance(limits.get("maxYaw"), (int, float)):
            self.max_yaw_dps = float(limits["maxYaw"])
        if isinstance(limits.get("maxForward"), (int, float)):
            self.max_forward_mps = float(limits["maxForward"])
        if isinstance(limits.get("allowForward"), bool):
            self.allow_forward = limits["allowForward"]


def _deadzone(value: float, zone: float) -> float:
    if abs(value) <= zone:
        return 0.0
    return value - zone if value > 0 else value + zone


def _clamp(value: float, low: float, high: float) -> float:
    return min(max(value, low), high)


def follow_command(target: Box, config: FollowConfig) -> tuple[float, float]:
    """(yaw °/s, maju m/s) agar ``target`` kembali ke tengah dan ke jarak jaga."""
    error_x = _clamp((target.cx - 0.5) / 0.5, -1.0, 1.0)
    yaw = _deadzone(error_x, config.horizontal_deadzone) * config.yaw_gain_dps

    forward = 0.0
    if config.allow_forward:
        error_size = config.desired_target_height - target.height
        forward = _deadzone(error_size, config.size_deadzone) * config.forward_gain_mps
        forward *= max(1.0 - abs(error_x), 0.0)

    return (
        _clamp(yaw, -config.max_yaw_dps, config.max_yaw_dps),
        _clamp(forward, -config.max_forward_mps * BACKWARD_RATIO, config.max_forward_mps),
    )


def pick_target(tracks: list[Track], x: float, y: float, tolerance: float = TAP_TOLERANCE) -> Track | None:
    """Kotak terkecil yang memuat titik, atau orang terdekat dalam ``tolerance``."""
    hits = [t for t in tracks if t.box.contains(x, y)]
    if hits:
        return min(hits, key=lambda t: t.box.area)
    near = [(t.box.distance_to(x, y), t) for t in tracks]
    near = [(d, t) for d, t in near if d <= tolerance]
    return min(near, key=lambda n: n[0])[1] if near else None
