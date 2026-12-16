package id.co.alphanusa.perisaipilot.core.remote

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Uji dengan koneksi WebSocket sungguhan di localhost. */
class RemoteControlServerTest {
    private val server = RemoteControlServer(hosts = { listOf("127.0.0.1") })
    private val port = ServerSocket(0).use { it.localPort }
    private val config = RemoteConfig(port = port, token = "K7QX2M")
    private val clients = mutableListOf<TestClient>()

    private class TestClient(url: String) : WebSocketClient(URI(url)) {
        val received = LinkedBlockingQueue<String>()
        val closeCode = LinkedBlockingQueue<Int>()

        override fun onOpen(handshake: ServerHandshake) = Unit

        override fun onMessage(message: String) {
            received += message
        }

        override fun onClose(code: Int, reason: String?, remote: Boolean) {
            closeCode += code
        }

        override fun onError(ex: Exception) = Unit
    }

    private fun client(token: String = config.token): TestClient =
        TestClient("ws://127.0.0.1:$port/pilot?token=$token").also {
            clients += it
            assertTrue(it.connectBlocking(3, TimeUnit.SECONDS))
        }

    private fun startServer() = runBlocking {
        server.start(config)
        withTimeout(3_000) { server.state.first { it is RemoteServerState.Running } }
    }

    @After
    fun tearDown() {
        clients.forEach { runCatching { it.closeBlocking() } }
        server.stop()
    }

    @Test
    fun `token salah ditolak dengan kode 4401`() {
        startServer()
        val intruder = client(token = "SALAH1")
        assertEquals(RemoteControlServer.CLOSE_UNAUTHORIZED, intruder.closeCode.poll(3, TimeUnit.SECONDS))
        assertEquals(false, server.connected.value)
    }

    @Test
    fun `AI tersambung, pesannya diterima, dan balasan aplikasi sampai`() = runBlocking {
        startServer()
        val ai = client()
        withTimeout(3_000) { server.connected.first { it } }
        val running = server.state.value as RemoteServerState.Running
        assertEquals("127.0.0.1", running.client)
        assertEquals(listOf("ws://127.0.0.1:$port/pilot?token=K7QX2M"), running.urls)

        ai.send("""{"type":"cmd","seq":1,"yaw":10,"state":"tracking"}""")
        val message = withTimeout(3_000) { server.messages.first() }
        assertEquals(AiMessage.Command(1, 10f, 0f, AiTargetState.TRACKING), message)

        server.send(AppMessage.Unlock)
        assertEquals("""{"type":"unlock"}""", ai.received.poll(3, TimeUnit.SECONDS))

        ai.closeBlocking()
        withTimeout(3_000) { server.connected.first { !it } }
        Unit
    }

    @Test
    fun `AI kedua ditolak dengan kode 4409`() = runBlocking {
        startServer()
        client()
        withTimeout(3_000) { server.connected.first { it } }
        val second = client()
        assertEquals(RemoteControlServer.CLOSE_BUSY, second.closeCode.poll(3, TimeUnit.SECONDS))
        assertTrue(server.connected.value)
    }
}
