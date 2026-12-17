import unittest

import numpy as np

from perisai_ai.appearance import Appearance, ColorSignature, color_similarity
from perisai_ai.person_gallery import GalleryConfig, PersonGallery, PersonMemory, good_sample
from perisai_ai.tracker import Box, Track

DIM = 16


def unit(i: int) -> np.ndarray:
    v = np.zeros(DIM, np.float32)
    v[i] = 1.0
    return v


def blend(a: np.ndarray, b: np.ndarray, cos: float) -> np.ndarray:
    """Vektor satuan dengan kosinus ``cos`` terhadap ``a`` (``b`` tegak lurus ``a``)."""
    v = a * cos + b * np.sqrt(1 - cos * cos)
    return (v / np.linalg.norm(v)).astype(np.float32)


def app(vec) -> Appearance:
    return Appearance(np.asarray(vec, np.float32), None)


def trk(tid: int, cx: float = 0.5, conf: float = 0.9, height: float = 0.6) -> Track:
    return Track(tid, Box(cx - 0.06, 0.5 - height / 2, cx + 0.06, 0.5 + height / 2), conf, 0.0, 1)


def colors(upper: str, lower: str, value: float = 1.0) -> ColorSignature:
    h = np.zeros(4, np.float32)
    h[0] = value
    return ColorSignature(h, h.copy(), upper, lower)


class GoodSampleTest(unittest.TestCase):
    def test_good_sample_rules(self):
        self.assertFalse(good_sample(trk(1, conf=0.5), []))
        self.assertFalse(good_sample(trk(1, height=0.07), []))
        other = Track(2, Box(0.47, 0.2, 0.59, 0.8), 0.9, 0.0, 1)
        self.assertFalse(good_sample(trk(1), [other]))
        edge = Track(1, Box(0.005, 0.2, 0.15, 0.8), 0.9, 0.0, 1)
        self.assertFalse(good_sample(edge, []))
        self.assertTrue(good_sample(trk(1), [trk(2, cx=0.2)]))


class PersonMemoryTest(unittest.TestCase):
    def test_sample_rate_limited(self):
        m = PersonMemory()
        self.assertTrue(m.add(app(unit(0)), 0.0))
        self.assertFalse(m.add(app(unit(0)), 0.2))
        self.assertTrue(m.add(app(unit(0)), 0.6))

    def test_memory_capped(self):
        m = PersonMemory()
        for t in range(25):
            m.add(app(unit(0)), float(t))
        self.assertEqual(m.size, 20)

    def test_score_prefers_same_person(self):
        rng = np.random.default_rng(1)
        v = rng.normal(size=DIM).astype(np.float32)
        v /= np.linalg.norm(v)
        m = PersonMemory()
        m.add(app(v), 0.0)
        noisy = v + rng.normal(scale=0.05, size=DIM).astype(np.float32)
        self.assertGreater(m.score(app(noisy / np.linalg.norm(noisy))), 0.8)
        orth = rng.normal(size=DIM).astype(np.float32)
        orth -= orth.dot(v) * v
        self.assertLess(m.score(app(orth / np.linalg.norm(orth))), 0.4)

    def test_score_color_only_when_no_embedding(self):
        m = PersonMemory()
        sig = colors("merah", "hitam")
        m.add(Appearance(None, sig), 0.0)
        probe = colors("merah", "hitam", value=0.5)
        self.assertAlmostEqual(m.score(Appearance(None, probe)), color_similarity(sig, probe), places=5)

    def test_score_none_when_nothing_comparable(self):
        self.assertIsNone(PersonMemory().score(app(unit(0))))

    def test_describe_uses_most_common_names(self):
        m = PersonMemory()
        m.add(Appearance(None, colors("merah", "hitam")), 0.0)
        m.add(Appearance(None, colors("merah", "biru")), 1.0)
        m.add(Appearance(None, colors("oranye", "hitam")), 2.0)
        self.assertEqual(m.describe(), "baju merah, celana hitam")


