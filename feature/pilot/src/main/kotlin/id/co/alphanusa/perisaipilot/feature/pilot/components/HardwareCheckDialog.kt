package id.co.alphanusa.perisaipilot.feature.pilot.components

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.co.alphanusa.perisaipilot.core.designsystem.component.HudDivider
import id.co.alphanusa.perisaipilot.core.designsystem.component.TacticalDialog
import id.co.alphanusa.perisaipilot.core.designsystem.component.TacticalDialogTitle
import id.co.alphanusa.perisaipilot.core.designsystem.theme.HudTextStyles
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors
import id.co.alphanusa.perisaipilot.core.drone.hardware.ForwardCheck
import id.co.alphanusa.perisaipilot.core.drone.hardware.StickAxis
import id.co.alphanusa.perisaipilot.feature.pilot.pilot.HardwareCheckUi
import kotlinx.coroutines.delay

/**
 * Cek Perangkat (hanya drone asli): apakah stik RC terbaca saat Virtual Stick menyala,
 * dan apakah perintah maju benar-benar menggerakkan drone ke depan (di DJI Simulator).
 */
@Composable
fun HardwareCheckDialog(
    state: HardwareCheckUi,
    onForwardTest: () -> Unit,
    onMarkUnreadable: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    TacticalDialog(
        onDismiss = onDismiss,
        title = { TacticalDialogTitle("CEK PERANGKAT") },
        modifier = Modifier.width(560.dp),
        headerOnTop = true,
    ) {
        Column(
            Modifier
                .padding(16.dp)
                .padding(top = 42.dp),
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 250.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionTitle("STIK RC")
                Text("Lepas baling-baling. Nyalakan V-STICK di layar utama dulu, lalu buka dialog ini dan gerakkan keempat stik sampai mentok.", style = hintStyle)
                SticksSection(state)
                ResultLine(
                    label = "Hasil",
                    text = when (state.sticksReadable) {
                        true -> "Terbaca ✓"
                        false -> "Tidak terbaca ✗"
                        null -> "Belum dicek"
                    },
                    color = resultColor(state.sticksReadable),
                )

                HudDivider(vertical = false)
                SectionTitle("ARAH MAJU")
                Text("Tutup dialog ini, nyalakan DJI Simulator di Pengaturan, tekan TAKE OFF, lalu buka lagi dan tekan TES ARAH MAJU.", style = hintStyle)
                state.forwardTestRefusal?.let { Text(it, style = hintStyle.copy(color = PerisaiColors.Warning)) }
                ResultLine(
                    label = "Hasil",
                    text = when {
                        state.forwardTestRunning -> "Menguji… (2 dtk)"
                        state.forwardCheck == ForwardCheck.OK -> "Maju = depan ✓"
                        state.forwardCheck == ForwardCheck.REVERSED -> "TERBALIK ✗"
                        state.forwardCheck == ForwardCheck.WRONG_AXIS -> "SUMBU TERTUKAR ✗"
                        else -> "Belum dites"
                    },
                    color = when (state.forwardCheck) {
                        ForwardCheck.OK -> PerisaiColors.Success
                        ForwardCheck.REVERSED, ForwardCheck.WRONG_AXIS -> PerisaiColors.Danger
                        else -> PerisaiColors.OnSurface
                    },
                )
                if (!state.forwardTestRunning) {
                    state.forwardTestOutcome?.let { Text("Tes terakhir: $it", style = hintStyle.copy(color = PerisaiColors.OnSurface)) }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                PilotButton("ULANGI STIK", onClick = onReset, color = PerisaiColors.OnSurface, height = 32.dp)
                PilotButton("TANDAI TIDAK TERBACA", onClick = onMarkUnreadable, color = PerisaiColors.Warning, height = 32.dp)
                PilotButton(
                    "TES ARAH MAJU",
                    onClick = onForwardTest,
                    filled = true,
                    enabled = state.forwardTestRefusal == null && !state.forwardTestRunning,
                    height = 32.dp,
                )
            }
        }
    }
}

@Composable
private fun SticksSection(state: HardwareCheckUi) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(200)
            now = SystemClock.elapsedRealtime()
        }
    }
    val sticks = state.sticks
    Text(
        "Virtual Stick: ${if (state.virtualStickOn) "MENYALA" else "MATI"}" +
            if (sticks != null) "   ·   Terakhir berubah ${fmt((now - sticks.updatedAtMs) / 1000f, 1)} dtk lalu" else "",
        style = HudTextStyles.Value.copy(fontSize = 11.sp, color = if (state.virtualStickOn) PerisaiColors.Success else PerisaiColors.OnSurface),
    )
    if (sticks == null) {
        Text("RC tidak terhubung", style = HudTextStyles.Value.copy(fontSize = 12.sp, color = PerisaiColors.Danger))
        return
    }
    STICK_LABELS.forEach { (axis, label) ->
        StickBar(label = label, value = sticks.value(axis), seen = axis in state.seenAxes)
    }
}

/** Batang −1..1: isi dari tengah ke posisi stik. Tanda ✓ = sumbu sudah terlihat bergerak saat Virtual Stick menyala. */
@Composable
private fun StickBar(label: String, value: Float, seen: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = HudTextStyles.Value.copy(fontSize = 11.sp), modifier = Modifier.width(72.dp))
        Canvas(
            Modifier
                .weight(1f)
                .height(10.dp),
        ) {
            drawRect(PerisaiColors.Divider, size = size)
            val center = size.width / 2f
            val end = center + value.coerceIn(-1f, 1f) * center
            drawRect(PerisaiColors.Primary, topLeft = Offset(minOf(center, end), 0f), size = Size(kotlin.math.abs(end - center), size.height))
            drawRect(Color.White.copy(alpha = 0.6f), topLeft = Offset(center - 1f, 0f), size = Size(2f, size.height))
        }
        Text(
            if (seen) "✓" else "·",
            style = HudTextStyles.Value.copy(fontSize = 12.sp, color = if (seen) PerisaiColors.Success else PerisaiColors.OnSurface),
            modifier = Modifier.width(14.dp),
        )
    }
}

@Composable
private fun ResultLine(label: String, text: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = HudTextStyles.Label.copy(fontSize = 10.sp, color = PerisaiColors.OnSurface.copy(alpha = 0.7f)))
        Text(text, style = HudTextStyles.Value.copy(fontSize = 12.sp, color = color))
    }
}

private fun resultColor(ok: Boolean?): Color = when (ok) {
    true -> PerisaiColors.Success
    false -> PerisaiColors.Danger
    null -> PerisaiColors.OnSurface
}

private val hintStyle get() = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface.copy(alpha = 0.7f), fontSize = 9.sp)

private val STICK_LABELS = listOf(
    StickAxis.LEFT_HORIZONTAL to "KIRI ↔",
    StickAxis.LEFT_VERTICAL to "KIRI ↕",
    StickAxis.RIGHT_HORIZONTAL to "KANAN ↔",
    StickAxis.RIGHT_VERTICAL to "KANAN ↕",
)
