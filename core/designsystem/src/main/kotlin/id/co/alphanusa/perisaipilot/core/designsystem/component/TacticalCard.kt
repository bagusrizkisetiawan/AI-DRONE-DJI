package id.co.alphanusa.perisaipilot.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import id.co.alphanusa.perisaipilot.core.designsystem.R
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors

/**
 * Kartu HUD PERISAI: latar gelap transparan (opsional buram lewat Haze),
 * sudut membulat, dan aksen [R.drawable.accent_card] di keempat sudut.
 * Hanya bingkai — isi kartu sepenuhnya diatur pemanggil lewat [content].
 *
 * @param hazeState state yang sama dengan `Modifier.haze(state)` pada konten
 *   di belakang kartu. Null = tanpa blur, cukup latar [backgroundColor].
 * @param backgroundColor latar kartu; saat blur aktif dipakai sebagai tint.
 * @param accentColor warna aksen sudut.
 * @param accentSize ukuran tiap aksen sudut.
 * @param contentPadding jarak isi dari tepi kartu.
 * @param onClick opsional, membuat seluruh kartu bisa diklik.
 */
@Composable
fun TacticalCard(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    shape: Shape = TacticalCardDefaults.Shape,
    backgroundColor: Color = TacticalCardDefaults.BackgroundColor,
    accentColor: Color = PerisaiColors.Primary,
    accentSize: Dp = TacticalCardDefaults.AccentSize,
    contentPadding: PaddingValues = TacticalCardDefaults.ContentPadding,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    // Box luar TIDAK di-clip agar TacticalCorners tidak terpotong sudut rounded-nya
    Box(modifier = modifier) {
        // Layer latar + blur + klik yang mengikuti `shape`
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(shape)
                .then(
                    if (hazeState != null) {
                        Modifier.hazeChild(
                            state = hazeState,
                            shape = shape,
                            style = HazeStyle(
                                tint = backgroundColor,
                                blurRadius = TacticalCardDefaults.BlurRadius,
                                noiseFactor = 0f,
                            ),
                        )
                    } else {
                        Modifier.background(backgroundColor)
                    },
                )
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        )

        // Konten kartu
        Box(
            modifier = Modifier
                .clip(shape)
                .padding(contentPadding),
            content = content,
        )

        // Aksen sudut berada di luar layer yang di-clip
        TacticalCorners(
            color = accentColor,
            size = accentSize,
        )
    }
}

/**
 * Aksen [R.drawable.accent_card] di keempat sudut [BoxScope] pemanggil. Dipakai
 * [TacticalCard], dan oleh kartu yang isinya memenuhi bingkai (mis. peta).
 */
@Composable
fun BoxScope.TacticalCorners(
    color: Color = PerisaiColors.Primary,
    size: Dp = TacticalCardDefaults.AccentSize,
) {
    // Vektor aslinya sudut kiri-bawah; sudut lain dicerminkan.
    Corner(Alignment.BottomStart, size, color, scaleX = 1f, scaleY = 1f)
    Corner(Alignment.BottomEnd, size, color, scaleX = -1f, scaleY = 1f)
    Corner(Alignment.TopStart, size, color, scaleX = 1f, scaleY = -1f)
    Corner(Alignment.TopEnd, size, color, scaleX = -1f, scaleY = -1f)
}

@Composable
private fun BoxScope.Corner(
    alignment: Alignment,
    size: Dp,
    color: Color,
    scaleX: Float,
    scaleY: Float,
) {
    Image(
        painter = painterResource(R.drawable.accent_card),
        contentDescription = null,
        colorFilter = ColorFilter.tint(color),
        modifier = Modifier
            .align(alignment)
            .size(size)
            .scale(scaleX, scaleY),
    )
}

object TacticalCardDefaults {
    val Shape = RoundedCornerShape(6.dp)
    val BackgroundColor = PerisaiColors.Surface
    val AccentSize = 14.dp
    val BlurRadius = 16.dp
    val ContentPadding = PaddingValues(10.dp)
}

// ── Preview ──────────────────────────────────────────────────────────────────

/** Isi contoh: dua readout dipisah garis, seperti kartu telemetri. */
@Composable
private fun SampleContent() {
    Row(
        modifier = Modifier.height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HudReadout(label = "ALT", value = "24,7", unit = "m")
        HudDivider()
        HudReadout(label = "H-SPD", value = "2", unit = "m/s")
    }
}

@Preview(name = "Tanpa blur", widthDp = 320, heightDp = 120)
@Composable
private fun TacticalCardPlainPreview() {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF6F8CA8)),
        contentAlignment = Alignment.Center,
    ) {
        TacticalCard { SampleContent() }
    }
}

/**
 * Dengan Haze di atas latar bergaris. Renderer preview Android Studio tidak
 * menjalankan RenderEffect, jadi blur biasanya hanya tampil sebagai tint —
 * blur sungguhan dilihat di perangkat Android 12+.
 */
@Preview(name = "Dengan Haze", widthDp = 320, heightDp = 120)
@Composable
private fun TacticalCardHazePreview() {
    val hazeState = remember { HazeState() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .haze(hazeState)
                .background(
                    Brush.linearGradient(
                        0f to Color(0xFF8FB3D9),
                        0.25f to Color(0xFF3E5F80),
                        0.5f to Color(0xFFC9D6E3),
                        0.75f to Color(0xFF2B4560),
                        1f to Color(0xFF8FB3D9),
                    ),
                ),
        )
        TacticalCard(hazeState = hazeState) { SampleContent() }
    }
}
