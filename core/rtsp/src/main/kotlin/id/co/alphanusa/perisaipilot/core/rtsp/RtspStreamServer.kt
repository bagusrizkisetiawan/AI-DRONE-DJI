package id.co.alphanusa.perisaipilot.core.rtsp

import kotlinx.coroutines.flow.StateFlow

/**
 * Server RTSP yang berjalan DI PONSEL: klien eksternal (VLC, ffmpeg, OpenCV,
 * AI Python) membuka `rtsp://user:pass@<ip-ponsel>:<port>/<path>`.
 *
 * Dua implementasi: server bawaan DJI MSDK (drone sungguhan) dan
 * [LocalRtspServer] (simulator).
 */
interface RtspStreamServer {
    val state: StateFlow<RtspServerState>

    fun start(config: RtspConfig)

    fun stop()
}

data class RtspConfig(
    val port: Int = DEFAULT_PORT,
    val username: String = "perisai",
    val password: String = "perisai",
    val path: String = "live",
) {
    val requiresAuth: Boolean get() = username.isNotEmpty()

    /** URL lengkap untuk [host], termasuk kredensial bila ada. */
    fun url(host: String, pathOverride: String = path): String {
        val auth = if (requiresAuth) "$username:$password@" else ""
        return "rtsp://$auth$host:$port/${pathOverride.trimStart('/')}"
    }

    companion object {
        /** Port yang juga direkomendasikan DJI untuk RTSP MSDK. */
        const val DEFAULT_PORT = 8554
    }
}

sealed interface RtspServerState {
    data object Stopped : RtspServerState

    data object Starting : RtspServerState

    data class Running(
        /** Satu URL per alamat IPv4 ponsel (WiFi, hotspot, ...). */
        val urls: List<String>,
        /** Jumlah klien yang sedang menerima video (-1 = tidak diketahui). */
        val clients: Int,
        /** Ringkasan video, mis. "640x360 · 15 fps · H.264". */
        val videoInfo: String? = null,
    ) : RtspServerState

    data class Error(val message: String) : RtspServerState
}
