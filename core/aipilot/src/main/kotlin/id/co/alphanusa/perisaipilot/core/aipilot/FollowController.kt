package id.co.alphanusa.perisaipilot.core.aipilot

import kotlin.math.abs

/**
 * Mengubah posisi target di layar menjadi perintah gerak (kontrol proporsional).
 *
 * - Target di kanan frame → putar kanan; di kiri → putar kiri.
 * - Kotak target lebih kecil dari [FollowConfig.desiredTargetHeight] → maju;
 *   lebih besar → mundur (maks separuh kecepatan maju).
 * - Maju diredam saat target jauh dari tengah: hadapkan dulu, baru kejar.
 */
class FollowController {
    fun compute(target: BoundingBox, config: FollowConfig): StickCommand {
        val errorX = ((target.centerX - 0.5f) / 0.5f).coerceIn(-1f, 1f)
        val yaw = applyDeadzone(errorX, config.horizontalDeadzone) * config.yawGainDps

        val forward = if (config.allowForward) {
            // + = target terlalu kecil (terlalu jauh) → maju.
            val errorSize = config.desiredTargetHeight - target.height
            val raw = applyDeadzone(errorSize, config.sizeDeadzone) * config.forwardGainMps
            raw * (1f - abs(errorX)).coerceAtLeast(0f)
        } else {
            0f
        }

        return StickCommand(
            forwardMps = forward.coerceIn(-config.maxForwardMps * BACKWARD_RATIO, config.maxForwardMps),
            yawRateDps = yaw.coerceIn(-config.maxYawRateDps, config.maxYawRateDps),
        )
    }

    private fun applyDeadzone(value: Float, deadzone: Float): Float = when {
        abs(value) <= deadzone -> 0f
        value > 0f -> value - deadzone
        else -> value + deadzone
    }

    companion object {
        /** Mundur menjauhi orang dibatasi separuh kecepatan maju. */
        const val BACKWARD_RATIO = 0.5f
    }
}
