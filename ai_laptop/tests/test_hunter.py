import unittest

import numpy as np

from perisai_ai.appearance import Appearance
from perisai_ai.follow import FollowConfig
from perisai_ai.hunter import Hunter
from perisai_ai.person_gallery import PersonGallery
from perisai_ai.tracker import Box, Track

DIM = 16
FRESH = 0.05  # umur video yang dianggap segar


def unit(i: int) -> np.ndarray:
    v = np.zeros(DIM, np.float32)
    v[i] = 1.0
    return v


def blend(a: np.ndarray, b: np.ndarray, cos: float) -> np.ndarray:
    v = a * cos + b * np.sqrt(1 - cos * cos)
    return (v / np.linalg.norm(v)).astype(np.float32)


def app(vec) -> Appearance:
    return Appearance(np.asarray(vec, np.float32), None)


def trk(tid: int, cx: float = 0.5, height: float = 0.6) -> Track:
    return Track(tid, Box(cx - 0.06, 0.5 - height / 2, cx + 0.06, 0.5 + height / 2), 0.9, 0.0, 1)


class World:
    """Galeri + Hunter yang disuapi frame seperti di pilot_ai.py (ID BoT-SORT → label)."""

    def __init__(self) -> None:
        self.gallery = PersonGallery()
        self.hunter = Hunter(self.gallery, FollowConfig(max_yaw_dps=30.0))

    def frame(self, now: float, *people: tuple[Track, np.ndarray | None]) -> None:
        tracks = [t for t, _ in people]
        apps = {t.id: app(v) for t, v in people if v is not None}
        self.gallery.update(tracks, apps, now)
        labeled = {self.gallery.label_of(tid): a for tid, a in apps.items()}
        self.hunter.on_frame(self.gallery.label(tracks), labeled, now)

    def decide(self, now: float, video_age: float = FRESH):
        return self.hunter.decide(now, video_age)


def locked_world(cx: float = 0.5) -> World:
    w = World()
    w.frame(0.0, (trk(1, cx=cx), unit(0)))
    assert w.hunter.lock(1, None, None, 0.0)
    return w


class TrackingTest(unittest.TestCase):
    def test_lock_then_tracking_follows(self):
        w = locked_world(cx=0.8)
        d = w.decide(0.05)
        self.assertEqual(d.state, "tracking")
        self.assertGreater(d.yaw, 0)
        self.assertIsNone(d.search_left_s)

    def test_no_lock_is_none(self):
        w = World()
        w.frame(0.0, (trk(1), unit(0)))
        d = w.decide(0.05)
        self.assertEqual((d.state, d.yaw, d.forward), ("none", 0.0, 0.0))

    def test_lock_by_tap_point_when_id_gone(self):
        w = World()
        w.frame(0.0, (trk(1, cx=0.2), unit(0)), (trk(2, cx=0.8), unit(1)))
        self.assertTrue(w.hunter.lock(99, 0.2, 0.5, 0.0))
        self.assertEqual(w.hunter.locked_id, 1)
        self.assertFalse(w.hunter.lock(None, 0.5, 0.05, 0.0))

    def test_stale_video(self):
        w = locked_world()
        self.assertEqual(w.decide(0.1, video_age=2.0).state, "stale")
        self.assertEqual(w.decide(0.1, video_age=None).state, "stale")


class SearchTest(unittest.TestCase):
    def test_unseen_goes_search_then_lost_after_20s(self):
        w = locked_world()
        w.frame(0.2)
        d = w.decide(0.5)
        self.assertEqual(d.state, "search")
        self.assertAlmostEqual(d.search_left_s, 19.5)
        d = w.decide(21.0)
        self.assertEqual((d.state, d.yaw), ("lost", 0.0))

    def test_search_turns_toward_exit_side(self):
        w = locked_world(cx=0.93)  # tepi kanan kotak = 0,99
        self.assertEqual(w.decide(0.5).yaw, 15.0)
        self.assertEqual(w.decide(2.6).yaw, 0.0)

    def test_search_turns_left_on_left_exit(self):
        w = locked_world(cx=0.07)
        self.assertEqual(w.decide(0.5).yaw, -15.0)

    def test_no_turn_when_lost_in_middle(self):
        w = locked_world(cx=0.5)
        d = w.decide(0.5)
        self.assertEqual((d.state, d.yaw), ("search", 0.0))

    def test_stale_video_overrides_search(self):
        w = locked_world(cx=0.93)
        d = w.decide(0.5, video_age=5.0)
        self.assertEqual((d.state, d.yaw), ("stale", 0.0))

    def test_same_id_returns_immediately(self):
        w = locked_world()
        for t in (0.1, 0.3, 0.5):
            w.frame(t)
        self.assertEqual(w.decide(0.5).state, "search")
        w.frame(0.6, (trk(1), unit(0)))
        self.assertEqual(w.decide(0.6).state, "tracking")
        self.assertFalse(w.hunter.reacquired(0.6))


