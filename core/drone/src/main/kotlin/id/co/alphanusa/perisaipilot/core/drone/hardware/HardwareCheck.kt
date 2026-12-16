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

enum class ForwardCheck { OK, REVERSED, INCONCLUSIVE }

/** Rata-rata kecepatan maju selama tes: jelas positif = OK, jelas negatif = terbalik, selain itu tidak jelas. */
fun judgeForward(samples: List<Double>, threshold: Double = 0.2): ForwardCheck {
    if (samples.isEmpty()) return ForwardCheck.INCONCLUSIVE
    val mean = samples.average()
    return when {
        mean > threshold -> ForwardCheck.OK
        mean < -threshold -> ForwardCheck.REVERSED
        else -> ForwardCheck.INCONCLUSIVE
    }
}

/** Maju/mundur ditolak hanya di drone asli yang arah majunya terbukti terbalik. */
fun forwardAllowed(requested: Boolean, live: Boolean, check: ForwardCheck?): Boolean =
    requested && !(live && check == ForwardCheck.REVERSED)
