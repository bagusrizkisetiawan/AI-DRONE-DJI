import unittest

from perisai_ai.follow import FollowConfig, follow_command, pick_target
from perisai_ai.tracker import Box, Track


def person(cx: float, height: float = 0.45) -> Box:
    return Box(cx - 0.05, 0.5 - height / 2, cx + 0.05, 0.5 + height / 2)


class FollowCommandTest(unittest.TestCase):
    def test_target_di_kanan_putar_kanan(self):
        yaw, forward = follow_command(person(0.8), FollowConfig())
        # (0.6 - 0.06) * 45 = 24.3
        self.assertAlmostEqual(yaw, 24.3, places=3)
        self.assertEqual(forward, 0.0)

    def test_target_di_kiri_putar_kiri_dan_dibatasi(self):
        yaw, _ = follow_command(person(0.0), FollowConfig(max_yaw_dps=30))
        self.assertEqual(yaw, -30)

    def test_di_tengah_diam(self):
        self.assertEqual(follow_command(person(0.52), FollowConfig()), (0.0, 0.0))

    def test_maju_hanya_bila_diizinkan(self):
        far = person(0.5, height=0.2)
        self.assertEqual(follow_command(far, FollowConfig(allow_forward=False))[1], 0.0)
        # (0.45 - 0.2 - 0.04) * 3 = 0.63
        self.assertAlmostEqual(follow_command(far, FollowConfig(allow_forward=True))[1], 0.63, places=3)
        very_far = person(0.5, height=0.05)
        self.assertEqual(follow_command(very_far, FollowConfig(allow_forward=True, max_forward_mps=1.0))[1], 1.0)

    def test_mundur_maksimal_separuh(self):
        near = person(0.5, height=0.9)
        forward = follow_command(near, FollowConfig(allow_forward=True, max_forward_mps=1.0))[1]
        self.assertEqual(forward, -0.5)

    def test_batas_dari_aplikasi(self):
        config = FollowConfig()
        config.apply_limits({"maxYaw": 20, "maxForward": 0.5, "allowForward": True})
        self.assertEqual((config.max_yaw_dps, config.max_forward_mps, config.allow_forward), (20.0, 0.5, True))
        config.apply_limits({"maxYaw": "x"})
        self.assertEqual(config.max_yaw_dps, 20.0)


class PickTargetTest(unittest.TestCase):
    def test_kotak_terkecil_menang_dan_toleransi(self):
        big = Track(1, Box(0.1, 0.1, 0.9, 0.9), 0.9, 0, 1)
        small = Track(2, Box(0.4, 0.4, 0.5, 0.6), 0.9, 0, 1)
        self.assertEqual(pick_target([big, small], 0.45, 0.5).id, 2)
        self.assertEqual(pick_target([small], 0.53, 0.5).id, 2)
        self.assertIsNone(pick_target([small], 0.7, 0.5))


if __name__ == "__main__":
    unittest.main()
