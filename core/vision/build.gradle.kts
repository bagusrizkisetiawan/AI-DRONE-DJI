// Detektor on-device untuk PERISAI PILOT: frame video drone → DetectionFrame.
// Implementasi saat ini ML Kit Object Detection (model bawaan, offline).
plugins { id("pilot.android.library") }

android { namespace = "id.co.alphanusa.perisaipilot.core.vision" }

dependencies {
    api(project(":core:aipilot"))
    implementation(project(":core:drone"))
    implementation(libs.mlkit.objects)
}
