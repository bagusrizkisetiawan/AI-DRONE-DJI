package id.co.alphanusa.perisaipilot.core.aipilot

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Status AI yang ditampilkan ke operator. */
enum class PilotStatus {
    /** Belum ada orang yang dikunci. */
    NO_TARGET,

    /** Orang sudah dikunci, follow belum dinyalakan. */
    LOCKED,

    /** Follow aktif dan target terlihat. */
    FOLLOWING,

    /** AI laptop sedang mencari target yang keluar frame (boleh berputar ke arah keluarnya). */
    SEARCHING,

    /** Ada orang yang mirip target, operator diminta mengonfirmasi → hover. */
    CANDIDATE,

    /** Target hilang: ponsel melewati batas waktu, atau AI laptop menyerah mencari (HILANG) → hover. */
    TARGET_LOST,

    /** Aliran deteksi berhenti (video putus / detektor macet) → hover. */
    VIDEO_STALE,

    /** AI laptop terputus atau perintahnya terlambat → hover. */
    LINK_LOST,
}

data class AiPilotState(
    /** Objek yang terlihat di frame terakhir (untuk overlay dan memilih target). */
    val tracks: List<TrackedObject> = emptyList(),
    val lockedId: Int? = null,
    /** Posisi terakhir target terkunci (tetap ada walau target sedang hilang). */
    val lockedTarget: TrackedObject? = null,
    val followEnabled: Boolean = false,
    val status: PilotStatus = PilotStatus.NO_TARGET,
    /** Perintah terakhir hasil keputusan AI (HOVER saat follow mati). */
    val command: StickCommand = StickCommand.HOVER,
    val config: FollowConfig = FollowConfig(),
    val detectionFps: Float = 0f,
    /** Sisa detik mencari (AI laptop, saat MENCARI/KANDIDAT). */
    val searchLeftS: Float? = null,
    /** Nomor orang yang mirip target, menunggu konfirmasi operator. */
    val candidateId: Int? = null,
    /** Ciri target, mis. "baju merah, celana hitam". */
    val targetDescription: String? = null,
    /** Saat target ditemukan lagi (untuk pesan DITEMUKAN LAGI). */
    val reacquiredAtMs: Long? = null,
)

/**
 * Mesin follow-me: mengoleksi deteksi, melacak orang yang dikunci, dan
 * mengirim perintah gerak pada laju tetap ([FollowConfig.commandRateHz]).
 *
 * Aturan keselamatan yang dijaga di sini (bukan di UI):
 * 1. Perintah hanya dikirim saat follow aktif DAN ada target terkunci.
 * 2. Target tidak terlihat atau aliran deteksi berhenti → HOVER.
 * 3. Follow dimatikan → satu HOVER terakhir dikirim, lalu diam.
 * 4. Semua perintah dipotong ke [StickLimits.PROTOTYPE].
 *
 * Perintah tetap dikirim terus-menerus selama follow aktif (termasuk HOVER),
 * karena Virtual Stick DJI butuh aliran 5..25 Hz; adapter vendor punya
 * watchdog sendiri bila aliran ini berhenti.
 */
