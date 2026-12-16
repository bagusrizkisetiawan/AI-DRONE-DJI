package id.co.alphanusa.perisaipilot.core.designsystem.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/** Palet PERISAI: latar navy gelap, aksen cyan, teks putih. */
private val PerisaiColorScheme = darkColorScheme(
    primary = colorPrimary,
    onPrimary = Color.Black,
    secondary = colorPrimary,
    onSecondary = Color.Black,
    tertiary = successColor,
    onTertiary = Color.Black,
    background = backgroundColor,
    onBackground = Color.White,
    surface = backgroudOverlay,
    onSurface = Color.White,
    surfaceVariant = backgroudOverlay,
    onSurfaceVariant = Color.White.copy(alpha = 0.7f),
    surfaceContainer = backgroudOverlay,
    surfaceContainerHigh = backgroudOverlay,
    error = dangerColor,
    onError = Color.Black,
)

/**
 * Tema bersama ketiga app — SELALU gelap. Layar operasi dipakai di lapangan dan
 * ketiga app lama memang selalu gelap.
 *
 * Tanpa warna dinamis (Material You): palet dari wallpaper perangkat akan
 * menimpa identitas PERISAI dan berbeda di tiap perangkat.
 *
 * `LocalContentColor` diset putih supaya `Text`/`Icon` yang berdiri di luar
 * `Surface` (mis. di atas video atau di dalam `Dialog` custom) tidak jatuh ke
 * hitam bawaan.
 */
@Composable
fun PerisaiTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PerisaiColorScheme, typography = AppTypography) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
