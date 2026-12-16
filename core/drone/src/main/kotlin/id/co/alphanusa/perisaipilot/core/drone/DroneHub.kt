package id.co.alphanusa.perisaipilot.core.drone

import android.content.Context
import id.co.alphanusa.perisaipilot.core.drone.dji.DjiPilotDrone
import id.co.alphanusa.perisaipilot.core.drone.dji.DjiSdk
import id.co.alphanusa.perisaipilot.core.drone.sim.SimulatedPilotDrone
import id.co.alphanusa.perisaipilot.core.model.DroneLinkMode
import id.co.alphanusa.perisaipilot.core.model.DroneModeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pemegang drone aktif (satu per aplikasi). Mengganti mode LIVE ↔ SIMULATION
 * menghentikan drone lama — termasuk server RTSP-nya — sebelum membuat yang baru.
 */
class DroneHub(
    context: Context,
    private val scope: CoroutineScope,
) : DroneModeController {
    private val appContext = context.applicationContext

    private val _mode = MutableStateFlow(DroneLinkMode.SIMULATION)
    override val mode: StateFlow<DroneLinkMode> = _mode.asStateFlow()

    private val _drone = MutableStateFlow<PilotDrone?>(null)
    val drone: StateFlow<PilotDrone?> = _drone.asStateFlow()

    /** Status registrasi DJI MSDK (relevan untuk mode LIVE). */
    val djiStatus: StateFlow<DjiSdk.Status> get() = DjiSdk.status

    /** Mulai inisialisasi + registrasi DJI MSDK tanpa membuat drone (layar koneksi). */
    fun prepareDji() = DjiSdk.init(appContext)

    override fun setMode(mode: DroneLinkMode) {
        if (_mode.value == mode && _drone.value != null) return
        _drone.value?.stop()
        if (mode == DroneLinkMode.LIVE) DjiSdk.init(appContext)
        val next: PilotDrone = when (mode) {
            DroneLinkMode.LIVE -> DjiPilotDrone()
            DroneLinkMode.SIMULATION -> SimulatedPilotDrone()
        }
        next.start(scope)
        _mode.value = mode
        _drone.value = next
    }

    /** Lepas drone aktif (kembali ke layar koneksi). */
    fun release() {
        _drone.value?.stop()
        _drone.value = null
    }
}
