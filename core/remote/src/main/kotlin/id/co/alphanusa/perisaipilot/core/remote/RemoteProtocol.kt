package id.co.alphanusa.perisaipilot.core.remote

import id.co.alphanusa.perisaipilot.core.aipilot.BoundingBox
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/*
 * Protokol WebSocket aplikasi ↔ AI laptop, versi 2. Setiap pesan = satu frame
 * teks JSON dengan field "type". Koordinat kotak dan titik sentuh ternormalisasi
 * 0..1 terhadap frame video (x,y = pojok kiri atas). Spesifikasi lengkap ada di
 * ai_laptop/README.md.
 *
 * Versi 2: ID kotak adalah nomor tetap dari Galeri Orang di laptop (negatif +
 * `pending` untuk kotak yang belum dikenal), ditambah `match`, `candidate`,
 * `target`, `searchLeft`, dan keadaan `search`/`candidate`.
 */

/** Keadaan target menurut AI laptop. */
enum class AiTargetState(val wire: String) {
    /** AI belum mengunci siapa pun. */
    NONE("none"),

    /** Target terkunci dan terlihat. */
    TRACKING("tracking"),

    /** Target keluar frame; AI mencarinya (≤ 20 dtk). */
    SEARCH("search"),

    /** Ada orang mirip target; AI menunggu konfirmasi operator. */
    CANDIDATE("candidate"),

    /** AI menyerah mencari (HILANG). */
    LOST("lost"),

    /** Video RTSP ke AI putus/macet. */
    STALE("stale"),
    ;

    companion object {
        fun fromWire(value: String?): AiTargetState? = entries.firstOrNull { it.wire == value }
    }
}

/** Pesan AI laptop → aplikasi. */
sealed interface AiMessage {
    /** Perkenalan AI setelah tersambung. */
    data class Hello(val name: String, val protocol: Int) : AiMessage

    /**
     * Usulan gerak, dikirim terus 10–20x per detik (juga saat diam) sebagai detak jantung.
     * [seq] naik terus selama satu koneksi; pesan dengan seq lama dibuang.
     */
    data class Command(
        val seq: Long,
        val yawRateDps: Float,
        val forwardMps: Float,
        val target: AiTargetState,
        /** Sisa detik mencari, saat [AiTargetState.SEARCH]/[AiTargetState.CANDIDATE]. */
        val searchLeftS: Float? = null,
    ) : AiMessage

    /** Orang yang terlihat AI di frame terakhir, plus ID yang sedang dikunci AI. */
    data class Tracks(
        val seq: Long,
        val boxes: List<RemoteBox>,
        val lockedId: Int?,
        val fps: Float?,
        /** Nomor orang yang mirip target (menunggu konfirmasi), null bila tidak ada. */
        val candidateId: Int? = null,
        /** Keterangan target; null bila AI tidak mengunci siapa pun. */
        val target: RemoteTargetInfo? = null,
    ) : AiMessage
}

data class RemoteBox(
    val id: Int,
    val box: BoundingBox,
    val confidence: Float,
    /** Kemiripan dengan target 0..1. */
    val match: Float? = null,
    /** Belum dikenal (nomor sementara negatif). */
    val pending: Boolean = false,
)

/** Ciri target ("baju merah, celana hitam") dan apakah baru saja ditemukan lagi. */
data class RemoteTargetInfo(val colors: String?, val reacquired: Boolean)

/** Pesan aplikasi → AI laptop. */
sealed interface AppMessage {
    /** Dikirim sekali setelah AI tersambung. */
    data class Hello(val commandRateHz: Int, val limits: RemoteLimits) : AppMessage

    /** URL RTSP ponsel (kosong = siaran belum berjalan). Dikirim saat tersambung dan saat berubah. */
    data class Video(val rtspUrls: List<String>) : AppMessage

    /** Operator mengetuk orang di video. [id] = ID kotak dari AI yang diketuk (null bila tidak kena). */
    data class Lock(val id: Int?, val x: Float, val y: Float) : AppMessage

    data object Unlock : AppMessage

    /** Keadaan aplikasi dan drone, 5x per detik. */
    data class Status(val follow: Boolean, val drone: DroneSnapshot, val limits: RemoteLimits) : AppMessage
}

/** Batas yang ditegakkan aplikasi; dikirim ke AI supaya usulannya sejalan. */
data class RemoteLimits(val maxYawRateDps: Float, val maxForwardMps: Float, val allowForward: Boolean)

