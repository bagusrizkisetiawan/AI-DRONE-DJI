"""Galeri Orang: nomor tetap untuk setiap orang yang terlihat.

BoT-SORT memberi nomor sementara yang hilang kalau orangnya lama tak terlihat.
Galeri ini mengingat rupa (ReID) dan warna baju/celana setiap orang, lalu
memberi nomor tetap: orang yang keluar layar lalu kembali memakai nomor yang
sama. Kalau ragu, orang itu diberi nomor baru, bukan nomor orang lain.

Semua ciri hanya ada di RAM selama program berjalan. Tidak ditulis ke disk.
"""

from __future__ import annotations

from collections import Counter
from dataclasses import dataclass, replace

import numpy as np

from .appearance import Appearance, ColorSignature, color_similarity
from .tracker import Track

MIN_SAMPLE_CONF = 0.6
MIN_SAMPLE_HEIGHT = 0.08
MAX_SAMPLE_OVERLAP = 0.1
FRAME_EDGE = 0.01
COLOR_AVERAGE_OF = 5


def good_sample(track: Track, others: list[Track]) -> bool:
    """Kotak yang layak dijadikan sampel ciri: yakin, cukup besar, utuh, tidak bertumpuk."""
    box = track.box
    if track.confidence < MIN_SAMPLE_CONF or box.height < MIN_SAMPLE_HEIGHT:
        return False
    if box.left <= FRAME_EDGE or box.top <= FRAME_EDGE or box.right >= 1 - FRAME_EDGE or box.bottom >= 1 - FRAME_EDGE:
        return False
    return all(other.id == track.id or box.iou(other.box) < MAX_SAMPLE_OVERLAP for other in others)


class PersonMemory:
    """Ciri satu orang: galeri sampel ReID dan warna."""

    def __init__(self, max_samples: int = 20, sample_period_s: float = 0.5, w_reid: float = 0.7, w_color: float = 0.3) -> None:
        self.max_samples = max_samples
        self.sample_period_s = sample_period_s
        self.w_reid = w_reid
        self.w_color = w_color
        self.last_seen = 0.0
        self._samples: list[tuple[float, Appearance]] = []
        self._last_add: float | None = None

    @property
    def size(self) -> int:
        return len(self._samples)

    def add(self, appearance: Appearance, now: float) -> bool:
        if appearance.embedding is None and appearance.colors is None:
            return False
        if self._last_add is not None and now - self._last_add < self.sample_period_s:
            return False
        self._samples.append((now, appearance))
        del self._samples[: max(len(self._samples) - self.max_samples, 0)]
        self._last_add = now
        return True

    def merge(self, other: PersonMemory) -> None:
        merged = sorted(self._samples + other._samples, key=lambda s: s[0])
        self._samples = merged[-self.max_samples :]
        self.last_seen = max(self.last_seen, other.last_seen)

    def score(self, appearance: Appearance) -> float | None:
        reid = self._reid_score(appearance.embedding)
        color = self._color_score(appearance.colors)
        if reid is not None and color is not None:
            return self.w_reid * reid + self.w_color * color
        return reid if reid is not None else color

    def describe(self) -> str | None:
        colors = [a.colors for _, a in self._samples if a.colors is not None]
        if not colors:
            return None
        upper = Counter(c.upper_name for c in colors).most_common(1)[0][0]
        lower = Counter(c.lower_name for c in colors).most_common(1)[0][0]
        return f"baju {upper}, celana {lower}"

    def _reid_score(self, embedding) -> float | None:
        if embedding is None:
            return None
        gallery = [a.embedding for _, a in self._samples if a.embedding is not None]
        if not gallery:
            return None
        best = max(float(np.dot(g, embedding)) for g in gallery)
        return min(max(best, 0.0), 1.0)

    def _color_score(self, colors: ColorSignature | None) -> float | None:
        if colors is None:
            return None
        recent = [a.colors for _, a in self._samples if a.colors is not None][-COLOR_AVERAGE_OF:]
        if not recent:
            return None
        average = ColorSignature(
            np.mean([c.upper for c in recent], axis=0),
            np.mean([c.lower for c in recent], axis=0),
            recent[-1].upper_name,
            recent[-1].lower_name,
        )
        return color_similarity(average, colors)


