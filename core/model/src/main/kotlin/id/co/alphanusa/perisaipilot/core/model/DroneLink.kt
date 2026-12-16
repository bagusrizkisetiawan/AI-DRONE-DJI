package id.co.alphanusa.perisaipilot.core.model

import kotlinx.coroutines.flow.StateFlow

/** Pesawat yang tersambung, dalam istilah aplikasi (bukan tipe SDK vendor). */
data class DroneDevice(
    val model: String,
    val serialNumber: String? = null,
    val firmwareVersion: String? = null,
)

/** Status link: RC lewat USB dulu, lalu link udara ke pesawat. */
sealed interface DroneConnectionState {
    data object Disconnected : DroneConnectionState

    /** HP ⇄ RC (USB) sudah tersambung, pesawat belum. */
    data object RemoteControllerConnected : DroneConnectionState

    data class Connected(val device: DroneDevice) : DroneConnectionState

    data class Error(val reason: String) : DroneConnectionState
}

/** Sumber data drone. */
enum class DroneLinkMode {
    /** Drone DJI sungguhan lewat MSDK v5. */
    LIVE,

    /** Drone virtual untuk pengembangan/demo — tanpa hardware, diberi label jelas di UI. */
    SIMULATION,
}

/** Pemilih mode drone (LIVE ↔ SIMULATION) yang dipakai UI. */
interface DroneModeController {
    val mode: StateFlow<DroneLinkMode>
    fun setMode(mode: DroneLinkMode)
}
