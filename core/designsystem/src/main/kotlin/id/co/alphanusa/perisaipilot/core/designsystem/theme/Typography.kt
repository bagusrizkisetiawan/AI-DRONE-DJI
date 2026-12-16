package id.co.alphanusa.perisaipilot.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Base = Typography()

private fun TextStyle.orbitron() = copy(fontFamily = Orbitron)

/**
 * SEMUA gaya teks memakai Orbitron. Kalau hanya sebagian yang diganti, komponen
 * Material yang memakai gaya lain (mis. `Button` → `labelLarge`) jatuh ke font
 * bawaan sistem dan terlihat beda sendiri.
 */
val AppTypography = Typography(
    displayLarge = Base.displayLarge.orbitron(),
    displayMedium = Base.displayMedium.orbitron(),
    displaySmall = Base.displaySmall.orbitron(),
    headlineLarge = Base.headlineLarge.orbitron(),
    headlineMedium = Base.headlineMedium.orbitron(),
    headlineSmall = Base.headlineSmall.orbitron(),
    titleLarge = Base.titleLarge.orbitron().copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleMedium = Base.titleMedium.orbitron(),
    titleSmall = Base.titleSmall.orbitron(),
    bodyLarge = Base.bodyLarge.orbitron().copy(fontWeight = FontWeight.Normal, fontSize = 16.sp),
    bodyMedium = Base.bodyMedium.orbitron(),
    bodySmall = Base.bodySmall.orbitron(),
    labelLarge = Base.labelLarge.orbitron(),
    labelMedium = Base.labelMedium.orbitron(),
    labelSmall = Base.labelSmall.orbitron().copy(fontWeight = FontWeight.Medium, fontSize = 14.sp),
)
