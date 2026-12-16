// Lapisan integrasi drone: satu kontrak [PilotDrone] dengan dua implementasi —
// DJI MSDK v5 (drone sungguhan) dan simulator (tanpa drone).
//
// Hanya modul ini yang boleh mengimpor `dji.*`. Feature dan app memakai
// DroneHub / PilotDrone saja.
plugins { id("pilot.android.library") }

android { namespace = "id.co.alphanusa.perisaipilot.core.drone" }

dependencies {
    api(project(":core:model"))
    api(project(":core:aipilot"))
    api(project(":core:rtsp"))

    // MSDK v5 — versi dan pola sama dengan PERISAI FLY. `provided` berisi
    // kelas API untuk kompilasi; AAR `aircraft` membawa Helper + native .so
    // yang dikemas aplikasi (packaging-nya diatur di :app).
    compileOnly(libs.dji.sdk.v5.aircraft.provided)
    implementation(libs.dji.sdk.v5.aircraft)
}
