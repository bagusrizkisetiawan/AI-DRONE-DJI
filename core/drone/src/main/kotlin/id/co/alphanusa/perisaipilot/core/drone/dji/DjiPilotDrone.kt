package id.co.alphanusa.perisaipilot.core.drone.dji

import android.os.SystemClock
import android.util.Log
import android.view.Surface
import dji.sdk.keyvalue.key.BatteryKey
import dji.sdk.keyvalue.key.DJIKey
import dji.sdk.keyvalue.key.FlightControllerKey
import dji.sdk.keyvalue.key.ProductKey
import dji.sdk.keyvalue.key.RemoteControllerKey
import dji.sdk.keyvalue.value.common.ComponentIndexType
import dji.sdk.keyvalue.value.common.LocationCoordinate2D
import dji.sdk.keyvalue.value.flightcontroller.FlightControlAuthorityChangeReason
import dji.sdk.keyvalue.value.flightcontroller.FlightCoordinateSystem
import dji.sdk.keyvalue.value.flightcontroller.RollPitchControlMode
import dji.sdk.keyvalue.value.flightcontroller.VerticalControlMode
import dji.sdk.keyvalue.value.flightcontroller.VirtualStickFlightControlParam
import dji.sdk.keyvalue.value.flightcontroller.YawControlMode
import dji.v5.common.callback.CommonCallbacks
import dji.v5.common.error.IDJIError
import dji.v5.et.action
import dji.v5.et.create
import dji.v5.et.listen
import dji.v5.manager.KeyManager
import dji.v5.manager.aircraft.simulator.InitializationSettings
import dji.v5.manager.aircraft.simulator.SimulatorManager
import dji.v5.manager.aircraft.virtualstick.VirtualStickManager
import dji.v5.manager.aircraft.virtualstick.VirtualStickState
import dji.v5.manager.aircraft.virtualstick.VirtualStickStateListener
import dji.v5.manager.datacenter.MediaDataCenter
import dji.v5.manager.interfaces.ICameraStreamManager
import id.co.alphanusa.perisaipilot.core.aipilot.DetectionSource
import id.co.alphanusa.perisaipilot.core.aipilot.StickCommand
import id.co.alphanusa.perisaipilot.core.aipilot.StickLimits
import id.co.alphanusa.perisaipilot.core.drone.DroneActionException
import id.co.alphanusa.perisaipilot.core.drone.HardwareProbe
import id.co.alphanusa.perisaipilot.core.drone.PilotDrone
import id.co.alphanusa.perisaipilot.core.drone.VendorSimulatorControl
import id.co.alphanusa.perisaipilot.core.drone.VideoFrame
import id.co.alphanusa.perisaipilot.core.drone.VirtualStickStatus
import id.co.alphanusa.perisaipilot.core.drone.hardware.BodySpeed
import id.co.alphanusa.perisaipilot.core.drone.hardware.RcSticks
import id.co.alphanusa.perisaipilot.core.drone.hardware.bodyForwardMps
import id.co.alphanusa.perisaipilot.core.drone.hardware.bodyRightMps
import id.co.alphanusa.perisaipilot.core.model.DroneConnectionState
import id.co.alphanusa.perisaipilot.core.model.DroneDevice
import id.co.alphanusa.perisaipilot.core.model.DroneLinkMode
import id.co.alphanusa.perisaipilot.core.model.DroneTelemetry
import id.co.alphanusa.perisaipilot.core.model.FlightStatus
import id.co.alphanusa.perisaipilot.core.rtsp.RtspStreamServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.sqrt

/**
 * Drone DJI sungguhan lewat MSDK v5.
 *
 * - Telemetri: KeyManager. Nilai yang sudah ada dibaca dulu lewat getValue
 *   (listener DJI hanya mengirim PERUBAHAN — pola yang sama dengan PERISAI FLY),
 *   lalu didengarkan; listener dilepas di [stop].
 * - Video: ICameraStreamManager — surface untuk preview, NV21 untuk detektor.
 * - Kendali: Virtual Stick mode lanjut (kecepatan, kerangka BADAN, yaw rate).
 * - RTSP: server RTSP bawaan MSDK ([DjiRtspStreamServer]).
 *
 * PERHATIAN pemetaan sumbu (lihat [toParam]): pada mode VELOCITY + BODY, DJI
 * memakai `roll` untuk kecepatan maju (sumbu X) dan `pitch` untuk ke kanan
 * (sumbu Y). Dokumentasi DJI tidak konsisten soal ini — verifikasi di DJI
 * Simulator sebelum menyalakan "izinkan maju" di lapangan.
 */