data class DroneSnapshot(
    val flying: Boolean = false,
    val virtualStick: Boolean = false,
    val altitudeM: Float = 0f,
    val batteryPercent: Int = 0,
    val headingDeg: Float = 0f,
)

object RemoteProtocol {
    const val VERSION = 2

    /** Batas jumlah kotak per pesan; sisanya diabaikan. */
    private const val MAX_BOXES = 64

    /** Batas panjang teks dari AI yang ditampilkan di layar. */
    private const val MAX_TEXT = 80

    /** Pesan dari AI. Null bila bukan JSON, tipe tidak dikenal, atau angkanya tidak valid. */
    fun decode(text: String): AiMessage? = runCatching {
        val json = Json.parseToJsonElement(text).jsonObject
        when (json.string("type")) {
            "hello" -> AiMessage.Hello(
                name = json.string("name")?.take(64) ?: "AI",
                protocol = json.number("protocol")?.toInt() ?: 0,
            )
            "cmd" -> AiMessage.Command(
                seq = json.number("seq")?.toLong() ?: return null,
                yawRateDps = json.number("yaw")?.toFloat() ?: return null,
                forwardMps = json.number("forward")?.toFloat() ?: 0f,
                // Tanpa keadaan yang jelas → anggap belum ada target (aplikasi hover).
                target = AiTargetState.fromWire(json.string("state")) ?: AiTargetState.NONE,
                searchLeftS = json.number("searchLeft")?.toFloat()?.coerceAtLeast(0f),
            )
            "tracks" -> AiMessage.Tracks(
                seq = json.number("seq")?.toLong() ?: 0L,
                boxes = (json["boxes"] as? JsonArray).orEmpty()
                    .take(MAX_BOXES)
                    .mapNotNull { (it as? JsonObject)?.toBox() },
                lockedId = json.number("locked")?.toInt(),
                fps = json.number("fps")?.toFloat(),
                candidateId = json.number("candidate")?.toInt(),
                target = (json["target"] as? JsonObject)?.let {
                    RemoteTargetInfo(colors = it.string("colors")?.take(MAX_TEXT), reacquired = it.bool("reacquired") ?: false)
                },
            )
            else -> null
        }
    }.getOrNull()

    fun encode(message: AppMessage): String = when (message) {
        is AppMessage.Hello -> buildJsonObject {
            put("type", "hello")
            put("app", "PERISAI PILOT")
            put("protocol", VERSION)
            put("rateHz", message.commandRateHz)
            putJsonObject("limits") { putLimits(message.limits) }
        }
        is AppMessage.Video -> buildJsonObject {
            put("type", "video")
            putJsonArray("rtsp") { message.rtspUrls.forEach { add(JsonPrimitive(it)) } }
        }
        is AppMessage.Lock -> buildJsonObject {
            put("type", "lock")
            message.id?.let { put("id", it) }
            put("x", message.x)
            put("y", message.y)
        }
        AppMessage.Unlock -> buildJsonObject { put("type", "unlock") }
        is AppMessage.Status -> buildJsonObject {
            put("type", "status")
            put("follow", message.follow)
            putJsonObject("drone") {
                put("flying", message.drone.flying)
                put("vs", message.drone.virtualStick)
                put("alt", message.drone.altitudeM)
                put("battery", message.drone.batteryPercent)
                put("heading", message.drone.headingDeg)
            }
            putJsonObject("limits") { putLimits(message.limits) }
        }
    }.toString()

    private fun JsonObjectBuilder.putLimits(limits: RemoteLimits) {
        put("maxYaw", limits.maxYawRateDps)
        put("maxForward", limits.maxForwardMps)
        put("allowForward", limits.allowForward)
    }

    private fun JsonObject.toBox(): RemoteBox? {
        val id = number("id")?.toInt() ?: return null
        val x = number("x")?.toFloat() ?: return null
        val y = number("y")?.toFloat() ?: return null
        val w = number("w")?.toFloat() ?: return null
        val h = number("h")?.toFloat() ?: return null
        if (w <= 0f || h <= 0f) return null
        val box = BoundingBox(x, y, x + w, y + h).clamped()
        if (box.width <= 0f || box.height <= 0f) return null
        return RemoteBox(
            id = id,
            box = box,
            confidence = (number("conf")?.toFloat() ?: 1f).coerceIn(0f, 1f),
            match = number("match")?.toFloat()?.coerceIn(0f, 1f),
            pending = bool("pending") ?: false,
        )
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

    /** Angka hingga (NaN/Infinity dan string ditolak). */
    private fun JsonObject.number(key: String): Double? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
}
