package id.co.alphanusa.perisaipilot.core.aipilot

/**
 * Perintah gerak dalam kerangka BADAN drone, dalam satuan fisik — bukan posisi
 * stik. Adapter vendor (DJI Virtual Stick, simulator) yang menerjemahkannya.
 *
 * Konvensi tanda:
 * - [forwardMps] + = maju ke arah hidung drone.
 * - [rightMps] + = geser ke kanan.
 * - [upMps] + = naik.
 * - [yawRateDps] + = putar ke kanan (searah jarum jam dilihat dari atas).
 */
data class StickCommand(
    val forwardMps: Float = 0f,
    val rightMps: Float = 0f,
    val upMps: Float = 0f,
    val yawRateDps: Float = 0f,
) {
    val isHover: Boolean
        get() = forwardMps == 0f && rightMps == 0f && upMps == 0f && yawRateDps == 0f

    /** Potong ke [limits]. Dipanggil lagi di adapter vendor sebagai lapis kedua. */
    fun clamped(limits: StickLimits): StickCommand = StickCommand(
        forwardMps = forwardMps.coerceIn(-limits.maxHorizontalMps, limits.maxHorizontalMps),
        rightMps = rightMps.coerceIn(-limits.maxHorizontalMps, limits.maxHorizontalMps),
        upMps = upMps.coerceIn(-limits.maxVerticalMps, limits.maxVerticalMps),
        yawRateDps = yawRateDps.coerceIn(-limits.maxYawRateDps, limits.maxYawRateDps),
    )

    companion object {
        /** Diam di tempat. Dikirim setiap kali AI tidak yakin. */
        val HOVER = StickCommand()
    }
}

/** Batas keras perintah gerak, berlaku apa pun isi konfigurasi dari UI. */
data class StickLimits(
    val maxHorizontalMps: Float,
    val maxVerticalMps: Float,
    val maxYawRateDps: Float,
) {
    companion object {
        /** Batas keras prototipe: cukup untuk mengikuti orang berjalan, tidak lebih. */
        val PROTOTYPE = StickLimits(maxHorizontalMps = 3f, maxVerticalMps = 1f, maxYawRateDps = 60f)
    }
}

/** Tujuan perintah gerak (drone sungguhan atau simulator). */
fun interface FlightCommandSink {
    suspend fun send(command: StickCommand)
}
