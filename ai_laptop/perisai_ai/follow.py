"""Kontroler follow dan otak penguncian target.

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
    lost_timeout_s: float = 1.2
    stale_video_s: float = 0.8
    reacquire_hold_s: float = 0.3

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


class FollowBrain:
    """Memegang orang yang dikunci dan memutuskan perintah tiap siklus."""

    NONE = "none"
    TRACKING = "tracking"
    LOST = "lost"
    STALE = "stale"

    def __init__(self, config: FollowConfig | None = None) -> None:
        self.config = config or FollowConfig()
        self.tracks: list[Track] = []
        self.locked_id: int | None = None
        self.locked_box: Box | None = None
        self._locked_seen: float | None = None

    def on_tracks(self, tracks: list[Track], now: float) -> None:
        self.tracks = tracks
        if self.locked_id is None:
            return
        for track in tracks:
            if track.id == self.locked_id:
                self.locked_box = track.box
                self._locked_seen = now
                return

    def lock(self, track_id: int | None, x: float | None, y: float | None, now: float) -> bool:
        """Permintaan dari aplikasi: kunci ``track_id``; bila sudah tidak ada, orang di titik (x, y)."""
        target = next((t for t in self.tracks if t.id == track_id), None) if track_id is not None else None
        if target is None and isinstance(x, (int, float)) and isinstance(y, (int, float)):
            target = pick_target(self.tracks, float(x), float(y))
        if target is None:
            return False
        self.locked_id = target.id
        self.locked_box = target.box
        self._locked_seen = now
        return True

    def lock_at(self, x: float, y: float, now: float) -> bool:
        """Klik di jendela laptop."""
        return self.lock(None, x, y, now)

    def unlock(self) -> None:
        self.locked_id = None
        self.locked_box = None
        self._locked_seen = None

    def decide(self, now: float, video_age_s: float | None) -> tuple[str, float, float]:
        """(keadaan, yaw °/s, maju m/s)."""
        if self.locked_id is None or self._locked_seen is None or self.locked_box is None:
            return self.NONE, 0.0, 0.0
        if video_age_s is None or video_age_s > self.config.stale_video_s:
            return self.STALE, 0.0, 0.0
        since_seen = now - self._locked_seen
        if since_seen > self.config.lost_timeout_s:
            return self.LOST, 0.0, 0.0
        if since_seen > self.config.reacquire_hold_s:
            # Sempat tidak terlihat sebentar: jangan menebak arah, tunggu sambil diam.
            return self.TRACKING, 0.0, 0.0
        yaw, forward = follow_command(self.locked_box, self.config)
        return self.TRACKING, yaw, forward
