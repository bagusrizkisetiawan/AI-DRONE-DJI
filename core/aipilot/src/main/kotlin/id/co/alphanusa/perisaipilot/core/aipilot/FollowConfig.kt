package id.co.alphanusa.perisaipilot.core.aipilot

/**
 * Parameter follow-me. Nilai bawaan sengaja konservatif: hanya berputar
 * ([allowForward] = false) supaya uji pertama di dalam ruangan aman.
 */
data class FollowConfig(
    /** Kecepatan maju maksimum. Mundur dibatasi separuhnya. */
    val maxForwardMps: Float = 1.0f,
    val maxYawRateDps: Float = 30f,
    /** Tinggi kotak target (0..1 tinggi frame) yang dianggap "jarak pas". */
    val desiredTargetHeight: Float = 0.45f,
    /** Laju putar (derajat/detik) untuk error horizontal penuh (target di tepi frame). */
    val yawGainDps: Float = 45f,
    /** Kecepatan maju (m/s) per satuan error tinggi kotak. */
    val forwardGainMps: Float = 3f,
    /** Error horizontal di bawah nilai ini dianggap sudah di tengah. */
    val horizontalDeadzone: Float = 0.06f,
    /** Error tinggi kotak di bawah nilai ini dianggap jarak sudah pas. */
    val sizeDeadzone: Float = 0.04f,
    /** false = putar saja (yaw only), aman untuk uji di dalam ruangan. */
    val allowForward: Boolean = false,
    /** Target tidak terlihat selama ini → status TARGET_LOST, drone hover. */
    val lostTargetTimeoutMs: Long = 1_200,
    /** Tidak ada frame deteksi selama ini → status VIDEO_STALE, drone hover. */
    val staleVideoTimeoutMs: Long = 800,
    /** Laju kirim perintah. DJI Virtual Stick meminta 5..25 Hz. */
    val commandRateHz: Int = 10,
) {
    val commandPeriodMs: Long get() = 1_000L / commandRateHz.coerceAtLeast(1)

    /** Paksa semua nilai ke rentang aman; dipakai setiap kali konfigurasi diterima. */
    fun sanitized(): FollowConfig = copy(
        maxForwardMps = maxForwardMps.coerceIn(0f, StickLimits.PROTOTYPE.maxHorizontalMps),
        maxYawRateDps = maxYawRateDps.coerceIn(0f, StickLimits.PROTOTYPE.maxYawRateDps),
        desiredTargetHeight = desiredTargetHeight.coerceIn(0.1f, 0.9f),
        yawGainDps = yawGainDps.coerceIn(0f, 180f),
        forwardGainMps = forwardGainMps.coerceIn(0f, 10f),
        horizontalDeadzone = horizontalDeadzone.coerceIn(0f, 0.5f),
        sizeDeadzone = sizeDeadzone.coerceIn(0f, 0.5f),
        lostTargetTimeoutMs = lostTargetTimeoutMs.coerceIn(200L, 10_000L),
        staleVideoTimeoutMs = staleVideoTimeoutMs.coerceIn(200L, 5_000L),
        commandRateHz = commandRateHz.coerceIn(5, 25),
    )
}
