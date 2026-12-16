import json
import unittest

from perisai_ai.protocol import cmd_message, rtsp_url_for, tracks_message
from perisai_ai.tracker import Box, Track


class ProtocolTest(unittest.TestCase):
    def test_cmd(self):
        message = json.loads(cmd_message(7, 12.3456, -0.25, "tracking"))
        self.assertEqual(message, {"type": "cmd", "seq": 7, "yaw": 12.35, "forward": -0.25, "state": "tracking"})

    def test_nan_ditolak(self):
        with self.assertRaises(ValueError):
            cmd_message(1, float("nan"), 0.0, "tracking")

    def test_tracks_xywh(self):
        track = Track(3, Box(0.4, 0.2, 0.5, 0.7), 0.87, 0, 1)
        message = json.loads(tracks_message(9, [track], 3, 14.25))
        self.assertEqual(message["locked"], 3)
        self.assertEqual(message["boxes"][0], {"id": 3, "x": 0.4, "y": 0.2, "w": 0.1, "h": 0.5, "conf": 0.87})
        self.assertNotIn("fps", json.loads(tracks_message(9, [], None, None)))

    def test_url_rtsp_diarahkan_ke_ip_yang_dipakai_laptop(self):
        urls = ["rtsp://perisai:perisai@10.0.2.15:8554/live", "rtsp://perisai:perisai@192.168.1.20:8554/live"]
        self.assertEqual(rtsp_url_for(urls, "192.168.1.20"), "rtsp://perisai:perisai@192.168.1.20:8554/live")
        self.assertEqual(rtsp_url_for(urls, "127.0.0.1", 18554), "rtsp://perisai:perisai@127.0.0.1:18554/live")
        self.assertEqual(rtsp_url_for(["rtsp://10.0.0.5:8554/streaming/live/1"], "10.0.0.5"), "rtsp://10.0.0.5:8554/streaming/live/1")
        self.assertIsNone(rtsp_url_for([], "10.0.0.5"))


if __name__ == "__main__":
    unittest.main()
