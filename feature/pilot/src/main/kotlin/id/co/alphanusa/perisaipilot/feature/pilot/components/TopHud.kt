package id.co.alphanusa.perisaipilot.feature.pilot.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.co.alphanusa.perisaipilot.core.designsystem.component.HudDivider
import id.co.alphanusa.perisaipilot.core.designsystem.component.HudReadout
import id.co.alphanusa.perisaipilot.core.designsystem.component.HudStatusChip
import id.co.alphanusa.perisaipilot.core.designsystem.component.TacticalCard
import id.co.alphanusa.perisaipilot.core.designsystem.theme.HudTextStyles
import id.co.alphanusa.perisaipilot.core.designsystem.theme.PerisaiColors
import id.co.alphanusa.perisaipilot.core.model.DroneConnectionState
import id.co.alphanusa.perisaipilot.core.model.DroneLinkMode
import id.co.alphanusa.perisaipilot.core.model.DroneTelemetry
import id.co.alphanusa.perisaipilot.core.model.FlightStatus

/** Bar telemetri atas: identitas, mode, koneksi, status terbang, dan angka utama. */
@Composable
fun TopHud(
    linkMode: DroneLinkMode,
    connection: DroneConnectionState,
    telemetry: DroneTelemetry,
    onSettings: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TacticalCard(modifier = modifier, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("PERISAI PILOT", style = HudTextStyles.Title.copy(fontSize = 13.sp, letterSpacing = 1.sp))
            HudStatusChip(
                text = if (linkMode == DroneLinkMode.SIMULATION) "SIMULASI" else "LIVE DJI",
                color = if (linkMode == DroneLinkMode.SIMULATION) PerisaiColors.Warning else PerisaiColors.Primary,
            )
            val (connText, connColor) = connection.presentation()
            HudStatusChip(connText, connColor)
            HudDivider()

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val (flightText, flightColor) = telemetry.flightStatus.presentation()
                HudStatusChip(flightText, flightColor)
                HudReadout("ALT", fmt(telemetry.position.altitudeM, 1), unit = "m")
                HudReadout("H-SPD", fmt(telemetry.horizontalSpeedMps, 1), unit = "m/s")
                HudReadout("V-SPD", fmt(telemetry.verticalSpeedMps, 1), unit = "m/s")
                HudReadout("YAW", fmt(telemetry.attitude.yaw, 0), unit = "°")
                HudReadout("BAT", "${telemetry.battery.percent}", unit = "%")
                HudReadout("GPS", "${telemetry.position.satelliteCount}", unit = "sat")
                HudReadout("HOME", fmt(telemetry.homeDistanceM, 0), unit = "m")
                Spacer(Modifier.width(4.dp))
            }

            HudDivider()
            PilotIconButton(Icons.Filled.Tune, label = null, onClick = onSettings, size = 34.dp)
            PilotIconButton(Icons.Filled.PowerSettingsNew, label = null, onClick = onExit, size = 34.dp, tint = PerisaiColors.Danger)
        }
    }
}

private fun DroneConnectionState.presentation() = when (this) {
    is DroneConnectionState.Connected -> device.model.uppercase() to PerisaiColors.Success
    DroneConnectionState.RemoteControllerConnected -> "RC SAJA" to PerisaiColors.Warning
    DroneConnectionState.Disconnected -> "TERPUTUS" to PerisaiColors.Danger
    is DroneConnectionState.Error -> "GALAT" to PerisaiColors.Danger
}

private fun FlightStatus.presentation() = when (this) {
    FlightStatus.DISCONNECTED -> "OFFLINE" to PerisaiColors.Danger
    FlightStatus.READY -> "SIAP" to PerisaiColors.Success
    FlightStatus.TAKING_OFF -> "TAKE OFF" to PerisaiColors.Warning
    FlightStatus.FLYING -> "TERBANG" to PerisaiColors.Success
    FlightStatus.HOVERING -> "HOVER" to PerisaiColors.Success
    FlightStatus.RETURNING_HOME -> "RTH" to PerisaiColors.Warning
    FlightStatus.LANDING -> "MENDARAT" to PerisaiColors.Warning
    FlightStatus.LANDED -> "DI DARAT" to PerisaiColors.Primary
}
