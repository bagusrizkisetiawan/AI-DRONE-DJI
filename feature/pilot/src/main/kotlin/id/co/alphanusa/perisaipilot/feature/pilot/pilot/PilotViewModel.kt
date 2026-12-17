package id.co.alphanusa.perisaipilot.feature.pilot.pilot

import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import id.co.alphanusa.perisaipilot.core.aipilot.AiPilot
import id.co.alphanusa.perisaipilot.core.aipilot.AiPilotState
import id.co.alphanusa.perisaipilot.core.aipilot.DetectionSource
import id.co.alphanusa.perisaipilot.core.aipilot.FlightCommandSink
import id.co.alphanusa.perisaipilot.core.aipilot.FollowConfig
import id.co.alphanusa.perisaipilot.core.aipilot.PilotBrain
import id.co.alphanusa.perisaipilot.core.aipilot.StickCommand
import id.co.alphanusa.perisaipilot.core.drone.DroneHub
import id.co.alphanusa.perisaipilot.core.drone.HardwareProbe
import id.co.alphanusa.perisaipilot.core.drone.PilotDrone
import id.co.alphanusa.perisaipilot.core.drone.VendorSimulatorControl
import id.co.alphanusa.perisaipilot.core.drone.VirtualStickStatus
import id.co.alphanusa.perisaipilot.core.drone.hardware.ForwardCheck
import id.co.alphanusa.perisaipilot.core.drone.hardware.ForwardTestPreconditions
import id.co.alphanusa.perisaipilot.core.drone.hardware.HardwareCheckResults
import id.co.alphanusa.perisaipilot.core.drone.hardware.RcSticks
import id.co.alphanusa.perisaipilot.core.drone.hardware.StickAxis
import id.co.alphanusa.perisaipilot.core.drone.hardware.StickCoverage
import id.co.alphanusa.perisaipilot.core.drone.hardware.forwardAllowed
import id.co.alphanusa.perisaipilot.core.drone.hardware.forwardTestOutcome
import id.co.alphanusa.perisaipilot.core.drone.hardware.runForwardDirectionTest
import id.co.alphanusa.perisaipilot.core.model.DroneConnectionState
import id.co.alphanusa.perisaipilot.core.model.DroneLinkMode
import id.co.alphanusa.perisaipilot.core.model.DroneTelemetry
import id.co.alphanusa.perisaipilot.core.model.FlightStatus
import id.co.alphanusa.perisaipilot.core.remote.DroneSnapshot
import id.co.alphanusa.perisaipilot.core.remote.RemoteConfig
import id.co.alphanusa.perisaipilot.core.remote.RemoteControlServer
import id.co.alphanusa.perisaipilot.core.remote.RemoteLinkStats
import id.co.alphanusa.perisaipilot.core.remote.RemotePilot
import id.co.alphanusa.perisaipilot.core.remote.RemoteServerState
import id.co.alphanusa.perisaipilot.core.rtsp.NetworkAddresses
import id.co.alphanusa.perisaipilot.core.rtsp.RtspConfig
import id.co.alphanusa.perisaipilot.core.rtsp.RtspServerState
import id.co.alphanusa.perisaipilot.core.vision.MlKitDetectionSource
import id.co.alphanusa.perisaipilot.core.vision.NoDetections
import id.co.alphanusa.perisaipilot.feature.pilot.components.aiNotice
import id.co.alphanusa.perisaipilot.feature.pilot.components.protocolNotice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import javax.inject.Inject

/** Otak AI yang memberi perintah follow. */
enum class DetectorKind {
    /** Di ponsel: posisi orang virtual dari simulator (hanya mode simulasi). */
    SIMULATOR,

    /** Di ponsel: ML Kit on-device dari frame video. */
    ML_KIT,

    /** Di laptop: AI Python membaca RTSP dan mengirim perintah lewat WebSocket. */
    REMOTE,
}

