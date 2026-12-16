package id.co.alphanusa.perisaipilot.core.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * Palet warna universal PERISAI ("Color Pallete V2" di Figma). Satu sumber warna
 * untuk semua komponen dan layar baru; palet lama di Color.kt hanya dipertahankan
 * untuk layar yang belum dimigrasi.
 */
object PerisaiColors {
    /** Primary Blue 500 — label, aksen, garis. */
    val Primary = Color(0xFF02D8FA)

    /** Primary Blue 50 — nilai dan ikon di atas kartu. */
    val OnSurface = Color(0xFFE6FBFF)

    /** Success 100. */
    val Success = Color(0xFF25FF84)

    /** Danger 100. */
    val Danger = Color(0xFFFF4B4B)

    /** Tidak ada di Figma; mengikuti warna peringatan yang sudah dipakai aplikasi. */
    val Warning = Color(0xFFFFC639)

    /** Background Dark 50 — latar kartu HUD. */
    val Surface = Color(0x59041F44)

    /** Background Darker 50 — latar badge kecil di atas peta. */
    val Scrim = Color(0x80070C28)

    /** Garis pemisah di dalam kartu (Primary 50%). */
    val Divider = Color(0x8002D8FA)
}