internal class DjiPilotDrone : PilotDrone, VendorSimulatorControl, HardwareProbe {
    override val mode: DroneLinkMode = DroneLinkMode.LIVE

    private val _connection = MutableStateFlow<DroneConnectionState>(DroneConnectionState.Disconnected)
    override val connection: StateFlow<DroneConnectionState> = _connection.asStateFlow()

    private val _telemetry = MutableStateFlow(DroneTelemetry.EMPTY)
    override val telemetry: StateFlow<DroneTelemetry> = _telemetry.asStateFlow()

    private val _virtualStick = MutableStateFlow(VirtualStickStatus())
    override val virtualStick: StateFlow<VirtualStickStatus> = _virtualStick.asStateFlow()

    private val _frames = MutableSharedFlow<VideoFrame>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val frames: SharedFlow<VideoFrame> = _frames

    override val groundTruth: DetectionSource? = null

    override val streamServer: RtspStreamServer = DjiRtspStreamServer()

    private val _vendorSimulator = MutableStateFlow(false)
    override val vendorSimulatorEnabled: StateFlow<Boolean> = _vendorSimulator.asStateFlow()

    private val _rcSticks = MutableStateFlow<RcSticks?>(null)
    override val rcSticks: StateFlow<RcSticks?> = _rcSticks.asStateFlow()

    private val _bodySpeed = MutableStateFlow<BodySpeed?>(null)
    override val bodySpeed: StateFlow<BodySpeed?> = _bodySpeed.asStateFlow()

    /** Nilai mentah stik: kiri ↔, kiri ↕, kanan ↔, kanan ↕ (−660..660). */
    private val rawSticks = arrayOfNulls<Int>(STICK_KEYS.size)

    @Volatile private var velocityNorth: Double? = null

    @Volatile private var velocityEast: Double? = null

    @Volatile private var yawDeg: Double? = null

    private val listenerHolder = Any()
    private var job: Job? = null

    @Volatile private var aircraftConnected = false

    @Volatile private var rcConnected = false

    @Volatile private var productName: String? = null

    @Volatile private var isFlying = false

    @Volatile private var lastCommandAtMs = 0L

    @Volatile private var lastFrameEmitMs = 0L

    @Volatile private var frameListenerAdded = false