data class PilotUiState(
    val linkMode: DroneLinkMode = DroneLinkMode.SIMULATION,
    val detector: DetectorKind = DetectorKind.ML_KIT,
    val availableDetectors: List<DetectorKind> = listOf(DetectorKind.ML_KIT, DetectorKind.REMOTE),
    val rtspConfig: RtspConfig = RtspConfig(),
    val remoteConfig: RemoteConfig = RemoteConfig(token = ""),
    val busy: Boolean = false,
    val message: UiMessage? = null,
    val vendorSimulatorAvailable: Boolean = false,
    val vendorSimulatorEnabled: Boolean = false,
    /** Drone ini menyediakan data untuk panel Cek Perangkat (hanya drone asli). */
    val hardwareCheckAvailable: Boolean = false,
)

/** Isi panel Cek Perangkat. */
data class HardwareCheckUi(
    val sticks: RcSticks? = null,
    val virtualStickOn: Boolean = false,
    val seenAxes: Set<StickAxis> = emptySet(),
    val sticksReadable: Boolean? = null,
    val forwardCheck: ForwardCheck? = null,
    val forwardTestRunning: Boolean = false,
    val forwardTestRefusal: String? = null,
    /** Kalimat hasil tes terakhir di sesi ini, termasuk saat dihentikan atau tidak jelas. */
    val forwardTestOutcome: String? = null,
)

data class UiMessage(val text: String, val isError: Boolean, val id: Long = System.nanoTime())

/**
 * Menyatukan drone aktif, otak AI (ponsel atau laptop), detektor, dan RTSP untuk layar pilot.
 *
 * Aturan keselamatan di sisi UI:
 * - Follow hanya bisa dinyalakan saat drone terbang dan ada orang terkunci.
 * - Menyalakan follow otomatis mengambil Virtual Stick.
 * - STOP = follow mati + hover + Virtual Stick dilepas (kendali kembali ke RC).
 */
