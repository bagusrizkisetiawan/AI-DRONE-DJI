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
        val rejected = mutableListOf<Pair<Int, String>>()

        override fun send(message: AppMessage) {
            if (connected.value) sent += message
        }

        override fun reject(code: Int, reason: String) {
            rejected += code to reason
            connected.value = false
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

    private fun cmd(yaw: Float, forward: Float = 0f, target: AiTargetState = AiTargetState.TRACKING, searchLeft: Float? = null) =
        AiMessage.Command(++seq, yaw, forward, target, searchLeft)

    private fun TestScope.cycle() {
        advanceTimeBy(150)
        runCurrent()
    }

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

    @Test
    fun `search_sends_yaw_only_when_following`() = runTest {
        val pilot = following(FollowConfig(maxYawRateDps = 30f, allowForward = true))
        ai(cmd(yaw = 40f, forward = 1f, target = AiTargetState.SEARCH, searchLeft = 18f))
        cycle()
        assertEquals(PilotStatus.SEARCHING, pilot.state.value.status)
        assertEquals(StickCommand(yawRateDps = 30f), toDrone.last())
        assertEquals(0f, toDrone.last().forwardMps)
        assertEquals(18f, pilot.state.value.searchLeftS!!, 0.001f)
    }

    @Test
    fun `search_hovers_when_follow_off`() = runTest {
        val pilot = following()
        assertTrue(pilot.setFollowEnabled(false))
        ai(cmd(yaw = 20f, target = AiTargetState.SEARCH))
        cycle()
        assertEquals(PilotStatus.SEARCHING, pilot.state.value.status)
        assertTrue(pilot.state.value.command.isHover)
    }

    @Test
    fun `candidate_hovers`() = runTest {
        val pilot = following()
        ai(cmd(yaw = 20f, target = AiTargetState.CANDIDATE))
        cycle()
        assertEquals(PilotStatus.CANDIDATE, pilot.state.value.status)
        assertTrue(toDrone.last().isHover)
    }

    @Test
    fun `lost_turns_follow_off`() = runTest {
        val pilot = following()
        ai(cmd(yaw = 0f, target = AiTargetState.LOST))
        cycle()
        assertEquals(PilotStatus.TARGET_LOST, pilot.state.value.status)
        assertFalse(pilot.state.value.followEnabled)
        assertTrue(toDrone.last().isHover)
        assertEquals(2, pilot.state.value.lockedId)
    }

    @Test
    fun `old_protocol_is_rejected`() = runTest {
        val pilot = newPilot()
        connect()
        ai(AiMessage.Hello("AI lama", protocol = 1))
        assertEquals(RemoteControlServer.CLOSE_PROTOCOL, link.rejected.single().first)
        assertTrue(link.rejected.single().second.contains("aplikasi 2, AI 1"))
        assertEquals(1, pilot.stats.value.protocolMismatch)

        connect()
        ai(AiMessage.Hello("AI baru", protocol = 2))
        assertNull(pilot.stats.value.protocolMismatch)
        assertEquals(1, link.rejected.size)
    }

    @Test
    fun `reacquired_sets_timestamp_once`() = runTest {
        val pilot = following()
        val target = RemoteTargetInfo("baju merah, celana hitam", reacquired = true)
        advanceTimeBy(1_000)
        ai(AiMessage.Tracks(++seq, listOf(person(2, 0.5f)), 2, 15f, candidateId = null, target = target))
        val first = pilot.state.value.reacquiredAtMs
        assertEquals(testScheduler.currentTime, first)
        assertEquals("baju merah, celana hitam", pilot.state.value.targetDescription)
        advanceTimeBy(500)
        ai(AiMessage.Tracks(++seq, listOf(person(2, 0.5f)), 2, 15f, candidateId = null, target = target))
        assertEquals(first, pilot.state.value.reacquiredAtMs)
    }

    @Test
    fun `candidate_and_match_reach_the_screen`() = runTest {
        val pilot = following()
        val candidate = RemoteBox(-7, BoundingBox(0.1f, 0.3f, 0.2f, 0.75f), 0.9f, match = 0.72f, pending = true)
        ai(AiMessage.Tracks(++seq, listOf(candidate), 2, 15f, candidateId = -7, target = RemoteTargetInfo(null, false)))
        val state = pilot.state.value
        assertEquals(-7, state.candidateId)
        assertEquals(0.72f, state.tracks.single().match!!, 0.001f)
        assertTrue(state.tracks.single().pending)
    }

    @Test
    fun `tapping_pending_box_takes_the_number_the_ai_gives`() = runTest {
        val pilot = newPilot()
        connect()
        val pending = RemoteBox(-9, BoundingBox(0.4f, 0.3f, 0.5f, 0.75f), 0.9f, pending = true)
        ai(tracks(null, pending))
        assertTrue(pilot.lockAt(0.45f, 0.5f))
        assertEquals(AppMessage.Lock(-9, 0.45f, 0.5f), link.sent.last { it is AppMessage.Lock })
        ai(tracks(4, person(4, 0.45f)))
        assertEquals(4, pilot.state.value.lockedId)
        assertEquals(4, pilot.state.value.lockedTarget?.id)
    }

    @Test
    fun `tapping_candidate_keeps_the_target_number`() = runTest {
        val pilot = following()
        val candidate = RemoteBox(5, BoundingBox(0.1f, 0.3f, 0.2f, 0.75f), 0.9f, match = 0.72f)
        ai(AiMessage.Tracks(++seq, listOf(candidate), 2, 15f, candidateId = 5))
        assertTrue(pilot.lockAt(0.15f, 0.5f))
        assertEquals(2, pilot.state.value.lockedId)
        assertEquals(AppMessage.Lock(5, 0.15f, 0.5f), link.sent.last { it is AppMessage.Lock })
    }
}
