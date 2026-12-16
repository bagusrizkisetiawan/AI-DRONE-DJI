package id.co.alphanusa.perisaipilot.core.drone.dji

import android.os.Handler
import android.os.Looper
import dji.sdk.keyvalue.value.common.ComponentIndexType
import dji.v5.common.callback.CommonCallbacks
import dji.v5.common.error.IDJIError
import dji.v5.manager.datacenter.MediaDataCenter
import dji.v5.manager.datacenter.livestream.LiveStreamSettings
import dji.v5.manager.datacenter.livestream.LiveStreamStatus
import dji.v5.manager.datacenter.livestream.LiveStreamStatusListener
import dji.v5.manager.datacenter.livestream.LiveStreamType
import dji.v5.manager.datacenter.livestream.StreamQuality
import dji.v5.manager.datacenter.livestream.settings.RtspSettings
import id.co.alphanusa.perisaipilot.core.rtsp.NetworkAddresses
import id.co.alphanusa.perisaipilot.core.rtsp.RtspConfig
import id.co.alphanusa.perisaipilot.core.rtsp.RtspServerState
import id.co.alphanusa.perisaipilot.core.rtsp.RtspStreamServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Server RTSP bawaan DJI MSDK (ILiveStreamManager, tipe RTSP): MSDK sendiri
 * yang membuka server di ponsel dan meneruskan H.264 dari drone tanpa
 * decode-encode ulang.
 *
 * Path-nya ditentukan MSDK: `rtsp://user:pass@<ip-ponsel>:<port>/streaming/live/1`.
 */
internal class DjiRtspStreamServer : RtspStreamServer {
    private val _state = MutableStateFlow<RtspServerState>(RtspServerState.Stopped)
    override val state: StateFlow<RtspServerState> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var config = RtspConfig()

    @Volatile private var listening = false

    private val statusListener = object : LiveStreamStatusListener {
        override fun onLiveStreamStatusUpdate(status: LiveStreamStatus?) {
            if (status == null || _state.value is RtspServerState.Stopped) return
            if (!status.isStreaming) return
            val resolution = status.resolution?.let { "${it.width}x${it.height}" }
            _state.value = RtspServerState.Running(
                urls = urls(),
                clients = -1,
                videoInfo = listOfNotNull(resolution, "${status.fps} fps", "${status.vbps / 1000} kbps").joinToString(" · "),
            )
        }

        override fun onError(error: IDJIError?) {
            if (_state.value is RtspServerState.Stopped) return
            _state.value = RtspServerState.Error(describe(error))
        }
    }

    override fun start(config: RtspConfig) {
        if (!DjiSdk.isRegistered) {
            _state.value = RtspServerState.Error("DJI SDK belum terdaftar")
            return
        }
        this.config = config
        _state.value = RtspServerState.Starting
        main.post {
            val manager = MediaDataCenter.getInstance().liveStreamManager
            if (!listening) {
                manager.addLiveStreamStatusListener(statusListener)
                listening = true
            }
            manager.setCameraIndex(ComponentIndexType.LEFT_OR_MAIN)
            manager.setLiveStreamQuality(StreamQuality.HD)
            manager.setLiveStreamSettings(
                LiveStreamSettings.Builder()
                    .setLiveStreamType(LiveStreamType.RTSP)
                    .setRtspSettings(
                        RtspSettings.Builder()
                            .setUserName(config.username)
                            .setPassWord(config.password)
                            .setPort(config.port)
                            .build(),
                    )
                    .build(),
            )
            manager.startStream(
                object : CommonCallbacks.CompletionCallback {
                    override fun onSuccess() {
                        _state.value = RtspServerState.Running(urls = urls(), clients = -1)
                    }

                    override fun onFailure(error: IDJIError) {
                        _state.value = RtspServerState.Error(describe(error))
                    }
                },
            )
        }
    }

    override fun stop() {
        _state.value = RtspServerState.Stopped
        if (!DjiSdk.isRegistered) return
        main.post {
            val manager = MediaDataCenter.getInstance().liveStreamManager
            if (listening) {
                manager.removeLiveStreamStatusListener(statusListener)
                listening = false
            }
            if (manager.isStreaming) manager.stopStream(noopCallback)
        }
    }

    private fun urls(): List<String> =
        NetworkAddresses.localIpv4().ifEmpty { listOf("<ip-ponsel>") }.map { config.url(it, DJI_PATH) }

    private fun describe(error: IDJIError?): String =
        "RTSP DJI gagal: " + (error?.description()?.takeIf { it.isNotBlank() } ?: error?.errorCode() ?: "tidak diketahui")

    private companion object {
        const val DJI_PATH = "streaming/live/1"
    }
}
