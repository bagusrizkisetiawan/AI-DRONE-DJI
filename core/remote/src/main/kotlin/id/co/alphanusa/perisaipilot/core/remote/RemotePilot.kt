package id.co.alphanusa.perisaipilot.core.remote

import id.co.alphanusa.perisaipilot.core.aipilot.AiPilotState
import id.co.alphanusa.perisaipilot.core.aipilot.FlightCommandSink
import id.co.alphanusa.perisaipilot.core.aipilot.FollowConfig
import id.co.alphanusa.perisaipilot.core.aipilot.FollowController
import id.co.alphanusa.perisaipilot.core.aipilot.LABEL_PERSON
import id.co.alphanusa.perisaipilot.core.aipilot.PilotBrain
import id.co.alphanusa.perisaipilot.core.aipilot.PilotStatus
import id.co.alphanusa.perisaipilot.core.aipilot.RateMeter
import id.co.alphanusa.perisaipilot.core.aipilot.StickCommand
import id.co.alphanusa.perisaipilot.core.aipilot.StickLimits
import id.co.alphanusa.perisaipilot.core.aipilot.TrackedObject
import id.co.alphanusa.perisaipilot.core.aipilot.pickTarget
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

/** Ringkasan sambungan ke AI laptop untuk panel operator. */
data class RemoteLinkStats(
    val aiName: String? = null,
    /** Laju perintah yang diterima dari AI. */
    val commandRateHz: Float = 0f,
    /** Umur perintah terakhir saat dicek (ms); null = belum ada perintah. */
    val commandAgeMs: Long? = null,
)

/**
 * Otak follow-me yang keputusannya dibuat AI laptop. Ponsel tetap jadi
 * penentu akhir:
 * 1. Perintah diteruskan ke drone hanya saat follow aktif, ada target terkunci,
 *    dan AI melaporkan target terlihat.
 * 2. AI terputus atau perintah terakhir lebih tua dari [COMMAND_TIMEOUT_MS] → HOVER.
 * 3. Beberapa perintah datang berbarengan → hanya yang terbaru yang dipakai.
 * 4. Batas di [FollowConfig] (laju putar, maju/mundur boleh atau tidak) dan
 *    [StickLimits.PROTOTYPE] berlaku apa pun isi perintah AI.
 * 5. AI terputus → follow mati dan kunci dilepas (ID dari AI tidak berlaku lagi).
 *
 * Perintah ke drone dikirim dari loop ponsel sendiri pada laju tetap, bukan
 * langsung saat pesan tiba, supaya Virtual Stick tetap mendapat aliran 5..25 Hz.
 */
