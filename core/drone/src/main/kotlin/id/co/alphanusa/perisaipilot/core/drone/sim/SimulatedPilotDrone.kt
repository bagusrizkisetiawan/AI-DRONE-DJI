package id.co.alphanusa.perisaipilot.core.drone.sim

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import id.co.alphanusa.perisaipilot.core.aipilot.BoundingBox
import id.co.alphanusa.perisaipilot.core.aipilot.Detection
import id.co.alphanusa.perisaipilot.core.aipilot.DetectionFrame
import id.co.alphanusa.perisaipilot.core.aipilot.DetectionSource
import id.co.alphanusa.perisaipilot.core.aipilot.LABEL_PERSON
import id.co.alphanusa.perisaipilot.core.aipilot.StickCommand
import id.co.alphanusa.perisaipilot.core.aipilot.StickLimits
import id.co.alphanusa.perisaipilot.core.drone.DroneActionException
import id.co.alphanusa.perisaipilot.core.drone.PilotDrone
import id.co.alphanusa.perisaipilot.core.drone.VideoFrame
import id.co.alphanusa.perisaipilot.core.drone.VirtualStickStatus
import id.co.alphanusa.perisaipilot.core.model.Attitude
import id.co.alphanusa.perisaipilot.core.model.BatteryInfo
import id.co.alphanusa.perisaipilot.core.model.DroneConnectionState
import id.co.alphanusa.perisaipilot.core.model.DroneDevice
import id.co.alphanusa.perisaipilot.core.model.DroneLinkMode
import id.co.alphanusa.perisaipilot.core.model.DroneTelemetry
import id.co.alphanusa.perisaipilot.core.model.GpsPosition
import id.co.alphanusa.perisaipilot.core.model.SignalInfo
import id.co.alphanusa.perisaipilot.core.rtsp.LocalRtspServer
import id.co.alphanusa.perisaipilot.core.rtsp.RtspServerState
import id.co.alphanusa.perisaipilot.core.rtsp.RtspStreamServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Drone virtual untuk menguji seluruh alur TANPA drone: video (preview + RTSP),
 * deteksi orang, kunci target, dan Virtual Stick — dengan aturan yang sama
 * seperti drone sungguhan (perintah hanya jalan saat Virtual Stick aktif,
 * watchdog hover 500 ms).
 *
 * Deteksi diambil dari posisi orang virtual (ground truth) dengan derau dan
 * sesekali hilang, supaya tracker dan aturan TARGET_LOST ikut teruji.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class SimulatedPilotDrone(
    private val random: Random = Random(System.currentTimeMillis()),
) : PilotDrone {
    override val mode: DroneLinkMode = DroneLinkMode.SIMULATION

    private val world = SimWorld()
    private val renderer = SimRenderer(world)

    private val _connection = MutableStateFlow<DroneConnectionState>(DroneConnectionState.Disconnected)
    override val connection: StateFlow<DroneConnectionState> = _connection.asStateFlow()

    private val _telemetry = MutableStateFlow(DroneTelemetry.EMPTY)
    override val telemetry: StateFlow<DroneTelemetry> = _telemetry.asStateFlow()

    private val _virtualStick = MutableStateFlow(VirtualStickStatus())
    override val virtualStick: StateFlow<VirtualStickStatus> = _virtualStick.asStateFlow()

    private val _frames = MutableSharedFlow<VideoFrame>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val frames: SharedFlow<VideoFrame> = _frames

    private val _detections = MutableSharedFlow<DetectionFrame>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val groundTruth: DetectionSource = object : DetectionSource {
        override val detections: Flow<DetectionFrame> = _detections
    }

    private val rtsp = LocalRtspServer(fps = FPS)
    override val streamServer: RtspStreamServer = rtsp

    private val previewLock = Any()
    private val previews = LinkedHashMap<Surface, Rect>()

    @Volatile private var command = StickCommand.HOVER

    @Volatile private var lastCommandAtMs = 0L

    private var lastFrameEmitMs = 0L
    private var job: Job? = null

    override fun start(scope: CoroutineScope) {
        stop()
        _connection.value = DroneConnectionState.Connected(DroneDevice(model = "PERISAI SIM-1", serialNumber = "SIM-0001", firmwareVersion = "sim"))
        job = scope.launch(Dispatchers.Default) { loop() }
    }

    override fun stop() {
        job?.cancel()
        job = null
        rtsp.stop()
        _connection.value = DroneConnectionState.Disconnected
        _virtualStick.value = VirtualStickStatus()
    }

    private suspend fun CoroutineScope.loop() {
        val periodMs = 1_000L / FPS
        var previous = SystemClock.elapsedRealtime()
        while (isActive) {
            val started = SystemClock.elapsedRealtime()
            val dt = ((started - previous) / 1_000f).coerceIn(0f, 0.2f)
            previous = started

            world.step(dt, activeCommand(started))
            renderer.render()
            drawPreviews(renderer.bitmap)
            if (rtsp.state.value is RtspServerState.Running) rtsp.pushFrame(renderer.bitmap)
            emitFrameIfWanted(started)
            emitDetections()
            publishTelemetry()

            val elapsed = SystemClock.elapsedRealtime() - started
            delay((periodMs - elapsed).coerceAtLeast(1L))
        }
    }

    /** Sama seperti DJI: perintah hanya berlaku saat Virtual Stick aktif dan belum basi. */
    private fun activeCommand(now: Long): StickCommand {
        if (!_virtualStick.value.enabled) return StickCommand.HOVER
        if (now - lastCommandAtMs > COMMAND_TIMEOUT_MS) return StickCommand.HOVER
        return command
    }

    private fun drawPreviews(frame: Bitmap) {
        synchronized(previewLock) {
            val dead = ArrayList<Surface>()
            for ((surface, size) in previews) {
                if (!surface.isValid) {
                    dead += surface
                    continue
                }
                runCatching {
                    val canvas = surface.lockCanvas(null)
                    try {
                        canvas.drawColor(android.graphics.Color.BLACK)
                        canvas.drawBitmap(frame, null, fitCenter(frame, size), null)
                    } finally {
                        surface.unlockCanvasAndPost(canvas)
                    }
                }.onFailure { Log.d(TAG, "Preview dilewati: ${it.message}") }
            }
            dead.forEach(previews::remove)
        }
    }

    private fun fitCenter(frame: Bitmap, target: Rect): Rect {
        val scale = minOf(target.width() / frame.width.toFloat(), target.height() / frame.height.toFloat())
        val w = (frame.width * scale).toInt()
        val h = (frame.height * scale).toInt()
        val left = (target.width() - w) / 2
        val top = (target.height() - h) / 2
        return Rect(left, top, left + w, top + h)
    }

    private fun emitFrameIfWanted(now: Long) {
        if (_frames.subscriptionCount.value == 0) return
        if (now - lastFrameEmitMs < FRAME_INTERVAL_MS) return
        lastFrameEmitMs = now
        val copy = renderer.bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return
        _frames.tryEmit(VideoFrame.Rgba(copy, System.currentTimeMillis()))
    }

    private fun emitDetections() {
        val detections = world.people.mapNotNull { person ->
            if (random.nextFloat() < MISS_PROBABILITY) return@mapNotNull null
            val box = world.personBox(person) ?: return@mapNotNull null
            Detection(jitter(box), confidence = 0.8f + random.nextFloat() * 0.18f, label = LABEL_PERSON)
        }
        _detections.tryEmit(DetectionFrame(System.currentTimeMillis(), detections))
    }

    private fun jitter(box: BoundingBox): BoundingBox {
        fun n() = (random.nextFloat() - 0.5f) * 2f * JITTER
        return BoundingBox(box.left + n(), box.top + n(), box.right + n(), box.bottom + n()).clamped()
    }

    private fun publishTelemetry() {
        val lat = SimWorld.ORIGIN_LAT + world.y / METERS_PER_DEGREE
        val lon = SimWorld.ORIGIN_LON + world.x / (METERS_PER_DEGREE * cos(Math.toRadians(SimWorld.ORIGIN_LAT)))
        val battery = world.battery.toInt()
        _telemetry.value = DroneTelemetry(
            attitude = Attitude(
                pitch = -world.forwardVel * TILT_PER_MPS,
                roll = world.rightVel * TILT_PER_MPS,
                yaw = world.yawDeg,
            ),
            position = GpsPosition(lat, lon, world.altitude, satelliteCount = 18),
            battery = BatteryInfo(battery, voltage = 15.2f, temperatureC = 31f, remainingFlightTimeSec = battery * 18),
            signal = SignalInfo(remoteControllerPercent = 100, videoLinkPercent = 100, gpsQuality = 5, linked = true),
            flightStatus = world.status,
            horizontalSpeedMps = sqrt(world.forwardVel * world.forwardVel + world.rightVel * world.rightVel),
            verticalSpeedMps = world.verticalVel,
            homeDistanceM = sqrt(world.x * world.x + (world.y - START_Y) * (world.y - START_Y)),
        )
    }

    override suspend fun send(command: StickCommand) {
        if (!_virtualStick.value.enabled) return
        this.command = command.clamped(StickLimits.PROTOTYPE)
        lastCommandAtMs = SystemClock.elapsedRealtime()
    }

    override fun attachPreview(surface: Surface, width: Int, height: Int) {
        synchronized(previewLock) { previews[surface] = Rect(0, 0, width, height) }
    }

    override fun detachPreview(surface: Surface) {
        // Menunggu gambar yang sedang berjalan selesai — surfaceDestroyed tidak boleh
        // kembali sebelum surface berhenti dipakai.
        synchronized(previewLock) { previews.remove(surface) }
    }

    override suspend fun takeOff(): Result<Unit> =
        if (world.takeOff()) Result.success(Unit) else Result.failure(DroneActionException("Drone tidak di darat"))

    override suspend fun land(): Result<Unit> {
        if (!world.land()) return Result.failure(DroneActionException("Drone tidak sedang terbang"))
        // Sama seperti DJI: auto landing mengambil alih dari Virtual Stick.
        command = StickCommand.HOVER
        return Result.success(Unit)
    }

    override suspend fun enableVirtualStick(): Result<Unit> {
        _virtualStick.value = VirtualStickStatus(enabled = true, authority = "MSDK")
        return Result.success(Unit)
    }

    override suspend fun disableVirtualStick(): Result<Unit> {
        command = StickCommand.HOVER
        _virtualStick.value = VirtualStickStatus(enabled = false, authority = "RC")
        return Result.success(Unit)
    }

    private companion object {
        const val TAG = "SimulatedPilotDrone"
        const val FPS = 15
        const val FRAME_INTERVAL_MS = 100L
        const val COMMAND_TIMEOUT_MS = 500L
        const val MISS_PROBABILITY = 0.04f
        const val JITTER = 0.004f
        const val TILT_PER_MPS = 6f
        const val METERS_PER_DEGREE = 111_320.0
        const val START_Y = -9f
    }
}
