package id.co.alphanusa.perisaipilot.feature.pilot.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.co.alphanusa.perisaipilot.core.aipilot.AiPilotState
import id.co.alphanusa.perisaipilot.core.aipilot.LABEL_PERSON
import id.co.alphanusa.perisaipilot.core.aipilot.PilotStatus
import id.co.alphanusa.perisaipilot.core.designsystem.component.HudDivider
import id.co.alphanusa.perisaipilot.core.designsystem.component.HudReadout
import id.co.alphanusa.perisaipilot.core.designsystem.component.HudStatusChip
import id.co.alphanusa.perisaipilot.core.designsystem.component.TacticalCard
import id.co.alphanusa.perisaipilot.core.designsystem.theme.HudTextStyles
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors
import id.co.alphanusa.perisaipilot.core.drone.VirtualStickStatus
import id.co.alphanusa.perisaipilot.core.remote.RemoteConfig
import id.co.alphanusa.perisaipilot.core.remote.RemoteLinkStats
import id.co.alphanusa.perisaipilot.core.remote.RemoteServerState
import id.co.alphanusa.perisaipilot.core.rtsp.RtspServerState
import id.co.alphanusa.perisaipilot.feature.pilot.pilot.DetectorKind
import java.util.Locale

/** Kartu AI ASSISTANT: pilihan otak AI, status, target terkunci, tombol follow, dan perintah yang sedang dikirim. */
@Composable
fun AiPanel(
    ai: AiPilotState,
    virtualStick: VirtualStickStatus,
    detector: DetectorKind,
    availableDetectors: List<DetectorKind>,
    onSelectDetector: (DetectorKind) -> Unit,
    onToggleFollow: () -> Unit,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (statusText, statusColor) = ai.statusPresentation(System.currentTimeMillis())
    TacticalCard(modifier = modifier, accentColor = statusColor) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("AI ASSISTANT", icon = Icons.Filled.SmartToy)
            SegmentedChoice(
                options = availableDetectors,
                selected = detector,
                label = DetectorKind::shortLabel,
                onSelect = onSelectDetector,
            )
            Text(
                detector.description,
                style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface.copy(alpha = 0.7f), fontSize = 9.sp),
            )
            HudStatusChip(statusText, statusColor)
            ai.targetDescription?.let {
                Text("Ciri: $it", style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface, fontSize = 9.sp))
            }
            if (ai.status == PilotStatus.CANDIDATE) {
                Text(
                    "Ada orang mirip target. Ketuk kotak \"mirip\" bila itu orangnya.",
                    style = HudTextStyles.Label.copy(color = PerisaiColors.Warning, fontSize = 9.sp),
                )
            }

            val persons = ai.tracks.count { it.label == LABEL_PERSON }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HudReadout("TARGET", ai.lockedId?.let { "#$it" } ?: "—")
                HudDivider()
                HudReadout("ORANG", "$persons")
                HudDivider()
                HudReadout("DETEKSI", fmt(ai.detectionFps, 0), unit = "fps")
            }

            if (ai.lockedId == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.PersonSearch, null, tint = PerisaiColors.Warning, modifier = Modifier.size(16.dp))
                    Text(
                        "Ketuk kotak orang di video untuk mengunci target.",
                        style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface, fontSize = 9.sp),
                    )
                }
            } else {
                val following = ai.followEnabled
                PilotButton(
                    text = if (following) "HENTIKAN FOLLOW" else "MULAI FOLLOW",
                    onClick = onToggleFollow,
                    color = if (following) PerisaiColors.Warning else PerisaiColors.Success,
                    filled = !following,
                    icon = if (following) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    modifier = Modifier.fillMaxWidth(),
                )
                PilotButton(
                    text = "LEPAS KUNCI",
                    onClick = onUnlock,
                    icon = Icons.Filled.LockOpen,
                    modifier = Modifier.fillMaxWidth(),
                    height = 32.dp,
                )
            }

            HudDivider(vertical = false)
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HudReadout("YAW", fmt(ai.command.yawRateDps, 0), unit = "°/s")
                HudDivider()
                HudReadout("MAJU", fmt(ai.command.forwardMps, 1), unit = "m/s")
                HudDivider()
                HudReadout("V-STICK", if (virtualStick.enabled) "ON" else "OFF")
            }
            Text(
                if (ai.config.allowForward) "Mode: putar + maju/mundur" else "Mode: putar saja (aman indoor)",
                style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface.copy(alpha = 0.7f)),
            )
        }
    }
}

