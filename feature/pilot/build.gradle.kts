// UI PERISAI PILOT: layar koneksi + layar pilot (video, HUD, AI follow, RTSP).
// Tidak mengimpor dji.* — semua lewat :core:drone (DroneHub / PilotDrone).
plugins { id("pilot.android.feature") }

android { namespace = "id.co.alphanusa.perisaipilot.feature.pilot" }

dependencies {
    implementation(project(":core:drone"))
    implementation(project(":core:vision"))
    implementation(project(":core:aipilot"))
    implementation(project(":core:rtsp"))
    implementation(project(":core:remote"))
}