class RemotePilot(
    private val sink: FlightCommandSink,
    private val link: RemoteLink,
    private val clock: () -> Long = System::currentTimeMillis,
    config: FollowConfig = FollowConfig(),
) : PilotBrain {
    private val _state = MutableStateFlow(AiPilotState(config = config.sanitized(), status = PilotStatus.LINK_LOST))
    override val state: StateFlow<AiPilotState> = _state.asStateFlow()

    private val _stats = MutableStateFlow(RemoteLinkStats())
    val stats: StateFlow<RemoteLinkStats> = _stats.asStateFlow()

    @Volatile private var lastCommand: AiMessage.Command? = null

    @Volatile private var lastCommandAtMs = NEVER

    @Volatile private var lastTracksAtMs = NEVER

    @Volatile private var lastSeq = -1L

    /** Kunci/lepas yang diminta operator tetapi belum dikonfirmasi AI. */
    @Volatile private var pending: PendingLock? = null

    @Volatile private var drone = DroneSnapshot()

    @Volatile private var videoUrls: List<String> = emptyList()

    private val fpsMeter = RateMeter(clock())
    private val commandMeter = RateMeter(clock())

    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        stop()
        job = scope.launch {
            launch { link.connected.collect(::onConnectionChanged) }
            launch { link.messages.collect(::onMessage) }
            launch { controlLoop() }
            launch { statusLoop() }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
    }

    override fun lockAt(x: Float, y: Float): Boolean {
        if (!link.connected.value) return false
        // Pilih dari kotak yang sedang dilihat operator; AI mengunci ID itu.
        val target = pickTarget(_state.value.tracks, x, y) ?: return false
        pending = PendingLock(target.id, clock() + PENDING_MS)
        _state.update { it.copy(lockedId = target.id, lockedTarget = target, status = PilotStatus.LOCKED) }
        link.send(AppMessage.Lock(target.id, x, y))
        return true
    }

    override fun unlock() {
        pending = PendingLock(null, clock() + PENDING_MS)
        _state.update { it.copy(lockedId = null, lockedTarget = null, followEnabled = false, status = PilotStatus.NO_TARGET) }
        link.send(AppMessage.Unlock)
    }

    override fun setFollowEnabled(enabled: Boolean): Boolean {
        if (enabled && (_state.value.lockedId == null || !link.connected.value)) return false
        _state.update { it.copy(followEnabled = enabled) }
        sendStatus()
        return true
    }

    override fun updateConfig(config: FollowConfig) {
        _state.update { it.copy(config = config.sanitized()) }
        sendStatus()
    }

    /** Keadaan drone untuk dilaporkan ke AI. */
    fun updateDrone(snapshot: DroneSnapshot) {
        drone = snapshot
    }

    /** URL RTSP ponsel yang bisa dibuka AI (kosong = siaran belum berjalan). */
    fun setVideoUrls(urls: List<String>) {
        if (urls == videoUrls) return
        videoUrls = urls
        link.send(AppMessage.Video(urls))
    }

    private fun onConnectionChanged(connected: Boolean) {
        lastSeq = -1L
        lastCommand = null
        lastCommandAtMs = NEVER
        lastTracksAtMs = NEVER
        pending = null
        _state.update {
            it.copy(
                tracks = emptyList(),
                lockedId = null,
                lockedTarget = null,
                followEnabled = false,
                detectionFps = 0f,
            )
        }
        _stats.value = RemoteLinkStats()
        if (connected) {
            val config = _state.value.config
            link.send(AppMessage.Hello(config.commandRateHz, config.limits()))
            link.send(AppMessage.Video(videoUrls))
            sendStatus()
        }
    }

    private fun onMessage(message: AiMessage) {
        val now = clock()
        when (message) {
            is AiMessage.Hello -> _stats.update { it.copy(aiName = message.name) }
            is AiMessage.Command -> {
                // TCP menjaga urutan, tetapi seq tetap dicek supaya pesan ganda/ulang tidak dipakai.
                if (message.seq <= lastSeq) return
                lastSeq = message.seq
                lastCommand = message
                lastCommandAtMs = now
                commandMeter.tick(now)?.let { rate -> _stats.update { it.copy(commandRateHz = rate) } }
            }
            is AiMessage.Tracks -> onTracks(message, now)
        }
    }

    private fun onTracks(message: AiMessage.Tracks, now: Long) {
        lastTracksAtMs = now
        val tracks = message.boxes.map { TrackedObject(it.id, it.box, it.confidence, LABEL_PERSON, lastSeenMs = now, hits = 1) }
        val fps = fpsMeter.tick(now)

        val request = pending
        val lockedId = when {
            request == null -> message.lockedId
            message.lockedId == request.id -> {
                pending = null
                message.lockedId
            }
            // AI belum memproses permintaan operator: pertahankan pilihan operator.
            now < request.deadlineMs -> request.id
            // AI tidak menemukan orang itu (atau menolaknya): ikuti AI.
            else -> {
                pending = null
                message.lockedId
            }
        }
        _state.update { state ->
            val lockedTarget = tracks.firstOrNull { it.id == lockedId }
                ?: state.lockedTarget?.takeIf { it.id == lockedId }
            state.copy(
                tracks = tracks,
                lockedId = lockedId,
                lockedTarget = if (lockedId == null) null else lockedTarget,
                // AI melepas kunci (mis. operator laptop menekan U) → follow ikut mati.
                followEnabled = state.followEnabled && lockedId != null,
                detectionFps = fps ?: state.detectionFps,
            )
        }
    }

    private suspend fun controlLoop() {
        var sending = false
        while (currentCoroutineContext().isActive) {
            val now = clock()
            val snapshot = _state.value
            val decision = decide(snapshot, now)
            val tracksStale = now - lastTracksAtMs > snapshot.config.staleVideoTimeoutMs
            _state.update {
                it.copy(
                    status = decision.status,
                    command = decision.command,
                    tracks = if (tracksStale) emptyList() else it.tracks,
                )
            }
            _stats.update { it.copy(commandAgeMs = if (lastCommand == null) null else now - lastCommandAtMs) }

            if (snapshot.followEnabled) {
                sink.send(decision.command)
                sending = true
            } else if (sending) {
                sink.send(StickCommand.HOVER)
                sending = false
            }
            delay(snapshot.config.commandPeriodMs)
        }
    }

    internal fun decide(state: AiPilotState, now: Long): Decision {
        if (!link.connected.value) return Decision(PilotStatus.LINK_LOST, StickCommand.HOVER)
        if (state.lockedId == null) return Decision(PilotStatus.NO_TARGET, StickCommand.HOVER)
        val command = lastCommand
        if (command == null || now - lastCommandAtMs > COMMAND_TIMEOUT_MS) {
            return Decision(PilotStatus.LINK_LOST, StickCommand.HOVER)
        }
        return when (command.target) {
            AiTargetState.STALE -> Decision(PilotStatus.VIDEO_STALE, StickCommand.HOVER)
            AiTargetState.LOST -> Decision(PilotStatus.TARGET_LOST, StickCommand.HOVER)
            // AI belum mengunci (permintaan kunci masih di jalan).
            AiTargetState.NONE -> Decision(PilotStatus.LOCKED, StickCommand.HOVER)
            AiTargetState.TRACKING -> if (state.followEnabled) {
                Decision(PilotStatus.FOLLOWING, command.limited(state.config))
            } else {
                Decision(PilotStatus.LOCKED, StickCommand.HOVER)
            }
        }
    }

    private suspend fun statusLoop() {
        while (currentCoroutineContext().isActive) {
            sendStatus()
            delay(STATUS_PERIOD_MS)
        }
    }

    private fun sendStatus() {
        if (!link.connected.value) return
        val state = _state.value
        link.send(AppMessage.Status(state.followEnabled, drone, state.config.limits()))
    }

    internal data class Decision(val status: PilotStatus, val command: StickCommand)

    private data class PendingLock(val id: Int?, val deadlineMs: Long)

    companion object {
        /** Perintah AI lebih tua dari ini dianggap basi → hover. */
        const val COMMAND_TIMEOUT_MS = 500L

        /** Waktu tunggu AI mengonfirmasi kunci/lepas dari operator. */
        const val PENDING_MS = 1_500L

        private const val STATUS_PERIOD_MS = 200L
        private const val NEVER = Long.MIN_VALUE / 2
    }
}

/** Usulan AI setelah dipotong ke batas yang dipilih operator di aplikasi. */
internal fun AiMessage.Command.limited(config: FollowConfig): StickCommand {
    val forward = if (config.allowForward) {
        forwardMps.coerceIn(-config.maxForwardMps * FollowController.BACKWARD_RATIO, config.maxForwardMps)
    } else {
        0f
    }
    return StickCommand(
        forwardMps = forward,
        yawRateDps = yawRateDps.coerceIn(-config.maxYawRateDps, config.maxYawRateDps),
    ).clamped(StickLimits.PROTOTYPE)
}

internal fun FollowConfig.limits() = RemoteLimits(
    maxYawRateDps = maxYawRateDps,
    maxForwardMps = maxForwardMps,
    allowForward = allowForward,
)
