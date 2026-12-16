import unittest

from perisai_ai.tracker import Box, Detection, IouTracker


def det(cx: float, cy: float = 0.5) -> Detection:
    return Detection(Box(cx - 0.05, cy - 0.2, cx + 0.05, cy + 0.2), 0.9)


class TrackerTest(unittest.TestCase):
    def test_orang_yang_sama_tetap_id_yang_sama(self):
        tracker = IouTracker()
        first = tracker.update([det(0.2), det(0.8)], now=0.0)
        ids = {round(t.box.cx, 1): t.id for t in first}
        second = tracker.update([det(0.82), det(0.22)], now=0.1)
        self.assertEqual({round(t.box.cx, 1): t.id for t in second}, ids)

    def test_gerak_cepat_dicocokkan_lewat_jarak_pusat(self):
        tracker = IouTracker()
        a = tracker.update([det(0.30)], now=0.0)[0]
        b = tracker.update([det(0.42)], now=0.1)[0]
        self.assertEqual(a.id, b.id)

    def test_orang_baru_id_baru_dan_track_lama_dihapus(self):
        tracker = IouTracker(max_missing_s=2.0)
        a = tracker.update([det(0.2)], now=0.0)[0]
        self.assertEqual(tracker.update([], now=1.0), [])
        self.assertIsNotNone(tracker.get(a.id))
        tracker.update([], now=2.5)
        self.assertIsNone(tracker.get(a.id))
        b = tracker.update([det(0.2)], now=2.6)[0]
        self.assertNotEqual(a.id, b.id)


if __name__ == "__main__":
    unittest.main()
