package id.co.alphanusa.perisaipilot.core.designsystem.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Font angka HUD. Figma memakai Kode Mono; selama berkas fontnya belum ada di
 * res/font, pakai monospace bawaan sistem supaya lebar digit tetap stabil.
 */
val HudMono: FontFamily = FontFamily.Monospace

/** Gaya teks HUD sesuai text style Figma (nama di komentar). */
object HudTextStyles {
    /** Caption 6 — label kecil di atas nilai. */
    val Label = TextStyle(
        fontFamily = Orbitron,
        fontWeight = FontWeight.Normal,
        fontSize = 8.sp,
        lineHeight = 11.2.sp,
        color = PerisaiColors.Primary,
    )

    /** Text 7 — teks chip status. */
    val Chip = Label.copy(fontWeight = FontWeight.Medium)

    /** Heading 5 — judul kartu (nama perangkat). */
    val Title = TextStyle(
        fontFamily = Orbitron,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 14.sp,
        color = PerisaiColors.OnSurface,
    )

    /** Heading 6 — label arah mata angin besar. */
    val Heading = Title.copy(fontSize = 12.sp, lineHeight = 12.sp)

    /** Nilai angka utama di kartu. */
    val Value = TextStyle(
        fontFamily = HudMono,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 12.sp,
        color = PerisaiColors.OnSurface,
    )

    /** Satuan di samping [Value]. */
    val Unit = Value.copy(fontWeight = FontWeight.Normal, fontSize = 10.sp, lineHeight = 10.sp)

    /** Mono 5 — angka status (satelit, baterai). */
    val Status = TextStyle(
        fontFamily = HudMono,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.26.sp,
        color = PerisaiColors.OnSurface,
    )
}
