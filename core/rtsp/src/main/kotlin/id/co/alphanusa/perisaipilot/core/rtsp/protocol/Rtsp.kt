package id.co.alphanusa.perisaipilot.core.rtsp.protocol

import java.io.IOException
import java.io.InputStream

/** Satu request RTSP. Kunci header disimpan huruf kecil. */
data class RtspRequest(
    val method: String,
    val uri: String,
    val headers: Map<String, String>,
) {
    val cseq: String get() = headers["cseq"] ?: "0"

    fun header(name: String): String? = headers[name.lowercase()]

    companion object {
        /** "DESCRIBE rtsp://host/live RTSP/1.0" + header → request; null bila bukan request. */
        fun parse(requestLine: String, headerLines: List<String>): RtspRequest? {
            val parts = requestLine.trim().split(' ')
            if (parts.size < 3 || !parts[2].startsWith("RTSP/")) return null
            val headers = headerLines.mapNotNull { line ->
                val colon = line.indexOf(':')
                if (colon <= 0) null else line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
            }.toMap()
            return RtspRequest(parts[0].uppercase(), parts[1], headers)
        }
    }
}

/** Mode transport hasil negosiasi SETUP. */
sealed interface RtpTransport {
    data class Tcp(val rtpChannel: Int, val rtcpChannel: Int) : RtpTransport

    data class Udp(val clientRtpPort: Int, val clientRtcpPort: Int) : RtpTransport

    companion object {
        /** Baca header `Transport` klien; null bila tidak didukung. */
        fun parse(header: String?): RtpTransport? {
            if (header == null) return null
            // Klien bisa menawarkan beberapa alternatif dipisah koma; ambil yang pertama didukung.
            for (option in header.split(',')) {
                val fields = option.split(';').map { it.trim() }
                val profile = fields.firstOrNull()?.uppercase() ?: continue
                val params = fields.drop(1).associate { field ->
                    val eq = field.indexOf('=')
                    if (eq < 0) field.lowercase() to "" else field.substring(0, eq).lowercase() to field.substring(eq + 1)
                }
                if (profile == "RTP/AVP/TCP") {
                    val (a, b) = range(params["interleaved"]) ?: (0 to 1)
                    return Tcp(a, b)
                }
                if (profile == "RTP/AVP" || profile == "RTP/AVP/UDP") {
                    if (params.containsKey("multicast")) continue
                    val (a, b) = range(params["client_port"]) ?: continue
                    return Udp(a, b)
                }
            }
            return null
        }

        private fun range(value: String?): Pair<Int, Int>? {
            if (value.isNullOrEmpty()) return null
            val parts = value.split('-')
            val first = parts[0].toIntOrNull() ?: return null
            val second = parts.getOrNull(1)?.toIntOrNull() ?: (first + 1)
            return first to second
        }
    }
}

/**
 * Pembaca aliran kontrol RTSP. Selain request teks, klien TCP-interleaved juga
 * mengirim paket RTCP berawalan '$' di soket yang sama — itu dibaca dan dibuang.
 */
class RtspInput(private val input: InputStream) {
    sealed interface Message {
        data class Request(val request: RtspRequest) : Message

        data object Interleaved : Message
    }

    /** null = koneksi ditutup. */
    fun read(): Message? {
        while (true) {
            val first = input.read()
            if (first < 0) return null
            if (first == '$'.code) {
                input.read() // channel
                val high = input.read()
                val low = input.read()
                if (low < 0) return null
                skipFully((high shl 8) or low)
                return Message.Interleaved
            }
            if (first == '\r'.code || first == '\n'.code) continue

            val requestLine = readLine(first) ?: return null
            val headers = ArrayList<String>()
            while (true) {
                val line = readLine() ?: return null
                if (line.isEmpty()) break
                headers += line
            }
            val request = RtspRequest.parse(requestLine, headers) ?: continue
            request.header("content-length")?.toIntOrNull()?.let { skipFully(it) }
            return Message.Request(request)
        }
    }

    private fun readLine(firstByte: Int = -1): String? {
        val builder = StringBuilder()
        if (firstByte >= 0) builder.append(firstByte.toChar())
        while (true) {
            val b = input.read()
            if (b < 0) return if (builder.isEmpty()) null else builder.toString()
            if (b == '\n'.code) return builder.toString().trimEnd('\r')
            builder.append(b.toChar())
            if (builder.length > MAX_LINE) throw IOException("Baris RTSP terlalu panjang")
        }
    }

    private fun skipFully(count: Int) {
        var remaining = count
        while (remaining > 0) {
            val skipped = input.skip(remaining.toLong()).toInt()
            if (skipped > 0) {
                remaining -= skipped
            } else {
                if (input.read() < 0) return
                remaining--
            }
        }
    }

    private companion object {
        const val MAX_LINE = 8_192
    }
}

/** Builder respons RTSP. */
object RtspResponse {
    fun build(
        status: Int,
        reason: String,
        cseq: String,
        headers: List<Pair<String, String>> = emptyList(),
        body: String? = null,
    ): ByteArray {
        val bodyBytes = body?.toByteArray(Charsets.UTF_8)
        val text = buildString {
            append("RTSP/1.0 ").append(status).append(' ').append(reason).append("\r\n")
            append("CSeq: ").append(cseq).append("\r\n")
            append("Server: PERISAI-PILOT\r\n")
            headers.forEach { (name, value) -> append(name).append(": ").append(value).append("\r\n") }
            if (bodyBytes != null) append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("\r\n")
        }
        return if (bodyBytes == null) text.toByteArray(Charsets.UTF_8) else text.toByteArray(Charsets.UTF_8) + bodyBytes
    }
}

/** SDP untuk satu trek video H.264. */
object Sdp {
    fun h264(sessionId: Long, serverIp: String, sps: ByteArray, pps: ByteArray, payloadType: Int): String {
        val profileLevelId = if (sps.size >= 4) {
            "%02X%02X%02X".format(sps[1].toInt() and 0xFF, sps[2].toInt() and 0xFF, sps[3].toInt() and 0xFF)
        } else {
            "42E01F"
        }
        val parameterSets = Base64.encode(sps) + "," + Base64.encode(pps)
        return listOf(
            "v=0",
            "o=- $sessionId 1 IN IP4 $serverIp",
            "s=PERISAI PILOT",
            "c=IN IP4 0.0.0.0",
            "t=0 0",
            "a=control:*",
            "a=range:npt=0-",
            "m=video 0 RTP/AVP $payloadType",
            "a=rtpmap:$payloadType H264/90000",
            "a=fmtp:$payloadType packetization-mode=1;profile-level-id=$profileLevelId;sprop-parameter-sets=$parameterSets",
            "a=control:$TRACK_ID",
        ).joinToString(separator = "\r\n", postfix = "\r\n")
    }

    const val TRACK_ID = "trackID=0"
}

/**
 * Base64 standar. java.util.Base64 baru ada di API 26 (minSdk 24) dan
 * android.util.Base64 hanya stub di unit test JVM.
 */
object Base64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(data: ByteArray): String {
        val out = StringBuilder((data.size + 2) / 3 * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            out.append(ALPHABET[b0 shr 2])
            out.append(ALPHABET[((b0 and 0x03) shl 4) or (b1 shr 4)])
            out.append(if (i + 1 < data.size) ALPHABET[((b1 and 0x0F) shl 2) or (b2 shr 6)] else '=')
            out.append(if (i + 2 < data.size) ALPHABET[b2 and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }
}
