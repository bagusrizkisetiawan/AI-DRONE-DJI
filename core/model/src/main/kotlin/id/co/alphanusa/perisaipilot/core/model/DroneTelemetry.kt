package id.co.alphanusa.perisaipilot.core.model

/** Telemetri penerbangan real-time dari drone (data di balik HUD). */
data class DroneTelemetry(
    val attitude: Attitude,
    val position: GpsPosition,
    val battery: BatteryInfo,
    val signal: SignalInfo,
    val flightStatus: FlightStatus,
    val horizontalSpeedMps: Float,
    val verticalSpeedMps: Float,
    val homeDistanceM: Float,
) {
    companion object {
        val EMPTY = DroneTelemetry(
            attitude = Attitude(0f, 0f, 0f),
            position = GpsPosition(0.0, 0.0, 0f, 0),
            battery = BatteryInfo(0, 0f, 0f, 0),
            signal = SignalInfo(0, 0, 0),
            flightStatus = FlightStatus.DISCONNECTED,
            horizontalSpeedMps = 0f,
            verticalSpeedMps = 0f,
            homeDistanceM = 0f,
        )
    }
}

/** Orientasi dalam derajat. */
data class Attitude(val pitch: Float, val roll: Float, val yaw: Float)

data class GpsPosition(
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Float,
    val satelliteCount: Int,
)

data class BatteryInfo(
    val percent: Int,
    val voltage: Float,
    val temperatureC: Float,
    val remainingFlightTimeSec: Int,
)

/** Kekuatan sinyal 0..100 (lepas dari satuan mentah vendor). */
data class SignalInfo(
    val remoteControllerPercent: Int,
    val videoLinkPercent: Int,
    val gpsQuality: Int,
    /** SNR radio link (dB). */
    val snr: Int = 0,
    /** Link RC ↔ pesawat benar-benar tersambung. */
    val linked: Boolean = false,
    /** Frekuensi downlink saat ini, MHz (0 = tidak diketahui). */
    val downlinkMhz: Int = 0,
)

enum class FlightStatus {
    DISCONNECTED,
    READY,
    TAKING_OFF,
    FLYING,
    HOVERING,
    RETURNING_HOME,
    LANDING,
    LANDED,
}
