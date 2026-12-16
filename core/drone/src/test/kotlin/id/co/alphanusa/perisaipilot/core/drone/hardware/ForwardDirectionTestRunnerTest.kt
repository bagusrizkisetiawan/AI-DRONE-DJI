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
        val result = runForwardDirectionTest(sink, MutableStateFlow(0.45))
        assertEquals(ForwardCheck.OK, result)
        assertEquals(StickCommand.HOVER, sink.sent.last())
        val forward = sink.sent.dropLast(1)
        assertEquals(20, forward.size)
        assertTrue(forward.all { it.forwardMps == 0.5f })
    }

    @Test
    fun returns_reversed_when_speed_negative() = runTest {
        assertEquals(ForwardCheck.REVERSED, runForwardDirectionTest(RecordingSink(), MutableStateFlow(-0.45)))
    }

    @Test
    fun aborts_and_hovers_when_cancelled() = runTest {
        val sink = RecordingSink()
        val job = launch { runForwardDirectionTest(sink, MutableStateFlow(0.45)) }
        advanceTimeBy(500)
        job.cancel()
        job.join()
        assertEquals(StickCommand.HOVER, sink.sent.last())
        assertTrue(sink.sent.size < 20)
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
