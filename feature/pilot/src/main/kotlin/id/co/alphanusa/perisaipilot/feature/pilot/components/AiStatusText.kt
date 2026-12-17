package id.co.alphanusa.perisaipilot.feature.pilot.components

import androidx.compose.ui.graphics.Color
import id.co.alphanusa.perisaipilot.core.aipilot.AiPilotState
import id.co.alphanusa.perisaipilot.core.aipilot.PilotStatus
import id.co.alphanusa.perisaipilot.core.aipilot.TrackedObject
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors
import id.co.alphanusa.perisaipilot.core.remote.RemoteProtocol
import kotlin.math.roundToInt

/** Lama pesan DITEMUKAN LAGI tampil di chip status. */
private const val REACQUIRED_SHOW_MS = 2_000L

/** Teks + warna chip status AI, termasuk sisa detik mencari dan DITEMUKAN LAGI. */
fun AiPilotState.statusPresentation(nowMs: Long): Pair<String, Color> {
    val reacquired = reacquiredAtMs
    return when {
        status == PilotStatus.FOLLOWING && reacquired != null && nowMs - reacquired < REACQUIRED_SHOW_MS ->
            "DITEMUKAN LAGI" to PerisaiColors.Success
        status == PilotStatus.SEARCHING && searchLeftS != null ->
            "MENCARI (${searchLeftS!!.roundToInt()} dtk)" to PerisaiColors.Warning
        else -> status.presentation()
    }
}

fun AiPilotState.statusText(nowMs: Long): String = statusPresentation(nowMs).first

/** Label kotak orang: `#?` belum dikenal, `mirip NN%?` kandidat, selain itu `#nomor yakin%`. */
fun boxLabel(track: TrackedObject, candidateId: Int?): String = when {
    track.id == candidateId -> track.match?.let { "mirip ${(it * 100).toInt()}%?" } ?: "mirip?"
    track.pending || track.id < 0 -> "#?"
    else -> "#${track.id} ${(track.confidence * 100).toInt()}%"
}

/** Pesan singkat untuk operator. */
data class AiNotice(val text: String, val isError: Boolean)

/** Pemberitahuan saat keadaan AI berubah dari [before] ke [after]; null bila tidak ada yang perlu diberitahukan. */
fun aiNotice(before: AiPilotState, after: AiPilotState): AiNotice? {
    val reacquired = after.reacquiredAtMs
    if (reacquired != null && reacquired != before.reacquiredAtMs) {
        val match = after.tracks.firstOrNull { it.id == after.lockedId }?.match
        val text = match?.let { "Target ditemukan lagi (cocok ${(it * 100).roundToInt()}%)" } ?: "Target ditemukan lagi"
        return AiNotice(text, isError = false)
    }
    val gaveUp = after.status == PilotStatus.TARGET_LOST &&
        before.status in setOf(PilotStatus.SEARCHING, PilotStatus.CANDIDATE)
    if (gaveUp) return AiNotice("Target hilang 20 dtk. Follow dimatikan, ketuk target lagi", isError = true)
    return null
}

/** Pesan saat aplikasi menolak AI laptop karena versi protokolnya berbeda. */
fun protocolNotice(aiProtocol: Int): String = if (aiProtocol < RemoteProtocol.VERSION) {
    "AI laptop versi lama (protokol $aiProtocol). Perbarui program AI di laptop."
} else {
    "Aplikasi lebih lama dari AI laptop (protokol $aiProtocol). Pasang aplikasi terbaru."
}
