import struct
import unittest

import websocket

from perisai_ai.link import AppLink
from perisai_ai.protocol import PROTOCOL_MISMATCH


class FakeWs:
    def __init__(self, code: int, reason: str = "") -> None:
        self.data = struct.pack("!H", code) + reason.encode()

    def recv_data_frame(self, _control):
        return websocket.ABNF.OPCODE_CLOSE, self.data


class LinkCloseTest(unittest.TestCase):
    def receive(self, code: int) -> tuple[AppLink, list[str]]:
        logs: list[str] = []
        link = AppLink("ws://127.0.0.1:1/pilot?token=X", hello="{}", log=logs.append)
        link._running = True
        link._receive(FakeWs(code, "protocol"))
        return link, logs

    def test_protocol_mismatch_is_fatal(self):
        link, logs = self.receive(4426)
        self.assertEqual(link.fatal, PROTOCOL_MISMATCH)
        self.assertIn(f"[app] {PROTOCOL_MISMATCH}", logs)

    def test_busy_is_not_fatal(self):
        link, _ = self.receive(4409)
        self.assertIsNone(link.fatal)


if __name__ == "__main__":
    unittest.main()
