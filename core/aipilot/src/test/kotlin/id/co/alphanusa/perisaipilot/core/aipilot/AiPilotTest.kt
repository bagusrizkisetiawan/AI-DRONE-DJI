package id.co.alphanusa.perisaipilot.core.aipilot

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiPilotTest {
    private val frames = MutableSharedFlow<DetectionFrame>(extraBufferCapacity = 16)
    private val source = object : DetectionSource {
        override val detections = frames
    }
    private val sent = mutableListOf<StickCommand>()

    private fun TestScope.newPilot(config: FollowConfig = FollowConfig()): AiPilot {
        val pilot = AiPilot(
            sink = { sent += it },
            clock = { testScheduler.currentTime },
            config = config,
        )
        pilot.start(source, backgroundScope)
        runCurrent()
        return pilot
    }

    private fun personAt(centerX: Float) = Detection(
        BoundingBox(centerX - 0.05f, 0.3f, centerX + 0.05f, 0.75f),
        confidence = 0.9f,
    )

    private fun TestScope.emit(vararg detections: Detection) {
        frames.tryEmit(DetectionFrame(testScheduler.currentTime, detections.toList()))
        runCurrent()
    }

    @Test
    fun `tap mengunci orang di bawah jari`() = runTest {
        val pilot = newPilot()
        emit(personAt(0.2f), personAt(0.8f))

        assertTrue(pilot.lockAt(0.8f, 0.5f))
        val locked = pilot.state.value.lockedTarget!!
        assertEquals(0.8f, locked.box.centerX, 0.001f)
        assertFalse(pilot.lockAt(0.5f, 0.05f).also { /* titik kosong tidak mengubah kunci */ })
        assertEquals(locked.id, pilot.state.value.lockedId)
    }

    @Test
    fun `tap yang sedikit meleset tetap mengunci orang terdekat`() = runTest {
        val pilot = newPilot()
        emit(personAt(0.2f), personAt(0.8f))

        // Tepi kanan orang kedua di x=0.85; tap 0.04 di sebelah kanannya.
        assertTrue(pilot.lockAt(0.89f, 0.5f))
        assertEquals(0.8f, pilot.state.value.lockedTarget!!.box.centerX, 0.001f)
    }

    @Test
    fun `follow tanpa target terkunci ditolak`() = runTest {
        val pilot = newPilot()
        assertFalse(pilot.setFollowEnabled(true))
    }

    @Test
    fun `follow memutar ke arah target`() = runTest {
        val pilot = newPilot()
        emit(personAt(0.85f))
        pilot.lockAt(0.85f, 0.5f)
        pilot.setFollowEnabled(true)

        repeat(3) {
            emit(personAt(0.85f))
            advanceTimeBy(100)
            runCurrent()
        }
        assertEquals(PilotStatus.FOLLOWING, pilot.state.value.status)
        assertTrue(sent.last().yawRateDps > 0f)
    }

    @Test
    fun `target hilang melewati batas waktu membuat drone hover`() = runTest {
        val config = FollowConfig(lostTargetTimeoutMs = 500, staleVideoTimeoutMs = 5_000)
        val pilot = newPilot(config)
        emit(personAt(0.85f))
        pilot.lockAt(0.85f, 0.5f)
        pilot.setFollowEnabled(true)

        // Frame tetap datang, tetapi orangnya keluar dari layar.
        repeat(8) {
            emit()
            advanceTimeBy(100)
            runCurrent()
        }
        assertEquals(PilotStatus.TARGET_LOST, pilot.state.value.status)
        assertTrue(sent.last().isHover)
    }

    @Test
    fun `aliran deteksi berhenti membuat drone hover`() = runTest {
        val config = FollowConfig(staleVideoTimeoutMs = 300)
        val pilot = newPilot(config)
        emit(personAt(0.85f))
        pilot.lockAt(0.85f, 0.5f)
        pilot.setFollowEnabled(true)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(PilotStatus.VIDEO_STALE, pilot.state.value.status)
        assertTrue(sent.last().isHover)
    }

    @Test
    fun `mematikan follow mengirim satu hover terakhir lalu diam`() = runTest {
        val pilot = newPilot()
        emit(personAt(0.85f))
        pilot.lockAt(0.85f, 0.5f)
        pilot.setFollowEnabled(true)
        emit(personAt(0.85f))
        advanceTimeBy(150)
        runCurrent()

        pilot.setFollowEnabled(false)
        advanceTimeBy(150)
        runCurrent()
        val countAfterStop = sent.size
        assertTrue(sent.last().isHover)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(countAfterStop, sent.size)
    }
}
