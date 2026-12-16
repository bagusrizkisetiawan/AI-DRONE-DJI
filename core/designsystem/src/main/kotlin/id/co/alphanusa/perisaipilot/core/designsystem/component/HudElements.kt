package id.co.alphanusa.perisaipilot.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeChild
import id.co.alphanusa.perisaipilot.core.designsystem.theme.HudTextStyles
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors

/**
 * Garis pemisah tipis di dalam kartu HUD. Vertikal mengisi tinggi baris —
 * beri `Modifier.height(IntrinsicSize.Min)` pada Row induknya.
 */
@Composable
fun HudDivider(
    modifier: Modifier = Modifier,
    vertical: Boolean = true,
    color: Color = PerisaiColors.Divider,
) {
    Box(
        modifier
            .then(
                if (vertical) {
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                } else {
                    Modifier
                        .height(1.dp)
                        .fillMaxWidth()
                },
            )
            .background(color),
    )
}

/**
 * Label kecil di atas nilai (+ satuan opsional), mis. "ALT 24,7 m".
 *
 * @param trailing opsional di kanan teks, mis. chevron penanda bisa diubah.
 */
@Composable
fun HudReadout(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = HudTextStyles.Label, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    value,
                    style = HudTextStyles.Value,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alignByBaseline(),
                )
                if (unit != null) {
                    Text(unit, style = HudTextStyles.Unit, maxLines = 1, modifier = Modifier.alignByBaseline())
                }
            }
        }
        trailing?.invoke()
    }
}

/** Chip status: titik berwarna + teks berwarna sama, mis. "READY TO FLY". */
@Composable
fun HudStatusChip(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(HudStatusChipPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(8.dp)
                .background(color, CircleShape),
        )
        Text(text, style = HudTextStyles.Chip.copy(color = color), maxLines = 1, fontSize = 12.sp)
    }
}

private val HudStatusChipPadding = PaddingValues(start = 7.dp, top = 2.dp, end = 9.dp, bottom = 2.dp)

/**
 * Tombol bulat HUD: latar kartu transparan + ikon di tengah.
 *
 * @param hazeState sama seperti [TacticalCard]: bila diisi, latar diburamkan
 *   lewat Haze dan [background] dipakai sebagai tint.
 */
@Composable
fun HudIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = PerisaiColors.Primary,
    size: Dp = 46.dp,
    iconSize: Dp = 24.dp,
    background: Color = PerisaiColors.Surface,
    hazeState: HazeState? = null,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (hazeState != null) {
                    Modifier.hazeChild(
                        state = hazeState,
                        shape = CircleShape,
                        style = HazeStyle(
                            tint = background,
                            blurRadius = TacticalCardDefaults.BlurRadius,
                            noiseFactor = 0f,
                        ),
                    )
                } else {
                    Modifier.background(background)
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(tint),
            modifier = Modifier.size(iconSize),
        )
    }
}
