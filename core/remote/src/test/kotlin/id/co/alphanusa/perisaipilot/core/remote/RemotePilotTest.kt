package id.co.alphanusa.perisaipilot.core.remote

import id.co.alphanusa.perisaipilot.core.aipilot.BoundingBox
import id.co.alphanusa.perisaipilot.core.aipilot.FollowConfig
import id.co.alphanusa.perisaipilot.core.aipilot.PilotStatus
import id.co.alphanusa.perisaipilot.core.aipilot.StickCommand
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemotePilotTest {
    private class FakeLink : RemoteLink {
        override val connected = MutableStateFlow(false)
        override val messages = MutableSharedFlow<AiMessage>(extraBufferCapacity = 64)
        val sent = mutableListOf<AppMessage>()

        override fun send(message: AppMessage) {
            if (connected.value) sent += message
        }
    }

    private val link = FakeLink()
    private val toDrone = mutableListOf<StickCommand>()
    private var seq = 0L

    private fun TestScope.newPilot(config: FollowConfig = FollowConfig()): RemotePilot {
        val pilot = RemotePilot(sink = { toDrone += it }, link = link, clock = { testScheduler.currentTime }, config = config)
        pilot.start(backgroundScope)
        runCurrent()
        return pilot
    }

    private fun TestScope.connect() {
        link.connected.value = true
        runCurrent()
    }

    private fun TestScope.ai(message: AiMessage) {
        link.messages.tryEmit(message)
        runCurrent()
    }

    private fun person(id: Int, centerX: Float) = RemoteBox(id, BoundingBox(centerX - 0.05f, 0.3f, centerX + 0.05f, 0.75f), 0.9f)

    private fun tracks(lockedId: Int?, vararg boxes: RemoteBox) = AiMessage.Tracks(++seq, boxes.toList(), lockedId, fps = 15f)

    private fun cmd(yaw: Float, forward: Float = 0f, target: AiTargetState = AiTargetState.TRACKING) =
        AiMessage.Command(++seq, yaw, forward, target)

    /** Sambung, tampilkan dua orang, operator mengunci #2, AI mengonfirmasi, follow aktif. */
    private fun TestScope.following(config: FollowConfig = FollowConfig()): RemotePilot {
        val pilot = newPilot(config)
        connect()
        ai(tracks(null, person(1, 0.2f), person(2, 0.8f)))
        assertTrue(pilot.lockAt(0.8f, 0.5f))
        ai(tracks(2, person(1, 0.2f), person(2, 0.8f)))
        assertTrue(pilot.setFollowEnabled(true))
        return pilot
    }

    @Test
    fun `tersambung mengirim hello, video, dan status`() = runTest {
        val pilot = newPilot()
        pilot.setVideoUrls(listOf("rtsp://perisai:perisai@10.0.0.2:8554/live"))
        connect()

        assertTrue(link.sent[0] is AppMessage.Hello)
        assertEquals(AppMessage.Video(listOf("rtsp://perisai:perisai@10.0.0.2:8554/live")), link.sent[1])
        assertTrue(link.sent.any { it is AppMessage.Status })
        advanceTimeBy(150)
        runCurrent()
        assertEquals(PilotStatus.NO_TARGET, pilot.state.value.status)
    }

    @Test
    fun `ketukan mengunci kotak dari AI dan meminta AI mengunci ID itu`() = runTest {
        val pilot = newPilot()
        connect()
        ai(tracks(null, person(1, 0.2f), person(2, 0.8f)))

        assertTrue(pilot.lockAt(0.8f, 0.5f))
        assertEquals(2, pilot.state.value.lockedId)
        assertEquals(AppMessage.Lock(2, 0.8f, 0.5f), link.sent.last { it is AppMessage.Lock })

        // AI belum sempat memproses: laporan "belum ada kunci" tidak menghapus pilihan operator.
        ai(tracks(null, person(1, 0.2f), person(2, 0.8f)))
        assertEquals(2, pilot.state.value.lockedId)

        // Titik kosong tidak mengunci apa pun.
        assertFalse(pilot.lockAt(0.5f, 0.05f))
    }

    @Test
    fun `AI yang tidak pernah mengonfirmasi kunci akhirnya diikuti`() = runTest {
        val pilot = newPilot()
        connect()
        ai(tracks(null, person(1, 0.2f)))
        assertTrue(pilot.lockAt(0.2f, 0.5f))

        advanceTimeBy(RemotePilot.PENDING_MS + 100)
        ai(tracks(null, person(1, 0.2f)))
        assertNull(pilot.state.value.lockedId)
    }

    @Test
    fun `perintah AI diteruskan dengan batas dari aplikasi`() = runTest {
        val pilot = following(FollowConfig(maxYawRateDps = 30f, allowForward = false))

        ai(cmd(yaw = 50f, forward = 2f))
        advanceTimeBy(150)
        runCurrent()

        assertEquals(PilotStatus.FOLLOWING, pilot.state.value.status)
        // Putar dipotong ke 30 °/s; maju dinolkan karena operator belum mengizinkan maju.
        assertEquals(StickCommand(forwardMps = 0f, yawRateDps = 30f), toDrone.last())
    }

    @Test
    fun `maju mengikuti batas maju dan mundur maksimal separuhnya`() = runTest {
        following(FollowConfig(maxForwardMps = 1f, allowForward = true))

        ai(cmd(yaw = 0f, forward = 5f))
        advanceTimeBy(150)
        runCurrent()
        assertEquals(1f, toDrone.last().forwardMps)

        ai(cmd(yaw = 0f, forward = -5f))
        advanceTimeBy(150)
        runCurrent()
        assertEquals(-0.5f, toDrone.last().forwardMps)
    }

    @Test
    fun `perintah basi membuat drone hover`() = runTest {
        val pilot = following()
        ai(cmd(yaw = 20f))
        advanceTimeBy(150)
        runCurrent()
        assertEquals(20f, toDrone.last().yawRateDps)

        advanceTimeBy(RemotePilot.COMMAND_TIMEOUT_MS + 200)
        runCurrent()
        assertEquals(PilotStatus.LINK_LOST, pilot.state.value.status)
        assertTrue(toDrone.last().isHover)
    }

    @Test
    fun `seq lama dibuang`() = runTest {
        following()
        ai(AiMessage.Command(100, 20f, 0f, AiTargetState.TRACKING))
        ai(AiMessage.Command(99, -20f, 0f, AiTargetState.TRACKING))
        advanceTimeBy(150)
        runCurrent()
        assertEquals(20f, toDrone.last().yawRateDps)
    }

    @Test
    fun `target hilang atau video AI putus berarti hover`() = runTest {
        val pilot = following()

        ai(cmd(yaw = 20f, target = AiTargetState.LOST))
        advanceTimeBy(150)
        runCurrent()
        assertEquals(PilotStatus.TARGET_LOST, pilot.state.value.status)
        assertTrue(toDrone.last().isHover)

        ai(cmd(yaw = 20f, target = AiTargetState.STALE))
        advanceTimeBy(150)
        runCurrent()
        assertEquals(PilotStatus.VIDEO_STALE, pilot.state.value.status)
        assertTrue(toDrone.last().isHover)
    }

    @Test
    fun `AI terputus mematikan follow, melepas kunci, dan mengirim hover terakhir`() = runTest {
        val pilot = following()
        ai(cmd(yaw = 20f))
        advanceTimeBy(150)
        runCurrent()

        link.connected.value = false
        runCurrent()
        advanceTimeBy(150)
        runCurrent()

        val state = pilot.state.value
        assertFalse(state.followEnabled)
        assertNull(state.lockedId)
        assertEquals(PilotStatus.LINK_LOST, state.status)
        assertTrue(toDrone.last().isHover)
        val sentAfter = toDrone.size
        advanceTimeBy(500)
        runCurrent()
        assertEquals("tidak ada perintah lagi setelah hover terakhir", sentAfter, toDrone.size)
    }

    @Test
    fun `follow tidak bisa dinyalakan tanpa kunci atau tanpa AI`() = runTest {
        val pilot = newPilot()
        assertFalse(pilot.setFollowEnabled(true))
        connect()
        assertFalse(pilot.setFollowEnabled(true))
        assertFalse(pilot.lockAt(0.5f, 0.5f))
    }

    @Test
    fun `AI melepas kunci mematikan follow`() = runTest {
        val pilot = following()
        advanceTimeBy(RemotePilot.PENDING_MS + 100)
        ai(tracks(null, person(2, 0.8f)))
        assertNull(pilot.state.value.lockedId)
        assertFalse(pilot.state.value.followEnabled)
    }
}
