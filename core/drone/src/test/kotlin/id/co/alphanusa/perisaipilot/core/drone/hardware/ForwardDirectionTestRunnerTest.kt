package id.co.alphanusa.perisaipilot.core.drone.hardware

import id.co.alphanusa.perisaipilot.core.aipilot.FlightCommandSink
import id.co.alphanusa.perisaipilot.core.aipilot.StickCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class RecordingSink : FlightCommandSink {
    val sent = mutableListOf<StickCommand>()
    override suspend fun send(command: StickCommand) {
        sent += command
    }
}

class ForwardDirectionTestRunnerTest {
    @Test
    fun sends_forward_then_hover_and_returns_ok() = runTest {
        val sink = RecordingSink()
        val result = runForwardDirectionTest(sink, MutableStateFlow<BodySpeed?>(BodySpeed(0.45, 0.0)))
        assertEquals(ForwardCheck.OK, result)
        assertEquals(StickCommand.HOVER, sink.sent.last())
        val forward = sink.sent.dropLast(1)
        assertEquals(20, forward.size)
        assertTrue(forward.all { it.forwardMps == 0.5f })
    }

    @Test
    fun returns_reversed_when_speed_negative() = runTest {
        assertEquals(ForwardCheck.REVERSED, runForwardDirectionTest(RecordingSink(), MutableStateFlow<BodySpeed?>(BodySpeed(-0.45, 0.0))))
    }

    @Test
    fun aborts_and_hovers_when_cancelled() = runTest {
        val sink = RecordingSink()
        val job = launch { runForwardDirectionTest(sink, MutableStateFlow<BodySpeed?>(BodySpeed(0.45, 0.0))) }
        advanceTimeBy(500)
        job.cancel()
        job.join()
        assertEquals(StickCommand.HOVER, sink.sent.last())
        assertTrue(sink.sent.size < 20)
    }

    @Test
    fun returns_wrong_axis_when_moving_sideways() = runTest {
        val sideways = MutableStateFlow<BodySpeed?>(BodySpeed(0.0, 0.45))
        assertEquals(ForwardCheck.WRONG_AXIS, runForwardDirectionTest(RecordingSink(), sideways))
    }

    @Test
    fun refused_up_front_sends_no_forward_command() = runTest {
        val sink = RecordingSink()
        val result = runForwardDirectionTest(
            sink,
            MutableStateFlow<BodySpeed?>(BodySpeed(0.45, 0.0)),
            refusal = { "Nyalakan DJI Simulator dulu" },
        )
        assertNull(result)
        assertTrue(sink.sent.none { it.forwardMps != 0f })
    }

    @Test
    fun stops_and_hovers_when_precondition_lost_midway() = runTest {
        val sink = RecordingSink()
        val result = runForwardDirectionTest(
            sink,
            MutableStateFlow<BodySpeed?>(BodySpeed(0.45, 0.0)),
            refusal = { if (sink.sent.size >= 5) "Nyalakan DJI Simulator dulu" else null },
        )
        assertNull(result)
        assertEquals(5, sink.sent.count { it.forwardMps == 0.5f })
        assertEquals(StickCommand.HOVER, sink.sent.last())
    }
}

class ForwardTestPreconditionsTest {
    private val ready = ForwardTestPreconditions(vendorSimulatorOn = true, virtualStickOn = true, flying = true, followOn = false)

    @Test
    fun all_met_is_allowed() = assertNull(ready.refusal())

    @Test
    fun simulator_first() = assertEquals(
        "Nyalakan DJI Simulator dulu",
        ForwardTestPreconditions(vendorSimulatorOn = false, virtualStickOn = false, flying = false, followOn = true).refusal(),
    )

    @Test
    fun virtual_stick_second() = assertEquals("Nyalakan Virtual Stick dulu", ready.copy(virtualStickOn = false, flying = false).refusal())

    @Test
    fun flying_third() = assertEquals("Lepas landas di simulator dulu", ready.copy(flying = false, followOn = true).refusal())

    @Test
    fun follow_last() = assertEquals("Matikan AI follow dulu", ready.copy(followOn = true).refusal())
}
