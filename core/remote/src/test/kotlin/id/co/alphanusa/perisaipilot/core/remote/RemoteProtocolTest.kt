package id.co.alphanusa.perisaipilot.core.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteProtocolTest {
    @Test
    fun `perintah AI dibaca lengkap`() {
        val message = RemoteProtocol.decode("""{"type":"cmd","seq":42,"yaw":12.5,"forward":-0.3,"state":"tracking"}""")
        assertEquals(AiMessage.Command(42, 12.5f, -0.3f, AiTargetState.TRACKING), message)
    }

    @Test
    fun `perintah tanpa keadaan dianggap belum ada target`() {
        val message = RemoteProtocol.decode("""{"type":"cmd","seq":1,"yaw":10}""") as AiMessage.Command
        assertEquals(AiTargetState.NONE, message.target)
        assertEquals(0f, message.forwardMps)
    }

    @Test
    fun `angka tidak valid dan pesan rusak ditolak`() {
        assertNull(RemoteProtocol.decode("""{"type":"cmd","seq":1,"yaw":NaN,"state":"tracking"}"""))
        assertNull(RemoteProtocol.decode("""{"type":"cmd","seq":1,"yaw":"12","state":"tracking"}"""))
        assertNull(RemoteProtocol.decode("""{"type":"cmd","yaw":12,"state":"tracking"}"""))
        assertNull(RemoteProtocol.decode("""{"type":"terbang_sendiri"}"""))
        assertNull(RemoteProtocol.decode("bukan json"))
        assertNull(RemoteProtocol.decode("[1,2,3]"))
    }

    @Test
    fun `kotak dibaca ternormalisasi dan kotak rusak dibuang`() {
        val message = RemoteProtocol.decode(
            """{"type":"tracks","seq":7,"locked":3,"fps":14.5,"boxes":[
                {"id":3,"x":0.4,"y":0.2,"w":0.1,"h":0.5,"conf":0.9},
                {"id":4,"x":0.9,"y":0.1,"w":0.3,"h":0.4},
                {"id":5,"x":0.1,"y":0.1,"w":0,"h":0.4},
                {"x":0.1,"y":0.1,"w":0.1,"h":0.4}
            ]}""",
        ) as AiMessage.Tracks
        assertEquals(3, message.lockedId)
        assertEquals(14.5f, message.fps!!, 0.001f)
        assertEquals(listOf(3, 4), message.boxes.map { it.id })
        val first = message.boxes[0].box
        assertEquals(0.4f, first.left, 0.001f)
        assertEquals(0.7f, first.bottom, 0.001f)
        // Kotak yang melewati tepi frame dipotong ke 0..1.
        assertEquals(1f, message.boxes[1].box.right, 0.001f)
        assertEquals(1f, message.boxes[1].confidence, 0.001f)
    }

    @Test
    fun `pesan aplikasi ditulis sesuai protokol`() {
        val lock = Json.parseToJsonElement(RemoteProtocol.encode(AppMessage.Lock(3, 0.47f, 0.38f))).jsonObject
        assertEquals("lock", lock["type"]!!.jsonPrimitive.content)
        assertEquals(3, lock["id"]!!.jsonPrimitive.int)
        assertEquals(0.47f, lock["x"]!!.jsonPrimitive.float, 0.0001f)

        val noId = Json.parseToJsonElement(RemoteProtocol.encode(AppMessage.Lock(null, 0.1f, 0.2f))).jsonObject
        assertTrue("id" !in noId)

        val status = Json.parseToJsonElement(
            RemoteProtocol.encode(
                AppMessage.Status(
                    follow = true,
                    drone = DroneSnapshot(flying = true, virtualStick = true, altitudeM = 2.5f, batteryPercent = 81, headingDeg = -8f),
                    limits = RemoteLimits(30f, 1f, allowForward = false),
                ),
            ),
        ).jsonObject
        assertTrue(status["follow"]!!.jsonPrimitive.boolean)
        assertEquals(81, status["drone"]!!.jsonObject["battery"]!!.jsonPrimitive.int)
        assertEquals(false, status["limits"]!!.jsonObject["allowForward"]!!.jsonPrimitive.boolean)

        val video = Json.parseToJsonElement(RemoteProtocol.encode(AppMessage.Video(listOf("rtsp://a/live")))).jsonObject
        assertEquals("rtsp://a/live", video["rtsp"]!!.jsonArray[0].jsonPrimitive.content)
        assertEquals("""{"type":"unlock"}""", RemoteProtocol.encode(AppMessage.Unlock))
    }

    @Test
    fun `token dan path diperiksa`() {
        val config = RemoteConfig(token = "K7QX2M")
        assertTrue(config.authorizes("/pilot?token=K7QX2M"))
        assertTrue(config.authorizes("/pilot/?token=K7QX2M&x=1"))
        assertEquals(false, config.authorizes("/pilot?token=SALAH1"))
        assertEquals(false, config.authorizes("/pilot"))
        assertEquals(false, config.authorizes("/lain?token=K7QX2M"))
        assertEquals(false, config.authorizes(null))
        assertTrue(RemoteConfig.isValidToken(RemoteConfig.newToken()))
    }
}
