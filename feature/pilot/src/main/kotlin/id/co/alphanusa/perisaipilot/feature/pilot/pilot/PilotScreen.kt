package id.co.alphanusa.perisaipilot.feature.pilot.pilot

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlightLand
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.co.alphanusa.perisaipilot.core.designsystem.component.TacticalCard
import id.co.alphanusa.perisaipilot.core.designsystem.theme.HudTextStyles
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors
import id.co.alphanusa.perisaipilot.core.model.DroneConnectionState
import id.co.alphanusa.perisaipilot.core.model.DroneLinkMode
import id.co.alphanusa.perisaipilot.core.model.FlightStatus
import id.co.alphanusa.perisaipilot.feature.pilot.components.AiPanel
import id.co.alphanusa.perisaipilot.feature.pilot.components.DetectionOverlay
import id.co.alphanusa.perisaipilot.feature.pilot.components.HardwareCheckDialog
import id.co.alphanusa.perisaipilot.feature.pilot.components.PilotButton
import id.co.alphanusa.perisaipilot.feature.pilot.components.PilotIconButton
import id.co.alphanusa.perisaipilot.feature.pilot.components.PilotSettingsDialog
import id.co.alphanusa.perisaipilot.feature.pilot.components.RemotePanel
import id.co.alphanusa.perisaipilot.feature.pilot.components.RtspPanel
import id.co.alphanusa.perisaipilot.feature.pilot.components.TopHud
import id.co.alphanusa.perisaipilot.feature.pilot.components.VideoSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
fun PilotScreen(
    onExit: () -> Unit,
    viewModel: PilotViewModel = hiltViewModel(),
) {
    if (viewModel.drone == null) {
        // Proses dibuat ulang tanpa drone terpilih → kembali ke layar koneksi.
        LaunchedEffect(Unit) { onExit() }
        return
    }
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }
    var showHardwareCheck by remember { mutableStateOf(false) }

    val exit = {
        viewModel.disconnect()
        onExit()
    }
    BackHandler(onBack = exit)

    // Tiap bagian mengoleksi state-nya sendiri supaya telemetri/deteksi yang
    // berubah 15x per detik hanya me-recompose bagian yang memakainya.
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TopHudHost(viewModel, ui.linkMode, onSettings = { showSettings = true }, onExit = exit)

        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlightRail(viewModel, busy = ui.busy)

            // Video di antara rel kiri dan panel kanan: seluruh frame terlihat dan bisa
            // diketuk, tidak ada orang yang tertutup panel.
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                VideoLayer(viewModel, ui.linkMode)
                MessageBanner(ui.message, viewModel::consumeMessage, Modifier.align(Alignment.TopCenter))
            }

            // Panel kanan: AI + RTSP, tombol STOP selalu terlihat di bawahnya.
            Column(
                Modifier
                    .width(250.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AiPanelHost(viewModel, ui.detector, ui.availableDetectors)
                    if (ui.detector == DetectorKind.REMOTE) RemotePanelHost(viewModel)
                    val rtsp by viewModel.rtsp.collectAsStateWithLifecycle()
                    RtspPanel(state = rtsp, onToggle = viewModel::toggleRtsp, modifier = Modifier.fillMaxWidth())
                }
                StopButton(onClick = viewModel::emergencyStop, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    if (showSettings) {
        PilotSettingsDialog(
            followConfig = viewModel.ai.value.config,
            rtspConfig = ui.rtspConfig,
            remoteConfig = ui.remoteConfig,
            vendorSimulatorAvailable = ui.vendorSimulatorAvailable,
            vendorSimulatorEnabled = ui.vendorSimulatorEnabled,
            hardwareCheckAvailable = ui.hardwareCheckAvailable,
            onApply = { follow, rtspConfig, remoteConfig ->
                viewModel.updateFollowConfig(follow)
                viewModel.updateRtspConfig(rtspConfig)
                viewModel.updateRemoteConfig(remoteConfig)
                showSettings = false
            },
            onVendorSimulator = viewModel::setVendorSimulator,
            onHardwareCheck = { showHardwareCheck = true },
            onDismiss = { showSettings = false },
        )
    }

    if (showHardwareCheck) {
        DisposableEffect(Unit) {
            viewModel.setHardwareDialogOpen(true)
            onDispose { viewModel.setHardwareDialogOpen(false) }
        }
        val hardware by viewModel.hardware.collectAsStateWithLifecycle()
        HardwareCheckDialog(
            state = hardware,
            onForwardTest = viewModel::startForwardTest,
            onMarkUnreadable = viewModel::markSticksUnreadable,
            onReset = viewModel::resetHardwareCheck,
            onDismiss = { showHardwareCheck = false },
        )
    }
}

/** Video 16:9 + overlay deteksi di koordinat yang sama. */
@Composable
private fun VideoLayer(viewModel: PilotViewModel, linkMode: DroneLinkMode, modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(16f / 9f)) {
        VideoSurface(
            onAttach = viewModel::attachPreview,
            onDetach = viewModel::detachPreview,
            modifier = Modifier.fillMaxSize(),
        )
        val ai by viewModel.ai.collectAsStateWithLifecycle()
        DetectionOverlay(ai = ai, onTap = viewModel::onVideoTap)
        val connection by viewModel.connection.collectAsStateWithLifecycle()
        if (connection !is DroneConnectionState.Connected) {
            WaitingForVideo(linkMode, Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun TopHudHost(viewModel: PilotViewModel, linkMode: DroneLinkMode, onSettings: () -> Unit, onExit: () -> Unit) {
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    TopHud(
        linkMode = linkMode,
        connection = connection,
        telemetry = telemetry,
        onSettings = onSettings,
        onExit = onExit,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Rel kiri: aksi terbang. */
@Composable
private fun FlightRail(viewModel: PilotViewModel, busy: Boolean) {
    val flightStatus by remember { viewModel.telemetry.map { it.flightStatus }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = viewModel.telemetry.value.flightStatus)
    val virtualStick by viewModel.virtualStick.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        val airborne = flightStatus in setOf(FlightStatus.FLYING, FlightStatus.HOVERING, FlightStatus.TAKING_OFF)
        PilotIconButton(Icons.Filled.FlightTakeoff, "TAKE OFF", onClick = viewModel::takeOff, enabled = !busy && !airborne)
        PilotIconButton(Icons.Filled.FlightLand, "LAND", onClick = viewModel::land, enabled = !busy && airborne)
        PilotIconButton(
            Icons.Filled.SportsEsports,
            "V-STICK",
            onClick = viewModel::toggleVirtualStick,
            active = virtualStick.enabled,
            tint = if (virtualStick.enabled) PerisaiColors.Success else PerisaiColors.Primary,
            enabled = !busy,
        )
    }
}

@Composable
private fun AiPanelHost(viewModel: PilotViewModel, detector: DetectorKind, availableDetectors: List<DetectorKind>) {
    val ai by viewModel.ai.collectAsStateWithLifecycle()
    val virtualStick by viewModel.virtualStick.collectAsStateWithLifecycle()
    AiPanel(
        ai = ai,
        virtualStick = virtualStick,
        detector = detector,
        availableDetectors = availableDetectors,
        onSelectDetector = viewModel::setDetector,
        onToggleFollow = viewModel::toggleFollow,
        onUnlock = viewModel::unlockTarget,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemotePanelHost(viewModel: PilotViewModel) {
    val state by viewModel.remoteState.collectAsStateWithLifecycle()
    val stats by viewModel.remoteStats.collectAsStateWithLifecycle()
    // Kartu ini berisi token dan perintah untuk laptop: gulir ke sana saat LAPTOP dipilih.
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        requester.bringIntoView()
    }
    RemotePanel(
        state = state,
        stats = stats,
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester),
    )
}

@Composable
private fun WaitingForVideo(mode: DroneLinkMode, modifier: Modifier = Modifier) {
    TacticalCard(modifier = modifier, accentColor = PerisaiColors.Warning, contentPadding = PaddingValues(16.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("MENUNGGU DRONE", style = HudTextStyles.Title.copy(color = PerisaiColors.Warning))
            Text(
                if (mode == DroneLinkMode.LIVE) {
                    "Sambungkan RC DJI lewat USB dan nyalakan drone."
                } else {
                    "Menyiapkan simulator…"
                },
                style = HudTextStyles.Label.copy(color = PerisaiColors.OnSurface, fontSize = 10.sp),
            )
        }
    }
}

@Composable
private fun StopButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    PilotButton(
        text = "STOP · HOVER · RC",
        onClick = onClick,
        color = PerisaiColors.Danger,
        filled = true,
        icon = Icons.Filled.PanTool,
        height = 48.dp,
        modifier = modifier,
    )
}

@Composable
private fun MessageBanner(message: UiMessage?, onShown: (Long) -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(message?.id) {
        val id = message?.id ?: return@LaunchedEffect
        delay(3_500)
        onShown(id)
    }
    AnimatedVisibility(visible = message != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        val current = message ?: return@AnimatedVisibility
        val color = if (current.isError) PerisaiColors.Warning else PerisaiColors.Success
        TacticalCard(accentColor = color, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (current.isError) Icon(Icons.Filled.Warning, null, tint = color, modifier = Modifier.size(16.dp))
                Text(current.text, style = HudTextStyles.Value.copy(fontSize = 12.sp, color = PerisaiColors.OnSurface))
            }
        }
    }
}
