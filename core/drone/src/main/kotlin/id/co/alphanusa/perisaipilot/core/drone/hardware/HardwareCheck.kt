package id.co.alphanusa.perisaipilot.core.drone.hardware

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Nilai mentah stik DJI berada di −660..660. */
private const val RAW_STICK_RANGE = 660f

/**
 * Posisi keempat stik RC, dinormalkan ke −1..1.
 * [updatedAtMs] = waktu (jam monoton) nilai terakhir berubah.
 */
data class RcSticks(
    val leftHorizontal: Float,
    val leftVertical: Float,
    val rightHorizontal: Float,
    val rightVertical: Float,
    val updatedAtMs: Long,
) {
    fun value(axis: StickAxis): Float = when (axis) {
        StickAxis.LEFT_HORIZONTAL -> leftHorizontal
        StickAxis.LEFT_VERTICAL -> leftVertical
        StickAxis.RIGHT_HORIZONTAL -> rightHorizontal
        StickAxis.RIGHT_VERTICAL -> rightVertical
    }

    companion object {
        /** Null kalau salah satu sumbu belum terbaca (mis. RC tidak tersambung). */
        fun fromRaw(lh: Int?, lv: Int?, rh: Int?, rv: Int?, nowMs: Long): RcSticks? {
            if (lh == null || lv == null || rh == null || rv == null) return null
            return RcSticks(normalize(lh), normalize(lv), normalize(rh), normalize(rv), nowMs)
        }

        private fun normalize(raw: Int): Float = (raw / RAW_STICK_RANGE).coerceIn(-1f, 1f)
    }
}

enum class StickAxis { LEFT_HORIZONTAL, LEFT_VERTICAL, RIGHT_HORIZONTAL, RIGHT_VERTICAL }

/**
 * Mencatat sumbu stik mana yang sudah terlihat bergerak jauh (lebih dari [threshold])
 * SELAMA Virtual Stick menyala. Keempatnya terlihat = stik terbaca saat AI mengemudi.
 */
class StickCoverage(private val threshold: Float = 0.5f) {
    private val _seen = mutableSetOf<StickAxis>()
    val seen: Set<StickAxis> get() = _seen.toSet()
    val allSeen: Boolean get() = _seen.size == StickAxis.entries.size

    fun record(sticks: RcSticks?, virtualStickOn: Boolean) {
        if (sticks == null || !virtualStickOn) return
        StickAxis.entries.filterTo(_seen) { abs(sticks.value(it)) > threshold }
    }

    fun reset() = _seen.clear()
}

/** Kecepatan ke arah hidung drone dari kecepatan utara/timur (NED) dan yaw (derajat, 0 = utara, + = ke kanan). */
fun bodyForwardMps(velocityNorth: Double, velocityEast: Double, yawDeg: Double): Double {
    val yaw = Math.toRadians(yawDeg)
    return velocityNorth * cos(yaw) + velocityEast * sin(yaw)
}

/** Kecepatan ke kanan badan drone (negatif = ke kiri), dengan acuan yang sama seperti [bodyForwardMps]. */
fun bodyRightMps(velocityNorth: Double, velocityEast: Double, yawDeg: Double): Double {
    val yaw = Math.toRadians(yawDeg)
    return -velocityNorth * sin(yaw) + velocityEast * cos(yaw)
}

/** Kecepatan drone relatif terhadap badannya sendiri (m/s). */
data class BodySpeed(val forwardMps: Double, val rightMps: Double)

/**
 * Hasil tes arah maju. [WRONG_AXIS] = perintah maju membuat drone bergeser ke samping
 * (sumbu maju dan geser tertukar).
 */
enum class ForwardCheck { OK, REVERSED, WRONG_AXIS, INCONCLUSIVE }

/**
 * Nilai rata-rata gerak selama tes. Geser ke samping lebih besar dari maju = sumbu tertukar;
 * jelas maju = OK; jelas mundur = terbalik; selain itu tidak jelas.
 */
fun judgeForward(samples: List<BodySpeed>, threshold: Double = 0.2): ForwardCheck {
    if (samples.isEmpty()) return ForwardCheck.INCONCLUSIVE
    val forward = samples.map { it.forwardMps }.average()
    val right = samples.map { it.rightMps }.average()
    return when {
        abs(right) > threshold && abs(right) > abs(forward) -> ForwardCheck.WRONG_AXIS
        forward > threshold -> ForwardCheck.OK
        forward < -threshold -> ForwardCheck.REVERSED
        else -> ForwardCheck.INCONCLUSIVE
    }
}

/** Maju/mundur ditolak di drone asli yang arah majunya terbukti terbalik atau sumbunya tertukar. */
fun forwardAllowed(requested: Boolean, live: Boolean, check: ForwardCheck?): Boolean =
    requested && !(live && (check == ForwardCheck.REVERSED || check == ForwardCheck.WRONG_AXIS))

/** Hasil Cek Perangkat yang disimpan per ponsel, dan aturan perubahannya. */
data class HardwareCheckResults(
    val sticksReadable: Boolean? = null,
    val forwardCheck: ForwardCheck? = null,
) {
    /** ULANGI hanya untuk cek stik. Hasil arah maju tetap, supaya penjaga maju/mundur tidak hilang. */
    fun resetSticks(): HardwareCheckResults = copy(sticksReadable = null)

    /** Hanya hasil tegas yang mengganti hasil lama. Tes yang dihentikan (null) atau tidak jelas tidak mengubah apa pun. */
    fun afterForwardTest(result: ForwardCheck?): HardwareCheckResults =
        if (result == null || result == ForwardCheck.INCONCLUSIVE) this else copy(forwardCheck = result)
}

/** Kalimat hasil tes arah maju terakhir untuk dialog, termasuk saat tes dihentikan atau tidak jelas. */
fun forwardTestOutcome(result: ForwardCheck?): String = when (result) {
    null -> "Tes dihentikan, drone hover. Hasil lama tidak berubah"
    ForwardCheck.INCONCLUSIVE -> "Tidak jelas: drone hampir tidak bergerak. Hasil lama tidak berubah, ulangi tes"
    ForwardCheck.OK -> "Arah maju benar: perintah maju menggerakkan drone ke depan"
    ForwardCheck.REVERSED -> "Arah maju TERBALIK. Maju/mundur dimatikan sampai pemetaannya diperbaiki"
    ForwardCheck.WRONG_AXIS -> "SUMBU TERTUKAR: perintah maju menggeser drone ke samping. Maju/mundur dimatikan"
}