class RelockTest(unittest.TestCase):
    def test_auto_relock_needs_three_frames_and_margin(self):
        w = World()
        w.frame(0.0, (trk(1, cx=0.25), unit(0)))
        w.hunter.lock(1, None, None, 0.0)
        w.frame(0.1, (trk(1, cx=0.25), unit(0)))
        # Target hilang, lalu muncul lagi sebagai kotak baru (ID BoT-SORT baru).
        states = []
        for t in (0.5, 0.6, 0.7):
            w.frame(t, (trk(7, cx=0.75), unit(0)))
            states.append(w.decide(t).state)
        self.assertEqual(states, ["search", "search", "tracking"])
        self.assertEqual(w.hunter.locked_id, 1)
        self.assertEqual(w.gallery.number_of(7), 1)
        self.assertEqual(w.gallery.size, 1)
        self.assertTrue(w.hunter.reacquired(0.7))
        self.assertGreater(w.hunter.reacquired_score, 0.9)
        self.assertFalse(w.hunter.reacquired(2.8))

    def test_visible_lookalike_blocks_gallery_shortcut(self):
        # W (mirip 0,70) tetap terlihat; X baru (mirip 0,80) masuk. Selisih 0,10 < 0,15:
        # AI ragu, jadi KANDIDAT. Galeri tidak boleh memberi X nomor target sendiri.
        w = World()
        lookalike_w = blend(unit(0), unit(1), 0.70)
        lookalike_x = blend(unit(0), unit(2), 0.80)
        w.frame(0.0, (trk(1, cx=0.2), unit(0)))
        w.hunter.lock(1, None, None, 0.0)
        w.frame(0.1, (trk(1, cx=0.2), unit(0)), (trk(2, cx=0.5), lookalike_w))
        self.assertEqual(w.gallery.number_of(2), 2)
        for t in (0.5, 0.6, 0.7, 0.8, 0.9, 1.0, 1.1, 1.2):
            w.frame(t, (trk(2, cx=0.5), lookalike_w), (trk(3, cx=0.8), lookalike_x))
            self.assertNotEqual(w.decide(t).state, "tracking")
        self.assertNotEqual(w.gallery.number_of(3), 1)
        self.assertEqual(w.hunter.state, "candidate")

    def test_person_seen_with_target_never_takes_the_lock(self):
        # T dan P (mirip 0,80) terlihat bersama. P lewat di depan T, T tertutup.
        w = World()
        lookalike = blend(unit(0), unit(1), 0.80)
        w.frame(0.0, (trk(1, cx=0.3), unit(0)), (trk(2, cx=0.7), lookalike))
        w.hunter.lock(1, None, None, 0.0)
        for t in (0.1, 0.6, 1.1):
            w.frame(t, (trk(1, cx=0.3), unit(0)), (trk(2, cx=0.7), lookalike))
        p_number = w.gallery.number_of(2)
        for t in (1.5, 1.6, 1.7, 1.8, 1.9):
            w.frame(t, (trk(2, cx=0.5), lookalike))
            self.assertNotEqual(w.decide(t).state, "tracking")
        self.assertEqual(w.hunter.state, "candidate")
        self.assertEqual(w.hunter.candidate_id, p_number)
        self.assertEqual(w.gallery.number_of(2), p_number)
        self.assertIsNotNone(w.gallery.memory(p_number))
        # T muncul lagi sebagai kotak baru: dikenali dan diikuti lagi.
        for t in (2.0, 2.1, 2.2):
            w.frame(t, (trk(2, cx=0.6), lookalike), (trk(9, cx=0.3), unit(0)))
        self.assertEqual(w.decide(2.2).state, "tracking")
        self.assertEqual(w.gallery.number_of(9), 1)
        self.assertEqual(w.gallery.number_of(2), p_number)

    def test_outgoing_matches_carry_reacquired_score(self):
        from pilot_ai import outgoing_matches

        w = World()
        w.frame(0.0, (trk(1, cx=0.25), unit(0)))
        w.hunter.lock(1, None, None, 0.0)
        w.frame(0.1, (trk(1, cx=0.25), unit(0)))
        for t in (0.5, 0.6, 0.7):
            w.frame(t, (trk(7, cx=0.75), unit(0)))
        self.assertEqual(w.decide(0.7).state, "tracking")
        self.assertEqual(outgoing_matches(w.hunter, 0.8)[1], w.hunter.reacquired_score)
        self.assertNotIn(1, outgoing_matches(w.hunter, 3.0))

    def test_two_similar_people_become_candidate_not_relock(self):
        w = locked_world()
        x, y = blend(unit(0), unit(1), 0.9), blend(unit(0), unit(2), 0.85)
        for t in (0.5, 0.6, 0.7, 0.8):
            w.frame(t, (trk(5, cx=0.25), x), (trk(6, cx=0.75), y))
            self.assertEqual(w.decide(t).state, "candidate")
        self.assertEqual(w.hunter.locked_id, 1)
        self.assertEqual(w.hunter.candidate_id, w.gallery.label_of(5))
        self.assertAlmostEqual(w.hunter.matches[w.gallery.label_of(5)], 0.9, places=4)
        self.assertIsNotNone(w.decide(0.8).search_left_s)

    def test_confirm_candidate_by_tap_keeps_memory(self):
        w = locked_world()
        x, y = blend(unit(0), unit(1), 0.9), blend(unit(0), unit(2), 0.85)
        w.frame(0.5, (trk(5, cx=0.25), x), (trk(6, cx=0.75), y))
        self.assertEqual(w.decide(0.5).state, "candidate")
        before = w.hunter.memory.size
        self.assertTrue(w.hunter.lock(w.hunter.candidate_id, None, None, 0.6))
        self.assertEqual(w.decide(0.6).state, "tracking")
        self.assertEqual(w.hunter.locked_id, 1)
        self.assertEqual(w.gallery.number_of(5), 1)
        self.assertGreaterEqual(w.hunter.memory.size, before)

    def test_tap_other_person_locks_that_number(self):
        w = World()
        w.frame(0.0, (trk(1, cx=0.25), unit(0)), (trk(2, cx=0.75), unit(1)))
        w.hunter.lock(1, None, None, 0.0)
        w.frame(0.5, (trk(2, cx=0.75), unit(1)))
        self.assertEqual(w.decide(0.5).state, "search")
        self.assertTrue(w.hunter.lock(2, None, None, 0.6))
        self.assertEqual(w.hunter.locked_id, 2)
        self.assertEqual(w.decide(0.6).state, "tracking")
        first, second = w.gallery.memory(1), w.gallery.memory(2)
        self.assertIsNotNone(first)
        self.assertLess(first.score(app(unit(1))), 0.1)
        self.assertLess(second.score(app(unit(0))), 0.1)

    def test_tap_pending_box_gets_number_and_locks(self):
        w = World()
        w.frame(0.0, (trk(1), unit(0)))
        w.frame(1.0)
        w.frame(2.0, (trk(9), unit(3)))
        self.assertLess(w.gallery.label_of(9), 0)
        self.assertTrue(w.hunter.lock(w.gallery.label_of(9), None, None, 2.1))
        self.assertEqual(w.hunter.locked_id, 2)
        self.assertEqual(w.gallery.number_of(9), 2)

    def test_no_auto_relock_after_lost(self):
        w = locked_world()
        w.frame(0.5)
        self.assertEqual(w.decide(21.0).state, "lost")
        for t in (21.0, 21.1, 21.2, 21.3, 21.4):
            w.frame(t, (trk(3), unit(0)))
            self.assertEqual(w.decide(t).state, "lost")
        # Setelah HILANG, orang yang mirip hanya ditandai kandidat; operator yang memutuskan.
        self.assertIsNone(w.gallery.number_of(3))
        self.assertEqual(w.hunter.candidate_id, -3)
        self.assertTrue(w.hunter.lock(-3, None, None, 21.5))
        self.assertEqual(w.decide(21.5).state, "tracking")
        self.assertEqual(w.gallery.number_of(3), 1)

    def test_swap_guard_moves_to_search(self):
        w = locked_world()
        for t in (0.25, 0.5, 0.75, 1.0, 1.25):
            w.frame(t, (trk(1), unit(1)))
            self.assertEqual(w.decide(t).state, "tracking")
        w.frame(1.5, (trk(1), unit(1)))
        self.assertEqual(w.decide(1.5).state, "search")

    def test_unlock_clears_memory_no_relock(self):
        w = locked_world()
        w.frame(0.5)
        w.hunter.unlock()
        for t in (1.0, 1.1, 1.2):
            w.frame(t, (trk(4), unit(0)))
        self.assertEqual(w.decide(1.2).state, "none")
        self.assertIsNone(w.hunter.memory)
        self.assertIsNone(w.hunter.locked_id)
        self.assertEqual(w.gallery.number_of(4), 1)

    def test_target_description_and_wanted_ids(self):
        w = locked_world()
        self.assertIsNone(w.hunter.target_description())  # tanpa warna
        w.frame(0.5, (trk(5, cx=0.25), unit(4)), (trk(6, cx=0.75), unit(5)))
        self.assertEqual(w.hunter.wanted_ids(0.5), {w.gallery.label_of(5), w.gallery.label_of(6)})


if __name__ == "__main__":
    unittest.main()