@HiltViewModel
class PilotViewModel @Inject constructor(
    private val hub: DroneHub,
    private val remoteSettings: RemoteAiSettings,
    private val hardwareStore: HardwareCheckStore,
) : ViewModel() {
    /** Drone dipilih di layar koneksi; null bila proses dibuat ulang tanpa drone. */
    val drone: PilotDrone? = hub.drone.value

    private val sink = object : FlightCommandSink {
        override suspend fun send(command: StickCommand) {
            drone?.send(command)
        }
    }

    /** AI di ponsel (ML Kit / posisi simulator). */
    private val local = AiPilot(sink = sink)

    /** AI di laptop: server WebSocket + pemeriksa perintahnya. */
    private val remoteServer = RemoteControlServer(hosts = NetworkAddresses::localIpv4)
    private val remote = RemotePilot(sink = sink, link = remoteServer)

    private val brainFlow = MutableStateFlow<PilotBrain>(local)
    private val brain: PilotBrain get() = brainFlow.value

    private val _ui = MutableStateFlow(
        PilotUiState(
            linkMode = drone?.mode ?: DroneLinkMode.SIMULATION,
            detector = if (drone?.groundTruth != null) DetectorKind.SIMULATOR else DetectorKind.ML_KIT,
            availableDetectors = if (drone?.groundTruth != null) DetectorKind.entries else listOf(DetectorKind.ML_KIT, DetectorKind.REMOTE),
            remoteConfig = remoteSettings.load(),
            vendorSimulatorAvailable = drone is VendorSimulatorControl,
            hardwareCheckAvailable = drone is HardwareProbe,
        ),
    )
    val ui: StateFlow<PilotUiState> = _ui.asStateFlow()

    /** State otak yang sedang aktif. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val ai: StateFlow<AiPilotState> = brainFlow
        .flatMapLatest { it.state }
        .stateIn(viewModelScope, SharingStarted.Eagerly, local.state.value)
    val remoteState: StateFlow<RemoteServerState> = remoteServer.state
    val remoteStats: StateFlow<RemoteLinkStats> = remote.stats
    val connection: StateFlow<DroneConnectionState> = drone?.connection ?: MutableStateFlow(DroneConnectionState.Disconnected)
    val telemetry: StateFlow<DroneTelemetry> = drone?.telemetry ?: MutableStateFlow(DroneTelemetry.EMPTY)
    val virtualStick: StateFlow<VirtualStickStatus> = drone?.virtualStick ?: MutableStateFlow(VirtualStickStatus())
    val rtsp: StateFlow<RtspServerState> = drone?.streamServer?.state ?: MutableStateFlow(RtspServerState.Stopped)

    private var mlKit: MlKitDetectionSource? = null

    // --- Cek Perangkat (state terpisah supaya gerak stik tidak menggambar ulang seluruh layar) ---

    private val probe: HardwareProbe? = drone as? HardwareProbe
    private val stickCoverage = StickCoverage()
    private val _hardware = MutableStateFlow(
        HardwareCheckUi(sticksReadable = hardwareStore.sticksReadable, forwardCheck = hardwareStore.forwardCheck),
    )
    val hardware: StateFlow<HardwareCheckUi> = _hardware.asStateFlow()
    private var hardwareJob: Job? = null
    private var forwardTestJob: Job? = null

    init {
        startBrain(_ui.value.detector)
        (drone as? VendorSimulatorControl)?.let { control ->
            viewModelScope.launch {
                control.vendorSimulatorEnabled.collect { enabled -> _ui.update { it.copy(vendorSimulatorEnabled = enabled) } }
            }
        }
        // Kendali direbut operator (stik RC digerakkan / firmware mencabut Virtual Stick) → AI ikut berhenti.
        viewModelScope.launch {
            virtualStick.collect { status ->
                if (!status.enabled && brain.state.value.followEnabled) {
                    brain.setFollowEnabled(false)
                    notify("Kendali kembali ke RC — AI follow dimatikan", isError = true)
                }
            }
        }
        // Drone mendarat / terputus → AI follow mati.
        viewModelScope.launch {
            telemetry.collect { t ->
                val grounded = t.flightStatus !in AIRBORNE
                if (grounded && brain.state.value.followEnabled) brain.setFollowEnabled(false)
            }
        }
        // Keadaan drone dan URL video untuk AI laptop.
        viewModelScope.launch {
            combine(telemetry, virtualStick) { t, vs ->
                DroneSnapshot(
                    flying = t.flightStatus in AIRBORNE,
                    virtualStick = vs.enabled,
                    altitudeM = t.position.altitudeM,
                    batteryPercent = t.battery.percent,
                    headingDeg = t.attitude.yaw,
                )
            }.collect(remote::updateDrone)
        }
        viewModelScope.launch {
            rtsp.collect { state -> remote.setVideoUrls((state as? RtspServerState.Running)?.urls.orEmpty()) }
        }
        viewModelScope.launch {
            remoteServer.connected.drop(1).collect { connected ->
                if (_ui.value.detector != DetectorKind.REMOTE) return@collect
                val mismatch = remote.stats.value.protocolMismatch
                when {
                    connected -> notify("AI laptop tersambung", isError = false)
                    // Ditolak karena versi: alasan penolakan lebih berguna daripada "terputus".
                    mismatch != null -> notify(protocolNotice(mismatch), isError = true)
                    else -> notify("AI laptop terputus — follow mati, drone hover", isError = true)
                }
            }
        }
        // AI laptop menemukan target lagi / menyerah mencari.
        viewModelScope.launch {
            var previous = ai.value
            ai.collect { next ->
                aiNotice(previous, next)?.let { notify(it.text, it.isError) }
                previous = next
            }
        }
    }

    private fun startBrain(kind: DetectorKind) {
        val drone = drone ?: return
        val config = brain.state.value.config
        mlKit?.close()
        mlKit = null
        local.stop()
        remote.stop()
        // AI di thread latar: deteksi tidak boleh antre di belakang recomposition UI.
        val scope = viewModelScope + Dispatchers.Default
        val next: PilotBrain = when (kind) {
            DetectorKind.SIMULATOR, DetectorKind.ML_KIT -> {
                remoteServer.stop()
                val source: DetectionSource = if (kind == DetectorKind.SIMULATOR) {
                    drone.groundTruth ?: NoDetections
                } else {
                    MlKitDetectionSource(drone.frames).also { mlKit = it }
                }
                local.start(source, scope)
                local
            }
            DetectorKind.REMOTE -> {
                remoteServer.start(_ui.value.remoteConfig)
                remote.start(scope)
                // AI laptop butuh video: nyalakan siaran RTSP bila belum berjalan.
                when (drone.streamServer.state.value) {
                    RtspServerState.Stopped, is RtspServerState.Error -> drone.streamServer.start(_ui.value.rtspConfig)
                    else -> Unit
                }
                remote
            }
        }
        next.updateConfig(config)
        brainFlow.value = next
        _ui.update { it.copy(detector = kind) }
    }

    // --- video ---

    fun attachPreview(surface: Surface, width: Int, height: Int) = drone?.attachPreview(surface, width, height)

    fun detachPreview(surface: Surface) = drone?.detachPreview(surface)

    // --- AI ---

    fun onVideoTap(x: Float, y: Float) {
        if (brain.lockAt(x, y)) return
        notify(
            if (remoteOffline) "AI laptop belum tersambung" else "Ketuk tepat di kotak orang untuk mengunci target",
            isError = false,
        )
    }

    fun unlockTarget() = brain.unlock()

    fun toggleFollow() {
        val ai = brain.state.value
        if (ai.followEnabled) {
            brain.setFollowEnabled(false)
            return
        }
        if (remoteOffline) return notify("AI laptop belum tersambung", isError = true)
        if (ai.lockedId == null) return notify("Kunci satu orang dulu (ketuk kotaknya di video)", isError = true)
        if (telemetry.value.flightStatus !in AIRBORNE) return notify("Lepas landas dulu sebelum menyalakan AI follow", isError = true)
        runAction {
            val drone = drone ?: return@runAction
            if (!drone.virtualStick.value.enabled) {
                drone.enableVirtualStick().onFailure { return@runAction notify(it.message ?: "Virtual Stick ditolak", isError = true) }
            }
            if (!brain.setFollowEnabled(true)) return@runAction notify("AI follow tidak bisa dinyalakan sekarang", isError = true)
            notify(if (ai.config.allowForward) "AI follow aktif: putar + maju/mundur" else "AI follow aktif: putar saja", isError = false)
        }
    }

    /** Tombol darurat: AI berhenti, drone hover, kendali kembali ke RC. */
    fun emergencyStop() {
        brain.setFollowEnabled(false)
        // Sengaja tidak lewat runAction: STOP tidak boleh tertahan aksi lain yang sedang berjalan.
        val drone = drone ?: return
        viewModelScope.launch {
            drone.send(StickCommand.HOVER)
            if (drone.virtualStick.value.enabled) {
                drone.disableVirtualStick().onFailure { return@launch notify(it.message ?: "Gagal melepas Virtual Stick", isError = true) }
            }
            notify("STOP: drone hover, kendali di RC", isError = false)
        }
    }

    /** Maju/mundur ditolak di drone asli kalau tes arah maju menyatakan arahnya terbalik. */
    fun updateFollowConfig(config: FollowConfig) {
        val live = drone?.mode == DroneLinkMode.LIVE
        val check = _hardware.value.forwardCheck
        val allowed = forwardAllowed(config.allowForward, live, check)
        if (config.allowForward && !allowed) {
            val reason = if (check == ForwardCheck.WRONG_AXIS) "Sumbu maju tertukar" else "Arah maju terbalik"
            notify("$reason, maju/mundur ditolak. Perbaiki pemetaan dulu", isError = true)
        }
        brain.updateConfig(config.copy(allowForward = allowed))
    }

    // --- Cek Perangkat ---

    /** Data stik hanya dikumpulkan selama dialog Cek Perangkat terbuka. Menutup dialog membatalkan tes. */
    fun setHardwareDialogOpen(open: Boolean) {
        hardwareJob?.cancel()
        hardwareJob = null
        if (!open) {
            cancelForwardTest()
            return
        }
        val probe = probe ?: return
        (drone as? VendorSimulatorControl)?.refreshVendorSimulatorEnabled()
        stickCoverage.reset()
        _hardware.update { it.copy(seenAxes = emptySet()) }
        hardwareJob = viewModelScope.launch {
            launch {
                combine(probe.rcSticks, virtualStick) { sticks, vs -> sticks to vs.enabled }.collect { (sticks, vsOn) ->
                    stickCoverage.record(sticks, vsOn)
                    _hardware.update { it.copy(sticks = sticks, virtualStickOn = vsOn, seenAxes = stickCoverage.seen) }
                    if (stickCoverage.allSeen && _hardware.value.sticksReadable != true) {
                        hardwareStore.sticksReadable = true
                        _hardware.update { it.copy(sticksReadable = true) }
                        notify("Stik RC terbaca saat Virtual Stick menyala", isError = false)
                    }
                }
            }
            launch {
                combine(_ui, virtualStick, telemetry, ai) { ui, vs, t, ai ->
                    ForwardTestPreconditions(
                        vendorSimulatorOn = ui.vendorSimulatorEnabled,
                        virtualStickOn = vs.enabled,
                        flying = t.flightStatus in AIRBORNE,
                        followOn = ai.followEnabled,
                    ).refusal()
                }.collect { refusal -> _hardware.update { it.copy(forwardTestRefusal = refusal) } }
            }
        }
    }

    fun markSticksUnreadable() {
        hardwareStore.sticksReadable = false
        _hardware.update { it.copy(sticksReadable = false) }
    }

    /** ULANGI: hanya cek stik. Hasil arah maju diganti hanya oleh tes baru yang hasilnya tegas. */
    fun resetStickCheck() {
        val results = currentHardwareResults().resetSticks()
        hardwareStore.sticksReadable = results.sticksReadable
        stickCoverage.reset()
        _hardware.update { it.copy(sticksReadable = results.sticksReadable, seenAxes = emptySet()) }
    }

    /**
     * Maju +0,5 m/s selama 2 dtk di DJI Simulator. Syaratnya dibaca ulang sebelum setiap perintah
     * (status simulator langsung dari drone); syarat hilang di tengah tes = tes dihentikan.
     */
    fun startForwardTest() {
        val drone = drone ?: return
        val probe = probe ?: return
        if (forwardTestJob?.isActive == true) return
        forwardTestRefusalNow()?.let { return notify(it, isError = true) }
        forwardTestJob = viewModelScope.launch {
            _hardware.update { it.copy(forwardTestRunning = true, forwardTestOutcome = null) }
            try {
                val result = runCatching {
                    runForwardDirectionTest(drone, probe.bodySpeed, refusal = ::forwardTestRefusalNow)
                }.getOrNull()
                onForwardTestResult(result)
            } finally {
                _hardware.update { it.copy(forwardTestRunning = false) }
            }
        }
    }

    private fun forwardTestRefusalNow(): String? = ForwardTestPreconditions(
        vendorSimulatorOn = (drone as? VendorSimulatorControl)?.refreshVendorSimulatorEnabled() == true,
        virtualStickOn = virtualStick.value.enabled,
        flying = telemetry.value.flightStatus in AIRBORNE,
        followOn = ai.value.followEnabled,
    ).refusal()

    private fun currentHardwareResults() =
        HardwareCheckResults(sticksReadable = _hardware.value.sticksReadable, forwardCheck = _hardware.value.forwardCheck)

    fun cancelForwardTest() {
        forwardTestJob?.cancel()
        forwardTestJob = null
    }

    private fun onForwardTestResult(result: ForwardCheck?) {
        val results = currentHardwareResults().afterForwardTest(result)
        hardwareStore.forwardCheck = results.forwardCheck
        val outcome = forwardTestOutcome(result)
        _hardware.update { it.copy(forwardCheck = results.forwardCheck, forwardTestOutcome = outcome) }
        val config = brain.state.value.config
        if (config.allowForward && !forwardAllowed(true, live = true, check = results.forwardCheck)) {
            brain.updateConfig(config.copy(allowForward = false))
        }
        notify(outcome, isError = result != ForwardCheck.OK)
    }

    fun setDetector(kind: DetectorKind) {
        if (kind == _ui.value.detector || kind !in _ui.value.availableDetectors) return
        val wasFollowing = brain.state.value.followEnabled
        brain.setFollowEnabled(false)
        brain.unlock()
        // Otak lama berhenti seketika; pastikan drone menerima hover terakhir.
        if (wasFollowing) drone?.let { viewModelScope.launch { it.send(StickCommand.HOVER) } }
        startBrain(kind)
    }

    /** Simpan port/token AI laptop; server dimulai ulang bila sedang dipakai (AI akan tersambung ulang). */
    fun updateRemoteConfig(config: RemoteConfig) {
        if (config == _ui.value.remoteConfig || !RemoteConfig.isValidToken(config.token)) return
        remoteSettings.save(config)
        _ui.update { it.copy(remoteConfig = config) }
        if (_ui.value.detector == DetectorKind.REMOTE) remoteServer.start(config)
    }

    private val remoteOffline: Boolean
        get() = _ui.value.detector == DetectorKind.REMOTE && !remoteServer.connected.value

    // --- terbang ---

    fun takeOff() = runAction {
        drone?.takeOff()?.fold(
            onSuccess = { notify("Lepas landas…", isError = false) },
            onFailure = { notify(it.message ?: "Lepas landas gagal", isError = true) },
        )
    }

    fun land() = runAction {
        brain.setFollowEnabled(false)
        drone?.land()?.fold(
            onSuccess = { notify("Mendarat…", isError = false) },
            onFailure = { notify(it.message ?: "Mendarat gagal", isError = true) },
        )
    }

    fun toggleVirtualStick() = runAction {
        val drone = drone ?: return@runAction
        val result = if (drone.virtualStick.value.enabled) {
            brain.setFollowEnabled(false)
            drone.disableVirtualStick()
        } else {
            drone.enableVirtualStick()
        }
        result.onFailure { notify(it.message ?: "Virtual Stick gagal", isError = true) }
    }

    fun setVendorSimulator(enabled: Boolean) = runAction {
        val control = drone as? VendorSimulatorControl ?: return@runAction
        control.setVendorSimulatorEnabled(enabled).fold(
            onSuccess = { notify(if (enabled) "DJI Simulator aktif" else "DJI Simulator mati", isError = false) },
            onFailure = { notify(it.message ?: "DJI Simulator gagal", isError = true) },
        )
    }

    // --- RTSP ---

    fun updateRtspConfig(config: RtspConfig) = _ui.update { it.copy(rtspConfig = config) }

    fun toggleRtsp() {
        val server = drone?.streamServer ?: return
        when (server.state.value) {
            is RtspServerState.Running, RtspServerState.Starting -> server.stop()
            else -> server.start(_ui.value.rtspConfig)
        }
    }

    // --- umum ---

    fun consumeMessage(id: Long) = _ui.update { if (it.message?.id == id) it.copy(message = null) else it }

    /** Kembali ke layar koneksi: AI berhenti, kendali ke RC, drone dilepas. */
    fun disconnect() {
        stopBrains()
        hub.release()
    }

    private fun stopBrains() {
        local.stop()
        remote.stop()
        remoteServer.stop()
        mlKit?.close()
        mlKit = null
    }

    private fun notify(text: String, isError: Boolean) = _ui.update { it.copy(message = UiMessage(text, isError)) }

    private fun runAction(block: suspend () -> Unit) {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            try {
                block()
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    override fun onCleared() {
        stopBrains()
    }

    private companion object {
        val AIRBORNE = setOf(FlightStatus.FLYING, FlightStatus.HOVERING, FlightStatus.TAKING_OFF)
    }
}
