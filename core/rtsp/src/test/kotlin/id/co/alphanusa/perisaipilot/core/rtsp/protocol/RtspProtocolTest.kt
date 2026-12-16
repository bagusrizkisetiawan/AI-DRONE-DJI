package id.co.alphanusa.perisaipilot.core.rtsp.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class RtspProtocolTest {
    @Test
    fun `split annex-b dengan start code 3 dan 4 byte`() {
        val data = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 0, 0, 1, 0x68, 3, 0, 0, 0, 1, 0x65, 4, 5)
        val nals = AnnexB.split(data)
        assertEquals(3, nals.size)
        assertArrayEquals(byteArrayOf(0x67, 1, 2), nals[0])
        assertArrayEquals(byteArrayOf(0x68, 3), nals[1])
        assertArrayEquals(byteArrayOf(0x65, 4, 5), nals[2])
        assertEquals(AnnexB.NAL_IDR, AnnexB.nalType(nals[2]))
    }

    @Test
    fun `NAL kecil dikirim utuh, NAL besar dipecah FU-A`() {
        val small = byteArrayOf(0x65, 1, 2, 3)
        assertEquals(listOf(small.toList()), H264RtpPayloads.fragment(small, 10).map { it.toList() })

        val big = ByteArray(25) { it.toByte() }.also { it[0] = 0x65 }
        val fragments = H264RtpPayloads.fragment(big, 10)
        assertEquals(3, fragments.size)
        // FU indicator: NRI dari header asli + tipe 28.
        assertEquals(0x7C.toByte(), fragments[0][0])
        assertEquals(0x85.toByte(), fragments[0][1]) // start bit + tipe 5
        assertEquals(0x05.toByte(), fragments[1][1])
        assertEquals(0x45.toByte(), fragments[2][1]) // end bit + tipe 5
        // Isi gabungan = NAL asli tanpa byte header.
        val joined = fragments.flatMap { it.drop(2) }
        assertEquals(big.drop(1), joined)
    }

    @Test
    fun `header RTP memuat marker, sequence, timestamp, ssrc`() {
        val packet = RtpPacket.build(byteArrayOf(9), payloadType = 96, sequence = 0x1234, timestamp = 0xAABBCCDDL, ssrc = 0x01020304, marker = true)
        assertEquals(0x80.toByte(), packet[0])
        assertEquals((0x80 or 96).toByte(), packet[1])
        assertEquals(0x12.toByte(), packet[2])
        assertEquals(0x34.toByte(), packet[3])
        assertEquals(0xAA.toByte(), packet[4])
        assertEquals(0xDD.toByte(), packet[7])
        assertEquals(0x04.toByte(), packet[11])
        assertEquals(9.toByte(), packet[12])
    }

    @Test
    fun `transport TCP dan UDP dikenali, multicast ditolak`() {
        assertEquals(RtpTransport.Tcp(0, 1), RtpTransport.parse("RTP/AVP/TCP;unicast;interleaved=0-1"))
        assertEquals(RtpTransport.Udp(5000, 5001), RtpTransport.parse("RTP/AVP;unicast;client_port=5000-5001"))
        assertNull(RtpTransport.parse("RTP/AVP;multicast;port=5000-5001"))
        assertEquals(
            RtpTransport.Tcp(2, 3),
            RtpTransport.parse("RTP/AVP;multicast,RTP/AVP/TCP;unicast;interleaved=2-3"),
        )
    }

    @Test
    fun `pembaca melewati paket interleaved dan membaca request`() {
        val raw = byteArrayOf('$'.code.toByte(), 1, 0, 2, 7, 7) +
            "OPTIONS rtsp://10.0.0.2:8554/live RTSP/1.0\r\nCSeq: 2\r\nUser-Agent: test\r\n\r\n".toByteArray()
        val input = RtspInput(ByteArrayInputStream(raw))
        assertEquals(RtspInput.Message.Interleaved, input.read())
        val request = (input.read() as RtspInput.Message.Request).request
        assertEquals("OPTIONS", request.method)
        assertEquals("2", request.cseq)
        assertNull(input.read())
    }

    @Test
    fun `SDP memuat parameter set dan profile`() {
        val sps = byteArrayOf(0x67, 0x42, 0xC0.toByte(), 0x1F, 0x11)
        val pps = byteArrayOf(0x68, 0x22)
        val sdp = Sdp.h264(1, "10.0.0.2", sps, pps, 96)
        assertTrue(sdp.contains("profile-level-id=42C01F"))
        assertTrue(sdp.contains("sprop-parameter-sets=${Base64.encode(sps)},${Base64.encode(pps)}"))
        assertTrue(sdp.endsWith("\r\n"))
    }

    @Test
    fun `base64 sesuai standar`() {
        assertEquals("", Base64.encode(ByteArray(0)))
        assertEquals("Zg==", Base64.encode("f".toByteArray()))
        assertEquals("Zm8=", Base64.encode("fo".toByteArray()))
        assertEquals("Zm9v", Base64.encode("foo".toByteArray()))
        assertEquals("cGVyaXNhaTpwZXJpc2Fp", Base64.encode("perisai:perisai".toByteArray()))
    }
}
