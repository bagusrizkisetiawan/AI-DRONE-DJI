package id.co.alphanusa.perisaipilot.core.remote

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread

/** Alamat server WebSocket untuk AI laptop: `ws://<ip-ponsel>:<port><path>?token=<token>`. */
data class RemoteConfig(
    val port: Int = DEFAULT_PORT,
    val token: String,
    val path: String = DEFAULT_PATH,
) {
    fun url(host: String): String = "ws://$host:$port$path?token=$token"

    companion object {
        const val DEFAULT_PORT = 8765
        const val DEFAULT_PATH = "/pilot"

        /** Tanpa 0/O/1/I supaya mudah dibaca dari layar dan diketik di laptop. */
        private const val TOKEN_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val random = SecureRandom()

        fun newToken(length: Int = 6): String = buildString {
            repeat(length) { append(TOKEN_ALPHABET[random.nextInt(TOKEN_ALPHABET.length)]) }
        }

        fun isValidToken(token: String): Boolean = token.length in 4..64 && token.all { it.isLetterOrDigit() }
    }
}

sealed interface RemoteServerState {
    data object Stopped : RemoteServerState

    data object Starting : RemoteServerState

    data class Running(
        /** Satu URL per alamat IPv4 ponsel. */
        val urls: List<String>,
        val token: String,
        /** Alamat AI yang sedang tersambung, null bila belum ada. */
        val client: String?,
    ) : RemoteServerState

    data class Error(val message: String) : RemoteServerState
}

/** Sambungan ke AI laptop dari sudut pandang [RemotePilot]. */
interface RemoteLink {
    val connected: StateFlow<Boolean>
    val messages: SharedFlow<AiMessage>

    /** Kirim ke AI yang tersambung; diam saja bila tidak ada. */
    fun send(message: AppMessage)

    /** Tutup sambungan AI yang sedang tersambung dengan [code] dan [reason]. */
    fun reject(code: Int, reason: String)
}

/**
 * Server WebSocket di ponsel. Aturannya:
 * - Hanya klien dengan path dan token yang benar yang diterima (selain itu ditutup 4401).
 * - Hanya SATU AI boleh tersambung; klien berikutnya ditutup 4409.
 * - Koneksi yang diam lebih dari [LOST_TIMEOUT_S] detik (tidak menjawab ping) diputus.
 *
 * Server tidak memutuskan apa pun soal gerak drone; itu tugas [RemotePilot].
 */
class RemoteControlServer(
    /** Alamat IPv4 ponsel untuk URL yang ditampilkan ke operator. */
    private val hosts: () -> List<String>,
) : RemoteLink {
    private val _state = MutableStateFlow<RemoteServerState>(RemoteServerState.Stopped)
    val state: StateFlow<RemoteServerState> = _state.asStateFlow()

    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()

    // Yang penting hanya pesan terbaru; bila kolektor tertinggal, pesan lama dibuang.
    private val _messages = MutableSharedFlow<AiMessage>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val messages: SharedFlow<AiMessage> = _messages.asSharedFlow()

    @Volatile private var currentServer: Server? = null

    /** Mulai (atau mulai ulang dengan [config] baru). AI yang tersambung akan terputus. */
    @Synchronized
    fun start(config: RemoteConfig) {
        val old = currentServer
        val next = Server(config)
        currentServer = next
        _connected.value = false
        _state.value = RemoteServerState.Starting
        // Server lama ditutup dulu supaya port-nya bebas, di thread sendiri agar UI tidak tertahan.
        thread(name = "remote-ws-start", isDaemon = true) {
            old?.shutdown()
            next.start()
        }
    }

    @Synchronized
    fun stop() {
        val old = currentServer ?: return
        currentServer = null
        _connected.value = false
        _state.value = RemoteServerState.Stopped
        thread(name = "remote-ws-stop", isDaemon = true) { old.shutdown() }
    }

    override fun send(message: AppMessage) {
        currentServer?.sendText(RemoteProtocol.encode(message))
    }

    override fun reject(code: Int, reason: String) {
        currentServer?.closeActive(code, reason)
    }

    private inner class Server(private val config: RemoteConfig) : WebSocketServer(InetSocketAddress(config.port)) {
        @Volatile private var active: WebSocket? = null

        init {
            isReuseAddr = true
            connectionLostTimeout = LOST_TIMEOUT_S
        }

        private val current: Boolean get() = currentServer === this

        override fun onStart() {
            if (current) publishRunning(client = null)
        }

        override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
            if (!config.authorizes(handshake.resourceDescriptor)) {
                conn.close(CLOSE_UNAUTHORIZED, "token atau path salah")
                return
            }
            synchronized(this) {
                val existing = active
                if (existing != null && existing.isOpen) {
                    conn.close(CLOSE_BUSY, "sudah ada AI lain yang tersambung")
                    return
                }
                active = conn
            }
            if (!current) return
            publishRunning(client = conn.remoteSocketAddress?.address?.hostAddress ?: "?")
            _connected.value = true
        }

        override fun onClose(conn: WebSocket, code: Int, reason: String?, remote: Boolean) {
            val wasActive = synchronized(this) {
                (active === conn).also { if (it) active = null }
            }
            if (wasActive && current) {
                _connected.value = false
                publishRunning(client = null)
            }
        }

        override fun onMessage(conn: WebSocket, message: String) {
            if (conn !== active || !current) return
            RemoteProtocol.decode(message)?.let { _messages.tryEmit(it) }
        }

        override fun onError(conn: WebSocket?, ex: Exception) {
            // conn == null → galat server (mis. port dipakai aplikasi lain), bukan galat satu klien.
            if (conn == null && current) {
                _connected.value = false
                _state.value = RemoteServerState.Error("Server AI gagal di port ${config.port}: ${ex.message ?: ex.javaClass.simpleName}")
            }
        }

        fun sendText(text: String) {
            val conn = active ?: return
            if (conn.isOpen) runCatching { conn.send(text) }
        }

        fun closeActive(code: Int, reason: String) {
            val conn = active ?: return
            runCatching { conn.close(code, reason) }
        }

        fun shutdown() {
            runCatching { stop(STOP_TIMEOUT_MS) }
        }

        private fun publishRunning(client: String?) {
            _state.value = RemoteServerState.Running(
                urls = hosts().map(config::url),
                token = config.token,
                client = client,
            )
        }
    }

    companion object {
        /** Token/path salah. */
        const val CLOSE_UNAUTHORIZED = 4401

        /** Sudah ada AI lain yang tersambung. */
        const val CLOSE_BUSY = 4409

        /** Versi protokol AI berbeda dengan aplikasi. */
        const val CLOSE_PROTOCOL = 4426

        private const val LOST_TIMEOUT_S = 3
        private const val STOP_TIMEOUT_MS = 500
    }
}

/** Path dan token di resource descriptor (`/pilot?token=XXXX`) cocok dengan [RemoteConfig]. */
internal fun RemoteConfig.authorizes(resource: String?): Boolean {
    val uri = runCatching { URI("http://localhost" + resource.orEmpty()) }.getOrNull() ?: return false
    if (uri.path.orEmpty().trimEnd('/') != path.trimEnd('/')) return false
    val given = uri.rawQuery.orEmpty()
        .split('&')
        .map { it.split('=', limit = 2) }
        .firstOrNull { it.first() == "token" }
        ?.getOrNull(1)
        ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
        ?: return false
    return MessageDigest.isEqual(given.toByteArray(), token.toByteArray())
}