@dataclass(frozen=True)
class GalleryConfig:
    strong: float = 0.75
    margin: float = 0.15
    confirm_frames: int = 3
    pending_max_s: float = 1.0
    max_people: int = 50
    forget_after_s: float = 600.0
    swap_threshold: float = 0.5
    swap_checks: int = 3
    check_period_s: float = 0.5


@dataclass
class _Pending:
    first_seen: float
    streak_number: int | None = None
    streak: int = 0


@dataclass
class _Guard:
    last_check: float
    fails: int = 0


class PersonGallery:
    """Memetakan nomor sementara BoT-SORT ke nomor tetap."""

    def __init__(self, config: GalleryConfig | None = None) -> None:
        self.config = config or GalleryConfig()
        self._people: dict[int, PersonMemory] = {}
        self._next_number = 1
        self._number_of: dict[int, int] = {}  # ID BoT-SORT → nomor tetap
        self._pending: dict[int, _Pending] = {}
        self._guards: dict[int, _Guard] = {}
        self._visible: list[Track] = []
        # Nomor orang yang sedang dikunci: tidak pernah dilupakan galeri.
        self.pinned: int | None = None

    # --- baca ---------------------------------------------------------------

    @property
    def size(self) -> int:
        return len(self._people)

    def memory(self, number: int) -> PersonMemory | None:
        return self._people.get(number)

    def number_of(self, track_id: int) -> int | None:
        return self._number_of.get(track_id)

    def label_of(self, track_id: int) -> int:
        number = self._number_of.get(track_id)
        return number if number is not None else -track_id

    def track_of(self, label: int) -> int | None:
        for track in self._visible:
            if self.label_of(track.id) == label:
                return track.id
        return None

    def label(self, tracks: list[Track]) -> list[Track]:
        return [replace(t, id=self.label_of(t.id)) for t in tracks]

    def wanted_ids(self, tracks: list[Track], now: float) -> set[int]:
        wanted = set()
        for track in tracks:
            guard = self._guards.get(track.id)
            if track.id not in self._number_of or guard is None or now - guard.last_check >= self.config.check_period_s:
                wanted.add(track.id)
        return wanted

    # --- ubah ---------------------------------------------------------------

    def update(self, tracks: list[Track], appearances: dict[int, Appearance], now: float) -> None:
        self._visible = list(tracks)
        visible_ids = {t.id for t in tracks}
        self._forget_expired(now, visible_ids)
        for track_id in list(self._pending):
            if track_id not in visible_ids:
                del self._pending[track_id]

        # Kotak bernomor dulu: perbarui, ambil sampel, jaga dari tukar-orang.
        for track in tracks:
            number = self._number_of.get(track.id)
            if number is None or number not in self._people:
                self._number_of.pop(track.id, None)
                continue
            memory = self._people[number]
            memory.last_seen = now
            self._guard_and_sample(track, number, appearances.get(track.id), tracks, now)

        # Lalu kotak belum dikenal. Skor dihitung dulu untuk semua, supaya dua
        # kotak yang sama-sama mirip satu orang tidak saling merebut nomornya.
        unknown = [t for t in tracks if t.id not in self._number_of]
        hidden = self._hidden_numbers(tracks)
        scores: dict[int, dict[int, float]] = {}
        for track in unknown:
            appearance = appearances.get(track.id)
            if appearance is not None:
                scores[track.id] = {
                    n: s for n in hidden if (s := self._people[n].score(appearance)) is not None
                }
        for track in unknown:
            self._decide(track, appearances.get(track.id), scores, tracks, now)

    def new_number(self, track_id: int, now: float) -> int:
        number = self._next_number
        self._next_number += 1
        memory = PersonMemory()
        memory.last_seen = now
        self._people[number] = memory
        self._set(track_id, number, now)
        self._trim(now)
        return number

    def assign(self, track_id: int, number: int, now: float) -> None:
        if number not in self._people:
            return
        old = self._number_of.get(track_id)
        if old is not None and old != number and old in self._people:
            self._people[number].merge(self._people.pop(old))
            for tid, n in list(self._number_of.items()):
                if n == old:
                    del self._number_of[tid]
        self._people[number].last_seen = now
        self._set(track_id, number, now)

    def forget_tracks(self) -> None:
        self._number_of.clear()
        self._pending.clear()
        self._guards.clear()
        self._visible = []

    # --- dalam --------------------------------------------------------------

    def _set(self, track_id: int, number: int, now: float) -> None:
        for tid, n in list(self._number_of.items()):
            if n == number and tid != track_id:
                del self._number_of[tid]
                self._guards.pop(tid, None)
                if any(t.id == tid for t in self._visible):
                    self._pending[tid] = _Pending(first_seen=now)
        self._number_of[track_id] = number
        self._pending.pop(track_id, None)
        self._guards[track_id] = _Guard(last_check=now)

    def _guard_and_sample(self, track: Track, number: int, appearance: Appearance | None, tracks: list[Track], now: float) -> None:
        if appearance is None:
            return
        memory = self._people[number]
        guard = self._guards.setdefault(track.id, _Guard(last_check=now))
        score = memory.score(appearance)
        if now - guard.last_check >= self.config.check_period_s:
            guard.last_check = now
            guard.fails = guard.fails + 1 if score is not None and score < self.config.swap_threshold else 0
            if guard.fails >= self.config.swap_checks:
                # Kotak ini sudah bukan orang itu lagi: putuskan ulang.
                del self._number_of[track.id]
                del self._guards[track.id]
                self._pending[track.id] = _Pending(first_seen=now)
                return
        if (score is None or score >= self.config.swap_threshold) and good_sample(track, tracks):
            memory.add(appearance, now)

    def _hidden_numbers(self, tracks: list[Track]) -> list[int]:
        shown = {self._number_of[t.id] for t in tracks if t.id in self._number_of}
        return [n for n in self._people if n not in shown]

    def _decide(
        self,
        track: Track,
        appearance: Appearance | None,
        scores: dict[int, dict[int, float]],
        tracks: list[Track],
        now: float,
    ) -> None:
        pending = self._pending.setdefault(track.id, _Pending(first_seen=now))
        candidates = self._hidden_numbers(tracks)
        if not candidates:
            self._new_with_sample(track, appearance, tracks, now)
            return
        if appearance is not None:
            mine = scores.get(track.id, {})
            ranked = sorted(((mine[n], n) for n in candidates if n in mine), reverse=True)
            best = ranked[0] if ranked else None
            second = ranked[1][0] if len(ranked) > 1 else 0.0
            rival = 0.0
            if best is not None:
                rival = max((s.get(best[1], 0.0) for tid, s in scores.items() if tid != track.id), default=0.0)
            if best is not None and best[1] == self.pinned:
                # Nomor target yang dikunci hanya dikembalikan Memori Target (Hunter),
                # yang membandingkan dengan semua kotak terlihat, termasuk yang bernomor.
                pending.streak, pending.streak_number = 0, None
            elif (
                best is not None
                and best[0] >= self.config.strong
                and best[0] - second >= self.config.margin
                and best[0] - rival >= self.config.margin
            ):
                pending.streak = pending.streak + 1 if pending.streak_number == best[1] else 1
                pending.streak_number = best[1]
            else:
                pending.streak, pending.streak_number = 0, None
            if pending.streak >= self.config.confirm_frames and pending.streak_number is not None:
                number = pending.streak_number
                self.assign(track.id, number, now)
                if good_sample(track, tracks):
                    self._people[number].add(appearance, now)
                return
        if now - pending.first_seen >= self.config.pending_max_s:
            self._new_with_sample(track, appearance, tracks, now)

    def _new_with_sample(self, track: Track, appearance: Appearance | None, tracks: list[Track], now: float) -> None:
        number = self.new_number(track.id, now)
        if appearance is not None and good_sample(track, tracks):
            self._people[number].add(appearance, now)

    def _forget_expired(self, now: float, visible_ids: set[int]) -> None:
        shown = {self._number_of[t] for t in visible_ids if t in self._number_of}
        for number in [
            n
            for n, m in self._people.items()
            if n not in shown and n != self.pinned and now - m.last_seen > self.config.forget_after_s
        ]:
            self._drop(number)

    def _trim(self, now: float) -> None:
        shown = {self._number_of[t.id] for t in self._visible if t.id in self._number_of}
        while len(self._people) > self.config.max_people:
            hidden = [n for n in self._people if n not in shown and n != self.pinned]
            if not hidden:
                return
            self._drop(min(hidden, key=lambda n: self._people[n].last_seen))

    def _drop(self, number: int) -> None:
        self._people.pop(number, None)
        for tid, n in list(self._number_of.items()):
            if n == number:
                del self._number_of[tid]
                self._guards.pop(tid, None)
