// Tipe data drone yang dipakai semua lapisan (status koneksi, telemetri, mode).
// JVM murni: tanpa android.* dan tanpa dji.* — tipe vendor diterjemahkan ke
// sini oleh :core:drone. Bentuknya mengikuti domain drone PERISAI.
plugins { id("pilot.jvm.library") }

dependencies {
    // DroneModeController mengekspos StateFlow.
    api(libs.kotlinx.coroutines.core)
}
