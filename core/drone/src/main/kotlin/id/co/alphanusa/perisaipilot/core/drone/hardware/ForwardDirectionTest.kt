package id.co.alphanusa.perisaipilot.core.drone.hardware

import id.co.alphanusa.perisaipilot.core.aipilot.FlightCommandSink
import id.co.alphanusa.perisaipilot.core.aipilot.StickCommand
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Syarat tes arah maju. Hanya aman di DJI Simulator, dengan Virtual Stick menyala dan follow mati. */
data class ForwardTestPreconditions(
    val vendorSimulatorOn: Boolean,
    val virtualStickOn: Boolean,
    val flying: Boolean,
    val followOn: Boolean,
) {
    /** Alasan menolak tes, atau null kalau tes boleh jalan. */
    fun refusal(): String? = when {
        !vendorSimulatorOn -> "Nyalakan DJI Simulator dulu"
        !virtualStickOn -> "Nyalakan Virtual Stick dulu"
        !flying -> "Lepas landas di simulator dulu"
        followOn -> "Matikan AI follow dulu"
        else -> null
    }
}

/**
 * Kirim maju [speedMps] selama [durationMs], lalu nilai arah gerak dari [forwardSpeed]
 * (kecepatan ke arah hidung drone) pada paruh kedua tes, saat drone sudah melaju.
 * HOVER selalu dikirim di akhir, termasuk saat tes dibatalkan.
 */
suspend fun runForwardDirectionTest(
    sink: FlightCommandSink,
    forwardSpeed: StateFlow<Double?>,
    speedMps: Float = 0.5f,
    durationMs: Long = 2_000,
    periodMs: Long = 100,
): ForwardCheck {
    val command = StickCommand(forwardMps = speedMps)
    val ticks = (durationMs / periodMs).toInt().coerceAtLeast(1)
    val samples = mutableListOf<Double>()
    try {
        repeat(ticks) { tick ->
            sink.send(command)
            delay(periodMs)
            if (tick >= ticks / 2) forwardSpeed.value?.let(samples::add)
        }
    } finally {
        withContext(NonCancellable) { sink.send(StickCommand.HOVER) }
    }
    return judgeForward(samples)
}
