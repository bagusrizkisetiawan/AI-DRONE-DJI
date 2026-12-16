package id.co.alphanusa.perisaipilot.core.rtsp

import java.net.Inet4Address
import java.net.NetworkInterface

/** Alamat IPv4 ponsel yang bisa dihubungi klien RTSP di jaringan lokal. */
object NetworkAddresses {
    fun localIpv4(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { priority(it.name) }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filterNot { it.isLoopbackAddress || it.isLinkLocalAddress }
            .mapNotNull { it.hostAddress }
            .distinct()
    }.getOrDefault(emptyList())

    /** WiFi dulu, lalu hotspot, lalu sisanya (seluler biasanya tidak bisa dijangkau dari laptop). */
    private fun priority(name: String): Int = when {
        name.startsWith("wlan") -> 0
        name.startsWith("ap") || name.startsWith("swlan") -> 1
        name.startsWith("eth") -> 2
        else -> 3
    }
}
