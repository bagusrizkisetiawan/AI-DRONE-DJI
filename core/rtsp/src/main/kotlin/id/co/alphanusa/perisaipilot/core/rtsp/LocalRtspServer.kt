package id.co.alphanusa.perisaipilot.core.rtsp

import android.graphics.Bitmap
import android.util.Log
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.AnnexB
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.Base64
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.H264RtpPayloads
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.RtpPacket
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.RtpTransport
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.RtspInput
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.RtspRequest
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.RtspResponse
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.Sdp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Server RTSP minimal di ponsel untuk mode simulasi.
 *
 * - Video: [pushFrame] → [H264SurfaceEncoder] → NAL → RTP (RFC 6184, FU-A).
 * - Transport: TCP interleaved (disarankan untuk OpenCV/ffmpeg:
 *   `rtsp_transport=tcp`) dan UDP unicast.
 * - Autentikasi: Basic, sama seperti URL `rtsp://user:pass@ip:port/path`.
 *
 * Tiap klien punya antrean kirim sendiri; klien lambat kehilangan frame
 * sampai IDR berikutnya, tidak memperlambat encoder maupun klien lain.
 */
class LocalRtspServer(
    private val fps: Int = 15,
    private val bitrate: Int = 1_500_000,
) : RtspStreamServer {
    private val _state = MutableStateFlow<RtspServerState>(RtspServerState.Stopped)
    override val state: StateFlow<RtspServerState> = _state.asStateFlow()

    private val sessions = CopyOnWriteArrayList<ClientSession>()
    private val encoderLock = Any()

    @Volatile private var config = RtspConfig()

    @Volatile private var serverSocket: ServerSocket? = null

    @Volatile private var encoder: H264SurfaceEncoder? = null

    override fun start(config: RtspConfig) {
        stop()
        this.config = config
        _state.value = RtspServerState.Starting
        val socket = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(config.port))
            }
        } catch (e: IOException) {
            _state.value = RtspServerState.Error("Port ${config.port} tidak bisa dibuka: ${e.message}")
            return
        }
        serverSocket = socket
        thread(name = "rtsp-accept", isDaemon = true) { acceptLoop(socket) }
        publishRunning()
    }

    override fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        sessions.forEach { it.close() }
        sessions.clear()
        synchronized(encoderLock) {
            encoder?.release()
            encoder = null
        }
        _state.value = RtspServerState.Stopped
    }

    /** Kirim satu frame video. Diabaikan bila server tidak berjalan. */
    fun pushFrame(bitmap: Bitmap) {
        if (serverSocket == null) return
        val active = synchronized(encoderLock) {
            val current = encoder
            val width = bitmap.width and 1.inv()
            val height = bitmap.height and 1.inv()
            if (current == null || current.width != width || current.height != height) {
                current?.release()
                encoder = runCatching { H264SurfaceEncoder(width, height, fps, bitrate, ::onAccessUnit) }
                    .onFailure { _state.value = RtspServerState.Error("Encoder H.264 gagal: ${it.message}") }
                    .getOrNull()
                publishRunning()
            }
            encoder
        }
        active?.encode(bitmap)
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (e: IOException) {
                break
            }
            val session = ClientSession(client)
            sessions += session
            thread(name = "rtsp-client", isDaemon = true) {
                try {
                    session.serve()
                } catch (e: IOException) {
                    Log.d(TAG, "Klien terputus: ${e.message}")
                } finally {
                    session.close()
                    sessions.remove(session)
                    publishRunning()
                }
            }
        }
    }

    private fun onAccessUnit(nals: List<ByteArray>, presentationUs: Long, keyFrame: Boolean) {
        val playing = sessions.filter { it.playing }
        if (playing.isEmpty()) return
        val current = encoder ?: return
        val units = ArrayList<ByteArray>(nals.size + 2)
        val hasParameterSets = nals.any { AnnexB.nalType(it) == AnnexB.NAL_SPS }
        if (keyFrame && !hasParameterSets) {
            current.sps?.let(units::add)
            current.pps?.let(units::add)
        }
        nals.filterTo(units) { AnnexB.nalType(it) != AnnexB.NAL_AUD }
        val rtpTimestamp = (presentationUs * 90 / 1_000) and 0xFFFFFFFFL
        playing.forEach { it.sendAccessUnit(units, rtpTimestamp, keyFrame) }
    }

    private fun publishRunning() {
        if (serverSocket == null) return
        val hosts = NetworkAddresses.localIpv4().ifEmpty { listOf("<ip-ponsel>") }
        val current = encoder
        _state.value = RtspServerState.Running(
            urls = hosts.map { config.url(it) },
            clients = sessions.count { it.playing },
            videoInfo = current?.let { "${it.width}x${it.height} · $fps fps · H.264" },
        )
    }

    private inner class ClientSession(private val socket: Socket) {
        @Volatile var playing = false
            private set

        private val output: OutputStream = socket.getOutputStream()
        private val sessionId = Random.nextLong(0x1000_0000L, 0x7FFF_FFFFL).toString(16)
        private val ssrc = Random.nextInt()
        private var sequence = Random.nextInt(0, 0xFFFF)
        private var transport: RtpTransport? = null
        private var udpSocket: DatagramSocket? = null
        private val queue = ArrayBlockingQueue<ByteArray>(QUEUE_CAPACITY)

        @Volatile private var waitingForKeyFrame = true

        @Volatile private var closed = false

        fun serve() {
            socket.tcpNoDelay = true
            val input = RtspInput(socket.getInputStream())
            while (!closed) {
                val message = input.read() ?: return
                if (message is RtspInput.Message.Request) handle(message.request)
            }
        }

        private fun handle(request: RtspRequest) {
            val needsAuth = request.method in setOf("DESCRIBE", "SETUP", "PLAY")
            if (needsAuth && !authorized(request)) {
                reply(401, "Unauthorized", request, listOf("WWW-Authenticate" to "Basic realm=\"PERISAI\""))
                return
            }
            when (request.method) {
                "OPTIONS" -> reply(
                    200,
                    "OK",
                    request,
                    listOf("Public" to "OPTIONS, DESCRIBE, SETUP, PLAY, TEARDOWN, GET_PARAMETER, SET_PARAMETER"),
                )
                "DESCRIBE" -> describe(request)
                "SETUP" -> setup(request)
                "PLAY" -> play(request)
                "TEARDOWN" -> {
                    reply(200, "OK", request, listOf("Session" to sessionId))
                    close()
                }
                "GET_PARAMETER", "SET_PARAMETER" -> reply(200, "OK", request, listOf("Session" to sessionId))
                else -> reply(501, "Not Implemented", request)
            }
        }

        private fun authorized(request: RtspRequest): Boolean {
            val current = config
            if (!current.requiresAuth) return true
            val expected = "Basic " + Base64.encode("${current.username}:${current.password}".toByteArray())
            return request.header("authorization")?.trim() == expected
        }

        private fun describe(request: RtspRequest) {
            // Encoder dibuat saat frame pertama masuk; tunggu sebentar SPS/PPS-nya.
            val deadline = System.currentTimeMillis() + PARAMETER_SET_WAIT_MS
            var sps: ByteArray? = null
            var pps: ByteArray? = null
            while (System.currentTimeMillis() < deadline) {
                sps = encoder?.sps
                pps = encoder?.pps
                if (sps != null && pps != null) break
                Thread.sleep(50)
            }
            if (sps == null || pps == null) {
                reply(503, "Service Unavailable", request)
                return
            }
            val serverIp = socket.localAddress?.hostAddress ?: "0.0.0.0"
            val sdp = Sdp.h264(System.currentTimeMillis(), serverIp, sps, pps, PAYLOAD_TYPE)
            val base = request.uri.trimEnd('/') + "/"
            reply(200, "OK", request, listOf("Content-Base" to base, "Content-Type" to "application/sdp"), sdp)
        }

        private fun setup(request: RtspRequest) {
            val requested = RtpTransport.parse(request.header("transport"))
            if (requested == null) {
                reply(461, "Unsupported Transport", request)
                return
            }
            transport = requested
            val transportHeader = when (requested) {
                is RtpTransport.Tcp -> "RTP/AVP/TCP;unicast;interleaved=${requested.rtpChannel}-${requested.rtcpChannel}"
                is RtpTransport.Udp -> {
                    val udp = DatagramSocket().also { udpSocket = it }
                    "RTP/AVP;unicast;client_port=${requested.clientRtpPort}-${requested.clientRtcpPort};" +
                        "server_port=${udp.localPort}-${udp.localPort + 1}"
                }
            }
            reply(
                200,
                "OK",
                request,
                listOf("Transport" to "$transportHeader;ssrc=%08X".format(ssrc), "Session" to "$sessionId;timeout=60"),
            )
        }

        private fun play(request: RtspRequest) {
            if (transport == null) {
                reply(455, "Method Not Valid in This State", request)
                return
            }
            reply(
                200,
                "OK",
                request,
                listOf("Session" to sessionId, "Range" to "npt=0.000-", "RTP-Info" to "url=${request.uri.trimEnd('/')}/${Sdp.TRACK_ID};seq=$sequence"),
            )
            waitingForKeyFrame = true
            playing = true
            thread(name = "rtsp-sender", isDaemon = true) { sendLoop() }
            encoder?.requestKeyFrame()
            publishRunning()
        }

        /** Dipanggil dari thread encoder; tidak pernah memblokir. */
        fun sendAccessUnit(nals: List<ByteArray>, timestamp: Long, keyFrame: Boolean) {
            if (waitingForKeyFrame && !keyFrame) return
            val packets = ArrayList<ByteArray>()
            nals.forEachIndexed { nalIndex, nal ->
                val payloads = H264RtpPayloads.fragment(nal, MAX_RTP_PAYLOAD)
                payloads.forEachIndexed { payloadIndex, payload ->
                    val marker = nalIndex == nals.lastIndex && payloadIndex == payloads.lastIndex
                    packets += RtpPacket.build(payload, PAYLOAD_TYPE, sequence, timestamp, ssrc, marker)
                    sequence = (sequence + 1) and 0xFFFF
                }
            }
            if (queue.remainingCapacity() < packets.size) {
                // Klien tidak sanggup mengikuti: buang sampai IDR berikutnya agar decoder tidak rusak.
                waitingForKeyFrame = true
                encoder?.requestKeyFrame()
                return
            }
            waitingForKeyFrame = false
            packets.forEach { queue.offer(it) }
        }

        private fun sendLoop() {
            val clientAddress: InetAddress = socket.inetAddress
            try {
                while (!closed) {
                    val packet = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    when (val current = transport) {
                        is RtpTransport.Tcp -> synchronized(output) {
                            output.write('$'.code)
                            output.write(current.rtpChannel)
                            output.write(packet.size shr 8)
                            output.write(packet.size and 0xFF)
                            output.write(packet)
                            output.flush()
                        }
                        is RtpTransport.Udp -> udpSocket?.send(
                            DatagramPacket(packet, packet.size, clientAddress, current.clientRtpPort),
                        )
                        null -> Unit
                    }
                }
            } catch (e: IOException) {
                close()
            }
        }

        private fun reply(
            status: Int,
            reason: String,
            request: RtspRequest,
            headers: List<Pair<String, String>> = emptyList(),
            body: String? = null,
        ) {
            val bytes = RtspResponse.build(status, reason, request.cseq, headers, body)
            synchronized(output) {
                output.write(bytes)
                output.flush()
            }
        }

        fun close() {
            if (closed) return
            closed = true
            playing = false
            queue.clear()
            runCatching { udpSocket?.close() }
            runCatching { socket.close() }
        }
    }

    private companion object {
        const val TAG = "LocalRtspServer"
        const val PAYLOAD_TYPE = 96

        /** MTU 1500 - IP/UDP/RTP header, dengan sedikit ruang. */
        const val MAX_RTP_PAYLOAD = 1_400
        const val QUEUE_CAPACITY = 2_048
        const val PARAMETER_SET_WAIT_MS = 3_000L
    }
}