class PersonGalleryTest(unittest.TestCase):
    def test_first_person_gets_number_immediately(self):
        g = PersonGallery()
        g.update([trk(7)], {7: app(unit(0))}, 0.0)
        self.assertEqual(g.number_of(7), 1)
        self.assertEqual(g.label_of(7), 1)

    def test_returning_person_gets_old_number(self):
        g = PersonGallery()
        g.update([trk(1)], {1: app(unit(0))}, 0.0)
        g.update([], {}, 1.0)
        g.update([trk(5)], {5: app(unit(0))}, 2.0)
        self.assertEqual(g.label_of(5), -5)
        g.update([trk(5)], {5: app(unit(0))}, 2.1)
        self.assertEqual(g.label_of(5), -5)
        g.update([trk(5)], {5: app(unit(0))}, 2.2)
        self.assertEqual(g.number_of(5), 1)

    def test_pinned_number_is_left_to_the_hunter(self):
        # Nomor target yang dikunci hanya boleh dikembalikan oleh Memori Target
        # (Hunter, yang juga membandingkan dengan semua kotak yang terlihat).
        g = PersonGallery()
        g.update([trk(1)], {1: app(unit(0))}, 0.0)
        g.pinned = 1
        g.update([], {}, 1.0)
        for t in (2.0, 2.1, 2.2, 2.5, 2.9):
            g.update([trk(5)], {5: app(unit(0))}, t)
            self.assertNotEqual(g.number_of(5), 1)
        g.update([trk(5)], {5: app(unit(0))}, 3.1)
        self.assertEqual(g.number_of(5), 2)

    def test_unsure_gets_new_number(self):
        g = PersonGallery()
        a, b = unit(0), blend(unit(0), unit(1), 0.95)
        g.update([trk(1, cx=0.25), trk(2, cx=0.75)], {1: app(a), 2: app(b)}, 0.0)
        self.assertEqual((g.number_of(1), g.number_of(2)), (1, 2))
        g.update([], {}, 1.0)
        for t in (2.0, 2.3, 2.6):
            g.update([trk(3)], {3: app(a)}, t)
            self.assertIsNone(g.number_of(3))
        g.update([trk(3)], {3: app(a)}, 3.1)
        self.assertEqual(g.number_of(3), 3)

    def test_two_similar_boxes_do_not_take_same_number(self):
        g = PersonGallery()
        a = unit(0)
        g.update([trk(1)], {1: app(a)}, 0.0)
        g.update([], {}, 1.0)
        x, y = blend(a, unit(1), 0.9), blend(a, unit(2), 0.85)
        boxes = [trk(5, cx=0.25), trk(6, cx=0.75)]
        for t in (2.0, 2.2, 2.4, 2.6, 2.8):
            g.update(boxes, {5: app(x), 6: app(y)}, t)
            self.assertNotIn(1, (g.number_of(5), g.number_of(6)))
        g.update(boxes, {5: app(x), 6: app(y)}, 3.1)
        self.assertEqual({g.number_of(5), g.number_of(6)}, {2, 3})

    def test_pinned_number_never_forgotten(self):
        g = PersonGallery(GalleryConfig(max_people=2))
        g.update([trk(1)], {1: app(unit(0))}, 0.0)
        g.pinned = 1
        g.update([], {}, 700.0)
        self.assertIsNotNone(g.memory(1))
        for i, tid in enumerate((2, 3, 4)):
            t = 701.0 + i * 3
            g.update([trk(tid)], {tid: app(unit(tid))}, t)
            g.update([trk(tid)], {tid: app(unit(tid))}, t + 1.1)
            g.update([], {}, t + 1.2)
        self.assertIsNotNone(g.memory(1))
        self.assertEqual(g.size, 2)

    def test_one_number_one_box(self):
        g = PersonGallery()
        g.update([trk(1, cx=0.25)], {1: app(unit(0))}, 0.0)
        for t in (0.1, 0.2, 0.3, 0.4):
            g.update([trk(1, cx=0.25), trk(2, cx=0.75)], {1: app(unit(0)), 2: app(unit(0))}, t)
            self.assertNotEqual(g.number_of(2), 1)
        self.assertEqual(g.number_of(1), 1)
        self.assertEqual(g.number_of(2), 2)

    def test_tracked_id_keeps_number(self):
        g = PersonGallery()
        g.update([trk(1)], {1: app(unit(0))}, 0.0)
        for t in (0.1, 0.2, 0.3):
            g.update([trk(1)], {}, t)
        self.assertEqual(g.number_of(1), 1)

    def test_swap_guard_unassigns(self):
        g = PersonGallery()
        g.update([trk(1)], {1: app(unit(0))}, 0.0)
        for t in (0.5, 1.0):
            g.update([trk(1)], {1: app(unit(1))}, t)
            self.assertEqual(g.number_of(1), 1)
        g.update([trk(1)], {1: app(unit(1))}, 1.5)
        self.assertIsNone(g.number_of(1))
        g.update([trk(1)], {1: app(unit(1))}, 2.6)
        self.assertEqual(g.number_of(1), 2)

    def test_forget_after_10_minutes(self):
        g = PersonGallery()
        g.update([trk(1)], {1: app(unit(0))}, 0.0)
        g.update([], {}, 601.0)
        self.assertEqual(g.size, 0)
        g.update([trk(2)], {2: app(unit(0))}, 602.0)
        self.assertEqual(g.number_of(2), 2)

    def test_max_people_drops_oldest(self):
        g = PersonGallery(GalleryConfig(max_people=50))
        rng = np.random.default_rng(3)
        for i in range(51):
            v = rng.normal(size=DIM).astype(np.float32)
            v /= np.linalg.norm(v)
            t = i * 3.0
            g.update([trk(i + 1)], {i + 1: app(v)}, t)
            g.update([trk(i + 1)], {i + 1: app(v)}, t + 1.1)
            self.assertIsNotNone(g.number_of(i + 1))
            g.update([], {}, t + 1.2)
        self.assertEqual(g.size, 50)
        self.assertIsNone(g.memory(1))
        self.assertIsNotNone(g.memory(51))

    def test_forget_tracks_keeps_memories(self):
        g = PersonGallery()
        g.update([trk(1)], {1: app(unit(0))}, 0.0)
        g.forget_tracks()
        self.assertEqual(g.size, 1)
        for t in (1.0, 1.1, 1.2):
            g.update([trk(1)], {1: app(unit(0))}, t)
        self.assertEqual(g.number_of(1), 1)

    def test_assign_merges_and_retires_old_number(self):
        g = PersonGallery()
        g.update([trk(1, cx=0.25), trk(2, cx=0.75)], {1: app(unit(0)), 2: app(unit(1))}, 0.0)
        self.assertEqual(g.number_of(2), 2)
        g.update([trk(2, cx=0.75)], {}, 1.0)
        g.assign(2, 1, 1.0)
        self.assertEqual(g.number_of(2), 1)
        self.assertIsNone(g.memory(2))
        self.assertEqual(g.memory(1).size, 2)

    def test_label_and_track_of(self):
        g = PersonGallery()
        g.update([trk(1, cx=0.25)], {1: app(unit(0))}, 0.0)
        g.update([], {}, 1.0)
        g.update([trk(4, cx=0.25), trk(9, cx=0.75)], {4: app(unit(1)), 9: app(unit(2))}, 2.0)
        labels = {t.id for t in g.label([trk(4, cx=0.25), trk(9, cx=0.75)])}
        self.assertEqual(labels, {-4, -9})
        self.assertEqual(g.track_of(-9), 9)
        n = g.new_number(9, 2.0)
        self.assertEqual(g.track_of(n), 9)
        self.assertIsNone(g.track_of(-9))


if __name__ == "__main__":
    unittest.main()
