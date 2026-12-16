package id.co.alphanusa.perisaipilot.core.aipilot

import kotlinx.coroutines.flow.Flow

/** Label kelas untuk manusia — satu-satunya kelas yang boleh dikunci untuk follow. */
const val LABEL_PERSON = "person"

/** Label untuk objek yang terdeteksi tetapi kelasnya tidak diketahui detektor. */
const val LABEL_OBJECT = "object"

/** Satu objek hasil detektor pada satu frame. */
data class Detection(
    val box: BoundingBox,
    val confidence: Float,
    val label: String = LABEL_PERSON,
)

/** Semua deteksi pada satu frame video. [timestampMs] = waktu frame diambil. */
data class DetectionFrame(
    val timestampMs: Long,
    val detections: List<Detection>,
)

/**
 * Sumber hasil deteksi. Implementasinya bisa detektor on-device (ML Kit), data
 * kebenaran dari simulator, atau — nanti — AI eksternal yang membaca RTSP.
 * [AiPilot] hanya mengoleksi aliran ini dan tidak peduli asalnya.
 */
interface DetectionSource {
    val detections: Flow<DetectionFrame>
}
