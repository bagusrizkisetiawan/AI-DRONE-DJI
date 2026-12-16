package id.co.alphanusa.perisaipilot.core.aipilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowControllerTest {
    private val controller = FollowController()
    private val config = FollowConfig(allowForward = true)

    private fun box(centerX: Float, height: Float, centerY: Float = 0.5f) = BoundingBox(
        left = centerX - 0.05f,
        top = centerY - height / 2,
        right = centerX + 0.05f,
        bottom = centerY + height / 2,
    )

    @Test
    fun `target di tengah dan jarak pas menghasilkan hover`() {
        val command = controller.compute(box(0.5f, config.desiredTargetHeight), config)
        assertTrue(command.isHover)
    }

    @Test
    fun `target di kanan memutar ke kanan, di kiri memutar ke kiri`() {
        assertTrue(controller.compute(box(0.8f, 0.45f), config).yawRateDps > 0f)
        assertTrue(controller.compute(box(0.2f, 0.45f), config).yawRateDps < 0f)
    }

    @Test
    fun `target kecil maju, target besar mundur dengan batas separuh`() {
        val forward = controller.compute(box(0.5f, 0.15f), config).forwardMps
        assertTrue(forward > 0f && forward <= config.maxForwardMps)

        val backward = controller.compute(box(0.5f, 0.95f), config).forwardMps
        assertTrue(backward < 0f)
        assertTrue(backward >= -config.maxForwardMps * FollowController.BACKWARD_RATIO)
    }

    @Test
    fun `mode putar saja tidak pernah maju`() {
        val yawOnly = config.copy(allowForward = false)
        assertEquals(0f, controller.compute(box(0.5f, 0.1f), yawOnly).forwardMps)
    }

    @Test
    fun `laju putar dipotong ke batas`() {
        val tight = config.copy(maxYawRateDps = 10f, yawGainDps = 100f)
        assertEquals(10f, controller.compute(box(0.99f, 0.45f), tight).yawRateDps)
    }

    @Test
    fun `maju diredam saat target jauh dari tengah`() {
        val centered = controller.compute(box(0.5f, 0.15f), config).forwardMps
        val offCenter = controller.compute(box(0.9f, 0.15f), config).forwardMps
        assertTrue(offCenter < centered)
    }
}
