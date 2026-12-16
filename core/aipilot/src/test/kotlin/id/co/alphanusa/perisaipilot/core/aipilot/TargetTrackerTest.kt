package id.co.alphanusa.perisaipilot.core.aipilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetTrackerTest {
    private fun person(left: Float, top: Float = 0.3f, size: Float = 0.2f) =
        Detection(BoundingBox(left, top, left + size, top + size * 2), confidence = 0.9f)

    @Test
    fun `orang yang bergeser sedikit tetap ber-ID sama`() {
        val tracker = TargetTracker()
        val first = tracker.update(DetectionFrame(0, listOf(person(0.40f)))).single()
        val second = tracker.update(DetectionFrame(100, listOf(person(0.43f)))).single()
        assertEquals(first.id, second.id)
    }

    @Test
    fun `dua orang mendapat ID berbeda dan tidak tertukar`() {
        val tracker = TargetTracker()
        val a0 = tracker.update(DetectionFrame(0, listOf(person(0.1f), person(0.7f))))
        val leftId = a0.minByOrNull { it.box.left }!!.id
        val rightId = a0.maxByOrNull { it.box.left }!!.id
        assertNotEquals(leftId, rightId)

        // Urutan deteksi dibalik — ID harus tetap mengikuti posisi.
        val a1 = tracker.update(DetectionFrame(100, listOf(person(0.72f), person(0.12f))))
        assertEquals(leftId, a1.minByOrNull { it.box.left }!!.id)
        assertEquals(rightId, a1.maxByOrNull { it.box.left }!!.id)
    }

    @Test
    fun `objek yang hilang terlalu lama dibuang dan kembali dengan ID baru`() {
        val tracker = TargetTracker(maxMissingMs = 500)
        val id = tracker.update(DetectionFrame(0, listOf(person(0.4f)))).single().id
        assertTrue(tracker.update(DetectionFrame(300, emptyList())).isEmpty())
        tracker.update(DetectionFrame(1_000, emptyList()))
        val back = tracker.update(DetectionFrame(1_100, listOf(person(0.4f)))).single()
        assertNotEquals(id, back.id)
    }

    @Test
    fun `objek yang hilang sebentar kembali dengan ID yang sama`() {
        val tracker = TargetTracker(maxMissingMs = 2_000)
        val id = tracker.update(DetectionFrame(0, listOf(person(0.4f)))).single().id
        tracker.update(DetectionFrame(300, emptyList()))
        val back = tracker.update(DetectionFrame(600, listOf(person(0.42f)))).single()
        assertEquals(id, back.id)
    }
}
