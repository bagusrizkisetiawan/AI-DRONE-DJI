package id.co.alphanusa.perisaipilot.feature.pilot.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.co.alphanusa.perisaipilot.core.designsystem.theme.HudTextStyles
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors

/**
 * Tombol bulat HUD dengan ikon vektor — padanan `HudIconButton` (:core:ui)
 * yang memakai drawable. Gaya sama: latar Surface transparan, ikon cyan,
 * cincin berwarna saat [active].
 */
@Composable
fun PilotIconButton(
    icon: ImageVector,
    label: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = PerisaiColors.Primary,
    active: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 46.dp,
) {
    Column(
        modifier = modifier.alpha(if (enabled) 1f else 0.4f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(if (active) tint.copy(alpha = 0.22f) else PerisaiColors.Surface)
                .border(1.dp, if (active) tint else PerisaiColors.Divider.copy(alpha = 0.35f), CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(size * 0.5f))
        }
        if (label != null) {
            Text(label, style = HudTextStyles.Label.copy(color = tint), textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

/** Tombol persegi taktis: garis tepi berwarna, teks Orbitron. [filled] untuk aksi utama. */
@Composable
fun PilotButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = PerisaiColors.Primary,
    filled: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 38.dp,
) {
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(if (filled) color else color.copy(alpha = 0.12f))
            .border(1.dp, color, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp)
            .height(height),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        val content = if (filled) Color(0xFF041F44) else color
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(
            text,
            style = HudTextStyles.Chip.copy(color = content, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp),
            maxLines = 1,
        )
    }
}

/** Judul seksi kecil dalam kartu, mis. "AI ASSISTANT". */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = PerisaiColors.Primary) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(text, style = HudTextStyles.Heading.copy(color = color, fontSize = 11.sp, letterSpacing = 1.2.sp))
    }
}
