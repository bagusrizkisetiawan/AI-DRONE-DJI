package id.co.alphanusa.perisaipilot.feature.pilot.connect

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.co.alphanusa.perisaipilot.core.designsystem.component.HudStatusChip
import id.co.alphanusa.perisaipilot.core.designsystem.component.TacticalCard
import id.co.alphanusa.perisaipilot.core.designsystem.theme.HudTextStyles
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors
import id.co.alphanusa.perisaipilot.core.drone.dji.DjiSdk
import id.co.alphanusa.perisaipilot.core.model.DroneLinkMode
import id.co.alphanusa.perisaipilot.feature.pilot.components.PilotButton

/** Layar awal: pilih drone DJI sungguhan atau simulator. */
@Composable
fun ConnectScreen(
    onEnter: () -> Unit,
    viewModel: ConnectViewModel = hiltViewModel(),
) {
    val djiStatus by viewModel.djiStatus.collectAsStateWithLifecycle()
    val productConnected by viewModel.djiProductConnected.collectAsStateWithLifecycle()

    // Izin lokasi diminta sebelum MSDK dijalankan (seperti PERISAI FLY): dipakai
    // DJI untuk zona terbang (FlySafe). Ditolak pun SDK tetap dijalankan.
    val context = LocalContext.current
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        afterPermission?.invoke()
        afterPermission = null
    }
    val withDjiPermissions: (() -> Unit) -> Unit = { action ->
        val missing = context.missingDjiPermissions()
        if (missing.isEmpty()) {
            action()
        } else {
            afterPermission = action
            permissionLauncher.launch(missing)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF070C28), Color(0xFF041F44)))),
    ) {
        GridBackdrop()
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("PERISAI PILOT", style = HudTextStyles.Title.copy(fontSize = 24.sp, lineHeight = 26.sp, letterSpacing = 2.sp))
                Text(
                    "AI FOLLOW-ME · DJI MOBILE SDK V5 · RTSP SERVER",
                    style = HudTextStyles.Label.copy(fontSize = 10.sp, letterSpacing = 1.5.sp),
                )
            }

            Row(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ModeCard(
                    icon = Icons.Filled.Flight,
                    title = "DRONE DJI",
                    subtitle = "Drone sungguhan lewat RC DJI (USB). Virtual Stick, telemetri, dan RTSP bawaan MSDK.",
                    accent = PerisaiColors.Primary,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    val (text, color) = djiStatus.presentation()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("SDK", style = HudTextStyles.Label, modifier = Modifier.padding(end = 6.dp))
                        HudStatusChip(text, color)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("PESAWAT", style = HudTextStyles.Label, modifier = Modifier.padding(end = 6.dp))
                        HudStatusChip(
                            if (productConnected) "TERHUBUNG" else "BELUM ADA",
                            if (productConnected) PerisaiColors.Success else PerisaiColors.OnSurface.copy(alpha = 0.6f),
                        )
                    }
                    (djiStatus as? DjiSdk.Status.Failed)?.let {
                        Text(it.message, style = HudTextStyles.Label.copy(color = PerisaiColors.Danger, fontSize = 9.sp), maxLines = 3)
                    }
                    (djiStatus as? DjiSdk.Status.Unavailable)?.let {
                        Text(it.message, style = HudTextStyles.Label.copy(color = PerisaiColors.Danger, fontSize = 9.sp), maxLines = 3)
                    }
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (djiStatus) {
                            DjiSdk.Status.NotStarted -> PilotButton(
                                "SIAPKAN SDK",
                                onClick = { withDjiPermissions(viewModel::prepareDji) },
                                modifier = Modifier.weight(1f),
                            )
                            is DjiSdk.Status.Failed -> PilotButton(
                                "COBA LAGI",
                                onClick = {
                                    withDjiPermissions {
                                        viewModel.prepareDji()
                                        viewModel.retryDji()
                                    }
                                },
                                icon = Icons.Filled.Refresh,
                                color = PerisaiColors.Warning,
                                modifier = Modifier.weight(1f),
                            )
                            else -> Unit
                        }
                        PilotButton(
                            "MASUK LIVE",
                            onClick = {
                                withDjiPermissions {
                                    viewModel.select(DroneLinkMode.LIVE)
                                    onEnter()
                                }
                            },
                            filled = djiStatus == DjiSdk.Status.Registered,
                            enabled = djiStatus !is DjiSdk.Status.Unavailable,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                ModeCard(
                    icon = Icons.Filled.ViewInAr,
                    title = "SIMULASI",
                    subtitle = "Drone virtual + empat orang (dua berpakaian sama, kadang berlari). Uji kunci target, AI follow, dan RTSP tanpa perangkat apa pun.",
                    accent = PerisaiColors.Warning,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    Bullet("Video kamera virtual 640×360 · 15 fps")
                    Bullet("Deteksi orang: posisi simulator atau ML Kit")
                    Bullet("Server RTSP lokal (H.264) di ponsel ini")
                    Spacer(Modifier.weight(1f))
                    PilotButton(
                        "MASUK SIMULASI",
                        onClick = {
                            viewModel.select(DroneLinkMode.SIMULATION)
                            onEnter()
                        },
                        color = PerisaiColors.Warning,
                        filled = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Warning, null, tint = PerisaiColors.Warning, modifier = Modifier.size(16.dp))
                Text(
                    "Prototipe. Uji di simulasi dulu, lalu DJI Simulator, baru terbang sungguhan. Operator wajib memegang RC dan siap mengambil alih.",
                    style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface, fontSize = 9.sp),
                )
            }
        }
    }
}

@Composable
private fun ModeCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    TacticalCard(modifier = modifier, accentColor = accent, contentPadding = PaddingValues(16.dp)) {
        Column(Modifier.fillMaxSize().widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(26.dp))
                Text(title, style = HudTextStyles.Title.copy(fontSize = 16.sp, color = accent))
            }
            Text(subtitle, style = HudTextStyles.Value.copy(fontSize = 12.sp, lineHeight = 16.sp, fontFamily = null))
            Spacer(Modifier.height(2.dp))
            content()
        }
    }
}

@Composable
private fun Bullet(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(5.dp).background(PerisaiColors.Warning))
        Text(text, style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface, fontSize = 10.sp))
    }
}

/** Grid tipis khas HUD sebagai latar. */
@Composable
private fun GridBackdrop() {
    Canvas(Modifier.fillMaxSize()) {
        val step = 36.dp.toPx()
        val color = PerisaiColors.Primary.copy(alpha = 0.05f)
        var x = 0f
        while (x < size.width) {
            drawLine(color, Offset(x, 0f), Offset(x, size.height), 1f)
            x += step
        }
        var y = 0f
        while (y < size.height) {
            drawLine(color, Offset(0f, y), Offset(size.width, y), 1f)
            y += step
        }
    }
}

private fun DjiSdk.Status.presentation(): Pair<String, Color> = when (this) {
    DjiSdk.Status.NotStarted -> "BELUM DIMULAI" to PerisaiColors.OnSurface.copy(alpha = 0.6f)
    DjiSdk.Status.Initializing -> "REGISTRASI…" to PerisaiColors.Warning
    DjiSdk.Status.Registered -> "TERDAFTAR" to PerisaiColors.Success
    is DjiSdk.Status.Failed -> "GAGAL" to PerisaiColors.Danger
    is DjiSdk.Status.Unavailable -> "TIDAK TERSEDIA" to PerisaiColors.Danger
}

private val DJI_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

private fun Context.missingDjiPermissions(): Array<String> =
    DJI_PERMISSIONS.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
