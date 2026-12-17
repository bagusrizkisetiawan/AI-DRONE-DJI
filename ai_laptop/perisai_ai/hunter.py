"""Pemburu: keadaan target yang dikunci (IKUTI, CARI, KANDIDAT, HILANG).

Semua ID di sini adalah label dari Galeri Orang: nomor tetap, atau negatif
untuk kotak yang belum dikenal. ``locked_id`` adalah nomor tetap target dan
tetap terisi selama CARI, KANDIDAT, dan HILANG.

- IKUTI: perintah dari ``follow_command``.
- CARI: target tak terlihat > 0,3 dtk. Kalau keluar lewat tepi kiri/kanan,
  drone berputar ke arah itu (setengah batas putar, ≤ 2 dtk), selain itu hover.
  Setiap orang dinilai terhadap memori target.
- Kunci ulang otomatis hanya dari CARI/KANDIDAT: skor ≥ kuat, selisih dengan
  orang kedua ≥ margin, 3 frame berturut-turut. Kalau ragu → KANDIDAT, operator
  yang memutuskan.
- HILANG: 20 dtk tanpa hasil. Tidak pernah mengunci ulang sendiri.

Pengecekan tukar-orang dan pengambilan sampel target dikerjakan Galeri Orang.
Kalau galeri mencabut nomor target dari kotaknya, Pemburu langsung masuk CARI.
"""

from __future__ import annotations

from dataclasses import dataclass, replace

from .appearance import Appearance
from .follow import FollowConfig, follow_command, pick_target
from .person_gallery import PersonGallery, PersonMemory
from .tracker import Box, Track


@dataclass(frozen=True)
class HunterConfig:
    strong: float = 0.75
    weak: float = 0.55
    margin: float = 0.15
    confirm_frames: int = 3
    unseen_to_search_s: float = 0.3
    search_timeout_s: float = 20.0
    search_yaw_s: float = 2.0
    edge: float = 0.05
    reacquired_show_s: float = 2.0
    # Penjaga tukar-orang (0,5 dtk, ambang 0,5, gagal 3×) disetel di GalleryConfig.


@dataclass(frozen=True)
class HunterDecision:
    state: str
    yaw: float
    forward: float
    search_left_s: float | None


