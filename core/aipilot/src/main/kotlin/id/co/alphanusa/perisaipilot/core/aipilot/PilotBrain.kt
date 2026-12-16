package id.co.alphanusa.perisaipilot.core.aipilot

import kotlinx.coroutines.flow.StateFlow

/**
 * Otak follow-me yang dipakai layar pilot. Ada dua:
 * - [AiPilot]: deteksi dan keputusan di ponsel.
 * - `RemotePilot` (:core:remote): deteksi dan keputusan di AI laptop (Python),
 *   ponsel hanya memeriksa lalu meneruskan perintahnya.
 *
 * Aturan keselamatan sama untuk keduanya: perintah dikirim hanya saat follow
 * aktif dan ada orang terkunci, semua dipotong ke [StickLimits.PROTOTYPE], dan
 * setiap keraguan dijawab HOVER.
 */
interface PilotBrain {
    val state: StateFlow<AiPilotState>

    /** Kunci orang di titik sentuh ([x], [y] ternormalisasi 0..1). */
    fun lockAt(x: Float, y: Float): Boolean

    /** Lepas kunci; follow ikut mati. */
    fun unlock()

    /** Nyalakan/matikan follow. Ditolak (false) bila belum ada target atau otaknya belum siap. */
    fun setFollowEnabled(enabled: Boolean): Boolean

    fun updateConfig(config: FollowConfig)

    /** Hentikan otak. Pemanggil yang memastikan drone dikembalikan ke hover/RC. */
    fun stop()
}

/** Jarak maksimum (koordinat ternormalisasi) dari tepi kotak agar tap tetap dianggap kena. */
const val TAP_TOLERANCE = 0.06f

/**
 * Orang yang dimaksud operator saat mengetuk ([x], [y]).
 *
 * Kena tepat → kotak terkecil (orang paling depan). Meleset sedikit → orang
 * terdekat dalam radius [tolerance], karena orang jauh kotaknya kecil dan terus
 * bergerak.
 */
fun pickTarget(tracks: List<TrackedObject>, x: Float, y: Float, tolerance: Float = TAP_TOLERANCE): TrackedObject? {
    val persons = tracks.filter { it.label == LABEL_PERSON }
    return persons.filter { it.box.contains(x, y) }.minByOrNull { it.box.area }
        ?: persons.map { it to it.box.distanceTo(x, y) }
            .filter { (_, distance) -> distance <= tolerance }
            .minByOrNull { (_, distance) -> distance }
            ?.first
}

/** Laju kejadian (frame, perintah) per jendela ±1 detik; tahan terhadap kedatangan berombongan. */
class RateMeter(startMs: Long, private val windowMs: Long = 1_000) {
    private var count = 0
    private var windowStartMs = startMs

    /** Catat satu kejadian; mengembalikan laju baru tiap jendela selesai, selain itu null. */
    fun tick(nowMs: Long): Float? {
        count++
        val window = nowMs - windowStartMs
        if (window < windowMs) return null
        return (count * 1_000f / window).also {
            count = 0
            windowStartMs = nowMs
        }
    }
}
