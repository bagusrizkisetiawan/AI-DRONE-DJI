package id.co.alphanusa.perisaipilot.core.aipilot

/** Objek yang diikuti tracker lintas frame. [id] stabil selama objek tidak hilang lama. */
data class TrackedObject(
    val id: Int,
    val box: BoundingBox,
    val confidence: Float,
    val label: String,
    /** Waktu frame terakhir objek ini terlihat (timestamp frame deteksi). */
    val lastSeenMs: Long,
    /** Berapa frame objek ini sudah cocok. */
    val hits: Int,
    /** Kemiripan dengan target 0..1 (AI laptop, saat mencari). */
    val match: Float? = null,
    /** Belum dikenal: AI laptop belum memutuskan nomornya (label `#?`). */
    val pending: Boolean = false,
)

/**
 * Tracker IoU sederhana: memberi ID stabil pada deteksi lintas frame supaya
 * orang yang dikunci operator tetap orang yang sama walau detektor tidak
 * membawa ID sendiri.
 *
 * Pencocokan greedy: pasangan (track, deteksi) dengan IoU tertinggi dulu; bila
 * IoU kecil (orang bergerak cepat / frame terlewat) jarak pusat masih bisa
 * mencocokkan selama di bawah [centerGate].
 */
class TargetTracker(
    private val iouThreshold: Float = 0.2f,
    private val centerGate: Float = 0.15f,
    private val maxMissingMs: Long = 2_000,
    /** Bobot deteksi baru terhadap kotak lama (peredam getar). */
    private val smoothing: Float = 0.6f,
) {
    private var nextId = 1
    private val tracks = LinkedHashMap<Int, TrackedObject>()

    /** Perbarui dengan satu frame; mengembalikan objek yang terlihat di frame ini. */
    @Synchronized
    fun update(frame: DetectionFrame): List<TrackedObject> {
        val now = frame.timestampMs
        val candidates = ArrayList<Match>()
        for (track in tracks.values) {
            frame.detections.forEachIndexed { index, detection ->
                if (detection.label != track.label) return@forEachIndexed
                val score = matchScore(track.box, detection.box)
                if (score > 0f) candidates += Match(track.id, index, score)
            }
        }
        candidates.sortByDescending { it.score }

        val matchedTracks = HashSet<Int>()
        val matchedDetections = HashSet<Int>()
        for (match in candidates) {
            if (match.trackId in matchedTracks || match.detectionIndex in matchedDetections) continue
            matchedTracks += match.trackId
            matchedDetections += match.detectionIndex
            val track = tracks.getValue(match.trackId)
            val detection = frame.detections[match.detectionIndex]
            tracks[track.id] = track.copy(
                box = track.box.lerp(detection.box, smoothing),
                confidence = detection.confidence,
                lastSeenMs = now,
                hits = track.hits + 1,
            )
        }

        frame.detections.forEachIndexed { index, detection ->
            if (index in matchedDetections) return@forEachIndexed
            val id = nextId++
            tracks[id] = TrackedObject(id, detection.box, detection.confidence, detection.label, now, hits = 1)
        }

        tracks.values.removeAll { now - it.lastSeenMs > maxMissingMs }
        return tracks.values.filter { it.lastSeenMs == now }
    }

    @Synchronized
    fun find(id: Int): TrackedObject? = tracks[id]

    @Synchronized
    fun reset() {
        tracks.clear()
    }

    private fun matchScore(track: BoundingBox, detection: BoundingBox): Float {
        val iou = track.iou(detection)
        if (iou >= iouThreshold) return 1f + iou
        val distance = track.centerDistance(detection)
        return if (distance <= centerGate) 1f - distance / centerGate else -1f
    }

    private data class Match(val trackId: Int, val detectionIndex: Int, val score: Float)
}
