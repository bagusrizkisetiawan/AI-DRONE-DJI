import os
import unittest

import numpy as np

from perisai_ai.appearance import ReidEncoder, ReidUnavailable, color_signature, color_similarity
from perisai_ai.tracker import Box

MODEL = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "yolo26n-reid.onnx")

RED = (0, 0, 200)
BLACK = (20, 20, 20)
BLUE = (200, 0, 0)
WHITE = (240, 240, 240)


def scene(upper_bgr, lower_bgr, box=(0.4, 0.1, 0.6, 0.9), w=320, h=240):
    """Latar abu-abu dengan satu 'orang': atas satu warna, bawah warna lain (batas di 55% tinggi)."""
    img = np.full((h, w, 3), 128, np.uint8)
    left, top, right, bottom = box
    x0, x1 = int(left * w), int(right * w)
    y0, y1 = int(top * h), int(bottom * h)
    mid = y0 + int((y1 - y0) * 0.55)
    img[y0:mid, x0:x1] = upper_bgr
    img[mid:y1, x0:x1] = lower_bgr
    return img, Box(*box)


class ColorTest(unittest.TestCase):
    def test_names_red_shirt_black_pants(self):
        img, box = scene(RED, BLACK)
        sig = color_signature(img, box)
        self.assertEqual(sig.upper_name, "merah")
        self.assertEqual(sig.lower_name, "hitam")

    def test_same_person_similar_other_person_not(self):
        img_a, box = scene(RED, BLACK)
        img_b, _ = scene(BLUE, WHITE)
        a = color_signature(img_a, box)
        b = color_signature(img_b, box)
        self.assertGreater(color_similarity(a, color_signature(img_a, box)), 0.9)
        self.assertLess(color_similarity(a, b), 0.4)

    def test_tiny_box_returns_none(self):
        img, _ = scene(RED, BLACK)
        tiny = Box(0.5, 0.5, 0.5 + 3 / 320, 0.5 + 3 / 240)
        self.assertIsNone(color_signature(img, tiny))


class ReidEncoderTest(unittest.TestCase):
    def test_missing_model_raises_clear_error(self):
        with self.assertRaises(ReidUnavailable) as ctx:
            ReidEncoder("tidak-ada.onnx")
        self.assertIn("pengenal orang", str(ctx.exception))
        self.assertIn("tidak-ada.onnx", str(ctx.exception))

    @unittest.skipUnless(os.path.exists(MODEL), "yolo26n-reid.onnx belum diunduh")
    def test_embed_shapes(self):
        encoder = ReidEncoder(MODEL)
        img, box = scene(RED, BLACK)
        other = Box(0.05, 0.1, 0.25, 0.9)
        tiny = Box(0.5, 0.5, 0.5 + 3 / 320, 0.5 + 3 / 240)
        out = encoder.embed(img, [box, other, tiny])
        self.assertEqual(len(out), 3)
        self.assertAlmostEqual(float(np.linalg.norm(out[0])), 1.0, places=4)
        self.assertAlmostEqual(float(np.linalg.norm(out[1])), 1.0, places=4)
        self.assertIsNone(out[2])


if __name__ == "__main__":
    unittest.main()
