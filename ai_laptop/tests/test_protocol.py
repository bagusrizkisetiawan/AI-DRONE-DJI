import json
import unittest

from perisai_ai.hunter import HunterDecision
from perisai_ai.protocol import PROTOCOL, cmd_message, hello_message, rtsp_url_for, tracks_message
from perisai_ai.tracker import Box, Track


def box_track(tid: int) -> Track:
    return Track(tid, Box(0.4, 0.2, 0.5, 0.7), 0.87, 0, 1)


class ProtocolTest(unittest.TestCase):
    def test_hello_protocol_2(self):
        self.assertEqual(PROTOCOL, 2)
        self.assertEqual(json.loads(hello_message("YOLO"))["protocol"], 2)

    def test_cmd(self):
        message = json.loads(cmd_message(7, HunterDecision("tracking", 12.3456, -0.25, None)))
        self.assertEqual(message, {"type": "cmd", "seq": 7, "yaw": 12.35, "forward": -0.25, "state": "tracking"})

    def test_cmd_includes_search_left_only_when_set(self):
        message = json.loads(cmd_message(8, HunterDecision("search", 15.0, 0.0, 17.46)))
        self.assertEqual(message["state"], "search")
        self.assertEqual(message["searchLeft"], 17.5)
        self.assertNotIn("searchLeft", json.loads(cmd_message(9, HunterDecision("tracking", 0.0, 0.0, None))))

    def test_nan_ditolak(self):
        with self.assertRaises(ValueError):
            cmd_message(1, HunterDecision("tracking", float("nan"), 0.0, None))

    def test_tracks_xywh(self):
        message = json.loads(tracks_message(9, [box_track(3)], 3, 14.25))
        self.assertEqual(message["locked"], 3)
        self.assertEqual(message["boxes"][0], {"id": 3, "x": 0.4, "y": 0.2, "w": 0.1, "h": 0.5, "conf": 0.87})
        self.assertNotIn("fps", json.loads(tracks_message(9, [], None, None)))

    def test_pending_box_has_flag(self):
        boxes = json.loads(tracks_message(1, [box_track(-9), box_track(4)], None, None))["boxes"]
        self.assertEqual((boxes[0]["id"], boxes[0]["pending"]), (-9, True))
        self.assertNotIn("pending", boxes[1])

    def test_tracks_include_match_candidate_target(self):
        message = json.loads(
            tracks_message(
                2,
                [box_track(5), box_track(6)],
                1,
                None,
                matches={5: 0.72345},
                candidate_id=None,
                target={"colors": "baju merah, celana hitam", "reacquired": True},
            )
        )
        self.assertEqual(message["boxes"][0]["match"], 0.723)
        self.assertNotIn("match", message["boxes"][1])
        self.assertIn("candidate", message)
        self.assertIsNone(message["candidate"])
        self.assertEqual(message["target"], {"colors": "baju merah, celana hitam", "reacquired": True})
        self.assertEqual(json.loads(tracks_message(3, [], 1, None, candidate_id=5))["candidate"], 5)
        self.assertNotIn("target", json.loads(tracks_message(3, [], None, None)))

    def test_url_rtsp_diarahkan_ke_ip_yang_dipakai_laptop(self):
        urls = ["rtsp://perisai:perisai@10.0.2.15:8554/live", "rtsp://perisai:perisai@192.168.1.20:8554/live"]
        self.assertEqual(rtsp_url_for(urls, "192.168.1.20"), "rtsp://perisai:perisai@192.168.1.20:8554/live")
        self.assertEqual(rtsp_url_for(urls, "127.0.0.1", 18554), "rtsp://perisai:perisai@127.0.0.1:18554/live")
        self.assertEqual(rtsp_url_for(["rtsp://10.0.0.5:8554/streaming/live/1"], "10.0.0.5"), "rtsp://10.0.0.5:8554/streaming/live/1")
        self.assertIsNone(rtsp_url_for([], "10.0.0.5"))


if __name__ == "__main__":
    unittest.main()