/**
 * Kartu AI LAPTOP: alamat WebSocket + token untuk AI Python, dan kesehatan
 * sambungannya (laju perintah dan umur perintah terakhir).
 */
@Composable
fun RemotePanel(
    state: RemoteServerState,
    stats: RemoteLinkStats,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val (label, color) = when (state) {
        RemoteServerState.Stopped -> "MATI" to PerisaiColors.OnSurface.copy(alpha = 0.6f)
        RemoteServerState.Starting -> "MEMULAI" to PerisaiColors.Warning
        is RemoteServerState.Running -> if (state.client == null) "MENUNGGU AI" to PerisaiColors.Warning else "TERSAMBUNG" to PerisaiColors.Success
        is RemoteServerState.Error -> "GALAT" to PerisaiColors.Danger
    }
    TacticalCard(modifier = modifier, accentColor = color) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("AI LAPTOP", icon = Icons.Filled.Lan)
                Spacer(Modifier.weight(1f))
                HudStatusChip(label, color)
            }
            when (state) {
                is RemoteServerState.Running -> {
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HudReadout("TOKEN", state.token)
                        if (state.client != null) {
                            HudDivider()
                            HudReadout("AI", state.client!!)
                        }
                    }
                    stats.protocolMismatch?.let {
                        Text(protocolNotice(it), style = HudTextStyles.Label.copy(color = PerisaiColors.Danger, fontSize = 9.sp))
                    }
                    if (state.client == null) {
                        val command = state.urls.firstOrNull()?.let(::laptopCommand)
                        Text("Jalankan di laptop (WiFi yang sama):", style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface, fontSize = 9.sp))
                        if (command != null) CopyableText(command) { clipboard.setText(AnnotatedString(command)) }
                    } else {
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            HudReadout("PERINTAH", fmt(stats.commandRateHz, 0), unit = "Hz")
                            HudDivider()
                            HudReadout("UMUR", stats.commandAgeMs?.toString() ?: "—", unit = "ms")
                        }
                        stats.aiName?.let {
                            Text(it, style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface.copy(alpha = 0.7f), fontSize = 9.sp))
                        }
                    }
                    state.urls.forEach { url -> CopyableText(url) { clipboard.setText(AnnotatedString(url)) } }
                    if (state.urls.isEmpty()) {
                        Text("Ponsel belum tersambung ke WiFi.", style = HudTextStyles.Label.copy(color = PerisaiColors.Warning, fontSize = 9.sp))
                    }
                }
                is RemoteServerState.Error -> Text(state.message, style = HudTextStyles.Label.copy(color = PerisaiColors.Danger, fontSize = 9.sp))
                else -> Text(
                    "Menyiapkan server untuk AI laptop…",
                    style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface, fontSize = 9.sp),
                )
            }
        }
    }
}

/** Perintah Python untuk laptop dari URL `ws://host:port/...`. */
private fun laptopCommand(url: String): String {
    val hostPort = url.removePrefix("ws://").substringBefore('/')
    val host = hostPort.substringBefore(':')
    val port = hostPort.substringAfter(':', "").toIntOrNull()
    val token = url.substringAfter("token=", "")
    val portArg = if (port != null && port != RemoteConfig.DEFAULT_PORT) " --ws-port $port" else ""
    return "python pilot_ai.py --app $host --token $token$portArg"
}

@Composable
private fun CopyableText(text: String, onCopy: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCopy),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text,
            style = HudTextStyles.Value.copy(fontSize = 10.sp, color = PerisaiColors.Primary),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.Filled.ContentCopy, "Salin", tint = PerisaiColors.Primary, modifier = Modifier.size(14.dp))
    }
}