class AiPilot(
    private val sink: FlightCommandSink,
    private val clock: () -> Long = System::currentTimeMillis,
    private val tracker: TargetTracker = TargetTracker(),
    private val controller: FollowController = FollowController(),
    config: FollowConfig = FollowConfig(),
) : PilotBrain {
    private val _state = MutableStateFlow(AiPilotState(config = config.sanitized()))
    override val state: StateFlow<AiPilotState> = _state.asStateFlow()

    /** Jam lokal saat frame deteksi terakhir diterima. */
    @Volatile private var lastFrameAtMs = NEVER

    /** Jam lokal saat target terkunci terakhir terlihat. */
    @Volatile private var lockedSeenAtMs = NEVER

    // Hanya disentuh kolektor deteksi (satu coroutine).
    private val fpsMeter = RateMeter(clock())

    private var job: Job? = null

    /** Mulai mengoleksi [source] dan menjalankan loop kontrol di [scope]. */
    fun start(source: DetectionSource, scope: CoroutineScope) {
        stop()
        job = scope.launch {
            launch { source.detections.collect(::onFrame) }
            launch { controlLoop() }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
    }

    /** Kunci objek dengan [trackId]. Hanya orang ([LABEL_PERSON]) yang bisa dikunci. */
    fun lock(trackId: Int): Boolean {
        val target = _state.value.tracks.firstOrNull { it.id == trackId } ?: return false
        if (target.label != LABEL_PERSON) return false
        lockedSeenAtMs = clock()
        _state.update { it.copy(lockedId = target.id, lockedTarget = target, status = PilotStatus.LOCKED) }
        return true
    }

    override fun lockAt(x: Float, y: Float): Boolean {
        val hit = pickTarget(_state.value.tracks, x, y)
        return hit != null && lock(hit.id)
    }

    /** Lepas kunci; follow ikut mati (loop mengirim satu HOVER terakhir). */
    override fun unlock() {
        _state.update {
            it.copy(lockedId = null, lockedTarget = null, followEnabled = false, status = PilotStatus.NO_TARGET)
        }
    }

    /** Nyalakan/matikan follow. Menyalakan tanpa target terkunci ditolak. */
    override fun setFollowEnabled(enabled: Boolean): Boolean {
        if (enabled && _state.value.lockedId == null) return false
        _state.update { it.copy(followEnabled = enabled) }
        return true
    }

    override fun updateConfig(config: FollowConfig) {
        _state.update { it.copy(config = config.sanitized()) }
    }

    private fun onFrame(frame: DetectionFrame) {
        val now = clock()
        val visible = tracker.update(frame)
        lastFrameAtMs = now

        val lockedId = _state.value.lockedId
        val lockedNow = lockedId?.let { id -> visible.firstOrNull { it.id == id } }
        if (lockedNow != null) lockedSeenAtMs = now

        val fps = fpsMeter.tick(now)

        _state.update { state ->
            state.copy(
                tracks = visible,
                lockedTarget = lockedNow ?: state.lockedTarget,
                detectionFps = fps ?: state.detectionFps,
            )
        }
    }

    private suspend fun controlLoop() {
        var sending = false
        while (currentCoroutineContext().isActive) {
            val snapshot = _state.value
            val decision = decide(snapshot, clock())
            _state.update { it.copy(status = decision.status, command = decision.command) }

            if (snapshot.followEnabled) {
                sink.send(decision.command.clamped(StickLimits.PROTOTYPE))
                sending = true
            } else if (sending) {
                sink.send(StickCommand.HOVER)
                sending = false
            }
            delay(snapshot.config.commandPeriodMs)
        }
    }

    internal fun decide(state: AiPilotState, now: Long): Decision {
        if (state.lockedId == null) return Decision(PilotStatus.NO_TARGET, StickCommand.HOVER)
        if (now - lastFrameAtMs > state.config.staleVideoTimeoutMs) {
            return Decision(PilotStatus.VIDEO_STALE, StickCommand.HOVER)
        }
        val sinceSeen = now - lockedSeenAtMs
        if (sinceSeen > state.config.lostTargetTimeoutMs) {
            return Decision(PilotStatus.TARGET_LOST, StickCommand.HOVER)
        }
        val target = state.lockedTarget
        if (!state.followEnabled || target == null) return Decision(PilotStatus.LOCKED, StickCommand.HOVER)
        // Target sempat tidak terlihat sebentar: jangan menebak arah, tunggu sambil hover.
        if (sinceSeen > REACQUIRE_HOLD_MS) return Decision(PilotStatus.FOLLOWING, StickCommand.HOVER)
        return Decision(PilotStatus.FOLLOWING, controller.compute(target.box, state.config))
    }

    internal data class Decision(val status: PilotStatus, val command: StickCommand)

    private companion object {
        const val NEVER = Long.MIN_VALUE / 2

        /** Lebih lama dari ~2 frame deteksi tanpa target → berhenti mengejar posisi lama. */
        const val REACQUIRE_HOLD_MS = 300L
    }
}
