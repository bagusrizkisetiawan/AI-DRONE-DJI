package id.co.alphanusa.perisaipilot.core.rtsp.protocol

/** Utilitas H.264 Annex-B (tanpa android.*, bisa diuji di JVM). */
object AnnexB {
    const val NAL_IDR = 5
    const val NAL_SPS = 7
    const val NAL_PPS = 8
    const val NAL_AUD = 9

    fun nalType(nal: ByteArray): Int = if (nal.isEmpty()) -1 else nal[0].toInt() and 0x1F

    /**
     * Pisahkan data Annex-B (start code 00 00 01 atau 00 00 00 01) menjadi NAL
     * unit tanpa start code. Data tanpa start code dianggap satu NAL utuh.
     */
    fun split(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): List<ByteArray> {
        val end = offset + length
        val starts = ArrayList<Int>()
        var i = offset
        while (i + 2 < end) {
            if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) {
                if (data[i + 2].toInt() == 1) {
                    starts += i + 3
                    i += 3
                    continue
                }
                if (i + 3 < end && data[i + 2].toInt() == 0 && data[i + 3].toInt() == 1) {
                    starts += i + 4
                    i += 4
                    continue
                }
            }
            i++
        }
        if (starts.isEmpty()) return if (length > 0) listOf(data.copyOfRange(offset, end)) else emptyList()

        val nals = ArrayList<ByteArray>(starts.size)
        for (k in starts.indices) {
            val start = starts[k]
            var stop = if (k + 1 < starts.size) starts[k + 1] - 3 else end
            // NAL tidak pernah diakhiri byte nol; nol di ujung milik start code berikutnya.
            while (stop > start && data[stop - 1].toInt() == 0) stop--
            if (stop > start) nals += data.copyOfRange(start, stop)
        }
        return nals
    }
}

/** Payload RTP untuk H.264 (RFC 6184), packetization-mode=1. */
object H264RtpPayloads {
    private const val FU_A = 28

    /** Satu NAL menjadi satu payload (single NAL) atau beberapa fragmen FU-A. */
    fun fragment(nal: ByteArray, maxPayload: Int): List<ByteArray> {
        require(maxPayload > 2) { "maxPayload terlalu kecil" }
        if (nal.size <= maxPayload) return listOf(nal)

        val header = nal[0].toInt()
        val fuIndicator = (header and 0xE0) or FU_A
        val type = header and 0x1F
        val chunk = maxPayload - 2
        val fragments = ArrayList<ByteArray>()
        var position = 1 // byte header NAL diganti FU indicator + FU header
        while (position < nal.size) {
            val size = minOf(chunk, nal.size - position)
            val first = position == 1
            val last = position + size == nal.size
            val fuHeader = (if (first) 0x80 else 0) or (if (last) 0x40 else 0) or type
            val payload = ByteArray(2 + size)
            payload[0] = fuIndicator.toByte()
            payload[1] = fuHeader.toByte()
            System.arraycopy(nal, position, payload, 2, size)
            fragments += payload
            position += size
        }
        return fragments
    }
}

/** Header RTP 12 byte (versi 2, tanpa CSRC/ekstensi). */
object RtpPacket {
    const val HEADER_SIZE = 12

    fun build(
        payload: ByteArray,
        payloadType: Int,
        sequence: Int,
        timestamp: Long,
        ssrc: Int,
        marker: Boolean,
    ): ByteArray {
        val packet = ByteArray(HEADER_SIZE + payload.size)
        packet[0] = 0x80.toByte()
        packet[1] = ((if (marker) 0x80 else 0) or (payloadType and 0x7F)).toByte()
        packet[2] = (sequence shr 8).toByte()
        packet[3] = sequence.toByte()
        packet[4] = (timestamp shr 24).toByte()
        packet[5] = (timestamp shr 16).toByte()
        packet[6] = (timestamp shr 8).toByte()
        packet[7] = timestamp.toByte()
        packet[8] = (ssrc shr 24).toByte()
        packet[9] = (ssrc shr 16).toByte()
        packet[10] = (ssrc shr 8).toByte()
        packet[11] = ssrc.toByte()
        System.arraycopy(payload, 0, packet, HEADER_SIZE, payload.size)
        return packet
    }
}
