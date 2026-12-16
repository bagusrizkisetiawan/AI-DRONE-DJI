package id.co.alphanusa.perisaipilot.feature.pilot.connect

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import id.co.alphanusa.perisaipilot.core.drone.DroneHub
import id.co.alphanusa.perisaipilot.core.drone.dji.DjiSdk
import id.co.alphanusa.perisaipilot.core.model.DroneLinkMode
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class ConnectViewModel @Inject constructor(
    private val hub: DroneHub,
) : ViewModel() {
    val djiStatus: StateFlow<DjiSdk.Status> = hub.djiStatus
    val djiProductConnected: StateFlow<Boolean> = DjiSdk.productConnected

    /** Mulai registrasi DJI lebih awal supaya sudah selesai saat operator masuk mode LIVE. */
    fun prepareDji() = hub.prepareDji()

    fun select(mode: DroneLinkMode) = hub.setMode(mode)

    fun retryDji() = DjiSdk.retryRegistration()
}