class Hunter:
    NONE = "none"
    TRACKING = "tracking"
    SEARCH = "search"
    CANDIDATE = "candidate"
    LOST = "lost"
    STALE = "stale"

    def __init__(self, gallery: PersonGallery, follow: FollowConfig | None = None, config: HunterConfig | None = None) -> None:
        self.gallery = gallery
        self.follow = follow or FollowConfig()
        self.config = config or HunterConfig()
        self.tracks: list[Track] = []
        self.locked_id: int | None = None
        self.candidate_id: int | None = None
        self.matches: dict[int, float] = {}
        self.reacquired_score: float | None = None
        self._reset()

    # --- baca ---------------------------------------------------------------

    @property
    def memory(self) -> PersonMemory | None:
        return self.gallery.memory(self.locked_id) if self.locked_id is not None else None

    @property
    def state(self) -> str:
        return self._state

    def wanted_ids(self, now: float) -> set[int]:
        """Kotak yang perlu dihitung cirinya untuk Pemburu (CARI/KANDIDAT/HILANG: semua)."""
        if self.locked_id is None or self._state == self.TRACKING:
            return set()
        return {t.id for t in self.tracks}

    def reacquired(self, now: float) -> bool:
        return self._reacquired_at is not None and now - self._reacquired_at <= self.config.reacquired_show_s

    def target_description(self) -> str | None:
        memory = self.memory
        return memory.describe() if memory is not None else None

    # --- ubah ---------------------------------------------------------------

    def on_frame(self, tracks: list[Track], appearances: dict[int, Appearance], now: float) -> None:
        self.tracks = list(tracks)
        if self.locked_id is None:
            self.matches, self.candidate_id = {}, None
            return
        self._advance(now)
        target = next((t for t in self.tracks if t.id == self.locked_id), None)
        if target is not None:
            self._target_visible(target, appearances, now)
            return
        if self._state == self.TRACKING and self._target_track_reassigned():
            # Galeri mencabut nomor target dari kotaknya: bukan orang yang sama lagi.
            self._enter_search(now, side=0)
        if self._state in (self.SEARCH, self.CANDIDATE, self.LOST):
            self._hunt(appearances, now)

    def lock(self, track_id: int | None, x: float | None, y: float | None, now: float) -> bool:
        """Kunci ``track_id``; bila sudah tidak ada, orang di titik (x, y)."""
        target = next((t for t in self.tracks if t.id == track_id), None) if track_id is not None else None
        if target is None and isinstance(x, (int, float)) and isinstance(y, (int, float)):
            target = pick_target(self.tracks, float(x), float(y))
        if target is None:
            return False
        track_of = self.gallery.track_of(target.id)
        confirming = (
            self.locked_id is not None
            and self._state in (self.SEARCH, self.CANDIDATE, self.LOST)
            and target.id == self.candidate_id
        )
        if confirming:
            if target.id != self.locked_id and track_of is not None:
                self.gallery.assign(track_of, self.locked_id, now)
            number = self.locked_id
        else:
            number = target.id
            if number < 0:
                if track_of is None:
                    return False
                number = self.gallery.new_number(track_of, now)
        self._relabel(target, number)
        self._start_tracking(number, target.box, track_of, now)
        return True

    def lock_at(self, x: float, y: float, now: float) -> bool:
        return self.lock(None, x, y, now)

    def unlock(self) -> None:
        """Lepas kunci. Memori orang di galeri tetap ada."""
        self.locked_id = None
        self.gallery.pinned = None
        self._reset()

    def decide(self, now: float, video_age_s: float | None) -> HunterDecision:
        if self.locked_id is None:
            return HunterDecision(self.NONE, 0.0, 0.0, None)
        self._advance(now)
        if video_age_s is None or video_age_s > self.follow.stale_video_s:
            return HunterDecision(self.STALE, 0.0, 0.0, None)
        if self._state == self.LOST:
            return HunterDecision(self.LOST, 0.0, 0.0, None)
        left = max(self.config.search_timeout_s - (now - self._last_seen), 0.0)
        if self._state == self.CANDIDATE:
            return HunterDecision(self.CANDIDATE, 0.0, 0.0, left)
        if self._state == self.SEARCH:
            yaw = 0.0
            if now - self._search_started <= self.config.search_yaw_s:
                yaw = self._exit_side * 0.5 * self.follow.max_yaw_dps
            return HunterDecision(self.SEARCH, yaw, 0.0, left)
        yaw, forward = follow_command(self._last_box, self.follow)
        return HunterDecision(self.TRACKING, yaw, forward, None)

    # --- dalam --------------------------------------------------------------

    def _reset(self) -> None:
        self._state = self.NONE
        self.candidate_id = None
        self.matches = {}
        self.reacquired_score = None
        self._last_box: Box | None = None
        self._last_seen = 0.0
        self._last_track_id: int | None = None
        self._search_started = 0.0
        self._exit_side = 0
        self._streak_track: int | None = None
        self._streak = 0
        self._reacquired_at: float | None = None
        # Orang yang pernah terlihat satu frame dengan target pasti bukan target:
        # mereka paling jauh menjadi KANDIDAT, tidak pernah dikunci ulang otomatis.
        self._alongside_numbers: set[int] = set()
        self._alongside_tracks: set[int] = set()

    def _start_tracking(self, number: int, box: Box, track_id: int | None, now: float) -> None:
        reacquired_at, reacquired_score = self._reacquired_at, self.reacquired_score
        alongside = (self._alongside_numbers, self._alongside_tracks)
        same_target = number == self.locked_id
        self._reset()
        if same_target:
            self._reacquired_at, self.reacquired_score = reacquired_at, reacquired_score
            self._alongside_numbers, self._alongside_tracks = alongside
            if track_id is not None:
                # Operator mengonfirmasi orang ini sebagai target.
                self._alongside_tracks.discard(track_id)
        self.locked_id = number
        self.gallery.pinned = number
        self._state = self.TRACKING
        self._see(box, track_id, now)
        self._note_alongside()

    def _note_alongside(self) -> None:
        for track in self.tracks:
            if track.id == self.locked_id:
                continue
            if track.id > 0:
                self._alongside_numbers.add(track.id)
            track_id = self.gallery.track_of(track.id)
            if track_id is not None:
                self._alongside_tracks.add(track_id)

    def _seen_with_target(self, track: Track) -> bool:
        return track.id in self._alongside_numbers or self.gallery.track_of(track.id) in self._alongside_tracks

    def _see(self, box: Box, track_id: int | None, now: float) -> None:
        self._last_box = box
        self._last_seen = now
        self._last_track_id = track_id

    def _advance(self, now: float) -> None:
        since = now - self._last_seen
        if self._state == self.TRACKING and since > self.config.unseen_to_search_s:
            self._enter_search(self._last_seen + self.config.unseen_to_search_s, side=self._side_of(self._last_box))
        if self._state in (self.SEARCH, self.CANDIDATE) and since > self.config.search_timeout_s:
            self._state = self.LOST
            self._streak_track, self._streak = None, 0

    def _enter_search(self, started: float, side: int) -> None:
        self._state = self.SEARCH
        self._search_started = started
        self._exit_side = side
        self._streak_track, self._streak = None, 0

    def _side_of(self, box: Box | None) -> int:
        if box is None:
            return 0
        if box.left < self.config.edge:
            return -1
        if box.right > 1 - self.config.edge:
            return 1
        return 0

    def _target_track_reassigned(self) -> bool:
        return self._last_track_id is not None and any(
            self.gallery.track_of(t.id) == self._last_track_id for t in self.tracks
        )

    def _target_visible(self, target: Track, appearances: dict[int, Appearance], now: float) -> None:
        track_id = self.gallery.track_of(target.id)
        if self._state == self.LOST:
            # Galeri mengenali target lagi, tapi setelah HILANG operator yang memutuskan.
            self._score(appearances)
            self.candidate_id = self.locked_id
            return
        if self._state in (self.SEARCH, self.CANDIDATE):
            if track_id != self._last_track_id:
                self._mark_reacquired(appearances.get(target.id), now)
            self._state = self.TRACKING
        self.matches, self.candidate_id = {}, None
        self._streak_track, self._streak = None, 0
        self._see(target.box, track_id, now)
        self._note_alongside()

    def _mark_reacquired(self, appearance: Appearance | None, now: float, score: float | None = None) -> None:
        memory = self.memory
        if score is None and appearance is not None and memory is not None:
            score = memory.score(appearance)
        self._reacquired_at = now
        self.reacquired_score = score

    def _score(self, appearances: dict[int, Appearance]) -> list[tuple[float, Track]]:
        memory = self.memory
        scored: list[tuple[float, Track]] = []
        if memory is not None:
            for track in self.tracks:
                appearance = appearances.get(track.id)
                if appearance is None:
                    continue
                score = memory.score(appearance)
                if score is not None:
                    scored.append((score, track))
        scored.sort(key=lambda item: item[0], reverse=True)
        self.matches = {track.id: score for score, track in scored}
        return scored

    def _hunt(self, appearances: dict[int, Appearance], now: float) -> None:
        scored = self._score(appearances)
        best = scored[0] if scored else None
        second = scored[1][0] if len(scored) > 1 else 0.0
        if self._state == self.LOST:
            self.candidate_id = best[1].id if best is not None and best[0] >= self.config.weak else None
            return
        strong = best is not None and best[0] >= self.config.strong and best[0] - second >= self.config.margin
        if strong and not self._seen_with_target(best[1]):
            score, track = best
            track_id = self.gallery.track_of(track.id)
            self._streak = self._streak + 1 if track_id == self._streak_track else 1
            self._streak_track = track_id
            if self._streak >= self.config.confirm_frames and track_id is not None:
                self._relock(track, track_id, score, now)
            return
        self._streak_track, self._streak = None, 0
        if best is not None and best[0] >= self.config.weak:
            self._state = self.CANDIDATE
            self.candidate_id = best[1].id
        else:
            self._state = self.SEARCH
            self.candidate_id = None

    def _relock(self, track: Track, track_id: int, score: float, now: float) -> None:
        self.gallery.assign(track_id, self.locked_id, now)
        self._relabel(track, self.locked_id)
        if track_id != self._last_track_id:
            self._mark_reacquired(None, now, score)
        self._state = self.TRACKING
        self.matches, self.candidate_id = {}, None
        self._streak_track, self._streak = None, 0
        self._see(track.box, track_id, now)

    def _relabel(self, track: Track, number: int) -> None:
        self.tracks = [replace(t, id=number) if t is track else t for t in self.tracks]
