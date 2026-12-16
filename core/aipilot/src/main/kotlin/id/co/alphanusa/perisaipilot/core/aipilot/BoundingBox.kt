package id.co.alphanusa.perisaipilot.core.aipilot

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Kotak pembatas TERNORMALISASI terhadap frame video: 0..1, origin kiri-atas.
 *
 * Detektor, tracker, kontroler, dan overlay UI semuanya memakai satuan ini,
 * sehingga resolusi video drone boleh berubah (720p, 1080p, simulator 640x360)
 * tanpa menyentuh logika AI.
 */
data class BoundingBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val area: Float get() = width * height

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    /** Jarak titik ke tepi kotak terdekat; 0 bila titik di dalam kotak. */
    fun distanceTo(x: Float, y: Float): Float {
        val dx = maxOf(left - x, 0f, x - right)
        val dy = maxOf(top - y, 0f, y - bottom)
        return sqrt(dx * dx + dy * dy)
    }

    /** Intersection-over-union: 0 = tidak beririsan, 1 = identik. */
    fun iou(other: BoundingBox): Float {
        val intersectW = min(right, other.right) - max(left, other.left)
        val intersectH = min(bottom, other.bottom) - max(top, other.top)
        if (intersectW <= 0f || intersectH <= 0f) return 0f
        val intersection = intersectW * intersectH
        val union = area + other.area - intersection
        return if (union <= 0f) 0f else intersection / union
    }

    /** Jarak pusat ke pusat dalam satuan ternormalisasi. */
    fun centerDistance(other: BoundingBox): Float {
        val dx = centerX - other.centerX
        val dy = centerY - other.centerY
        return sqrt(dx * dx + dy * dy)
    }

    /** Geser menuju [target]; [alpha] 1 = langsung sama dengan target. */
    fun lerp(target: BoundingBox, alpha: Float): BoundingBox = BoundingBox(
        left = left + (target.left - left) * alpha,
        top = top + (target.top - top) * alpha,
        right = right + (target.right - right) * alpha,
        bottom = bottom + (target.bottom - bottom) * alpha,
    )

    fun clamped(): BoundingBox = BoundingBox(
        left = left.coerceIn(0f, 1f),
        top = top.coerceIn(0f, 1f),
        right = right.coerceIn(0f, 1f),
        bottom = bottom.coerceIn(0f, 1f),
    )

    companion object {
        /** Dari koordinat piksel frame berukuran [frameWidth] x [frameHeight]. */
        fun fromPixels(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            frameWidth: Int,
            frameHeight: Int,
        ): BoundingBox {
            require(frameWidth > 0 && frameHeight > 0) { "Ukuran frame harus positif" }
            return BoundingBox(
                left = left / frameWidth,
                top = top / frameHeight,
                right = right / frameWidth,
                bottom = bottom / frameHeight,
            ).clamped()
        }
    }
}
