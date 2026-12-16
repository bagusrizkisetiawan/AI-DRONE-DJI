// Jalur "AI laptop": server WebSocket di ponsel yang menerima perintah dari AI
// eksternal (Python) yang membaca video RTSP, dan RemotePilot yang memeriksa
// perintah itu sebelum diteruskan ke drone. JVM murni (tanpa android.* dan
// dji.*) supaya protokol dan aturan keselamatannya bisa diuji di JVM, termasuk
// dengan koneksi WebSocket sungguhan di localhost.
plugins { id("pilot.jvm.library") }

dependencies {
    api(project(":core:aipilot"))
    implementation(libs.java.websocket)
    implementation(libs.kotlinx.serialization.json)
}
