package id.co.alphanusa.perisaipilot.feature.pilot.components

import id.co.alphanusa.perisaipilot.core.aipilot.AiPilotState
import id.co.alphanusa.perisaipilot.core.aipilot.BoundingBox
import id.co.alphanusa.perisaipilot.core.aipilot.LABEL_PERSON
import id.co.alphanusa.perisaipilot.core.aipilot.PilotStatus
import id.co.alphanusa.perisaipilot.core.aipilot.TrackedObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiStatusTextTest {
    private fun person(id: Int, match: Float? = null, pending: Boolean = false) =
        TrackedObject(id, BoundingBox(0.4f, 0.2f, 0.5f, 0.7f), 0.9f, LABEL_PERSON, 0L, 1, match = match, pending = pending)

    @Test
    fun `searching_shows_seconds_left`() {
        val state = AiPilotState(status = PilotStatus.SEARCHING, searchLeftS = 12.4f)
        assertEquals("MENCARI (12 dtk)", state.statusText(nowMs = 0L))
        assertEquals("MENCARI", state.copy(searchLeftS = null).statusText(nowMs = 0L))
    }

    @Test
    fun `candidate_and_lost_labels`() {
        assertEquals("KANDIDAT?", AiPilotState(status = PilotStatus.CANDIDATE).statusText(0L))
        assertEquals("TARGET HILANG", AiPilotState(status = PilotStatus.TARGET_LOST).statusText(0L))
    }

    @Test
    fun `reacquired_shows_for_two_seconds_while_following`() {
        val state = AiPilotState(status = PilotStatus.FOLLOWING, reacquiredAtMs = 10_000L)
        assertEquals("DITEMUKAN LAGI", state.statusText(nowMs = 11_500L))
        assertEquals("MENGIKUTI", state.statusText(nowMs = 12_100L))
    }

    @Test
    fun `box_labels`() {
        assertEquals("#?", boxLabel(person(-9, pending = true), candidateId = null))
        assertEquals("#4 90%", boxLabel(person(4), candidateId = null))
        assertEquals("mirip 72%?", boxLabel(person(5, match = 0.72f), candidateId = 5))
        assertEquals("mirip?", boxLabel(person(5), candidateId = 5))
    }

    @Test
    fun `notice_when_target_found_again`() {
        val before = AiPilotState(status = PilotStatus.SEARCHING, lockedId = 1)
        val after = before.copy(status = PilotStatus.FOLLOWING, reacquiredAtMs = 5_000L, tracks = listOf(person(1, match = 0.87f)))
        assertEquals("Target ditemukan lagi (cocok 87%)", aiNotice(before, after)?.text)
        assertEquals("Target ditemukan lagi", aiNotice(before, after.copy(tracks = listOf(person(1))))?.text)
        assertNull(aiNotice(after, after))
    }

    @Test
    fun `notice_when_search_gives_up`() {
        val before = AiPilotState(status = PilotStatus.SEARCHING, lockedId = 1)
        val notice = aiNotice(before, before.copy(status = PilotStatus.TARGET_LOST))!!
        assertEquals("Target hilang 20 dtk. Follow dimatikan, ketuk target lagi", notice.text)
        assertEquals(true, notice.isError)
        assertNull(aiNotice(AiPilotState(status = PilotStatus.FOLLOWING), AiPilotState(status = PilotStatus.TARGET_LOST)))
    }

    @Test
    fun `notice_for_old_laptop_ai`() {
        assertEquals("AI laptop versi lama (protokol 1). Perbarui program AI di laptop.", protocolNotice(1))
        assertEquals("Aplikasi lebih lama dari AI laptop (protokol 3). Pasang aplikasi terbaru.", protocolNotice(3))
    }
}
