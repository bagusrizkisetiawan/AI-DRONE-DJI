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
}

class ForwardJudgeTest {
    @Test
    fun positive_is_ok() = assertEquals(ForwardCheck.OK, judgeForward(listOf(0.4, 0.5, 0.45)))

    @Test
    fun negative_is_reversed() = assertEquals(ForwardCheck.REVERSED, judgeForward(listOf(-0.4, -0.5)))

    @Test
    fun small_speeds_are_inconclusive() = assertEquals(ForwardCheck.INCONCLUSIVE, judgeForward(listOf(0.1, -0.05, 0.15)))

    @Test
    fun empty_is_inconclusive() = assertEquals(ForwardCheck.INCONCLUSIVE, judgeForward(emptyList()))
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
}
