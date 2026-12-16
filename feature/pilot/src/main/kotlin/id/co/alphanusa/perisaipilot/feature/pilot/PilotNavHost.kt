package id.co.alphanusa.perisaipilot.feature.pilot

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import id.co.alphanusa.perisaipilot.feature.pilot.connect.ConnectScreen
import id.co.alphanusa.perisaipilot.feature.pilot.pilot.PilotScreen

private const val ROUTE_CONNECT = "connect"
private const val ROUTE_PILOT = "pilot"

/** Navigasi PERISAI PILOT: koneksi → pilot. */
@Composable
fun PilotNavHost(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = ROUTE_CONNECT, modifier = modifier) {
        composable(ROUTE_CONNECT) {
            ConnectScreen(onEnter = { navController.navigate(ROUTE_PILOT) { launchSingleTop = true } })
        }
        composable(ROUTE_PILOT) {
            PilotScreen(onExit = { navController.popBackStack(ROUTE_CONNECT, inclusive = false) })
        }
    }
}
