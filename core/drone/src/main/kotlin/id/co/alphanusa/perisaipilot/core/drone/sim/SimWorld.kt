package id.co.alphanusa.perisaipilot.core.drone.sim

import id.co.alphanusa.perisaipilot.core.aipilot.BoundingBox
import id.co.alphanusa.perisaipilot.core.aipilot.StickCommand
import id.co.alphanusa.perisaipilot.core.model.FlightStatus
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random

/** Orang virtual yang berjalan (kadang berlari) acak di lapangan simulasi. */
internal class SimPerson(
    val id: Int,
    var x: Float,
    var y: Float,
    var headingRad: Float,
    var speedMps: Float,
    val shirtColor: Int,
    val pantsColor: Int,
    val heightM: Float,
) {
    var turnTimerS: Float = 0f
}

/** Satu titik hasil proyeksi kamera: koordinat piksel + kedalaman (m). */
internal data class Projected(val u: Float, val v: Float, val depth: Float)

/**
 * Dunia simulasi: fisika drone sederhana + orang berjalan + kamera pinhole.
 * Tanpa android.* — kerangka koordinat: x = timur, y = utara, z = atas (meter);
 * yaw 0° = menghadap utara, positif searah jarum jam.
 */
internal class SimWorld(
    private val random: Random = Random(7),
    val imageWidth: Int = 640,
    val imageHeight: Int = 360,
    horizontalFovDeg: Float = 70f,
    /** Sudut gimbal (negatif = menunduk). */
    val gimbalPitchDeg: Float = -12f,
) {
    val focalPx: Float = (imageWidth / 2f) / tan(Math.toRadians(horizontalFovDeg / 2.0).toFloat())

    // --- status drone ---
    var x = 0f
    var y = -9f
    var altitude = 0f
    var yawDeg = 0f
    var forwardVel = 0f
    var rightVel = 0f
    var verticalVel = 0f
    var yawRate = 0f
    var status = FlightStatus.LANDED
        private set
    var battery = 100f
        private set

    val people: List<SimPerson> = List(PEOPLE) { index ->
        val (shirt, pants) = OUTFITS[index % OUTFITS.size]
        SimPerson(
            id = index + 1,
            x = -4f + index * 4f,
            y = 1f + random.nextFloat() * 3f,
            headingRad = random.nextFloat() * TWO_PI,
            speedMps = 0.5f + random.nextFloat() * 0.6f,
            shirtColor = shirt,
            pantsColor = pants,
            heightM = 1.6f + random.nextFloat() * 0.25f,
        )
    }

    val isAirborne: Boolean
        get() = status == FlightStatus.FLYING || status == FlightStatus.HOVERING ||
            status == FlightStatus.TAKING_OFF || status == FlightStatus.LANDING

    fun takeOff(): Boolean {
        if (status != FlightStatus.LANDED) return false
        status = FlightStatus.TAKING_OFF
        return true
    }

    fun land(): Boolean {
        if (!isAirborne || status == FlightStatus.LANDING) return false
        status = FlightStatus.LANDING
        return true
    }

    /** Majukan dunia [dt] detik. [command] = perintah Virtual Stick (HOVER bila tidak ada). */
    fun step(dt: Float, command: StickCommand) {
        stepPeople(dt)

        val target = when (status) {
            FlightStatus.FLYING, FlightStatus.HOVERING -> command
            else -> StickCommand.HOVER
        }
        val a = 1f - exp(-dt / VELOCITY_TAU)
        val ay = 1f - exp(-dt / YAW_TAU)
        forwardVel += (target.forwardMps - forwardVel) * a
        rightVel += (target.rightMps - rightVel) * a
        yawRate += (target.yawRateDps - yawRate) * ay

        verticalVel = when (status) {
            FlightStatus.TAKING_OFF -> if (altitude < TAKEOFF_ALTITUDE) CLIMB_RATE else 0f
            FlightStatus.LANDING -> -CLIMB_RATE
            FlightStatus.FLYING, FlightStatus.HOVERING -> target.upMps
            else -> 0f
        }

        val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
        // Maju sepanjang hidung (sin, cos), kanan tegak lurus (cos, -sin).
        x += (forwardVel * sin(yawRad) + rightVel * cos(yawRad)) * dt
        y += (forwardVel * cos(yawRad) - rightVel * sin(yawRad)) * dt
        altitude = (altitude + verticalVel * dt).coerceIn(0f, MAX_ALTITUDE)
        yawDeg = normalizeDeg(yawDeg + yawRate * dt)

        when (status) {
            FlightStatus.TAKING_OFF -> if (altitude >= TAKEOFF_ALTITUDE) status = FlightStatus.HOVERING
            FlightStatus.LANDING -> if (altitude <= 0f) {
                status = FlightStatus.LANDED
                forwardVel = 0f
                rightVel = 0f
                yawRate = 0f
            }
            FlightStatus.FLYING, FlightStatus.HOVERING -> {
                val moving = abs(forwardVel) > 0.05f || abs(rightVel) > 0.05f || abs(yawRate) > 1f
                status = if (moving) FlightStatus.FLYING else FlightStatus.HOVERING
            }
            else -> Unit
        }
        if (isAirborne) battery = max(0f, battery - dt * BATTERY_DRAIN_PER_S)
    }

    private fun stepPeople(dt: Float) {
        for (person in people) {
            person.turnTimerS -= dt
            if (person.turnTimerS <= 0f) {
                person.headingRad += (random.nextFloat() - 0.5f) * 1.6f
                val roll = random.nextFloat()
                if (roll < RUN_CHANCE) {
                    // Berlari sebentar: uji AI mengejar / mencari orang yang cepat keluar frame.
                    person.speedMps = RUN_MIN_MPS + random.nextFloat() * (RUN_MAX_MPS - RUN_MIN_MPS)
                    person.turnTimerS = 2f + random.nextFloat() * 2f
                } else {
                    person.speedMps = if (roll < RUN_CHANCE + STAND_CHANCE) 0f else 0.4f + random.nextFloat() * 0.9f
                    person.turnTimerS = 2f + random.nextFloat() * 4f
                }
            }
            person.x += sin(person.headingRad) * person.speedMps * dt
            person.y += cos(person.headingRad) * person.speedMps * dt
            // Pantulkan di batas lapangan.
            if (abs(person.x) > FIELD_HALF) {
                person.x = person.x.coerceIn(-FIELD_HALF, FIELD_HALF)
                person.headingRad = -person.headingRad
            }
            if (abs(person.y) > FIELD_HALF) {
                person.y = person.y.coerceIn(-FIELD_HALF, FIELD_HALF)
                person.headingRad = PI - person.headingRad
            }
        }
    }

    // --- kamera ---

    private val cameraHeight: Float get() = altitude + CAMERA_OFFSET_M

    /** Proyeksikan titik dunia ke piksel; null bila di belakang kamera. */
    fun project(px: Float, py: Float, pz: Float): Projected? {
        val yaw = Math.toRadians(yawDeg.toDouble())
        val pitch = Math.toRadians(gimbalPitchDeg.toDouble())
        val dx = (px - x).toDouble()
        val dy = (py - y).toDouble()
        val dz = (pz - cameraHeight).toDouble()
        val sy = sin(yaw)
        val cy = cos(yaw)
        val sp = sin(pitch)
        val cp = cos(pitch)
        val xc = dx * cy - dy * sy
        val zc = dx * sy * cp + dy * cy * cp + dz * sp
        val yc = -dx * sy * sp - dy * cy * sp + dz * cp
        if (zc < NEAR_PLANE) return null
        val u = imageWidth / 2f + focalPx * (xc / zc).toFloat()
        val v = imageHeight / 2f - focalPx * (yc / zc).toFloat()
        return Projected(u, v, zc.toFloat())
    }

    /** Baris horizon pada gambar (piksel). */
    val horizonV: Float
        get() = imageHeight / 2f + focalPx * tan(Math.toRadians(gimbalPitchDeg.toDouble())).toFloat()

    /** Kotak orang pada gambar (ternormalisasi) bila cukup terlihat. */
    fun personBox(person: SimPerson): BoundingBox? {
        val feet = project(person.x, person.y, 0f) ?: return null
        val head = project(person.x, person.y, person.heightM) ?: return null
        val halfWidth = focalPx * PERSON_HALF_WIDTH_M / feet.depth
        val left = feet.u - halfWidth
        val right = feet.u + halfWidth
        val top = head.v
        val bottom = feet.v
        val clippedLeft = max(0f, left)
        val clippedRight = min(imageWidth.toFloat(), right)
        val clippedTop = max(0f, top)
        val clippedBottom = min(imageHeight.toFloat(), bottom)
        if (clippedRight <= clippedLeft || clippedBottom <= clippedTop) return null
        val visibleFraction = ((clippedRight - clippedLeft) * (clippedBottom - clippedTop)) / ((right - left) * (bottom - top))
        if (visibleFraction < MIN_VISIBLE_FRACTION || bottom - top < MIN_BOX_PX) return null
        return BoundingBox.fromPixels(clippedLeft, clippedTop, clippedRight, clippedBottom, imageWidth, imageHeight)
    }

    fun distanceTo(person: SimPerson): Float {
        val dx = person.x - x
        val dy = person.y - y
        return sqrt(dx * dx + dy * dy)
    }

    /** Arah orang relatif hidung drone (derajat, + = kanan). */
    fun bearingTo(person: SimPerson): Float {
        val absolute = Math.toDegrees(atan2((person.x - x).toDouble(), (person.y - y).toDouble())).toFloat()
        return normalizeDeg(absolute - yawDeg)
    }

    companion object {
        /** Empat orang; orang #2 dan #4 berpakaian sama (uji KANDIDAT). */
        const val PEOPLE = 4
        const val RUN_CHANCE = 0.15f
        const val STAND_CHANCE = 0.15f
        const val RUN_MIN_MPS = 3f
        const val RUN_MAX_MPS = 5f
        const val TAKEOFF_ALTITUDE = 2.5f
        const val CLIMB_RATE = 1.0f
        const val MAX_ALTITUDE = 30f
        const val VELOCITY_TAU = 0.45f
        const val YAW_TAU = 0.25f
        const val FIELD_HALF = 14f
        const val CAMERA_OFFSET_M = 0.15f
        const val NEAR_PLANE = 0.3
        const val PERSON_HALF_WIDTH_M = 0.25f
        const val MIN_VISIBLE_FRACTION = 0.45f
        const val MIN_BOX_PX = 12f
        const val BATTERY_DRAIN_PER_S = 1f / 18f

        // Origin peta simulasi (Monas, Jakarta) untuk telemetri GPS palsu.
        const val ORIGIN_LAT = -6.1754
        const val ORIGIN_LON = 106.8272

        private const val PI = Math.PI.toFloat()
        private const val TWO_PI = (Math.PI * 2).toFloat()

        /** (baju, celana). Orang #2 dan #4 kembar. */
        private val OUTFITS = arrayOf(
            0xFFE53935.toInt() to 0xFF212121.toInt(), // baju merah, celana hitam
            0xFF1E88E5.toInt() to 0xFF9E8A6A.toInt(), // baju biru, celana krem
            0xFFFDD835.toInt() to 0xFF1A237E.toInt(), // baju kuning, celana biru tua
            0xFF1E88E5.toInt() to 0xFF9E8A6A.toInt(), // kembar orang #2
        )

        fun normalizeDeg(deg: Float): Float {
            var d = deg % 360f
            if (d > 180f) d -= 360f
            if (d < -180f) d += 360f
            return d
        }
    }
}