    private val frameListener = ICameraStreamManager.CameraFrameListener { data, offset, length, width, height, _ ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastFrameEmitMs < FRAME_INTERVAL_MS) return@CameraFrameListener
        lastFrameEmitMs = now
        _frames.tryEmit(VideoFrame.Nv21(data.copyOfRange(offset, offset + length), width, height, System.currentTimeMillis()))
    }

    private val virtualStickListener = object : VirtualStickStateListener {
        override fun onVirtualStickStateUpdate(state: VirtualStickState) {
            _virtualStick.value = _virtualStick.value.copy(
                enabled = state.isVirtualStickEnable,
                authority = state.currentFlightControlAuthorityOwner?.name ?: "UNKNOWN",
            )
        }

        override fun onChangeReasonUpdate(reason: FlightControlAuthorityChangeReason) {
            _virtualStick.value = _virtualStick.value.copy(lastChangeReason = reason.name)
        }
    }

    override fun start(scope: CoroutineScope) {
        stop()
        job = scope.launch {
            // Key DJI hanya bisa didengar setelah registrasi berhasil.
            DjiSdk.status.first { it is DjiSdk.Status.Registered }
            withContext(Dispatchers.Main) { bindSdk() }
            // Pesawat (dis)connect menurut SDKManagerCallback → baca ulang status
            // koneksi, jaga-jaga bila listener key terlambat atau tidak terpanggil.
            launch {
                DjiSdk.productConnected.drop(1).collect { withContext(Dispatchers.Main) { refreshConnection() } }
            }
            launch { manageFrameListener() }
            launch { commandWatchdog() }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
        if (!DjiSdk.isRegistered) return
        runCatching {
            KeyManager.getInstance().cancelListen(listenerHolder)
            rawSticks.fill(null)
            _rcSticks.value = null
            _bodySpeed.value = null
            VirtualStickManager.getInstance().removeVirtualStickStateListener(virtualStickListener)
            if (_virtualStick.value.enabled) {
                VirtualStickManager.getInstance().disableVirtualStick(noopCallback)
            }
            removeFrameListener()
            streamServer.stop()
        }.onFailure { Log.w(TAG, "Gagal melepas listener DJI", it) }
    }

    private fun bindSdk() {
        FlightControllerKey.KeyConnection.create().observe { connected ->
            aircraftConnected = connected == true
            publishConnection()
        }
        RemoteControllerKey.KeyConnection.create().observe { connected ->
            rcConnected = connected == true
            publishConnection()
            publishSticks()
        }
        STICK_KEYS.forEachIndexed { index, key ->
            key.create().observe { value ->
                rawSticks[index] = value
                publishSticks()
            }
        }
        ProductKey.KeyProductType.create().observe { type ->
            type?.name?.takeUnless { it in UNKNOWN_PRODUCTS }?.let { productName = it }
            publishConnection()
        }
        FlightControllerKey.KeyIsFlying.create().observe { flying ->
            isFlying = flying == true
            publishFlightStatus()
        }
        FlightControllerKey.KeyAltitude.create().observe { altitude ->
            updateTelemetry { it.copy(position = it.position.copy(altitudeM = (altitude ?: 0.0).toFloat())) }
        }
        FlightControllerKey.KeyAircraftLocation3D.create().observe { location ->
            if (location == null) return@observe
            updateTelemetry {
                it.copy(position = it.position.copy(latitude = location.latitude ?: 0.0, longitude = location.longitude ?: 0.0))
            }
        }
        FlightControllerKey.KeyGPSSatelliteCount.create().observe { count ->
            updateTelemetry { it.copy(position = it.position.copy(satelliteCount = count ?: 0)) }
        }
        FlightControllerKey.KeyAircraftVelocity.create().observe { velocity ->
            if (velocity == null) return@observe
            val x = velocity.x ?: 0.0
            val y = velocity.y ?: 0.0
            velocityNorth = x
            velocityEast = y
            publishBodySpeed()
            // NED: z positif = turun.
            updateTelemetry {
                it.copy(horizontalSpeedMps = sqrt(x * x + y * y).toFloat(), verticalSpeedMps = (-(velocity.z ?: 0.0)).toFloat())
            }
        }
        FlightControllerKey.KeyAircraftAttitude.create().observe { attitude ->
            if (attitude == null) return@observe
            yawDeg = attitude.yaw
            publishBodySpeed()
            updateTelemetry {
                it.copy(
                    attitude = it.attitude.copy(
                        pitch = (attitude.pitch ?: 0.0).toFloat(),
                        roll = (attitude.roll ?: 0.0).toFloat(),
                        yaw = (attitude.yaw ?: 0.0).toFloat(),
                    ),
                )
            }
        }
        BatteryKey.KeyChargeRemainingInPercent.create().observe { percent ->
            updateTelemetry { it.copy(battery = it.battery.copy(percent = percent ?: 0)) }
        }

        VirtualStickManager.getInstance().setVirtualStickStateListener(virtualStickListener)
        refreshVendorSimulatorEnabled()
    }

    private fun publishSticks() {
        _rcSticks.value = if (!rcConnected) {
            null
        } else {
            RcSticks.fromRaw(rawSticks[0], rawSticks[1], rawSticks[2], rawSticks[3], SystemClock.elapsedRealtime())
        }
    }

    private fun publishBodySpeed() {
        val north = velocityNorth
        val east = velocityEast
        val yaw = yawDeg
        _bodySpeed.value = if (north == null || east == null || yaw == null) {
            null
        } else {
            BodySpeed(forwardMps = bodyForwardMps(north, east, yaw), rightMps = bodyRightMps(north, east, yaw))
        }
    }

    /** Baca nilai sekarang (bila ada), lalu dengarkan perubahannya. */
    private fun <T> DJIKey<T>.observe(onValue: (T?) -> Unit) {
        runCatching { KeyManager.getInstance().getValue(this) }
            .onSuccess(onValue)
            .onFailure { Log.w(TAG, "Nilai awal key tidak terbaca", it) }
        listen(listenerHolder) { onValue(it) }
    }

    private fun refreshConnection() {
        runCatching {
            val keys = KeyManager.getInstance()
            aircraftConnected = keys.getValue(FlightControllerKey.KeyConnection.create()) == true
            rcConnected = keys.getValue(RemoteControllerKey.KeyConnection.create()) == true
            isFlying = keys.getValue(FlightControllerKey.KeyIsFlying.create()) == true
            keys.getValue(ProductKey.KeyProductType.create())?.name?.takeUnless { it in UNKNOWN_PRODUCTS }?.let { productName = it }
        }.onFailure { Log.w(TAG, "Status koneksi tidak terbaca", it) }
        refreshVendorSimulatorEnabled()
        publishConnection()
    }

    override fun refreshVendorSimulatorEnabled(): Boolean =
        runCatching { SimulatorManager.getInstance().isSimulatorEnabled }.getOrDefault(false)
            .also { _vendorSimulator.value = it }

    private fun publishConnection() {
        _connection.value = when {
            aircraftConnected -> DroneConnectionState.Connected(DroneDevice(model = productName ?: "DJI"))
            rcConnected -> DroneConnectionState.RemoteControllerConnected
            else -> DroneConnectionState.Disconnected
        }
        publishFlightStatus()
    }

    /** Satu sumber status terbang: dihitung ulang saat koneksi ATAU IsFlying berubah. */
    private fun publishFlightStatus() {
        val status = when {
            !aircraftConnected -> FlightStatus.DISCONNECTED
            isFlying -> FlightStatus.FLYING
            else -> FlightStatus.LANDED
        }
        updateTelemetry { it.copy(flightStatus = status) }
    }

    private inline fun updateTelemetry(transform: (DroneTelemetry) -> DroneTelemetry) {
        val current = _telemetry.value
        _telemetry.value = transform(current)
    }

    /** NV21 hanya di-decode selama ada kolektor (detektor aktif). */
    private suspend fun manageFrameListener() {
        _frames.subscriptionCount.map { it > 0 }.distinctUntilChanged().collect { active ->
            if (active) addFrameListener() else removeFrameListener()
        }
    }

    private fun addFrameListener() {
        if (frameListenerAdded) return
        MediaDataCenter.getInstance().cameraStreamManager
            .addFrameListener(CAMERA, ICameraStreamManager.FrameFormat.NV21, frameListener)
        frameListenerAdded = true
    }

    private fun removeFrameListener() {
        if (!frameListenerAdded) return
        MediaDataCenter.getInstance().cameraStreamManager.removeFrameListener(frameListener)
        frameListenerAdded = false
    }

    /** Aliran perintah AI berhenti (app macet, AI crash) → kirim hover terus-menerus. */
    private suspend fun CoroutineScope.commandWatchdog() {
        while (isActive) {
            delay(WATCHDOG_PERIOD_MS)
            if (!_virtualStick.value.enabled) continue
            if (SystemClock.elapsedRealtime() - lastCommandAtMs > COMMAND_TIMEOUT_MS) {
                VirtualStickManager.getInstance().sendVirtualStickAdvancedParam(toParam(StickCommand.HOVER))
            }
        }
    }

    override suspend fun send(command: StickCommand) {
        if (!_virtualStick.value.enabled) return
        lastCommandAtMs = SystemClock.elapsedRealtime()
        VirtualStickManager.getInstance().sendVirtualStickAdvancedParam(toParam(command.clamped(StickLimits.PROTOTYPE)))
    }

    private fun toParam(command: StickCommand) = VirtualStickFlightControlParam().apply {
        rollPitchCoordinateSystem = FlightCoordinateSystem.BODY
        rollPitchControlMode = RollPitchControlMode.VELOCITY
        verticalControlMode = VerticalControlMode.VELOCITY
        yawControlMode = YawControlMode.ANGULAR_VELOCITY
        roll = command.forwardMps.toDouble() // maju (+X badan)
        pitch = command.rightMps.toDouble() // kanan (+Y badan)
        verticalThrottle = command.upMps.toDouble()
        yaw = command.yawRateDps.toDouble()
    }

    override fun attachPreview(surface: Surface, width: Int, height: Int) {
        if (!DjiSdk.isRegistered) return
        MediaDataCenter.getInstance().cameraStreamManager
            .putCameraStreamSurface(CAMERA, surface, width, height, ICameraStreamManager.ScaleType.CENTER_INSIDE)
    }

    override fun detachPreview(surface: Surface) {
        if (!DjiSdk.isRegistered) return
        MediaDataCenter.getInstance().cameraStreamManager.removeCameraStreamSurface(surface)
    }

    override suspend fun takeOff(): Result<Unit> = requireRegistered {
        suspendCancellableCoroutine { cont ->
            FlightControllerKey.KeyStartTakeoff.create().action(
                { cont.resume(Result.success(Unit)) },
                { error -> cont.resume(failure("Lepas landas ditolak", error)) },
            )
        }
    }

    override suspend fun land(): Result<Unit> = requireRegistered {
        suspendCancellableCoroutine { cont ->
            FlightControllerKey.KeyStartAutoLanding.create().action(
                { cont.resume(Result.success(Unit)) },
                { error -> cont.resume(failure("Mendarat ditolak", error)) },
            )
        }
    }

    override suspend fun enableVirtualStick(): Result<Unit> = requireRegistered {
        suspendCancellableCoroutine { cont ->
            VirtualStickManager.getInstance().enableVirtualStick(
                completion(cont, "Virtual Stick ditolak") {
                    VirtualStickManager.getInstance().setVirtualStickAdvancedModeEnabled(true)
                    _virtualStick.value = _virtualStick.value.copy(enabled = true, authority = "MSDK")
                },
            )
        }
    }

    override suspend fun disableVirtualStick(): Result<Unit> = requireRegistered {
        suspendCancellableCoroutine { cont ->
            VirtualStickManager.getInstance().disableVirtualStick(
                completion(cont, "Gagal mengembalikan kendali ke RC") {
                    _virtualStick.value = _virtualStick.value.copy(enabled = false, authority = "RC")
                },
            )
        }
    }

    override suspend fun setVendorSimulatorEnabled(enabled: Boolean): Result<Unit> = requireRegistered {
        suspendCancellableCoroutine { cont ->
            val manager = SimulatorManager.getInstance()
            val callback = completion(cont, "DJI Simulator gagal diubah") { _vendorSimulator.value = enabled }
            if (enabled) {
                manager.enableSimulator(
                    InitializationSettings.createInstance(LocationCoordinate2D(SIM_LATITUDE, SIM_LONGITUDE), SIM_SATELLITES),
                    callback,
                )
            } else {
                manager.disableSimulator(callback)
            }
        }
    }

    private suspend fun requireRegistered(block: suspend () -> Result<Unit>): Result<Unit> {
        if (!DjiSdk.isRegistered) return Result.failure(DroneActionException("DJI SDK belum terdaftar"))
        return withContext(Dispatchers.Main) { block() }
    }

    private fun completion(
        cont: kotlinx.coroutines.CancellableContinuation<Result<Unit>>,
        failureMessage: String,
        onSuccess: () -> Unit,
    ) = object : CommonCallbacks.CompletionCallback {
        override fun onSuccess() {
            onSuccess()
            if (cont.isActive) cont.resume(Result.success(Unit))
        }

        override fun onFailure(error: IDJIError) {
            if (cont.isActive) cont.resume(failure(failureMessage, error))
        }
    }

    private fun failure(message: String, error: IDJIError?): Result<Unit> {
        val detail = error?.description()?.takeIf { it.isNotBlank() } ?: error?.errorCode()
        return Result.failure(DroneActionException(if (detail == null) message else "$message: $detail"))
    }

    private companion object {
        const val TAG = "DjiPilotDrone"
        val CAMERA = ComponentIndexType.LEFT_OR_MAIN
        const val FRAME_INTERVAL_MS = 100L
        const val WATCHDOG_PERIOD_MS = 100L
        const val COMMAND_TIMEOUT_MS = 500L

        /** Urutan sama dengan [RcSticks.fromRaw]: kiri ↔, kiri ↕, kanan ↔, kanan ↕. */
        val STICK_KEYS = listOf(
            RemoteControllerKey.KeyStickLeftHorizontal,
            RemoteControllerKey.KeyStickLeftVertical,
            RemoteControllerKey.KeyStickRightHorizontal,
            RemoteControllerKey.KeyStickRightVertical,
        )

        /** Nilai ProductType sebelum tipe pesawat terbaca. */
        val UNKNOWN_PRODUCTS = setOf("UNKNOWN", "UNRECOGNIZED")

        // Lokasi awal DJI Simulator (Monas, Jakarta) — hanya untuk simulator bawaan DJI.
        const val SIM_LATITUDE = -6.1754
        const val SIM_LONGITUDE = 106.8272
        const val SIM_SATELLITES = 15
    }
}

internal val noopCallback = object : CommonCallbacks.CompletionCallback {
    override fun onSuccess() = Unit

    override fun onFailure(error: IDJIError) = Unit
}
