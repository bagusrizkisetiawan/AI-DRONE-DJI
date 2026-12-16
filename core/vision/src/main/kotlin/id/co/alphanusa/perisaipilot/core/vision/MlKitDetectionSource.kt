package id.co.alphanusa.perisaipilot.core.vision

import android.graphics.ImageFormat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import id.co.alphanusa.perisaipilot.core.aipilot.BoundingBox
import id.co.alphanusa.perisaipilot.core.aipilot.Detection
import id.co.alphanusa.perisaipilot.core.aipilot.DetectionFrame
import id.co.alphanusa.perisaipilot.core.aipilot.DetectionSource
import id.co.alphanusa.perisaipilot.core.aipilot.LABEL_OBJECT
import id.co.alphanusa.perisaipilot.core.aipilot.LABEL_PERSON
import id.co.alphanusa.perisaipilot.core.drone.VideoFrame
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Detektor objek ML Kit (STREAM_MODE, multi-objek, klasifikasi kasar).
 *
 * Model bawaan ML Kit TIDAK punya kelas "person" — kelasnya hanya Fashion
 * good, Food, Home good, Place, Plant. Karena itu objek yang bentuknya
 * seperti manusia (tegak, tinggi > lebar) dan tidak diklasifikasikan sebagai
 * kelas lain diberi label [LABEL_PERSON]. Cukup untuk prototipe dan uji
 * tracking; untuk lapangan ganti dengan detektor orang sungguhan (mis.
 * YOLO/EfficientDet TFLite) lewat [DetectionSource] yang sama.
 */
class MlKitDetectionSource(
    frames: Flow<VideoFrame>,
) : DetectionSource {
    private val detector = ObjectDetection.getClient(
        ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build(),
    )

    override val detections: Flow<DetectionFrame> = frames.mapNotNull { frame ->
        val image = frame.toInputImage() ?: return@mapNotNull null
        val objects = detector.awaitProcess(image) ?: return@mapNotNull null
        DetectionFrame(frame.timestampMs, objects.map { it.toDetection(frame.width, frame.height) })
    }

    fun close() {
        detector.close()
    }

    private fun VideoFrame.toInputImage(): InputImage? = runCatching {
        when (this) {
            is VideoFrame.Nv21 -> InputImage.fromByteArray(data, width, height, 0, ImageFormat.NV21)
            is VideoFrame.Rgba -> InputImage.fromBitmap(bitmap, 0)
        }
    }.getOrNull()

    private suspend fun com.google.mlkit.vision.objects.ObjectDetector.awaitProcess(image: InputImage): List<DetectedObject>? =
        suspendCancellableCoroutine { cont ->
            process(image)
                .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        }

    private fun DetectedObject.toDetection(width: Int, height: Int): Detection {
        val box = BoundingBox.fromPixels(
            boundingBox.left.toFloat(),
            boundingBox.top.toFloat(),
            boundingBox.right.toFloat(),
            boundingBox.bottom.toFloat(),
            width,
            height,
        )
        val label = labels.maxByOrNull { it.confidence }
        val upright = box.height > box.width * UPRIGHT_RATIO
        val looksLikePerson = upright && (label == null || label.text == FASHION_GOOD)
        return Detection(
            box = box,
            confidence = label?.confidence ?: DEFAULT_CONFIDENCE,
            label = if (looksLikePerson) LABEL_PERSON else LABEL_OBJECT,
        )
    }

    private companion object {
        /** Tinggi kotak minimal relatif lebar untuk dianggap orang berdiri. */
        const val UPRIGHT_RATIO = 1.3f
        const val DEFAULT_CONFIDENCE = 0.5f

        /** ML Kit sering memberi label ini untuk orang berpakaian. */
        const val FASHION_GOOD = "Fashion good"
    }
}

/** Sumber kosong (tidak ada deteksi) — dipakai saat detektor dimatikan. */
object NoDetections : DetectionSource {
    override val detections: Flow<DetectionFrame> = flow { }
}
