package id.co.alphanusa.perisaipilot.feature.pilot.components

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.co.alphanusa.perisaipilot.core.aipilot.FollowConfig
import id.co.alphanusa.perisaipilot.core.designsystem.component.HudDivider
import id.co.alphanusa.perisaipilot.core.designsystem.component.TacticalDialog
import id.co.alphanusa.perisaipilot.core.designsystem.component.TacticalDialogTitle
import id.co.alphanusa.perisaipilot.core.designsystem.theme.HudTextStyles
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors
import id.co.alphanusa.perisaipilot.core.remote.RemoteConfig
import id.co.alphanusa.perisaipilot.core.rtsp.RtspConfig

/** Pengaturan AI follow, AI laptop, RTSP, dan DJI Simulator. Perubahan berlaku saat "TERAPKAN". */
@Composable
fun PilotSettingsDialog(
    followConfig: FollowConfig,
    rtspConfig: RtspConfig,
    remoteConfig: RemoteConfig,
    vendorSimulatorAvailable: Boolean,
    vendorSimulatorEnabled: Boolean,
    hardwareCheckAvailable: Boolean,
    onApply: (FollowConfig, RtspConfig, RemoteConfig) -> Unit,
    onVendorSimulator: (Boolean) -> Unit,
    onHardwareCheck: () -> Unit,
    onDismiss: () -> Unit,
) {
    var follow by remember { mutableStateOf(followConfig) }
    var port by remember { mutableStateOf(rtspConfig.port.toString()) }
    var user by remember { mutableStateOf(rtspConfig.username) }
    var pass by remember { mutableStateOf(rtspConfig.password) }
    var remotePort by remember { mutableStateOf(remoteConfig.port.toString()) }
    var remoteToken by remember { mutableStateOf(remoteConfig.token) }

    TacticalDialog(
        onDismiss = onDismiss,
        title = { TacticalDialogTitle("PENGATURAN PILOT") },
        modifier = Modifier.width(560.dp),
        headerOnTop = true,
    ) {
        // Pola konten TacticalDialog: padding atas memberi ruang untuk header (judul + X).
        Column(
            Modifier
                .padding(16.dp)
                .padding(top = 42.dp),
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 250.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionTitle("AI FOLLOW")
                SwitchRow(
                    title = "Izinkan maju / mundur",
                    subtitle = "Mati = putar saja (disarankan untuk uji di dalam ruangan).",
                    checked = follow.allowForward,
                    onChange = { follow = follow.copy(allowForward = it) },
                )
                SliderRow("Laju putar maks", "${follow.maxYawRateDps.toInt()} °/s", follow.maxYawRateDps, 10f..60f) {
                    follow = follow.copy(maxYawRateDps = it)
                }
                SliderRow("Kecepatan maju maks", "${fmt(follow.maxForwardMps, 1)} m/s", follow.maxForwardMps, 0.3f..3f) {
                    follow = follow.copy(maxForwardMps = it)
                }
                SliderRow("Ukuran target (jarak jaga)", "${(follow.desiredTargetHeight * 100).toInt()}% tinggi layar", follow.desiredTargetHeight, 0.2f..0.7f) {
                    follow = follow.copy(desiredTargetHeight = it)
                }

                HudDivider(vertical = false)
                SectionTitle("AI LAPTOP")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field("Port WebSocket", remotePort, { remotePort = it.filter(Char::isDigit).take(5) }, Modifier.width(130.dp), KeyboardType.Number)
                    Field("Token", remoteToken, { remoteToken = it.filter(Char::isLetterOrDigit).take(64) }, Modifier.weight(1f))
                    PilotButton("ACAK", onClick = { remoteToken = RemoteConfig.newToken() }, height = 32.dp)
                }
                Text("Token 4–64 huruf/angka. Mengubah port/token memutus AI yang sedang tersambung.", style = labelStyle)

                HudDivider(vertical = false)
                SectionTitle("RTSP SERVER")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Port", port, { port = it.filter(Char::isDigit).take(5) }, Modifier.width(90.dp), KeyboardType.Number)
                    Field("Username", user, { user = it.trim() }, Modifier.weight(1f))
                    Field("Password", pass, { pass = it.trim() }, Modifier.weight(1f))
                }
                Text("Berlaku saat siaran dimulai ulang. Kosongkan username untuk tanpa autentikasi.", style = labelStyle)

                if (vendorSimulatorAvailable || hardwareCheckAvailable) {
                    HudDivider(vertical = false)
                    SectionTitle("DJI")
                }
                if (vendorSimulatorAvailable) {
                    SwitchRow(
                        title = "DJI Simulator",
                        subtitle = "Drone tersambung tetapi motor tidak berputar. Untuk uji Virtual Stick dengan drone di meja.",
                        checked = vendorSimulatorEnabled,
                        onChange = onVendorSimulator,
                    )
                }
                if (hardwareCheckAvailable) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Cek Perangkat", style = HudTextStyles.Value.copy(fontSize = 12.sp))
                            Text("Stik RC terbaca saat Virtual Stick? Arah maju benar? Ulangi kalau ganti drone atau RC.", style = labelStyle)
                        }
                        Spacer(Modifier.width(8.dp))
                        PilotButton("CEK PERANGKAT", onClick = onHardwareCheck, height = 32.dp)
                    }
                }
            }

            // Tombol aksi di luar area scroll supaya selalu terlihat.
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                PilotButton("BATAL", onClick = onDismiss, color = PerisaiColors.OnSurface)
                PilotButton(
                    "TERAPKAN",
                    filled = true,
                    onClick = {
                        val rtsp = RtspConfig(
                            port = port.toIntOrNull()?.takeIf { it in 1024..65535 } ?: RtspConfig.DEFAULT_PORT,
                            username = user,
                            password = pass,
                        )
                        val remote = remoteConfig.copy(
                            port = remotePort.toIntOrNull()?.takeIf { it in 1024..65535 } ?: RemoteConfig.DEFAULT_PORT,
                            token = remoteToken.takeIf(RemoteConfig::isValidToken) ?: remoteConfig.token,
                        )
                        onApply(follow, rtsp, remote)
                    },
                )
            }
        }
    }
}

private val labelStyle get() = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface.copy(alpha = 0.7f), fontSize = 9.sp)

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = HudTextStyles.Value.copy(fontSize = 12.sp))
            Text(subtitle, style = labelStyle)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = PerisaiColors.Primary, checkedThumbColor = PerisaiColors.OnSurface),
        )
    }
}

@Composable
private fun SliderRow(title: String, value: String, current: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row {
            Text(title, style = HudTextStyles.Value.copy(fontSize = 12.sp), modifier = Modifier.weight(1f))
            Text(value, style = HudTextStyles.Value.copy(fontSize = 12.sp, color = PerisaiColors.Primary))
        }
        Slider(
            value = current.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = PerisaiColors.Primary, activeTrackColor = PerisaiColors.Primary),
        )
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 10.sp) },
        singleLine = true,
        modifier = modifier,
        textStyle = HudTextStyles.Value.copy(fontSize = 12.sp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = PerisaiColors.Primary,
            unfocusedBorderColor = PerisaiColors.Divider,
            focusedLabelColor = PerisaiColors.Primary,
            cursorColor = PerisaiColors.Primary,
        ),
    )
}
