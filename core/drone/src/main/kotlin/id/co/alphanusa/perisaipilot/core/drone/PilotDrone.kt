package id.co.alphanusa.perisaipilot.core.drone

import android.graphics.Bitmap
import android.view.Surface
import id.co.alphanusa.perisaipilot.core.aipilot.DetectionSource
import id.co.alphanusa.perisaipilot.core.aipilot.FlightCommandSink
import id.co.alphanusa.perisaipilot.core.drone.hardware.BodySpeed
import id.co.alphanusa.perisaipilot.core.drone.hardware.RcSticks
import id.co.alphanusa.perisaipilot.core.model.DroneConnectionState
import id.co.alphanusa.perisaipilot.core.model.DroneLinkMode
import id.co.alphanusa.perisaipilot.core.model.DroneTelemetry
import id.co.alphanusa.perisaipilot.core.rtsp.RtspStreamServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Drone yang bisa dikendalikan AI PERISAI PILOT. Satu kontrak untuk drone DJI
 * sungguhan dan simulator, supaya UI, AI, dan RTSP tidak tahu sedang memakai yang mana.
 *
 * Perintah gerak masuk lewat [FlightCommandSink.send] dan HANYA dijalankan saat
 * Virtual Stick aktif. Implementasi wajib punya watchdog: bila aliran perintah
 * berhenti, drone kembali hover.
 */
interface PilotDrone : FlightCommandSink {
    val mode: DroneLinkMode
    val connection: StateFlow<DroneConnectionState>
    val telemetry: StateFlow<DroneTelemetry>
    val virtualStick: StateFlow<VirtualStickStatus>

    /**
     * Frame video mentah untuk detektor on-device. Hanya diproduksi selama ada
     * kolektor, dengan laju dibatasi (±10 fps) supaya tidak membebani decoder.
     */
    val frames: SharedFlow<VideoFrame>

    /** Deteksi "kebenaran" dari simulator; null pada drone sungguhan. */
    val groundTruth: DetectionSource?

    /** Server RTSP di ponsel untuk video drone ini. */
    val streamServer: RtspStreamServer

    /** Tampilkan video langsung ke [surface] (SurfaceView preview). */
    fun attachPreview(surface: Surface, width: Int, height: Int)

    fun detachPreview(surface: Surface)

    suspend fun takeOff(): Result<Unit>

    suspend fun land(): Result<Unit>

    /** Ambil alih kendali dari RC ke aplikasi (Virtual Stick). */
    suspend fun enableVirtualStick(): Result<Unit>

    /** Kembalikan kendali ke RC. */
    suspend fun disableVirtualStick(): Result<Unit>

    fun start(scope: CoroutineScope)

    fun stop()
}

data class VirtualStickStatus(
    val enabled: Boolean = false,
    /** Pemegang kendali saat ini: "RC", "MSDK", ... */
    val authority: String = "RC",
    /** Alasan perubahan kendali terakhir dari firmware (mis. operator menggerakkan stik RC). */
    val lastChangeReason: String? = null,
)

/** Frame video mentah. Pemilik data adalah penerima (sudah disalin oleh produsen). */
sealed interface VideoFrame {
    val width: Int
    val height: Int
    val timestampMs: Long

    class Nv21(
        val data: ByteArray,
        override val width: Int,
        override val height: Int,
        override val timestampMs: Long,
    ) : VideoFrame

    class Rgba(
        val bitmap: Bitmap,
        override val timestampMs: Long,
    ) : VideoFrame {
        override val width: Int get() = bitmap.width
        override val height: Int get() = bitmap.height
    }
}

/** Kemampuan tambahan drone yang punya simulator bawaan vendor (DJI Simulator). */
interface VendorSimulatorControl {
    val vendorSimulatorEnabled: StateFlow<Boolean>

    suspend fun setVendorSimulatorEnabled(enabled: Boolean): Result<Unit>

    /**
     * Baca ulang status DJI Simulator langsung dari drone (mis. setelah drone dinyalakan ulang)
     * dan perbarui [vendorSimulatorEnabled]. Dipakai sebagai syarat tes arah maju.
     */
    fun refreshVendorSimulatorEnabled(): Boolean
}

/** Data mentah untuk panel Cek Perangkat. Hanya drone asli yang menyediakannya. */
interface HardwareProbe {
    /** Posisi stik RC, atau null kalau RC tidak tersambung atau belum terbaca. */
    val rcSticks: StateFlow<RcSticks?>

    /** Kecepatan relatif terhadap badan drone (maju dan ke kanan), atau null kalau belum ada telemetri. */
    val bodySpeed: StateFlow<BodySpeed?>
}

class DroneActionException(message: String) : Exception(message)
