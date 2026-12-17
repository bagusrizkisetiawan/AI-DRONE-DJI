import unittest

from perisai_ai.person_tracker import tracks_from_result
from perisai_ai.tracker import Box


class TracksFromResultTest(unittest.TestCase):
    def test_tracks_from_result_maps_fields(self):
        boxes = [[0.1, 0.2, 0.3, 0.8], [0.5, 0.1, 0.7, 0.9]]
        tracks = tracks_from_result(boxes, [7, 9], [0.9, 0.6], now=12.5)
        self.assertEqual([t.id for t in tracks], [7, 9])
        self.assertEqual(tracks[0].box, Box(0.1, 0.2, 0.3, 0.8))
        self.assertAlmostEqual(tracks[1].confidence, 0.6)
        self.assertTrue(all(t.last_seen == 12.5 for t in tracks))

    def test_unconfirmed_ids_dropped(self):
        boxes = [[0.1, 0.2, 0.3, 0.8], [0.5, 0.1, 0.7, 0.9]]
        self.assertEqual(tracks_from_result(boxes, None, [0.9, 0.6], now=0.0), [])
        tracks = tracks_from_result(boxes, [3, None], [0.9, 0.6], now=0.0)
        self.assertEqual([t.id for t in tracks], [3])

    def test_boxes_clamped(self):
        tracks = tracks_from_result([[-0.1, 0.2, 1.2, 0.9]], [1], [0.8], now=0.0)
        self.assertEqual(tracks[0].box, Box(0.0, 0.2, 1.0, 0.9))


if __name__ == "__main__":
    unittest.main()
