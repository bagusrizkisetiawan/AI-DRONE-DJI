// Design system aplikasi: tema, warna, font Orbitron, dan komponen taktis
// (TacticalCard, TacticalDialog, elemen HUD). Disalin dari core:ui PERISAI
// agar tampilan konsisten tanpa bergantung pada monorepo-nya.
plugins {
    id("pilot.android.library")
    id("pilot.android.compose")
}

android { namespace = "id.co.alphanusa.perisaipilot.core.designsystem" }

dependencies {
    // Latar blur TacticalCard/HudElements.
    api(libs.haze)
}
