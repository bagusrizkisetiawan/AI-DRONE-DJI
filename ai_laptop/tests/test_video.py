import os
import tempfile
import time
import unittest

import cv2
import numpy as np

from perisai_ai.video import LatestFrameReader


class FilePlaybackTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.path = os.path.join(self.dir.name, "uji.avi")
        writer = cv2.VideoWriter(self.path, cv2.VideoWriter_fourcc(*"MJPG"), 10.0, (64, 48))
        for i in range(10):
            writer.write(np.full((48, 64, 3), i * 20, np.uint8))
        writer.release()

    def tearDown(self):
        self.dir.cleanup()

    def test_file_plays_at_its_own_fps_then_goes_stale(self):
        reader = LatestFrameReader(self.path, log=lambda _m: None)
        reader.start()
        try:
            time.sleep(0.35)
            _, early, _ = reader.latest()
            self.assertGreaterEqual(early, 2)
            self.assertLessEqual(early, 6)  # 10 fps: bukan sekaligus 10 frame
            time.sleep(1.2)
            _, done, captured_at = reader.latest()
            self.assertEqual(done, 10)
            time.sleep(0.4)
            _, after, captured_again = reader.latest()
            self.assertEqual(after, 10)  # tidak diputar ulang
            self.assertEqual(captured_again, captured_at)
        finally:
            reader.stop()


if __name__ == "__main__":
    unittest.main()
