package id.co.alphanusa.perisaipilot.core.drone.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RcSticksTest {
    @Test
    fun fromRaw_scales_to_unit() {
        val s = RcSticks.fromRaw(660, -330, 0, 990, nowMs = 5)!!
        assertEquals(1f, s.leftHorizontal)
        assertEquals(-0.5f, s.leftVertical)
        assertEquals(0f, s.rightHorizontal)
        assertEquals(1f, s.rightVertical) // dijepit
        assertEquals(5L, s.updatedAtMs)
    }

    @Test
    fun fromRaw_null_axis_is_null() = assertNull(RcSticks.fromRaw(1, null, 0, 0, 0))
}

class StickCoverageTest {
    @Test
    fun all_axes_seen_only_while_virtual_stick_on() {
        val c = StickCoverage()
        c.record(RcSticks(0.9f, -0.9f, 0.6f, -0.7f, 0), virtualStickOn = true)
        assertTrue(c.allSeen)
    }

    @Test
    fun ignores_samples_while_virtual_stick_off() {
        val c = StickCoverage()
        c.record(RcSticks(1f, 1f, 1f, 1f, 0), virtualStickOn = false)
        c.record(null, virtualStickOn = true)
        assertTrue(c.seen.isEmpty())
    }

    @Test
    fun small_moves_do_not_count() {
        val c = StickCoverage()
        c.record(RcSticks(0.4f, 0f, 0f, 0f, 0), true)
        assertTrue(c.seen.isEmpty())
    }

    @Test
    fun reset_forgets_axes() {
        val c = StickCoverage()
        c.record(RcSticks(1f, 1f, 1f, 1f, 0), true)
        c.reset()
        assertFalse(c.allSeen)
    }
}

class BodyVelocityTest {
    @Test
    fun forward_when_facing_north() = assertEquals(2.0, bodyForwardMps(2.0, 0.0, 0.0), 1e-6)

    @Test
    fun forward_when_facing_east() = assertEquals(2.0, bodyForwardMps(0.0, 2.0, 90.0), 1e-6)

    @Test
    fun backward_when_facing_south_moving_north() = assertEquals(-1.0, bodyForwardMps(1.0, 0.0, 180.0), 1e-6)

    @Test
    fun right_when_facing_north_moving_east() = assertEquals(2.0, bodyRightMps(0.0, 2.0, 0.0), 1e-6)

    @Test
    fun left_when_facing_east_moving_north() = assertEquals(-1.0, bodyRightMps(1.0, 0.0, 90.0), 1e-6)
}

private fun ahead(vararg forward: Double) = forward.map { BodySpeed(forwardMps = it, rightMps = 0.0) }

class ForwardJudgeTest {
    @Test
    fun positive_is_ok() = assertEquals(ForwardCheck.OK, judgeForward(ahead(0.4, 0.5, 0.45)))

    @Test
    fun negative_is_reversed() = assertEquals(ForwardCheck.REVERSED, judgeForward(ahead(-0.4, -0.5)))

    @Test
    fun small_speeds_are_inconclusive() = assertEquals(ForwardCheck.INCONCLUSIVE, judgeForward(ahead(0.1, -0.05, 0.15)))

    @Test
    fun empty_is_inconclusive() = assertEquals(ForwardCheck.INCONCLUSIVE, judgeForward(emptyList()))

    @Test
    fun sideways_is_wrong_axis() = assertEquals(
        ForwardCheck.WRONG_AXIS,
        judgeForward(listOf(BodySpeed(0.05, 0.45), BodySpeed(0.0, 0.5))),
    )

    @Test
    fun sideways_left_is_wrong_axis() = assertEquals(ForwardCheck.WRONG_AXIS, judgeForward(listOf(BodySpeed(0.02, -0.4))))

    @Test
    fun forward_with_small_drift_is_ok() = assertEquals(ForwardCheck.OK, judgeForward(listOf(BodySpeed(0.45, 0.1))))
}

class ForwardGuardTest {
    @Test
    fun reversed_blocks_forward_in_live() = assertFalse(forwardAllowed(true, live = true, check = ForwardCheck.REVERSED))

    @Test
    fun reversed_ignored_in_simulation() = assertTrue(forwardAllowed(true, live = false, check = ForwardCheck.REVERSED))

    @Test
    fun unchecked_does_not_block() = assertTrue(forwardAllowed(true, live = true, check = null))

    @Test
    fun off_stays_off() = assertFalse(forwardAllowed(false, live = true, check = ForwardCheck.OK))

    @Test
    fun wrong_axis_blocks_forward_in_live() = assertFalse(forwardAllowed(true, live = true, check = ForwardCheck.WRONG_AXIS))
}

class HardwareCheckResultsTest {
    @Test
    fun reset_sticks_keeps_forward_result() = assertEquals(
        HardwareCheckResults(sticksReadable = null, forwardCheck = ForwardCheck.REVERSED),
        HardwareCheckResults(sticksReadable = true, forwardCheck = ForwardCheck.REVERSED).resetSticks(),
    )

    @Test
    fun cancelled_test_keeps_old_result() = assertEquals(
        ForwardCheck.OK,
        HardwareCheckResults(forwardCheck = ForwardCheck.OK).afterForwardTest(null).forwardCheck,
    )

    @Test
    fun inconclusive_test_keeps_old_result() = assertEquals(
        ForwardCheck.REVERSED,
        HardwareCheckResults(forwardCheck = ForwardCheck.REVERSED).afterForwardTest(ForwardCheck.INCONCLUSIVE).forwardCheck,
    )

    @Test
    fun conclusive_test_replaces_old_result() = assertEquals(
        ForwardCheck.OK,
        HardwareCheckResults(forwardCheck = ForwardCheck.REVERSED).afterForwardTest(ForwardCheck.OK).forwardCheck,
    )
}

class ForwardTestOutcomeTest {
    @Test
    fun every_result_has_text() {
        (ForwardCheck.entries + null).forEach { assertTrue(forwardTestOutcome(it).isNotBlank()) }
    }

    @Test
    fun stopped_test_says_so() = assertTrue(forwardTestOutcome(null).contains("dihentikan"))

    @Test
    fun inconclusive_says_old_result_kept() = assertTrue(forwardTestOutcome(ForwardCheck.INCONCLUSIVE).contains("Hasil lama tidak berubah"))

    @Test
    fun wrong_axis_is_named() = assertTrue(forwardTestOutcome(ForwardCheck.WRONG_AXIS).contains("SUMBU TERTUKAR"))
}