/** Pilihan kecil berderet (gaya tombol taktis PERISAI). */
@Composable
private fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(4.dp)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val active = option == selected
            val color = PerisaiColors.Primary
            Text(
                label(option),
                style = HudTextStyles.Chip.copy(
                    color = if (active) Color(0xFF041F44) else color,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (active) color else color.copy(alpha = 0.12f))
                    .border(1.dp, color, shape)
                    .clickable { onSelect(option) }
                    .padding(vertical = 6.dp),
            )
        }
    }
}

private val DetectorKind.shortLabel: String
    get() = when (this) {
        DetectorKind.SIMULATOR -> "SIM"
        DetectorKind.ML_KIT -> "ML KIT"
        DetectorKind.REMOTE -> "LAPTOP"
    }

private val DetectorKind.description: String
    get() = when (this) {
        DetectorKind.SIMULATOR -> "Di ponsel: posisi orang dari simulator."
        DetectorKind.ML_KIT -> "Di ponsel: ML Kit membaca video."
        DetectorKind.REMOTE -> "Di laptop: AI Python membaca RTSP, perintah lewat WebSocket."
    }

/** Kartu RTSP SERVER: URL untuk klien eksternal (VLC/ffmpeg/AI Python) + tombol start/stop. */
@Composable
fun RtspPanel(
    state: RtspServerState,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val (label, color) = when (state) {
        RtspServerState.Stopped -> "MATI" to PerisaiColors.OnSurface.copy(alpha = 0.6f)
        RtspServerState.Starting -> "MEMULAI" to PerisaiColors.Warning
        is RtspServerState.Running -> "SIARAN" to PerisaiColors.Success
        is RtspServerState.Error -> "GALAT" to PerisaiColors.Danger
    }
    TacticalCard(modifier = modifier, accentColor = color) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("RTSP SERVER", icon = Icons.Filled.Sensors)
                Spacer(Modifier.weight(1f))
                HudStatusChip(label, color)
            }
            when (state) {
                is RtspServerState.Running -> {
                    state.urls.forEach { url ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { clipboard.setText(AnnotatedString(url)) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                url,
                                style = HudTextStyles.Value.copy(fontSize = 10.sp, color = PerisaiColors.Primary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.Filled.ContentCopy, "Salin URL", tint = PerisaiColors.Primary, modifier = Modifier.size(14.dp))
                        }
                    }
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HudReadout("KLIEN", if (state.clients < 0) "—" else "${state.clients}")
                        if (state.videoInfo != null) {
                            HudDivider()
                            HudReadout("VIDEO", state.videoInfo!!)
                        }
                    }
                }
                is RtspServerState.Error -> Text(state.message, style = HudTextStyles.Label.copy(color = PerisaiColors.Danger, fontSize = 9.sp))
                else -> Text(
                    "Siarkan video drone dari ponsel ini ke jaringan lokal.",
                    style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface, fontSize = 9.sp),
                )
            }
            val running = state is RtspServerState.Running || state == RtspServerState.Starting
            PilotButton(
                text = if (running) "HENTIKAN SIARAN" else "MULAI SIARAN",
                onClick = onToggle,
                color = if (running) PerisaiColors.Warning else PerisaiColors.Primary,
                icon = if (running) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                modifier = Modifier.fillMaxWidth(),
                height = 32.dp,
            )
        }
    }
}

/** Status AI → teks + warna chip. */
fun PilotStatus.presentation(): Pair<String, Color> = when (this) {
    PilotStatus.NO_TARGET -> "CARI TARGET" to PerisaiColors.OnSurface.copy(alpha = 0.7f)
    PilotStatus.LOCKED -> "TERKUNCI" to PerisaiColors.Warning
    PilotStatus.FOLLOWING -> "MENGIKUTI" to PerisaiColors.Success
    PilotStatus.SEARCHING -> "MENCARI" to PerisaiColors.Warning
    PilotStatus.CANDIDATE -> "KANDIDAT?" to PerisaiColors.Warning
    PilotStatus.TARGET_LOST -> "TARGET HILANG" to PerisaiColors.Danger
    PilotStatus.VIDEO_STALE -> "VIDEO PUTUS" to PerisaiColors.Danger
    PilotStatus.LINK_LOST -> "AI TERPUTUS" to PerisaiColors.Danger
}

internal fun fmt(value: Float, decimals: Int): String = String.format(Locale.US, "%.${decimals}f", value)
